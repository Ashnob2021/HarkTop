package com.hark.dan

import android.Manifest
import android.animation.Animator
import android.animation.AnimatorSet
import android.animation.ObjectAnimator
import android.animation.PropertyValuesHolder
import android.animation.ValueAnimator
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.os.PersistableBundle
import android.os.SystemClock
import android.provider.Settings
import android.view.View
import android.view.ViewOutlineProvider
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.DecelerateInterpolator
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.ImageView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.widget.NestedScrollView
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.tabs.TabLayout
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import com.hark.dan.core.BuildResult
import com.hark.dan.core.CommandBuilder
import com.hark.dan.core.CoreOptions
import com.hark.dan.core.ExitLoc
import com.hark.dan.core.HandshakeVia
import com.hark.dan.core.Mode
import com.hark.dan.core.Nat64
import com.hark.dan.core.Noize
import com.hark.dan.core.Opener
import com.hark.dan.core.PsiphonMode
import com.hark.dan.core.Redactor
import com.hark.dan.core.Routing
import com.hark.dan.core.ScanMode
import com.hark.dan.core.SessionEnv
import com.hark.dan.core.TraceInfo
import java.util.Locale

class MainActivity : AppCompatActivity(), DanState.Listener {

    private lateinit var status: TextView
    private lateinit var statusSub: TextView
    private lateinit var statusDetail: TextView
    private lateinit var topState: TextView
    private lateinit var connect: View
    private lateinit var connectIcon: ImageView
    private lateinit var connectLabel: TextView
    private lateinit var ring: View
    private lateinit var ring2: View
    private lateinit var glow: View
    private lateinit var dots: List<View>
    private lateinit var infoBox: View
    private lateinit var exitFlag: TextView
    private lateinit var exitCountry: TextView
    private lateinit var exitColo: TextView
    private lateinit var exitIp: TextView
    private lateinit var exitWarp: TextView
    private lateinit var elapsed: TextView
    private lateinit var usageTotal: TextView
    private lateinit var usageSplit: TextView
    private lateinit var lockedNote: View
    private lateinit var pages: List<View>
    private lateinit var sections: List<View>
    private lateinit var nav: BottomNavigationView
    private lateinit var tabs: TabLayout
    private lateinit var settingsScroll: View
    private lateinit var settings: View
    private lateinit var mode: Spinner
    private lateinit var fragment: MaterialSwitch
    private lateinit var nat64Box: View
    private lateinit var nat64: Spinner
    private lateinit var scan: Spinner
    private lateinit var handshakeVia: Spinner
    private lateinit var handshakeUrl: EditText
    private lateinit var handshakeHint: View
    private lateinit var sniBox: View
    private lateinit var sni: EditText
    private lateinit var noize: Spinner
    private lateinit var quick: MaterialSwitch
    private lateinit var tlsVerify: MaterialSwitch
    private lateinit var exitLoc: Spinner
    private lateinit var exitLocCustom: EditText
    private lateinit var psiphon: Spinner
    private lateinit var psiphonCdn: MaterialSwitch
    private lateinit var psiphonRegion: EditText
    private lateinit var wiwBox: View
    private lateinit var wiwOuter: EditText
    private lateinit var wiwInner: EditText
    private lateinit var rtIrDomains: MaterialSwitch
    private lateinit var rtIrSites: MaterialSwitch
    private lateinit var rtIrIps: MaterialSwitch
    private lateinit var rtLan: MaterialSwitch
    private lateinit var rtDirect: EditText
    private lateinit var rtBlock: EditText
    private lateinit var rtWarning: View
    private lateinit var opener: Spinner
    private lateinit var peer: EditText
    private lateinit var startupSecs: EditText
    private lateinit var validateSecs: EditText
    private lateinit var ech: MaterialSwitch
    private lateinit var extra: EditText
    private lateinit var log: TextView
    private lateinit var logScroll: NestedScrollView
    private lateinit var cards: List<View>
    private lateinit var editables: List<View>

