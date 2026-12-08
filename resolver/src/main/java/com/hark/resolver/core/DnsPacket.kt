// Ported from SlipNet by anonvector, AGPL-3.0
// (ResolverScannerRepositoryImpl.kt: buildDnsQuery, buildDnsQueryWithEdns0,
// hasOptRecord, skipDnsName, parseDnsResponse, readDnsName, skipQuestionSection,
// parseNsFromSection, parseDnsNsResponse, getParentDomain, base32Encode,
// dotifyBase32, generateRandomSubdomain). Pure functions, bounds-checked.
package com.hark.resolver.core

import java.io.ByteArrayOutputStream
import kotlin.random.Random

object DnsPacket {
    const val TYPE_A = 1
    const val TYPE_NS = 2
    const val TYPE_TXT = 16
    const val TYPE_OPT = 41

    const val RCODE_NOERROR = 0
    const val RCODE_FORMERR = 1
    const val RCODE_NXDOMAIN = 3

    private fun ByteArrayOutputStream.u16(v: Int) { write((v shr 8) and 0xff); write(v and 0xff) }

    private fun ByteArrayOutputStream.name(domain: String) {
        for (label in domain.trimEnd('.').split('.')) {
            if (label.isEmpty()) continue
            val b = label.toByteArray(Charsets.US_ASCII)
            require(b.size <= 63) { "label too long" }
            write(b.size); write(b)
        }
        write(0)
    }

    /** Standard query with RD set, one question, no OPT record. */
    fun buildQuery(domain: String, type: Int = TYPE_A, id: Int = Random.nextInt(0x10000)): ByteArray {
        val out = ByteArrayOutputStream(64 + domain.length)
        out.u16(id); out.u16(0x0100); out.u16(1); out.u16(0); out.u16(0); out.u16(0)
        out.name(domain); out.u16(type); out.u16(1)
        return out.toByteArray()
    }

    /** As [buildQuery] plus an OPT pseudo-RR advertising [udpPayloadSize] (RFC 6891, no DO bit). */
    fun buildQueryWithEdns0(domain: String, type: Int, udpPayloadSize: Int, id: Int = Random.nextInt(0x10000)): ByteArray {
        val out = ByteArrayOutputStream(80 + domain.length)
        out.u16(id); out.u16(0x0100); out.u16(1); out.u16(0); out.u16(0); out.u16(1)
        out.name(domain); out.u16(type); out.u16(1)
        out.write(0); out.u16(TYPE_OPT); out.u16(udpPayloadSize); out.write(0); out.write(0); out.u16(0); out.u16(0)
        return out.toByteArray()
    }

    private fun u16(b: ByteArray, p: Int) = ((b[p].toInt() and 0xff) shl 8) or (b[p + 1].toInt() and 0xff)

    fun id(b: ByteArray, len: Int) = if (len >= 2) u16(b, 0) else -1
    fun rcode(b: ByteArray, len: Int) = if (len >= 4) b[3].toInt() and 0x0f else -1
    fun isResponse(b: ByteArray, len: Int) = len >= 12 && (b[2].toInt() and 0x80) != 0

    /** Offset just after the name at [start] (labels or a compression pointer); null when it runs off the end. */
    fun skipName(b: ByteArray, start: Int, len: Int): Int? {
        var p = start
        while (p < len) {
            val l = b[p].toInt() and 0xff
            if (l == 0) return p + 1
            if (l and 0xc0 == 0xc0) return if (p + 2 <= len) p + 2 else null
            p += 1 + l
        }
        return null
    }

    /** Name at [start], following compression pointers; returns the name and the offset after it in place. */
    fun readName(b: ByteArray, len: Int, start: Int): Pair<String, Int> {
        val parts = ArrayList<String>()
        var p = start
        var jumped = false
        var ret = -1
        var guard = 0
        while (p < len && guard++ < 128) {
            val l = b[p].toInt() and 0xff
            if (l == 0) { p++; break }
            if (l and 0xc0 == 0xc0) {
                if (p + 1 >= len) break
                if (!jumped) ret = p + 2
                p = ((l and 0x3f) shl 8) or (b[p + 1].toInt() and 0xff)
                jumped = true
                continue
            }
            p++
            if (p + l > len) break
            parts.add(String(b, p, l, Charsets.ISO_8859_1))
            p += l
        }
        return parts.joinToString(".") to if (jumped) ret else p
    }

    /** Offset of the answer section; [len] when malformed. */
    fun skipQuestions(b: ByteArray, len: Int): Int {
        if (len < 12) return len
        var p = 12
        repeat(u16(b, 4)) {
            p = skipName(b, p, len) ?: return len
            p += 4
        }
        return minOf(p, len)
    }

