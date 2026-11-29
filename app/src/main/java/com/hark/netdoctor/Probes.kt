package com.hark.netdoctor

import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.net.ConnectException
import java.net.InetSocketAddress
import java.net.NoRouteToHostException
import java.net.Socket
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.nio.ByteBuffer
import java.security.SecureRandom
import java.security.cert.X509Certificate
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLContext
import javax.net.ssl.SSLEngine
import javax.net.ssl.SSLEngineResult
import javax.net.ssl.SSLException
import javax.net.ssl.SSLHandshakeException
import javax.net.ssl.X509TrustManager
import kotlin.random.Random

data class ProbeResult(
    val ok: Boolean,
    val ms: Long,
    val kind: String,      // ok | timeout | refused | reset | alert | eof | unreachable | dns | error
    val message: String = "",
    val detail: String = ""
) {
    /** The server (not a middlebox) answered: a TLS alert or a refusal still proves the path is open. */
    val serverAnswered: Boolean get() = ok || kind == "alert" || kind == "refused"
}

/**
 * How to cut the TLS ClientHello so a DPI box cannot read the SNI in one piece.
 * RECORD: split into several TLS records (Xray "tlshello"). SEGMENT: split into small TCP writes (Xray "1-1").
 * SNI_SPLIT: two TLS records, cut right through the middle of the SNI.
 */
data class FragPlan(val name: String, val mode: Mode, val min: Int, val max: Int, val delayMs: Long) {
    enum class Mode { RECORD, SEGMENT, SNI_SPLIT }

    val label: String
        get() = when (mode) {
            Mode.RECORD -> "رکورد TLS ${min}-${max} بایت، تأخیر ${delayMs}ms"
            Mode.SEGMENT -> "قطعه TCP ${min}-${max} بایت، تأخیر ${delayMs}ms"
            Mode.SNI_SPLIT -> "برش وسط SNI، تأخیر ${delayMs}ms"
        }

    companion object {
        val PLANS = listOf(
            FragPlan("sni-split", Mode.SNI_SPLIT, 0, 0, 5),
            FragPlan("rec-6-32", Mode.RECORD, 6, 32, 1),
            FragPlan("rec-1-3", Mode.RECORD, 1, 3, 1),
            FragPlan("seg-1-5", Mode.SEGMENT, 1, 5, 2),
            FragPlan("seg-40-80", Mode.SEGMENT, 40, 80, 10),
            FragPlan("rec-50-100", Mode.RECORD, 50, 100, 20)
        )
    }
}

data class TlsOutcome(val result: ProbeResult, val sniOffset: Int = -1)

object Probes {

    fun classify(e: Throwable): Pair<String, String> {
        val m = (e.message ?: e.javaClass.simpleName)
        val low = m.lowercase()
        val kind = when {
            e is SocketTimeoutException -> "timeout"
            e is UnknownHostException -> "dns"
            e is NoRouteToHostException -> "unreachable"
            e is ConnectException && (low.contains("refused")) -> "refused"
            e is ConnectException && (low.contains("timed out") || low.contains("etimedout")) -> "timeout"
            e is ConnectException -> "unreachable"
            e is SSLHandshakeException && low.contains("alert") -> "alert"
            low.contains("reset") || low.contains("broken pipe") || low.contains("epipe") -> "reset"
            low.contains("timed out") || low.contains("timeout") -> "timeout"
            e is EOFException || low.contains("eof") || low.contains("closed") -> "eof"
            e is SSLException && low.contains("alert") -> "alert"
            e is SocketException -> "reset"
            else -> "error"
        }
        return kind to m
    }

    fun kindFa(kind: String): String = when (kind) {
        "ok" -> "موفق"
        "timeout" -> "بدون پاسخ (timeout)"
        "refused" -> "سرور اتصال را رد کرد"
        "reset" -> "اتصال قطع شد (RST)"
        "alert" -> "سرور با هشدار TLS پاسخ داد"
        "eof" -> "اتصال بی‌صدا بسته شد"
        "unreachable" -> "مسیر در دسترس نیست"
        "dns" -> "نام دامنه پیدا نشد"
        else -> "خطا"
    }

    fun tcp(ip: String, port: Int, timeoutMs: Int = 3000): ProbeResult {
        val t0 = System.nanoTime()
        return try {
            Socket().use { s ->
                s.connect(InetSocketAddress(ip, port), timeoutMs)
                ProbeResult(true, (System.nanoTime() - t0) / 1_000_000, "ok")
            }
        } catch (e: Exception) {
            val (k, m) = classify(e)
            ProbeResult(false, (System.nanoTime() - t0) / 1_000_000, k, m)
        }
    }

    private val trustAll = object : X509TrustManager {
        override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
        override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {}
        override fun getAcceptedIssuers(): Array<X509Certificate> = arrayOf()
    }

    private val sslContext: SSLContext by lazy {
        SSLContext.getInstance("TLS").apply { init(null, arrayOf(trustAll), SecureRandom()) }
    }

