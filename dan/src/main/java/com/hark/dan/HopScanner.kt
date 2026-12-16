package com.hark.dan

import android.content.Context
import com.hark.dan.core.BuildResult
import com.hark.dan.core.CommandBuilder
import com.hark.dan.core.CoreEnv
import com.hark.dan.core.CoreOptions
import com.hark.dan.core.Loopback
import com.hark.dan.core.PsiphonMode
import com.hark.dan.core.Routing
import com.hark.dan.core.SessionEnv
import java.io.File
import java.net.InetSocketAddress
import java.net.ServerSocket

/**
 * finds the two WARP-in-WARP hops the way PattNG's scanner does (PattNG core/AetherScanner.kt, GPL-3):
 * a core of its own with no Psiphon, dialling out through the Xray exit-node (Decoy dialMode), that ends on
 * the first `using cloudflare edge X (outer) and Y (inner)` line or after 8 minutes.
 */
object HopScanner {
    private const val TIMEOUT_MS = 8 * 60_000L
    private val hops = Regex("""using cloudflare edge (\S+) \(outer\) and (\S+) \(inner\)""")

    sealed class Result {
        data class Found(val outer: String, val inner: String) : Result()
        data class Failed(val why: String) : Result()
    }

    @Volatile var running = false
        private set
    @Volatile private var proc: Process? = null
    @Volatile private var cancelled = false

    fun parse(line: String): Pair<String, String>? = hops.find(line)?.let { it.groupValues[1] to it.groupValues[2] }

    /** The scan's options: the session's own, with no Psiphon, no hops and no routes. */
    fun scanOptions(o: CoreOptions): CoreOptions = o.copy(
        wiwOuter = "", wiwInner = "", peer = "",
        psiphon = PsiphonMode.OFF, psiphonCdn = false, psiphonRegion = "",
        routing = Routing(),
    )

    fun cancel() {
        cancelled = true
        proc?.destroy()
    }

    /** Blocking; call off the main thread. */
    fun scan(ctx: Context, o: CoreOptions): Result {
        synchronized(this) {
            if (running) return Result.Failed("a scan is running")
            running = true
            cancelled = false
        }
        val xrayPort = freePort()
        try {
            if (!XrayExit.start(xrayPort, o.decoyDialMode)) return Result.Failed("xray exit-node did not start")
            val libDir = ctx.applicationInfo.nativeLibraryDir
            val exe = File(libDir, "libaether.so")
            val coreDir = File(ctx.filesDir, "core").apply { mkdirs() }
            val host = Loopback.randomHost()
            val env = SessionEnv(host, freePort(host), File(coreDir, "dan.toml").absolutePath, libDir, null, "socks5://127.0.0.1:$xrayPort")
            val args = when (val r = CommandBuilder.build(scanOptions(o), env)) {
                is BuildResult.Ok -> r.args
                is BuildResult.Error -> return Result.Failed(r.message)
            }
            DanState.log("hop scan: $ " + CommandBuilder.display("libaether.so", args), fromDan = true)
            val caFile = CaStore.write(ctx.noBackupFilesDir)
            val pb = ProcessBuilder(listOf(exe.absolutePath) + args).directory(coreDir).redirectErrorStream(true)
            pb.environment().apply {
                val clean = CoreEnv.build(System.getenv(), ctx.filesDir.absolutePath, ctx.cacheDir.absolutePath, caFile?.absolutePath)
                clear()
                putAll(clean)
            }
            if (cancelled) return Result.Failed("cancelled")
            val p = pb.start().also { proc = it }
            val watchdog = Thread {
                try { Thread.sleep(TIMEOUT_MS); p.destroy() } catch (_: InterruptedException) {}
            }.apply { isDaemon = true; start() }
            try {
                p.inputStream.bufferedReader().useLines { lines ->
                    for (line in lines) {
                        DanState.log(line)
                        parse(line)?.let { (outer, inner) -> return Result.Found(outer, inner) }
                    }
                }
            } finally {
                watchdog.interrupt()
                p.destroy()
                try { p.waitFor() } catch (_: InterruptedException) {}
                proc = null
            }
            return Result.Failed(if (cancelled) "cancelled" else "no hops found")
        } catch (e: Exception) {
            return Result.Failed(e.message ?: e.javaClass.simpleName)
        } finally {
            XrayExit.stop()
            running = false
        }
    }

    private fun freePort(host: String = "127.0.0.1"): Int {
        repeat(16) {
            val p = Loopback.randomPort()
            try {
                ServerSocket().use { it.bind(InetSocketAddress(host, p), 1) }
                return p
            } catch (_: Exception) {}
        }
        return Loopback.randomPort()
    }
}
