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
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import com.hark.dan.DanVpnService
import com.hark.dan.HopScanner
import com.hark.dan.Profile
import com.hark.dan.ProfileLogic
import com.hark.dan.Profiles
import com.hark.dan.Trigger
import com.hark.dan.Phase
import com.hark.dan.Prefs
import com.hark.dan.R
import com.hark.dan.Status
import com.hark.dan.Usage
import com.hark.dan.core.BuildResult
import com.hark.dan.core.CommandBuilder
import com.hark.dan.core.CoreOptions
import com.hark.dan.core.Mode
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

/** The profile list as the home screen shows it, plus the network the phone is on now.
 *  [manualHold] = the user picked this profile by hand; auto switching leaves it
 *  alone until the network kind changes. */
data class ProfileState(
    val list: List<Profile>,
    val activeId: String,
    val auto: Boolean,
    val network: Trigger?,
    val manualHold: Boolean,
)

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

    /** The profile whose settings [_options] holds; edits are saved back to it. */
    @Volatile private var optionsId: String = Profiles.activeId(app)

    private val _options = MutableStateFlow(Prefs.load(app, optionsId))
    val options: StateFlow<CoreOptions> = _options.asStateFlow()

    private val _profiles = MutableStateFlow(readProfiles())
    val profiles: StateFlow<ProfileState> = _profiles.asStateFlow()
    private var netCallback: ConnectivityManager.NetworkCallback? = null
    private var netJob: Job? = null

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
    private fun saveNow(o: CoreOptions, id: String = optionsId) {
        synchronized(saveLock) { saveGeneration++; Prefs.save(ctx, o, id) }
    }

    private var saveJob: Job? = null

    /** Debounced save bound at edit time to (profile id, settings, generation):
     *  a profile switch or a connect-time save bumps the generation, so a late
     *  save can never land on the wrong profile or over newer settings. */
    private fun scheduleSave(id: String, o: CoreOptions) {
        val gen = synchronized(saveLock) { saveGeneration }
        saveJob?.cancel()
        saveJob = viewModelScope.launch {
            delay(400)
            withContext(Dispatchers.IO) {
                synchronized(saveLock) { if (gen == saveGeneration) Prefs.save(ctx, o, id) }
            }
        }
    }

    init {
        // Another part of the app (the service, auto switching) changed the profiles.
        viewModelScope.launch {
            Profiles.revision.collect { refreshProfiles(); reloadActive() }
        }
        watchNetwork()
    }

    // ---- profiles ---------------------------------------------------------------------

    private fun readProfiles() = ProfileState(
        Profiles.list(ctx), Profiles.activeId(ctx), Profiles.autoSwitch(ctx),
        Profiles.currentNetwork(ctx), Profiles.manualOverride(ctx),
    )

    private fun refreshProfiles() { _profiles.value = readProfiles() }

    /** Loads the active profile's settings when it is not the one on screen,
     *  saving the open one first (under the save lock, to its own profile). */
    private fun reloadActive() {
        val id = Profiles.activeId(ctx)
        if (id == optionsId) { refreshProfiles(); return }
        if (DanState.phase.isIdle) saveNow(_options.value, optionsId)
        optionsId = id
        _options.value = Prefs.load(ctx, id)
        refreshProfiles()
    }

    fun selectProfile(id: String) {
        if (HopScanner.running) { say(ctx.getString(R.string.scan_hops_running)); return }
        // Manual pick: holds against auto switching until the network kind changes.
        Profiles.setActive(ctx, id, manual = true)
        reloadActive()
        refreshProfiles()
        if (!DanState.phase.isIdle && DanState.phase != Phase.STOPPING) DanVpnService.switchProfile(ctx)
    }

    /** A new profile, copied from the one on screen (sealed secrets included);
     *  while disconnected it becomes the active one. */
    fun createProfile(name: String, trigger: Trigger) {
        if (ProfileLogic.nameTaken(Profiles.list(ctx), name, null)) {
            say(ctx.getString(R.string.profile_name_taken)); return
        }
        if (DanState.phase.isIdle) saveNow(_options.value, optionsId)
        val p = Profiles.create(ctx, name, copyFrom = optionsId)
        if (trigger != Trigger.OFF) Profiles.edit(ctx, p.id, p.name, trigger)
        // Creating/editing a trigger never turns auto switching on by itself.
        if (DanState.phase.isIdle && !HopScanner.running) selectProfile(p.id) else refreshProfiles()
    }

    fun editProfile(id: String, name: String, trigger: Trigger) {
        if (ProfileLogic.nameTaken(Profiles.list(ctx), name, id)) {
            say(ctx.getString(R.string.profile_name_taken)); return
        }
        Profiles.edit(ctx, id, name, trigger)
        refreshProfiles()
    }

    fun deleteProfile(id: String) {
        if (id == optionsId && !DanState.phase.isIdle) { say(ctx.getString(R.string.profile_delete_busy)); return }
        Profiles.delete(ctx, id)
        reloadActive()
        refreshProfiles()
    }

    fun setAutoSwitch(on: Boolean) {
        Profiles.setAutoSwitch(ctx, on)
        val picked = if (on) Profiles.pickForNetwork(ctx) else null
        reloadActive()
        refreshProfiles()
        if (picked != null && !DanState.phase.isIdle && DanState.phase != Phase.STOPPING) DanVpnService.switchProfile(ctx)
    }

    /** Keeps the network badge current; while disconnected, also follows it with
     *  the profile (never during a hop scan, whose result belongs to its profile). */
    private fun watchNetwork() {
        val cm = ctx.getSystemService(ConnectivityManager::class.java) ?: return
        val cb = object : ConnectivityManager.NetworkCallback() {
            private fun poke() {
                netJob?.cancel()
                netJob = viewModelScope.launch {
                    delay(1500)
                    if (DanState.phase.isIdle && !HopScanner.running) Profiles.pickForNetwork(ctx)
                    reloadActive()
                    refreshProfiles()
                }
            }
            override fun onAvailable(network: Network) = poke()
            override fun onLost(network: Network) = poke()
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) = poke()
        }
        val req = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .build()
        try { cm.registerNetworkCallback(req, cb); netCallback = cb } catch (_: Exception) {}
    }

    val locked: Boolean get() = !DanState.phase.isIdle

    fun update(change: (CoreOptions) -> CoreOptions) {
        if (locked) return
        val o = change(_options.value)
        _options.value = o
        scheduleSave(optionsId, o)
    }

    private fun validate(o: CoreOptions): String? {
        val r = CommandBuilder.build(o, SessionEnv("127.0.0.2", 40000, "dan.toml", ctx.applicationInfo.nativeLibraryDir))
        return (r as? BuildResult.Error)?.message
    }

    fun onConnectPressed(): ConnectStep = when (DanState.phase) {
        Phase.STARTING, Phase.CONNECTED, Phase.RECONNECTING, Phase.BLOCKED -> ConnectStep.Stop
        Phase.STOPPING -> ConnectStep.None
        Phase.IDLE, Phase.FAILED -> {
            if (!HopScanner.running) { Profiles.pickForNetwork(ctx); reloadActive() }
            val o = _options.value
            val err = validate(o)
            when {
                HopScanner.running -> { say(ctx.getString(R.string.scan_hops_running)); ConnectStep.None }
                err != null -> { say(err); ConnectStep.None }
                else -> {
                    // The service reads Prefs on start, so the latest edit must be on disk first.
                    saveNow(o, optionsId)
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
        synchronized(saveLock) { saveGeneration++; Prefs.savePeer(ctx, edge, optionsId) }
        say(ctx.getString(R.string.peer_saved, edge))
    }

    fun toggleHopScan() {
        if (_hopScan.value == HopScan.Running) { HopScanner.cancel(); return }
        if (!DanState.phase.isIdle) { say(ctx.getString(R.string.scan_hops_busy)); return }
        val o = _options.value.copy(mode = Mode.WIW)
        val scanProfileId = optionsId
        _hopScan.value = HopScan.Running
        hopJob = viewModelScope.launch {
            val r = withContext(Dispatchers.IO) { HopScanner.scan(ctx, o) }
            _hopScan.value = HopScan.Idle
            when (r) {
                is HopScanner.Result.Found -> {
                    // The result belongs to the profile the scan started on.
                    if (optionsId == scanProfileId) {
                        val updated = _options.value.copy(wiwOuter = r.outer, wiwInner = r.inner)
                        _options.value = updated
                        scheduleSave(scanProfileId, updated)
                        say(ctx.getString(R.string.scan_hops_found, r.outer, r.inner))
                    }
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
        saveNow(_options.value, optionsId)
        netCallback?.let { cb ->
            try { ctx.getSystemService(ConnectivityManager::class.java)?.unregisterNetworkCallback(cb) } catch (_: Exception) {}
        }
        // A scan started from this screen should not outlive it.
        if (hopJob?.isActive == true) HopScanner.cancel()
        super.onCleared()
    }
}
