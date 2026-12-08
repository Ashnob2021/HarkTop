// Ported from SlipNet by anonvector, AGPL-3.0
// (ResolverScannerRepositoryImpl.kt: scanResolverDnsTunnel, testNsDelegation,
// testRecordType, testRandomSubdomain, testTunnelRealism, probeEdnsMaxPayload,
// testNxdomainCorrect, performDnsQuery, dnsQueryUdp, dnsQueryTcp;
// DnsTunnelTestResult.score from domain/model/ResolverScanResult.kt).
// Coroutines replaced by a thread pool; replies must match the query id.
package com.hark.resolver.core

import java.io.InputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.TimeUnit
import kotlin.random.Random

/** The six tunnel-compatibility checks; [score] is how many passed (0..6). */
data class DnsScanResult(
    val ip: String,
    val responseMs: Long,
    /** NS for the parent zone resolves, and its first NS host has an A record. */
    val ns: Boolean,
    /** A TXT query under the parent zone got any answer. */
    val txt: Boolean,
    /** A two-level random subdomain of the tunnel domain got any answer. */
    val randomSub: Boolean,
    /** A dnstt-shaped query (long base32 labels, TXT) survived. */
    val realism: Boolean,
    /** Largest EDNS size (512/900/1232) answered with an OPT record; 0 = none. */
    val ednsMax: Int,
    /** A .invalid name came back NXDOMAIN at least 2 times out of 3 (no hijacking). */
    val nxdomain: Boolean,
) {
    val edns: Boolean get() = ednsMax > 0
    val score: Int get() = listOf(ns, txt, randomSub, realism, edns, nxdomain).count { it }
    val details: String
        get() = buildString {
            append(if (ns) "NS✓" else "NS✗"); append(' ')
            append(if (txt) "TXT✓" else "TXT✗"); append(' ')
            append(if (randomSub) "RND✓" else "RND✗"); append(' ')
            append(if (realism) "DPI✓" else "DPI✗"); append(' ')
            append(if (edns) "EDNS✓($ednsMax)" else "EDNS✗"); append(' ')
            append(if (nxdomain) "NXD✓" else "NXD✗")
        }

    companion object { const val MAX_SCORE = 6 }
}

