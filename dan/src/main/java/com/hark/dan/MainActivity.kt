package com.hark.dan

import android.Manifest
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import android.os.PersistableBundle
import android.provider.Settings
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.widget.NestedScrollView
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

class MainActivity : AppCompatActivity(), DanState.Listener {

    private lateinit var status: TextView
    private lateinit var statusDetail: TextView
    private lateinit var connect: Button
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

    private val vpnConsent = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == Activity.RESULT_OK) DanVpnService.start(this)
        else Toast.makeText(this, R.string.vpn_denied, Toast.LENGTH_LONG).show()
    }
    private val notifPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { askVpn() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        status = findViewById(R.id.status)
        statusDetail = findViewById(R.id.statusDetail)
        connect = findViewById(R.id.connect)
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
        cards = listOf(settings, findViewById(R.id.exitCard), findViewById(R.id.routingCard), findViewById(R.id.hardCard))
        editables = listOf(
            mode, fragment, nat64, scan, handshakeVia, handshakeUrl, sni, noize, quick, tlsVerify,
            exitLoc, exitLocCustom, psiphon, psiphonCdn, rtIrDomains, rtIrSites, rtIrIps, rtLan, rtDirect, rtBlock,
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
        findViewById<Button>(R.id.about).setOnClickListener {
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.about_title)
                .setMessage(R.string.about_text)
                .setPositiveButton(R.string.ok, null)
                .show()
        }
        findViewById<Button>(R.id.vpnSettings).setOnClickListener {
            try {
                startActivity(Intent(Settings.ACTION_VPN_SETTINGS))
            } catch (_: ActivityNotFoundException) {
                startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS))
            }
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
        findViewById<Button>(R.id.copyLog).setOnClickListener { copyLog() }
        findViewById<Button>(R.id.clearLog).setOnClickListener { DanState.clearLog() }
    }

    override fun onStart() {
        super.onStart()
        DanState.add(this)
        log.text = DanState.snapshot().joinToString("\n")
        scrollLogToEnd()
        onState(DanState.phase, DanState.detail, DanState.exit)
    }

    override fun onStop() {
        DanState.remove(this)
        super.onStop()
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
        s.adapter = ArrayAdapter.createFromResource(this, array, android.R.layout.simple_spinner_item).also {
            it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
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
        status.setText(
            when (phase) {
                Phase.IDLE -> R.string.state_idle
                Phase.STARTING -> R.string.state_starting
                Phase.CONNECTED -> R.string.state_connected
                Phase.RECONNECTING -> R.string.state_reconnecting
                Phase.BLOCKED -> R.string.state_blocked
                Phase.STOPPING -> R.string.state_stopping
                Phase.FAILED -> R.string.state_failed
            }
        )
        status.setTextColor(
            ContextCompat.getColor(
                this, when (phase) {
                    Phase.CONNECTED -> R.color.ok
                    Phase.FAILED, Phase.BLOCKED -> R.color.fail
                    Phase.STARTING, Phase.STOPPING, Phase.RECONNECTING -> R.color.warn
                    Phase.IDLE -> R.color.text
                }
            )
        )
        val line = when {
            phase == Phase.CONNECTED && exit != null ->
                getString(R.string.exit_line, listOf(exit.ip, exit.colo, exit.loc).filter { it.isNotEmpty() }.joinToString(" · ")) +
                    (if (exit.warp.isNotEmpty()) "\nwarp=${exit.warp}" else "")
            phase == Phase.FAILED || phase == Phase.BLOCKED || phase == Phase.RECONNECTING -> detail
            else -> ""
        }
        statusDetail.text = line
        statusDetail.textDirection = if (phase == Phase.CONNECTED) View.TEXT_DIRECTION_LTR else View.TEXT_DIRECTION_LOCALE
        statusDetail.visibility = if (line.isEmpty()) View.GONE else View.VISIBLE
        connect.setText(
            when (phase) {
                Phase.IDLE, Phase.FAILED -> R.string.connect
                Phase.STARTING -> R.string.cancel
                else -> R.string.disconnect
            }
        )
        connect.isEnabled = phase != Phase.STOPPING
        val editable = phase.isIdle
        editables.forEach { it.isEnabled = editable }
        cards.forEach { it.alpha = if (editable) 1f else 0.6f }
        refreshViews()
    }

    override fun onLog(line: String) {
        val atEnd = !logScroll.canScrollVertically(1)
        log.append(if (log.length() == 0) line else "\n$line")
        if (log.lineCount > 3000) log.text = DanState.snapshot().joinToString("\n")
        if (atEnd) scrollLogToEnd()
    }

    override fun onLogCleared() {
        log.text = ""
    }

    private fun scrollLogToEnd() {
        logScroll.post { logScroll.fullScroll(View.FOCUS_DOWN) }
    }
}
