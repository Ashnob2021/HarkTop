package com.hark.dan

import android.content.Context
import com.hark.dan.core.CoreOptions
import com.hark.dan.core.Mode
import com.hark.dan.core.Nat64
import com.hark.dan.core.Noize
import com.hark.dan.core.ScanMode

/** The last settings the user connected with. Nothing secret is stored here. */
object Prefs {
    private const val FILE = "dan"

    fun load(ctx: Context): CoreOptions {
        val p = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)
        return CoreOptions(
            mode = Mode.of(p.getString("mode", null)),
            h2Fragment = p.getBoolean("h2Fragment", false),
            nat64 = Nat64.of(p.getString("nat64", null)),
            scan = ScanMode.of(p.getString("scan", null)),
            handshakeViaDe = p.getBoolean("handshakeViaDe", false),
            masqueSni = p.getString("masqueSni", "") ?: "",
            noize = Noize.of(p.getString("noize", null)),
            quickReconnect = p.getBoolean("quickReconnect", true),
            extraFlags = p.getString("extraFlags", "") ?: "",
        )
    }

    fun save(ctx: Context, o: CoreOptions) {
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit()
            .putString("mode", o.mode.key)
            .putBoolean("h2Fragment", o.h2Fragment)
            .putString("nat64", o.nat64.name)
            .putString("scan", o.scan.name)
            .putBoolean("handshakeViaDe", o.handshakeViaDe)
            .putString("masqueSni", o.masqueSni)
            .putString("noize", o.noize.name)
            .putBoolean("quickReconnect", o.quickReconnect)
            .putString("extraFlags", o.extraFlags)
            .apply()
    }
}
