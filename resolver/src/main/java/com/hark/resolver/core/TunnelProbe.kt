package com.hark.resolver.core

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.random.Random

/**
 * Builds queries in the real dnstt wire format (the format NoizDNS clients
 * also use against the same server) and checks replies the way a tunnel
 * client would see them.
 *
 * Query name: base32(ClientID[8] + padding + length-prefixed packets),
 * lower case, no padding, split into labels of at most 63, then the zone.
 * The server answers a valid query with NOERROR and exactly one TXT record
 * for the same name, whose data is a list of 16-bit length-prefixed
 * packets. It also requires the requester's EDNS payload size to be at
 * least 1232, otherwise it returns FORMERR: a resolver that strips or
 * shrinks EDNS on its way to the server fails here, as it would in the
 * tunnel.
 *
 * The verification probe carries one KCP PUSH segment with a random
 * conversation id and timestamp. dnstt's KCP layer acknowledges it, and the
 * ACK comes back in the TXT data echoing both values: 64 random bits that
 * only the real tunnel server can return.
 */
object TunnelProbe {

    const val MAX_NAME = 253
    private const val B32 = "abcdefghijklmnopqrstuvwxyz234567"
    const val KCP_CMD_PUSH = 81
    const val KCP_CMD_ACK = 82
    const val KCP_OVERHEAD = 24

    fun base32(data: ByteArray): String {
        val sb = StringBuilder((data.size * 8 + 4) / 5)
        var buffer = 0
        var bits = 0
        for (b in data) {
            buffer = (buffer shl 8) or (b.toInt() and 0xff)
            bits += 8
            while (bits >= 5) {
                sb.append(B32[(buffer shr (bits - 5)) and 31])
                bits -= 5
            }
        }
        if (bits > 0) sb.append(B32[(buffer shl (5 - bits)) and 31])
        return sb.toString()
    }

    fun base32Decode(text: String): ByteArray {
        val out = ByteArrayOutputStream()
        var buffer = 0
        var bits = 0
        for (c in text.lowercase()) {
            val v = B32.indexOf(c)
            require(v >= 0) { "not base32: $c" }
            buffer = (buffer shl 5) or v
            bits += 5
            if (bits >= 8) {
                out.write((buffer shr (bits - 8)) and 0xff)
                bits -= 8
            }
        }
        return out.toByteArray()
    }

    /** Text length of a query name for a payload of [payloadLen] bytes under [zone]. */
    fun nameLength(payloadLen: Int, zone: String): Int {
        val chars = (payloadLen * 8 + 4) / 5
        val labels = (chars + 62) / 63
        return chars + labels + zone.length // one dot per label
    }

    /** The largest payload whose name still fits in 253 characters; 0 if even a ClientID does not fit. */
    fun maxPayload(zone: String): Int {
        var n = 0
        while (nameLength(n + 1, zone) <= MAX_NAME) n++
        return n
    }

    fun encodeName(payload: ByteArray, zone: String): String {
        val b = base32(payload)
        return b.chunked(63).joinToString(".") + "." + zone
    }

    /**
     * Payload = ClientID + random padding + packets. The padding fills the
     * name up to the longest a real client would send ([fill] true), so a
     * resolver that drops long names fails here, and it makes every name
     * unique so no cache can answer it.
     */
    fun buildPayload(clientId: ByteArray, packets: List<ByteArray>, zone: String, fill: Boolean, rnd: Random = Random): ByteArray {
        require(clientId.size == 8)
        val dataLen = packets.sumOf { 1 + it.size }
        val minPad = 1
        val target = if (fill) maxPayload(zone) else 8 + minPad + dataLen + 8
        var pad = (target - 8 - dataLen).coerceAtLeast(minPad)
        val out = ByteArrayOutputStream(target)
        out.write(clientId)
        while (pad > 0) {
            // A prefix byte 0xe0+n means n padding bytes follow (n <= 31).
            val n = minOf(pad - 1, 31)
            out.write(0xe0 + n)
            out.write(rnd.nextBytes(n))
            pad -= 1 + n
        }
        for (p in packets) {
            require(p.size < 0xe0)
            out.write(p.size)
            out.write(p)
        }
        return out.toByteArray()
    }

