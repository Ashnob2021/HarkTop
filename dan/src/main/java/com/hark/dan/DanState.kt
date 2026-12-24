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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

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

/** One consistent reading of the session, for the screen (a [StateFlow] value). */
data class Status(
    val phase: Phase = Phase.IDLE,
    val detail: String = "",
    val exit: TraceInfo? = null,
    /** elapsedRealtime() when the phase became CONNECTED, 0 otherwise. */
    val connectedAt: Long = 0L,
)

/** Process-wide state shared by the VPN service, the screen and the Quick Settings tile. */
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

    /** This session's SOCKS5 listener (`host` to `port`) while CONNECTED, for the ping check; null otherwise. */
    @Volatile var proxy: Pair<String, Int>? = null; private set
    fun setProxy(host: String, port: Int) { proxy = host to port }

    /** Grows on every entry into CONNECTED, so a result measured on an older session can be told apart. */
    @Volatile var sessionSeq: Long = 0L; private set

    /** The gateway (`ip:port`) the core last said it uses, for "save current gateway". */
    @Volatile var lastEdge: String? = null; private set

    /** Total lines ever logged since clear; lets the screen append only new lines. */
    @Volatile var totalLogged: Long = 0L; private set

    private val _status = MutableStateFlow(Status())
    /** The session as one value: phase, detail, exit and when it connected. */
    val status: StateFlow<Status> = _status.asStateFlow()

    private val _logRevision = MutableStateFlow(0L)
    /** Grows with every line logged (and on clear); the log screen re-reads [snapshot] when it changes. */
    val logRevision: StateFlow<Long> = _logRevision.asStateFlow()

    /** True while the app's screen is visible; the service then reads data usage every second instead of every 30 s. */
    @Volatile var screenWatching: Boolean = false
        set(v) {
            field = v
            if (v) synchronized(usageWake) { usageWake.notifyAll() }
        }

    /** Woken when the screen becomes visible, so the usage reader switches to its fast pace at once. */
    val usageWake = Object()

    /** One-time in-process token set only by our Quick Settings tile before it opens the
     *  app to connect. An external app sending the CONNECT action cannot set it, so the
     *  exported activity never auto-connects (or disconnects) on a stranger's intent. */
    @Volatile private var tileConnectAt: Long = 0L
    fun armTileConnect() { tileConnectAt = SystemClock.elapsedRealtime() }
    fun consumeTileConnect(): Boolean {
        val at = tileConnectAt; tileConnectAt = 0L
        return at != 0L && SystemClock.elapsedRealtime() - at < 30_000L
    }

    /** Called on every phase change (main thread), e.g. to refresh the Quick Settings tile. */
    @Volatile var onPhaseChanged: ((Phase) -> Unit)? = null

    @Synchronized
    fun set(p: Phase, d: String = "", e: TraceInfo? = null) {
        val changed = p != phase
        if (p != Phase.CONNECTED) { proxy = null; connectedAt = 0L }
        else if (phase != Phase.CONNECTED || connectedAt == 0L) {
            connectedAt = SystemClock.elapsedRealtime(); sessionSeq++
        }
        phase = p; detail = d; exit = e
        _status.value = Status(p, d, e, connectedAt)
        main.post {
            listeners.forEach { it.onState(p, d, e) }
            if (changed) onPhaseChanged?.invoke(p)
        }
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
            _logRevision.value = _logRevision.value + 1
        }
        main.post { listeners.forEach { it.onLog(line) } }
    }

    fun snapshot(): List<String> = synchronized(lines) { lines.toList() }

    fun clearLog() {
        synchronized(lines) { lines.clear(); totalLogged = 0L; _logRevision.value = _logRevision.value + 1 }
        main.post { listeners.forEach { it.onLogCleared() } }
    }

    fun add(l: Listener) { listeners.add(l) }
    fun remove(l: Listener) { listeners.remove(l) }
}
