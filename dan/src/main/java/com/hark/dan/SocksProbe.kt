package com.hark.dan

import com.hark.dan.core.Ping
import com.hark.dan.core.Trace
import com.hark.dan.core.TraceInfo
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory

/**
 * The end-to-end check DAN waits for before it says "connected": a real HTTPS
 * request to https://www.cloudflare.com/cdn-cgi/trace through the core's SOCKS5
 * proxy, with the name resolved at the exit (SOCKS5 ATYP domain), the TLS
 * certificate and host name verified, and the exit's ip/colo read from the reply.
 * DAN's own sockets are outside the VPN, so this goes core -> tunnel -> internet.
 */
object SocksProbe {

    class ProbeException(msg: String) : IOException(msg)

    /** The loopback literal as bytes, so no resolver is ever asked. */
    private fun ipv4Bytes(host: String): ByteArray {
        val p = host.split('.').map { it.toInt() }
        require(p.size == 4 && p.all { it in 0..255 }) { "not an IPv4 literal: $host" }
        return ByteArray(4) { p[it].toByte() }
    }

    /** Milliseconds left, or a timeout error when the overall deadline has passed. */
    private fun remaining(deadlineNanos: Long): Int {
        val ms = Ping.remainingMs(deadlineNanos, System.nanoTime())
        if (ms <= 0) throw ProbeException("timed out")
        return ms.toInt()
    }

    /**
     * SOCKS5 CONNECT to [Trace.HOST] through the core, then a verified TLS session on top.
     * Every stage shares one overall [deadlineNanos]; caller closes [raw].
     */
    private fun openTls(raw: Socket, socksHost: String, socksPort: Int, deadlineNanos: Long): SSLSocket {
        raw.soTimeout = remaining(deadlineNanos)
        raw.connect(InetSocketAddress(java.net.InetAddress.getByAddress(ipv4Bytes(socksHost)), socksPort), remaining(deadlineNanos))
        val out = raw.getOutputStream()
        val inp = DataInputStream(raw.getInputStream())

        out.write(Trace.socksGreeting()); out.flush()
        raw.soTimeout = remaining(deadlineNanos)
        val method = ByteArray(2).also { inp.readFully(it) }
        if (method[0].toInt() != 5 || method[1].toInt() != 0) throw ProbeException("SOCKS5 refused the no-auth method")

        out.write(Trace.socksConnect(Trace.HOST, Trace.PORT)); out.flush()
        raw.soTimeout = remaining(deadlineNanos)
        val head = ByteArray(4).also { inp.readFully(it) }
        val rep = head[1].toInt() and 0xff
        if (head[0].toInt() != 5) throw ProbeException("not a SOCKS5 reply")
        if (rep != 0) throw ProbeException("SOCKS5 connect: ${Trace.socksReplyMessage(rep)}")
        val atyp = head[3].toInt() and 0xff
        val domainLen = if (atyp == 3) inp.readUnsignedByte() else 0
        val skip = Trace.socksReplyAddrLen(atyp, domainLen)
        if (skip < 0) throw ProbeException("SOCKS5 reply address type $atyp")
        raw.soTimeout = remaining(deadlineNanos)
        inp.readFully(ByteArray(if (atyp == 3) skip - 1 else skip))

        val tls = (SSLSocketFactory.getDefault() as SSLSocketFactory)
            .createSocket(raw, Trace.HOST, Trace.PORT, true) as SSLSocket
        tls.soTimeout = remaining(deadlineNanos)
        // Certificate chain and host name both checked during the handshake.
        tls.sslParameters = tls.sslParameters.apply { endpointIdentificationAlgorithm = "HTTPS" }
        tls.startHandshake()
        return tls
    }

    fun trace(socksHost: String, socksPort: Int, timeoutMs: Int = 10_000): TraceInfo {
        val raw = Socket()
        try {
            val tls = openTls(raw, socksHost, socksPort, System.nanoTime() + timeoutMs * 1_000_000L)
            tls.outputStream.apply { write(Trace.httpRequest()); flush() }
            val buf = ByteArrayOutputStream()
            val chunk = ByteArray(4096)
            val ins = tls.inputStream
            while (buf.size() < 64 * 1024) {
                val n = ins.read(chunk)
                if (n < 0) break
                buf.write(chunk, 0, n)
            }
            tls.close()
            val (code, body) = Trace.parseHttp(buf.toByteArray()) ?: throw ProbeException("no HTTP reply")
            if (code != 200) throw ProbeException("HTTP $code")
            return Trace.parseTrace(body) ?: throw ProbeException("trace reply had no ip")
        } finally {
            try { raw.close() } catch (_: IOException) {}
        }
    }

    /**
     * Round trip through the tunnel in milliseconds: the TLS session is set up first
     * (not timed), then [samples] GET trace requests go over it one after another and the
     * fastest reply counts. That is one request out and one reply back through the
     * core, the same path every app's traffic takes, without the handshake's extra trips.
     * The whole test shares one overall deadline of [totalTimeoutMs]; [onSocket] hands
     * the caller the socket so cancelling can close it and unblock a stuck read.
     */
    fun latency(
        socksHost: String, socksPort: Int, samples: Int = 3, totalTimeoutMs: Int = 9_000,
        onSocket: (Socket) -> Unit = {},
    ): Long {
        val raw = Socket()
        onSocket(raw)
        val deadline = System.nanoTime() + totalTimeoutMs * 1_000_000L
        try {
            val tls = openTls(raw, socksHost, socksPort, deadline)
            val out = tls.outputStream
            val ins = tls.inputStream
            val buf = ByteArray(8192)
            var buffered = 0 // bytes already read that belong to the next reply
            var best = Long.MAX_VALUE
            for (i in 0 until samples.coerceAtLeast(1)) {
                try {
                    val t0 = System.nanoTime()
                    out.write(Trace.pingRequest()); out.flush()
                    var responseLen = Trace.responseLength(buf, buffered)
                    while (responseLen == -1) {
                        if (buffered == buf.size) throw ProbeException("reply too long")
                        tls.soTimeout = remaining(deadline)
                        val n = ins.read(buf, buffered, buf.size - buffered)
                        if (n < 0) throw ProbeException("connection closed")
                        buffered += n
                        responseLen = Trace.responseLength(buf, buffered)
                    }
                    if (responseLen < 0) throw ProbeException("bad ping reply framing")
                    val ms = (System.nanoTime() - t0) / 1_000_000
                    if (Trace.responseCode(buf, responseLen) != 200) throw ProbeException("bad ping reply")
                    if (ms < best) best = ms
                    // Keep any coalesced bytes: they are the start of the next reply.
                    buffered -= responseLen
                    if (buffered > 0) System.arraycopy(buf, responseLen, buf, 0, buffered)
                } catch (e: IOException) {
                    // The server may close after a reply; one good sample is enough.
                    if (best == Long.MAX_VALUE) throw e else break
                }
            }
            try { tls.close() } catch (_: IOException) {}
            return best
        } finally {
            try { raw.close() } catch (_: IOException) {}
        }
    }
}
