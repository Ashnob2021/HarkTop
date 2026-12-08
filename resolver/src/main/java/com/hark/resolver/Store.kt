package com.hark.resolver

import android.content.Context
import com.hark.resolver.core.E2eError
import com.hark.resolver.core.E2ePhase
import com.hark.resolver.core.E2eResult
import com.hark.resolver.core.Scanner
import com.hark.resolver.core.TunnelProbe
import org.json.JSONArray
import org.json.JSONObject

/** Settings and the verified resolvers, kept in SharedPreferences. */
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

    fun loadE2e(): Map<String, E2eResult> {
        val o = try { JSONObject(prefs.getString("e2e", "{}") ?: "{}") } catch (_: Exception) { JSONObject() }
        val out = HashMap<String, E2eResult>()
        for (ip in o.keys()) {
            val r = o.getJSONObject(ip)
            out[ip] = E2eResult(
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
        return out
    }

    fun saveE2e(map: Map<String, E2eResult>) {
        val o = JSONObject()
        for ((ip, r) in map) o.put(ip, JSONObject().apply {
            put("ok", r.success); put("ph", r.phase.name); put("err", r.error?.name ?: "")
            put("hs", r.handshakeMs); put("http", r.httpMs); put("st", r.httpStatus)
            put("tot", r.totalMs); put("full", r.full)
        })
        prefs.edit().putString("e2e", o.toString()).apply()
    }

    fun loadResults(): List<Scanner.Verified> {
        val arr = try { JSONArray(prefs.getString("results", "[]")) } catch (_: Exception) { JSONArray() }
        return List(arr.length()) { i ->
            val o = arr.getJSONObject(i)
            Scanner.Verified(
                ip = o.getString("ip"),
                verdict = Scanner.Verdict.valueOf(o.getString("verdict")),
                rounds = o.getInt("rounds"),
                replies = o.getInt("replies"),
                echoes = o.getInt("echoes"),
                medianMs = o.getLong("median"),
                worstMs = o.getLong("worst"),
                burstSent = o.getInt("bs"),
                burstReplies = o.getInt("br"),
                ednsSize = o.getInt("edns"),
                lastFailure = o.optString("fail").takeIf { it.isNotEmpty() }?.let { runCatching { TunnelProbe.Outcome.valueOf(it) }.getOrNull() },
                testedAt = o.getLong("at"),
            )
        }
    }

    fun saveResults(list: Collection<Scanner.Verified>) {
        val arr = JSONArray()
        for (v in list) arr.put(JSONObject().apply {
            put("ip", v.ip); put("verdict", v.verdict.name); put("rounds", v.rounds)
            put("replies", v.replies); put("echoes", v.echoes); put("median", v.medianMs)
            put("worst", v.worstMs); put("bs", v.burstSent); put("br", v.burstReplies)
            put("edns", v.ednsSize); put("fail", v.lastFailure?.name ?: ""); put("at", v.testedAt)
        })
        prefs.edit().putString("results", arr.toString()).apply()
    }
}
