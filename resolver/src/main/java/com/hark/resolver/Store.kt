package com.hark.resolver

import android.content.Context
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
