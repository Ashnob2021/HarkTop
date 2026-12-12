package com.hark.dan.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CommandBuilderTest {

    private val env = SessionEnv(socksHost = "127.12.34.56", socksPort = 43117, configPath = "/data/user/0/com.hark.dan/files/core/dan.toml", nativeLibDir = "/data/app/x/lib/arm64")

    private fun ok(o: CoreOptions): List<String> {
        val r = CommandBuilder.build(o, env)
        assertTrue("expected Ok, got $r", r is BuildResult.Ok)
        return (r as BuildResult.Ok).args
    }

    private fun err(o: CoreOptions): String {
        val r = CommandBuilder.build(o, env)
        assertTrue("expected Error, got $r", r is BuildResult.Error)
        return (r as BuildResult.Error).message
    }

    /** The value right after [flag], asserting the flag is present exactly once. */
    private fun List<String>.valueOf(flag: String): String {
        assertEquals("$flag count in $this", 1, count { it == flag })
        return this[indexOf(flag) + 1]
    }

    @Test fun defaultsAnswerEveryQuestionTheCoreWouldAsk() {
        val a = ok(CoreOptions())
        assertEquals(
            listOf(
                "--config", env.configPath,
                "--native-lib-dir", env.nativeLibDir,
                "--bind", "127.12.34.56:43117",
                "-4",
                "--masque", "--h3",
                "--scan", "balanced",
                "--handshake-via", "DE",
                "--quick-reconnect",
                "--tls-verify",
            ),
            a,
        )
    }

    @Test fun socksIsAlwaysLoopbackOnTheSessionPort() {
        for (m in Mode.values()) {
            val a = ok(CoreOptions(mode = m))
            assertEquals("127.12.34.56:43117", a.valueOf("--bind"))
            assertEquals(env.configPath, a.valueOf("--config"))
            assertEquals(env.nativeLibDir, a.valueOf("--native-lib-dir"))
        }
    }

    @Test fun badPortIsRefused() {
        assertTrue(CommandBuilder.build(CoreOptions(), env.copy(socksPort = 80)) is BuildResult.Error)
        assertTrue(CommandBuilder.build(CoreOptions(), env.copy(socksPort = 70000)) is BuildResult.Error)
    }

    @Test fun modesMapToTheirFlags() {
        assertTrue(ok(CoreOptions(mode = Mode.MASQUE_H3)).containsAll(listOf("--masque", "--h3")))
        val h2 = ok(CoreOptions(mode = Mode.MASQUE_H2))
        assertTrue(h2.containsAll(listOf("--masque", "--h2")))
        assertFalse("--h3" in h2)
        assertFalse("--fragment" in h2)
        assertTrue("--gool" in ok(CoreOptions(mode = Mode.GOOL)))
        assertTrue("--mim" in ok(CoreOptions(mode = Mode.MIM)))
        val wg = ok(CoreOptions(mode = Mode.WIREGUARD))
        assertTrue("--wg" in wg)
        assertFalse("--masque" in wg)
    }

    @Test fun fragmentOnlyWithHttp2() {
        assertTrue("--fragment" in ok(CoreOptions(mode = Mode.MASQUE_H2, h2Fragment = true)))
        for (m in Mode.values().filter { it != Mode.MASQUE_H2 }) {
            assertFalse("$m", "--fragment" in ok(CoreOptions(mode = m, h2Fragment = true)))
        }
    }

    @Test fun nat64OnlyWithGoolAndAutoPassesNothing() {
        assertFalse("--nat64" in ok(CoreOptions(mode = Mode.GOOL, nat64 = Nat64.AUTO)))
        assertEquals("NL", ok(CoreOptions(mode = Mode.GOOL, nat64 = Nat64.NL)).valueOf("--nat64"))
        assertEquals("GB", ok(CoreOptions(mode = Mode.GOOL, nat64 = Nat64.GB)).valueOf("--nat64"))
        assertEquals("FI", ok(CoreOptions(mode = Mode.GOOL, nat64 = Nat64.FI)).valueOf("--nat64"))
        assertEquals("US", ok(CoreOptions(mode = Mode.GOOL, nat64 = Nat64.US)).valueOf("--nat64"))
        assertEquals("off", ok(CoreOptions(mode = Mode.GOOL, nat64 = Nat64.OFF)).valueOf("--nat64"))
        assertFalse("--nat64" in ok(CoreOptions(mode = Mode.MASQUE_H3, nat64 = Nat64.NL)))
    }

    @Test fun scanModes() {
        val expected = mapOf(
            ScanMode.TURBO to "turbo", ScanMode.BALANCED to "balanced", ScanMode.THOROUGH to "thorough",
            ScanMode.VERIFIED to "verified", ScanMode.IRONCLAD to "ironclad",
        )
        for ((s, v) in expected) assertEquals(v, ok(CoreOptions(scan = s)).valueOf("--scan"))
    }

    @Test fun handshakeViaOnlyOnHttp3Transports() {
        for (m in listOf(Mode.MASQUE_H3, Mode.GOOL, Mode.MIM)) {
            assertEquals("$m", "DE", ok(CoreOptions(mode = m, handshakeVia = HandshakeVia.DE)).valueOf("--handshake-via"))
        }
        // The core refuses --handshake-via with --h2; WireGuard has no HTTP/3 handshake.
        for (m in listOf(Mode.MASQUE_H2, Mode.WIREGUARD)) {
            assertFalse("$m", "--handshake-via" in ok(CoreOptions(mode = m, handshakeVia = HandshakeVia.DE)))
        }
        assertFalse("--handshake-via" in ok(CoreOptions(mode = Mode.MASQUE_H3, handshakeVia = HandshakeVia.OFF)))
    }

    @Test fun handshakeViaNeverMeetsIpv6() {
        val a = ok(CoreOptions(handshakeVia = HandshakeVia.DE))
        assertTrue("-4" in a)
        assertFalse("-6" in a)
    }

    @Test fun masqueSni() {
        assertFalse("--masque-sni" in ok(CoreOptions(masqueSni = "")))
        assertFalse("--masque-sni" in ok(CoreOptions(masqueSni = "   ")))
        assertEquals("www.example.com", ok(CoreOptions(masqueSni = " www.example.com ")).valueOf("--masque-sni"))
        assertEquals("a.com,b.org", ok(CoreOptions(masqueSni = "a.com, b.org ,")).valueOf("--masque-sni"))
        assertEquals("auto", ok(CoreOptions(masqueSni = "auto")).valueOf("--masque-sni"))
        assertEquals("x.io", ok(CoreOptions(mode = Mode.GOOL, masqueSni = "x.io")).valueOf("--masque-sni"))
        assertEquals("x.io", ok(CoreOptions(mode = Mode.MIM, masqueSni = "x.io")).valueOf("--masque-sni"))
        assertFalse("--masque-sni" in ok(CoreOptions(mode = Mode.WIREGUARD, masqueSni = "x.io")))
        err(CoreOptions(masqueSni = "a.com b.org"))
        err(CoreOptions(masqueSni = "bad_name!.com"))
        err(CoreOptions(masqueSni = "--insecure"))
    }

    @Test fun noize() {
        assertFalse("--noize" in ok(CoreOptions(noize = Noize.DEFAULT)))
        val expected = mapOf(
            Noize.OFF to "off", Noize.LIGHT to "light", Noize.FIREWALL to "firewall",
            Noize.BALANCED to "balanced", Noize.GFW to "gfw", Noize.AGGRESSIVE to "aggressive",
        )
        for ((n, v) in expected) assertEquals(v, ok(CoreOptions(noize = n)).valueOf("--noize"))
    }

    @Test fun quickReconnectIsAlwaysExplicit() {
        val on = ok(CoreOptions(quickReconnect = true))
        assertTrue("--quick-reconnect" in on); assertFalse("--no-quick-reconnect" in on)
        val off = ok(CoreOptions(quickReconnect = false))
        assertTrue("--no-quick-reconnect" in off); assertFalse("--quick-reconnect" in off)
    }

    @Test fun extraFlagsGoLast() {
        val a = ok(CoreOptions(extraFlags = "--exit-loc '!IR,AZ' --stats"))
        assertEquals(listOf("--exit-loc", "!IR,AZ", "--stats"), a.takeLast(3))
    }

    @Test fun extraFlagErrorsStopTheBuild() {
        assertTrue(err(CoreOptions(extraFlags = "--bind 0.0.0.0:1080")).contains("--bind"))
        assertTrue(err(CoreOptions(extraFlags = "--tor")).contains("Tor"))
        assertTrue(err(CoreOptions(extraFlags = "--nonsense")).contains("--nonsense"))
    }

    @Test fun everyFlagTheBuilderEmitsExistsInTheCore() {
        val all = ArrayList<List<String>>()
        for (m in Mode.values()) for (n in Nat64.values()) for (s in ScanMode.values()) for (z in Noize.values())
            for (hv in listOf(HandshakeVia.DE, HandshakeVia.OFF)) for (q in listOf(true, false)) for (f in listOf(true, false))
                all += ok(CoreOptions(mode = m, h2Fragment = f, nat64 = n, scan = s, handshakeVia = hv, masqueSni = "a.com", noize = z, quickReconnect = q))
        for (args in all) {
            var i = 0
            while (i < args.size) {
                val t = args[i]
                assertTrue("unknown flag $t in $args", CoreFlags.isKnown(t))
                i += if (t in CoreFlags.WITH_VALUE) 2 else 1
            }
        }
    }

    @Test fun redactHidesSecretValues() {
        val args = listOf("--team", "acme", "--access-id", "id1", "--access-secret", "s3cret", "--access-token", "jwt", "--upstream", "http://u:p@h:1", "--stats")
        val r = CommandBuilder.redact(args)
        assertEquals(listOf("--team", "***", "--access-id", "***", "--access-secret", "***", "--access-token", "***", "--upstream", "***", "--stats"), r)
        val shown = CommandBuilder.display("libaether.so", args)
        assertFalse(shown.contains("s3cret")); assertFalse(shown.contains("jwt")); assertFalse(shown.contains("u:p"))
    }

    @Test fun displayQuotesValuesWithSpaces() {
        assertEquals("libaether.so --route-direct 'a.ir, b.ir'", CommandBuilder.display("libaether.so", listOf("--route-direct", "a.ir, b.ir")))
    }
}
