package com.hark.netdoctor

import org.json.JSONArray
import org.json.JSONObject

/**
 * Turns an Xray JSON config exported from v2rayNG (or built by NetDoctor)
 * into one that iOS Xray apps (Happ, V2Box, OneXray, Streisand) can run:
 *  - drops China-only DNS servers, hosts and routing rules (they are
 *    v2rayNG defaults meant for users in China; useless in Iran),
 *  - replaces geo files that only v2rayNG ships (ext:*.dat) with the
 *    standard geoip/geosite, or drops the rule when there is none,
 *  - removes TLS allowInsecure, which newer Xray cores no longer accept.
 * Everything else (outbounds, finalmask, fragment, sockopt) stays as is.
 */
object IosConverter {

    data class Result(val json: String, val changes: List<String>)

    private val CN_DNS_IPS = setOf(
        "223.5.5.5", "223.6.6.6", "2400:3200::1", "2400:3200:baba::1",
        "119.29.29.29", "1.12.12.12", "120.53.53.53", "2402:4e00::", "2402:4e00:1::",
        "180.76.76.76", "2400:da00::6666", "114.114.114.114", "114.114.115.115",
        "114.114.114.119", "114.114.115.119", "114.114.114.110", "114.114.115.110",
        "180.184.1.1", "180.184.2.2", "101.226.4.6", "218.30.118.6", "123.125.81.6",
        "140.207.198.6", "1.2.4.8", "210.2.4.8", "52.80.66.66", "117.50.22.22",
        "117.50.10.10", "52.80.52.52", "117.50.60.30", "52.80.60.30",
        "2400:7fc0:849e:200::4", "2404:c2c0:85d8:901::4", "2400:7fc0:849e:200::8", "2404:c2c0:85d8:901::8",
    )
    private val CN_DNS_HOSTS = listOf("alidns.com", "doh.pub", "dot.pub", "360.cn", "onedns.net", "googleapis.cn")

    private fun isCnDomain(d: String): Boolean {
        val v = d.lowercase()
        return v == "geosite:cn" || v.startsWith("geosite:geolocation-cn") || v.endsWith(":cn") && v.startsWith("ext:") ||
            CN_DNS_HOSTS.any { h -> v == h || v == "domain:$h" || v == "full:$h" || v.endsWith(".$h") || v.endsWith(":$h") }
    }

    private fun isCnIp(ip: String): Boolean {
        val v = ip.lowercase()
        return v == "geoip:cn" || (v.startsWith("ext:") && v.endsWith(":cn")) || v in CN_DNS_IPS
    }

    /** ext:file.dat:tag → geoip:tag / geosite:tag for the tags every app has; null to drop. */
    private fun mapExt(value: String, kind: String): String? {
        if (!value.startsWith("ext:")) return value
        val tag = value.substringAfterLast(':').lowercase()
        return when (tag) {
            "private" -> "$kind:private"
            "cn" -> null
            else -> "$kind:$tag"
        }
    }

    private fun serverAddress(s: Any): String = when (s) {
        is String -> s
        is JSONObject -> s.optString("address")
        else -> ""
    }

    private fun addressIsCn(addr: String): Boolean {
        val host = addr.removePrefix("https://").removePrefix("tls://").removePrefix("quic+local://")
            .removePrefix("https+local://").substringBefore('/').substringBefore(':')
            .let { if (addr.contains("[")) addr.substringAfter('[').substringBefore(']') else it }
        return host in CN_DNS_IPS || CN_DNS_HOSTS.any { host == it || host.endsWith(".$it") }
    }

    fun convert(input: String): Result {
        val root = JSONObject(input.trim())
        val changes = mutableListOf<String>()
        val droppedDnsTags = mutableSetOf<String>()

        // DNS
        root.optJSONObject("dns")?.let { dns ->
            dns.optJSONObject("hosts")?.let { hosts ->
                val drop = hosts.keys().asSequence().filter { k -> isCnDomain(k) || CN_DNS_HOSTS.any { k == it || k.endsWith(".$it") } }.toList()
                drop.forEach { hosts.remove(it) }
                if (drop.isNotEmpty()) changes.add("${drop.size} هاست DNS چینی حذف شد")
            }
            dns.optJSONArray("servers")?.let { servers ->
                val kept = JSONArray()
                var removed = 0
                for (i in 0 until servers.length()) {
                    val s = servers.get(i)
                    val cnAddr = addressIsCn(serverAddress(s))
                    val obj = s as? JSONObject
                    val domains = obj?.optJSONArray("domains")
                    val onlyCnDomains = domains != null && domains.length() > 0 &&
                        (0 until domains.length()).all { isCnDomain(domains.getString(it)) }
                    if (cnAddr || onlyCnDomains) {
                        removed++
                        obj?.optString("tag")?.takeIf { it.isNotEmpty() }?.let { droppedDnsTags.add(it) }
                        continue
                    }
                    kept.put(s)
                }
                dns.put("servers", kept)
                if (removed > 0) changes.add("$removed سرور DNS چینی حذف شد")
            }
        }

        // Routing
        root.optJSONObject("routing")?.optJSONArray("rules")?.let { rules ->
            val kept = JSONArray()
            var removed = 0
            var mapped = 0
            for (i in 0 until rules.length()) {
                val r = rules.getJSONObject(i)
                var drop = false
                r.optJSONArray("domain")?.let { arr ->
                    val out = JSONArray()
                    for (j in 0 until arr.length()) {
                        val d = arr.getString(j)
                        if (isCnDomain(d)) continue
                        val m = mapExt(d, "geosite") ?: continue
                        if (m != d) mapped++
                        out.put(m)
                    }
                    if (out.length() == 0) drop = true else r.put("domain", out)
                }
                r.optJSONArray("ip")?.let { arr ->
                    val out = JSONArray()
                    for (j in 0 until arr.length()) {
                        val ip = arr.getString(j)
                        if (isCnIp(ip)) continue
                        val m = mapExt(ip, "geoip") ?: continue
                        if (m != ip) mapped++
                        out.put(m)
                    }
                    if (out.length() == 0) drop = true else r.put("ip", out)
                }
                r.optJSONArray("inboundTag")?.let { arr ->
                    val out = JSONArray()
                    for (j in 0 until arr.length()) arr.getString(j).let { if (it !in droppedDnsTags) out.put(it) }
                    if (out.length() == 0) drop = true else r.put("inboundTag", out)
                }
                if (drop) removed++ else kept.put(r)
            }
            root.getJSONObject("routing").put("rules", kept)
            if (removed > 0) changes.add("$removed قانون مسیریابی چینی حذف شد")
            if (mapped > 0) changes.add("$mapped فایل geo مخصوص v2rayNG به geoip/geosite استاندارد تبدیل شد")
        }

        // TLS allowInsecure
        root.optJSONArray("outbounds")?.let { obs ->
            for (i in 0 until obs.length()) {
                val ss = obs.getJSONObject(i).optJSONObject("streamSettings") ?: continue
                for (key in listOf("tlsSettings", "realitySettings")) {
                    if (ss.optJSONObject(key)?.remove("allowInsecure") != null) changes.add("allowInsecure حذف شد")
                }
            }
        }

        if (changes.isEmpty()) changes.add("چیزی برای تغییر نبود؛ کانفیگ همین‌طور روی iOS قابل اجراست")
        return Result(root.toString(2).replace("\\/", "/"), changes.distinct())
    }
}
