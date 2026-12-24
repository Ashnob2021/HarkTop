package com.hark.dan.ui

import android.app.Application
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.os.Build
import android.os.PersistableBundle
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.hark.dan.DanState
import com.hark.dan.HopScanner
import com.hark.dan.Phase
import com.hark.dan.Prefs
import com.hark.dan.R
import com.hark.dan.SocksProbe
import com.hark.dan.Status
import com.hark.dan.Usage
import com.hark.dan.core.BuildResult
import com.hark.dan.core.CommandBuilder
import com.hark.dan.core.CoreOptions
import com.hark.dan.core.Mode
import com.hark.dan.core.Ping
import com.hark.dan.core.Redactor
import com.hark.dan.core.SessionEnv
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.sample
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What the screen must do next after the connect button was pressed. */
sealed interface ConnectStep {
    /** The session is running: ask the service to stop it. */
    data object Stop : ConnectStep
    /** Nothing to do (already stopping, or a hop scan is busy and was reported). */
    data object None : ConnectStep
    /** Settings are valid and saved: ask for notification/VPN consent, then start. */
    data object Start : ConnectStep
}

/** The ping pill on Home: nothing yet, a test running, its result, or no reply. */
sealed interface PingState {
    data object Idle : PingState
    data object Measuring : PingState
    data class Done(val ms: Long) : PingState
    data object Failed : PingState
}

sealed interface HopScan {
    data object Idle : HopScan
    data object Running : HopScan
}

/**
 * The screen's state holder. It owns the settings being edited (saved as they
 * change, sealed fields through [Prefs]), mirrors the service through [DanState],
 * and runs the WARP-in-WARP hop scan off the main thread so it survives rotation.
 */
