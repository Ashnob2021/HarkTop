// Ported from SlipNet by anonvector, AGPL-3.0
// (app/src/main/java/app/slipnet/data/repository/ResolverScannerRepositoryImpl.kt:
// testResolverDnsttIsolated, warmupDnsttTunnel, tryWarmupHandshake, warmupSshTunnel,
// performHttpThroughSocks, performSocksAuth, readSocksConnectResponse, findFreePort).
// Coroutines replaced by plain blocking calls with explicit deadlines; the Go
// client is reached through [TunnelFactory] so the same code runs in JVM tests.
package com.hark.resolver.core

import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean

/** A running tunnel client (the Go DnsttClient on Android). */
interface TunnelClient {
    val isRunning: Boolean
    fun stop()
}

/** Starts a tunnel client that sends its DNS to [dnsServer] and listens on [listenAddr]. */
fun interface TunnelFactory {
    @Throws(Exception::class)
    fun start(dnsServer: String, profile: TunnelProfile, listenAddr: String): TunnelClient
}

enum class E2ePhase { TUNNEL_SETUP, HANDSHAKE, HTTP_REQUEST, COMPLETED }

enum class E2eError {
    START_FAILED,
    STARTUP_TIMEOUT,
    HANDSHAKE_FAILED,
    SOCKS_AUTH_REJECTED,
    SOCKS_AUTH_FAILED,
    SOCKS_CONNECT_FAILED,
    HTTP_FAILED,
    HTTP_STATUS,
    TIMEOUT,
    STOPPED,
}

data class E2eResult(
    val success: Boolean,
    val phase: E2ePhase,
    val error: E2eError? = null,
    /** Free text from the failing call (an exception message); never contains profile values. */
    val detail: String? = null,
    /** Start of the client until the SOCKS greet (or SSH banner) came back through the tunnel. */
    val handshakeMs: Long = 0,
    /** Full mode only: HEAD request sent until the status line came back. */
    val httpMs: Long = 0,
    val httpStatus: Int = 0,
    val totalMs: Long = 0,
    val full: Boolean = false,
)

/**
 * End-to-end test of one resolver: start a private tunnel client on a free
 * local port that uses only this resolver, wait for it, then prove data
 * flows both ways. Fast mode: a SOCKS5 greeting (with user/pass when the
 * profile has them) answered by the remote proxy through the tunnel. Full
 * mode: additionally a SOCKS5 CONNECT and an HTTP HEAD through it.
 *
 * Each call owns its own client, so calls can run in parallel.
 */
