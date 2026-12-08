package com.hark.resolver

import android.content.Context
import android.content.SharedPreferences
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKeys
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

    /**
     * Tunnel details (domain, public key, SOCKS credentials, link options) live
     * in EncryptedSharedPreferences, keyed by the Android Keystore; never in
     * the plain prefs, never logged, never backed up (allowBackup=false).
     * If the Keystore is unusable, a separate private prefs file is used.
     */
    private val secure: SharedPreferences = openSecure(context)

    private fun str(k: String) = secure.getString(k, "") ?: ""
    private fun put(k: String, v: String) = secure.edit().putString(k, v).apply()

    var zone: String
        get() = str("zone")
        set(v) = put("zone", v)

    var publicKey: String
        get() = str("pubkey")
        set(v) = put("pubkey", v)

    var noizdns: Boolean
        get() = secure.getBoolean("noiz", false)
        set(v) = secure.edit().putBoolean("noiz", v).apply()

    var socksUser: String
        get() = str("socks_user")
        set(v) = put("socks_user", v)

    var socksPass: String
        get() = str("socks_pass")
        set(v) = put("socks_pass", v)

    /** Options only a slipnet:// link sets. */
    var linkName: String
        get() = str("link_name")
        set(v) = put("link_name", v)

    var ssh: Boolean
        get() = secure.getBoolean("ssh", false)
        set(v) = secure.edit().putBoolean("ssh", v).apply()

    var payloadSize: Int
        get() = secure.getInt("payload", 0)
        set(v) = secure.edit().putInt("payload", v).apply()

    var authoritative: Boolean
        get() = secure.getBoolean("authoritative", false)
        set(v) = secure.edit().putBoolean("authoritative", v).apply()

    var tcp: Boolean
        get() = secure.getBoolean("tcp", false)
        set(v) = secure.edit().putBoolean("tcp", v).apply()

    fun forgetTunnel() = secure.edit().clear().apply()

    init {
        // Move values an earlier version kept in the plain prefs.
        val old = listOf("zone", "pubkey", "socks_user", "socks_pass")
        if (old.any { prefs.contains(it) } || prefs.contains("noiz")) {
            val e = secure.edit()
            for (k in old) prefs.getString(k, null)?.let { if (!secure.contains(k)) e.putString(k, it) }
            if (prefs.contains("noiz") && !secure.contains("noiz")) e.putBoolean("noiz", prefs.getBoolean("noiz", false))
            e.apply()
            prefs.edit().apply { old.forEach { remove(it) }; remove("noiz") }.apply()
        }
    }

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

    companion object {
        private const val SECURE_FILE = "tunnel_secure"

        private fun create(context: Context): SharedPreferences = EncryptedSharedPreferences.create(
            SECURE_FILE,
            MasterKeys.getOrCreate(MasterKeys.AES256_GCM_SPEC),
            context,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )

        private fun openSecure(context: Context): SharedPreferences = try {
            create(context)
        } catch (_: Exception) {
            // A file whose key is gone (e.g. restored onto another device) cannot be read: start over.
            try {
                context.deleteSharedPreferences(SECURE_FILE)
                create(context)
            } catch (_: Exception) {
                context.getSharedPreferences("tunnel_private", Context.MODE_PRIVATE)
            }
        }
    }
}