@OptIn(FlowPreview::class)
class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val ctx get() = getApplication<Application>()

    val status: StateFlow<Status> = DanState.status

    private val _options = MutableStateFlow(Prefs.load(app))
    val options: StateFlow<CoreOptions> = _options.asStateFlow()

    /** The first problem the core would refuse, checked live as the user types; null when the settings are valid. */
    val problem: StateFlow<String?> = _options
        .map { validate(it) }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** A pending one-off note; held until the screen actually shows it, so a note
     *  raised before the first composition (tile cold start) is not lost. */
    data class UiMessage(val id: Long, val text: String)
    private val _message = MutableStateFlow<UiMessage?>(null)
    val message: StateFlow<UiMessage?> = _message.asStateFlow()
    private var messageSeq = 0L
    fun consumeMessage(id: Long) { if (_message.value?.id == id) _message.value = null }

    private val _hopScan = MutableStateFlow<HopScan>(HopScan.Idle)
    val hopScan: StateFlow<HopScan> = _hopScan.asStateFlow()
    private var hopJob: Job? = null

    private val _ping = MutableStateFlow<PingState>(PingState.Idle)
    val ping: StateFlow<PingState> = _ping.asStateFlow()
    private var pingJob: Job? = null
    private var pingSeq = -1L
    @Volatile private var pingSocket: java.net.Socket? = null

    /** Stops a running ping test for real: closing the socket unblocks its read. */
    private fun cancelPing() {
        try { pingSocket?.close() } catch (_: Exception) {}
        pingSocket = null
        pingJob?.cancel(); pingJob = null; pingSeq = -1L
    }

    /** Times one round trip through the tunnel. Runs only on a tap and once after each connect. */
    fun measurePing() {
        val proxy = DanState.proxy
        if (DanState.phase != Phase.CONNECTED || proxy == null) return
        val seq = DanState.sessionSeq
        if (pingJob?.isActive == true) {
            if (pingSeq == seq) return
            cancelPing() // a leftover from the previous session must not block this one
        }
        pingSeq = seq
        _ping.value = PingState.Measuring
        pingJob = viewModelScope.launch {
            val ms = withContext(Dispatchers.IO) {
                try {
                    SocksProbe.latency(proxy.first, proxy.second, onSocket = { pingSocket = it })
                } catch (_: Exception) { null }
            }
            // A result from an older session never lands on the new one.
            if (!Ping.isCurrent(seq, DanState.sessionSeq, DanState.phase == Phase.CONNECTED)) return@launch
            _ping.value = if (ms != null) PingState.Done(ms) else PingState.Failed
            DanState.log(if (ms != null) "ping through the tunnel: $ms ms" else "ping through the tunnel: no reply", fromDan = true)
        }
    }

    /** Data through the tunnel, re-read every second while someone collects it (the home screen). */
    val usage: StateFlow<Usage.Totals> = flow {
        while (true) {
            emit(Usage.read(ctx))
            delay(1000)
        }
    }.flowOn(Dispatchers.IO).stateIn(viewModelScope, SharingStarted.WhileSubscribed(2000), Usage.read(app))

    /** The log, re-read at most a few times a second however fast the core writes. */
    val log: StateFlow<List<String>> = DanState.logRevision
        .sample(250)
        .map { DanState.snapshot() }
        .flowOn(Dispatchers.Default)
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(2000), DanState.snapshot())

    // Every Prefs write goes through one lock with a generation, so a slow debounced
    // save can never land on top of the newer save made at connect time.
    private val saveLock = Object()
    @Volatile private var saveGeneration = 0L
    private fun saveNow(o: CoreOptions) {
        synchronized(saveLock) { saveGeneration++; Prefs.save(ctx, o) }
    }

    init {
        // One test right after each connect (or when the screen opens on a live session); cleared once it ends.
        viewModelScope.launch {
            status.map { it.connectedAt }.distinctUntilChanged().collect { at ->
                if (at != 0L) measurePing()
                else { cancelPing(); _ping.value = PingState.Idle }
            }
        }
        // Settings persist as they change (debounced, so the Keystore is not hit on every keystroke).
        viewModelScope.launch {
            _options.drop(1).distinctUntilChanged().debounce(400).onEach { o ->
                val gen = synchronized(saveLock) { saveGeneration }
                withContext(Dispatchers.IO) {
                    synchronized(saveLock) { if (gen == saveGeneration) Prefs.save(ctx, o) }
                }
            }.collect {}
        }
    }

    val locked: Boolean get() = !DanState.phase.isIdle

    fun update(change: (CoreOptions) -> CoreOptions) {
        if (locked) return
        _options.value = change(_options.value)
    }

    private fun validate(o: CoreOptions): String? {
        val r = CommandBuilder.build(o, SessionEnv("127.0.0.2", 40000, "dan.toml", ctx.applicationInfo.nativeLibraryDir))
        return (r as? BuildResult.Error)?.message
    }

    fun onConnectPressed(): ConnectStep = when (DanState.phase) {
        Phase.STARTING, Phase.CONNECTED, Phase.RECONNECTING, Phase.BLOCKED -> ConnectStep.Stop
        Phase.STOPPING -> ConnectStep.None
        Phase.IDLE, Phase.FAILED -> {
            val o = _options.value
            val err = validate(o)
            when {
                HopScanner.running -> { say(ctx.getString(R.string.scan_hops_running)); ConnectStep.None }
                err != null -> { say(err); ConnectStep.None }
                else -> {
                    // The service reads Prefs on start, so the latest edit must be on disk first.
                    saveNow(o)
                    ConnectStep.Start
                }
            }
        }
    }

    fun savePeer() {
        val edge = DanState.lastEdge
        if (edge == null) { say(ctx.getString(R.string.peer_none)); return }
        // Allowed while connected: it only pins the gateway for the next connect.
        _options.value = _options.value.copy(peer = edge)
        synchronized(saveLock) { saveGeneration++; Prefs.savePeer(ctx, edge) }
        say(ctx.getString(R.string.peer_saved, edge))
    }

    fun toggleHopScan() {
        if (_hopScan.value == HopScan.Running) { HopScanner.cancel(); return }
        if (!DanState.phase.isIdle) { say(ctx.getString(R.string.scan_hops_busy)); return }
        val o = _options.value.copy(mode = Mode.WIW)
        _hopScan.value = HopScan.Running
        hopJob = viewModelScope.launch {
            val r = withContext(Dispatchers.IO) { HopScanner.scan(ctx, o) }
            _hopScan.value = HopScan.Idle
            when (r) {
                is HopScanner.Result.Found -> {
                    _options.value = _options.value.copy(wiwOuter = r.outer, wiwInner = r.inner)
                    say(ctx.getString(R.string.scan_hops_found, r.outer, r.inner))
                }
                is HopScanner.Result.Failed -> say(ctx.getString(R.string.scan_hops_failed, r.why))
            }
        }
    }

    fun resetUsage() {
        viewModelScope.launch(Dispatchers.IO) { Usage.reset(ctx) }
    }

    fun clearLog() = DanState.clearLog()

    /** Copies the log with identifying data masked, flagged sensitive so the clipboard preview hides it. */
    fun copyLog() {
        val cm = ctx.getSystemService(ClipboardManager::class.java) ?: return
        val clip = ClipData.newPlainText("DAN log", Redactor.all(DanState.snapshot()))
        clip.description.extras = PersistableBundle().apply {
            if (Build.VERSION.SDK_INT >= 33) putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
            else putBoolean("android.content.extra.IS_SENSITIVE", true)
        }
        cm.setPrimaryClip(clip)
        // Android 13+ shows its own copy confirmation.
        if (Build.VERSION.SDK_INT < 33) say(ctx.getString(R.string.log_copied))
    }

    fun say(text: String) { _message.value = UiMessage(++messageSeq, text) }

    override fun onCleared() {
        // Flush the last edit instead of losing it to the debounce.
        saveNow(_options.value)
        // A scan started from this screen should not outlive it.
        if (hopJob?.isActive == true) HopScanner.cancel()
        cancelPing()
        super.onCleared()
    }
}