    // Display-only state.
    private var shownPhase: Phase? = null
    private var ipRevealed = false
    private var anim: Animator? = null
    private var page = 0
    private var section = 0
    private var tickCount = 0
    private val tick = object : Runnable {
        override fun run() {
            updateElapsed()
            updateUsage()
            if (DanState.phase == Phase.CONNECTED) elapsed.postDelayed(this, 1000)
        }
    }

    private val vpnConsent = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) DanVpnService.start(this)
        else Toast.makeText(this, R.string.vpn_denied, Toast.LENGTH_LONG).show()
    }
    private val notifPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { askVpn() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        status = findViewById(R.id.status)
        statusSub = findViewById(R.id.statusSub)
        statusDetail = findViewById(R.id.statusDetail)
        topState = findViewById(R.id.topState)
        connect = findViewById(R.id.connect)
        connectIcon = findViewById(R.id.connectIcon)
        connectLabel = findViewById(R.id.connectLabel)
        ring = findViewById(R.id.ring)
        ring2 = findViewById(R.id.ring2)
        glow = findViewById(R.id.glow)
        dots = listOf(findViewById(R.id.dot1), findViewById(R.id.dot2), findViewById(R.id.dot3))
        infoBox = findViewById(R.id.infoBox)
        exitFlag = findViewById(R.id.exitFlag)
        exitCountry = findViewById(R.id.exitCountry)
        exitColo = findViewById(R.id.exitColo)
        exitIp = findViewById(R.id.exitIp)
        exitWarp = findViewById(R.id.exitWarp)
        elapsed = findViewById(R.id.elapsed)
        usageTotal = findViewById(R.id.usageTotal)
        usageSplit = findViewById(R.id.usageSplit)
        lockedNote = findViewById(R.id.lockedNote)
        nav = findViewById(R.id.nav)
        tabs = findViewById(R.id.tabs)
        settingsScroll = findViewById(R.id.settingsScroll)
        pages = listOf(findViewById(R.id.pageHome), findViewById(R.id.pageSettings), findViewById(R.id.pageLog))
        sections = listOf(
            findViewById(R.id.settings), findViewById(R.id.routingCard), findViewById(R.id.exitCard),
            findViewById(R.id.hardCard), findViewById(R.id.securityCard), findViewById(R.id.aboutCard),
        )
        settings = findViewById(R.id.settings)
        mode = findViewById(R.id.mode)
        fragment = findViewById(R.id.fragment)
        nat64Box = findViewById(R.id.nat64Box)
        nat64 = findViewById(R.id.nat64)
        scan = findViewById(R.id.scan)
        handshakeVia = findViewById(R.id.handshakeVia)
        handshakeUrl = findViewById(R.id.handshakeUrl)
        handshakeHint = findViewById(R.id.handshakeHint)
        sniBox = findViewById(R.id.sniBox)
        sni = findViewById(R.id.sni)
        noize = findViewById(R.id.noize)
        quick = findViewById(R.id.quick)
        tlsVerify = findViewById(R.id.tlsVerify)
        exitLoc = findViewById(R.id.exitLoc)
        exitLocCustom = findViewById(R.id.exitLocCustom)
        psiphon = findViewById(R.id.psiphon)
        psiphonCdn = findViewById(R.id.psiphonCdn)
        psiphonRegion = findViewById(R.id.psiphonRegion)
        wiwBox = findViewById(R.id.wiwBox)
        wiwOuter = findViewById(R.id.wiwOuter)
        wiwInner = findViewById(R.id.wiwInner)
        rtIrDomains = findViewById(R.id.rtIrDomains)
        rtIrSites = findViewById(R.id.rtIrSites)
        rtIrIps = findViewById(R.id.rtIrIps)
        rtLan = findViewById(R.id.rtLan)
        rtDirect = findViewById(R.id.rtDirect)
        rtBlock = findViewById(R.id.rtBlock)
        rtWarning = findViewById(R.id.rtWarning)
        opener = findViewById(R.id.opener)
        peer = findViewById(R.id.peer)
        startupSecs = findViewById(R.id.startupSecs)
        validateSecs = findViewById(R.id.validateSecs)
        ech = findViewById(R.id.ech)
        extra = findViewById(R.id.extra)
        log = findViewById(R.id.log)
        logScroll = findViewById(R.id.logScroll)
        cards = listOf(settings, findViewById(R.id.exitCard), findViewById(R.id.routingCard), findViewById(R.id.hardCard), findViewById(R.id.securityCard))
        editables = listOf(
            mode, fragment, nat64, scan, handshakeVia, handshakeUrl, sni, noize, quick, tlsVerify,
            exitLoc, exitLocCustom, psiphon, psiphonCdn, psiphonRegion, wiwOuter, wiwInner,
            rtIrDomains, rtIrSites, rtIrIps, rtLan, rtDirect, rtBlock,
            opener, peer, startupSecs, validateSecs, ech, extra,
        )

        bind(mode, R.array.modes)
        bind(nat64, R.array.nat64s)
        bind(scan, R.array.scans)
        bind(noize, R.array.noizes)
        bind(handshakeVia, R.array.handshakes)
        bind(exitLoc, R.array.exits)
        bind(psiphon, R.array.psiphons)
        bind(opener, R.array.openers)

        val o = Prefs.load(this)
        mode.setSelection(Mode.values().indexOf(o.mode))
        fragment.isChecked = o.h2Fragment
        nat64.setSelection(Nat64.values().indexOf(o.nat64))
        scan.setSelection(ScanMode.values().indexOf(o.scan))
        handshakeVia.setSelection(HandshakeVia.values().indexOf(o.handshakeVia))
        handshakeUrl.setText(o.handshakeUrl)
        sni.setText(o.masqueSni)
        noize.setSelection(Noize.values().indexOf(o.noize))
        quick.isChecked = o.quickReconnect
        tlsVerify.isChecked = o.tlsVerify
        exitLoc.setSelection(ExitLoc.values().indexOf(o.exitLoc))
        exitLocCustom.setText(o.exitLocCustom)
        psiphon.setSelection(PsiphonMode.values().indexOf(o.psiphon))
        psiphonCdn.isChecked = o.psiphonCdn
        psiphonRegion.setText(o.psiphonRegion)
        wiwOuter.setText(o.wiwOuter)
        wiwInner.setText(o.wiwInner)
        rtIrDomains.isChecked = o.routing.directIrDomains
        rtIrSites.isChecked = o.routing.directIrSites
        rtIrIps.isChecked = o.routing.directIrIps
        rtLan.isChecked = o.routing.directLan
        rtDirect.setText(o.routing.customDirect)
        rtBlock.setText(o.routing.customBlock)
        opener.setSelection(Opener.values().indexOf(o.opener))
        peer.setText(o.peer)
        startupSecs.setText(o.startupSecs)
        validateSecs.setText(o.validateSecs)
        ech.isChecked = o.ech
        extra.setText(o.extraFlags)

        val refresh = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) = refreshViews()
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }
        listOf(mode, handshakeVia, exitLoc, psiphon).forEach { it.onItemSelectedListener = refresh }
        listOf(rtIrDomains, rtIrSites, rtIrIps, rtLan).forEach { s -> s.setOnCheckedChangeListener { _, _ -> refreshViews() } }
        refreshViews()

        connect.setOnClickListener { onConnectClicked() }
        findViewById<TextView>(R.id.aboutVersion).text = getString(R.string.about_version, versionName())
        setupNavigation(savedInstanceState)
        findViewById<View>(R.id.usageReset).setOnClickListener {
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.usage_reset_title)
                .setPositiveButton(R.string.usage_reset) { _, _ -> Usage.reset(this); updateUsage() }
                .setNegativeButton(R.string.cancel, null)
                .show()
        }
        findViewById<View>(R.id.ipRow).setOnClickListener {
            ipRevealed = !ipRevealed
            showExit(DanState.exit)
        }
        listOf(R.id.vpnSettings2).forEach { id ->
            findViewById<Button>(id).setOnClickListener { openVpnSettings() }
        }
        findViewById<Button>(R.id.savePeer).setOnClickListener {
            val edge = DanState.lastEdge
            if (edge == null) {
                Toast.makeText(this, R.string.peer_none, Toast.LENGTH_LONG).show()
            } else {
                peer.setText(edge)
                Prefs.savePeer(this, edge)
                Toast.makeText(this, getString(R.string.peer_saved, edge), Toast.LENGTH_LONG).show()
            }
        }
        val scanHops = findViewById<Button>(R.id.scanHops)
        scanHops.setOnClickListener {
            if (HopScanner.running) { HopScanner.cancel(); return@setOnClickListener }
            if (!DanState.phase.isIdle) {
                Toast.makeText(this, R.string.scan_hops_busy, Toast.LENGTH_LONG).show()
                return@setOnClickListener
            }
            val o = current().copy(mode = Mode.WIW)
            scanHops.setText(R.string.scan_hops_stop)
            Thread {
                val r = HopScanner.scan(applicationContext, o)
                runOnUiThread {
                    scanHops.setText(R.string.scan_hops)
                    when (r) {
                        is HopScanner.Result.Found -> {
                            wiwOuter.setText(r.outer)
                            wiwInner.setText(r.inner)
                            Prefs.save(this, current())
                            Toast.makeText(this, getString(R.string.scan_hops_found, r.outer, r.inner), Toast.LENGTH_LONG).show()
                        }
                        is HopScanner.Result.Failed ->
                            Toast.makeText(this, getString(R.string.scan_hops_failed, r.why), Toast.LENGTH_LONG).show()
                    }
                }
            }.start()
        }
        findViewById<Button>(R.id.copyLog).setOnClickListener { copyLog() }
        findViewById<Button>(R.id.clearLog).setOnClickListener { DanState.clearLog() }
        logScroll.setOnScrollChangeListener { _, _, y, _, oldY ->
            if (y < oldY) followLog = false
            else if (!logScroll.canScrollVertically(1)) followLog = true
        }
    }

    override fun onStart() {
        super.onStart()
        DanState.add(this)
        log.text = DanState.snapshot().joinToString("\n")
        renderedTotal = DanState.totalLogged
        scrollLogToEnd()
        onState(DanState.phase, DanState.detail, DanState.exit)
    }

    override fun onStop() {
        DanState.remove(this)
        elapsed.removeCallbacks(tick)
        anim?.cancel(); anim = null
        shownPhase = null
        super.onStop()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt("page", page)
        outState.putInt("section", section)
    }

    private fun openVpnSettings() {
        try {
            startActivity(Intent(Settings.ACTION_VPN_SETTINGS))
        } catch (_: ActivityNotFoundException) {
            startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS))
        }
    }

    private fun versionName(): String = try {
        packageManager.getPackageInfo(packageName, 0).versionName ?: ""
    } catch (_: Exception) {
        ""
    }

    /** Bottom navigation (Home / Settings / Log) and the settings tabs. */
    private fun setupNavigation(saved: Bundle?) {
        val tabTitles = listOf(
            R.string.tab_connection, R.string.tab_routing, R.string.tab_exit,
            R.string.tab_hard, R.string.tab_security, R.string.tab_about,
        )
        tabTitles.forEach { tabs.addTab(tabs.newTab().setText(it)) }
        tabs.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(t: TabLayout.Tab) = showSection(t.position)
            override fun onTabUnselected(t: TabLayout.Tab) {}
            override fun onTabReselected(t: TabLayout.Tab) { settingsScroll.scrollTo(0, 0) }
        })
        nav.setOnItemSelectedListener { item ->
            showPage(
                when (item.itemId) {
                    R.id.navSettings -> 1
                    R.id.navLog -> 2
                    else -> 0
                }
            )
            true
        }
        val startPage = saved?.getInt("page", 0) ?: 0
        val startSection = saved?.getInt("section", 0) ?: 0
        tabs.getTabAt(startSection)?.select()
        showSection(startSection)
        nav.selectedItemId = listOf(R.id.navHome, R.id.navSettings, R.id.navLog)[startPage.coerceIn(0, 2)]
        showPage(startPage)
    }

    private fun showPage(i: Int) {
        page = i.coerceIn(0, pages.size - 1)
        pages.forEachIndexed { n, v -> v.visibility = if (n == page) View.VISIBLE else View.GONE }
        if (page == 2) { log.text = DanState.snapshot().joinToString("\n"); renderedTotal = DanState.totalLogged; followLog = true; scrollLogToEnd() }
    }

    private fun showSection(i: Int) {
        section = i.coerceIn(0, sections.size - 1)
        sections.forEachIndexed { n, v -> v.visibility = if (n == section) View.VISIBLE else View.GONE }
        settingsScroll.scrollTo(0, 0)
    }

    /** Copies the log with identifying data masked, flagged sensitive so the clipboard preview hides it. */
    private fun copyLog() {
        val cm = getSystemService(ClipboardManager::class.java)
        val clip = ClipData.newPlainText("DAN log", Redactor.all(DanState.snapshot()))
        clip.description.extras = PersistableBundle().apply {
            if (Build.VERSION.SDK_INT >= 33) putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
            else putBoolean("android.content.extra.IS_SENSITIVE", true)
        }
        cm.setPrimaryClip(clip)
        Toast.makeText(this, R.string.log_copied, Toast.LENGTH_SHORT).show()
    }

    private fun bind(s: Spinner, array: Int) {
        s.adapter = ArrayAdapter.createFromResource(this, array, R.layout.spinner_item).also {
            it.setDropDownViewResource(R.layout.spinner_dropdown_item)
        }
    }

    private fun <T> Spinner.pick(values: Array<T>): T = values[selectedItemPosition.coerceIn(0, values.size - 1)]

    private fun current(): CoreOptions = CoreOptions(
        mode = mode.pick(Mode.values()),
        h2Fragment = fragment.isChecked,
        nat64 = nat64.pick(Nat64.values()),
        scan = scan.pick(ScanMode.values()),
        handshakeVia = handshakeVia.pick(HandshakeVia.values()),
        handshakeUrl = handshakeUrl.text.toString().trim(),
        masqueSni = sni.text.toString().trim(),
        noize = noize.pick(Noize.values()),
        quickReconnect = quick.isChecked,
        tlsVerify = tlsVerify.isChecked,
        exitLoc = exitLoc.pick(ExitLoc.values()),
        exitLocCustom = exitLocCustom.text.toString().trim(),
        psiphon = psiphon.pick(PsiphonMode.values()),
        psiphonCdn = psiphonCdn.isChecked,
        psiphonRegion = psiphonRegion.text.toString().trim().uppercase(),
        wiwOuter = wiwOuter.text.toString().trim(),
        wiwInner = wiwInner.text.toString().trim(),
        opener = opener.pick(Opener.values()),
        peer = peer.text.toString().trim(),
        startupSecs = startupSecs.text.toString().trim(),
        validateSecs = validateSecs.text.toString().trim(),
        ech = ech.isChecked,
        routing = Routing(
            directIrDomains = rtIrDomains.isChecked,
            directIrSites = rtIrSites.isChecked,
            directIrIps = rtIrIps.isChecked,
            directLan = rtLan.isChecked,
            customDirect = rtDirect.text.toString().trim(),
            customBlock = rtBlock.text.toString().trim(),
        ),
        extraFlags = extra.text.toString().trim(),
    )

    private fun refreshViews() {
        val m = mode.pick(Mode.values())
        val ps = psiphon.pick(PsiphonMode.values())
        val idle = DanState.phase.isIdle
        fragment.visibility = if (m == Mode.MASQUE_H2) View.VISIBLE else View.GONE
        nat64Box.visibility = if (m == Mode.GOOL) View.VISIBLE else View.GONE
        wiwBox.visibility = if (m == Mode.WIW) View.VISIBLE else View.GONE
        val viaApplies = m.usesHttp3 && ps == PsiphonMode.OFF
        handshakeVia.isEnabled = viaApplies && idle
        handshakeHint.alpha = if (viaApplies) 1f else 0.4f
        handshakeUrl.visibility = if (handshakeVia.pick(HandshakeVia.values()) == HandshakeVia.CUSTOM) View.VISIBLE else View.GONE
        exitLocCustom.visibility = if (exitLoc.pick(ExitLoc.values()) == ExitLoc.CUSTOM) View.VISIBLE else View.GONE
        sniBox.visibility = if (m.usesMasque) View.VISIBLE else View.GONE
        opener.isEnabled = m.usesHttp3 && ps != PsiphonMode.REVERSE && idle
        ech.isEnabled = m.usesMasque && idle
        rtWarning.visibility = if (rtIrDomains.isChecked || rtIrSites.isChecked || rtIrIps.isChecked || rtLan.isChecked || rtDirect.text.isNotBlank()) View.VISIBLE else View.GONE
    }

    private fun onConnectClicked() {
        when (DanState.phase) {
            Phase.STARTING, Phase.CONNECTED, Phase.RECONNECTING, Phase.BLOCKED -> DanVpnService.stop(this)
            Phase.STOPPING -> {}
            Phase.IDLE, Phase.FAILED -> {
                if (HopScanner.running) {
                    Toast.makeText(this, R.string.scan_hops_running, Toast.LENGTH_LONG).show()
                    return
                }
                val o = current()
                // Check the options before anything starts; the service builds the same list.
                val probe = CommandBuilder.build(o, SessionEnv("127.0.0.2", 40000, "dan.toml", applicationInfo.nativeLibraryDir))
                if (probe is BuildResult.Error) {
                    MaterialAlertDialogBuilder(this).setMessage(probe.message).setPositiveButton(R.string.ok, null).show()
                    return
                }
                Prefs.save(this, o)
                if (Build.VERSION.SDK_INT >= 33 &&
                    ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                ) {
                    notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    askVpn()
                }
            }
        }
    }

    private fun askVpn() {
        val consent = VpnService.prepare(this)
        if (consent != null) vpnConsent.launch(consent) else DanVpnService.start(this)
    }

    override fun onState(phase: Phase, detail: String, exit: TraceInfo?) {
        val color = ContextCompat.getColor(this, phaseColor(phase))
        status.setText(
            when (phase) {
                Phase.IDLE -> R.string.status_idle
                Phase.STARTING -> R.string.status_starting
                Phase.CONNECTED -> R.string.status_connected
                Phase.RECONNECTING -> R.string.status_reconnecting
                Phase.BLOCKED -> R.string.status_blocked
                Phase.STOPPING -> R.string.status_stopping
                Phase.FAILED -> R.string.status_failed
            }
        )
        status.setTextColor(if (phase == Phase.IDLE) ContextCompat.getColor(this, R.color.text) else color)
        statusSub.setText(
            when (phase) {
                Phase.IDLE -> R.string.sub_idle
                Phase.STARTING -> R.string.sub_starting
                Phase.CONNECTED -> R.string.sub_connected
                Phase.RECONNECTING -> R.string.sub_reconnecting
                Phase.BLOCKED -> R.string.sub_blocked
                Phase.STOPPING -> R.string.sub_stopping
                Phase.FAILED -> R.string.sub_failed
            }
        )
        topState.text = status.text
        topState.setTextColor(color)
        topState.background = GradientDrawable().apply {
            cornerRadius = dp(20f)
            setColor(color and 0x00FFFFFF or 0x26000000)
            setStroke(dp(1f).toInt(), color and 0x00FFFFFF or 0x66000000)
        }

        // The service's detail text: why it failed, is blocked or is reconnecting.
        val line = if (phase == Phase.FAILED || phase == Phase.BLOCKED || phase == Phase.RECONNECTING) detail else ""
        statusDetail.text = line
        statusDetail.visibility = if (line.isEmpty()) View.GONE else View.VISIBLE

        if (phase != Phase.CONNECTED) ipRevealed = false
        infoBox.visibility = if (phase == Phase.CONNECTED && exit != null) View.VISIBLE else View.GONE
        showExit(exit)
        elapsed.removeCallbacks(tick)
        if (phase == Phase.CONNECTED) tick.run()

        val label = when (phase) {
            Phase.IDLE, Phase.FAILED -> R.string.connect
            Phase.STARTING -> R.string.cancel
            else -> R.string.disconnect
        }
        connectLabel.setText(label)
        connect.contentDescription = getString(label)
        connect.isEnabled = phase != Phase.STOPPING
        styleConnect(phase, color)
        if (phase != shownPhase) {
            shownPhase = phase
            animateFor(phase)
        }

        val editable = phase.isIdle
        editables.forEach { it.isEnabled = editable }
        cards.forEach { it.alpha = if (editable) 1f else 0.6f }
        lockedNote.visibility = if (editable) View.GONE else View.VISIBLE
        refreshViews()
    }

    private fun phaseColor(p: Phase): Int = when (p) {
        Phase.IDLE -> R.color.accent_light
        Phase.STARTING -> R.color.warn
        Phase.CONNECTED -> R.color.ok
        Phase.RECONNECTING -> R.color.accent_light
        Phase.BLOCKED, Phase.FAILED -> R.color.fail
        Phase.STOPPING -> R.color.muted2
    }

    private fun dp(v: Float): Float = v * resources.displayMetrics.density

    /** Fill, rim and icon of the round button for each phase. */
    private fun styleConnect(phase: Phase, color: Int) {
        val navyTop = 0xFF12306A.toInt()
        val navyBottom = 0xFF081634.toInt()
        val (fill, iconColor) = when (phase) {
            Phase.CONNECTED -> intArrayOf(0xFF22C55E.toInt(), 0xFF15803D.toInt()) to 0xFFFFFFFF.toInt()
            Phase.BLOCKED -> intArrayOf(0xFFB91C1C.toInt(), 0xFF5B1010.toInt()) to 0xFFFFFFFF.toInt()
            else -> intArrayOf(navyTop, navyBottom) to color
        }
        connect.background = GradientDrawable(GradientDrawable.Orientation.TL_BR, fill).apply {
            shape = GradientDrawable.OVAL
            setStroke(dp(3f).toInt(), if (phase == Phase.CONNECTED) 0xFF4ADE80.toInt() else color)
        }
        // Shadow follows the oval background, not the square view bounds.
        connect.outlineProvider = ViewOutlineProvider.BACKGROUND
        connect.elevation = dp(10f)
        connectIcon.imageTintList = ColorStateList.valueOf(iconColor)
        val tint = ColorStateList.valueOf(color)
        ring.backgroundTintList = tint
        ring2.backgroundTintList = tint
        glow.backgroundTintList = tint
        dots.forEach { it.backgroundTintList = tint }
    }

    /** Pulsing rings and running dots while busy, a slow breathing glow when connected. */
    private fun animateFor(phase: Phase) {
        anim?.cancel()
        anim = null
        listOf(ring, ring2).forEach { it.scaleX = 1f; it.scaleY = 1f; it.alpha = 0f }
        dots.forEach { it.alpha = 1f }
        glow.alpha = 0.35f
        glow.scaleX = 1f; glow.scaleY = 1f
        val busy = phase == Phase.STARTING || phase == Phase.RECONNECTING || phase == Phase.STOPPING
        val set = AnimatorSet()
        val parts = mutableListOf<Animator>()
        if (busy) {
            listOf(ring, ring2).forEachIndexed { i, r ->
                parts += ObjectAnimator.ofPropertyValuesHolder(
                    r,
                    PropertyValuesHolder.ofFloat(View.SCALE_X, 1f, 1.32f),
                    PropertyValuesHolder.ofFloat(View.SCALE_Y, 1f, 1.32f),
                    PropertyValuesHolder.ofFloat(View.ALPHA, 0.85f, 0f),
                ).apply {
                    duration = 1600
                    startDelay = i * 800L
                    repeatCount = ValueAnimator.INFINITE
                    interpolator = DecelerateInterpolator()
                }
            }
            dots.forEachIndexed { i, d ->
                parts += ObjectAnimator.ofFloat(d, View.ALPHA, 0.25f, 1f, 0.25f).apply {
                    duration = 1200
                    startDelay = i * 200L
                    repeatCount = ValueAnimator.INFINITE
                }
            }
        } else {
            ring.alpha = when (phase) {
                Phase.CONNECTED, Phase.BLOCKED -> 0.5f
                Phase.FAILED -> 0.35f
                else -> 0.25f
            }
            if (phase == Phase.CONNECTED) {
                parts += ObjectAnimator.ofPropertyValuesHolder(
                    glow,
                    PropertyValuesHolder.ofFloat(View.ALPHA, 0.45f, 0.8f),
                    PropertyValuesHolder.ofFloat(View.SCALE_X, 0.94f, 1.04f),
                    PropertyValuesHolder.ofFloat(View.SCALE_Y, 0.94f, 1.04f),
                ).apply {
                    duration = 2400
                    repeatCount = ValueAnimator.INFINITE
                    repeatMode = ValueAnimator.REVERSE
                    interpolator = AccelerateDecelerateInterpolator()
                }
            }
        }
        if (parts.isNotEmpty()) {
            set.playTogether(parts)
            set.start()
            anim = set
        }
    }

    /** Exit country (flag + name), Cloudflare colo, the exit IP (hidden until tapped) and warp. */
    private fun showExit(exit: TraceInfo?) {
        if (exit == null) return
        val cc = exit.loc.uppercase(Locale.ROOT)
        exitFlag.text = flag(cc)
        exitFlag.visibility = if (exitFlag.text.isEmpty()) View.GONE else View.VISIBLE
        val name = if (cc.length == 2) Locale("", cc).getDisplayCountry(resources.configuration.locales[0]) else ""
        exitCountry.text = when {
            name.isNotEmpty() && name != cc -> "$name ($cc)"
            cc.isNotEmpty() -> cc
            else -> "—"
        }
        exitCountry.text = isolate(exitCountry.text.toString())
        exitColo.text = isolate(exit.colo.ifEmpty { "—" })
        exitIp.text = isolate(if (ipRevealed) exit.ip.ifEmpty { "—" } else getString(R.string.ip_hidden))
        exitIp.contentDescription = getString(R.string.ip_reveal_cd)
        findViewById<TextView>(R.id.ipToggle).setText(if (ipRevealed) R.string.ip_hide else R.string.ip_show)
        exitWarp.text = isolate(exit.warp.ifEmpty { "—" })
    }

    /** Wraps a value in Unicode first-strong isolates (U+2068..U+2069) so it never reorders with RTL text around it. */
    private fun isolate(v: String): String = "\u2068$v\u2069"

    private fun flag(cc: String): String {
        if (cc.length != 2 || !cc.all { it in 'A'..'Z' }) return ""
        val base = 0x1F1E6 - 'A'.code
        return String(Character.toChars(base + cc[0].code)) + String(Character.toChars(base + cc[1].code))
    }



    private fun updateElapsed() {
        val since = DanState.connectedAt
        if (since == 0L) { elapsed.text = "—"; return }
        val total = ((SystemClock.elapsedRealtime() - since) / 1000).coerceAtLeast(0)
        val txt = String.format(Locale.ROOT, "%d:%02d:%02d", total / 3600, (total / 60) % 60, total % 60)
        elapsed.text = isolate(txt)
        elapsed.contentDescription = getString(R.string.connected_for_cd, txt)
    }

    private fun updateUsage() {
        val u = Usage.read(this)
        usageTotal.text = isolate(Usage.format(u.total))
        usageSplit.text = isolate("\u2193 ${Usage.format(u.rx)}  \u00b7  \u2191 ${Usage.format(u.tx)}")
    }

    private var logRenderPending = false
    private var renderedTotal = 0L
    private var followLog = true

    override fun onLog(line: String) {
        if (page != 2 || logRenderPending) return // stored in DanState; rendered in batches
        logRenderPending = true
        logScroll.postDelayed({
            logRenderPending = false
            if (page != 2) return@postDelayed
            val total = DanState.totalLogged
            val fresh = (total - renderedTotal).toInt()
            if (fresh <= 0) return@postDelayed
            val snap = DanState.snapshot()
            val add = snap.takeLast(fresh.coerceAtMost(snap.size))
            if (renderedTotal == 0L || log.text.isEmpty()) log.text = add.joinToString("\n")
            else log.append("\n" + add.joinToString("\n"))
            renderedTotal = total
            if (followLog) scrollLogToEnd()
        }, 400)
    }

    override fun onLogCleared() {
        log.text = ""
        renderedTotal = 0L
        followLog = true
    }

    // scrollTo instead of fullScroll(FOCUS_DOWN): fullScroll moves focus, and a
    // focused log made every append jump the view back to the top.
    private fun scrollLogToEnd() {
        logScroll.post { logScroll.scrollTo(0, log.height) }
    }
}