    /** First A record in the answer section of a NOERROR reply. */
    fun firstA(b: ByteArray, len: Int): String? {
        if (len < 12 || rcode(b, len) != RCODE_NOERROR) return null
        val an = u16(b, 6)
        var p = skipQuestions(b, len)
        repeat(an) {
            p = skipName(b, p, len) ?: return null
            if (p + 10 > len) return null
            val type = u16(b, p)
            val rdlen = u16(b, p + 8)
            p += 10
            if (p + rdlen > len) return null
            if (type == TYPE_A && rdlen == 4) {
                return "${b[p].toInt() and 0xff}.${b[p + 1].toInt() and 0xff}.${b[p + 2].toInt() and 0xff}.${b[p + 3].toInt() and 0xff}"
            }
            p += rdlen
        }
        return null
    }

    /** NS host names from the answer section, or from the authority section when the answers have none. */
    fun nsNames(b: ByteArray, len: Int): List<String> {
        if (len < 12) return emptyList()
        val an = u16(b, 6)
        val ns = u16(b, 8)
        val out = ArrayList<String>()
        fun section(start: Int, count: Int): Int {
            var p = start
            for (i in 0 until count) {
                if (p >= len) break
                p = readName(b, len, p).second
                if (p < 0 || p + 10 > len) break
                val type = u16(b, p)
                val rdlen = u16(b, p + 8)
                p += 10
                if (type == TYPE_NS && p + rdlen <= len) {
                    val n = readName(b, len, p).first
                    if (n.isNotEmpty()) out.add(n)
                }
                p += rdlen
            }
            return p
        }
        val after = section(skipQuestions(b, len), an)
        if (out.isEmpty() && ns > 0) section(after, ns)
        return out
    }

    /** Whether the additional section carries an OPT record. */
    fun hasOpt(b: ByteArray, len: Int): Boolean {
        if (len < 12) return false
        val qd = u16(b, 4); val an = u16(b, 6); val ns = u16(b, 8); val ar = u16(b, 10)
        if (ar == 0) return false
        var p = 12
        repeat(qd) {
            p = skipName(b, p, len) ?: return false
            p += 4
            if (p > len) return false
        }
        repeat(an + ns) {
            p = skipName(b, p, len) ?: return false
            if (p + 10 > len) return false
            p += 10 + u16(b, p + 8)
            if (p > len) return false
        }
        repeat(ar) {
            p = skipName(b, p, len) ?: return false
            if (p + 10 > len) return false
            if (u16(b, p) == TYPE_OPT) return true
            p += 10 + u16(b, p + 8)
            if (p > len) return false
        }
        return false
    }

    /**
     * For a tunnel domain like t.example.com the delegation lives in the
     * parent zone; the tunnel server itself cannot answer NS or plain queries.
     */
    fun parentDomain(domain: String): String {
        val labels = domain.split(".")
        return if (labels.size > 2) labels.drop(1).joinToString(".") else domain
    }

    fun randomLabel(rnd: Random = Random.Default): String {
        val chars = "abcdefghijklmnopqrstuvwxyz0123456789"
        return String(CharArray(8) { chars[rnd.nextInt(chars.length)] })
    }

    /** RFC 4648 base32 (A-Z 2-7), no padding: the dnstt alphabet. */
    fun base32(data: ByteArray): String {
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
        val sb = StringBuilder((data.size * 8 + 4) / 5)
        var buf = 0
        var bits = 0
        for (x in data) {
            buf = (buf shl 8) or (x.toInt() and 0xff)
            bits += 8
            while (bits >= 5) { bits -= 5; sb.append(alphabet[(buf shr bits) and 0x1f]) }
        }
        if (bits > 0) sb.append(alphabet[(buf shl (5 - bits)) and 0x1f])
        return sb.toString()
    }

    /** Dots every 57 characters from the right; the first label takes the remainder. */
    fun dotify(encoded: String): String {
        if (encoded.length <= 57) return encoded
        val sb = StringBuilder(encoded.length + encoded.length / 57)
        var remaining = encoded.length
        var pos = 0
        val first = remaining % 57
        if (first > 0) {
            sb.append(encoded, 0, first)
            pos = first
            remaining -= first
            if (remaining > 0) sb.append('.')
        }
        while (remaining > 0) {
            val end = pos + minOf(57, remaining)
            sb.append(encoded, pos, end)
            remaining -= end - pos
            pos = end
            if (remaining > 0) sb.append('.')
        }
        return sb.toString()
    }

    /**
     * Random payload length for the tunnel-realism query: about what dnstt
     * would send, capped at 130 bytes so the QNAME stays under 255 octets.
     * [querySize] 0 means full capacity.
     */
    fun realismPayloadLength(domain: String, querySize: Int): Int {
        val maxRandLen = 130
        if (querySize <= 0) return maxRandLen
        val suffixLen = domain.length + 2
        val overhead = 12 + 4 + suffixLen
        val available = (querySize - overhead).coerceAtLeast(10)
        return (available * 5 / 9).coerceIn(8, maxRandLen)
    }
}
