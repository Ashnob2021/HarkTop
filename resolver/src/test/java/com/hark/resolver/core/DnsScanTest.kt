package com.hark.resolver.core

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.random.Random

class DnsScanTest {

    @Test
    fun queryLayout() {
        val q = DnsPacket.buildQuery("ab.c", DnsPacket.TYPE_TXT, id = 0x1234)
        assertArrayEquals(byteArrayOf(0x12, 0x34, 1, 0, 0, 1, 0, 0, 0, 0, 0, 0, 2, 'a'.code.toByte(), 'b'.code.toByte(), 1, 'c'.code.toByte(), 0, 0, 16, 0, 1), q)
        val e = DnsPacket.buildQueryWithEdns0("ab.c", DnsPacket.TYPE_TXT, 1232, id = 0x1234)
        assertEquals(1, e[11].toInt())
        assertArrayEquals(byteArrayOf(0, 0, 41, (1232 shr 8).toByte(), (1232 and 0xff).toByte(), 0, 0, 0, 0, 0, 0), e.copyOfRange(q.size, e.size))
    }

    @Test
    fun base32AndDotify() {
        assertEquals("", DnsPacket.base32(ByteArray(0)))
        assertEquals("MZXW6YTBOI", DnsPacket.base32("foobar".toByteArray()))
        val s = "A".repeat(130)
        val d = DnsPacket.dotify(s)
        assertEquals(listOf(16, 57, 57), d.split('.').map { it.length })
        assertEquals("ABC", DnsPacket.dotify("ABC"))
        // A full-size realism name stays under the 255-octet QNAME limit.
        val name = DnsPacket.dotify(DnsPacket.base32(ByteArray(DnsPacket.realismPayloadLength("t.example.com", 0)))) + ".t.example.com"
        assertTrue(name.length + 2 <= 255)
        assertEquals(130, DnsPacket.realismPayloadLength("t.example.com", 0))
        assertEquals(8, DnsPacket.realismPayloadLength("t.example.com", 20))
    }

    @Test
    fun parentDomain() {
        assertEquals("example.com", DnsPacket.parentDomain("t.example.com"))
        assertEquals("example.com", DnsPacket.parentDomain("example.com"))
        assertEquals("b.example.com", DnsPacket.parentDomain("a.b.example.com"))
    }

    @Test
    fun scoreCountsSixChecks() {
        val all = DnsScanResult("1.2.3.4", 10, true, true, true, true, 1232, true)
        assertEquals(6, all.score)
        assertEquals("NS✓ TXT✓ RND✓ DPI✓ EDNS✓(1232) NXD✓", all.details)
        assertEquals(0, all.copy(ns = false, txt = false, randomSub = false, realism = false, ednsMax = 0, nxdomain = false).score)
        assertEquals(5, all.copy(ednsMax = 0).score)
    }

    // ---- A tiny authoritative-plus-recursive stand-in ----

    private fun reply(q: ByteArray, len: Int, rcode: Int, answers: List<ByteArray>, authority: List<ByteArray> = emptyList(), opt: Boolean): ByteArray {
        val out = ByteArrayOutputStream()
        val qEnd = DnsPacket.skipQuestions(q, len)
        out.write(q[0].toInt()); out.write(q[1].toInt())
        out.write(0x81); out.write(0x80 or rcode)
        out.write(0); out.write(1)
        out.write(0); out.write(answers.size)
        out.write(0); out.write(authority.size)
        out.write(0); out.write(if (opt) 1 else 0)
        out.write(q, 12, qEnd - 12)
        answers.forEach { out.write(it) }
        authority.forEach { out.write(it) }
        if (opt) out.write(byteArrayOf(0, 0, 41, 4, 0xd0.toByte(), 0, 0, 0, 0, 0, 0))
        return out.toByteArray()
    }

    private fun rr(type: Int, rdata: ByteArray): ByteArray =
        byteArrayOf(0xc0.toByte(), 12, 0, type.toByte(), 0, 1, 0, 0, 0, 60, 0, rdata.size.toByte()) + rdata

    private fun nameBytes(n: String): ByteArray {
        val o = ByteArrayOutputStream()
        n.split('.').forEach { o.write(it.length); o.write(it.toByteArray()) }
        o.write(0)
        return o.toByteArray()
    }

