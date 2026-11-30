package com.hark.netdoctor

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketTimeoutException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random

/**
 * Finds DNS resolvers usable for a DNS tunnel (dnstt and similar) on the
 * current network, without a resolver list: it sweeps IP ranges and asks
 * every address on UDP 53 for a TXT record of a random name under the
 * user's tunnel zone. The random name defeats caches, so a reply that
 * comes back NOERROR or NXDOMAIN came from the tunnel's own authoritative
 * server: that resolver still reaches outside. REFUSED / SERVFAIL means a
 * resolver that answers but does not reach the tunnel server.
 */

/** One range set to scan: an operator by ASN, the whole country, or manual. */
data class RangeSource(val label: String, val cidrs: List<String>) {
    val addressCount: Long get() = cidrs.sumOf { DnsScan.cidrSize(it) }
}

enum class ResolverKind { REACHES_OUT, NO_OUTSIDE }

data class FoundResolver(
    val ip: String,
    val kind: ResolverKind,
    val rcode: Int,
    val latencyMs: Long,
)

data class RankedResolver(
    val ip: String,
    val medianMs: Long,
    val lossPercent: Int,
    val edns: Boolean,
)

data class ScanProgress(val sent: Long, val total: Long, val alive: Int, val good: Int)

object DnsScan {

    const val RCODE_NOERROR = 0
    const val RCODE_SERVFAIL = 2
    const val RCODE_NXDOMAIN = 3
    const val RCODE_REFUSED = 5
    private const val TYPE_TXT = 16
    private const val TYPE_OPT = 41

    fun loadSources(context: Context): List<RangeSource> {
        val text = context.assets.open("ir_ranges.json").bufferedReader().use { it.readText() }
        val root = JSONObject(text)
        val out = mutableListOf<RangeSource>()
        val ops = root.getJSONArray("operators")
        for (i in 0 until ops.length()) {
            val o = ops.getJSONObject(i)
            val arr = o.getJSONArray("cidrs")
            out.add(RangeSource("${o.getString("name")} · AS${o.getInt("asn")}", List(arr.length()) { arr.getString(it) }))
        }
        val all = root.getJSONArray("country")
        out.add(RangeSource("کل ایران", List(all.length()) { all.getString(it) }))
        return out
    }

    /** Parses "a.b.c.d/n" or a bare IP (as /32); null when invalid. */
    fun parseCidr(text: String): Pair<Long, Int>? {
        val t = text.trim()
        if (t.isEmpty()) return null
        val parts = t.split("/")
        if (parts.size > 2) return null
        val bits = if (parts.size == 2) parts[1].toIntOrNull() ?: return null else 32
        if (bits !in 8..32) return null
        val octets = parts[0].split(".")
        if (octets.size != 4) return null
        var v = 0L
        for (o in octets) {
            val n = o.toIntOrNull() ?: return null
            if (n !in 0..255) return null
            v = (v shl 8) or n.toLong()
        }
        val mask = if (bits == 0) 0L else (0xffffffffL shl (32 - bits)) and 0xffffffffL
        return (v and mask) to bits
    }

    fun cidrSize(cidr: String): Long = parseCidr(cidr)?.let { 1L shl (32 - it.second) } ?: 0L

    /** Manual input: CIDRs or IPs separated by spaces, commas or new lines. */
    fun parseManual(text: String): List<String> =
        text.split(Regex("[\\s,]+")).filter { parseCidr(it) != null }

    fun longToIp(v: Long) = "${(v shr 24) and 0xff}.${(v shr 16) and 0xff}.${(v shr 8) and 0xff}.${v and 0xff}"

    /** Every address of [cidrs], lazily, skipping .0 and .255 of each /24. */
    fun addresses(cidrs: List<String>): Sequence<String> = sequence {
        for (c in cidrs) {
            val (base, bits) = parseCidr(c) ?: continue
            val size = 1L shl (32 - bits)
            for (i in 0 until size) {
                val v = base + i
                val last = v and 0xff
                if (bits < 32 && (last == 0L || last == 255L)) continue
                yield(longToIp(v))
            }
        }
    }