class DnsScanner(
    /** The tunnel domain, e.g. t.example.com. */
    val domain: String,
    val port: Int = 53,
    val transport: DnsTransport = DnsTransport.UDP,
    val timeoutMs: Long = 3000,
    /** Profile payload size; 0 = full capacity, as SlipNet's querySize. */
    val querySize: Int = 0,
    private val rnd: Random = Random.Default,
) : AutoCloseable {

    private val pool: ExecutorService = Executors.newCachedThreadPool { r -> Thread(r, "dns-scan").apply { isDaemon = true } }
    val parent: String = DnsPacket.parentDomain(domain)

    class Reply(val buf: ByteArray, val len: Int) {
        val rcode get() = DnsPacket.rcode(buf, len)
    }

    /** One query; null on timeout or error (any well-formed reply with our id counts). */
    fun query(ip: String, name: String, type: Int, edns: Int = 0): Reply? {
        val id = rnd.nextInt(0x10000)
        val q = if (edns > 0) DnsPacket.buildQueryWithEdns0(name, type, edns, id) else DnsPacket.buildQuery(name, type, id)
        val r = try {
            if (transport == DnsTransport.TCP) queryTcp(ip, q) else queryUdp(ip, q)
        } catch (_: Exception) { null } ?: return null
        if (!DnsPacket.isResponse(r.buf, r.len) || DnsPacket.id(r.buf, r.len) != id) return null
        return r
    }

    private fun queryUdp(ip: String, q: ByteArray): Reply? {
        DatagramSocket().use { s ->
            val deadline = System.currentTimeMillis() + timeoutMs
            val addr = InetAddress.getByName(ip)
            s.send(DatagramPacket(q, q.size, addr, port))
            val buf = ByteArray(4096)
            while (true) {
                val left = deadline - System.currentTimeMillis()
                if (left <= 0) return null
                s.soTimeout = left.toInt().coerceIn(1, 30000)
                val pkt = DatagramPacket(buf, buf.size)
                try { s.receive(pkt) } catch (_: java.net.SocketTimeoutException) { return null }
                if (pkt.address == addr && pkt.length >= 2 && buf[0] == q[0] && buf[1] == q[1]) return Reply(buf, pkt.length)
            }
        }
    }

    private fun queryTcp(ip: String, q: ByteArray): Reply? {
        Socket().use { s ->
            val t = timeoutMs.toInt().coerceIn(500, 30000)
            s.connect(InetSocketAddress(ip, port), t)
            s.soTimeout = t
            val out = s.getOutputStream()
            out.write(byteArrayOf((q.size shr 8).toByte(), q.size.toByte()))
            out.write(q)
            out.flush()
            val input = s.getInputStream()
            val lb = ByteArray(2)
            if (!readExact(input, lb)) return null
            val n = ((lb[0].toInt() and 0xff) shl 8) or (lb[1].toInt() and 0xff)
            if (n <= 0) return null
            val buf = ByteArray(n)
            if (!readExact(input, buf)) return null
            return Reply(buf, n)
        }
    }

    private fun readExact(input: InputStream, buf: ByteArray): Boolean {
        var off = 0
        while (off < buf.size) {
            val n = input.read(buf, off, buf.size - off)
            if (n <= 0) return false
            off += n
        }
        return true
    }

    /** The basic connectivity check: any reply to an A query for a random name under the parent zone. */
    fun basicCheck(ip: String): Boolean = query(ip, "${DnsPacket.randomLabel(rnd)}.$parent", DnsPacket.TYPE_A) != null

    /** Full scan; null when the basic check gets no reply (resolver dead or filtered). */
    fun scan(ip: String, skipBasic: Boolean = false): DnsScanResult? {
        val start = System.currentTimeMillis()
        if (!skipBasic && !basicCheck(ip)) return null
        val ns = pool.submit<Boolean> { testNsDelegation(ip) }
        val txt = pool.submit<Boolean> { testRecordType(ip, parent, DnsPacket.TYPE_TXT) }
        val rndSub = pool.submit<Boolean> { testRandomSubdomain(ip) || testRandomSubdomain(ip) }
        val realism = pool.submit<Boolean> { testTunnelRealism(ip) }
        val edns = pool.submit<Int> { probeEdnsMaxPayload(ip) }
        val nxd = pool.submit<Boolean> { testNxdomainCorrect(ip) }
        fun <T> Future<T>.value(default: T): T = try { get(timeoutMs * 8, TimeUnit.MILLISECONDS) } catch (_: Exception) { default }
        return DnsScanResult(
            ip = ip,
            responseMs = System.currentTimeMillis() - start,
            ns = ns.value(false),
            txt = txt.value(false),
            randomSub = rndSub.value(false),
            realism = realism.value(false),
            ednsMax = edns.value(0),
            nxdomain = nxd.value(false),
        )
    }

    /** NS for the parent zone, then an A record for its first NS host (the glue). */
    fun testNsDelegation(ip: String): Boolean {
        val r = query(ip, parent, DnsPacket.TYPE_NS) ?: return false
        if (r.rcode != DnsPacket.RCODE_NOERROR && r.rcode != DnsPacket.RCODE_NXDOMAIN) return false
        val host = DnsPacket.nsNames(r.buf, r.len).firstOrNull()?.trimEnd('.') ?: return false
        val glue = query(ip, host, DnsPacket.TYPE_A) ?: return false
        return DnsPacket.firstA(glue.buf, glue.len) != null
    }

    fun testRecordType(ip: String, zone: String, type: Int): Boolean =
        query(ip, "${DnsPacket.randomLabel(rnd)}.$zone", type) != null

    fun testRandomSubdomain(ip: String): Boolean =
        query(ip, "${DnsPacket.randomLabel(rnd)}.${DnsPacket.randomLabel(rnd)}.$domain", DnsPacket.TYPE_A) != null

    fun testTunnelRealism(ip: String): Boolean {
        val payload = rnd.nextBytes(DnsPacket.realismPayloadLength(domain, querySize))
        val name = "${DnsPacket.dotify(DnsPacket.base32(payload))}.$domain"
        return query(ip, name, DnsPacket.TYPE_TXT) != null
    }

    fun probeEdnsMaxPayload(ip: String): Int {
        var max = 0
        for (size in intArrayOf(512, 900, 1232)) {
            val r = query(ip, "${DnsPacket.randomLabel(rnd)}.$domain", DnsPacket.TYPE_TXT, edns = size) ?: continue
            if (r.rcode != DnsPacket.RCODE_FORMERR && DnsPacket.hasOpt(r.buf, r.len)) max = size
        }
        return max
    }

    fun testNxdomainCorrect(ip: String): Boolean {
        var n = 0
        repeat(3) {
            val r = query(ip, "nxd-${DnsPacket.randomLabel(rnd)}.invalid", DnsPacket.TYPE_A)
            if (r != null && r.rcode == DnsPacket.RCODE_NXDOMAIN) n++
        }
        return n >= 2
    }

    override fun close() { pool.shutdownNow() }
}
