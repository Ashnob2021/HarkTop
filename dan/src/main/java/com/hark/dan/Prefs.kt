package com.hark.dan

import android.content.Context
import android.content.SharedPreferences
import com.hark.dan.core.CoreOptions
import com.hark.dan.core.ExitLoc
import com.hark.dan.core.HandshakeVia
import com.hark.dan.core.Mode
import com.hark.dan.core.Nat64
import com.hark.dan.core.Noize
import com.hark.dan.core.Opener
import com.hark.dan.core.PsiphonMode
import com.hark.dan.core.Routing
import com.hark.dan.core.ScanMode

/**
 * The last settings the user connected with. Plain values here are not secret;
 * the two fields that can hold credentials (extra flags, which may carry
 * --access-secret/--access-token/--upstream user:pass/--team/--access-email, and
 * the custom handshake helper URL) are stored only sealed by [SecretBox], or not
 * at all when the Keystore is unusable.
 */
object Prefs {
    private const val FILE = "dan"
    private const val EXTRA_SEALED = "extraFlags.sealed"
    private const val HELPER_SEALED = "handshakeUrl.sealed"

    private fun SharedPreferences.sealed(key: String): String =
        getString(key, null)?.let { SecretBox.open(it) } ?: ""

    fun load(ctx: Context): CoreOptions {
        val p = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        migratePlainExtra(p)
        val via = when {
            p.contains("handshakeVia") -> HandshakeVia.of(p.getString("handshakeVia", null))
            p.contains("handshakeViaDe") -> if (p.getBoolean("handshakeViaDe", false)) HandshakeVia.DE else HandshakeVia.OFF
            else -> HandshakeVia.DE
        }
        return CoreOptions(
            mode = Mode.of(p.getString("mode", null)),
            h2Fragment = p.getBoolean("h2Fragment", false),
            nat64 = Nat64.of(p.getString("nat64", null)),
            scan = ScanMode.of(p.getString("scan", null)),
            handshakeVia = via,
            handshakeUrl = p.sealed(HELPER_SEALED),
            masqueSni = p.getString("masqueSni", "") ?: "",
            noize = Noize.of(p.getString("noize", null)),
            quickReconnect = p.getBoolean("quickReconnect", true),
            tlsVerify = p.getBoolean("tlsVerify", true),
            exitLoc = ExitLoc.of(p.getString("exitLoc", null)),
            exitLocCustom = p.getString("exitLocCustom", "") ?: "",
            psiphon = PsiphonMode.of(p.getString("psiphon", null)),
            psiphonCdn = p.getBoolean("psiphonCdn", false),
            decoyUpstream = p.getBoolean("decoyUpstream", false),
            opener = Opener.of(p.getString("opener", null)),
            peer = p.getString("peer", "") ?: "",
            startupSecs = p.getString("startupSecs", "") ?: "",
            validateSecs = p.getString("validateSecs", "") ?: "",
            ech = p.getBoolean("ech", false),
            routing = Routing(
                directIrDomains = p.getBoolean("rtIrDomains", false),
                directIrSites = p.getBoolean("rtIrSites", false),
                directIrIps = p.getBoolean("rtIrIps", false),
                directLan = p.getBoolean("rtLan", false),
                customDirect = p.getString("rtDirect", "") ?: "",
                customBlock = p.getString("rtBlock", "") ?: "",
            ),
            psiphonRegion = p.getString("psiphonRegion", "DE") ?: "DE",
            wiwOuter = p.getString("wiwOuter", "") ?: "",
            wiwInner = p.getString("wiwInner", "") ?: "",
            decoyDialMode = p.getString("decoyDialMode", "Decoy222.auto.aparat.com") ?: "Decoy222.auto.aparat.com",
            extraFlags = p.sealed(EXTRA_SEALED),
        )
    }

    fun save(ctx: Context, o: CoreOptions) {
        val e = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .putString("mode", o.mode.key)
            .putBoolean("h2Fragment", o.h2Fragment)
            .putString("nat64", o.nat64.name)
            .putString("scan", o.scan.name)
            .putString("handshakeVia", o.handshakeVia.name)
            .remove("handshakeViaDe")
            .putString("masqueSni", o.masqueSni)
            .putString("noize", o.noize.name)
            .putBoolean("quickReconnect", o.quickReconnect)
            .putBoolean("tlsVerify", o.tlsVerify)
            .putString("exitLoc", o.exitLoc.name)
            .putString("exitLocCustom", o.exitLocCustom)
            .putString("psiphon", o.psiphon.name)
            .putString("decoyDialMode", o.decoyDialMode)
            .putString("psiphonRegion", o.psiphonRegion)
            .putString("wiwOuter", o.wiwOuter)
            .putString("wiwInner", o.wiwInner)
            .putBoolean("psiphonCdn", o.psiphonCdn)
            .putBoolean("decoyUpstream", o.decoyUpstream)
            .putString("opener", o.opener.name)
            .putString("peer", o.peer)
            .putString("startupSecs", o.startupSecs)
            .putString("validateSecs", o.validateSecs)
            .putBoolean("ech", o.ech)
            .putBoolean("rtIrDomains", o.routing.directIrDomains)
            .putBoolean("rtIrSites", o.routing.directIrSites)
            .putBoolean("rtIrIps", o.routing.directIrIps)
            .putBoolean("rtLan", o.routing.directLan)
            .putString("rtDirect", o.routing.customDirect)
            .putString("rtBlock", o.routing.customBlock)
            .remove("extraFlags")
        putSealed(e, EXTRA_SEALED, o.extraFlags)
        putSealed(e, HELPER_SEALED, o.handshakeUrl)
        e.apply()
    }

    /** Only the gateway pin, for the "save current gateway" button while settings are locked. */
    fun savePeer(ctx: Context, peer: String) {
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putString("peer", peer).apply()
    }

    private fun putSealed(e: SharedPreferences.Editor, key: String, value: String) {
        if (value.isEmpty()) { e.remove(key); return }
        val blob = SecretBox.seal(value)
        if (blob != null) e.putString(key, blob) else e.remove(key) // never fall back to plain text
    }

    /** Builds before 2 kept the extra-flags field in plain text: seal it once and drop the plain copy. */
    private fun migratePlainExtra(p: SharedPreferences) {
        val plain = p.getString("extraFlags", null) ?: return
        val e = p.edit().remove("extraFlags")
        if (plain.isNotEmpty() && !p.contains(EXTRA_SEALED)) putSealed(e, EXTRA_SEALED, plain)
        e.commit()
    }
}
