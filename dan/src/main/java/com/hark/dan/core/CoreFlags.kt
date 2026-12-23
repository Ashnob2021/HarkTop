package com.hark.dan.core

/**
 * The option names the core's v2.5.4 command line accepts, taken from the match
 * arms of `parse_args` in aether/src/cli.rs (v2.5.0, plus --psiphon-tactics added by
 * v2.5.4; checked against `aether --help` of both builds). The core rejects anything else with "unknown option", and it has no
 * `--flag=value` form: a value is always the next argument.
 */
object CoreFlags {
    val WITH_VALUE: Set<String> = setOf(
        "--access-email", "--access-id", "--access-secret", "--access-token", "--api-address",
        "--api-host", "--api-sni", "--bind", "--config", "--dns", "--ech", "--ech-dns",
        "--ech-domain", "--exit-loc", "--exit-loc-secs", "--fragment-delay", "--fragment-size",
        "--gool-inner", "--gool-outer", "--gool-peer", "--gool-peers", "--h2-peer",
        "--handshake-via", "--http-proxy", "--inner-peer", "--ip", "--keepalive", "--log-level",
        "--mark", "--masque-config", "--masque-sni", "--mim-inner", "--mim-outer", "--mim-peers",
        "--nat64", "--native-lib-dir", "--noize", "--opener", "--organization", "--outer-peer",
        "--peer", "--perf", "--protocol", "--psiphon-bin", "--psiphon-bind", "--psiphon-cdn-ips",
        "--psiphon-cdn-sets", "--psiphon-cdn-sni", "--psiphon-config", "--psiphon-dir",
        "--psiphon-http", "--psiphon-mode", "--psiphon-region", "--psiphon-server-entries", "--psiphon-tactics",
        "--reconnect-secs", "--register", "--route-block", "--route-direct", "--routes", "--scan",
        "--startup-secs", "--stats-secs", "--team", "--tls-alps", "--tls-cert-compression",
        "--tls-ciphers", "--tls-groups", "--tls-key-shares", "--tls-server-padding",
        "--tls-sigalgs", "--tls-trust-anchors", "--tls13-ciphers", "--tor-bind", "--tor-bridge",
        "--tor-bridge-file", "--tor-dir", "--tor-http", "--tor-pt", "--tor-pt-dir",
        "--tor-relay-ports", "--tor-relays", "--upstream", "--validate-secs", "--wg-config",
        "--wg-peer", "--wiw-inner", "--wiw-outer", "--wiw-peers",
    )

    val SWITCHES: Set<String> = setOf(
        "--balanced", "--disable-extension-permutation", "--disable-grease",
        "--disable-ocsp-stapling", "--disable-sct", "--disable-session-ticket", "--dual",
        "--enable-ech-grease", "--enable-grease-sigalgs", "--fragment", "--gateway", "--gool",
        "--gool-classic", "--gool-scan", "--h2", "--h3", "--http2", "--insecure", "--ironclad",
        "--masque", "--masque-in-masque", "--mim", "--mim-scan", "--no-data-check",
        "--no-profile-retry", "--no-quic-v2", "--no-quick-reconnect", "--no-tor-bridges",
        "--psiphon", "--psiphon-only", "--psiphon-reverse", "--quic", "--quick-reconnect",
        "--stats", "--stealth", "--thorough", "--tls-verify", "--tor", "--tor-bridges",
        "--tor-only", "--tor-reverse", "--turbo", "--verbose", "--verified", "--version",
        "--warp", "--wg", "--wireguard", "--wiw", "--wiw-scan", "-4", "-6", "-v",
        "-h", "--help", "help",
    )

    /**
     * Options DAN sets itself, or that would break the session, so the extra-flags
     * field may not carry them: the SOCKS address, identity paths and routes file
     * are DAN's, psiphon is found through --native-lib-dir, --register/--help/--version
     * exit instead of running, and Tor is not shipped in this app.
     */
    fun reservedReason(flag: String): String? = when {
        flag == "--bind" -> "DAN picks the SOCKS address itself"
        flag in setOf("--config", "--wg-config", "--masque-config") -> "DAN keeps the identity files itself"
        flag in setOf("--native-lib-dir", "--psiphon-bin") -> "DAN points the core at its own psiphon"
        flag == "--routes" -> "DAN writes the routes file from the Routing section"
        flag == "--register" -> "it registers and exits instead of connecting"
        flag in setOf("-h", "--help", "help", "-v", "--version") -> "it prints and exits instead of connecting"
        flag.startsWith("--tor") || flag == "--no-tor-bridges" -> "Tor is not included in DAN"
        else -> null
    }

    /**
     * Options that open a listener: their address must stay on loopback, since
     * the proxies they open have no authentication (a 0.0.0.0 value would share
     * the tunnel with everyone on the Wi-Fi or hotspot).
     */
    val LISTEN_ADDRESS: Set<String> = setOf("--http-proxy", "--psiphon-bind", "--psiphon-http")

    /**
     * Options whose value must never be shown in the log or the UI: credentials,
     * and the Zero Trust team and email, which identify the user.
     */
    val SECRET_VALUES: Set<String> = setOf(
        "--access-secret", "--access-token", "--access-id", "--access-email",
        "--upstream", "--team", "--organization",
    )

    fun isKnown(flag: String) = flag in WITH_VALUE || flag in SWITCHES
}
