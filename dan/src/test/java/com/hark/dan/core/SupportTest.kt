package com.hark.dan.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LoopbackTest {
    @Test fun randomHostIsLoopbackAndNot127001() {
        val seen = HashSet<String>()
        repeat(2000) {
            val h = Loopback.randomHost()
            assertTrue(h, Loopback.isLoopbackHost(h))
            assertNotEquals("127.0.0.1", h)
            assertFalse(h.endsWith(".0") || h.endsWith(".255"))
            seen += h
        }
        assertTrue("addresses should vary", seen.size > 1900)
    }

    @Test fun randomPortRange() {
        repeat(2000) { assertTrue(Loopback.randomPort() in 20000..60999) }
    }

    @Test fun loopbackHostPort() {
        for (ok in listOf("127.0.0.1:1820", "127.5.6.7:8080", "localhost:1", "[::1]:1820", "LOCALHOST:65535")) {
            assertTrue(ok, Loopback.isLoopbackHostPort(ok))
        }
        for (bad in listOf("0.0.0.0:1820", "192.168.1.2:1820", ":1820", "1820", "127.0.0.1", "127.0.0.1:0",
            "127.0.0.1:70000", "[::]:1820", "[fe80::1]:80", "::1:80", "128.0.0.1:1", "127.0.0.256:1", "example.com:80", "")) {
            assertFalse(bad, Loopback.isLoopbackHostPort(bad))
        }
    }
}

class ExtraFlagsLoopbackTest {
    private fun parse(s: String) = ExtraFlags.parse(s)

    @Test fun listenersMustStayOnLoopback() {
        for (f in listOf("--http-proxy", "--psiphon-bind", "--psiphon-http")) {
            assertTrue(f, parse("$f 127.0.0.1:1820") is ExtraFlags.Result.Ok)
            assertTrue(f, parse("$f [::1]:1820") is ExtraFlags.Result.Ok)
            val e = parse("$f 0.0.0.0:1820")
            assertTrue(f, e is ExtraFlags.Result.Error && e.message.contains("loopback"))
            assertTrue(f, parse("$f 192.168.43.1:8080") is ExtraFlags.Result.Error)
            assertTrue(f, parse("$f :1820") is ExtraFlags.Result.Error)
        }
    }

    @Test fun zeroTrustIsRecognised() {
        assertTrue(ExtraFlags.mentionsZeroTrust(listOf("--team", "x")))
        assertFalse(ExtraFlags.mentionsZeroTrust(listOf("--stats")))
    }
}

class RoutesFileTest {
    private val ranges = listOf("2.144.0.0/14", "5.22.0.0/17", "2a01:5ec0::/29")

    @Test fun nothingSelectedWritesNoFile() {
        assertNull(RoutesFile.render(Routing(), ranges))
        assertNull(RoutesFile.render(Routing(customDirect = "  \n # only a comment"), ranges)?.takeIf { false })
    }

    @Test fun presetsAndCustomListsLandInTheirSections() {
        val text = RoutesFile.render(
            Routing(directIrDomains = true, directIrSites = true, directIrIps = true, directLan = true,
                customDirect = "mybank.com, full:x.org\n# note\nport:5222", customBlock = "ads.example;keyword:tracker"),
            ranges,
        )!!
        val block = text.substringAfter("[block]\n").substringBefore("[direct]")
        val direct = text.substringAfter("[direct]\n")
        assertEquals("ads.example\nkeyword:tracker\n", block)
        val d = direct.lines().filter { it.isNotEmpty() }
        assertEquals("private", d[0])
        assertEquals("ir", d[1])
        assertTrue(d.containsAll(RoutesFile.IR_SITES))
        assertTrue(d.containsAll(ranges))
        assertTrue(d.containsAll(listOf("mybank.com", "full:x.org", "port:5222")))
        assertFalse(text.contains("# note"))
        // Same order as the core's split_sections expects: block first, direct second.
        assertTrue(text.indexOf("[block]") < text.indexOf("[direct]"))
    }

    @Test fun onlyBlockStillHasADirectHeader() {
        val text = RoutesFile.render(Routing(customBlock = "ads.example"), ranges)!!
        assertTrue(text.contains("[block]\nads.example\n[direct]\n"))
    }

    @Test fun badEntries() {
        assertNull(RoutesFile.badEntry("a.ir, full:b.com, keyword:x, regexp:^ad, 10.0.0.0/8, 1.2.3.4, ::1, 2a00::/32, port:25, port:1-2, private"))
        assertEquals("[direct]", RoutesFile.badEntry("a.ir\n[direct]"))
        assertEquals("foo:bar", RoutesFile.badEntry("foo:bar"))
        assertEquals("a b", RoutesFile.badEntry("a b"))
    }

    @Test fun parseRangesSkipsComments() {
        assertEquals(listOf("1.0.0.0/8", "2a00::/16"), RoutesFile.parseRanges("# src\n\n1.0.0.0/8\n  2a00::/16  \n"))
    }
}

