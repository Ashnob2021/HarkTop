package com.hark.resolver.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket

class E2eTesterTest {

    @Test
    fun socksMessages() {
        assertArrayEquals(byteArrayOf(1, 2, 'u'.code.toByte(), '1'.code.toByte(), 1, 'p'.code.toByte()), E2eTester.userPassRequest("u1", "p"))
        val c = E2eTester.connectRequest("ab.c", 80)
        assertArrayEquals(byteArrayOf(5, 1, 0, 3, 4, 'a'.code.toByte(), 'b'.code.toByte(), '.'.code.toByte(), 'c'.code.toByte(), 0, 80), c)
        assertTrue(E2eTester.readSocksConnectResponse(ByteArrayInputStream(byteArrayOf(5, 0, 0, 1, 0, 0, 0, 0, 0, 0))))
        assertFalse(E2eTester.readSocksConnectResponse(ByteArrayInputStream(byteArrayOf(5, 5, 0, 1, 0, 0, 0, 0, 0, 0))))
        assertEquals(204, E2eTester.parseStatusLine("HTTP/1.1 204 No Content\r\n"))
        assertEquals(0, E2eTester.parseStatusLine("garbage"))
        assertEquals("1.2.3.4:53", E2eTester.formatDnsServer("1.2.3.4", 53, DnsTransport.UDP))
        assertEquals("tcp://1.2.3.4:53", E2eTester.formatDnsServer("1.2.3.4", 53, DnsTransport.TCP))
    }

    @Test
    fun publicKeyAndDomain() {
        assertTrue(TunnelProfile.isValidPublicKey("ab".repeat(32)))
        assertFalse(TunnelProfile.isValidPublicKey("ab".repeat(31)))
        assertFalse(TunnelProfile.isValidPublicKey("zz".repeat(32)))
        assertEquals("t.example.com", TunnelProfile.normalizeDomain(" T.Example.com. "))
        assertEquals(null, TunnelProfile.normalizeDomain("nodot"))
    }

    @Test
    fun toStringHidesSecrets() {
        val p = TunnelProfile("t.example.com", "ab".repeat(32), socksUser = "alice", socksPass = "secret")
        val s = p.toString()
        assertFalse(s.contains("secret") || s.contains("alice") || s.contains("abab") || s.contains("example"))
    }

    /**
     * Stands in for the Go client: listens on the requested port and plays
     * the remote SOCKS5 proxy (optionally with user/pass) plus an HTTP server.
     */
    private class FakeTunnel(private val user: String?, private val pass: String?, private val alive: Boolean = true) : TunnelFactory {
        override fun start(dnsServer: String, profile: TunnelProfile, listenAddr: String): TunnelClient {
            val port = listenAddr.substringAfterLast(':').toInt()
            val server = ServerSocket()
            server.bind(InetSocketAddress("127.0.0.1", port))
            val t = Thread {
                while (!server.isClosed) {
                    val s = try { server.accept() } catch (_: Exception) { break }
                    Thread { serve(s) }.start()
                }
            }
            t.isDaemon = true
            t.start()
            return object : TunnelClient {
                override val isRunning get() = alive
                override fun stop() = server.close()
            }
        }

        private fun serve(s: Socket) = s.use {
            val i = s.getInputStream(); val o = s.getOutputStream()
            val n = i.read().let { i.read() }
            val methods = ByteArray(n).also { i.read(it) }.map { it.toInt() }
            val want = if (user != null) 2 else 0
            if (want !in methods) { o.write(byteArrayOf(5, 0xff.toByte())); return }
            o.write(byteArrayOf(5, want.toByte()))
            if (want == 2) {
                i.read(); val u = String(ByteArray(i.read()).also { i.read(it) }); val p = String(ByteArray(i.read()).also { i.read(it) })
                val ok = u == user && p == pass
                o.write(byteArrayOf(1, if (ok) 0 else 1)); if (!ok) return
            }
            val head = ByteArray(5).also { i.read(it) }
            if (head[3].toInt() != 3) return
            i.read(ByteArray(head[4] + 2))
            o.write(byteArrayOf(5, 0, 0, 1, 0, 0, 0, 0, 0, 0))
            val req = StringBuilder()
            while (!req.endsWith("\r\n\r\n")) { val b = i.read(); if (b < 0) return; req.append(b.toChar()) }
            o.write("HTTP/1.1 204 No Content\r\n\r\n".toByteArray())
        }
    }

    private val p = TunnelProfile("t.example.com", "ab".repeat(32))

    @Test
    fun fastAndFullPass() {
        val t = E2eTester(FakeTunnel(null, null), testUrl = "http://example.invalid/generate_204")
        val fast = t.test("192.0.2.1", 53, p, full = false, timeoutMs = 5000)
        assertTrue(fast.success); assertEquals(E2ePhase.COMPLETED, fast.phase); assertFalse(fast.full)
        val full = t.test("192.0.2.1", 53, p, full = true, timeoutMs = 5000)
        assertTrue(full.success); assertEquals(204, full.httpStatus); assertTrue(full.full)
    }

    @Test
    fun credentialsAreChecked() {
        val t = E2eTester(FakeTunnel("u", "p"), testUrl = "http://example.invalid/")
        assertTrue(t.test("192.0.2.1", 53, p.copy(socksUser = "u", socksPass = "p"), full = true, timeoutMs = 5000).success)
        val bad = t.test("192.0.2.1", 53, p.copy(socksUser = "u", socksPass = "x"), full = false, timeoutMs = 5000)
        assertFalse(bad.success); assertEquals(E2eError.SOCKS_AUTH_REJECTED, bad.error)
        val none = t.test("192.0.2.1", 53, p, full = false, timeoutMs = 5000)
        assertFalse(none.success); assertEquals(E2ePhase.HANDSHAKE, none.phase)
    }

    @Test
    fun clientThatNeverRunsTimesOut() {
        val t = E2eTester(FakeTunnel(null, null, alive = false))
        val r = t.test("192.0.2.1", 53, p, full = false, timeoutMs = 600)
        assertFalse(r.success); assertEquals(E2eError.STARTUP_TIMEOUT, r.error)
    }

    @Test
    fun startFailureIsReported() {
        val t = E2eTester(TunnelFactory { _, _, _ -> throw IllegalStateException("bad key") })
        val r = t.test("192.0.2.1", 53, p, full = false, timeoutMs = 1000)
        assertFalse(r.success); assertEquals(E2eError.START_FAILED, r.error)
    }
}
