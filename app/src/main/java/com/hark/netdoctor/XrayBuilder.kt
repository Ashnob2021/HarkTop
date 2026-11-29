package com.hark.netdoctor

import org.json.JSONArray
import org.json.JSONObject

/** What the diagnosis decided; the builder turns it into an Xray client config. */
data class Fixes(
    val serverIp: String? = null,        // pin the server domain to this IP (dns.hosts)
    val cleanIp: String? = null,         // CDN clean IP: replaces the outbound address
    val frag: FragPlan? = null,          // ClientHello fragmentation that got through
    val sniOffset: Int = -1,
    val doh: List<DohServer> = emptyList()
)

enum class OutputFormat { FINALMASK, CLASSIC }

object XrayBuilder {

    private fun arr(vararg v: Any): JSONArray = JSONArray().apply { v.forEach { put(it) } }
    private fun obj(vararg p: Pair<String, Any?>): JSONObject = JSONObject().apply { p.forEach { (k, v) -> if (v != null) put(k, v) } }

    private fun stream(c: ProxyConfig, dialer: String): JSONObject {
        val p = c.params
        var network = c.network
        val security = c.security
        val s = obj(
            "network" to network,
            "security" to security,
            "sockopt" to obj(
                "domainStrategy" to "UseIP",
                "happyEyeballs" to obj("tryDelayMs" to 250, "prioritizeIPv6" to false, "interleave" to 2, "maxConcurrentTry" to 4),
                "dialerProxy" to dialer
            )
        )
        when (network) {
            "ws" -> s.put("wsSettings", obj("path" to (p["path"] ?: "/"), "host" to (p["host"] ?: "")))
            "grpc" -> s.put("grpcSettings", obj("serviceName" to (p["serviceName"] ?: p["path"] ?: ""), "multiMode" to (p["mode"] == "multi")))
            "httpupgrade" -> s.put("httpupgradeSettings", obj("path" to (p["path"] ?: "/"), "host" to (p["host"] ?: "")))
            "xhttp", "splithttp" -> {
                network = "xhttp"; s.put("network", "xhttp")
                s.put("xhttpSettings", obj("path" to (p["path"] ?: "/"), "host" to (p["host"] ?: ""), "mode" to (p["mode"] ?: "auto")))
            }
            "tcp" -> if (p["headerType"] == "http") {
                s.put("tcpSettings", obj("header" to obj("type" to "http", "request" to obj(
                    "path" to arr(p["path"] ?: "/"),
                    "headers" to obj("Host" to JSONArray((p["host"] ?: "").split(",").filter { it.isNotBlank() }))
                ))))
            }
        }
        if (security == "reality") {
            s.put("realitySettings", obj(
                "serverName" to (p["sni"] ?: ""), "fingerprint" to (p["fp"] ?: "chrome"),
                "shortId" to (p["sid"] ?: ""), "publicKey" to (p["pbk"] ?: ""), "spiderX" to (p["spx"] ?: "/")
            ))
        } else if (security == "tls") {
            val t = obj("serverName" to c.sni, "fingerprint" to (p["fp"] ?: "chrome"), "allowInsecure" to (p["allowInsecure"] == "1"))
            p["alpn"]?.takeIf { it.isNotBlank() }?.let { t.put("alpn", JSONArray(it.split(","))) }
            s.put("tlsSettings", t)
        }
        return s
    }

    private fun proxyOutbound(c: ProxyConfig, address: String, dialer: String): JSONObject {
        val settings = when (c.protocol) {
            "trojan" -> obj("servers" to arr(obj("address" to address, "port" to c.port, "password" to c.id)))
            "vmess" -> obj("vnext" to arr(obj("address" to address, "port" to c.port, "users" to arr(
                obj("id" to c.id, "alterId" to (c.params["aid"]?.toIntOrNull() ?: 0), "security" to (c.params["scy"] ?: "auto"))
            ))))
            else -> {
                val u = obj("id" to c.id, "encryption" to (c.params["encryption"] ?: "none"))
                c.params["flow"]?.takeIf { it.isNotBlank() }?.let { u.put("flow", it) }
                obj("vnext" to arr(obj("address" to address, "port" to c.port, "users" to arr(u))))
            }
        }
        return obj("protocol" to c.protocol, "settings" to settings, "streamSettings" to stream(c, dialer), "tag" to "proxy")
    }

