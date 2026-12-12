package com.hark.dan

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

    fun trace(socksHost: String, socksPort: Int, timeoutMs: Int = 10_000): TraceInfo {
        val raw = Socket()
        try {
            raw.soTimeout = timeoutMs
            raw.connect(InetSocketAddress(java.net.InetAddress.getByAddress(ipv4Bytes(socksHost)), socksPort), timeoutMs)
            val out = raw.getOutputStream()
            val inp = DataInputStream(raw.getInputStream())

            out.write(Trace.socksGreeting()); out.flush()
            val method = ByteArray(2).also { inp.readFully(it) }
            if (method[0].toInt() != 5 || method[1].toInt() != 0) throw ProbeException("SOCKS5 refused the no-auth method")

            out.write(Trace.socksConnect(Trace.HOST, Trace.PORT)); out.flush()
            val head = ByteArray(4).also { inp.readFully(it) }
            val rep = head[1].toInt() and 0xff
            if (head[0].toInt() != 5) throw ProbeException("not a SOCKS5 reply")
            if (rep != 0) throw ProbeException("SOCKS5 connect: ${Trace.socksReplyMessage(rep)}")
            val atyp = head[3].toInt() and 0xff
            val domainLen = if (atyp == 3) inp.readUnsignedByte() else 0
            val skip = Trace.socksReplyAddrLen(atyp, domainLen)
            if (skip < 0) throw ProbeException("SOCKS5 reply address type $atyp")
            inp.readFully(ByteArray(if (atyp == 3) skip - 1 else skip))

            val tls = (SSLSocketFactory.getDefault() as SSLSocketFactory)
                .createSocket(raw, Trace.HOST, Trace.PORT, true) as SSLSocket
            tls.soTimeout = timeoutMs
            // Certificate chain and host name both checked during the handshake.
            tls.sslParameters = tls.sslParameters.apply { endpointIdentificationAlgorithm = "HTTPS" }
            tls.startHandshake()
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
}
