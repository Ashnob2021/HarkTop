package com.hark.resolver.core

import com.hark.resolver.core.TunnelProbe.Outcome
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.random.Random

class TunnelProbeTest {

    private fun hex(s: String) = ByteArray(s.length / 2) { s.substring(it * 2, it * 2 + 2).toInt(16).toByte() }

    // Reply captured from a real dnstt-server to the query for NAME below
    // (ClientID 0102030405060708, one empty padding prefix, one KCP PUSH
    // with conv 0x0a0b0c0d, ts 777, sn 0, wnd 32).
    private val NAME = "aebagbafaydqryaybugawcsraaqaacidaaaaaaaaaaaaaaaaaaaaaaa.t.example.com"
    private val REPLY = hex(
        "12348400000100010000000137616562616762616661796471727961796275676177637372616171616163696461616161616161616161616161616161616161616161610174076578616d706c6503636f6d0000100001c00c001000010000003c001b1a00180d0c0b0a52003f00090300000000000001000000000000000000291000000000000000"
    )

    @Test
    fun base32MatchesDnsttDocumentation() {
        // Example from the dnstt protocol page.
        val payload = "CLIENTID".toByteArray() + byteArrayOf(0xe3.toByte(), 0xd9.toByte(), 0xa3.toByte(), 0x15, 0x22) +
            "supercalifragilisticexpialidocious".toByteArray()
        assertEquals(
            "ingesrkokreujy6zumkse43vobsxey3bnruwm4tbm5uwy2ltoruwgzlyobuwc3djmrxwg2lpovzq",
            TunnelProbe.base32(payload),
        )
        assertEquals(
            "ingesrkokreujy6zumkse43vobsxey3bnruwm4tbm5uwy2ltoruwgzlyobuwc3d.jmrxwg2lpovzq.t.example.com",
            TunnelProbe.encodeName(payload, "t.example.com"),
        )
        assertArrayEquals(payload, TunnelProbe.base32Decode(TunnelProbe.base32(payload)))
    }

    @Test
    fun capturedQueryNameIsReproduced() {
        val kcp = hex("0d0c0b0a" + "51" + "00" + "2000" + "09030000" + "00000000" + "00000000" + "00000000")
        val payload = hex("0102030405060708") + byteArrayOf(0xe0.toByte(), 24) + kcp
        assertEquals(NAME, TunnelProbe.encodeName(payload, "t.example.com"))
    }

    @Test
    fun fullLengthNamesStayWithinLimits() {
        for (zone in listOf("t.example.com", "a.very-long-subdomain-name.example.co.uk", "x.io")) {
            val max = TunnelProbe.maxPayload(zone)
            assertTrue(TunnelProbe.nameLength(max, zone) <= 253)
            assertTrue(TunnelProbe.nameLength(max + 1, zone) > 253)
            val p = TunnelProbe.buildPayload(Random.nextBytes(8), listOf(TunnelProbe.kcpPush(1, 2, 3)), zone, fill = true)
            assertEquals(max, p.size)
            val name = TunnelProbe.encodeName(p, zone)
            assertEquals(TunnelProbe.nameLength(p.size, zone), name.length)
            assertTrue(name.split('.').all { it.length in 1..63 })
            // The query must serialize (labels valid).
            DnsWire.buildQuery(1, name)
        }
    }

    @Test
    fun paddingParsesBackLikeTheServer() {
        val zone = "t.example.com"
        val kcp = TunnelProbe.kcpPush(42, 7, 0)
        val p = TunnelProbe.buildPayload(ByteArray(8) { it.toByte() }, listOf(kcp), zone, fill = true)
        // Crawl like dnstt-server: skip ClientID, skip padding prefixes, read packets.
        var i = 8
        val packets = ArrayList<ByteArray>()
        while (i < p.size) {
            val l = p[i].toInt() and 0xff
            i++
            if (l >= 0xe0) { i += l - 0xe0; continue }
            packets.add(p.copyOfRange(i, i + l)); i += l
        }
        assertEquals(1, packets.size)
        assertArrayEquals(kcp, packets[0])
    }

