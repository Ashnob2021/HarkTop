package com.hark.danscanner

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScanArgsTest {
    private fun build(o: ScanOptions) = ScanArgs.build(o, "/c/scan.toml", "/lib", "127.1.2.3", 40000)

    @Test fun h2WithFragmentAndExit() {
        val a = build(ScanOptions(h2 = true, fragment = true, scan = "thorough", noize = "gfw", exit = "DE"))
        assertEquals(
            listOf("--config", "/c/scan.toml", "--native-lib-dir", "/lib", "--bind", "127.1.2.3:40000", "-4",
                "--masque", "--h2", "--fragment", "--scan", "thorough", "--noize", "gfw",
                "--no-quick-reconnect", "--tls-verify", "--exit-loc", "DE"),
            a,
        )
    }

    @Test fun h3IgnoresFragmentAndDefaultNoizePassesNothing() {
        val a = build(ScanOptions(h2 = false, fragment = true, noize = "default", tlsVerify = false))
        assertTrue("--h3" in a)
        assertFalse("--fragment" in a)
        assertFalse("--noize" in a)
        assertFalse("--tls-verify" in a)
    }

    @Test fun exitSpecs() {
        assertEquals("!IR", ScanArgs.exitSpec(" !ir "))
        assertEquals("DE,NL", ScanArgs.exitSpec("de, nl"))
        assertNull(ScanArgs.exitSpec(""))
        assertTrue(runCatching { ScanArgs.exitSpec("Germany") }.isFailure)
    }
}
