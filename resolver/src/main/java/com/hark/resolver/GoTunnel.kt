// Ported from SlipNet by anonvector, AGPL-3.0
// (client setup in ResolverScannerRepositoryImpl.testResolverDnsttIsolated).
package com.hark.resolver

import com.hark.resolver.core.TunnelClient
import com.hark.resolver.core.TunnelFactory
import com.hark.resolver.core.TunnelProfile
import com.hark.resolver.core.TunnelType

/**
 * The real tunnel client: SlipNet's noizdns/mobile Go library (built from
 * resolver/go with gomobile), one private instance per test.
 */
object GoTunnel : TunnelFactory {
    override fun start(dnsServer: String, profile: TunnelProfile, listenAddr: String): TunnelClient {
        val c = mobile.Mobile.newClient(dnsServer, profile.domain, profile.publicKey.trim(), listenAddr)
        c.setAuthoritativeMode(profile.authoritative)
        if (profile.payloadSize > 0) c.setMaxPayload(profile.payloadSize.toLong())
        if (profile.type == TunnelType.NOIZDNS) {
            c.setNoizMode(true)
            c.setDeviceManufacturer(android.os.Build.MANUFACTURER)
        }
        c.start()
        return object : TunnelClient {
            override val isRunning: Boolean get() = c.isRunning
            override fun stop() = c.stop()
        }
    }
}