class E2eTester(
    private val factory: TunnelFactory,
    private val testUrl: String = DEFAULT_TEST_URL,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000 },
) {

    fun test(
        resolverHost: String,
        resolverPort: Int,
        profile: TunnelProfile,
        full: Boolean,
        timeoutMs: Long = DEFAULT_TIMEOUT_MS,
        stop: AtomicBoolean = AtomicBoolean(false),
        onPhase: (E2ePhase) -> Unit = {},
    ): E2eResult {
        val start = clock()
        fun elapsed() = clock() - start
        fun remaining() = timeoutMs - elapsed()
        fun fail(phase: E2ePhase, error: E2eError, detail: String? = null, handshakeMs: Long = 0) =
            E2eResult(false, phase, error, detail, handshakeMs = handshakeMs, totalMs = elapsed(), full = full)

        val port = findFreePort()
        var client: TunnelClient? = null
        try {
            // Phase 1: start the tunnel client.
            onPhase(E2ePhase.TUNNEL_SETUP)
            val dnsServer = formatDnsServer(resolverHost, resolverPort, profile.transport)
            val started = try {
                factory.start(dnsServer, profile, "127.0.0.1:$port")
            } catch (e: Exception) {
                return fail(E2ePhase.TUNNEL_SETUP, E2eError.START_FAILED, e.message)
            }
            client = started

            // Phase 2: wait until it reports running (at most 10 s).
            val readyDeadline = clock() + minOf(remaining(), 10_000L)
            var running = false
            while (clock() < readyDeadline) {
                if (stop.get()) return fail(E2ePhase.TUNNEL_SETUP, E2eError.STOPPED)
                if (started.isRunning) { running = true; break }
                Thread.sleep(100)
            }
            if (!running) return fail(E2ePhase.TUNNEL_SETUP, E2eError.STARTUP_TIMEOUT)

            // Phase 2b: warm-up through Noise/KCP/smux and the remote proxy.
            onPhase(E2ePhase.HANDSHAKE)
            if (remaining() <= 0) return fail(E2ePhase.HANDSHAKE, E2eError.TIMEOUT)
            val warm = if (profile.ssh) {
                if (warmupSshTunnel(port, remaining())) WarmupOutcome.OK else WarmupOutcome.OTHER_ERROR
            } else {
                warmupDnsttTunnel(port, remaining(), profile.socksUser, profile.socksPass)
            }
            if (stop.get()) return fail(E2ePhase.HANDSHAKE, E2eError.STOPPED)
            when (warm) {
                WarmupOutcome.OK -> {}
                WarmupOutcome.AUTH_FAILED -> return fail(E2ePhase.HANDSHAKE, E2eError.SOCKS_AUTH_REJECTED)
                else -> return fail(E2ePhase.HANDSHAKE, if (remaining() <= 0) E2eError.TIMEOUT else E2eError.HANDSHAKE_FAILED)
            }
            val handshakeMs = elapsed()

            // Fast mode: the handshake already proved bidirectional data flow.
            if (!full) return E2eResult(true, E2ePhase.COMPLETED, handshakeMs = handshakeMs, totalMs = elapsed(), full = false)

            // Phase 3: full verification.
            onPhase(E2ePhase.HTTP_REQUEST)
            if (remaining() <= 0) return fail(E2ePhase.HTTP_REQUEST, E2eError.TIMEOUT, handshakeMs = handshakeMs)
            if (profile.ssh) {
                // No SSH client here: a second banner read through a fresh stream is the check.
                val t0 = clock()
                val ok = warmupSshTunnel(port, remaining())
                val ms = clock() - t0
                return if (ok) E2eResult(true, E2ePhase.COMPLETED, handshakeMs = handshakeMs, httpMs = ms, totalMs = elapsed(), full = true)
                else fail(E2ePhase.HTTP_REQUEST, E2eError.HTTP_FAILED, "ssh banner", handshakeMs)
            }
            val http = performHttpThroughSocks(port, profile, testUrl, remaining())
            return E2eResult(
                success = http.success,
                phase = E2ePhase.COMPLETED,
                error = http.error,
                detail = http.detail,
                handshakeMs = handshakeMs,
                httpMs = http.latencyMs,
                httpStatus = http.statusCode,
                totalMs = elapsed(),
                full = true,
            )
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            return fail(E2ePhase.TUNNEL_SETUP, E2eError.STOPPED)
        } catch (e: Exception) {
            return fail(E2ePhase.TUNNEL_SETUP, E2eError.START_FAILED, e.message)
        } finally {
            try { client?.stop() } catch (_: Exception) {}
        }
    }

    internal enum class WarmupOutcome { OK, AUTH_FAILED, METHOD_MISMATCH, OTHER_ERROR }

    internal data class HttpResult(
        val success: Boolean = false,
        val statusCode: Int = 0,
        val latencyMs: Long = 0,
        val error: E2eError? = null,
        val detail: String? = null,
    )

    /**
     * With credentials, first insist on user/pass (method 0x02 only) so wrong
     * credentials cannot pass on a server that accepts either; rejected
     * credentials fail. When the server does not offer user/pass, fall back
     * to a no-auth greeting.
     */
    internal fun warmupDnsttTunnel(port: Int, timeoutMs: Long, username: String?, password: String?): WarmupOutcome {
        val hasAuth = !username.isNullOrBlank() && !password.isNullOrBlank()
        if (hasAuth) {
            when (val o = tryWarmupHandshake(port, timeoutMs, true, username, password)) {
                WarmupOutcome.OK, WarmupOutcome.AUTH_FAILED -> return o
                WarmupOutcome.METHOD_MISMATCH, WarmupOutcome.OTHER_ERROR -> {}
            }
        }
        return tryWarmupHandshake(port, timeoutMs, false, null, null)
    }

    /**
     * One greeting on a fresh connection, offering exactly one method. Skips
     * CONNECT on purpose: the greeting alone round-trips through the tunnel
     * and the remote proxy, without depending on remote DNS or the internet.
     */
    internal fun tryWarmupHandshake(port: Int, timeoutMs: Long, offerUserPass: Boolean, username: String?, password: String?): WarmupOutcome {
        var sock: Socket? = null
        return try {
            val t = timeoutMs.toInt().coerceAtLeast(1)
            sock = Socket()
            sock.connect(InetSocketAddress("127.0.0.1", port), t)
            sock.soTimeout = t
            val input = sock.getInputStream()
            val output = sock.getOutputStream()
            val method: Byte = if (offerUserPass) 0x02 else 0x00
            output.write(byteArrayOf(0x05, 0x01, method))
            output.flush()
            val greet = ByteArray(2)
            input.readFully(greet)
            if (greet[0] != 0x05.toByte()) return WarmupOutcome.OTHER_ERROR
            val chosen = greet[1].toInt() and 0xff
            if (chosen == 0xff) return WarmupOutcome.METHOD_MISMATCH
            if (chosen != method.toInt()) return WarmupOutcome.OTHER_ERROR
            if (offerUserPass) {
                output.write(userPassRequest(username!!, password!!))
                output.flush()
                val resp = ByteArray(2)
                input.readFully(resp)
                if (resp[1] != 0x00.toByte()) return WarmupOutcome.AUTH_FAILED
            }
            WarmupOutcome.OK
        } catch (_: Exception) {
            WarmupOutcome.OTHER_ERROR
        } finally {
            try { sock?.close() } catch (_: Exception) {}
        }
    }

    /** SSH variants forward raw TCP to an SSH server: its banner is the proof. */
    internal fun warmupSshTunnel(port: Int, timeoutMs: Long): Boolean {
        var sock: Socket? = null
        return try {
            val t = timeoutMs.toInt().coerceAtLeast(1)
            sock = Socket()
            sock.connect(InetSocketAddress("127.0.0.1", port), t)
            sock.soTimeout = t
            val buf = ByteArray(256)
            val n = sock.getInputStream().read(buf)
            n > 4 && String(buf, 0, 4, Charsets.US_ASCII) == "SSH-"
        } catch (_: Exception) {
            false
        } finally {
            try { sock?.close() } catch (_: Exception) {}
        }
    }

    internal fun performHttpThroughSocks(port: Int, profile: TunnelProfile, testUrl: String, remainingMs: Long): HttpResult {
        val t = remainingMs.toInt()
        if (t <= 0) return HttpResult(error = E2eError.TIMEOUT)
        var socket: Socket? = null
        return try {
            val url = URL(testUrl)
            val host = url.host
            val dstPort = if (url.port != -1) url.port else if (url.protocol == "https") 443 else 80
            val path = if (url.path.isNullOrBlank()) "/" else url.path
            socket = Socket()
            socket.connect(InetSocketAddress("127.0.0.1", port), t)
            socket.soTimeout = t
            val input = socket.getInputStream()
            val output = socket.getOutputStream()
            if (!performSocksAuth(input, output, profile.socksUser, profile.socksPass)) {
                return HttpResult(error = E2eError.SOCKS_AUTH_FAILED)
            }
            output.write(connectRequest(host, dstPort))
            output.flush()
            if (!readSocksConnectResponse(input)) return HttpResult(error = E2eError.SOCKS_CONNECT_FAILED)
            val httpStart = clock()
            output.write("HEAD $path HTTP/1.1\r\nHost: $host\r\nConnection: close\r\n\r\n".toByteArray(Charsets.US_ASCII))
            output.flush()
            val line = StringBuilder()
            while (true) {
                val b = input.read()
                if (b == -1) break
                line.append(b.toChar())
                if (line.endsWith("\r\n") || line.length > 512) break
            }
            val latency = clock() - httpStart
            val status = parseStatusLine(line.toString())
            if (status in 200..399) HttpResult(true, status, latency)
            else HttpResult(false, status, latency, if (status == 0) E2eError.HTTP_FAILED else E2eError.HTTP_STATUS)
        } catch (e: Exception) {
            HttpResult(error = E2eError.HTTP_FAILED, detail = e.message)
        } finally {
            try { socket?.close() } catch (_: Exception) {}
        }
    }

    /**
     * Offers both no-auth and user/pass when there are credentials, so a
     * credentialed profile against a no-auth proxy (or the other way round)
     * still passes the greeting when the tunnel itself is fine.
     */
    internal fun performSocksAuth(input: InputStream, output: OutputStream, username: String?, password: String?): Boolean {
        val hasAuth = !username.isNullOrBlank() && !password.isNullOrBlank()
        output.write(if (hasAuth) byteArrayOf(0x05, 0x02, 0x00, 0x02) else byteArrayOf(0x05, 0x01, 0x00))
        output.flush()
        val greet = ByteArray(2)
        input.readFully(greet)
        if (greet[0] != 0x05.toByte() || (greet[1].toInt() and 0xff) == 0xff) return false
        if ((greet[1].toInt() and 0xff) == 0x02) {
            if (!hasAuth) return false
            output.write(userPassRequest(username!!, password!!))
            output.flush()
            val resp = ByteArray(2)
            input.readFully(resp)
            if (resp[1] != 0x00.toByte()) return false
        }
        return true
    }

    companion object {
        const val DEFAULT_TEST_URL = "http://www.gstatic.com/generate_204"
        const val DEFAULT_TIMEOUT_MS = 15_000L
        /** SlipNet's maxE2eConcurrency for dnstt / NoizDNS. */
        const val MAX_CONCURRENCY = 10

        fun findFreePort(): Int = ServerSocket(0).use { it.localPort }

        /** The Go client's address syntax: "ip:port" is UDP, "tcp://ip:port" is TCP. */
        fun formatDnsServer(host: String, port: Int, transport: DnsTransport) = when (transport) {
            DnsTransport.UDP -> "$host:$port"
            DnsTransport.TCP -> "tcp://$host:$port"
        }

        /** RFC 1929 sub-negotiation. */
        fun userPassRequest(username: String, password: String): ByteArray {
            val u = username.toByteArray(Charsets.UTF_8)
            val p = password.toByteArray(Charsets.UTF_8)
            require(u.size in 1..255 && p.size in 1..255) { "credential length" }
            val out = ByteArray(3 + u.size + p.size)
            out[0] = 0x01
            out[1] = u.size.toByte()
            System.arraycopy(u, 0, out, 2, u.size)
            out[2 + u.size] = p.size.toByte()
            System.arraycopy(p, 0, out, 3 + u.size, p.size)
            return out
        }

        /** SOCKS5 CONNECT with a domain-name address. */
        fun connectRequest(host: String, port: Int): ByteArray {
            val d = host.toByteArray(Charsets.US_ASCII)
            val out = ByteArray(7 + d.size)
            out[0] = 0x05; out[1] = 0x01; out[2] = 0x00; out[3] = 0x03
            out[4] = d.size.toByte()
            System.arraycopy(d, 0, out, 5, d.size)
            out[5 + d.size] = (port shr 8).toByte()
            out[6 + d.size] = (port and 0xff).toByte()
            return out
        }

        fun readSocksConnectResponse(input: InputStream): Boolean {
            val head = ByteArray(4)
            input.readFully(head)
            if (head[1] != 0x00.toByte()) return false
            when (head[3].toInt() and 0xff) {
                0x01 -> input.readFully(ByteArray(6))
                0x03 -> { val l = input.read(); if (l < 0) throw IOException("eof"); input.readFully(ByteArray(l + 2)) }
                0x04 -> input.readFully(ByteArray(18))
            }
            return true
        }

        fun parseStatusLine(line: String): Int = line.trim().split(" ").getOrNull(1)?.toIntOrNull() ?: 0

        internal fun InputStream.readFully(buf: ByteArray) {
            var off = 0
            while (off < buf.size) {
                val n = read(buf, off, buf.size - off)
                if (n == -1) throw IOException("Unexpected end of stream")
                off += n
            }
        }
    }
}
