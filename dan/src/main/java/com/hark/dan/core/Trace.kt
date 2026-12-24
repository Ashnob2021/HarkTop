package com.hark.dan.core

import java.io.ByteArrayOutputStream

/** What https://www.cloudflare.com/cdn-cgi/trace said about the exit. */
data class TraceInfo(val ip: String, val colo: String, val loc: String, val warp: String) {
    val warpOn: Boolean get() = warp == "on" || warp == "plus"
}

/** The pure parts of the end-to-end check: SOCKS5 bytes, the HTTP request and the reply parsing. */
object Trace {
    const val HOST = "www.cloudflare.com"
    const val PATH = "/cdn-cgi/trace"
    const val PORT = 443

    /** HTTP/1.0 so the body arrives whole, never chunked, and the server closes after it. */
    fun httpRequest(host: String = HOST, path: String = PATH): ByteArray =
        ("GET $path HTTP/1.0\r\nHost: $host\r\nUser-Agent: DAN\r\nAccept: */*\r\nConnection: close\r\n\r\n")
            .toByteArray(Charsets.US_ASCII)

    /**
     * HTTP/1.1 GET that keeps the connection open, so several can be timed on one
     * TLS session. This must be GET, not HEAD: Cloudflare answers HEAD on
     * /cdn-cgi/trace with 404 even though GET returns the trace with 200.
     */
    fun pingRequest(host: String = HOST, path: String = PATH): ByteArray =
        ("GET $path HTTP/1.1\r\nHost: $host\r\nUser-Agent: DAN\r\nAccept: */*\r\nConnection: keep-alive\r\n\r\n")
            .toByteArray(Charsets.US_ASCII)

    /** Index just past the blank line that ends the HTTP headers in [buf] (first [len] bytes), or -1. */
    fun headerEnd(buf: ByteArray, len: Int = buf.size): Int {
        var i = 3
        while (i < len) {
            if (buf[i] == '\n'.code.toByte() && buf[i - 1] == '\r'.code.toByte() &&
                buf[i - 2] == '\n'.code.toByte() && buf[i - 3] == '\r'.code.toByte()
            ) return i + 1
            i++
        }
        return -1
    }

    /**
     * Total bytes of one complete HTTP response at the start of [buf], or -1 when
     * more bytes are needed and -2 when the framing is not usable for keep-alive.
     * Supports Content-Length and chunked bodies; extra bytes after the returned
     * length belong to the next response and are left for the caller to keep.
     */
    fun responseLength(buf: ByteArray, len: Int): Int {
        val headEnd = headerEnd(buf, len)
        if (headEnd < 0) return -1
        val head = String(buf, 0, headEnd, Charsets.US_ASCII)
        val lines = head.split("\r\n")
        val status = lines.firstOrNull()?.split(' ') ?: return -2
        if (status.size < 2 || !status[0].startsWith("HTTP/") || status[1].toIntOrNull() == null) return -2
        val headers = lines.drop(1).mapNotNull {
            val i = it.indexOf(':')
            if (i <= 0) null else it.substring(0, i).trim().lowercase() to it.substring(i + 1).trim().lowercase()
        }
        if (headers.any { it.first == "transfer-encoding" && it.second.contains("chunked") }) {
            var pos = headEnd
            while (true) {
                val lineEnd = indexOfCrlf(buf, pos, len)
                if (lineEnd < 0) return -1
                val size = String(buf, pos, lineEnd - pos, Charsets.US_ASCII)
                    .substringBefore(';').trim().toIntOrNull(16) ?: return -2
                if (size < 0) return -2
                pos = lineEnd + 2
                if (size == 0) {
                    // Optional trailers end at the first empty line.
                    while (true) {
                        val trailerEnd = indexOfCrlf(buf, pos, len)
                        if (trailerEnd < 0) return -1
                        if (trailerEnd == pos) return pos + 2
                        pos = trailerEnd + 2
                    }
                }
                if (len < pos + size + 2) return -1
                if (buf[pos + size] != '\r'.code.toByte() || buf[pos + size + 1] != '\n'.code.toByte()) return -2
                pos += size + 2
            }
        }
        val lengths = headers.filter { it.first == "content-length" }.map { it.second.toIntOrNull() }
        if (lengths.isEmpty() || lengths.any { it == null || it < 0 } || lengths.distinct().size != 1) return -2
        val total = headEnd + lengths.first()!!
        return if (len >= total) total else -1
    }

    private fun indexOfCrlf(buf: ByteArray, from: Int, len: Int): Int {
        var i = from
        while (i + 1 < len) {
            if (buf[i] == '\r'.code.toByte() && buf[i + 1] == '\n'.code.toByte()) return i
            i++
        }
        return -1
    }

    /** Status code of a complete response whose [responseLength] is [len], or null. */
    fun responseCode(buf: ByteArray, len: Int): Int? {
        if (headerEnd(buf, len) < 0) return null
        val status = String(buf, 0, len, Charsets.US_ASCII).substringBefore("\r\n").split(' ')
        return if (status.size >= 2 && status[0].startsWith("HTTP/")) status[1].toIntOrNull() else null
    }

    /** SOCKS5 greeting: version 5, one method, "no authentication". */
    fun socksGreeting(): ByteArray = byteArrayOf(5, 1, 0)

    /** SOCKS5 CONNECT to a domain name (ATYP 3), so the name is resolved at the exit. */
    fun socksConnect(host: String, port: Int): ByteArray {
        val name = host.toByteArray(Charsets.US_ASCII)
        require(name.size in 1..255) { "host name length" }
        val b = ByteArrayOutputStream()
        b.write(byteArrayOf(5, 1, 0, 3))
        b.write(name.size)
        b.write(name)
        b.write((port shr 8) and 0xff)
        b.write(port and 0xff)
        return b.toByteArray()
    }

    /** Length of the bound address that follows a SOCKS5 reply header, or -1 for an unknown ATYP. */
    fun socksReplyAddrLen(atyp: Int, domainLen: Int = 0): Int = when (atyp) {
        1 -> 4 + 2
        4 -> 16 + 2
        3 -> 1 + domainLen + 2
        else -> -1
    }

    fun socksReplyMessage(code: Int): String = when (code) {
        0 -> "succeeded"
        1 -> "general failure"
        2 -> "not allowed by ruleset"
        3 -> "network unreachable"
        4 -> "host unreachable"
        5 -> "connection refused"
        6 -> "TTL expired"
        7 -> "command not supported"
        8 -> "address type not supported"
        else -> "error $code"
    }

    /** Splits a raw HTTP response into status code and body; null if it is not HTTP. */
    fun parseHttp(raw: ByteArray): Pair<Int, String>? {
        val text = String(raw, Charsets.UTF_8)
        val headerEnd = text.indexOf("\r\n\r\n")
        if (headerEnd < 0) return null
        val status = text.substringBefore("\r\n").split(' ')
        if (status.size < 2 || !status[0].startsWith("HTTP/")) return null
        val code = status[1].toIntOrNull() ?: return null
        return code to text.substring(headerEnd + 4)
    }

    /** Parses the key=value body of cdn-cgi/trace; null when it has no ip. */
    fun parseTrace(body: String): TraceInfo? {
        val kv = body.lineSequence()
            .map { it.trim() }
            .filter { it.contains('=') }
            .associate { it.substringBefore('=') to it.substringAfter('=') }
        val ip = kv["ip"]?.takeIf { it.isNotEmpty() } ?: return null
        return TraceInfo(ip = ip, colo = kv["colo"].orEmpty(), loc = kv["loc"].orEmpty(), warp = kv["warp"].orEmpty())
    }
}
