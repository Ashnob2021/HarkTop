package com.hark.dan

import android.app.usage.NetworkStats
import android.app.usage.NetworkStatsManager
import android.content.Context
import android.net.ConnectivityManager
import android.os.Process

/**
 * Data used by DAN itself since the user last reset it, read from the same
 * NetworkStats source Android Settings uses (Wi-Fi + mobile, own uid only,
 * no permission needed). TrafficStats uid counters were tried first and
 * overcounted badly: they also count the internal TUN and loopback hops
 * between hev and the core, so every byte was counted two or three times.
 * NetworkStats buckets lag a little, so the number can trail real usage by
 * a few minutes, but it is the real egress/ingress.
 */
object Usage {
    data class Totals(val rx: Long, val tx: Long) {
        val total: Long get() = rx + tx
    }

    /** Sum of (rx, tx) bucket pairs. */
    fun sumBuckets(buckets: List<Pair<Long, Long>>): Totals =
        Totals(buckets.sumOf { it.first }, buckets.sumOf { it.second })

    fun read(ctx: Context): Totals {
        val p = ctx.getSharedPreferences("dan", Context.MODE_PRIVATE)
        var since = p.getLong("usageResetAt", 0)
        if (since == 0L) {
            since = System.currentTimeMillis()
            p.edit().putLong("usageResetAt", since).apply()
            return Totals(0, 0)
        }
        val mgr = ctx.getSystemService(Context.NETWORK_STATS_SERVICE) as? NetworkStatsManager
            ?: return Totals(0, 0)
        val uid = Process.myUid()
        val now = System.currentTimeMillis()
        val buckets = mutableListOf<Pair<Long, Long>>()
        for (type in intArrayOf(ConnectivityManager.TYPE_WIFI, ConnectivityManager.TYPE_MOBILE)) {
            try {
                val stats: NetworkStats = mgr.queryDetailsForUid(type, null, since, now, uid)
                val bucket = NetworkStats.Bucket()
                while (stats.hasNextBucket()) {
                    stats.getNextBucket(bucket)
                    buckets.add(bucket.rxBytes to bucket.txBytes)
                }
                stats.close()
            } catch (e: Exception) {
                // No stats for this transport; the other one may still answer.
            }
        }
        return sumBuckets(buckets)
    }

    fun reset(ctx: Context) {
        ctx.getSharedPreferences("dan", Context.MODE_PRIVATE).edit()
            .putLong("usageResetAt", System.currentTimeMillis())
            .apply()
    }
}
