package com.hark.dan.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TraceTest {

    private val body = """
        fl=123f45
        h=www.cloudflare.com
        ip=104.28.200.7
        ts=1765550000.123
        visit_scheme=https
        uag=DAN
        colo=FRA
        sliver=none
        http=http/1.1
        loc=DE
        tls=TLSv1.3
        sni=plaintext
        warp=on
        gateway=off
        rbi=off
        kex=X25519
    """.trimIndent() + "\n"

    @Test fun parsesTrace() {
        val t = Trace.parseTrace(body)!!
        assertEquals("104.28.200.7", t.ip)
        assertEquals("FRA", t.colo)
        assertEquals("DE", t.loc)
        assertEquals("on", t.warp)
        assertTrue(t.warpOn)
    }

    @Test fun traceWithoutIpIsNotASuccess() {
        assertNull(Trace.parseTrace("colo=FRA\nwarp=on\n"))
        assertNull(Trace.parseTrace("<html>blocked</html>"))
        assertNull(Trace.parseTrace("ip=\n"))
    }

    @Test fun warpOffIsReported() {
        assertFalse(Trace.parseTrace("ip=1.2.3.4\nwarp=off\n")!!.warpOn)
        assertTrue(Trace.parseTrace("ip=1.2.3.4\nwarp=plus\n")!!.warpOn)
    }

    @Test fun parsesHttpResponse() {
        val raw = ("HTTP/1.1 200 OK\r\nContent-Type: text/plain\r\nConnection: close\r\n\r\n$body").toByteArray()
        val (code, b) = Trace.parseHttp(raw)!!
        assertEquals(200, code)
        assertEquals("104.28.200.7", Trace.parseTrace(b)!!.ip)
        assertEquals(403, Trace.parseHttp("HTTP/1.0 403 Forbidden\r\n\r\nno".toByteArray())!!.first)
        assertNull(Trace.parseHttp("garbage".toByteArray()))
        assertNull(Trace.parseHttp("SSH-2.0\r\n\r\n".toByteArray()))
    }

    @Test fun httpRequestIsHttp10WithHost() {
        val r = String(Trace.httpRequest(), Charsets.US_ASCII)
        assertTrue(r.startsWith("GET /cdn-cgi/trace HTTP/1.0\r\n"))
        assertTrue(r.contains("\r\nHost: www.cloudflare.com\r\n"))
        assertTrue(r.endsWith("\r\n\r\n"))
    }

    @Test fun socksBytes() {
        assertArrayEquals(byteArrayOf(5, 1, 0), Trace.socksGreeting())
        val c = Trace.socksConnect("www.cloudflare.com", 443)
        assertArrayEquals(byteArrayOf(5, 1, 0, 3, 18), c.copyOfRange(0, 5))
        assertEquals("www.cloudflare.com", String(c, 5, 18, Charsets.US_ASCII))
        assertEquals(0x01, c[c.size - 2].toInt() and 0xff)
        assertEquals(0xBB, c[c.size - 1].toInt() and 0xff)
        assertEquals(5 + 18 + 2, c.size)
    }

    @Test fun socksReplyLengths() {
        assertEquals(6, Trace.socksReplyAddrLen(1))
        assertEquals(18, Trace.socksReplyAddrLen(4))
        assertEquals(1 + 10 + 2, Trace.socksReplyAddrLen(3, 10))
        assertEquals(-1, Trace.socksReplyAddrLen(9))
        assertEquals("connection refused", Trace.socksReplyMessage(5))
    }

    @Test fun hevConfigPointsAtTheSessionProxy() {
        val y = HevConfig.yaml("127.45.6.78", 43117)
        assertTrue(y.contains("socks5:\n  port: 43117\n  address: '127.45.6.78'\n  udp: 'udp'\n"))
        assertTrue(y.contains("tunnel:\n  mtu: 8500\n"))
    }
}
