package com.hark.resolver.core

/** Which client mode the tunnel server speaks. NoizDNS servers also accept plain dnstt clients. */
enum class TunnelType { DNSTT, NOIZDNS }

/** How the Go client reaches the resolver. */
enum class DnsTransport { UDP, TCP }

/**
 * Everything the end-to-end test needs to bring up a real tunnel through a
 * resolver. Holds secrets (public key, SOCKS credentials): [toString] is
 * redacted so it can never leak into a log or a crash report by accident.
 */
data class TunnelProfile(
    val domain: String,
    val publicKey: String,
    val type: TunnelType = TunnelType.DNSTT,
    /** The server forwards to an SSH server instead of a SOCKS5 proxy (dnstt_ssh / sayedns_ssh). */
    val ssh: Boolean = false,
    val socksUser: String? = null,
    val socksPass: String? = null,
    /** Per-query payload cap passed to the client (SetMaxPayload); 0 keeps the client's default. */
    val payloadSize: Int = 0,
    /** SetAuthoritativeMode: aggressive query rate, for self-hosted resolvers. */
    val authoritative: Boolean = false,
    val transport: DnsTransport = DnsTransport.UDP,
) {
    val hasSocksAuth: Boolean get() = !socksUser.isNullOrBlank() && !socksPass.isNullOrBlank()

    override fun toString() = "TunnelProfile(type=$type, ssh=$ssh, auth=$hasSocksAuth, payload=$payloadSize, authoritative=$authoritative, transport=$transport)"

    companion object {
        /** 64 hex digits (a Curve25519 key), as SlipNet's validateDnsttPublicKey checks. */
        fun isValidPublicKey(key: String): Boolean {
            val t = key.trim()
            return t.length == 64 && t.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }
        }

        /** Lower case, no scheme, no surrounding dots; null when it cannot be a tunnel domain. */
        fun normalizeDomain(text: String): String? {
            val z = text.trim().lowercase().removePrefix("https://").removePrefix("http://").trim('.', '/', ' ')
            if (z.length < 3 || !z.contains('.') || z.length > 200) return null
            if (!z.split('.').all { it.isNotEmpty() && it.length <= 63 && it.all { c -> c in 'a'..'z' || c in '0'..'9' || c == '-' } }) return null
            return z
        }
    }
}
