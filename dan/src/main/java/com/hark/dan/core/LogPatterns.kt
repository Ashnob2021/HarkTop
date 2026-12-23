package com.hark.dan.core

/** What DAN reads out of the core's log lines (v2.5.0 wording, unchanged in v2.5.4, from the modes and tls sources). */
object LogPatterns {

    private val EDGE = Regex(
        "(?:using cloudflare edge|using forced peer|cached gateway|retrying last known-good gateway|MASQUE transport: HTTP/[23] \\((?:QUIC|TCP)\\) to)\\s+(\\d{1,3}(?:\\.\\d{1,3}){3}:\\d{1,5})",
    )

    /** The gateway (`ip:port`) a line says the core is using, or null. */
    fun edge(line: String): String? {
        val m = EDGE.find(line) ?: return null
        val ep = m.groupValues[1]
        return if (CommandBuilder.isIpv4Endpoint(ep)) ep else null
    }

    private val TLS_FAIL = Regex(
        "tls pin:|certificate verify failed|CERTIFICATE_VERIFY_FAILED|unable to get local issuer|self[- ]signed certificate|bad certificate|BAD_CERTIFICATE|CERTIFICATE_UNKNOWN|no peer certificate",
        RegexOption.IGNORE_CASE,
    )

    /** True when a line reports a certificate check that failed (the kind --tls-verify can cause). */
    fun tlsFailure(line: String): Boolean = TLS_FAIL.containsMatchIn(line)
}