    /** Normalizes the tunnel zone: lower case, no scheme, no dots at the ends. */
    fun normalizeZone(text: String): String? {
        val z = text.trim().lowercase().removePrefix("https://").removePrefix("http://").trim('.', '/', ' ')
        if (z.length < 3 || !z.contains('.')) return null
        if (!z.split('.').all { it.isNotEmpty() && it.length <= 63 && it.all { c -> c.isLetterOrDigit() || c == '-' } }) return null
        return z
    }

    private const val LABEL_CHARS = "abcdefghijklmnopqrstuvwxyz0123456789"

    fun randomLabel(len: Int = 12) = buildString { repeat(len) { append(LABEL_CHARS[Random.nextInt(LABEL_CHARS.length)]) } }

    /** A TXT query (RD set) for [name], with an EDNS0 OPT record of 1232 bytes when [edns]. */
    fun buildQuery(id: Int, name: String, edns: Boolean): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        fun u16(v: Int) { out.write((v shr 8) and 0xff); out.write(v and 0xff) }
        u16(id); u16(0x0100); u16(1); u16(0); u16(0); u16(if (edns) 1 else 0)
        for (label in name.trim('.').split('.')) {
            val b = label.toByteArray(Charsets.US_ASCII)
            out.write(b.size); out.write(b)
        }
        out.write(0); u16(TYPE_TXT); u16(1)
        if (edns) { out.write(0); u16(TYPE_OPT); u16(1232); u16(0); u16(0); u16(0) }
        return out.toByteArray()
    }

    data class Reply(val id: Int, val rcode: Int, val hasOpt: Boolean)

    /** Reads the id, the rcode and whether an OPT record came back; null for garbage. */
    fun parseReply(buf: ByteArray, len: Int): Reply? {
        if (len < 12) return null
        fun u16(p: Int) = ((buf[p].toInt() and 0xff) shl 8) or (buf[p + 1].toInt() and 0xff)
        val flags = u16(2)
        if (flags and 0x8000 == 0) return null
        val id = u16(0)
        val rcode = flags and 0x0f
        val counts = IntArray(4) { u16(4 + it * 2) }
        var p = 12
        fun skipName(): Boolean {
            while (p < len) {
                val l = buf[p].toInt() and 0xff
                if (l == 0) { p += 1; return true }
                if (l and 0xc0 == 0xc0) { p += 2; return true }
                p += 1 + l
            }
            return false
        }
        repeat(counts[0]) { if (!skipName()) return Reply(id, rcode, false); p += 4 }
        var hasOpt = false
        repeat(counts[1] + counts[2] + counts[3]) {
            if (!skipName() || p + 10 > len) return Reply(id, rcode, hasOpt)
            if (u16(p) == TYPE_OPT) hasOpt = true
            p += 10 + u16(p + 8)
        }
        return Reply(id, rcode, hasOpt)
    }

    fun reachesOut(rcode: Int) = rcode == RCODE_NOERROR || rcode == RCODE_NXDOMAIN

    /**
     * Sweeps [cidrs] at [ratePerSecond] queries a second from one UDP
     * socket; replies are matched by source IP and query id. Calls
     * [onFound] for every resolver that replied and [onProgress] about
     * every half second. Cancel the coroutine to stop.
     */
    suspend fun sweep(
        cidrs: List<String>,
        zone: String,
        ratePerSecond: Int,
        onFound: (FoundResolver) -> Unit,
        onProgress: (ScanProgress) -> Unit,
    ) = withContext(Dispatchers.IO) {
        val total = cidrs.sumOf { cidrSize(it) }
        val socket = DatagramSocket()
        socket.soTimeout = 300
        val pending = ConcurrentHashMap<String, Pair<Int, Long>>()
        val seen = ConcurrentHashMap.newKeySet<String>()
        val alive = AtomicInteger()
        val good = AtomicInteger()
        var sent = 0L
        try {
            coroutineScope {
                val receiver = launch {
                    val buf = ByteArray(1500)
                    while (isActive) {
                        val pkt = DatagramPacket(buf, buf.size)
                        try { socket.receive(pkt) } catch (e: SocketTimeoutException) { continue } catch (e: Exception) { break }
                        val ip = pkt.address.hostAddress ?: continue
                        val reply = parseReply(buf, pkt.length) ?: continue
                        val (id, at) = pending[ip] ?: continue
                        if (id != reply.id || !seen.add(ip)) continue
                        val kind = if (reachesOut(reply.rcode)) ResolverKind.REACHES_OUT else ResolverKind.NO_OUTSIDE
                        alive.incrementAndGet()
                        if (kind == ResolverKind.REACHES_OUT) good.incrementAndGet()
                        onFound(FoundResolver(ip, kind, reply.rcode, System.currentTimeMillis() - at))
                    }
                }
                val gapNanos = 1_000_000_000L / ratePerSecond.coerceIn(10, 5000)
                var lastReport = 0L
                var next = System.nanoTime()
                for (ip in addresses(cidrs)) {
                    if (!isActive) break
                    val id = Random.nextInt(0x10000)
                    pending[ip] = id to System.currentTimeMillis()
                    val q = buildQuery(id, "${randomLabel()}.$zone", edns = false)
                    try { socket.send(DatagramPacket(q, q.size, InetSocketAddress(InetAddress.getByName(ip), 53))) } catch (_: Exception) {}
                    sent++
                    next += gapNanos
                    val wait = next - System.nanoTime()
                    if (wait > 1_000_000) delay(wait / 1_000_000)
                    val now = System.currentTimeMillis()
                    if (now - lastReport > 500) { lastReport = now; onProgress(ScanProgress(sent, total, alive.get(), good.get())) }
                }
                // Late replies: a resolver that has to reach the tunnel server can take seconds.
                delay(4000)
                receiver.cancel()
            }
        } finally {
            socket.close()
            onProgress(ScanProgress(sent, total, alive.get(), good.get()))
        }
    }

    /**
     * Re-tests [ips] one by one: [rounds] random-name queries each with
     * EDNS0, so the result shows the latency, the loss, and whether the
     * resolver keeps EDNS (needed for answers over 512 bytes).
     */
    suspend fun rank(
        ips: List<String>,
        zone: String,
        rounds: Int = 5,
        onResult: (RankedResolver) -> Unit,
    ) = withContext(Dispatchers.IO) {
        for (ip in ips) {
            if (!isActive) break
            val times = mutableListOf<Long>()
            var edns = false
            DatagramSocket().use { s ->
                s.soTimeout = 3000
                repeat(rounds) {
                    val id = Random.nextInt(0x10000)
                    val q = buildQuery(id, "${randomLabel()}.$zone", edns = true)
                    val start = System.currentTimeMillis()
                    try {
                        s.send(DatagramPacket(q, q.size, InetSocketAddress(InetAddress.getByName(ip), 53)))
                        val buf = ByteArray(1500)
                        while (true) {
                            val pkt = DatagramPacket(buf, buf.size)
                            s.receive(pkt)
                            val r = parseReply(buf, pkt.length) ?: continue
                            if (r.id != id) continue
                            if (reachesOut(r.rcode)) { times.add(System.currentTimeMillis() - start); if (r.hasOpt) edns = true }
                            break
                        }
                    } catch (_: Exception) {}
                }
            }
            val median = times.sorted().let { if (it.isEmpty()) -1L else it[it.size / 2] }
            onResult(RankedResolver(ip, median, 100 - times.size * 100 / rounds, edns))
        }
    }
}
