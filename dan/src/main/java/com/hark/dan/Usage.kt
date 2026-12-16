package com.hark.dan

import android.content.Context
import java.util.Locale

/**
 * Data used through the VPN, counted from hev-socks5-tunnel's own TUN counters
 * (TProxyGetStats), so every byte an app sends or receives through DAN is counted
 * exactly once. hev's counters start from zero on every TProxyStartService, so the
 * service feeds each reading here and only the growth since the last reading is
 * added to a total kept in SharedPreferences until the user resets it.
 *
 * This is app traffic. The operator also bills the tunnel's own overhead
 * (encryption, handshakes, retries), so its number is somewhat higher.
 */
object Usage {
    data class Totals(val rx: Long, val tx: Long) {
        val total: Long get() = rx + tx
    }

    private const val PREFS = "usage"
    private const val K_RX = "rx"
    private const val K_TX = "tx"

    private var loaded = false
    private var rx = 0L
    private var tx = 0L
    private var lastRx = 0L
    private var lastTx = 0L
    private var dirty = false

    private fun ensure(ctx: Context) {
        if (loaded) return
        val p = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        rx = p.getLong(K_RX, 0)
        tx = p.getLong(K_TX, 0)
        loaded = true
    }

    /** Growth of a counter since its last reading; a counter that went down was restarted. */
    fun delta(current: Long, last: Long): Long = when {
        current < 0 -> 0
        current >= last -> current - last
        else -> current
    }

    /** hev was (re)started: its counters begin again at zero. */
    @Synchronized
    fun onHevStarted() {
        lastRx = 0
        lastTx = 0
    }

    /**
     * One reading of TProxyGetStats: [tx packets, tx bytes, rx packets, rx bytes]. hev counts
     * from the proxy side: tx is what apps sent (upload), rx what came back (download);
     * confirmed on Ashkan's phone 2026-12-16.
     */
    @Synchronized
    fun sample(ctx: Context, stats: LongArray?) {
        if (stats == null || stats.size < 4) return
        ensure(ctx)
        val up = stats[1]
        val down = stats[3]
        val dDown = delta(down, lastRx)
        val dUp = delta(up, lastTx)
        lastRx = down.coerceAtLeast(0)
        lastTx = up.coerceAtLeast(0)
        if (dDown > 0 || dUp > 0) {
            rx += dDown
            tx += dUp
            dirty = true
        }
    }

    @Synchronized
    fun flush(ctx: Context) {
        if (!dirty) return
        ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putLong(K_RX, rx).putLong(K_TX, tx).apply()
        dirty = false
    }

    @Synchronized
    fun read(ctx: Context): Totals {
        ensure(ctx)
        return Totals(rx, tx)
    }

    /** Back to zero. The last hev reading stays the baseline, so nothing already counted comes back. */
    @Synchronized
    fun reset(ctx: Context) {
        ensure(ctx)
        rx = 0
        tx = 0
        dirty = true
        flush(ctx)
    }

    fun format(bytes: Long): String {
        val b = bytes.coerceAtLeast(0)
        return when {
            b < 1024 -> "$b B"
            b < 1024L * 1024 -> String.format(Locale.ROOT, "%.0f KB", b / 1024.0)
            b < 1024L * 1024 * 1024 -> String.format(Locale.ROOT, "%.1f MB", b / (1024.0 * 1024))
            else -> String.format(Locale.ROOT, "%.2f GB", b / (1024.0 * 1024 * 1024))
        }
    }
}
