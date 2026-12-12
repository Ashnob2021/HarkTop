package com.hark.dan.core

import java.security.SecureRandom

/**
 * Loopback addresses: the random one each session's SOCKS5 proxy binds to, and
 * the check that keeps listeners opened through extra flags off the LAN.
 */
object Loopback {
    private val rng = SecureRandom()

    /**
     * A random address in 127.0.0.0/8 other than 127.0.0.1. Linux routes the whole
     * /8 to `lo`, so it binds without any setup; an app scanning 127.0.0.1 for an
     * open SOCKS5 port finds nothing, and the search space grows by about 2^24.
     */
    fun randomHost(): String {
        while (true) {
            val b = rng.nextInt(256)
            val c = rng.nextInt(256)
            val d = 1 + rng.nextInt(254)
            if (b == 0 && c == 0 && d == 1) continue
            return "127.$b.$c.$d"
        }
    }

    /** A random port in 20000..60999, away from the ports apps usually probe. */
    fun randomPort(): Int = 20000 + rng.nextInt(41000)

    private val V4 = Regex("^(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})$")

    fun isLoopbackHost(host: String): Boolean {
        val h = host.trim().removePrefix("[").removeSuffix("]").lowercase()
        if (h == "localhost" || h == "::1" || h == "0:0:0:0:0:0:0:1") return true
        val m = V4.matchEntire(h) ?: return false
        val parts = m.groupValues.drop(1).map { it.toInt() }
        return parts.all { it in 0..255 } && parts[0] == 127
    }

    /**
     * True when [value] is `host:port` (or `[v6]:port`) with a loopback host and a
     * valid port. A bare port, `0.0.0.0:…`, `:1820` or a LAN address is false.
     */
    fun isLoopbackHostPort(value: String): Boolean {
        val v = value.trim()
        val host: String
        val port: String
        if (v.startsWith("[")) {
            val end = v.indexOf(']')
            if (end < 0 || end + 1 >= v.length || v[end + 1] != ':') return false
            host = v.substring(1, end)
            port = v.substring(end + 2)
        } else {
            val i = v.lastIndexOf(':')
            if (i <= 0) return false
            host = v.substring(0, i)
            port = v.substring(i + 1)
            if (host.contains(':')) return false
        }
        val p = port.toIntOrNull() ?: return false
        return p in 1..65535 && isLoopbackHost(host)
    }
}