    /**
     * A full TLS handshake to [ip]:[port] sending [sni], driven by hand through an SSLEngine so the
     * ClientHello bytes can be cut up with [frag] before they hit the wire.
     */
    fun tls(ip: String, port: Int, sni: String, frag: FragPlan? = null, timeoutMs: Int = 5000): TlsOutcome {
        val t0 = System.nanoTime()
        var sniOffset = -1
        val socket = Socket()
        try {
            socket.tcpNoDelay = true
            socket.connect(InetSocketAddress(ip, port), timeoutMs.coerceAtMost(4000))
            socket.soTimeout = timeoutMs
            val out = socket.getOutputStream()
            val inp = socket.getInputStream()

            val engine: SSLEngine = sslContext.createSSLEngine(sni, port)
            engine.useClientMode = true
            if (!ConfigParser.isIp(sni)) {
                val p = engine.sslParameters
                p.serverNames = listOf(SNIHostName(sni))
                engine.sslParameters = p
            }
            val session = engine.session
            var netOut = ByteBuffer.allocate(session.packetBufferSize)
            var netIn = ByteBuffer.allocate(session.packetBufferSize * 2)
            var appIn = ByteBuffer.allocate(session.applicationBufferSize + 64)
            val empty = ByteBuffer.allocate(0)
            val tmp = ByteArray(16384)
            var firstFlight = true

            engine.beginHandshake()
            var hs = engine.handshakeStatus
            var guard = 0
            while (hs != SSLEngineResult.HandshakeStatus.FINISHED &&
                hs != SSLEngineResult.HandshakeStatus.NOT_HANDSHAKING) {
                if (++guard > 500) throw SSLException("handshake loop")
                when (hs) {
                    SSLEngineResult.HandshakeStatus.NEED_WRAP -> {
                        netOut.clear()
                        val r = engine.wrap(empty, netOut)
                        if (r.status == SSLEngineResult.Status.BUFFER_OVERFLOW) {
                            netOut = ByteBuffer.allocate(netOut.capacity() * 2)
                            hs = engine.handshakeStatus
                            continue
                        }
                        netOut.flip()
                        val bytes = ByteArray(netOut.remaining())
                        netOut.get(bytes)
                        if (firstFlight && bytes.isNotEmpty()) {
                            firstFlight = false
                            sniOffset = findSni(bytes, sni)
                            if (frag != null) writeFragmented(bytes, frag, sniOffset, sni.length, out)
                            else { out.write(bytes); out.flush() }
                        } else if (bytes.isNotEmpty()) {
                            out.write(bytes); out.flush()
                        }
                        hs = r.handshakeStatus
                        if (r.status == SSLEngineResult.Status.CLOSED) throw EOFException("engine closed")
                    }
                    SSLEngineResult.HandshakeStatus.NEED_TASK -> {
                        while (true) { val task = engine.delegatedTask ?: break; task.run() }
                        hs = engine.handshakeStatus
                    }
                    else -> { // NEED_UNWRAP (and NEED_UNWRAP_AGAIN on newer runtimes)
                        netIn.flip()
                        val r = engine.unwrap(netIn, appIn)
                        netIn.compact()
                        when (r.status) {
                            SSLEngineResult.Status.BUFFER_UNDERFLOW -> {
                                if (netIn.remaining() < 4096) {
                                    val bigger = ByteBuffer.allocate(netIn.capacity() * 2)
                                    netIn.flip(); bigger.put(netIn); netIn = bigger
                                }
                                val n = readSome(inp, tmp)
                                netIn.put(tmp, 0, n)
                            }
                            SSLEngineResult.Status.BUFFER_OVERFLOW -> {
                                appIn = ByteBuffer.allocate(appIn.capacity() * 2)
                            }
                            SSLEngineResult.Status.CLOSED -> throw EOFException("closed by server")
                            else -> {}
                        }
                        hs = if (r.status == SSLEngineResult.Status.BUFFER_UNDERFLOW ||
                            r.status == SSLEngineResult.Status.BUFFER_OVERFLOW) engine.handshakeStatus
                        else r.handshakeStatus
                    }
                }
            }
            val ms = (System.nanoTime() - t0) / 1_000_000
            val s = engine.session
            val cn = try {
                (s.peerCertificates.firstOrNull() as? X509Certificate)?.subjectX500Principal?.name
                    ?.split(",")?.firstOrNull { it.trim().startsWith("CN=") }?.substringAfter("CN=") ?: ""
            } catch (e: Exception) { "" }
            return TlsOutcome(ProbeResult(true, ms, "ok", detail = "${s.protocol} · $cn"), sniOffset)
        } catch (e: Exception) {
            val (k, m) = classify(e)
            return TlsOutcome(ProbeResult(false, (System.nanoTime() - t0) / 1_000_000, k, m), sniOffset)
        } finally {
            try { socket.close() } catch (_: Exception) {}
        }
    }

