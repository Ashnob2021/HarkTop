package com.hark.dan

import android.content.Context
import android.net.TrafficStats
import android.os.Process

/**
 * Data used by DAN itself (core + psiphon + hev share DAN's uid, so the uid
 * counters are the tunnel's egress/ingress, overhead included), accumulated
 * since the user last reset it. TrafficStats counters restart at reboot;
 * accumulation survives that by treating a smaller raw value as a fresh start.
 */
object Usage {
    data class Totals(val rx: Long, val tx: Long) {
        val total: Long get() = rx + tx
    }

    /** Bytes added since [last] was read; a counter that went backwards restarted. */
    fun delta(raw: Long, last: Long): Long = when {
        raw < 0 -> 0
        last < 0 -> 0
        raw >= last -> raw - last
        else -> raw
    }

    fun read(ctx: Context): Totals {
        val p = ctx.getSharedPreferences("dan", Context.MODE_PRIVATE)
        val uid = Process.myUid()
        val rawRx = TrafficStats.getUidRxBytes(uid)
        val rawTx = TrafficStats.getUidTxBytes(uid)
        var accRx = p.getLong("usageAccRx", 0)
        var accTx = p.getLong("usageAccTx", 0)
        val lastRx = p.getLong("usageLastRx", -1)
        val lastTx = p.getLong("usageLastTx", -1)
        accRx += delta(rawRx, lastRx)
        accTx += delta(rawTx, lastTx)
        p.edit()
            .putLong("usageAccRx", accRx)
            .putLong("usageAccTx", accTx)
            .putLong("usageLastRx", if (rawRx >= 0) rawRx else lastRx)
            .putLong("usageLastTx", if (rawTx >= 0) rawTx else lastTx)
            .apply()
        return Totals(accRx, accTx)
    }

    fun reset(ctx: Context) {
        val uid = Process.myUid()
        ctx.getSharedPreferences("dan", Context.MODE_PRIVATE).edit()
            .putLong("usageAccRx", 0)
            .putLong("usageAccTx", 0)
            .putLong("usageLastRx", TrafficStats.getUidRxBytes(uid))
            .putLong("usageLastTx", TrafficStats.getUidTxBytes(uid))
            .apply()
    }
}
