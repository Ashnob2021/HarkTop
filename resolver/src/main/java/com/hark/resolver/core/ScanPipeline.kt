package com.hark.resolver.core

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketTimeoutException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.random.Random

/** One resolver after the pipeline: DNS scan (null = no reply) and the real tunnel test (null = not run). */
data class ResolverResult(
    val ip: String,
    val dns: DnsScanResult?,
    val e2e: E2eResult?,
    val testedAt: Long,
) {
    val works: Boolean get() = e2e?.success == true
    /** Handshake plus HTTP time of a passing tunnel test; the ranking key after success. */
    val latencyMs: Long get() = e2e?.takeIf { it.success }?.let { it.handshakeMs + it.httpMs } ?: Long.MAX_VALUE

    companion object {
        /** Working first, then fastest tunnel, then best DNS score, then fastest DNS reply. */
        val RANKING: Comparator<ResolverResult> = compareBy<ResolverResult> {
            when { it.works -> 0; it.e2e != null -> 1; else -> 2 }
        }.thenBy { it.latencyMs }
            .thenByDescending { it.dns?.score ?: -1 }
            .thenBy { it.dns?.responseMs ?: Long.MAX_VALUE }
    }
}

class PipelineStats(
    val sent: Long,
    val total: Long,
    val alive: Long,
    val dnsDone: Int,
    val dnsPassed: Int,
    val e2eQueued: Int,
    val e2eDone: Int,
    val e2ePassed: Int,
)

/**
 * Candidate addresses (ours: network DNS, /24 neighbours, operator ranges,
 * manual input) → liveness sweep → SlipNet's DNS compatibility scan → real
 * tunnel test, only for resolvers scoring at least [minScore] of 6.
 *
 * The sweep is SlipNet's basic connectivity check (an A query for a random
 * name under the parent zone; any reply counts) sent to many addresses at a
 * fixed rate from one socket, so whole ranges can be scanned; the remaining
 * checks then run per responding resolver.
 */