    @Test
    fun realServerReplyIsTunnelReplyWithAck() {
        val reply = DnsWire.parseReply(REPLY)!!
        assertEquals(0x1234, reply.id)
        assertTrue(reply.hasOpt)
        val check = TunnelProbe.classify(reply, NAME)
        assertEquals(Outcome.TUNNEL_REPLY, check.outcome)
        assertTrue(TunnelProbe.hasAck(check.txtPayload!!, 0x0a0b0c0d, 777, 0))
        assertFalse(TunnelProbe.hasAck(check.txtPayload!!, 0x0a0b0c0e, 777, 0))
        assertFalse(TunnelProbe.hasAck(check.txtPayload!!, 0x0a0b0c0d, 778, 0))
        // A reply for another name is not ours.
        assertEquals(Outcome.FORGED, TunnelProbe.classify(reply, "other." + NAME).outcome)
    }

    private fun reply(rcode: Int, flags: Int = 0x8180, answers: List<Triple<String, Int, ByteArray>> = emptyList()): DnsWire.Reply {
        val out = java.io.ByteArrayOutputStream()
        fun u16(v: Int) { out.write(v shr 8 and 0xff); out.write(v and 0xff) }
        fun name(n: String) { n.split('.').forEach { out.write(it.length); out.write(it.toByteArray()) }; out.write(0) }
        u16(7); u16(flags or rcode); u16(1); u16(answers.size); u16(0); u16(0)
        name(NAME); u16(16); u16(1)
        for ((n, t, d) in answers) { name(n); u16(t); u16(1); out.write(byteArrayOf(0, 0, 0, 60)); u16(d.size); out.write(d) }
        return DnsWire.parseReply(out.toByteArray())!!
    }

    @Test
    fun forgedAndBrokenRepliesAreRejected() {
        assertEquals(Outcome.FORGED, TunnelProbe.classify(reply(3), NAME).outcome)
        assertEquals(Outcome.FORGED, TunnelProbe.classify(reply(0), NAME).outcome) // NOERROR, no answer
        assertEquals(Outcome.FORGED, TunnelProbe.classify(reply(0, answers = listOf(Triple(NAME, 1, byteArrayOf(10, 10, 34, 35)))), NAME).outcome)
        assertEquals(Outcome.EDNS_TOO_SMALL, TunnelProbe.classify(reply(1), NAME).outcome)
        assertEquals(Outcome.SERVFAIL, TunnelProbe.classify(reply(2), NAME).outcome)
        assertEquals(Outcome.REFUSED, TunnelProbe.classify(reply(5), NAME).outcome)
        assertEquals(Outcome.TRUNCATED, TunnelProbe.classify(reply(0, flags = 0x8380), NAME).outcome)
        // TXT whose data is not dnstt framing (a hijacker's text).
        val junk = byteArrayOf(5) + "hello".toByteArray()
        assertEquals(Outcome.FORGED, TunnelProbe.classify(reply(0, answers = listOf(Triple(NAME, 16, junk))), NAME).outcome)
        // Empty poll answer: one empty character-string is valid.
        assertEquals(Outcome.TUNNEL_REPLY, TunnelProbe.classify(reply(0, answers = listOf(Triple(NAME, 16, byteArrayOf(0)))), NAME).outcome)
    }

    @Test
    fun garbageIsNotAReply() {
        assertNull(DnsWire.parseReply(ByteArray(5)))
        assertNull(DnsWire.parseReply(REPLY.copyOf(40)))
        val query = DnsWire.buildQuery(1, NAME)
        assertNull(DnsWire.parseReply(query)) // QR bit clear
    }

    @Test
    fun zoneNormalization() {
        assertEquals("t.example.com", Scanner.normalizeZone(" https://T.Example.com/ "))
        assertNull(Scanner.normalizeZone("example"))
        assertNull(Scanner.normalizeZone("bad_name.com"))
        assertNotNull(Scanner.normalizeZone("ns.a-b.ir"))
    }
}