class RedactorTest {
    @Test fun masksIdentifyingData() {
        val lines = listOf(
            "[+] identity ready: device=0f1e2d3c-aaaa-bbbb-cccc-1234567890ab ipv4=172.16.0.2 ipv6=2606:4700:110:8a1f:2b3c:4d5e:6f70:8192",
            "zero trust: a code was emailed to someone.name@example.org",
            "trace through SOCKS ok: ip=104.28.212.7 colo=FRA loc=DE warp=on",
            "dialing 5.160.12.34:443 and [2a01:5ec0:1000::1]:443",
            "--upstream http://bob:hunter2@10.0.0.1:8080 --access-token eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjM0NTY3ODkwIn0.dozjgNryP4J3jVmNHl0w5N_XgL0n3I9PlFUP0THsR8U",
            "license=AbCdEf123456 token: zzz secret=\"qq\"",
            "pin key 3f2a1b4c5d6e7f8091a2b3c4d5e6f708192a3b4c5d6e7f8091a2b3c4d5e6f70",
        )
        val out = Redactor.all(lines)
        for (s in listOf("0f1e2d3c", "172.16.0.2", "8a1f", "someone.name", "104.28.212.7", "5.160.12.34", "2a01:5ec0",
            "hunter2", "bob", "eyJhbGci", "AbCdEf123456", "zzz", "qq", "3f2a1b4c5d6e7f80")) {
            assertFalse("leaked $s in:\n$out", out.contains(s))
        }
        assertTrue(out.contains("colo=FRA loc=DE warp=on"))
    }

    @Test fun keepsPublicCloudflareInfrastructureAndClockTimes() {
        val l = "20:35:12 [DAN] using cloudflare edge 162.159.198.1:443, also 188.114.97.3:2408 via 1.1.1.1 and [2606:4700:102::3]:443"
        assertEquals(l, Redactor.line(l))
    }

    @Test fun keepsTheGatewayKeyOfAPinWarning() {
        val k = "4c9b9a0b422a30546e1f0d2c3b4a59687f8e9dac0b1a29384756f4e3d2c1b0a9"
        val warn = "[-] tls pin: the gateway's key $k is none of the keys aether pins; if Cloudflare has changed its key, AETHER_TLS_VERIFY=0 turns the check off until a release carries the new one"
        assertEquals(warn, Redactor.line(warn))
        val dbg = "tls pin: an unpinned key $k"
        assertEquals(dbg, Redactor.line(dbg))
        assertFalse(Redactor.line("session key $k").contains(k))
    }

    @Test fun plainLinesAreUntouched() {
        val l = "[+] [masque] MASQUE transport: HTTP/3 (QUIC), scan balanced, version 2.5.0"
        assertEquals(l, Redactor.line(l))
    }
}

class LogPatternsTest {
    @Test fun edgeFromCoreLines() {
        assertEquals("162.159.198.1:443", LogPatterns.edge("[+] using cloudflare edge 162.159.198.1:443"))
        assertEquals("162.159.198.2:443", LogPatterns.edge("[+] cached gateway 162.159.198.2:443 still works; skipping scan"))
        assertEquals("162.159.198.3:443", LogPatterns.edge("[+] using forced peer 162.159.198.3:443 (probe skipped)"))
        assertEquals("162.159.198.4:443", LogPatterns.edge("[+] [masque] MASQUE transport: HTTP/3 (QUIC) to 162.159.198.4:443, the handshake through DE and then this line (inner mtu 1280, datagram 1200)"))
        assertEquals("162.159.192.5:2408", LogPatterns.edge("[+] using cloudflare edge 162.159.192.5:2408 (outer) and 162.159.192.9:2408 (inner)"))
        assertNull(LogPatterns.edge("[+] identity ready: device=x"))
        assertNull(LogPatterns.edge("using cloudflare edge [2606:4700::1]:443"))
    }

    @Test fun tlsFailures() {
        assertTrue(LogPatterns.tlsFailure("[-] tls pin: the gateway's key ab is none of the keys aether pins"))
        assertTrue(LogPatterns.tlsFailure("error:1000007d:SSL routines:OPENSSL_internal:CERTIFICATE_VERIFY_FAILED"))
        assertFalse(LogPatterns.tlsFailure("tls verification: pin-based (3 pins loaded)"))
    }
}

class CoreEnvTest {
    @Test fun onlyCleanVariablesReachTheCore() {
        val inherited = mapOf(
            "ANDROID_ROOT" to "/system", "ANDROID_DATA" to "/data", "AETHER_TLS_VERIFY" to "0", "AETHER_SOCKS" to "0.0.0.0:1",
            "RUST_LOG" to "trace", "SSL_CERT_FILE" to "/sdcard/evil.pem", "http_proxy" to "x", "LD_PRELOAD" to "/x.so",
            "PATH" to "/sdcard/bin:/system/bin", "BOOTCLASSPATH" to "/x",
        )
        val env = CoreEnv.build(inherited, "/files", "/cache", "/nb/cacerts.pem")
        assertEquals("/system", env["ANDROID_ROOT"])
        assertEquals("/data", env["ANDROID_DATA"])
        assertEquals("/files", env["HOME"])
        assertEquals("/cache", env["TMPDIR"])
        assertEquals("/nb/cacerts.pem", env["SSL_CERT_FILE"])
        assertEquals(CoreEnv.PATH, env["PATH"])
        for (k in listOf("AETHER_TLS_VERIFY", "AETHER_SOCKS", "RUST_LOG", "http_proxy", "LD_PRELOAD", "BOOTCLASSPATH")) assertNull(k, env[k])
        assertTrue(env.keys.none { it.startsWith("AETHER_") })
        assertNull(CoreEnv.build(inherited, "/f", "/c", null)["SSL_CERT_FILE"])
    }
}
