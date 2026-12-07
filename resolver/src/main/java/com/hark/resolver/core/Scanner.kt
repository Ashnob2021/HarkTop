package com.hark.resolver.core

import com.hark.resolver.core.TunnelProbe.Outcome
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.SocketTimeoutException
import java.util.EnumMap
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong
import kotlin.random.Random

/**
 * Two stages, both speaking the real dnstt wire format to the user's own
 * tunnel zone:
 *
 * 1. [sweep]: one full-length poll per address at a fixed rate. Only a
 *    NOERROR reply with exactly our TXT record counts as a hit; everything
 *    else (forged NXDOMAIN, EDNS stripped, REFUSED...) is only counted.
 * 2. [verify]: for each hit, several sequential KCP probes whose ACK must
 *    come back with our random conv/ts, then a burst of parallel probes to
 *    expose rate limiting. Gives the reply rate, the echo rate, latency
 *    and the burst rate the ranking is based on.
 *
 * Plain threads and a stop flag, no Android dependencies, so the same code
 * runs in JVM tests against a real dnstt-server.
 */
class Scanner(
    val zone: String,
    val port: Int = 53,
    private val rnd: Random = Random.Default,
) {

    data class SweepHit(val ip: String, val latencyMs: Long)

    class SweepStats(
        val sent: Long,
        val total: Long,
        val replied: Long,
        val hits: Long,
        val byOutcome: Map<Outcome, Long>,
    )

    enum class Verdict { GOOD, WEAK, FAIL }

    data class Verified(
        val ip: String,
        val verdict: Verdict,
        val rounds: Int,
        val replies: Int,
        val echoes: Int,
        val medianMs: Long,
        val worstMs: Long,
        val burstSent: Int,
        val burstReplies: Int,
        val ednsSize: Int,
        val lastFailure: Outcome?,
        val testedAt: Long,
    ) {
        /** 0..100, the ranking key: delivery first, then burst tolerance, then speed. */
        val score: Int
            get() {
                if (verdict == Verdict.FAIL) return 0
                val delivery = replies.toDouble() / rounds.coerceAtLeast(1)
                val echo = echoes.toDouble() / rounds.coerceAtLeast(1)
                val burst = if (burstSent == 0) 0.0 else burstReplies.toDouble() / burstSent
                val speed = when {
                    medianMs <= 0 -> 0.0
                    medianMs < 150 -> 1.0
                    medianMs < 400 -> 0.8
                    medianMs < 800 -> 0.6
                    medianMs < 1500 -> 0.35
                    else -> 0.15
                }
                return (delivery * 35 + echo * 25 + burst * 25 + speed * 15).toInt().coerceIn(1, 100)
            }
    }

    private fun newClientId() = rnd.nextBytes(8)

    /** A full-length empty poll (no packets) for the sweep. */
    private fun pollName(): String =
        TunnelProbe.encodeName(TunnelProbe.buildPayload(newClientId(), emptyList(), zone, fill = true, rnd = rnd), zone)

    private class Pending(val id: Int, val qname: String, val sentAt: Long)

    /**
     * Sends one poll to every address of [targets] at [ratePerSecond]
     * and reports each tunnel reply through [onHit]. Late replies are
     * awaited for [tailMs] after the last send (the server holds an empty
     * poll for up to a second, and the resolver adds its own trip).
     */
    fun sweep(
        targets: Sequence<Long>,
        total: Long,
        ratePerSecond: Int,
        stop: AtomicBoolean,
        tailMs: Long = 5000,
        onHit: (SweepHit) -> Unit,
        onProgress: (SweepStats) -> Unit,
    ) {
        val socket = DatagramSocket()
        socket.soTimeout = 250
        socket.receiveBufferSize = 1 shl 20
        val pending = ConcurrentHashMap<Long, Pending>()
        val sent = AtomicLong()
        val replied = AtomicLong()
        val hits = AtomicLong()
        val outcomes = EnumMap<Outcome, Long>(Outcome::class.java)
        val outcomesLock = Any()
        val receiving = AtomicBoolean(true)
        fun stats() = SweepStats(sent.get(), total, replied.get(), hits.get(), synchronized(outcomesLock) { EnumMap(outcomes) })

        val receiver = Thread {
            val buf = ByteArray(4096)
            while (receiving.get()) {
                val pkt = DatagramPacket(buf, buf.size)
                try { socket.receive(pkt) } catch (_: SocketTimeoutException) { continue } catch (_: Exception) { break }
                val ipBytes = pkt.address.address
                if (ipBytes.size != 4) continue
                val ip = ipBytes.fold(0L) { acc, b -> (acc shl 8) or (b.toLong() and 0xff) }
                val p = pending[ip] ?: continue
                val reply = DnsWire.parseReply(buf, pkt.length) ?: continue
                if (reply.id != p.id) continue
                pending.remove(ip)
                replied.incrementAndGet()
                val check = TunnelProbe.classify(reply, p.qname)
                synchronized(outcomesLock) { outcomes[check.outcome] = (outcomes[check.outcome] ?: 0) + 1 }
                if (check.outcome == Outcome.TUNNEL_REPLY) {
                    hits.incrementAndGet()
                    onHit(SweepHit(Ipv4.format(ip), System.currentTimeMillis() - p.sentAt))
                }
            }
        }.apply { isDaemon = true; name = "sweep-rx"; start() }

        try {
            val gapNanos = 1_000_000_000L / ratePerSecond.coerceIn(5, 5000)
            var next = System.nanoTime()
            var lastReport = 0L
            var lastEvict = System.currentTimeMillis()
            for (ip in targets) {
                if (stop.get()) break
                val id = rnd.nextInt(0x10000)
                val name = pollName()
                pending[ip] = Pending(id, name, System.currentTimeMillis())
                val q = DnsWire.buildQuery(id, name)
                try {
                    socket.send(DatagramPacket(q, q.size, InetSocketAddress(InetAddress.getByAddress(ipBytes(ip)), port)))
                } catch (_: Exception) {
                    pending.remove(ip)
                }
                sent.incrementAndGet()
                next += gapNanos
                val wait = next - System.nanoTime()
                if (wait > 0) Thread.sleep(wait / 1_000_000, (wait % 1_000_000).toInt())
                val now = System.currentTimeMillis()
                if (now - lastEvict > 1000) {
                    lastEvict = now
                    pending.entries.removeIf { now - it.value.sentAt > tailMs + 2000 }
                }
                if (now - lastReport > 400) { lastReport = now; onProgress(stats()) }
            }
            val until = System.currentTimeMillis() + tailMs
            while (System.currentTimeMillis() < until && pending.isNotEmpty() && !stop.get()) {
                Thread.sleep(200)
                onProgress(stats())
            }
        } finally {
            receiving.set(false)
            socket.close()
            receiver.join(1000)
            onProgress(stats())
        }
    }

    /**
     * Sequential KCP probes ([rounds]) and then [burst] probes sent at
     * once, all in one KCP conversation so the server keeps a single
     * session per resolver.
     */
    fun verify(ip: String, rounds: Int = 6, burst: Int = 8, timeoutMs: Int = 4000, stop: AtomicBoolean = AtomicBoolean(false)): Verified {
        val clientId = newClientId()
        val conv = rnd.nextInt()
        val baseTs = rnd.nextInt(1, Int.MAX_VALUE / 2)
        val acked = HashSet<Int>()
        val times = ArrayList<Long>()
        var replies = 0
        var ednsSize = 0
        var lastFailure: Outcome? = null
        val addr = InetSocketAddress(InetAddress.getByName(ip), port)

        fun query(sn: Int): Pair<Int, String> {
            val payload = TunnelProbe.buildPayload(clientId, listOf(TunnelProbe.kcpPush(conv, baseTs + sn, sn)), zone, fill = true, rnd = rnd)
            return rnd.nextInt(0x10000) to TunnelProbe.encodeName(payload, zone)
        }

        fun absorb(check: TunnelProbe.Check, reply: DnsWire.Reply) {
            if (check.outcome != Outcome.TUNNEL_REPLY) { lastFailure = check.outcome; return }
            if (reply.hasOpt) ednsSize = maxOf(ednsSize, reply.optSize)
            val data = check.txtPayload ?: return
            val pkts = TunnelProbe.downstreamPackets(data) ?: return
            for (p in pkts) for (s in TunnelProbe.kcpSegments(p)) {
                if (s.conv == conv && s.cmd == TunnelProbe.KCP_CMD_ACK && s.ts == baseTs + s.sn) acked.add(s.sn)
            }
        }

        DatagramSocket().use { socket ->
            socket.soTimeout = 300
            val buf = ByteArray(4096)
            // Sequential rounds.
            for (sn in 0 until rounds) {
                if (stop.get()) break
                val (id, name) = query(sn)
                val q = DnsWire.buildQuery(id, name)
                val start = System.currentTimeMillis()
                try { socket.send(DatagramPacket(q, q.size, addr)) } catch (_: Exception) { continue }
                val deadline = start + timeoutMs
                while (System.currentTimeMillis() < deadline) {
                    val pkt = DatagramPacket(buf, buf.size)
                    try { socket.receive(pkt) } catch (_: SocketTimeoutException) { continue }
                    if (pkt.address.hostAddress != ip) continue
                    val reply = DnsWire.parseReply(buf, pkt.length) ?: continue
                    if (reply.id != id) continue
                    val check = TunnelProbe.classify(reply, name)
                    absorb(check, reply)
                    if (check.outcome == Outcome.TUNNEL_REPLY) {
                        replies++
                        times.add(System.currentTimeMillis() - start)
                    }
                    break
                }
            }
            // Burst: all at once, then collect.
            var burstReplies = 0
            var burstSent = 0
            if (!stop.get() && burst > 0) {
                val waiting = HashMap<Int, String>()
                for (k in 0 until burst) {
                    val (id, name) = query(rounds + k)
                    if (waiting.containsKey(id)) continue
                    waiting[id] = name
                    val q = DnsWire.buildQuery(id, name)
                    try { socket.send(DatagramPacket(q, q.size, addr)); burstSent++ } catch (_: Exception) {}
                }
                val deadline = System.currentTimeMillis() + timeoutMs + 1000
                while (waiting.isNotEmpty() && System.currentTimeMillis() < deadline) {
                    val pkt = DatagramPacket(buf, buf.size)
                    try { socket.receive(pkt) } catch (_: SocketTimeoutException) { continue }
                    if (pkt.address.hostAddress != ip) continue
                    val reply = DnsWire.parseReply(buf, pkt.length) ?: continue
                    val name = waiting.remove(reply.id) ?: continue
                    val check = TunnelProbe.classify(reply, name)
                    absorb(check, reply)
                    if (check.outcome == Outcome.TUNNEL_REPLY) burstReplies++
                }
            }
            val echoes = acked.count { it < rounds }
            val sorted = times.sorted()
            val verdict = when {
                acked.isEmpty() -> Verdict.FAIL
                replies * 10 >= rounds * 8 && (burstSent == 0 || burstReplies * 4 >= burstSent * 3) -> Verdict.GOOD
                else -> Verdict.WEAK
            }
            return Verified(
                ip = ip,
                verdict = verdict,
                rounds = rounds,
                replies = replies,
                echoes = echoes,
                medianMs = if (sorted.isEmpty()) -1 else sorted[sorted.size / 2],
                worstMs = sorted.lastOrNull() ?: -1,
                burstSent = burstSent,
                burstReplies = burstReplies,
                ednsSize = ednsSize,
                lastFailure = lastFailure,
                testedAt = System.currentTimeMillis(),
            )
        }
    }

    companion object {
        fun ipBytes(v: Long) = byteArrayOf((v shr 24).toByte(), (v shr 16).toByte(), (v shr 8).toByte(), v.toByte())

        /** Lower case, no scheme, no surrounding dots; null when it cannot be a tunnel zone. */
        fun normalizeZone(text: String): String? {
            val z = text.trim().lowercase().removePrefix("https://").removePrefix("http://").trim('.', '/', ' ')
            if (z.length < 3 || !z.contains('.') || z.length > 200) return null
            if (!z.split('.').all { it.isNotEmpty() && it.length <= 63 && it.all { c -> c in 'a'..'z' || c in '0'..'9' || c == '-' } }) return null
            // Leave room for a real payload: a zone this long leaves no space for the ClientID.
            if (TunnelProbe.maxPayload(z) < 40) return null
            return z
        }
    }
}
