package com.hark.dan

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.hark.dan.core.LogPatterns
import com.hark.dan.core.TraceInfo
import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Date
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList

/**
 * IDLE/FAILED: no VPN, nothing blocked. STARTING/CONNECTED/RECONNECTING/BLOCKED:
 * the TUN is up, so apps never reach the network outside the tunnel; only
 * CONNECTED has a verified exit. BLOCKED means DAN gave up restarting the core and
 * keeps everything blocked until the user taps Disconnect.
 */
enum class Phase {
    IDLE, STARTING, CONNECTED, RECONNECTING, BLOCKED, STOPPING, FAILED;

    val isIdle: Boolean get() = this == IDLE || this == FAILED
    val holdsTun: Boolean get() = this == STARTING || this == CONNECTED || this == RECONNECTING || this == BLOCKED
}

/** Process-wide state shared by the VPN service and the screen. */
object DanState {
    interface Listener {
        fun onState(phase: Phase, detail: String, exit: TraceInfo?)
        fun onLog(line: String)
        fun onLogCleared()
    }

    private val main = Handler(Looper.getMainLooper())
    private val listeners = CopyOnWriteArrayList<Listener>()
    private val lines = ArrayDeque<String>()
    private const val MAX_LINES = 800
    private val clock = SimpleDateFormat("HH:mm:ss", Locale.US)
    private val ansi = Regex("\u001B\\[[0-9;?]*[ -/]*[@-~]")

    @Volatile var phase: Phase = Phase.IDLE; private set
    @Volatile var detail: String = ""; private set
    @Volatile var exit: TraceInfo? = null; private set

    /** elapsedRealtime() when the phase last became CONNECTED, 0 otherwise. Display only (the screen's timer). */
    @Volatile var connectedAt: Long = 0L; private set

    /** The gateway (`ip:port`) the core last said it uses, for "save current gateway". */
    @Volatile var lastEdge: String? = null; private set

    /** Total lines ever logged since clear; lets the screen append only new lines. */
    @Volatile var totalLogged: Long = 0L; private set

    fun set(p: Phase, d: String = "", e: TraceInfo? = null) {
        if (p != Phase.CONNECTED) connectedAt = 0L
        else if (phase != Phase.CONNECTED || connectedAt == 0L) connectedAt = SystemClock.elapsedRealtime()
        phase = p; detail = d; exit = e
        main.post { listeners.forEach { it.onState(p, d, e) } }
    }

    /** A line from the core (ANSI colour codes stripped) or from DAN itself. */
    fun log(raw: String, fromDan: Boolean = false) {
        val clean = raw.replace(ansi, "").trimEnd()
        if (clean.isEmpty()) return
        if (!fromDan) LogPatterns.edge(clean)?.let { lastEdge = it }
        val line = if (fromDan) "${synchronized(clock) { clock.format(Date()) }} [DAN] $clean" else clean
        synchronized(lines) {
            lines.addLast(line)
            while (lines.size > MAX_LINES) lines.removeFirst()
            totalLogged++
        }
        main.post { listeners.forEach { it.onLog(line) } }
    }

    fun snapshot(): List<String> = synchronized(lines) { lines.toList() }

    fun clearLog() {
        synchronized(lines) { lines.clear(); totalLogged = 0L }
        main.post { listeners.forEach { it.onLogCleared() } }
    }

    fun add(l: Listener) { listeners.add(l) }
    fun remove(l: Listener) { listeners.remove(l) }
}