    private fun dohAddress(d: DohServer): String = d.url

    /** Xray's own fragment values for a plan. */
    private fun fragValues(f: FragPlan, sniOffset: Int): Triple<String, String, String> = when (f.mode) {
        FragPlan.Mode.RECORD -> Triple("tlshello", "${f.min}-${f.max}", "${f.delayMs}")
        FragPlan.Mode.SEGMENT -> Triple("1-1", "${f.min}-${f.max}", "${f.delayMs}")
        FragPlan.Mode.SNI_SPLIT -> {
            val cut = if (sniOffset > 5) (sniOffset - 5 + 4).coerceAtLeast(1) else 100
            Triple("tlshello", "$cut-$cut", "${f.delayMs}")
        }
    }

    fun build(c: ProxyConfig, fx: Fixes, format: OutputFormat): String {
        val address = fx.cleanIp ?: c.host
        val needFrag = fx.frag != null

        // ---- DNS: the DoH servers that actually answered, fastest first ----
        // Never fall back to an untested or poisoning resolver: Cloudflare/Google as the safety net, all through the tunnel.
        val doh = (fx.doh.filter { !it.poisonRisk } + listOf(DohResolver.SERVERS[0], DohResolver.SERVERS[2]))
            .distinctBy { it.url }
        val servers = JSONArray()
        servers.put(obj("address" to dohAddress(doh[0]), "tag" to "remote-dns"))
        servers.put(obj("address" to dohAddress(doh[1]), "tag" to "remote-dns"))
        if (!ConfigParser.isIp(c.host) && fx.cleanIp == null) {
            // The server's own domain is resolved by a trusted DoH, sent direct (not through the tunnel it opens).
            // No IP pin: if the server's IP changes behind the domain, the config keeps working.
            servers.put(obj("address" to dohAddress(doh[0]), "domains" to arr("full:${c.host}"), "skipFallback" to true))
        }
        val hosts = JSONObject()
        doh.take(2).filter { !it.isIpUrl && it.bootstrap.isNotEmpty() }.forEach { hosts.put(it.hostName, JSONArray(it.bootstrap)) }
        val dns = obj("servers" to servers, "queryStrategy" to "UseIPv4", "tag" to "dns")
        if (hosts.length() > 0) dns.put("hosts", hosts)

        val outbounds = JSONArray()
        val happy = obj("tryDelayMs" to 300, "prioritizeIPv6" to false, "interleave" to 4, "assuranceFirstInterleave" to true, "maxConcurrentTry" to 32)

        if (format == OutputFormat.FINALMASK) {
            val merge = obj("type" to "merge", "settings" to obj("times" to 100, "delayMs" to 30, "maxBytes" to 16384))
            val fragMasks = JSONArray().put(merge)
            if (fx.frag != null) {
                val (pk, len, dl) = fragValues(fx.frag, fx.sniOffset)
                fragMasks.put(obj("type" to "fragment", "settings" to obj("packets" to pk, "lengths" to arr(len), "delays" to arr(dl), "maxSplit" to "0")))
            } else {
                fragMasks.put(obj("type" to "fragment", "settings" to obj("packets" to "tlshello", "lengths" to arr("6", "32", "1"), "delays" to arr("0"), "maxSplit" to "0")))
            }
            outbounds.put(proxyOutbound(c, address, if (needFrag) "transport-frag" else "transport-try"))
            addCommon(outbounds)
            outbounds.put(obj("tag" to "transport-try", "protocol" to "direct", "settings" to JSONObject(), "streamSettings" to obj(
                "finalmask" to obj("tcp" to arr(merge)),
                "sockopt" to obj(
                    "fallback" to obj("noResponseFallbackDialerProxy" to "transport-frag", "maxBufferSize" to 16384, "waitMs" to 2000, "passPrimaryConnAddress" to true),
                    "tcpUserTimeout" to 4000, "domainStrategy" to "ForceIP", "happyEyeballs" to happy
                )
            )))
            outbounds.put(obj("tag" to "transport-frag", "protocol" to "direct", "settings" to JSONObject(), "streamSettings" to obj(
                "finalmask" to obj("tcp" to fragMasks),
                "sockopt" to obj("tcpUserTimeout" to 4000, "domainStrategy" to "ForceIP", "happyEyeballs" to happy)
            )))
        } else {
            outbounds.put(proxyOutbound(c, address, if (needFrag) "fragment" else "direct-dial"))
            addCommon(outbounds)
            if (fx.frag != null) {
                val (pk, len, dl) = fragValues(fx.frag, fx.sniOffset)
                outbounds.put(obj("tag" to "fragment", "protocol" to "freedom", "settings" to obj(
                    "domainStrategy" to "UseIPv4",
                    "fragment" to obj("packets" to pk, "length" to len, "interval" to dl)
                ), "streamSettings" to obj("sockopt" to obj("tcpNoDelay" to true))))
            }
            outbounds.put(obj("tag" to "direct-dial", "protocol" to "freedom", "settings" to obj("domainStrategy" to "UseIPv4")))
        }

        val tag = buildString {
            append(c.remark)
            append("-ND")
            if (fx.frag != null) append("-Frag")
            if (fx.cleanIp != null) append("-CleanIP")
            append("-DoH")
        }

        val root = obj(
            "remarks" to tag,
            "log" to obj("loglevel" to "warning"),
            "dns" to dns,
            "inbounds" to arr(
                obj("listen" to "127.0.0.1", "port" to 10808, "protocol" to "mixed", "settings" to obj("auth" to "noauth", "udp" to true),
                    "sniffing" to obj("destOverride" to arr("http", "tls", "fakedns"), "enabled" to true, "routeOnly" to false), "tag" to "mixed-in"),
                obj("listen" to "127.0.0.1", "port" to 10853, "protocol" to "dokodemo-door",
                    "settings" to obj("address" to "1.1.1.1", "network" to "tcp,udp", "port" to 53), "tag" to "dns-in"),
                obj("listen" to "127.0.0.1", "port" to 10200, "protocol" to "http", "tag" to "http-in"),
                obj("protocol" to "tun", "settings" to obj("mtu" to 1500, "name" to "xray0", "userLevel" to 8),
                    "sniffing" to obj("destOverride" to arr("http", "tls", "quic"), "enabled" to true, "routeOnly" to false), "tag" to "tun")
            ),
            "outbounds" to outbounds,
            "routing" to obj(
                "domainStrategy" to "IPIfNonMatch",
                "rules" to arr(
                    obj("inboundTag" to arr("mixed-in"), "port" to 53, "outboundTag" to "dns-out", "type" to "field"),
                    obj("inboundTag" to arr("dns-in"), "outboundTag" to "dns-out", "type" to "field"),
                    obj("inboundTag" to arr("tun"), "port" to 53, "outboundTag" to "dns-out", "type" to "field"),
                    obj("inboundTag" to arr("remote-dns"), "outboundTag" to "proxy", "type" to "field"),
                    obj("inboundTag" to arr("dns"), "outboundTag" to "direct", "type" to "field"),
                    obj("ip" to arr("geoip:private"), "outboundTag" to "direct", "type" to "field"),
                    obj("domain" to arr("geosite:private"), "outboundTag" to "direct", "type" to "field"),
                    obj("network" to "udp", "outboundTag" to "block", "type" to "field"),
                    obj("network" to "tcp", "outboundTag" to "proxy", "type" to "field")
                )
            ),
            "policy" to obj("levels" to obj("0" to obj("connIdle" to 300, "handshake" to 4, "uplinkOnly" to 1, "downlinkOnly" to 1)))
        )
        if (format == OutputFormat.FINALMASK) root.put("version", obj("min" to "26.11.23"))
        return root.toString(2).replace("\\/", "/")
    }

    private fun addCommon(outbounds: JSONArray) {
        outbounds.put(obj("protocol" to "dns", "settings" to obj("rules" to arr(obj("action" to "hijack"))), "tag" to "dns-out"))
        outbounds.put(obj("protocol" to "freedom", "settings" to obj("domainStrategy" to "UseIPv4"), "tag" to "direct"))
        outbounds.put(obj("protocol" to "blackhole", "settings" to obj("response" to obj("type" to "http")), "tag" to "block"))
    }
}
