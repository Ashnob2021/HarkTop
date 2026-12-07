package com.hark.resolver.core

/** An IPv4 block: [base] is the network address as an unsigned 32-bit value. */
data class Cidr(val base: Long, val bits: Int) {
    val size: Long get() = 1L shl (32 - bits)
    fun contains(ip: Long) = ip >= base && ip < base + size
    override fun toString() = "${Ipv4.format(base)}/$bits"

    companion object {
        /** "a.b.c.d/n" (n 8..32) or a bare IP as /32; null when invalid. */
        fun parse(text: String): Cidr? {
            val t = text.trim()
            if (t.isEmpty()) return null
            val parts = t.split("/")
            if (parts.size > 2) return null
            val bits = if (parts.size == 2) parts[1].toIntOrNull() ?: return null else 32
            if (bits !in 8..32) return null
            val ip = Ipv4.parse(parts[0]) ?: return null
            val mask = (0xffffffffL shl (32 - bits)) and 0xffffffffL
            return Cidr(ip and mask, bits)
        }
    }
}

object Ipv4 {
    fun parse(text: String): Long? {
        val o = text.trim().split(".")
        if (o.size != 4) return null
        var v = 0L
        for (s in o) {
            if (s.isEmpty() || s.length > 3 || !s.all { it.isDigit() }) return null
            val n = s.toInt()
            if (n > 255) return null
            v = (v shl 8) or n.toLong()
        }
        return v
    }

    fun format(v: Long) = "${(v shr 24) and 0xff}.${(v shr 16) and 0xff}.${(v shr 8) and 0xff}.${v and 0xff}"

    /** Addresses that can never be a resolver worth scanning (loopback, multicast, reserved...). */
    fun isUnscannable(v: Long): Boolean {
        val a = (v shr 24).toInt()
        return a == 0 || a == 127 || a >= 224
    }
}

/** A named set of blocks to scan. */
data class RangeSet(val id: String, val label: String, val asn: Int?, val cidrs: List<Cidr>) {
    val addressCount: Long get() = cidrs.sumOf { it.size }
    fun contains(ip: Long) = cidrs.any { it.contains(ip) }
}

object Ranges {
    /** CIDRs or IPs separated by spaces, commas or new lines; invalid entries are skipped. */
    fun parseManual(text: String): List<Cidr> =
        text.split(Regex("[\\s,;]+")).mapNotNull(Cidr::parse)

    /**
     * Every scannable address of [blocks] in the given order (so the most
     * promising blocks come first), each address once even when blocks
     * overlap, skipping .0 and .255 inside blocks of /24 or larger (network
     * and broadcast in most deployments). CIDR blocks are either nested or
     * disjoint, so a block is skipped when an earlier one holds it, and only
     * the earlier blocks it holds are checked per address.
     */
    fun addresses(blocks: List<Cidr>): Sequence<Long> = sequence {
        val done = ArrayList<Cidr>()
        for (c in blocks) {
            if (done.any { it.bits <= c.bits && it.contains(c.base) }) continue
            val inner = done.filter { it.bits > c.bits && c.contains(it.base) }
            for (i in 0 until c.size) {
                val v = c.base + i
                if (Ipv4.isUnscannable(v)) continue
                val last = v and 0xff
                if (c.bits <= 24 && (last == 0L || last == 255L)) continue
                if (inner.isNotEmpty() && inner.any { it.contains(v) }) continue
                yield(v)
            }
            done.add(c)
        }
    }

    fun total(blocks: List<Cidr>): Long {
        // Exact count of unique addresses would need merging; an upper bound is enough for progress.
        return blocks.sumOf { it.size }
    }

    /** The /24 around [ip]. */
    fun slash24(ip: Long) = Cidr(ip and 0xffffff00L, 24)
}
