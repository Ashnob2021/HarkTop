package com.hark.netdoctor

import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.util.concurrent.TimeUnit

/** One DNS-over-HTTPS server. [bootstrap] lets us reach a hostname server without asking the (possibly poisoned) system DNS. */
data class DohServer(val name: String, val url: String, val bootstrap: List<String> = emptyList(), val poisonRisk: Boolean = false) {
    val hostName: String get() = url.substringAfter("://").substringBefore('/').substringBefore(':')
    val isIpUrl: Boolean get() = ConfigParser.isIp(hostName)
}

data class DohResult(val server: DohServer, val ok: Boolean, val ms: Long, val ips: List<String>, val error: String = "")

object DohResolver {

    val SERVERS = listOf(
        DohServer("Cloudflare", "https://1.1.1.1/dns-query"),
        DohServer("Cloudflare 2", "https://1.0.0.1/dns-query"),
        DohServer("Google", "https://8.8.8.8/dns-query"),
        DohServer("Google 2", "https://8.8.4.4/dns-query"),
        DohServer("Quad9", "https://9.9.9.9/dns-query"),
        DohServer("Quad9 2", "https://149.112.112.112/dns-query"),
        DohServer("AdGuard", "https://94.140.14.14/dns-query"),
        DohServer("AdGuard 2", "https://94.140.15.15/dns-query"),
        DohServer("DNS.SB", "https://185.222.222.222/dns-query"),
        DohServer("DNS.SB 2", "https://45.11.45.11/dns-query"),
        DohServer("AliDNS", "https://223.5.5.5/dns-query", poisonRisk = true),
        DohServer("AliDNS 2", "https://223.6.6.6/dns-query", poisonRisk = true),
        DohServer("DNSPod", "https://1.12.12.12/dns-query", poisonRisk = true),
        DohServer("TWNIC", "https://101.101.101.101/dns-query"),
        DohServer("Google (dns.google)", "https://dns.google/dns-query", listOf("8.8.8.8", "8.8.4.4")),
        DohServer("Cloudflare (domain)", "https://cloudflare-dns.com/dns-query", listOf("104.16.248.249", "104.16.249.249")),
        DohServer("Mozilla CF", "https://mozilla.cloudflare-dns.com/dns-query", listOf("104.16.248.249", "104.16.249.249")),
        DohServer("Quad9 (domain)", "https://dns.quad9.net/dns-query", listOf("9.9.9.9", "149.112.112.112")),
        DohServer("OpenDNS", "https://doh.opendns.com/dns-query", listOf("146.112.41.2")),
        DohServer("AdGuard (domain)", "https://dns.adguard-dns.com/dns-query", listOf("94.140.14.14", "94.140.15.15")),
        DohServer("Mullvad", "https://doh.mullvad.net/dns-query", listOf("194.242.2.2")),
        DohServer("NextDNS", "https://dns.nextdns.io/dns-query", listOf("45.90.28.0", "45.90.30.0")),
        DohServer("ControlD", "https://freedns.controld.com/p0", listOf("76.76.2.0", "76.76.10.0")),
        DohServer("CleanBrowsing", "https://doh.cleanbrowsing.org/doh/security-filter/", listOf("185.228.168.9")),
        DohServer("dns0.eu", "https://dns0.eu/", listOf("193.110.81.0", "185.253.5.0")),
        DohServer("LibreDNS", "https://doh.libredns.gr/dns-query", listOf("116.202.176.26")),
        DohServer("SWITCH", "https://dns.switch.ch/dns-query", listOf("130.59.31.248")),
        DohServer("DNS4ALL", "https://doh.dns4all.eu/dns-query", listOf("194.0.5.3")),
        DohServer("AliDNS (domain)", "https://dns.alidns.com/dns-query", listOf("223.5.5.5", "223.6.6.6"), poisonRisk = true),
        DohServer("DNSPod (doh.pub)", "https://doh.pub/dns-query", listOf("1.12.12.12", "120.53.53.53"), poisonRisk = true)
    )

    /** Addresses the Iranian filter (and other hijacking resolvers) answer with instead of the real one. */
    fun isBogus(ip: String): Boolean {
        if (ip.startsWith("10.10.34.")) return true
        val p = ip.split(".").mapNotNull { it.toIntOrNull() }
        if (p.size != 4) return false
        return p[0] == 0 || p[0] == 127 || p[0] == 10 ||
            (p[0] == 192 && p[1] == 168) || (p[0] == 172 && p[1] in 16..31) ||
            (p[0] == 169 && p[1] == 254) || (p[0] == 100 && p[1] in 64..127)
    }

    private fun client(server: DohServer, timeoutMs: Long): OkHttpClient {
        val b = OkHttpClient.Builder()
            .connectTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .readTimeout(timeoutMs, TimeUnit.MILLISECONDS)
            .callTimeout(timeoutMs + 1000, TimeUnit.MILLISECONDS)
            .retryOnConnectionFailure(false)
        if (server.bootstrap.isNotEmpty()) {
            b.dns(object : Dns {
                override fun lookup(hostname: String): List<InetAddress> =
                    if (hostname.equals(server.hostName, true)) server.bootstrap.map { InetAddress.getByName(it) }
                    else Dns.SYSTEM.lookup(hostname)
            })
        }
        return b.build()
    }

