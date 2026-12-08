package com.hark.resolver.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** All values here are made up; no real server, key or password. */
class SlipnetLinkTest {
    private val key = "0123456789abcdef".repeat(4)

    /** The record SlipNet's ConfigExporter writes (v30 layout, 84 fields). */
    private fun record(
        version: String = "30", type: String = "dnstt", name: String = "Test", domain: String = "t.example.com",
        resolvers: String = "8.8.8.8:53:0", pubkey: String = key, user: String = "", pass: String = "",
        transport: String = "udp", authoritative: String = "0", payload: String = "0",
        hidden: Boolean = false,
    ): String {
        val f = MutableList(84) { "" }
        f[0] = version; f[1] = type; f[2] = name; f[3] = domain; f[4] = if (hidden) "" else resolvers
        f[5] = "0"; f[6] = "5000"; f[7] = "bbr"; f[8] = "1080"; f[9] = "127.0.0.1"; f[10] = "0"
        f[11] = pubkey; f[12] = user; f[13] = pass; f[14] = "0"; f[17] = "22"; f[18] = "0"; f[20] = "0"
        f[22] = transport; f[23] = "password"; f[27] = authoritative; f[28] = "443"
        f[31] = "0"; f[33] = "0"; f[34] = "0"; f[36] = if (hidden) "1" else "0"; f[37] = if (hidden) resolvers else ""
        f[38] = "0"; f[39] = payload; f[40] = "1080"
        return f.joinToString("|")
    }

    private fun link(rec: String) = "slipnet://" + Base64Std.encode(rec.toByteArray())

    private fun ok(input: String): SlipnetLink.Result.Ok {
        val r = SlipnetLink.parse(input)
        assertTrue("expected Ok, got ${(r as? SlipnetLink.Result.Failed)?.error}", r is SlipnetLink.Result.Ok)
        return r as SlipnetLink.Result.Ok
    }

    private fun err(input: String): SlipnetLink.Error = (SlipnetLink.parse(input) as SlipnetLink.Result.Failed).error

    @Test
    fun base64RoundTrip() {
        for (s in listOf("", "f", "fo", "foo", "foob", "fooba", "foobar")) {
            assertArrayEquals(s.toByteArray(), Base64Std.decode(Base64Std.encode(s.toByteArray())))
        }
        assertEquals("Zm9vYmFy", Base64Std.encode("foobar".toByteArray()))
        assertArrayEquals("fo".toByteArray(), Base64Std.decode("Zm8"))      // missing padding
        assertArrayEquals("fo".toByteArray(), Base64Std.decode("Zm8=\n"))
        assertNull(Base64Std.decode("Zm9v*mFy"))
        assertNull(Base64Std.decode("Z"))
    }

    @Test
    fun dnsttLink() {
        val r = ok(link(record(user = "alice", pass = "pw", payload = "100", authoritative = "1")))
        assertEquals("Test", r.name)
        assertEquals("t.example.com", r.profile.domain)
        assertEquals(key, r.profile.publicKey)
        assertEquals(TunnelType.DNSTT, r.profile.type)
        assertFalse(r.profile.ssh)
        assertEquals("alice", r.profile.socksUser)
        assertEquals("pw", r.profile.socksPass)
        assertEquals(100, r.profile.payloadSize)
        assertTrue(r.profile.authoritative)
        assertEquals(DnsTransport.UDP, r.profile.transport)
        assertFalse(r.transportReplaced)
    }

    @Test
    fun noizdnsAndSshVariants() {
        assertEquals(TunnelType.NOIZDNS, ok(link(record(type = "sayedns"))).profile.type)
        val s = ok(link(record(type = "sayedns_ssh"))).profile
        assertEquals(TunnelType.NOIZDNS, s.type); assertTrue(s.ssh)
        val d = ok(link(record(type = "dnstt_ssh"))).profile
        assertEquals(TunnelType.DNSTT, d.type); assertTrue(d.ssh)
        assertNull(ok(link(record(user = "", pass = ""))).profile.socksUser)
    }

    @Test
    fun transports() {
        assertEquals(DnsTransport.TCP, ok(link(record(transport = "tcp"))).profile.transport)
        val dot = ok(link(record(transport = "dot")))
        assertEquals(DnsTransport.UDP, dot.profile.transport); assertTrue(dot.transportReplaced)
        // DoH profiles need no resolvers.
        assertTrue(ok(link(record(transport = "doh", resolvers = ""))).transportReplaced)
    }

    @Test
    fun olderAndNewerVersions() {
        // v2: 14 fields, no transport/authoritative/payload.
        val v2 = listOf("2", "sayedns", "Old", "t.example.com", "1.1.1.1:53", "0", "5000", "bbr", "1080", "127.0.0.1", "0", key, "u", "p").joinToString("|")
        val r2 = ok(link(v2))
        assertEquals(TunnelType.NOIZDNS, r2.profile.type); assertEquals("u", r2.profile.socksUser); assertEquals(0, r2.profile.payloadSize)
        assertFalse(r2.profile.authoritative)
        // v13 reads authoritative from position 27.
        val v13 = record(version = "13", authoritative = "1").split("|").take(28).joinToString("|")
        assertTrue(ok(link(v13)).profile.authoritative)
        // Newer than 30 is read like 30.
        assertEquals(64, ok(link(record(version = "31", payload = "64"))).profile.payloadSize)
        // v17 hidden resolvers stand in for position 4.
        assertEquals("t.example.com", ok(link(record(version = "17", hidden = true))).profile.domain)
    }

    @Test
    fun errors() {
        assertEquals(SlipnetLink.Error.EMPTY, err("  "))
        assertEquals(SlipnetLink.Error.NOT_A_LINK, err("vless://x"))
        assertEquals(SlipnetLink.Error.ENCRYPTED, err("slipnet-enc://AAAA"))
        assertEquals(SlipnetLink.Error.BAD_BASE64, err("slipnet://***"))
        assertEquals(SlipnetLink.Error.UNSUPPORTED_VERSION, err(link("x|dnstt")))
        assertEquals(SlipnetLink.Error.TOO_FEW_FIELDS, err(link("30|dnstt|a|b")))
        assertEquals(SlipnetLink.Error.UNSUPPORTED_TYPE, err(link(record(type = "vaydns"))))
        assertEquals(SlipnetLink.Error.UNSUPPORTED_TYPE, err(link(record(type = "ss"))))
        assertEquals(SlipnetLink.Error.UNKNOWN_TYPE, err(link(record(type = "zzz"))))
        assertEquals(SlipnetLink.Error.NAME_REQUIRED, err(link(record(name = " "))))
        assertEquals(SlipnetLink.Error.DOMAIN_REQUIRED, err(link(record(domain = ""))))
        assertEquals(SlipnetLink.Error.RESOLVER_REQUIRED, err(link(record(resolvers = ""))))
        assertEquals(SlipnetLink.Error.BAD_PUBLIC_KEY, err(link(record(pubkey = "abc"))))
    }

    @Test
    fun multiLineTakesFirstUsable() {
        val r = ok("vless://nope\n" + link(record(type = "vaydns")) + "\n  " + link(record(name = "Second", type = "sayedns")))
        assertEquals("Second", r.name)
        assertEquals(SlipnetLink.Error.NOT_A_LINK, err("vless://nope\n" + link(record(type = "vaydns"))))
    }

    @Test
    fun caseInsensitiveScheme() {
        assertEquals("Test", ok("SLIPNET://" + Base64Std.encode(record().toByteArray())).name)
    }
}