    private fun readSome(inp: InputStream, buf: ByteArray): Int {
        val n = inp.read(buf)
        if (n < 0) throw EOFException("server closed the connection")
        return n
    }

    /** Offset of the SNI hostname bytes inside the ClientHello, or -1. */
    fun findSni(hello: ByteArray, sni: String): Int {
        if (sni.isEmpty()) return -1
        val needle = sni.toByteArray(Charsets.US_ASCII)
        outer@ for (i in 0..hello.size - needle.size) {
            for (j in needle.indices) if (hello[i + j] != needle[j]) continue@outer
            return i
        }
        return -1
    }

    private fun writeFragmented(bytes: ByteArray, plan: FragPlan, sniOffset: Int, sniLen: Int, out: OutputStream) {
        // Only the first TLS record (the ClientHello) is cut; anything after it goes as-is.
        val isHandshake = bytes.size > 5 && bytes[0].toInt() == 0x16
        val recLen = if (isHandshake) ((bytes[3].toInt() and 0xff) shl 8) or (bytes[4].toInt() and 0xff) else 0
        val helloEnd = if (isHandshake) (5 + recLen).coerceAtMost(bytes.size) else bytes.size

        when (plan.mode) {
            FragPlan.Mode.SEGMENT -> {
                var i = 0
                while (i < helloEnd) {
                    val n = Random.nextInt(plan.min, plan.max + 1).coerceAtMost(helloEnd - i)
                    out.write(bytes, i, n); out.flush()
                    i += n
                    if (i < helloEnd && plan.delayMs > 0) Thread.sleep(plan.delayMs)
                }
            }
            FragPlan.Mode.RECORD, FragPlan.Mode.SNI_SPLIT -> {
                if (!isHandshake) { out.write(bytes, 0, helloEnd); out.flush() } else {
                    val body = bytes.copyOfRange(5, helloEnd)
                    val cuts = mutableListOf<Int>()
                    if (plan.mode == FragPlan.Mode.SNI_SPLIT && sniOffset > 5) {
                        cuts += (sniOffset - 5 + sniLen / 2).coerceIn(1, body.size - 1)
                    } else {
                        var c = 0
                        while (true) {
                            c += Random.nextInt(plan.min.coerceAtLeast(1), plan.max.coerceAtLeast(1) + 1)
                            if (c >= body.size) break
                            cuts += c
                        }
                    }
                    var prev = 0
                    for ((idx, cut) in (cuts + body.size).withIndex()) {
                        val len = cut - prev
                        val rec = ByteArray(5 + len)
                        rec[0] = 0x16; rec[1] = bytes[1]; rec[2] = bytes[2]
                        rec[3] = (len shr 8).toByte(); rec[4] = (len and 0xff).toByte()
                        System.arraycopy(body, prev, rec, 5, len)
                        out.write(rec); out.flush()
                        prev = cut
                        if (idx < cuts.size && plan.delayMs > 0) Thread.sleep(plan.delayMs)
                    }
                }
            }
        }
        if (helloEnd < bytes.size) { out.write(bytes, helloEnd, bytes.size - helloEnd); out.flush() }
    }

    // ---- Cloudflare ranges, for the clean-IP scan ----
    val CF_RANGES = listOf(
        "104.16.0.0/13", "104.24.0.0/14", "172.64.0.0/13", "162.159.0.0/16",
        "188.114.96.0/20", "141.101.64.0/18", "108.162.192.0/18", "190.93.240.0/20",
        "198.41.128.0/17", "173.245.48.0/20", "103.21.244.0/22", "103.22.200.0/22",
        "131.0.72.0/22", "197.234.240.0/22"
    )

    private fun ipToLong(ip: String): Long =
        ip.split(".").fold(0L) { acc, p -> (acc shl 8) or (p.toLong() and 0xff) }

    private fun longToIp(v: Long) = "${(v shr 24) and 0xff}.${(v shr 16) and 0xff}.${(v shr 8) and 0xff}.${v and 0xff}"

    fun inCidr(ip: String, cidr: String): Boolean {
        if (!Regex("^\\d{1,3}(\\.\\d{1,3}){3}$").matches(ip)) return false
        val (base, bits) = cidr.split("/")
        val mask = if (bits.toInt() == 0) 0L else (0xFFFFFFFFL shl (32 - bits.toInt())) and 0xFFFFFFFFL
        return (ipToLong(ip) and mask) == (ipToLong(base) and mask)
    }

    fun isCloudflare(ip: String) = CF_RANGES.any { inCidr(ip, it) }

    fun randomCfIps(count: Int): List<String> {
        val set = LinkedHashSet<String>()
        while (set.size < count) {
            val (base, bits) = CF_RANGES.random().split("/")
            val size = 1L shl (32 - bits.toInt())
            val v = ipToLong(base) + 1 + Random.nextLong(size - 2)
            set += longToIp(v)
        }
        return set.toList()
    }
}
