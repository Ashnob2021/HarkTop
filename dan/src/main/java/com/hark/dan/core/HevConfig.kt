package com.hark.dan.core

/**
 * hev-socks5-tunnel's YAML config: the TUN (given to it as a file descriptor) is
 * routed to the core's SOCKS5 proxy on its random loopback address. UDP goes as
 * standard SOCKS5 UDP ASSOCIATE, which the core serves.
 */
object HevConfig {
    const val MTU = 8500
    const val TUN_IPV4 = "198.18.0.1"
    const val TUN_IPV6 = "fc00::1"
    const val DNS = "1.1.1.1"

    fun yaml(socksHost: String, socksPort: Int, mtu: Int = MTU): String {
        require(socksPort in 1..65535)
        require(Loopback.isLoopbackHost(socksHost) && !socksHost.contains(':'))
        return buildString {
            append("tunnel:\n")
            append("  mtu: ").append(mtu).append('\n')
            append("socks5:\n")
            append("  port: ").append(socksPort).append('\n')
            append("  address: '").append(socksHost).append("'\n")
            append("  udp: 'udp'\n")
            append("misc:\n")
            append("  log-level: warn\n")
        }
    }
}
