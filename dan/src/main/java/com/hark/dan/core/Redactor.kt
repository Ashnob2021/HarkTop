package com.hark.dan.core

/**
 * Masks what identifies the user before the log leaves the app (the Copy button):
 * device ids and other UUIDs, email addresses, IP addresses other than Cloudflare's
 * public gateway ranges and its resolvers, credentials in URLs, values of secret
 * flags, and long tokens or keys (except the public gateway key a TLS pin warning names). The on-screen log keeps the full text; it lives
 * in memory only.
 */
object Redactor {

    private val UUID = Regex("\\b[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}\\b")
    private val EMAIL = Regex("[A-Za-z0-9._%+\\-]+@[A-Za-z0-9.\\-]+\\.[A-Za-z]{2,}")
    private val URL_USERINFO = Regex("([A-Za-z][A-Za-z0-9+.\\-]*://)[^/@\\s]+@")
    private val KEYED = Regex(
        "(?i)\\b(device(?:[_ ]?id)?|account(?:[_ ]?id)?|license|token|access[_-]?token|secret|password|passwd|private[_ ]?key|client[_ ]?id|jwt|auth(?:orization)?)(\\s*[=:]\\s*\"?)([^\\s\",;]+)",
    )
    private val SECRET_FLAG = Regex("(" + CoreFlags.SECRET_VALUES.joinToString("|") { Regex.escape(it) } + ")\\s+(\\S+)")
    private val JWT = Regex("\\beyJ[A-Za-z0-9_\\-]{8,}\\.[A-Za-z0-9_\\-]{8,}\\.[A-Za-z0-9_\\-]{8,}\\b")
    private val LONG_TOKEN = Regex("(?<![A-Za-z0-9+/=_\\-])[A-Za-z0-9+/_\\-]{32,}={0,2}(?![A-Za-z0-9+/=_\\-])")
    /** The SPKI hash aether prints when a gateway's key matches no pin: Cloudflare's public key, not the user's. */
    private val PIN_KEY_CONTEXT = Regex("(?:gateway's key|unpinned key) $")
    private val IPV4 = Regex("(?<![0-9.])(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})\\.(\\d{1,3})(?![0-9])(?!\\.\\d)")
    private val IPV6 = Regex("(?<![0-9A-Fa-f:.])(?:[0-9A-Fa-f]{0,4}:){2,7}[0-9A-Fa-f]{0,4}(?![0-9A-Fa-f:])")

    /** Cloudflare networks that are public infrastructure, not the user: WARP/MASQUE gateways and 1.1.1.1. */
    private val KEEP_V4: List<Pair<Long, Int>> = listOf(
        "162.159.0.0" to 16,
        "188.114.96.0" to 20,
        "1.1.1.1" to 32,
        "1.0.0.1" to 32,
    ).map { (a, p) -> v4(a)!! to p }

    private fun v4(s: String): Long? {
        val p = s.split('.')
        if (p.size != 4) return null
        var n = 0L
        for (x in p) {
            val v = x.toIntOrNull() ?: return null
            if (v !in 0..255) return null
            n = (n shl 8) or v.toLong()
        }
        return n
    }

    private fun keepV4(ip: String): Boolean {
        val n = v4(ip) ?: return true // not an address after all (e.g. a version number like 1.2.3.400)
        return KEEP_V4.any { (net, prefix) ->
            val mask = if (prefix == 0) 0L else (0xFFFFFFFFL shl (32 - prefix)) and 0xFFFFFFFFL
            (n and mask) == (net and mask)
        }
    }

    private fun looksLikeV6(s: String): Boolean {
        val colons = s.count { it == ':' }
        if (!(s.contains("::") || colons >= 5)) return false // keeps clock times like 20:35:12 intact
        if (s.none { it.isLetterOrDigit() }) return false
        return s.split(':').all { it.length <= 4 }
    }

    private fun keepV6(s: String): Boolean {
        val l = s.lowercase()
        // 2606:4700:110::/48 is the address WARP assigns to this device inside the tunnel.
        return (l.startsWith("2606:4700:") && !l.startsWith("2606:4700:110:")) || l == "::1" || l == "::"
    }

    fun line(input: String): String {
        var s = input
        s = URL_USERINFO.replace(s) { it.groupValues[1] + "***@" }
        s = SECRET_FLAG.replace(s) { it.groupValues[1] + " ***" }
        s = EMAIL.replace(s, "<email>")
        s = UUID.replace(s, "<id>")
        s = JWT.replace(s, "<token>")
        s = KEYED.replace(s) { it.groupValues[1] + it.groupValues[2] + "<redacted>" }
        s = IPV4.replace(s) { m -> if (keepV4(m.value)) m.value else "<ip>" }
        s = IPV6.replace(s) { m -> if (!looksLikeV6(m.value) || keepV6(m.value)) m.value else "<ip6>" }
        val before = s
        s = LONG_TOKEN.replace(s) { m ->
            val lead = before.substring(maxOf(0, m.range.first - 20), m.range.first)
            if (m.value.startsWith("/") || PIN_KEY_CONTEXT.containsMatchIn(lead)) m.value else "<token>"
        }
        return s
    }

    fun all(lines: List<String>): String = lines.joinToString("\n") { line(it) }
}
