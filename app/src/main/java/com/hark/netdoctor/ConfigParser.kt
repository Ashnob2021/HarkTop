package com.hark.netdoctor

import android.util.Base64
import org.json.JSONObject
import java.net.URLDecoder

/** A proxy link parsed into the fields the diagnoser and the Xray builder need. */
data class ProxyConfig(
    val protocol: String,          // vless | vmess | trojan
    val id: String,                // uuid or trojan password
    val host: String,
    val port: Int,
    val remark: String,
    val params: Map<String, String>
) {
    val network: String get() = (params["type"] ?: params["net"] ?: "tcp").lowercase()
    val security: String get() = (params["security"] ?: params["tls"] ?: "none").lowercase().ifEmpty { "none" }
    /** The SNI the client sends in its TLS ClientHello. */
    val sni: String
        get() = params["sni"]?.takeIf { it.isNotBlank() }
            ?: params["host"]?.split(",")?.firstOrNull()?.takeIf { it.isNotBlank() }
            ?: host
    val usesTls: Boolean get() = security == "tls" || security == "reality"
}

object ConfigParser {

    fun parse(raw: String): ProxyConfig {
        val link = raw.trim()
        return when {
            link.startsWith("vless://", true) -> parseUri(link, "vless")
            link.startsWith("trojan://", true) -> parseUri(link, "trojan")
            link.startsWith("vmess://", true) -> parseVmess(link)
            else -> throw IllegalArgumentException("فقط لینک‌های vless://، vmess:// و trojan:// پشتیبانی می‌شوند")
        }
    }

    private fun dec(s: String): String = try {
        URLDecoder.decode(s.replace("+", "%2B"), "UTF-8")
    } catch (e: Exception) { s }

    private fun parseUri(link: String, proto: String): ProxyConfig {
        val rest = link.substringAfter("://")
        val hashIdx = rest.indexOf('#')
        val remark = if (hashIdx >= 0) dec(rest.substring(hashIdx + 1)) else "config"
        val main = if (hashIdx >= 0) rest.substring(0, hashIdx) else rest
        val qIdx = main.indexOf('?')
        val authority = if (qIdx >= 0) main.substring(0, qIdx) else main
        val query = if (qIdx >= 0) main.substring(qIdx + 1) else ""
        val at = authority.lastIndexOf('@')
        require(at > 0) { "UUID یا آدرس سرور پیدا نشد" }
        val id = dec(authority.substring(0, at))
        val hostPort = authority.substring(at + 1).trimEnd('/')
        val host: String
        val port: Int
        if (hostPort.startsWith("[")) {
            host = hostPort.substring(1, hostPort.indexOf(']'))
            port = hostPort.substringAfterLast("]:").toIntOrNull() ?: 443
        } else {
            val c = hostPort.lastIndexOf(':')
            require(c > 0) { "پورت پیدا نشد" }
            host = hostPort.substring(0, c)
            port = hostPort.substring(c + 1).toIntOrNull() ?: throw IllegalArgumentException("پورت نامعتبر است")
        }
        val params = mutableMapOf<String, String>()
        query.split("&").filter { it.isNotEmpty() }.forEach { kv ->
            val e = kv.indexOf('=')
            if (e >= 0) params[kv.substring(0, e)] = dec(kv.substring(e + 1)) else params[kv] = ""
        }
        if (proto == "trojan" && params["security"].isNullOrEmpty()) params["security"] = "tls"
        return ProxyConfig(proto, id, host, port, remark, params)
    }

    private fun parseVmess(link: String): ProxyConfig {
        var b64 = link.substringAfter("://").trim()
        b64 = b64.replace('-', '+').replace('_', '/')
        while (b64.length % 4 != 0) b64 += "="
        val json = JSONObject(String(Base64.decode(b64, Base64.DEFAULT), Charsets.UTF_8))
        val params = mutableMapOf<String, String>()
        params["type"] = json.optString("net", "tcp")
        params["security"] = json.optString("tls", "none").ifEmpty { "none" }
        json.optString("sni").takeIf { it.isNotEmpty() }?.let { params["sni"] = it }
        json.optString("host").takeIf { it.isNotEmpty() }?.let { params["host"] = it }
        json.optString("path").takeIf { it.isNotEmpty() }?.let { params["path"] = it }
        json.optString("alpn").takeIf { it.isNotEmpty() }?.let { params["alpn"] = it }
        json.optString("fp").takeIf { it.isNotEmpty() }?.let { params["fp"] = it }
        json.optString("type").takeIf { it.isNotEmpty() && it != "none" }?.let { params["headerType"] = it }
        params["aid"] = json.optString("aid", "0")
        params["scy"] = json.optString("scy", "auto")
        return ProxyConfig(
            "vmess", json.getString("id"), json.getString("add"),
            json.optString("port", "443").toIntOrNull() ?: 443,
            json.optString("ps", "config"), params
        )
    }

    fun isIp(h: String): Boolean =
        Regex("^\\d{1,3}(\\.\\d{1,3}){3}$").matches(h) || h.contains(':')
}
