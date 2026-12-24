package com.hark.dan

import java.io.IOException
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class SocksProbeTest {

    /** A SOCKS server that answers the greeting, then stalls forever. */
    private fun stallingSocks(): ServerSocket {
        val server = ServerSocket(0)
        Thread {
            try {
                server.accept().use { s ->
                    val inp = s.getInputStream()
                    val buf = ByteArray(64)
                    inp.read(buf) // greeting
                    s.getOutputStream().apply { write(byteArrayOf(5, 0)); flush() }
                    Thread.sleep(30_000)
                }
            } catch (_: Exception) {}
        }.apply { isDaemon = true }.start()
        return server
    }

    @Test fun latencyHonoursOverallTimeout() {
        stallingSocks().use { server ->
            val t0 = System.nanoTime()
            try {
                SocksProbe.latency("127.0.0.1", server.localPort, totalTimeoutMs = 700)
                fail("expected a timeout")
            } catch (_: IOException) {}
            val tookMs = (System.nanoTime() - t0) / 1_000_000
            assertTrue("took ${tookMs}ms", tookMs < 4_000)
        }
    }

    @Test fun closingTheSocketUnblocksLatency() {
        stallingSocks().use { server ->
            val sock = AtomicReference<Socket?>()
            val done = AtomicReference(false)
            val th = Thread {
                try {
                    SocksProbe.latency("127.0.0.1", server.localPort, totalTimeoutMs = 30_000,
                        onSocket = { sock.set(it) })
                } catch (_: Exception) {}
                done.set(true)
            }.apply { isDaemon = true }
            th.start()
            Thread.sleep(500)
            sock.get()?.close()
            th.join(4_000)
            assertTrue("latency thread still blocked", done.get())
        }
    }
}
