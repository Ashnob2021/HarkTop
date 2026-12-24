package com.hark.dan

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.VpnService
import android.os.Handler
import android.os.Looper
import android.os.Build
import android.os.ParcelFileDescriptor
import android.system.Os
import android.system.OsConstants
import com.hark.dan.core.BuildResult
import com.hark.dan.core.CommandBuilder
import com.hark.dan.core.CoreEnv
import com.hark.dan.core.CoreOptions
import com.hark.dan.core.HevConfig
import com.hark.dan.core.LogPatterns
import com.hark.dan.core.Mode
import com.hark.dan.core.PsiphonMode
import com.hark.dan.core.Loopback
import com.hark.dan.core.RoutesFile
import com.hark.dan.core.SessionEnv
import com.hark.dan.core.SessionPolicy
import com.hark.dan.core.TraceInfo
import hev.htproxy.TProxyService
import java.io.File
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Foreground VPN service with a kill switch. One session:
 *  1. open the TUN first, routes 0.0.0.0/0 and ::/0, with nothing reading it: every
 *     app's traffic goes into the TUN and nowhere else (a blackhole). DAN itself is
 *     excluded from the VPN, so the core and psiphon, which run as DAN's children
 *     under DAN's uid, still reach the network to scan and dial;
 *  2. start the core (libaether.so) with SOCKS5 on a random 127.x.y.z:port;
 *  3. wait until a real HTTPS request through that proxy succeeds and its trace
 *     reads warp=on/plus (SocksProbe);
 *  4. only then attach hev-socks5-tunnel to the TUN, which carries it into the proxy;
 *  5. re-check the exit every minute; "Reconnecting" while it does not answer.
 * If the core exits, hev is detached (blackhole again) and the core is restarted
 * with backoff; after [SessionPolicy.MAX_RESTARTS] it stays BLOCKED. The TUN is
 * closed only by the user's Disconnect, a revoke by the system, or a setup error
 * found before the TUN was opened.
 *
 * DAN Lite ([BuildConfig.LITE], [Session.runLite]) keeps the kill switch (the TUN
 * opens first and stays open, blocking, when the core exits) but drops everything
 * that wakes the radio on a timer: no exit re-checks, no restarts. The one
 * startup trace still has to read warp=on/plus (unless Psiphon-only/Zero Trust).
 * One trace through the core's SOCKS port is the gate for Connected; after that
 * the session only waits for the core, so nothing polls and nothing drains.
 *
 * Start and stop run one at a time on [control], so a Connect right after a
 * Disconnect waits until the old session is fully gone.
 */
class DanVpnService : VpnService() {

    companion object {
        const val ACTION_START = "com.hark.dan.START"
        const val ACTION_STOP = "com.hark.dan.STOP"
        const val ACTION_SWITCH = "com.hark.dan.SWITCH"
        private const val CHANNEL = "dan_vpn"
        private const val NOTIFY_ID = 1
        private const val STARTUP_LIMIT_MS = 10 * 60_000L
        private const val PROBE_EVERY_MS = 4_000L
        private const val HEALTH_EVERY_MS = 60_000L
        private const val HEALTH_RETRY_MS = 10_000L
        private const val HEALTH_MISSES = 2

        fun start(ctx: Context) {
            ctx.startForegroundService(Intent(ctx, DanVpnService::class.java).setAction(ACTION_START))
        }

        fun stop(ctx: Context) {
            ctx.startService(Intent(ctx, DanVpnService::class.java).setAction(ACTION_STOP))
        }

        /** Restarts the running session with the active profile; the kill switch stays up throughout. */
        fun switchProfile(ctx: Context) {
            ctx.startService(Intent(ctx, DanVpnService::class.java).setAction(ACTION_SWITCH))
        }
    }

    private val control: ExecutorService = Executors.newSingleThreadExecutor { r -> Thread(r, "dan-control") }