    /** Answers like a clean recursive resolver; [hijack] = NOERROR with an A for everything. */
    private fun fakeResolver(hijack: Boolean = false, noEdns: Boolean = false): Pair<DatagramSocket, Thread> {
        val s = DatagramSocket(0, InetAddress.getByName("127.0.0.1"))
        val t = Thread {
            val buf = ByteArray(4096)
            while (!s.isClosed) {
                val p = DatagramPacket(buf, buf.size)
                try { s.receive(p) } catch (_: Exception) { break }
                val (qname, after) = DnsPacket.readName(buf, p.length, 12)
                val qtype = ((buf[after].toInt() and 0xff) shl 8) or (buf[after + 1].toInt() and 0xff)
                val hasOpt = (buf[11].toInt() and 0xff) > 0 && !noEdns
                val r = when {
                    hijack -> reply(buf, p.length, 0, listOf(rr(1, byteArrayOf(10, 10, 34, 36))), opt = hasOpt)
                    qname.endsWith(".invalid") -> reply(buf, p.length, 3, emptyList(), opt = hasOpt)
                    qtype == DnsPacket.TYPE_NS && qname == "example.com" -> reply(buf, p.length, 0, listOf(rr(2, nameBytes("ns1.example.com"))), opt = hasOpt)
                    qtype == DnsPacket.TYPE_A && qname == "ns1.example.com" -> reply(buf, p.length, 0, listOf(rr(1, byteArrayOf(192.toByte(), 0, 2, 1))), opt = hasOpt)
                    else -> reply(buf, p.length, 3, emptyList(), opt = hasOpt)
                }
                s.send(DatagramPacket(r, r.size, p.socketAddress))
            }
        }.apply { isDaemon = true; start() }
        return s to t
    }

    @Test
    fun cleanResolverScoresSix() {
        val (sock, _) = fakeResolver()
        DnsScanner("t.example.com", port = sock.localPort, timeoutMs = 1000).use { sc ->
            val r = sc.scan("127.0.0.1")!!
            assertEquals(r.details, 6, r.score)
            assertEquals(1232, r.ednsMax)
        }
        sock.close()
    }

    @Test
    fun hijackingAndNoEdnsLoseTheirPoints() {
        val (sock, _) = fakeResolver(hijack = true, noEdns = true)
        DnsScanner("t.example.com", port = sock.localPort, timeoutMs = 1000).use { sc ->
            val r = sc.scan("127.0.0.1")!!
            assertFalse(r.nxdomain)
            assertFalse(r.edns)
            assertFalse(r.ns) // NS query answered with an A record only
            assertTrue(r.txt && r.randomSub && r.realism)
            assertEquals(3, r.score)
        }
        sock.close()
    }

    @Test
    fun deadResolverIsNull() {
        val s = DatagramSocket(0, InetAddress.getByName("127.0.0.1")) // never answers
        DnsScanner("t.example.com", port = s.localPort, timeoutMs = 300).use { sc -> assertNull(sc.scan("127.0.0.1")) }
        s.close()
    }

    @Test
    fun nsParserReadsAuthorityToo() {
        val q = DnsPacket.buildQuery("example.com", DnsPacket.TYPE_NS, id = 7)
        val r = reply(q, q.size, 0, emptyList(), authority = listOf(rr(2, nameBytes("a.ns.example"))), opt = false)
        assertEquals(listOf("a.ns.example"), DnsPacket.nsNames(r, r.size))
        assertNull(DnsPacket.firstA(r, r.size))
        assertFalse(DnsPacket.hasOpt(r, r.size))
    }

    @Test
    fun pipelineGatesTunnelTestOnScoreAndRanks() {
        val (sock, _) = fakeResolver()
        val seen = ArrayList<ResolverResult>()
        val tunnel = E2eTester(TunnelFactory { _, _, _ -> throw IllegalStateException("no server here") })
        DnsScanner("t.example.com", port = sock.localPort, timeoutMs = 1000).use { sc ->
            val p = ScanPipeline(sc, tunnel, TunnelProfile("t.example.com", "ab".repeat(32)), full = false, rnd = Random(1))
            val targets = sequenceOf(0x7f000001L, 0x7f000002L) // 127.0.0.2 never answers on this port
            p.run(targets, 2, 50, AtomicBoolean(false), object : ScanPipeline.Listener {
                override fun onProgress(stats: PipelineStats) {}
                override fun onResult(result: ResolverResult) { synchronized(seen) { seen.add(result) } }
            }, tailMs = 800)
            val st = p.stats()
            assertEquals(2, st.sent); assertEquals(1, st.alive); assertEquals(1, st.dnsPassed); assertEquals(1, st.e2eDone); assertEquals(0, st.e2ePassed)
        }
        sock.close()
        assertEquals(1, seen.size)
        assertEquals("127.0.0.1", seen[0].ip)
        assertEquals(E2eError.START_FAILED, seen[0].e2e?.error)
    }

    @Test
    fun rankingPutsWorkingFastFirst() {
        val d = DnsScanResult("x", 10, true, true, true, true, 1232, true)
        fun r(ip: String, ok: Boolean?, hs: Long, score: Int = 6) = ResolverResult(ip,
            d.copy(ip = ip, nxdomain = score == 6),
            ok?.let { E2eResult(it, E2ePhase.COMPLETED, handshakeMs = hs) }, 0)
        val list = listOf(r("fail", false, 0), r("slow", true, 900), r("untested", null, 0), r("fast", true, 120), r("fast5", true, 120, 5))
        assertEquals(listOf("fast", "fast5", "slow", "fail", "untested"), list.sortedWith(ResolverResult.RANKING).map { it.ip })
    }
}
