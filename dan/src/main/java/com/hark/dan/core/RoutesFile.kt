package com.hark.dan.core

/**
 * The `--routes` file the core reads: a `[block]` section and a `[direct]` section,
 * one rule per line, in the core's own rule syntax (routing.rs): a bare name covers
 * itself and every subdomain, `full:`/`keyword:`/`regexp:` prefixes, a network or a
 * bare address, `port:N[-M]`, or `private`. Block is checked first, then direct;
 * everything else goes through the tunnel.
 *
 * Direct traffic leaves from DAN's own uid, which is outside the VPN: it goes out
 * on the real network with the real (Iranian) address, by design.
 */
object RoutesFile {

    /**
     * Iranian services whose sites are not under .ir, that refuse or slow down
     * foreign addresses. Kept short on purpose: the user's own list covers the rest.
     */
    val IR_SITES: List<String> = listOf(
        "aparat.com", "digikala.com", "digistyle.com", "filimo.com", "telewebion.com",
        "varzesh3.com", "torob.com", "eitaa.com", "bale.ai", "tamasha.com", "namasha.com",
        "sheypoor.com", "ninisite.com",
    )

    private val RULE_PREFIX = setOf("domain", "suffix", "full", "exact", "keyword", "regexp", "regex", "ip", "cidr", "port", "geoip", "geosite")

    /** Splits the user's text into entries the way the core does (newlines, commas, semicolons), dropping comments. */
    fun entries(text: String): List<String> =
        text.split('\n', ',', ';').map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }

    /**
     * Returns the first entry the core would drop or misfile, or null when all are fine.
     * A `[section]` header inside a list would switch the file's section, so it is refused.
     */
    fun badEntry(text: String): String? = entries(text).firstOrNull { e ->
        when {
            e.startsWith("[") -> true
            e.any { it.isWhitespace() } -> true
            e.contains(':') && !e.contains('.') && !e.contains('/') -> {
                // kind:value (or a bare IPv6 address, which has more than one colon)
                val kind = e.substringBefore(':').lowercase()
                e.count { it == ':' } < 2 && kind !in RULE_PREFIX
            }
            else -> false
        }
    }

    /** The file's text, or null when the Routing section has no rules at all. */
    fun render(r: Routing, irRanges: List<String>): String? {
        if (r.isEmpty) return null
        val sb = StringBuilder()
        sb.append("# written by DAN from its Routing section; rewritten on every connect\n")
        sb.append("[block]\n")
        entries(r.customBlock).forEach { sb.append(it).append('\n') }
        sb.append("[direct]\n")
        if (r.directLan) sb.append("private\n")
        if (r.directIrDomains) sb.append("ir\n")
        if (r.directIrSites) IR_SITES.forEach { sb.append(it).append('\n') }
        if (r.directIrIps) irRanges.forEach { sb.append(it).append('\n') }
        entries(r.customDirect).forEach { sb.append(it).append('\n') }
        return sb.toString()
    }

    /** Reads the bundled range list: one network per line, `#` comments ignored. */
    fun parseRanges(text: String): List<String> =
        text.lineSequence().map { it.trim() }.filter { it.isNotEmpty() && !it.startsWith("#") }.toList()
}
