package com.hark.dan.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExtraFlagsTest {

    private fun ok(s: String) = (ExtraFlags.parse(s) as ExtraFlags.Result.Ok).tokens
    private fun err(s: String): String {
        val r = ExtraFlags.parse(s)
        assertTrue("expected error for <$s>, got $r", r is ExtraFlags.Result.Error)
        return (r as ExtraFlags.Result.Error).message
    }

    @Test fun splitsLikeAShell() {
        assertEquals(listOf<String>(), ExtraFlags.split(""))
        assertEquals(listOf<String>(), ExtraFlags.split("   \n\t "))
        assertEquals(listOf("a", "b"), ExtraFlags.split("  a   b "))
        assertEquals(listOf("a b", "c"), ExtraFlags.split("'a b' c"))
        assertEquals(listOf("a \"b\"", "c"), ExtraFlags.split("\"a \\\"b\\\"\" c"))
        assertEquals(listOf("a b"), ExtraFlags.split("a\\ b"))
        assertEquals(listOf("x", ""), ExtraFlags.split("x ''"))
        assertEquals(listOf("--a", "1"), ExtraFlags.split("--a\n1"))
        assertNull(ExtraFlags.split("'open"))
        assertNull(ExtraFlags.split("\"open"))
    }

    @Test fun acceptsRealCoreOptions() {
        assertEquals(listOf<String>(), ok(""))
        assertEquals(listOf("--stats", "--stats-secs", "30"), ok("--stats --stats-secs 30"))
        assertEquals(listOf("--exit-loc", "!IR"), ok("--exit-loc !IR"))
        assertEquals(listOf("--peer", "162.159.196.1:443", "--no-data-check"), ok("--peer 162.159.196.1:443 --no-data-check"))
        assertEquals(listOf("--route-direct", "private,bank.ir"), ok("--route-direct private,bank.ir"))
        assertEquals(listOf("--psiphon-region", "DE", "--opener", "stun"), ok("--psiphon-region DE --opener stun"))
        assertEquals(listOf("--ech", "auto", "--log-level", "debug"), ok("--ech auto --log-level debug"))
        // A value that looks like a flag is consumed as the value.
        assertEquals(listOf("--masque-sni", "-weird-"), ok("--masque-sni -weird-"))
    }

    @Test fun rejectsUnknownOptions() {
        assertTrue(err("--turbo-mode").contains("--turbo-mode"))
        assertTrue(err("stats").contains("stats"))
        assertTrue(err("--scan turbo extra").contains("extra"))
    }

    @Test fun rejectsEqualsForm() {
        assertTrue(err("--scan=turbo").contains("--scan value"))
    }

    @Test fun rejectsMissingValue() {
        assertTrue(err("--exit-loc").contains("needs a value"))
        assertTrue(err("--stats --peer").contains("needs a value"))
    }

    @Test fun rejectsUnclosedQuote() {
        assertTrue(err("--exit-loc 'DE").contains("quote"))
    }

    @Test fun rejectsWhatDanControlsOrDoesNotShip() {
        for (f in listOf("--bind 1.2.3.4:1", "--config x", "--wg-config x", "--masque-config x", "--native-lib-dir /x",
            "--psiphon-bin /x", "--register all", "--help", "-h", "help", "--version", "-v",
            "--tor", "--tor-only", "--tor-reverse", "--tor-bind 127.0.0.1:9", "--tor-bridges", "--no-tor-bridges",
            "--tor-pt /x", "--routes /sdcard/r.txt")) {
            assertTrue(f, err(f).contains("not allowed"))
        }
    }

    @Test fun coreFlagTablesAreDisjointAndCoverTheUiFlags() {
        assertTrue((CoreFlags.WITH_VALUE intersect CoreFlags.SWITCHES).isEmpty())
        for (f in listOf("--config", "--native-lib-dir", "--bind", "-4", "--masque", "--h3", "--h2", "--fragment",
            "--gool", "--nat64", "--mim", "--wg", "--scan", "--handshake-via", "--masque-sni", "--noize",
            "--quick-reconnect", "--no-quick-reconnect", "--tls-verify", "--exit-loc", "--psiphon-reverse",
            "--psiphon-only", "--psiphon-mode", "--opener", "--peer", "--mim-outer", "--startup-secs",
            "--validate-secs", "--ech", "--ech-dns", "--routes")) {
            assertTrue(f, CoreFlags.isKnown(f))
        }
    }
}
