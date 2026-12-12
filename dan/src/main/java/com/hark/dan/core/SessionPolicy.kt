package com.hark.dan.core

/** The kill switch's restart rules and the exit check, kept apart from Android so they can be tested. */
object SessionPolicy {
    /** Core restarts in a row (without a connection that lasted) before DAN stops trying and keeps blocking. */
    const val MAX_RESTARTS = 6

    /** A connection that stayed verified this long resets the restart count. */
    const val STABLE_MS = 120_000L

    private val BACKOFF_S = intArrayOf(2, 4, 8, 15, 30, 60)

    /** Wait before restart number [restart] (1-based). */
    fun backoffMs(restart: Int): Long = BACKOFF_S[(restart - 1).coerceIn(0, BACKOFF_S.size - 1)] * 1000L

    /**
     * The exit is accepted only when the trace says warp=on or warp=plus, unless
     * the session cannot have a WARP exit (psiphon-only, Zero Trust, tor-only).
     * A gateway that is not Cloudflare's can still carry traffic, but its exit
     * reads warp=off, which is what this refuses.
     */
    fun exitAccepted(t: TraceInfo, o: CoreOptions): Boolean = t.warpOn || CommandBuilder.exitMayBeNonWarp(o)
}
