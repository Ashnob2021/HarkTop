package com.hark.dan.core

import java.util.Locale

/** How the round trip through the tunnel is shown: the number and its colour band. */
object Ping {
    enum class Quality { GOOD, FAIR, POOR }

    const val GOOD_BELOW_MS = 300L
    const val FAIR_BELOW_MS = 800L

    fun quality(ms: Long): Quality = when {
        ms < GOOD_BELOW_MS -> Quality.GOOD
        ms < FAIR_BELOW_MS -> Quality.FAIR
        else -> Quality.POOR
    }

    /** Bars lit out of four. */
    fun bars(ms: Long): Int = when {
        ms < 150 -> 4
        ms < GOOD_BELOW_MS -> 3
        ms < FAIR_BELOW_MS -> 2
        else -> 1
    }

    /** Milliseconds left until [deadlineNanos] at [nowNanos]; never negative. */
    fun remainingMs(deadlineNanos: Long, nowNanos: Long): Long =
        ((deadlineNanos - nowNanos) / 1_000_000).coerceAtLeast(0)

    /** A ping result counts only for the session it was measured on. */
    fun isCurrent(capturedSeq: Long, currentSeq: Long, connected: Boolean): Boolean =
        connected && capturedSeq == currentSeq

    /** "84 ms" below a second, "1.4 s" from there. */
    fun label(ms: Long): String =
        if (ms < 1000) "$ms ms" else String.format(Locale.ROOT, "%.1f s", ms / 1000.0)
}
