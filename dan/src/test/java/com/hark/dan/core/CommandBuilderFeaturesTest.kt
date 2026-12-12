package com.hark.dan.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The flags behind the security toggles, Routing, Exit & fallback and Hard network sections. */
class CommandBuilderFeaturesTest {

    private val env = SessionEnv(socksHost = "127.9.8.7", socksPort = 40001, configPath = "/f/core/dan.toml", nativeLibDir = "/lib")

    private fun ok(o: CoreOptions, e: SessionEnv = env): List<String> {
        val r = CommandBuilder.build(o, e)
        assertTrue("expected Ok, got $r", r is BuildResult.Ok)
        return (r as BuildResult.Ok).args
    }

    private fun err(o: CoreOptions): String {
        val r = CommandBuilder.build(o, env)
        assertTrue("expected Error, got $r", r is BuildResult.Error)
        return (r as BuildResult.Error).message
    }

    private fun List<String>.valueOf(flag: String): String {
        assertEquals("$flag count in $this", 1, count { it == flag })
        return this[indexOf(flag) + 1]
    }

    /** The phone's working setup: MASQUE h3 + --scan balanced + --handshake-via DE + --quick-reconnect. */
    @Test fun theWorkingDeviceSetupKeepsItsFlagsAndAddsTlsVerify() {
        val a = ok(CoreOptions(mode = Mode.MASQUE_H3, scan = ScanMode.BALANCED, handshakeVia = HandshakeVia.DE, quickReconnect = true))
        assertTrue(a.containsAll(listOf("--masque", "--h3", "--quick-reconnect", "--tls-verify")))
        assertEquals("balanced", a.valueOf("--scan"))
        assertEquals("DE", a.valueOf("--handshake-via"))
        // Auto exit passes nothing: the core itself then holds the exit to the handshake region (DE).
        assertFalse("--exit-loc" in a)
        assertFalse("--routes" in a)
        assertFalse("--opener" in a)
        assertFalse("--peer" in a)
        assertFalse("--ech" in a)
    }

    @Test fun socksBindsTheRandomLoopbackAddress() {
        assertEquals("127.9.8.7:40001", ok(CoreOptions()).valueOf("--bind"))
        assertTrue(CommandBuilder.build(CoreOptions(), env.copy(socksHost = "0.0.0.0")) is BuildResult.Error)
        assertTrue(CommandBuilder.build(CoreOptions(), env.copy(socksHost = "192.168.1.5")) is BuildResult.Error)
    }

    @Test fun tlsVerifyToggle() {
        assertTrue("--tls-verify" in ok(CoreOptions(tlsVerify = true)))
        assertFalse("--tls-verify" in ok(CoreOptions(tlsVerify = false)))
    }

    @Test fun handshakeRegionsAndCustomHelper() {
        for (r in HandshakeVia.values().filter { it.region != null }) {
            assertEquals(r.region, ok(CoreOptions(handshakeVia = r)).valueOf("--handshake-via"))
        }
        assertFalse("--handshake-via" in ok(CoreOptions(handshakeVia = HandshakeVia.OFF)))
        assertEquals("socks5://127.0.0.1:1080", ok(CoreOptions(handshakeVia = HandshakeVia.CUSTOM, handshakeUrl = " socks5://127.0.0.1:1080 ")).valueOf("--handshake-via"))
        assertEquals("http://u:p@10.0.0.2:8080", ok(CoreOptions(handshakeVia = HandshakeVia.CUSTOM, handshakeUrl = "http://u:p@10.0.0.2:8080")).valueOf("--handshake-via"))
        err(CoreOptions(handshakeVia = HandshakeVia.CUSTOM, handshakeUrl = ""))
        err(CoreOptions(handshakeVia = HandshakeVia.CUSTOM, handshakeUrl = "ftp://x:1"))
        err(CoreOptions(handshakeVia = HandshakeVia.CUSTOM, handshakeUrl = "socks5://host"))
        // Not on HTTP/2 or WireGuard (the core refuses it there), so a bad URL there does not matter.
        assertFalse("--handshake-via" in ok(CoreOptions(mode = Mode.MASQUE_H2, handshakeVia = HandshakeVia.CUSTOM)))
    }

    @Test fun exitLocation() {
        assertFalse("--exit-loc" in ok(CoreOptions(exitLoc = ExitLoc.AUTO)))
        assertEquals("!IR", ok(CoreOptions(exitLoc = ExitLoc.NOT_IR)).valueOf("--exit-loc"))
        assertEquals("DE", ok(CoreOptions(exitLoc = ExitLoc.DE)).valueOf("--exit-loc"))
        assertEquals("!IR,RU", ok(CoreOptions(exitLoc = ExitLoc.CUSTOM, exitLocCustom = "!ir, ru")).valueOf("--exit-loc"))
        assertEquals("DE,NL", ok(CoreOptions(exitLoc = ExitLoc.CUSTOM, exitLocCustom = "de,nl")).valueOf("--exit-loc"))
        err(CoreOptions(exitLoc = ExitLoc.CUSTOM, exitLocCustom = "Germany"))
        err(CoreOptions(exitLoc = ExitLoc.CUSTOM, exitLocCustom = ""))
        err(CoreOptions(exitLoc = ExitLoc.CUSTOM, exitLocCustom = "DE;rm"))
    }