    /** Everything below is touched only from [control] or under [gate]. */
    private val gate = Any()
    @Volatile private var session: Session? = null
    @Volatile private var tun: ParcelFileDescriptor? = null
    @Volatile private var hevRunning = false

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            control.execute { stopSession(); finish(startId) }
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_SWITCH) {
            control.execute { switchSession() }
            return START_NOT_STICKY
        }
        // ACTION_START, or the system's android.net.VpnService (always-on).
        goForeground(getString(R.string.notif_connecting))
        control.execute { startSession(startId) }
        return START_NOT_STICKY
    }

    override fun onRevoke() {
        DanState.log("VPN permission revoked by the system (another VPN, or the user turned DAN off in settings)", fromDan = true)
        control.execute { stopSession(); finish(null) }
    }

    override fun onDestroy() {
        control.execute { stopSession() }
        control.shutdown() // queued work still runs; the thread then exits
        super.onDestroy()
    }

    private fun finish(startId: Int?) {
        stopForeground(STOP_FOREGROUND_REMOVE)
        if (startId != null) stopSelf(startId) else stopSelf()
    }

    // ---- control thread -------------------------------------------------------------

    private fun startSession(startId: Int) {
        if (session?.thread?.isAlive == true) return
        // A BLOCKED session has ended its thread but keeps the TUN: the new one takes
        // the TUN over, so there is no gap in which apps could go out directly.
        session = null
        goForeground(getString(R.string.notif_connecting))
        Profiles.pickForNetwork(this)?.let { DanState.log("auto profile: ${it.name}", fromDan = true) }
        val s = Session(Prefs.load(this), startId)
        session = s
        s.thread.start()
        watchNetwork(true)
    }

    /**
     * Swaps the running session for one built from the active profile. The TUN is
     * kept (the new session takes it over, as after BLOCKED), so apps stay blocked
     * while the core restarts instead of going out directly.
     */
    private fun switchSession() {
        val s = session ?: return
        DanState.log("profile changed to ${Profiles.active(this).name}: restarting the core, traffic stays blocked meanwhile", fromDan = true)
        // Never keep showing the old exit as Connected during the swap.
        DanState.set(Phase.RECONNECTING, getString(R.string.status_reconnecting))
        goForeground(getString(R.string.notif_connecting))
        synchronized(gate) { s.cancelled = true }
        s.killCore()
        s.thread.interrupt()
        try { s.thread.join(12_000) } catch (_: InterruptedException) {}
        if (s.thread.isAlive) {
            // The old session would not die: starting another would put two cores
            // on the shared files. Stay blocked and say so; Disconnect still works.
            DanState.log("profile switch aborted: the old session did not stop; traffic stays blocked", fromDan = true)
            DanState.set(Phase.BLOCKED, getString(R.string.profile_switch_blocked))
            goForeground(getString(R.string.notif_blocked))
            return
        }
        stopHev()
        killLeftovers()
        session = null
        startSession(s.startId)
    }

    // ---- automatic profile per network ----------------------------------------------

    private val netHandler = Handler(Looper.getMainLooper())
    private var netCallback: ConnectivityManager.NetworkCallback? = null
    private val netCheck = Runnable {
        val picked = Profiles.pickForNetwork(this) ?: return@Runnable
        DanState.log("network is now ${Profiles.currentNetwork(this)}: switching to profile ${picked.name}", fromDan = true)
        control.execute { switchSession() }
    }

    /** While a session runs, watch the physical networks (never the VPN) and re-pick the profile when they change. */
    private fun watchNetwork(on: Boolean) {
        val cm = getSystemService(ConnectivityManager::class.java) ?: return
        netCallback?.let { try { cm.unregisterNetworkCallback(it) } catch (_: Exception) {} }
        netCallback = null
        netHandler.removeCallbacks(netCheck)
        if (!on) return
        val cb = object : ConnectivityManager.NetworkCallback() {
            // Debounced: a handover fires several callbacks within a second or two.
            private fun poke() { netHandler.removeCallbacks(netCheck); netHandler.postDelayed(netCheck, 2500) }
            override fun onAvailable(network: Network) = poke()
            override fun onLost(network: Network) = poke()
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) = poke()
        }
        val req = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .build()
        try { cm.registerNetworkCallback(req, cb); netCallback = cb } catch (_: Exception) {}
    }

    /** Ends the session: core gone, hev stopped, TUN closed. Safe to call when there is none. */
    private fun stopSession() {
        watchNetwork(false)
        val s = session
        val hadSomething = s != null || tun != null
        if (hadSomething) DanState.set(Phase.STOPPING, getString(R.string.state_stopping))
        if (s != null) {
            synchronized(gate) { s.cancelled = true }
            s.killCore()
            s.thread.interrupt()
            try { s.thread.join(12_000) } catch (_: InterruptedException) {}
        }
        stopHev()
        try { tun?.close() } catch (_: Exception) {}
        tun = null
        if (s != null) killLeftovers() // the old session can no longer start a core (cancelled under gate)
        session = null
        if (hadSomething || DanState.phase == Phase.STOPPING) DanState.set(Phase.IDLE)
    }

    // ---- hev ------------------------------------------------------------------------

    private fun startHev(s: Session, host: String, port: Int, fd: ParcelFileDescriptor): Boolean = synchronized(gate) {
        if (s.cancelled) return false
        val conf = File(cacheDir, "hev.yml").apply { writeText(HevConfig.yaml(host, port)) }
        // hev does not close a descriptor it was given (tunnel_fini only forgets it),
        // so the same TUN can be handed over again after a core restart.
        if (!TProxyService.TProxyStartService(conf.absolutePath, fd.fd)) return false
        Usage.onHevStarted()
        hevRunning = true
        startUsageTicker()
        true
    }

    private fun stopHev() = synchronized(gate) {
        if (hevRunning) {
            sampleUsage()
            Usage.flush(this)
            try { TProxyService.TProxyStopService() } catch (_: Throwable) {}
            hevRunning = false
        }
    }

    // ---- data usage -------------------------------------------------------------------

    @Volatile private var usageTicker: Thread? = null

    private fun sampleUsage() {
        val stats = try { TProxyService.TProxyGetStats() } catch (_: Throwable) { null }
        Usage.sample(this, stats)
    }

    /**
     * Reads hev's counters while it runs: every second while the screen shows them,
     * every 30 s otherwise (hev's counters are cumulative, so a slower reading loses
     * nothing; it only wakes the CPU less). The total is saved about every 30 s.
     */
    private fun startUsageTicker() {
        if (usageTicker?.isAlive == true) return
        usageTicker = Thread({
            var sinceFlush = 0L
            try {
                while (true) {
                    val step = if (DanState.screenWatching) 1_000L else 30_000L
                    val t0 = System.currentTimeMillis()
                    synchronized(DanState.usageWake) { DanState.usageWake.wait(step) }
                    val slept = System.currentTimeMillis() - t0
                    synchronized(gate) {
                        if (!hevRunning) return@Thread
                        sampleUsage()
                    }
                    sinceFlush += slept
                    if (sinceFlush >= 30_000L) { Usage.flush(this); sinceFlush = 0L }
                }
            } catch (_: InterruptedException) {
            }
        }, "dan-usage").apply { isDaemon = true; start() }
    }

    // ---- session ----------------------------------------------------------------------

    private sealed class Outcome {
        /** Restart the core after a backoff. */
        data class Retry(val reason: String, val connectedMs: Long = 0) : Outcome()
        /** Stop trying; keep blocking until the user disconnects. */
        data class Block(val reason: String) : Outcome()
    }

    /** What [Session.startAndTrace] gives: a core that answered a trace through its SOCKS port, or why it ended. */
    private sealed class Start {
        class Up(val proc: Process, val host: String, val port: Int, val info: TraceInfo) : Start()
        class Ended(val outcome: Outcome) : Start()
    }

    private inner class Session(val opts: CoreOptions, val startId: Int) {
        @Volatile var cancelled = false
        @Volatile private var core: Process? = null
        @Volatile var tlsFailSeen = false
        val thread = Thread({ run() }, "dan-session")

        private fun say(p: Phase, d: String = "", e: TraceInfo? = null, notif: String? = null) {
            if (cancelled) return
            DanState.set(p, d, e)
            notif?.let { goForeground(it) }
        }

        fun killCore() {
            val p = core ?: return
            p.destroy()
            val ended = try { p.waitFor(3, TimeUnit.SECONDS) } catch (_: InterruptedException) { false }
            if (!ended) p.destroyForcibly()
            core = null
        }

        private fun tlsHint(): String =
            if (opts.tlsVerify && tlsFailSeen) "\n" + getString(R.string.err_tls_verify_hint) else ""

        private fun finalHint(): String = when {
            !opts.tlsVerify -> ""
            tlsFailSeen -> "\n" + getString(R.string.err_tls_verify_hint)
            else -> "\n" + getString(R.string.err_tls_verify_maybe)
        }

        fun run() {
            say(Phase.STARTING, getString(R.string.state_starting))
            try {
                // Setup errors are found before the TUN exists, so they block nothing.
                val libDir = applicationInfo.nativeLibraryDir
                val exe = File(libDir, "libaether.so")
                if (!exe.isFile) return failBeforeTun("core binary missing from $libDir (was the APK built without dan/fetch-core.sh?)")
                val coreDir = File(filesDir, "core").apply { mkdirs() }
                val configPath = File(coreDir, "dan.toml").absolutePath
                val check = CommandBuilder.build(opts, SessionEnv("127.0.0.2", 40000, configPath, libDir))
                if (check is BuildResult.Error) return failBeforeTun(check.message)
                val routesPath = writeRoutes()
                val caFile = CaStore.write(noBackupFilesDir)
                if (caFile == null) DanState.log("could not write the system CA bundle; the core falls back to its own search", fromDan = true)
                // 1. kill switch: the TUN, with nothing attached yet (or the one a BLOCKED session left).
                val fd = tun ?: establishTun() ?: return failBeforeTun(getString(R.string.err_no_tun))
                synchronized(gate) {
                    if (cancelled) { if (tun !== fd) try { fd.close() } catch (_: Exception) {}; return }
                    tun = fd
                }
                DanState.log("kill switch on: VPN up with nothing attached, every app is blocked until the tunnel is verified", fromDan = true)
                if (BuildConfig.LITE) return runLite(exe, coreDir, configPath, libDir, routesPath, caFile, fd)

                var restarts = 0
                while (!cancelled) {
                    val out = runCoreOnce(exe, coreDir, configPath, libDir, routesPath, caFile, fd)
                    if (cancelled) return
                    when (out) {
                        is Outcome.Block -> return block(out.reason)
                        is Outcome.Retry -> {
                            restarts = if (out.connectedMs >= SessionPolicy.STABLE_MS) 1 else restarts + 1
                            if (restarts > SessionPolicy.MAX_RESTARTS) {
                                return block(getString(R.string.err_gave_up, out.reason) + finalHint())
                            }
                            val wait = SessionPolicy.backoffMs(restarts)
                            DanState.log("${out.reason}; traffic stays blocked, restarting the core in ${wait / 1000}s ($restarts/${SessionPolicy.MAX_RESTARTS})", fromDan = true)
                            say(
                                Phase.RECONNECTING,
                                getString(R.string.state_restarting, out.reason, wait / 1000, restarts, SessionPolicy.MAX_RESTARTS) + tlsHint(),
                                notif = getString(R.string.notif_reconnecting),
                            )
                            Thread.sleep(wait)
                        }
                    }
                }
            } catch (_: InterruptedException) {
            } catch (e: Exception) {
                if (!cancelled) {
                    if (tun != null) block(e.message ?: e.javaClass.simpleName) else failBeforeTun(e.message ?: e.javaClass.simpleName)
                }
            } finally {
                killCore()
            }
        }

        /**
         * DAN Lite: the TUN is already up (kill switch, nothing attached). Start the
         * core, one trace as the gate, attach hev, then just wait for the core.
         * When it exits, hev is detached and the TUN stays open blocking until the
         * user disconnects or reconnects. Nothing polls, nothing restarts.
         */
        private fun runLite(
            exe: File, coreDir: File, configPath: String, libDir: String,
            routesPath: String?, caFile: File?, fd: ParcelFileDescriptor,
        ) {
            val up = when (val r = startAndTrace(exe, coreDir, configPath, libDir, routesPath, caFile)) {
                is Start.Up -> r
                is Start.Ended -> return when (val o = r.outcome) {
                    is Outcome.Retry -> block(o.reason + finalHint())
                    is Outcome.Block -> block(o.reason)
                }
            }
            if (!SessionPolicy.exitAccepted(up.info, opts)) {
                killCore()
                return block(getString(R.string.err_not_warp, up.info.warp.ifEmpty { "?" }))
            }
            if (!startHev(this, up.host, up.port, fd)) return block("hev-socks5-tunnel did not start")
            Thread.sleep(300)
            if (!TProxyService.TProxyIsRunning()) return block("hev-socks5-tunnel stopped right after starting")
            connected(up.info)
            val code = up.proc.waitFor()
            core = null
            if (!cancelled) block(getString(R.string.err_core_exited, code))
        }

        /** One core process: start, verify, attach hev, watch. Returns why it ended. */
        private fun runCoreOnce(
            exe: File, coreDir: File, configPath: String, libDir: String,
            routesPath: String?, caFile: File?, fd: ParcelFileDescriptor,
        ): Outcome {
            val up = when (val r = startAndTrace(exe, coreDir, configPath, libDir, routesPath, caFile)) {
                is Start.Up -> r
                is Start.Ended -> return r.outcome
            }
            val proc = up.proc
            val host = up.host
            val port = up.port
            val info = up.info
            if (!SessionPolicy.exitAccepted(info, opts)) {
                killCore()
                return Outcome.Block(getString(R.string.err_not_warp, info.warp.ifEmpty { "?" }))
            }

            if (!startHev(this, host, port, fd)) {
                killCore()
                return Outcome.Retry("hev-socks5-tunnel did not start")
            }
            Thread.sleep(300)
            if (!TProxyService.TProxyIsRunning()) {
                stopHev(); killCore()
                return Outcome.Retry("hev-socks5-tunnel stopped right after starting")
            }
            val connectedAt = System.currentTimeMillis()
            connected(info)

            // stay up while the core does, re-checking the exit.
            var misses = 0
            while (!cancelled) {
                val wait = if (misses > 0) HEALTH_RETRY_MS else HEALTH_EVERY_MS
                if (proc.waitFor(wait, TimeUnit.MILLISECONDS)) break
                if (cancelled) break
                try {
                    val t = SocksProbe.trace(host, port)
                    if (!SessionPolicy.exitAccepted(t, opts)) {
                        stopHev(); killCore()
                        return Outcome.Block(getString(R.string.err_not_warp, t.warp.ifEmpty { "?" }))
                    }
                    if (misses >= HEALTH_MISSES || t.ip != DanState.exit?.ip) connected(t)
                    misses = 0
                } catch (e: Exception) {
                    misses++
                    if (misses == HEALTH_MISSES) {
                        DanState.log("exit check failed twice (${e.message ?: e.javaClass.simpleName}); showing Reconnecting, apps stay inside the tunnel", fromDan = true)
                        say(Phase.RECONNECTING, getString(R.string.state_reconnecting_detail) + tlsHint(), notif = getString(R.string.notif_reconnecting))
                    }
                }
            }
            stopHev()
            val ms = System.currentTimeMillis() - connectedAt
            if (cancelled) return Outcome.Retry("cancelled", ms)
            val code = try { proc.exitValue() } catch (_: IllegalThreadStateException) { -1 }
            core = null
            return Outcome.Retry(getString(R.string.err_core_exited, code), ms)
        }

        /**
         * Starts one core (SOCKS on a random 127.x.y.z) and waits for a real HTTPS
         * request through it. Returns [Start.Up], or [Start.Ended] with why it ended.
         */
        private fun startAndTrace(
            exe: File, coreDir: File, configPath: String, libDir: String,
            routesPath: String?, caFile: File?,
        ): Start {
            stopHev()
            killLeftovers()
            val host = Loopback.randomHost()
            val port = freePort(host)
            // With WARP -> Psiphon the apps go to Psiphon's own listener (--psiphon-bind), not the WARP one.
            var psiphonPort: Int? = null
            if (opts.psiphon == PsiphonMode.CHAINED) {
                var pp = freePort(host)
                while (pp == port) pp = freePort(host)
                psiphonPort = pp
            }
            val servePort = psiphonPort ?: port
            val env = SessionEnv(host, port, configPath, libDir, routesPath, psiphonPort)
            val args = when (val r = CommandBuilder.build(opts, env)) {
                is BuildResult.Ok -> r.args
                is BuildResult.Error -> return Start.Ended(Outcome.Block(r.message))
            }
            DanState.log("$ " + CommandBuilder.display("libaether.so", args), fromDan = true)

            val pb = ProcessBuilder(listOf(exe.absolutePath) + args).directory(coreDir).redirectErrorStream(true)
            pb.environment().apply {
                val clean = CoreEnv.build(System.getenv(), filesDir.absolutePath, cacheDir.absolutePath, caFile?.absolutePath)
                clear()
                putAll(clean)
            }
            val proc = synchronized(gate) {
                if (cancelled) return Start.Ended(Outcome.Retry("cancelled"))
                pb.start().also { core = it }
            }
            proc.outputStream.close() // no terminal: the core takes every answer from its flags
            Thread({
                try {
                    proc.inputStream.bufferedReader().forEachLine {
                        if (LogPatterns.tlsFailure(it)) tlsFailSeen = true
                        DanState.log(it)
                    }
                } catch (_: Exception) {
                }
            }, "dan-core-log").start()

            // wait for a real request through the proxy.
            val deadline = System.currentTimeMillis() + STARTUP_LIMIT_MS
            var info: TraceInfo? = null
            var attempts = 0
            while (!cancelled && info == null) {
                if (!proc.isAlive) return Start.Ended(Outcome.Retry(getString(R.string.err_core_exited, proc.exitValue())))
                if (System.currentTimeMillis() > deadline) {
                    killCore()
                    return Start.Ended(Outcome.Retry(getString(R.string.err_startup_timeout)))
                }
                Thread.sleep(PROBE_EVERY_MS)
                if (cancelled) return Start.Ended(Outcome.Retry("cancelled"))
                attempts++
                try {
                    info = SocksProbe.trace(host, servePort)
                } catch (e: Exception) {
                    if (attempts % 8 == 0) DanState.log("trace check not through yet: ${e.message ?: e.javaClass.simpleName}", fromDan = true)
                }
            }
            if (cancelled || info == null) return Start.Ended(Outcome.Retry("cancelled"))
            // A [TraceInfo] is accepted here as is; full DAN checks it in [runCoreOnce].
            DanState.log("trace through SOCKS ok: ip=${info.ip} colo=${info.colo} loc=${info.loc} warp=${info.warp}", fromDan = true)
            if (psiphonPort != null) DanState.log("apps go through psiphon on its own listener (WARP -> Psiphon)", fromDan = true)
            return Start.Up(proc, host, servePort, info)
        }

        private fun connected(info: TraceInfo) {
            val where = listOf(info.ip, info.colo, info.loc).filter { it.isNotEmpty() }.joinToString(" · ")
            say(Phase.CONNECTED, where, info, notif = getString(R.string.notif_connected, where))
        }

        /** Keeps the TUN (everything blocked) and stops trying until the user disconnects. */
        private fun block(reason: String) {
            if (cancelled) return
            stopHev()
            killCore()
            DanState.log("error: $reason; traffic stays blocked until Disconnect", fromDan = true)
            say(Phase.BLOCKED, reason, notif = getString(R.string.notif_blocked))
        }

        /**
         * An error before the TUN was opened: nothing is blocked, the service ends.
         * (If a BLOCKED session left its TUN, keep blocking instead.)
         */
        private fun failBeforeTun(msg: String) {
            if (cancelled) return
            if (tun != null) return block(msg)
            DanState.log("error: $msg", fromDan = true)
            DanState.set(Phase.FAILED, msg)
            control.execute {
                if (session === this && tun == null) {
                    session = null
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf(startId) // a newer Connect has a newer id and keeps the service
                }
            }
        }

        private fun writeRoutes(): String? {
            val ranges = if (opts.routing.directIrIps) {
                try { RoutesFile.parseRanges(assets.open("routes/ir-ip.txt").bufferedReader().use { it.readText() }) } catch (_: Exception) { emptyList() }
            } else emptyList()
            val text = RoutesFile.render(opts.routing, ranges)
            val f = File(noBackupFilesDir, "routes.conf")
            if (text == null) { f.delete(); return null }
            f.writeText(text)
            if (opts.routing.hasDirect) {
                DanState.log("routing: direct rules on; those connections leave outside the tunnel with this phone's real address", fromDan = true)
            }
            return f.absolutePath
        }
    }

    /**
     * All of IPv4 and IPv6 into the TUN, opened before the core with nothing
     * reading it (the blackhole kill switch, both editions).
     */
    private fun establishTun(): ParcelFileDescriptor? = Builder()
        .setSession("DAN")
        .setMtu(HevConfig.MTU)
        .addAddress(HevConfig.TUN_IPV4, 32)
        .addRoute("0.0.0.0", 0)
        .addAddress(HevConfig.TUN_IPV6, 128)
        .addRoute("::", 0)
        .addDnsServer(HevConfig.DNS)
        // DAN (and so the core and psiphon, its child processes under the same uid)
        // stays outside: their sockets use the real network and never loop back in.
        .addDisallowedApplication(packageName)
        .setBlocking(false)
        // Metered state is left to the system (inherited from the underlying network).
        .setConfigureIntent(openAppIntent())
        .establish()

    /** Kills core/psiphon processes of this app left from an earlier session (same uid only). Session thread or control thread only. */
    private fun killLeftovers() {
        val libDir = applicationInfo.nativeLibraryDir
        val me = android.os.Process.myPid()
        File("/proc").listFiles()?.forEach { d ->
            val pid = d.name.toIntOrNull() ?: return@forEach
            if (pid == me) return@forEach
            val cmd = try { File(d, "cmdline").readText() } catch (_: Exception) { return@forEach }
            val exe = cmd.substringBefore('\u0000')
            if (exe == "$libDir/libaether.so" || exe == "$libDir/libpsiphon.so") {
                try {
                    Os.kill(pid, OsConstants.SIGKILL)
                    DanState.log("stopped leftover process $pid (${exe.substringAfterLast('/')})", fromDan = true)
                } catch (_: Exception) {
                }
            }
        }
    }

    /** A free port on [host]: a random one first, then whatever the kernel gives. */
    private fun freePort(host: String): Int {
        val addr = InetAddress.getByAddress(host.split('.').map { it.toInt().toByte() }.toByteArray())
        repeat(8) {
            val p = Loopback.randomPort()
            try {
                ServerSocket().use { it.reuseAddress = false; it.bind(InetSocketAddress(addr, p), 1) }
                return p
            } catch (_: Exception) {
            }
        }
        ServerSocket(0, 1, addr).use { return it.localPort }
    }

    private fun openAppIntent(): PendingIntent = PendingIntent.getActivity(
        this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    private fun goForeground(text: String) {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(NotificationChannel(CHANNEL, getString(R.string.notif_channel), NotificationManager.IMPORTANCE_LOW))
        }
        val stopPi = PendingIntent.getService(
            this, 1, Intent(this, DanVpnService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notify)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .setColor(0xFF3B82F6.toInt())
            .setContentIntent(openAppIntent())
            .apply {
                // A live "connected for" timer in the shade, with no work from DAN.
                val since = DanState.connectedAt
                if (DanState.phase == Phase.CONNECTED && since != 0L) {
                    setWhen(System.currentTimeMillis() - (android.os.SystemClock.elapsedRealtime() - since))
                    setShowWhen(true)
                    setUsesChronometer(true)
                } else {
                    setShowWhen(false)
                }
            }
            .addAction(Notification.Action.Builder(null, getString(R.string.disconnect), stopPi).build())
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            // systemExempted is the type Android 14 lists for VPN apps; it needs the VPN
            // consent (OP_ACTIVATE_VPN). If the system refuses it, fall back to specialUse.
            try {
                startForeground(NOTIFY_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SYSTEM_EXEMPTED)
            } catch (_: Exception) {
                startForeground(NOTIFY_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            }
        } else {
            startForeground(NOTIFY_ID, n)
        }
    }
}
