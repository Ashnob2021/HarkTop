package com.hark.dan

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.VpnService
import android.os.Build
import android.os.ParcelFileDescriptor
import android.system.Os
import android.system.OsConstants
import com.hark.dan.core.BuildResult
import com.hark.dan.core.CommandBuilder
import com.hark.dan.core.CoreOptions
import com.hark.dan.core.HevConfig
import com.hark.dan.core.SessionEnv
import com.hark.dan.core.TraceInfo
import hev.htproxy.TProxyService
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.util.concurrent.TimeUnit

/**
 * Foreground VPN service. One session:
 *  1. start the core (libaether.so from nativeLibraryDir) as a child process, its
 *     SOCKS5 proxy on 127.0.0.1:<random port>, log piped to the screen;
 *  2. wait until a real HTTPS request through that proxy succeeds (SocksProbe);
 *  3. only then open the TUN (DAN itself excluded, so the core's and psiphon's
 *     sockets, which run under DAN's uid, never loop back into it) and hand it to
 *     hev-socks5-tunnel, which carries it into the proxy;
 *  4. say "connected" with the exit ip/colo from that request.
 */
class DanVpnService : VpnService() {

    companion object {
        const val ACTION_START = "com.hark.dan.START"
        const val ACTION_STOP = "com.hark.dan.STOP"
        private const val CHANNEL = "dan_vpn"
        private const val NOTIFY_ID = 1
        private const val STARTUP_LIMIT_MS = 10 * 60_000L
        private const val PROBE_EVERY_MS = 4_000L

        fun start(ctx: Context) {
            ctx.startForegroundService(Intent(ctx, DanVpnService::class.java).setAction(ACTION_START))
        }

        fun stop(ctx: Context) {
            ctx.startService(Intent(ctx, DanVpnService::class.java).setAction(ACTION_STOP))
        }
    }