class ScanPipeline(
    private val dns: DnsScanner,
    private val e2e: E2eTester,
    private val profile: TunnelProfile,
    private val full: Boolean,
    private val minScore: Int = DEFAULT_MIN_SCORE,
    private val dnsConcurrency: Int = 16,
    private val e2eConcurrency: Int = E2eTester.MAX_CONCURRENCY,
    private val e2eTimeoutMs: Long = E2eTester.DEFAULT_TIMEOUT_MS,
    private val rnd: Random = Random.Default,
) {
    interface Listener {
        fun onProgress(stats: PipelineStats)
        fun onResult(result: ResolverResult)
    }

    private val sent = AtomicLong()
    private val alive = AtomicLong()
    private val dnsDone = AtomicInteger()
    private val dnsPassed = AtomicInteger()
    private val e2eQueued = AtomicInteger()
    private val e2eDone = AtomicInteger()
    private val e2ePassed = AtomicInteger()
    @Volatile private var total = 0L

    fun stats() = PipelineStats(sent.get(), total, alive.get(), dnsDone.get(), dnsPassed.get(), e2eQueued.get(), e2eDone.get(), e2ePassed.get())

    private fun pool(n: Int, name: String) = Executors.newFixedThreadPool(n) { r -> Thread(r, name).apply { isDaemon = true } } as ThreadPoolExecutor

    /** Scan [targets]; blocks until every stage is done or [stop] is set. */
    fun run(targets: Sequence<Long>, total: Long, ratePerSecond: Int, stop: AtomicBoolean, listener: Listener, tailMs: Long = 4000) {
        this.total = total
        val dnsPool = pool(dnsConcurrency, "dns-scan")
        val e2ePool = pool(e2eConcurrency, "e2e")
        try {
            sweep(targets, ratePerSecond, stop, tailMs, { listener.onProgress(stats()) }) { ip, ms ->
                dnsPool.execute { scanOne(ip, ms, skipBasic = true, stop, e2ePool, listener) }
            }
            drain(dnsPool, stop, listener)
            drain(e2ePool, stop, listener)
        } finally {
            dnsPool.shutdownNow()
            e2ePool.shutdownNow()
            listener.onProgress(stats())
        }
    }

    /** Run the DNS scan and tunnel test again on known resolvers. */
    fun retest(ips: List<String>, stop: AtomicBoolean, listener: Listener) {
        total = ips.size.toLong()
        val dnsPool = pool(dnsConcurrency, "dns-scan")
        val e2ePool = pool(e2eConcurrency, "e2e")
        try {
            for (ip in ips) {
                sent.incrementAndGet()
                dnsPool.execute { scanOne(ip, -1, skipBasic = false, stop, e2ePool, listener, keepDead = true) }
            }
            drain(dnsPool, stop, listener)
            drain(e2ePool, stop, listener)
        } finally {
            dnsPool.shutdownNow()
            e2ePool.shutdownNow()
            listener.onProgress(stats())
        }
    }

    private fun drain(p: ThreadPoolExecutor, stop: AtomicBoolean, listener: Listener) {
        p.shutdown()
        while (!p.awaitTermination(400, TimeUnit.MILLISECONDS)) {
            if (stop.get()) { p.shutdownNow(); return }
            listener.onProgress(stats())
        }
    }

    private fun scanOne(ip: String, sweepMs: Long, skipBasic: Boolean, stop: AtomicBoolean, e2ePool: ThreadPoolExecutor, listener: Listener, keepDead: Boolean = false) {
        if (stop.get()) return
        val scan = try { dns.scan(ip, skipBasic) } catch (_: Exception) { null }
        if (stop.get()) return
        dnsDone.incrementAndGet()
        if (scan == null) {
            if (keepDead) listener.onResult(ResolverResult(ip, null, null, System.currentTimeMillis()))
            return
        }
        if (!skipBasic) alive.incrementAndGet()
        val result = if (sweepMs >= 0) scan.copy(responseMs = sweepMs) else scan
        if (result.score < minScore) {
            if (keepDead) listener.onResult(ResolverResult(ip, result, null, System.currentTimeMillis()))
            return
        }
        dnsPassed.incrementAndGet()
        e2eQueued.incrementAndGet()
        try {
            e2ePool.execute {
                if (stop.get()) return@execute
                val r = try {
                    e2e.test(ip, dns.port, profile, full, e2eTimeoutMs, stop)
                } catch (e: Exception) {
                    E2eResult(false, E2ePhase.TUNNEL_SETUP, E2eError.START_FAILED, e.message)
                }
                if (r.error == E2eError.STOPPED || stop.get()) return@execute
                e2eDone.incrementAndGet()
                if (r.success) e2ePassed.incrementAndGet()
                listener.onResult(ResolverResult(ip, result, r, System.currentTimeMillis()))
            }
        } catch (_: java.util.concurrent.RejectedExecutionException) {}
    }

    /**
     * Rate-limited liveness sweep from one UDP socket: an A query for a
     * random name under the parent zone to each address; any reply with
     * our id is alive. Late replies are awaited for [tailMs].
     */
    private fun sweep(targets: Sequence<Long>, ratePerSecond: Int, stop: AtomicBoolean, tailMs: Long, onTick: () -> Unit, onAlive: (String, Long) -> Unit) {
        class Pending(val id: Int, val at: Long)
        val pending = ConcurrentHashMap<Long, Pending>()
        val socket = DatagramSocket()
        socket.soTimeout = 250
        try { socket.receiveBufferSize = 1 shl 20 } catch (_: Exception) {}
        val receiving = AtomicBoolean(true)
        val receiver = Thread {
            val buf = ByteArray(4096)
            while (receiving.get()) {
                val pkt = DatagramPacket(buf, buf.size)
                try { socket.receive(pkt) } catch (_: SocketTimeoutException) { continue } catch (_: Exception) { break }
                val b = pkt.address.address
                if (b.size != 4) continue
                val ip = b.fold(0L) { acc, x -> (acc shl 8) or (x.toLong() and 0xff) }
                val p = pending[ip] ?: continue
                if (!DnsPacket.isResponse(buf, pkt.length) || DnsPacket.id(buf, pkt.length) != p.id) continue
                if (pending.remove(ip) == null) continue
                alive.incrementAndGet()
                onAlive(Ipv4.format(ip), System.currentTimeMillis() - p.at)
            }
        }.apply { isDaemon = true; name = "sweep-rx"; start() }
        try {
            val gap = 1_000_000_000L / ratePerSecond.coerceIn(5, 5000)
            var next = System.nanoTime()
            var lastTick = 0L
            var lastEvict = System.currentTimeMillis()
            for (ip in targets) {
                if (stop.get()) break
                val id = rnd.nextInt(0x10000)
                pending[ip] = Pending(id, System.currentTimeMillis())
                val q = DnsPacket.buildQuery("${DnsPacket.randomLabel(rnd)}.${dns.parent}", DnsPacket.TYPE_A, id)
                try {
                    socket.send(DatagramPacket(q, q.size, InetSocketAddress(InetAddress.getByAddress(ipBytes(ip)), dns.port)))
                } catch (_: Exception) {
                    pending.remove(ip)
                }
                sent.incrementAndGet()
                next += gap
                val wait = next - System.nanoTime()
                if (wait > 0) Thread.sleep(wait / 1_000_000, (wait % 1_000_000).toInt())
                val now = System.currentTimeMillis()
                if (now - lastEvict > 1000) {
                    lastEvict = now
                    pending.entries.removeIf { now - it.value.at > tailMs + 2000 }
                }
                if (now - lastTick > 400) { lastTick = now; onTick() }
            }
            val until = System.currentTimeMillis() + tailMs
            while (System.currentTimeMillis() < until && pending.isNotEmpty() && !stop.get()) {
                Thread.sleep(200)
                onTick()
            }
        } finally {
            receiving.set(false)
            socket.close()
            receiver.join(1000)
        }
    }

    companion object {
        /** SlipNet's default e2eMinScore. */
        const val DEFAULT_MIN_SCORE = 2

        fun ipBytes(v: Long) = byteArrayOf((v shr 24).toByte(), (v shr 16).toByte(), (v shr 8).toByte(), v.toByte())
    }
}
