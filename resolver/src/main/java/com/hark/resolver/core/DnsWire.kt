package com.hark.resolver.core

import java.io.ByteArrayOutputStream

/**
 * Minimal DNS wire format: a TXT query with EDNS(0), and a reply parser
 * that keeps what the tunnel checks need (rcode, flags, answers with their
 * names and rdata, whether an OPT record came back).
 */
object DnsWire {
    const val TYPE_TXT = 16
    const val TYPE_OPT = 41

    const val RCODE_NOERROR = 0
    const val RCODE_FORMERR = 1
    const val RCODE_SERVFAIL = 2
    const val RCODE_NXDOMAIN = 3
    const val RCODE_REFUSED = 5

    /** TXT query for [name], recursion desired, with an OPT record advertising [ednsSize]. */
    fun buildQuery(id: Int, name: String, ednsSize: Int = 4096): ByteArray {
        val out = ByteArrayOutputStream(300)
        fun u16(v: Int) { out.write((v shr 8) and 0xff); out.write(v and 0xff) }
        u16(id); u16(0x0100); u16(1); u16(0); u16(0); u16(1)
        for (label in name.trim('.').split('.')) {
            val b = label.toByteArray(Charsets.US_ASCII)
            require(b.size in 1..63) { "bad label length ${b.size}" }
            out.write(b.size); out.write(b)
        }
        out.write(0); u16(TYPE_TXT); u16(1)
        out.write(0); u16(TYPE_OPT); u16(ednsSize); u16(0); u16(0); u16(0)
        return out.toByteArray()
    }

    class Answer(val name: String, val type: Int, val rdata: ByteArray)

    class Reply(
        val id: Int,
        val rcode: Int,
        val truncated: Boolean,
        val answers: List<Answer>,
        val hasOpt: Boolean,
        val optSize: Int,
    )

    /** Parses a reply; null for anything that is not a well-formed DNS response. */
    fun parseReply(buf: ByteArray, len: Int = buf.size): Reply? {
        if (len < 12) return null
        fun u8(p: Int) = buf[p].toInt() and 0xff
        fun u16(p: Int) = (u8(p) shl 8) or u8(p + 1)
        val flags = u16(2)
        if (flags and 0x8000 == 0) return null
        val counts = IntArray(4) { u16(4 + it * 2) }
        var p = 12

        // Reads a (possibly compressed) name at [start]; returns name and the offset after it.
        fun readName(start: Int): Pair<String, Int>? {
            val labels = ArrayList<String>()
            var q = start
            var end = -1
            var hops = 0
            while (true) {
                if (q >= len) return null
                val l = u8(q)
                when {
                    l == 0 -> { if (end < 0) end = q + 1; break }
                    l and 0xc0 == 0xc0 -> {
                        if (q + 1 >= len || ++hops > 32) return null
                        if (end < 0) end = q + 2
                        q = ((l and 0x3f) shl 8) or u8(q + 1)
                    }
                    l and 0xc0 != 0 -> return null
                    else -> {
                        if (q + 1 + l > len) return null
                        labels.add(String(buf, q + 1, l, Charsets.ISO_8859_1).lowercase())
                        q += 1 + l
                    }
                }
            }
            return labels.joinToString(".") to end
        }

        repeat(counts[0]) {
            val (_, next) = readName(p) ?: return null
            p = next + 4
        }
        val answers = ArrayList<Answer>()
        var hasOpt = false
        var optSize = 0
        for (section in 1..3) {
            repeat(counts[section]) {
                val (name, next) = readName(p) ?: return null
                p = next
                if (p + 10 > len) return null
                val type = u16(p)
                val cls = u16(p + 2)
                val rdlen = u16(p + 8)
                p += 10
                if (p + rdlen > len) return null
                if (section == 1) answers.add(Answer(name, type, buf.copyOfRange(p, p + rdlen)))
                if (section == 3 && type == TYPE_OPT) { hasOpt = true; optSize = cls }
                p += rdlen
            }
        }
        return Reply(u16(0), flags and 0x0f, flags and 0x0200 != 0, answers, hasOpt, optSize)
    }

    /** Concatenates the character-strings of a TXT rdata; null when malformed. */
    fun txtBytes(rdata: ByteArray): ByteArray? {
        val out = ByteArrayOutputStream(rdata.size)
        var p = 0
        while (p < rdata.size) {
            val l = rdata[p].toInt() and 0xff
            if (p + 1 + l > rdata.size) return null
            out.write(rdata, p + 1, l)
            p += 1 + l
        }
        return out.toByteArray()
    }
}
