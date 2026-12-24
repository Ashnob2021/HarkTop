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

    @Test fun pingRequestIsGetNotHead() {
        // Regression: Cloudflare returns 404 for HEAD /cdn-cgi/trace, 200 for GET.
        val r = String(Trace.pingRequest(), Charsets.US_ASCII)
        assertEquals(true, r.startsWith("GET /cdn-cgi/trace HTTP/1.1\r\n"))
        assertEquals(true, r.contains("Connection: keep-alive\r\n"))
        assertEquals(true, r.endsWith("\r\n\r\n"))
    }

    @Test fun headerEnd() {
        val b = "HTTP/1.1 200 OK\r\nServer: cloudflare\r\n\r\nrest".toByteArray()
        assertEquals(b.size - 4, Trace.headerEnd(b))
        assertEquals(-1, Trace.headerEnd(b, 20))
        assertEquals(-1, Trace.headerEnd(ByteArray(0)))
    }

    @Test fun responseLengthContentLengthAndCoalescedNextReply() {
        val first = "HTTP/1.1 200 OK\r\nContent-Length: 5\r\n\r\nhello".toByteArray()
        val both = first + "HTTP/1.1 200 OK\r\nContent-Length: 0\r\n\r\n".toByteArray()
        assertEquals(first.size, Trace.responseLength(both, both.size))
        assertEquals(200, Trace.responseCode(both, first.size))
        assertEquals(-1, Trace.responseLength(first, first.size - 1))
        val notFound = "HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\n\r\n".toByteArray()
        assertEquals(notFound.size, Trace.responseLength(notFound, notFound.size))
        assertEquals(404, Trace.responseCode(notFound, notFound.size))
    }

    @Test fun responseLengthChunked() {
        val r = ("HTTP/1.1 200 OK\r\nTransfer-Encoding: chunked\r\n\r\n" +
            "5\r\nhello\r\n0\r\n\r\n").toByteArray()
        assertEquals(r.size, Trace.responseLength(r, r.size))
        assertEquals(-1, Trace.responseLength(r, r.size - 3))
        assertEquals(-2, Trace.responseLength("garbage\r\n\r\n".toByteArray(), 11))
    }

    @Test fun remainingAndStaleSession() {
        assertEquals(1500L, Ping.remainingMs(2_500_000_000L, 1_000_000_000L))
        assertEquals(0L, Ping.remainingMs(1_000L, 2_000_000_000L))
        assertEquals(true, Ping.isCurrent(3, 3, true))
        assertEquals(false, Ping.isCurrent(3, 4, true))
        assertEquals(false, Ping.isCurrent(3, 3, false))
    }
}
