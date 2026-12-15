package com.hark.danscanner

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ScanMatcherTest {
    private val sel = "[2026-12-15T20:06:40Z INFO  aether::modes::masque] [+] selected MASQUE gateway 162.159.199.93:443 (rtt 652.08ms)"

    @Test fun withoutExitRuleTheSelectedLineIsTheAnswer() {
        val m = ScanMatcher(exitRuled = false)
        assertNull(m.feed("[+] candidate ok 162.159.199.62:443 rtt=721ms"))
        assertEquals(Verified("162.159.199.93:443", "652.08ms"), m.feed(sel))
    }

    @Test fun withExitRuleItWaitsForAcceptance() {
        val m = ScanMatcher(exitRuled = true)
        assertNull(m.feed(sel))
        assertEquals("DE", m.feed("[+] exit location DE accepted (only DE)")?.exit)
    }

    @Test fun aRejectedExitForgetsTheGateway() {
        val m = ScanMatcher(exitRuled = true)
        m.feed(sel)
        assertNull(m.feed("[-] exit location IR rejected (only DE)"))
        assertNull(m.feed("[+] exit location DE accepted (only DE)"))
        m.feed(sel.replace("162.159.199.93", "162.159.199.12"))
        assertEquals("162.159.199.12:443", m.feed("[+] exit location DE accepted (only DE)")?.endpoint)
    }

    @Test fun theServerNameMoveIsCarried() {
        val m = ScanMatcher(exitRuled = false)
        m.feed("[-] the scan reached gateways only with the server name cdnjs.cloudflare.com; switching to it")
        assertEquals("cdnjs.cloudflare.com", m.feed(sel)?.sni)
    }

    @Test fun candidateLinesAreRecognised() {
        assertTrue(ScanMatcher(false).isCandidate("INFO aether::prober] [+] candidate ok 1.2.3.4:443 rtt=1s"))
    }
}