    private val lock = Any()
    @Volatile private var worker: Thread? = null
    @Volatile private var core: Process? = null
    @Volatile private var tun: ParcelFileDescriptor? = null
    @Volatile private var hevRunning = false
    @Volatile private var stopping = false

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            Thread({ teardown(null); stopSelf() }, "dan-stop").start()
            return START_NOT_STICKY
        }
        // ACTION_START, or the system's android.net.VpnService (always-on).
        goForeground(getString(R.string.notif_connecting))
        synchronized(lock) {
            if (worker?.isAlive == true) return START_NOT_STICKY
            stopping = false
            val opts = Prefs.load(this)
            worker = Thread({ session(opts) }, "dan-session").also { it.start() }
        }
        return START_NOT_STICKY
    }

    override fun onRevoke() {
        DanState.log("VPN permission revoked by the system", fromDan = true)
        Thread({ teardown(null); stopSelf() }, "dan-revoke").start()
    }

    override fun onDestroy() {
        if (!stopping) teardown(null)
        super.onDestroy()
    }

    private fun session(opts: CoreOptions) {
        DanState.set(Phase.STARTING, getString(R.string.state_starting))
        try {
            killLeftovers()
            val libDir = applicationInfo.nativeLibraryDir
            val exe = File(libDir, "libaether.so")
            if (!exe.isFile) return fail("core binary missing from $libDir (was the APK built without dan/fetch-core.sh?)")
            val coreDir = File(filesDir, "core").apply { mkdirs() }
            val port = freeLoopbackPort()
            val env = SessionEnv(socksPort = port, configPath = File(coreDir, "dan.toml").absolutePath, nativeLibDir = libDir)
            val args = when (val r = CommandBuilder.build(opts, env)) {
                is BuildResult.Ok -> r.args
                is BuildResult.Error -> return fail(r.message)
            }
            DanState.log("$ " + CommandBuilder.display("libaether.so", args), fromDan = true)

            val pb = ProcessBuilder(listOf(exe.absolutePath) + args)
                .directory(coreDir)
                .redirectErrorStream(true)
            pb.environment().apply {
                put("HOME", filesDir.absolutePath)
                put("TMPDIR", cacheDir.absolutePath)
            }
            val proc = pb.start()
            core = proc
            proc.outputStream.close() // no terminal: the core takes every answer from its flags
            Thread({
                try {
                    proc.inputStream.bufferedReader().forEachLine { DanState.log(it) }
                } catch (_: Exception) {
                }
            }, "dan-core-log").start()

            // 2. wait for a real request through the proxy.
            val deadline = System.currentTimeMillis() + STARTUP_LIMIT_MS
            var info: TraceInfo? = null
            var attempts = 0
            var lastError = ""
            while (!stopping && info == null) {
                if (!proc.isAlive) return fail(getString(R.string.err_core_exited, proc.exitValue()))
                if (System.currentTimeMillis() > deadline) return fail(getString(R.string.err_startup_timeout))
                Thread.sleep(PROBE_EVERY_MS)
                if (stopping) return
                attempts++
                try {
                    info = SocksProbe.trace(port)
                } catch (e: Exception) {
                    lastError = e.message ?: e.javaClass.simpleName
                    if (attempts % 8 == 0) DanState.log("trace check not through yet: $lastError", fromDan = true)
                }
            }
            if (stopping || info == null) return
            DanState.log("trace through SOCKS ok: ip=${info.ip} colo=${info.colo} loc=${info.loc} warp=${info.warp}", fromDan = true)

            // 3. TUN + hev-socks5-tunnel.
            val fd = Builder()
                .setSession("DAN")
                .setMtu(HevConfig.MTU)
                .addAddress(HevConfig.TUN_IPV4, 32)
                .addRoute("0.0.0.0", 0)
                .addAddress(HevConfig.TUN_IPV6, 128)
                .addRoute("::", 0)
                .addDnsServer(HevConfig.DNS)
                .addDisallowedApplication(packageName)
                .setBlocking(false)
                .setMetered(false)
                .setConfigureIntent(openAppIntent())
                .establish() ?: return fail(getString(R.string.err_no_tun))
            tun = fd
            val conf = File(cacheDir, "hev.yml").apply { writeText(HevConfig.yaml(port)) }
            if (!TProxyService.TProxyStartService(conf.absolutePath, fd.fd)) return fail("hev-socks5-tunnel did not start")
            hevRunning = true
            Thread.sleep(300)
            if (!TProxyService.TProxyIsRunning()) return fail("hev-socks5-tunnel stopped right after starting")

            val where = listOf(info.ip, info.colo, info.loc).filter { it.isNotEmpty() }.joinToString(" · ")
            DanState.set(Phase.CONNECTED, where, info)
            goForeground(getString(R.string.notif_connected, where))

            // 4. stay up while the core does.
            val code = proc.waitFor()
            if (!stopping) fail(getString(R.string.err_core_exited, code))
        } catch (_: InterruptedException) {
        } catch (e: Exception) {
            fail(e.message ?: e.javaClass.simpleName)
        }
    }

    private fun fail(msg: String) {
        if (stopping) return
        DanState.log("error: $msg", fromDan = true)
        teardown(msg)
        stopSelf()
    }

    /** Stops hev, closes the TUN, ends the core and anything it left behind. */
    private fun teardown(error: String?) {
        synchronized(lock) {
            if (stopping && error == null && core == null && tun == null) return
            stopping = true
        }
        DanState.set(Phase.STOPPING, getString(R.string.state_stopping))
        if (hevRunning) {
            try { TProxyService.TProxyStopService() } catch (_: Throwable) {}
            hevRunning = false
        }
        try { tun?.close() } catch (_: Exception) {}
        tun = null
        core?.let { p ->
            p.destroy()
            try {
                if (!p.waitFor(3, TimeUnit.SECONDS)) p.destroyForcibly()
            } catch (_: InterruptedException) {
                p.destroyForcibly()
            }
        }
        core = null
        killLeftovers()
        worker?.let { if (it != Thread.currentThread()) it.interrupt() }
        worker = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        if (error != null) DanState.set(Phase.FAILED, error) else DanState.set(Phase.IDLE)
    }

    /** Kills core/psiphon processes of this app left from an earlier session (same uid only). */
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

    private fun freeLoopbackPort(): Int {
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { return it.localPort }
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
            .setContentIntent(openAppIntent())
            .addAction(Notification.Action.Builder(null, getString(R.string.disconnect), stopPi).build())
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIFY_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFY_ID, n)
        }
    }
}