    @Test fun psiphonReverseDropsHandshakeViaAndRefusesWireGuard() {
        val a = ok(CoreOptions(psiphon = PsiphonMode.REVERSE))
        assertTrue("--psiphon-reverse" in a)
        assertFalse("--handshake-via" in a)
        assertFalse("--opener" in ok(CoreOptions(psiphon = PsiphonMode.REVERSE, opener = Opener.STUN)))
        assertTrue(err(CoreOptions(mode = Mode.WIREGUARD, psiphon = PsiphonMode.REVERSE)).contains("WireGuard"))
    }

    @Test fun psiphonOnlySkipsTunnelOptions() {
        val a = ok(CoreOptions(psiphon = PsiphonMode.ONLY, exitLoc = ExitLoc.DE, peer = "162.159.198.1:443", ech = true, opener = Opener.STUN, startupSecs = "60"))
        assertTrue("--psiphon-only" in a)
        for (f in listOf("--handshake-via", "--exit-loc", "--peer", "--ech", "--opener", "--startup-secs")) assertFalse(f, f in a)
    }

    @Test fun psiphonCdnOnlyWhenPsiphonRuns() {
        assertEquals("cdn", ok(CoreOptions(psiphon = PsiphonMode.REVERSE, psiphonCdn = true)).valueOf("--psiphon-mode"))
        assertEquals("cdn", ok(CoreOptions(psiphon = PsiphonMode.ONLY, psiphonCdn = true)).valueOf("--psiphon-mode"))
        // the DE handshake helper is psiphon too
        assertEquals("cdn", ok(CoreOptions(handshakeVia = HandshakeVia.DE, psiphonCdn = true)).valueOf("--psiphon-mode"))
        assertFalse("--psiphon-mode" in ok(CoreOptions(handshakeVia = HandshakeVia.OFF, psiphonCdn = true)))
        assertFalse("--psiphon-mode" in ok(CoreOptions(handshakeVia = HandshakeVia.CUSTOM, handshakeUrl = "socks5://127.0.0.1:1", psiphonCdn = true)))
        assertFalse("--psiphon-mode" in ok(CoreOptions(mode = Mode.MASQUE_H2, psiphonCdn = true)))
    }

    @Test fun openerOnlyOnHttp3() {
        assertFalse("--opener" in ok(CoreOptions(opener = Opener.AUTO)))
        assertEquals("stun", ok(CoreOptions(opener = Opener.STUN)).valueOf("--opener"))
        assertEquals("quic-v2", ok(CoreOptions(opener = Opener.QUIC_V2)).valueOf("--opener"))
        assertEquals("off", ok(CoreOptions(opener = Opener.OFF)).valueOf("--opener"))
        assertEquals("stun", ok(CoreOptions(mode = Mode.MIM, opener = Opener.STUN)).valueOf("--opener"))
        assertFalse("--opener" in ok(CoreOptions(mode = Mode.MASQUE_H2, opener = Opener.STUN)))
        assertFalse("--opener" in ok(CoreOptions(mode = Mode.WIREGUARD, opener = Opener.STUN)))
    }

    @Test fun pinnedGateway() {
        assertEquals("162.159.198.1:443", ok(CoreOptions(peer = " 162.159.198.1:443 ")).valueOf("--peer"))
        assertEquals("162.159.192.7:2408", ok(CoreOptions(mode = Mode.WIREGUARD, peer = "162.159.192.7:2408")).valueOf("--peer"))
        val mim = ok(CoreOptions(mode = Mode.MIM, peer = "162.159.198.1:443"))
        assertEquals("162.159.198.1:443", mim.valueOf("--mim-outer"))
        assertFalse("--peer" in mim)
        err(CoreOptions(peer = "162.159.198.1"))
        err(CoreOptions(peer = "[2606:4700::1]:443"))
        err(CoreOptions(peer = "300.1.1.1:443"))
        err(CoreOptions(peer = "1.1.1.1:0"))
    }

    @Test fun startupAndValidateSeconds() {
        val a = ok(CoreOptions(startupSecs = "90", validateSecs = " 20 "))
        assertEquals("90", a.valueOf("--startup-secs"))
        assertEquals("20", a.valueOf("--validate-secs"))
        assertFalse("--startup-secs" in ok(CoreOptions(startupSecs = "")))
        err(CoreOptions(startupSecs = "abc"))
        err(CoreOptions(startupSecs = "2"))
        err(CoreOptions(validateSecs = "9999"))
    }