    fun buildQuery(name: String, type: Int = 1): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0, 0, 1, 0, 0, 1, 0, 0, 0, 0, 0, 0))
        for (label in name.trimEnd('.').split('.')) {
            val b = label.toByteArray(Charsets.US_ASCII)
            out.write(b.size)
            out.write(b)
        }
        out.write(0)
        out.write(type shr 8); out.write(type and 0xff)
        out.write(0); out.write(1)
        return out.toByteArray()
    }

    private fun skipName(b: ByteArray, start: Int): Int {
        var i = start
        while (i < b.size) {
            val len = b[i].toInt() and 0xff
            if (len == 0) return i + 1
            if ((len and 0xC0) == 0xC0) return i + 2
            i += len + 1
        }
        return i
    }

    private fun u16(b: ByteArray, i: Int) = ((b[i].toInt() and 0xff) shl 8) or (b[i + 1].toInt() and 0xff)

    fun parseA(b: ByteArray): List<String> {
        if (b.size < 12) throw IllegalStateException("پاسخ DNS کوتاه است")
        val rcode = b[3].toInt() and 0x0f
        if (rcode != 0) throw IllegalStateException("rcode=$rcode")
        val qd = u16(b, 4)
        val an = u16(b, 6)
        var i = 12
        repeat(qd) { i = skipName(b, i) + 4 }
        val ips = mutableListOf<String>()
        repeat(an) {
            i = skipName(b, i)
            if (i + 10 > b.size) return ips
            val type = u16(b, i)
            val rdlen = u16(b, i + 8)
            i += 10
            if (type == 1 && rdlen == 4 && i + 4 <= b.size) {
                ips += "${b[i].toInt() and 0xff}.${b[i + 1].toInt() and 0xff}.${b[i + 2].toInt() and 0xff}.${b[i + 3].toInt() and 0xff}"
            }
            i += rdlen
        }
        return ips
    }

    suspend fun query(server: DohServer, name: String, timeoutMs: Long = 4000): DohResult = withContext(Dispatchers.IO) {
        val q = Base64.encodeToString(buildQuery(name), Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)
        val sep = if (server.url.contains('?')) "&" else "?"
        val req = Request.Builder()
            .url("${server.url}${sep}dns=$q")
            .header("Accept", "application/dns-message")
            .build()
        val t0 = System.nanoTime()
        try {
            client(server, timeoutMs).newCall(req).execute().use { resp ->
                val ms = (System.nanoTime() - t0) / 1_000_000
                if (!resp.isSuccessful) return@withContext DohResult(server, false, ms, emptyList(), "HTTP ${resp.code}")
                val body = resp.body?.bytes() ?: ByteArray(0)
                val ips = parseA(body)
                DohResult(server, true, ms, ips)
            }
        } catch (e: Exception) {
            DohResult(server, false, (System.nanoTime() - t0) / 1_000_000, emptyList(), Probes.classify(e).first)
        }
    }

    /** Resolvers whose answers we trust as the reference when checking others for poisoned replies. */
    val TRUSTED = listOf(SERVERS[0], SERVERS[1], SERVERS[2], SERVERS[3], SERVERS[4])

    /** Domains that censors poison; a resolver that answers them differently from the trusted ones is lying. */
    val CANARIES = listOf("x.com", "www.youtube.com")

    private fun prefix24(ip: String) = ip.substringBeforeLast('.')

    /**
     * Keeps only resolvers whose answers for censored canary domains overlap the trusted reference
     * (same /24). Known-poisoning resolvers (mainland China) are dropped up front.
     */
    suspend fun validate(candidates: List<DohServer>): Pair<List<DohServer>, List<String>> = coroutineScope {
        val notes = mutableListOf<String>()
        val pre = candidates.filter { !it.poisonRisk }
        candidates.filter { it.poisonRisk }.forEach { notes += "${it.name}: کنار گذاشته شد (جواب دامنه‌های فیلترشده را دستکاری می‌کند)" }
        val reference = CANARIES.associateWith { name ->
            TRUSTED.map { s -> async { query(s, name, 3500) } }.awaitAll()
                .filter { it.ok }.flatMap { it.ips }.map { prefix24(it) }.toSet()
        }
        if (reference.values.all { it.isEmpty() }) return@coroutineScope pre to notes
        val checked = pre.map { s ->
            async {
                val pass = CANARIES.all { name ->
                    val ref = reference[name].orEmpty()
                    if (ref.isEmpty()) true else {
                        val r = query(s, name, 3500)
                        r.ok && r.ips.any { prefix24(it) in ref } && r.ips.none { isBogus(it) }
                    }
                }
                s to pass
            }
        }.awaitAll()
        checked.filter { !it.second }.forEach { notes += "${it.first.name}: جواب جعلی برای سایت‌های فیلترشده داد" }
        checked.filter { it.second }.map { it.first } to notes
    }

    suspend fun sweep(name: String, servers: List<DohServer> = SERVERS): List<DohResult> = coroutineScope {
        servers.map { s -> async { query(s, name) } }.awaitAll()
    }
}
