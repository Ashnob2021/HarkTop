package com.hark.dan.core

import org.junit.Assert.assertEquals
import org.junit.Test

class PingTest {
    @Test fun bands() {
        assertEquals(Ping.Quality.GOOD, Ping.quality(84))
        assertEquals(Ping.Quality.GOOD, Ping.quality(299))
        assertEquals(Ping.Quality.FAIR, Ping.quality(300))
        assertEquals(Ping.Quality.FAIR, Ping.quality(799))
        assertEquals(Ping.Quality.POOR, Ping.quality(800))
    }

    @Test fun bars() {
        assertEquals(4, Ping.bars(84))
        assertEquals(3, Ping.bars(200))
        assertEquals(2, Ping.bars(420))
        assertEquals(1, Ping.bars(1400))
    }

    @Test fun labels() {
        assertEquals("84 ms", Ping.label(84))
        assertEquals("999 ms", Ping.label(999))
        assertEquals("1.4 s", Ping.label(1400))
    }

    @Test fun headRequestKeepsAlive() {
        val r = String(Trace.headRequest(), Charsets.US_ASCII)
        assertEquals(true, r.startsWith("HEAD /cdn-cgi/trace HTTP/1.1\r\n"))
        assertEquals(true, r.contains("Connection: keep-alive\r\n"))
        assertEquals(true, r.endsWith("\r\n\r\n"))
    }

    @Test fun headerEnd() {
        val b = "HTTP/1.1 200 OK\r\nServer: cloudflare\r\n\r\nrest".toByteArray()
        assertEquals(b.size - 4, Trace.headerEnd(b))
        assertEquals(-1, Trace.headerEnd(b, 20))
        assertEquals(-1, Trace.headerEnd(ByteArray(0)))
    }

    @Test fun headReplyMustBeExact200() {
        val ok = "HTTP/1.1 200 OK\r\nServer: cloudflare\r\n\r\n".toByteArray()
        assertEquals(true, Trace.headReplyOk(ok, ok.size))
        val err = "HTTP/1.1 503 Service Unavailable\r\n\r\n".toByteArray()
        assertEquals(false, Trace.headReplyOk(err, err.size))
        val extra = ok + "x".toByteArray()
        assertEquals(false, Trace.headReplyOk(extra, extra.size))
        assertEquals(false, Trace.headReplyOk(ok, ok.size - 2))
    }

    @Test fun remainingAndStaleSession() {
        assertEquals(1500L, Ping.remainingMs(2_500_000_000L, 1_000_000_000L))
        assertEquals(0L, Ping.remainingMs(1_000L, 2_000_000_000L))
        assertEquals(true, Ping.isCurrent(3, 3, true))
        assertEquals(false, Ping.isCurrent(3, 4, true))
        assertEquals(false, Ping.isCurrent(3, 3, false))
    }
}