    @Test fun echUsesDohResolver() {
        val a = ok(CoreOptions(ech = true))
        assertEquals("auto", a.valueOf("--ech"))
        assertEquals("https://1.1.1.1/dns-query", a.valueOf("--ech-dns"))
        assertFalse("--ech" in ok(CoreOptions(mode = Mode.WIREGUARD, ech = true)))
    }

    @Test fun routesFileIsPassedWhenWritten() {
        assertEquals("/nb/routes.conf", ok(CoreOptions(), env.copy(routesPath = "/nb/routes.conf")).valueOf("--routes"))
        assertFalse("--routes" in ok(CoreOptions()))
        assertTrue(err(CoreOptions(extraFlags = "--routes /sdcard/x")).contains("not allowed"))
        assertTrue(err(CoreOptions(routing = Routing(customDirect = "bank.ir, [block]"))).contains("[block]"))
        assertTrue(err(CoreOptions(routing = Routing(customBlock = "foo:bar"))).contains("foo:bar"))
    }

    @Test fun extraFlagsStillComeLastAndCanOverride() {
        val a = ok(CoreOptions(extraFlags = "--exit-loc NL"), env.copy(routesPath = "/r"))
        assertEquals(listOf("--exit-loc", "NL"), a.takeLast(2))
    }

    @Test fun warpCheckIsRelaxedOnlyWhereNoWarpExitIsPossible() {
        val on = TraceInfo("1.2.3.4", "FRA", "DE", "on")
        val plus = TraceInfo("1.2.3.4", "FRA", "DE", "plus")
        val off = TraceInfo("1.2.3.4", "FRA", "DE", "off")
        val none = TraceInfo("1.2.3.4", "FRA", "DE", "")
        assertTrue(SessionPolicy.exitAccepted(on, CoreOptions()))
        assertTrue(SessionPolicy.exitAccepted(plus, CoreOptions()))
        assertFalse(SessionPolicy.exitAccepted(off, CoreOptions()))
        assertFalse(SessionPolicy.exitAccepted(none, CoreOptions()))
        assertTrue(SessionPolicy.exitAccepted(off, CoreOptions(psiphon = PsiphonMode.ONLY)))
        assertTrue(SessionPolicy.exitAccepted(off, CoreOptions(extraFlags = "--team acme")))
        assertTrue(SessionPolicy.exitAccepted(off, CoreOptions(extraFlags = "--psiphon-only")))
        assertFalse(SessionPolicy.exitAccepted(off, CoreOptions(psiphon = PsiphonMode.REVERSE)))
    }

    @Test fun backoffGrowsAndCaps() {
        assertEquals(2000L, SessionPolicy.backoffMs(1))
        assertEquals(4000L, SessionPolicy.backoffMs(2))
        assertEquals(60_000L, SessionPolicy.backoffMs(6))
        assertEquals(60_000L, SessionPolicy.backoffMs(50))
        assertEquals(2000L, SessionPolicy.backoffMs(0))
    }

    @Test fun redactMasksNewSecretsAndUrlCredentials() {
        val args = listOf("--access-email", "me@x.com", "--organization", "acme", "--handshake-via", "socks5://user:pw@10.1.1.1:1080", "--peer", "162.159.198.1:443")
        val r = CommandBuilder.redact(args)
        assertEquals("***", r[1]); assertEquals("***", r[3])
        assertEquals("socks5://***@10.1.1.1:1080", r[5])
        assertEquals("162.159.198.1:443", r[7])
    }

    /** Keeps the allow-list in sync: everything any UI combination emits is a v2.5.0 option. */
    @Test fun everyFlagFromEveryNewOptionExistsInTheCore() {
        val combos = ArrayList<CoreOptions>()
        for (m in Mode.values()) for (hv in HandshakeVia.values()) for (p in PsiphonMode.values()) for (op in Opener.values())
            for (x in ExitLoc.values()) {
                if (p == PsiphonMode.REVERSE && m == Mode.WIREGUARD) continue
                combos += CoreOptions(
                    mode = m, handshakeVia = hv, handshakeUrl = "socks5://127.0.0.1:1080", psiphon = p, opener = op,
                    exitLoc = x, exitLocCustom = "!IR", psiphonCdn = true, peer = "162.159.198.1:443",
                    startupSecs = "60", validateSecs = "15", ech = true, tlsVerify = true,
                    routing = Routing(directIrDomains = true),
                )
            }
        for (o in combos) {
            val args = ok(o, env.copy(routesPath = "/r"))
            var i = 0
            while (i < args.size) {
                val t = args[i]
                assertTrue("unknown flag $t in $args", CoreFlags.isKnown(t))
                assertNull("DAN emits a flag it forbids in extra flags only where it owns it: $t", CoreFlags.reservedReason(t)?.takeIf { t !in setOf("--bind", "--config", "--native-lib-dir", "--routes") })
                i += if (t in CoreFlags.WITH_VALUE) 2 else 1
            }
        }
    }
}
