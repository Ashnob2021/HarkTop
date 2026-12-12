package com.hark.dan

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.pm.PackageManager
import android.net.VpnService
import android.os.Build
import android.os.Bundle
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
import com.hark.dan.core.Mode
import com.hark.dan.core.Nat64
import com.hark.dan.core.Noize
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
    private lateinit var handshakeVia: MaterialSwitch
    private lateinit var handshakeHint: View
    private lateinit var sniBox: View
    private lateinit var sni: EditText
    private lateinit var noize: Spinner
    private lateinit var quick: MaterialSwitch
    private lateinit var extra: EditText
    private lateinit var log: TextView
    private lateinit var logScroll: NestedScrollView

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
        handshakeHint = findViewById(R.id.handshakeHint)
        sniBox = findViewById(R.id.sniBox)
        sni = findViewById(R.id.sni)
        noize = findViewById(R.id.noize)
        quick = findViewById(R.id.quick)
        extra = findViewById(R.id.extra)
        log = findViewById(R.id.log)
        logScroll = findViewById(R.id.logScroll)

        bind(mode, R.array.modes)
        bind(nat64, R.array.nat64s)
        bind(scan, R.array.scans)
        bind(noize, R.array.noizes)

        val o = Prefs.load(this)
        mode.setSelection(Mode.values().indexOf(o.mode))
        fragment.isChecked = o.h2Fragment
        nat64.setSelection(Nat64.values().indexOf(o.nat64))
        scan.setSelection(ScanMode.values().indexOf(o.scan))
        handshakeVia.isChecked = o.handshakeViaDe
        sni.setText(o.masqueSni)
        noize.setSelection(Noize.values().indexOf(o.noize))
        quick.isChecked = o.quickReconnect
        extra.setText(o.extraFlags)

        mode.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) = refreshModeViews()
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }
        refreshModeViews()

        connect.setOnClickListener { onConnectClicked() }
        findViewById<Button>(R.id.about).setOnClickListener {
            MaterialAlertDialogBuilder(this)
                .setTitle(R.string.about_title)
                .setMessage(R.string.about_text)
                .setPositiveButton(R.string.ok, null)
                .show()
        }
        findViewById<Button>(R.id.copyLog).setOnClickListener {
            val cm = getSystemService(ClipboardManager::class.java)
            cm.setPrimaryClip(ClipData.newPlainText("DAN log", DanState.snapshot().joinToString("\n")))
            Toast.makeText(this, R.string.log_copied, Toast.LENGTH_SHORT).show()
        }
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

    private fun bind(s: Spinner, array: Int) {
        s.adapter = ArrayAdapter.createFromResource(this, array, android.R.layout.simple_spinner_item).also {
            it.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }
    }

    private fun current(): CoreOptions = CoreOptions(
        mode = Mode.values()[mode.selectedItemPosition.coerceAtLeast(0)],
        h2Fragment = fragment.isChecked,
        nat64 = Nat64.values()[nat64.selectedItemPosition.coerceAtLeast(0)],
        scan = ScanMode.values()[scan.selectedItemPosition.coerceAtLeast(0)],
        handshakeViaDe = handshakeVia.isChecked,
        masqueSni = sni.text.toString().trim(),
        noize = Noize.values()[noize.selectedItemPosition.coerceAtLeast(0)],
        quickReconnect = quick.isChecked,
        extraFlags = extra.text.toString().trim(),
    )

    private fun refreshModeViews() {
        val m = Mode.values()[mode.selectedItemPosition.coerceAtLeast(0)]
        fragment.visibility = if (m == Mode.MASQUE_H2) View.VISIBLE else View.GONE
        nat64Box.visibility = if (m == Mode.GOOL) View.VISIBLE else View.GONE
        handshakeVia.isEnabled = m.usesHttp3 && DanState.phase.isIdle()
        handshakeHint.alpha = if (m.usesHttp3) 1f else 0.4f
        sniBox.visibility = if (m.usesMasque) View.VISIBLE else View.GONE
    }

    private fun onConnectClicked() {
        when (DanState.phase) {
            Phase.STARTING, Phase.CONNECTED -> DanVpnService.stop(this)
            Phase.STOPPING -> {}
            Phase.IDLE, Phase.FAILED -> {
                val o = current()
                // Check the options before anything starts; the service builds the same list.
                val probe = CommandBuilder.build(o, SessionEnv(10808, "dan.toml", applicationInfo.nativeLibraryDir))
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

    private fun Phase.isIdle() = this == Phase.IDLE || this == Phase.FAILED

    override fun onState(phase: Phase, detail: String, exit: TraceInfo?) {
        status.setText(
            when (phase) {
                Phase.IDLE -> R.string.state_idle
                Phase.STARTING -> R.string.state_starting
                Phase.CONNECTED -> R.string.state_connected
                Phase.STOPPING -> R.string.state_stopping
                Phase.FAILED -> R.string.state_failed
            }
        )
        status.setTextColor(
            ContextCompat.getColor(
                this, when (phase) {
                    Phase.CONNECTED -> R.color.ok
                    Phase.FAILED -> R.color.fail
                    Phase.STARTING, Phase.STOPPING -> R.color.warn
                    Phase.IDLE -> R.color.text
                }
            )
        )
        val line = when {
            phase == Phase.CONNECTED && exit != null ->
                getString(R.string.exit_line, listOf(exit.ip, exit.colo, exit.loc).filter { it.isNotEmpty() }.joinToString(" · ")) +
                    (if (exit.warp.isNotEmpty()) "\nwarp=${exit.warp}" else "")
            phase == Phase.FAILED -> detail
            else -> ""
        }
        statusDetail.text = line
        statusDetail.visibility = if (line.isEmpty()) View.GONE else View.VISIBLE
        connect.setText(
            when (phase) {
                Phase.IDLE, Phase.FAILED -> R.string.connect
                Phase.STARTING -> R.string.cancel
                else -> R.string.disconnect
            }
        )
        connect.isEnabled = phase != Phase.STOPPING
        val editable = phase.isIdle()
        listOf<View>(mode, fragment, nat64, scan, sni, noize, quick, extra).forEach { it.isEnabled = editable }
        settings.alpha = if (editable) 1f else 0.6f
        refreshModeViews()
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
