package com.hark.dan

import com.hark.dan.core.CoreOptions
import com.hark.dan.core.Mode
import com.hark.dan.core.PsiphonMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class HopScannerTest {
    @Test fun readsTheHopPairLikePattNG() {
        val line = "[2026-12-16T00:16:11.780Z INFO  aether::modes::gool] [+] using cloudflare edge 188.114.97.9:1070 (outer) and 162.159.195.25:946 (inner)"
        assertEquals("188.114.97.9:1070" to "162.159.195.25:946", HopScanner.parse(line))
        assertNull(HopScanner.parse("[+] using cloudflare edge 188.114.97.9:1070"))
    }

    @Test fun theScanRunsWithoutPsiphonOrHops() {
        val o = HopScanner.scanOptions(CoreOptions(mode = Mode.WIW, psiphon = PsiphonMode.CHAINED, psiphonRegion = "DE", wiwOuter = "1.1.1.1:2408"))
        assertEquals(PsiphonMode.OFF, o.psiphon)
        assertEquals("", o.wiwOuter)
        assertEquals("", o.psiphonRegion)
    }
}