    fun kcpPush(conv: Int, ts: Int, sn: Int): ByteArray =
        ByteBuffer.allocate(KCP_OVERHEAD).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(conv).put(KCP_CMD_PUSH.toByte()).put(0).putShort(128)
            .putInt(ts).putInt(sn).putInt(0).putInt(0).array()

    data class KcpSegment(val conv: Int, val cmd: Int, val ts: Int, val sn: Int)

    /** Splits a TXT payload into its 16-bit length-prefixed packets; null when the framing is broken. */
    fun downstreamPackets(data: ByteArray): List<ByteArray>? {
        val out = ArrayList<ByteArray>()
        var p = 0
        while (p < data.size) {
            if (p + 2 > data.size) return null
            val l = ((data[p].toInt() and 0xff) shl 8) or (data[p + 1].toInt() and 0xff)
            if (p + 2 + l > data.size) return null
            out.add(data.copyOfRange(p + 2, p + 2 + l))
            p += 2 + l
        }
        return out
    }

    /** All KCP segments in a downstream packet (one packet may hold several). */
    fun kcpSegments(packet: ByteArray): List<KcpSegment> {
        val out = ArrayList<KcpSegment>()
        val bb = ByteBuffer.wrap(packet).order(ByteOrder.LITTLE_ENDIAN)
        while (bb.remaining() >= KCP_OVERHEAD) {
            val conv = bb.int
            val cmd = bb.get().toInt() and 0xff
            bb.get(); bb.short
            val ts = bb.int
            val sn = bb.int
            bb.int
            val len = bb.int
            out.add(KcpSegment(conv, cmd, ts, sn))
            if (len < 0 || len > bb.remaining()) break
            bb.position(bb.position() + len)
        }
        return out
    }

    enum class Outcome {
        /** NOERROR with our TXT record: the real tunnel server answered through this resolver. */
        TUNNEL_REPLY,
        /** FORMERR: reaches a server but the EDNS size arriving there is under 1232. */
        EDNS_TOO_SMALL,
        /** Truncated reply: would force TCP, unusable for a UDP tunnel. */
        TRUNCATED,
        /** NXDOMAIN, or NOERROR without our TXT: a forged or hijacked answer. */
        FORGED,
        SERVFAIL,
        REFUSED,
        OTHER,
    }

    class Check(val outcome: Outcome, val txtPayload: ByteArray?)

    /** Classifies a reply to a query for [qname]. */
    fun classify(reply: DnsWire.Reply, qname: String): Check {
        if (reply.truncated) return Check(Outcome.TRUNCATED, null)
        when (reply.rcode) {
            DnsWire.RCODE_NOERROR -> {}
            DnsWire.RCODE_FORMERR -> return Check(Outcome.EDNS_TOO_SMALL, null)
            DnsWire.RCODE_SERVFAIL -> return Check(Outcome.SERVFAIL, null)
            DnsWire.RCODE_NXDOMAIN -> return Check(Outcome.FORGED, null)
            DnsWire.RCODE_REFUSED -> return Check(Outcome.REFUSED, null)
            else -> return Check(Outcome.OTHER, null)
        }
        val want = qname.trim('.').lowercase()
        val txt = reply.answers.filter { it.type == DnsWire.TYPE_TXT && it.name == want }
        if (txt.size != 1 || reply.answers.size != 1) return Check(Outcome.FORGED, null)
        val data = DnsWire.txtBytes(txt[0].rdata) ?: return Check(Outcome.FORGED, null)
        if (downstreamPackets(data) == null) return Check(Outcome.FORGED, null)
        return Check(Outcome.TUNNEL_REPLY, data)
    }

    /** True when [txtPayload] carries the ACK of our PUSH (same conv, ts and sn). */
    fun hasAck(txtPayload: ByteArray, conv: Int, ts: Int, sn: Int): Boolean {
        val pkts = downstreamPackets(txtPayload) ?: return false
        return pkts.any { pkt ->
            kcpSegments(pkt).any { it.conv == conv && it.cmd == KCP_CMD_ACK && it.sn == sn && it.ts == ts }
        }
    }
}
