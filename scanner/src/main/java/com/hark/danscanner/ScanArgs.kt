package com.hark.danscanner

/** What one scan asks of the core. MASQUE only. */
data class ScanOptions(
    val h2: Boolean = true,
    val fragment: Boolean = false,
    val scan: String = "thorough",
    /** `--noize` profile, or null to let the core pick. */
    val noize: String? = "gfw",
    /** `--exit-loc` spec (DE, !IR, DE,NL), or null for none. */
    val exit: String? = null,
    val tlsVerify: Boolean = true,
)

object ScanArgs {
    val SCAN_MODES = listOf("turbo", "balanced", "thorough", "verified", "ironclad")
    val NOIZE = listOf("default", "off", "light", "firewall", "balanced", "gfw", "aggressive")

    private val EXIT_SPEC = Regex("^(!|=!|!=)?[A-Za-z]{2}(,[A-Za-z]{2})*$")

    /** Normalised `--exit-loc` text, null when blank, or throws on text the core would not read. */
    fun exitSpec(raw: String): String? {
        val t = raw.replace(" ", "").uppercase()
        if (t.isEmpty()) return null
        require(EXIT_SPEC.matches(t)) { "exit country: two-letter codes, e.g. DE or !IR" }
        return t
    }

    /**
     * The core's arguments for a MASQUE scan. The core runs a whole session after it picks a
     * gateway; the app stops it once [ScanMatcher] has the gateway, so the SOCKS listener is
     * never used. Every terminal question is answered by a flag.
     */
    fun build(o: ScanOptions, configPath: String, libDir: String, host: String, port: Int): List<String> {
        require(o.scan in SCAN_MODES) { "unknown scan mode ${o.scan}" }
        val a = ArrayList<String>()
        a += listOf("--config", configPath)
        a += listOf("--native-lib-dir", libDir)
        a += listOf("--bind", "$host:$port")
        a += "-4"
        a += "--masque"
        if (o.h2) {
            a += "--h2"
            if (o.fragment) a += "--fragment"
        } else {
            a += "--h3"
        }
        a += listOf("--scan", o.scan)
        o.noize?.takeIf { it != "default" }?.let {
            require(it in NOIZE) { "unknown noize profile $it" }
            a += listOf("--noize", it)
        }
        a += "--no-quick-reconnect"
        if (o.tlsVerify) a += "--tls-verify"
        o.exit?.let { a += listOf("--exit-loc", it) }
        return a
    }
}
