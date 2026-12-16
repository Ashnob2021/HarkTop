package com.hark.dan.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** TEMP branch: classic WARP-in-WARP, WARP -> Psiphon on its own listener, and the Psiphon region. */
class WiwTest {
    private val env = SessionEnv("127.9.8.7", 40001, "/f/core/dan.toml", "/lib", upstreamUrl = "socks5://127.0.0.1:50000", psiphonPort = 40002)

    private fun ok(o: CoreOptions): List<String> {
        val r = CommandBuilder.build(o, env)
        assertTrue("expected Ok, got $r", r is BuildResult.Ok)
        return (r as BuildResult.Ok).args
    }

    private fun List<String>.valueOf(flag: String): String {
        assertEquals("$flag count in $this", 1, count { it == flag })
        return this[indexOf(flag) + 1]
    }

    @Test fun wiwIsTheClassicOneWithItsHops() {
        val a = ok(CoreOptions(mode = Mode.WIW, wiwOuter = "162.159.192.1:2408", wiwInner = "188.114.96.1:2408", peer = "162.159.198.1:443"))
        assertTrue("--gool-classic" in a)
        assertFalse("--wiw" in a)
        assertEquals("162.159.192.1:2408", a.valueOf("--wiw-outer"))
        assertEquals("188.114.96.1:2408", a.valueOf("--wiw-inner"))
        assertFalse("--wiw-scan" in a)
        assertFalse("--peer" in a)
    }

    @Test fun wiwWithoutHopsScansBoth() {
        val a = ok(CoreOptions(mode = Mode.WIW))
        assertTrue("--wiw-scan" in a)
    }

    @Test fun aBadHopIsRefused() {
        assertTrue(CommandBuilder.build(CoreOptions(mode = Mode.WIW, wiwOuter = "nope"), env) is BuildResult.Error)
    }

    @Test fun chainedPsiphonGetsItsOwnListenerAndRegion() {
        val a = ok(CoreOptions(mode = Mode.WIW, psiphon = PsiphonMode.CHAINED, psiphonRegion = "de"))
        assertTrue("--psiphon" in a)
        assertEquals("127.9.8.7:40002", a.valueOf("--psiphon-bind"))
        assertEquals("DE", a.valueOf("--psiphon-region"))
        assertEquals("127.9.8.7:40001", a.valueOf("--bind"))
        assertFalse("--exit-loc" in a)
        assertEquals("socks5://127.0.0.1:50000", a.valueOf("--upstream"))
    }

    @Test fun noPsiphonNoRegion() {
        assertFalse("--psiphon-region" in ok(CoreOptions(mode = Mode.WIW, psiphonRegion = "DE")))
    }
}
