package com.hark.resolver

import android.content.Context
import com.hark.resolver.core.DnsScanResult
import com.hark.resolver.core.E2eError
import com.hark.resolver.core.E2ePhase
import com.hark.resolver.core.E2eResult
import com.hark.resolver.core.ResolverResult
import org.json.JSONArray
import org.json.JSONObject

/** Settings and the tested resolvers, kept in the app's private SharedPreferences. */
class Store(context: Context) {
    private val prefs = context.getSharedPreferences("resolver", Context.MODE_PRIVATE)

    var zone: String
        get() = prefs.getString("zone", "") ?: ""
        set(v) = prefs.edit().putString("zone", v).apply()

    var rate: Int
        get() = prefs.getInt("rate", 300)
        set(v) = prefs.edit().putInt("rate", v).apply()

    var manual: String
        get() = prefs.getString("manual", "") ?: ""
        set(v) = prefs.edit().putString("manual", v).apply()

    var rangeId: String
        get() = prefs.getString("range", "") ?: ""
        set(v) = prefs.edit().putString("range", v).apply()

    var useNetwork: Boolean
        get() = prefs.getBoolean("use_net", true)
        set(v) = prefs.edit().putBoolean("use_net", v).apply()

    // Tunnel details for the end-to-end test. Private to this app, never logged,
    // and excluded from backups (allowBackup=false in the manifest).
    var publicKey: String
        get() = prefs.getString("pubkey", "") ?: ""
        set(v) = prefs.edit().putString("pubkey", v).apply()

    var noizdns: Boolean
        get() = prefs.getBoolean("noiz", false)
        set(v) = prefs.edit().putBoolean("noiz", v).apply()

    var socksUser: String
        get() = prefs.getString("socks_user", "") ?: ""
        set(v) = prefs.edit().putString("socks_user", v).apply()

    var socksPass: String
        get() = prefs.getString("socks_pass", "") ?: ""
        set(v) = prefs.edit().putString("socks_pass", v).apply()

    var fullMode: Boolean
        get() = prefs.getBoolean("full", false)
        set(v) = prefs.edit().putBoolean("full", v).apply()

    fun loadResults(): List<ResolverResult> {
        val arr = try { JSONArray(prefs.getString("results2", "[]")) } catch (_: Exception) { JSONArray() }
        val out = ArrayList<ResolverResult>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val ip = o.getString("ip")
            val d = o.optJSONObject("dns")?.let { j ->
                DnsScanResult(ip, j.optLong("ms"), j.optBoolean("ns"), j.optBoolean("txt"), j.optBoolean("rnd"),
                    j.optBoolean("dpi"), j.optInt("edns"), j.optBoolean("nxd"))
            }
            val e = o.optJSONObject("e2e")?.let { r ->
                E2eResult(
                    success = r.getBoolean("ok"),
                    phase = runCatching { E2ePhase.valueOf(r.getString("ph")) }.getOrDefault(E2ePhase.TUNNEL_SETUP),
                    error = r.optString("err").takeIf { it.isNotEmpty() }?.let { runCatching { E2eError.valueOf(it) }.getOrNull() },
                    handshakeMs = r.optLong("hs"),
                    httpMs = r.optLong("http"),
                    httpStatus = r.optInt("st"),
                    totalMs = r.optLong("tot"),
                    full = r.optBoolean("full"),
                )
            }
            out.add(ResolverResult(ip, d, e, o.optLong("at")))
        }
        return out
    }

    fun saveResults(list: Collection<ResolverResult>) {
        val arr = JSONArray()
        for (v in list) arr.put(JSONObject().apply {
            put("ip", v.ip); put("at", v.testedAt)
            v.dns?.let { d -> put("dns", JSONObject().apply {
                put("ms", d.responseMs); put("ns", d.ns); put("txt", d.txt); put("rnd", d.randomSub)
                put("dpi", d.realism); put("edns", d.ednsMax); put("nxd", d.nxdomain)
            }) }
            v.e2e?.let { r -> put("e2e", JSONObject().apply {
                put("ok", r.success); put("ph", r.phase.name); put("err", r.error?.name ?: "")
                put("hs", r.handshakeMs); put("http", r.httpMs); put("st", r.httpStatus)
                put("tot", r.totalMs); put("full", r.full)
            }) }
        })
        prefs.edit().putString("results2", arr.toString()).remove("results").remove("e2e").apply()
    }
}
