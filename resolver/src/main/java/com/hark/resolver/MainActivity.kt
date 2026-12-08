package com.hark.resolver

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.RadioGroup
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.hark.resolver.core.Cidr
import com.hark.resolver.core.E2eError
import com.hark.resolver.core.E2ePhase
import com.hark.resolver.core.E2eResult
import com.hark.resolver.core.E2eTester
import com.hark.resolver.core.TunnelProfile
import com.hark.resolver.core.TunnelType
import com.hark.resolver.core.Ipv4
import com.hark.resolver.core.RangeSet
import com.hark.resolver.core.Ranges
import com.hark.resolver.core.Scanner
import com.hark.resolver.core.TunnelProbe.Outcome
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class MainActivity : AppCompatActivity() {

    private lateinit var store: Store
    private lateinit var ranges: List<RangeSet>
    private var net: NetworkInfo? = null
    private var detected: RangeSet? = null

    private lateinit var zone: EditText
    private lateinit var pubkey: EditText
    private lateinit var tunnelType: RadioGroup
    private lateinit var socksUser: EditText
    private lateinit var socksPass: EditText
    private lateinit var fullMode: CheckBox
    private lateinit var netInfo: TextView
    private lateinit var netWarn: TextView
    private lateinit var useNetwork: CheckBox
    private lateinit var rangeSpinner: Spinner
    private lateinit var manual: EditText
    private lateinit var rateLabel: TextView
    private lateinit var rateBar: SeekBar
    private lateinit var estimate: TextView
    private lateinit var startBtn: Button
    private lateinit var retestBtn: Button
    private lateinit var progressCard: View
    private lateinit var stage: TextView
    private lateinit var progress: ProgressBar
    private lateinit var progressText: TextView
    private lateinit var breakdown: TextView
    private lateinit var resultsBox: LinearLayout
    private lateinit var resultsTitle: TextView
    private lateinit var empty: TextView

    /** Spinner entries: index 0 is "none", then every bundled range set. */
    private val spinnerSets = ArrayList<RangeSet?>()

    private val results = ConcurrentHashMap<String, Scanner.Verified>()
    private val e2e = ConcurrentHashMap<String, E2eResult>()
    private val e2eTester = E2eTester(GoTunnel)
    private var stopFlag: AtomicBoolean? = null
    private val running get() = stopFlag != null

    private val rateSteps = intArrayOf(25, 50, 100, 150, 200, 300, 400, 500, 700, 1000, 1500, 2000)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        store = Store(this)
        ranges = Network.loadRanges(this)

        zone = findViewById(R.id.zone)
        pubkey = findViewById(R.id.pubkey)
        tunnelType = findViewById(R.id.tunnelType)
        socksUser = findViewById(R.id.socksUser)
        socksPass = findViewById(R.id.socksPass)
        fullMode = findViewById(R.id.fullMode)
        netInfo = findViewById(R.id.netInfo)
        netWarn = findViewById(R.id.netWarn)
        useNetwork = findViewById(R.id.useNetwork)
        rangeSpinner = findViewById(R.id.rangeSpinner)
        manual = findViewById(R.id.manual)
        rateLabel = findViewById(R.id.rateLabel)
        rateBar = findViewById(R.id.rate)
        estimate = findViewById(R.id.estimate)
        startBtn = findViewById(R.id.start)
        retestBtn = findViewById(R.id.retest)
        progressCard = findViewById(R.id.progressCard)
        stage = findViewById(R.id.stage)
        progress = findViewById(R.id.progress)
        progressText = findViewById(R.id.progressText)
        breakdown = findViewById(R.id.breakdown)
        resultsBox = findViewById(R.id.results)
        resultsTitle = findViewById(R.id.resultsTitle)
        empty = findViewById(R.id.empty)

        zone.setText(store.zone)
        pubkey.setText(store.publicKey)
        tunnelType.check(if (store.noizdns) R.id.typeNoiz else R.id.typeDnstt)
        socksUser.setText(store.socksUser)
        socksPass.setText(store.socksPass)
        fullMode.isChecked = store.fullMode
        fullMode.setOnCheckedChangeListener { _, c -> store.fullMode = c }
        manual.setText(store.manual)
        useNetwork.isChecked = store.useNetwork
        val step = rateSteps.indexOfFirst { it >= store.rate }.let { if (it < 0) 5 else it }
        rateBar.progress = step
        rateBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) { store.rate = rateSteps[p]; updateEstimate() }
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) {}
        })
        useNetwork.setOnCheckedChangeListener { _, c -> store.useNetwork = c; updateEstimate() }
        manual.setOnFocusChangeListener { _, f -> if (!f) { store.manual = manual.text.toString(); updateEstimate() } }

        findViewById<Button>(R.id.refreshNet).setOnClickListener { readNetwork() }
        startBtn.setOnClickListener { if (running) stopFlag?.set(true) else startScan() }
        retestBtn.setOnClickListener { if (!running) retestSaved() }
        findViewById<Button>(R.id.copyList).setOnClickListener { copyList() }
        findViewById<Button>(R.id.share).setOnClickListener { shareList() }
        findViewById<Button>(R.id.clear).setOnClickListener { confirmClear() }

        store.loadResults().forEach { results[it.ip] = it }
        e2e.putAll(store.loadE2e())
        readNetwork()
        renderResults()
    }

    override fun onPause() {
        super.onPause()
        store.zone = zone.text.toString()
        store.manual = manual.text.toString()
        saveTunnelFields()
    }

    private fun saveTunnelFields() {
        store.publicKey = pubkey.text.toString().trim()
        store.noizdns = tunnelType.checkedRadioButtonId == R.id.typeNoiz
        store.socksUser = socksUser.text.toString()
        store.socksPass = socksPass.text.toString()
    }

    // ---- Network and range choice ----

    private fun readNetwork() {
        val info = Network.read(this)
        net = info
        detected = Network.detectOperator(info, ranges)
        val dns = if (info.dnsServers.isEmpty()) getString(R.string.none) else info.dnsServers.joinToString("، ") { Ipv4.format(it) }
        val op = detected?.let { "${it.label} · AS${it.asn}" } ?: getString(R.string.unknown_operator)
        netInfo.text = getString(R.string.net_info, transportLabel(info.transport), dns, op)
        val warns = ArrayList<String>()
        if (info.vpnActive) warns.add(getString(R.string.warn_vpn))
        if (info.privateDnsActive) warns.add(getString(R.string.warn_private_dns))
        netWarn.visibility = if (warns.isEmpty()) View.GONE else View.VISIBLE
        netWarn.text = warns.joinToString("\n")
        setupSpinner()
        updateEstimate()
    }

    private fun transportLabel(t: String) = when (t) {
        "cellular" -> getString(R.string.t_cellular)
        "wifi" -> getString(R.string.t_wifi)
        "ethernet" -> getString(R.string.t_ethernet)
        else -> t
    }

    private fun setupSpinner() {
        spinnerSets.clear()
        spinnerSets.add(null)
        val ordered = ranges.sortedWith(compareBy<RangeSet> { if (it.id == detected?.id) 0 else if (it.asn == null) 2 else 1 })
        spinnerSets.addAll(ordered)
        val labels = spinnerSets.map { s ->
            if (s == null) getString(R.string.range_none)
            else {
                val mark = if (s.id == detected?.id) " ★" else ""
                "${s.label}$mark — ${formatCount(s.addressCount)}"
            }
        }
        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_item, labels).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }
        rangeSpinner.adapter = adapter
        val saved = store.rangeId
        val idx = when {
            saved.isNotEmpty() -> spinnerSets.indexOfFirst { it?.id == saved }.takeIf { it >= 0 } ?: 0
            detected != null -> 1
            else -> 0
        }
        rangeSpinner.setSelection(idx)
        rangeSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) {
                store.rangeId = spinnerSets.getOrNull(pos)?.id ?: ""
                updateEstimate()
            }
            override fun onNothingSelected(p: AdapterView<*>?) {}
        }
    }

    private fun formatCount(n: Long): String = when {
        n >= 1_000_000 -> getString(R.string.count_m, n / 100_000 / 10.0)
        n >= 1_000 -> getString(R.string.count_k, n / 1000)
        else -> n.toString()
    }

    /**
     * Blocks in priority order: the network's own DNS servers, their /24
     * neighbourhoods, then the chosen operator or country, then manual input.
     */
    private fun buildBlocks(): List<Cidr> {
        val out = ArrayList<Cidr>()
        val info = net
        if (useNetwork.isChecked && info != null) {
            info.dnsServers.forEach { out.add(Cidr(it, 32)) }
            info.dnsServers.forEach { out.add(Ranges.slash24(it)) }
        }
        spinnerSets.getOrNull(rangeSpinner.selectedItemPosition)?.let { out.addAll(it.cidrs) }
        out.addAll(Ranges.parseManual(manual.text.toString()))
        return out
    }

    private fun updateEstimate() {
        val rate = rateSteps[rateBar.progress]
        rateLabel.text = getString(R.string.rate_label, rate)
        val total = Ranges.total(buildBlocks())
        if (total == 0L) { estimate.text = getString(R.string.estimate_empty); return }
        val secs = total / rate
        val time = when {
            secs < 90 -> getString(R.string.time_s, secs)
            secs < 5400 -> getString(R.string.time_m, secs / 60)
            else -> getString(R.string.time_h, secs / 3600.0)
        }
        estimate.text = getString(R.string.estimate, formatCount(total), time)
    }

    // ---- Scan ----

    private fun validZone(): String? {
        val z = Scanner.normalizeZone(zone.text.toString())
        if (z == null) {
            zone.error = getString(R.string.zone_invalid)
            zone.requestFocus()
            return null
        }
        store.zone = z
        zone.setText(z)
        return z
    }

    private fun validProfile(z: String): TunnelProfile? {
        saveTunnelFields()
        val key = pubkey.text.toString().trim()
        if (!TunnelProfile.isValidPublicKey(key)) {
            pubkey.error = getString(R.string.pubkey_invalid)
            pubkey.requestFocus()
            return null
        }
        return TunnelProfile(
            domain = z,
            publicKey = key,
            type = if (tunnelType.checkedRadioButtonId == R.id.typeNoiz) TunnelType.NOIZDNS else TunnelType.DNSTT,
            socksUser = socksUser.text.toString().takeIf { it.isNotBlank() },
            socksPass = socksPass.text.toString().takeIf { it.isNotBlank() },
        )
    }

    /** Bounded pool for real tunnel tests, as SlipNet's maxE2eConcurrency. */
    private fun e2ePool() = Executors.newFixedThreadPool(E2eTester.MAX_CONCURRENCY)

    private fun runE2e(ip: String, profile: TunnelProfile, full: Boolean, stop: AtomicBoolean) {
        if (stop.get()) return
        val r = e2eTester.test(ip, 53, profile, full, stop = stop)
        if (r.error == E2eError.STOPPED) return
        e2e[ip] = r
        runOnUiThread { renderResults() }
    }

    private fun startScan() {
        val z = validZone() ?: return
        if (validProfile(z) == null) return
        store.manual = manual.text.toString()
        val blocks = buildBlocks()
        if (blocks.isEmpty()) { toast(getString(R.string.estimate_empty)); return }
        if (net?.vpnActive == true) {
            AlertDialog.Builder(this)
                .setMessage(R.string.warn_vpn_dialog)
                .setPositiveButton(R.string.scan_anyway) { _, _ -> runScan(z, blocks) }
                .setNegativeButton(R.string.cancel, null)
                .show()
            return
        }
        runScan(z, blocks)
    }

    private fun runScan(z: String, blocks: List<Cidr>) {
        val stop = AtomicBoolean(false)
        setRunning(stop)
        val rate = rateSteps[rateBar.progress]
        val total = Ranges.total(blocks)
        val scanner = Scanner(z)
        val verifiers = Executors.newFixedThreadPool(3)
        val profile = validProfile(z) ?: run { finishRun(); return }
        val full = fullMode.isChecked
        val tunnels = e2ePool()
        val verifying = AtomicInteger()
        val good = AtomicInteger()
        stage.text = getString(R.string.stage_sweep)
        Thread {
            try {
                scanner.sweep(
                    targets = Ranges.addresses(blocks),
                    total = total,
                    ratePerSecond = rate,
                    stop = stop,
                    onHit = { hit ->
                        verifying.incrementAndGet()
                        verifiers.execute {
                            try {
                                if (!stop.get()) {
                                    val v = scanner.verify(hit.ip, stop = stop)
                                    // A verify cut short by Stop is incomplete; keep only finished ones.
                                    if (!stop.get() && v.verdict != Scanner.Verdict.FAIL) {
                                        results[v.ip] = v
                                        e2e.remove(v.ip)
                                        if (v.verdict == Scanner.Verdict.GOOD) good.incrementAndGet()
                                        runOnUiThread { renderResults() }
                                        verifying.incrementAndGet()
                                        tunnels.execute {
                                            try { runE2e(v.ip, profile, full, stop) } catch (_: Exception) {} finally { verifying.decrementAndGet() }
                                        }
                                    }
                                }
                            } catch (_: Exception) {
                            } finally { verifying.decrementAndGet() }
                        }
                    },
                    onProgress = { s -> runOnUiThread { showSweep(s, verifying.get(), good.get()) } },
                )
                verifiers.shutdown()
                if (verifying.get() > 0) runOnUiThread { stage.text = getString(R.string.stage_verify_tail) }
                verifiers.awaitTermination(10, TimeUnit.MINUTES)
                tunnels.shutdown()
                tunnels.awaitTermination(30, TimeUnit.MINUTES)
            } catch (e: Exception) {
                runOnUiThread { toast(e.message ?: e.toString()) }
            } finally {
                verifiers.shutdownNow()
                tunnels.shutdownNow()
                runOnUiThread {
                    stage.text = getString(if (stop.get()) R.string.stage_stopped else R.string.stage_done)
                    finishRun()
                }
            }
        }.start()
    }

    private fun showSweep(s: Scanner.SweepStats, verifying: Int, good: Int) {
        progress.progress = if (s.total == 0L) 0 else (s.sent * 1000 / s.total).toInt().coerceIn(0, 1000)
        progressText.text = getString(R.string.sweep_progress, formatCount(s.sent), formatCount(s.total), s.replied, s.hits, verifying, good)
        fun n(o: Outcome) = s.byOutcome[o] ?: 0
        breakdown.text = getString(R.string.breakdown, n(Outcome.FORGED), n(Outcome.EDNS_TOO_SMALL), n(Outcome.REFUSED), n(Outcome.SERVFAIL) + n(Outcome.TRUNCATED) + n(Outcome.OTHER))
    }

    private fun retestSaved() {
        val z = validZone() ?: return
        val profile = validProfile(z) ?: return
        val full = fullMode.isChecked
        val ips = results.keys.toList()
        if (ips.isEmpty()) { toast(getString(R.string.no_results)); return }
        val stop = AtomicBoolean(false)
        setRunning(stop)
        stage.text = getString(R.string.stage_retest)
        breakdown.text = ""
        val scanner = Scanner(z)
        val done = AtomicInteger()
        val pool = e2ePool()
        Thread {
            try {
                for (ip in ips) pool.execute {
                    if (stop.get()) return@execute
                    try {
                        val v = scanner.verify(ip, stop = stop)
                        if (!stop.get()) results[ip] = v
                        if (!stop.get() && v.verdict != Scanner.Verdict.FAIL) runE2e(ip, profile, full, stop)
                        else if (!stop.get()) e2e.remove(ip)
                    } catch (_: Exception) {}
                    val d = done.incrementAndGet()
                    runOnUiThread {
                        progress.progress = d * 1000 / ips.size
                        progressText.text = getString(R.string.retest_progress, d, ips.size)
                        renderResults()
                    }
                }
                pool.shutdown()
                pool.awaitTermination(30, TimeUnit.MINUTES)
            } finally {
                pool.shutdownNow()
                runOnUiThread {
                    stage.text = getString(if (stop.get()) R.string.stage_stopped else R.string.stage_done)
                    finishRun()
                }
            }
        }.start()
    }

    private fun setRunning(stop: AtomicBoolean) {
        stopFlag = stop
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        progressCard.visibility = View.VISIBLE
        progress.progress = 0
        progressText.text = ""
        breakdown.text = ""
        startBtn.text = getString(R.string.stop)
        retestBtn.isEnabled = false
    }

    private fun finishRun() {
        stopFlag = null
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        startBtn.text = getString(R.string.start)
        retestBtn.isEnabled = true
        store.saveResults(results.values)
        store.saveE2e(e2e)
        renderResults()
    }

    // ---- Results ----

    private fun sorted(): List<Scanner.Verified> =
        results.values.sortedWith(
            compareBy<Scanner.Verified> { if (e2e[it.ip]?.success == true) 0 else if (e2e[it.ip] == null) 1 else 2 }
                .thenBy { e2e[it.ip]?.takeIf { r -> r.success }?.handshakeMs ?: Long.MAX_VALUE }
                .thenBy { it.verdict.ordinal }.thenByDescending { it.score }.thenBy { it.medianMs })

    private fun renderResults() {
        val list = sorted()
        resultsBox.removeAllViews()
        val goodCount = list.count { e2e[it.ip]?.success == true }
        resultsTitle.text = getString(R.string.results_count, list.size, goodCount)
        empty.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
        for (v in list.take(300)) resultsBox.addView(row(v))
    }

    private fun row(v: Scanner.Verified): View {
        val color = ContextCompat.getColor(this, when (v.verdict) {
            Scanner.Verdict.GOOD -> R.color.ok
            Scanner.Verdict.WEAK -> R.color.warn
            Scanner.Verdict.FAIL -> R.color.fail
        })
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(10), 0, dp(10))
        }
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val ip = TextView(this).apply {
            text = v.ip
            textSize = 16f
            typeface = Typeface.MONOSPACE
            setTextColor(ContextCompat.getColor(context, R.color.text))
            textDirection = View.TEXT_DIRECTION_LTR
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }
        val badge = TextView(this).apply {
            text = when (v.verdict) {
                Scanner.Verdict.GOOD -> getString(R.string.v_good, v.score)
                Scanner.Verdict.WEAK -> getString(R.string.v_weak, v.score)
                Scanner.Verdict.FAIL -> getString(R.string.v_fail)
            }
            textSize = 13f
            setTextColor(color)
        }
        top.addView(ip); top.addView(badge)
        val detail = TextView(this).apply {
            text = if (v.verdict == Scanner.Verdict.FAIL) {
                getString(R.string.detail_fail, failLabel(v.lastFailure), ago(v.testedAt))
            } else {
                getString(R.string.detail, v.medianMs, v.replies, v.rounds, v.echoes, v.burstReplies, v.burstSent, ago(v.testedAt))
            }
            textSize = 12f
            setTextColor(ContextCompat.getColor(context, R.color.muted))
            setPadding(0, dp(3), 0, 0)
        }
        val tunnel = TextView(this).apply {
            val r = e2e[v.ip]
            text = when {
                r == null -> getString(R.string.e2e_pending)
                r.success && r.full -> getString(R.string.e2e_ok_full, r.handshakeMs, r.httpMs)
                r.success -> getString(R.string.e2e_ok, r.handshakeMs)
                else -> getString(R.string.e2e_fail, phaseLabel(r.phase), errorLabel(r))
            }
            textSize = 13f
            setTextColor(ContextCompat.getColor(context, when {
                r == null -> R.color.muted
                r.success -> R.color.ok
                else -> R.color.fail
            }))
            setPadding(0, dp(3), 0, 0)
        }
        box.addView(top); box.addView(detail); box.addView(tunnel)
        box.setOnClickListener { copy(v.ip); toast(getString(R.string.copied_one, v.ip)) }
        box.setOnLongClickListener { confirmRemove(v.ip); true }
        return box
    }

    private fun failLabel(o: Outcome?) = getString(when (o) {
        Outcome.FORGED -> R.string.f_forged
        Outcome.EDNS_TOO_SMALL -> R.string.f_edns
        Outcome.REFUSED -> R.string.f_refused
        Outcome.SERVFAIL -> R.string.f_servfail
        Outcome.TRUNCATED -> R.string.f_truncated
        null -> R.string.f_timeout
        else -> R.string.f_other
    })

    private fun phaseLabel(p: E2ePhase) = getString(when (p) {
        E2ePhase.TUNNEL_SETUP -> R.string.ph_setup
        E2ePhase.HANDSHAKE -> R.string.ph_handshake
        E2ePhase.HTTP_REQUEST -> R.string.ph_http
        E2ePhase.COMPLETED -> R.string.ph_done
    })

    private fun errorLabel(r: E2eResult): String = when (r.error) {
        E2eError.START_FAILED -> getString(R.string.err_start)
        E2eError.STARTUP_TIMEOUT -> getString(R.string.err_startup)
        E2eError.HANDSHAKE_FAILED -> getString(R.string.err_handshake)
        E2eError.SOCKS_AUTH_REJECTED -> getString(R.string.err_auth_rejected)
        E2eError.SOCKS_AUTH_FAILED -> getString(R.string.err_socks_auth)
        E2eError.SOCKS_CONNECT_FAILED -> getString(R.string.err_connect)
        E2eError.HTTP_FAILED -> getString(R.string.err_http)
        E2eError.HTTP_STATUS -> getString(R.string.err_http_status, r.httpStatus)
        E2eError.TIMEOUT -> getString(R.string.err_timeout)
        E2eError.STOPPED -> getString(R.string.err_stopped)
        null -> getString(R.string.err_handshake)
    }

    private fun ago(t: Long): String {
        val m = (System.currentTimeMillis() - t) / 60000
        return when {
            m < 1 -> getString(R.string.ago_now)
            m < 60 -> getString(R.string.ago_m, m)
            m < 60 * 48 -> getString(R.string.ago_h, m / 60)
            else -> getString(R.string.ago_d, m / 1440)
        }
    }

    /** Copy/share: only resolvers a real tunnel came up through. */
    private fun usable() = sorted().filter { e2e[it.ip]?.success == true }

    private fun copyList() {
        val list = usable()
        if (list.isEmpty()) { toast(getString(R.string.no_results)); return }
        copy(list.joinToString("\n") { it.ip })
        toast(getString(R.string.copied_n, list.size))
    }

    private fun shareList() {
        val list = usable()
        if (list.isEmpty()) { toast(getString(R.string.no_results)); return }
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, list.joinToString("\n") { it.ip })
        }
        startActivity(Intent.createChooser(send, getString(R.string.share)))
    }

    private fun confirmRemove(ip: String) {
        AlertDialog.Builder(this)
            .setMessage(getString(R.string.remove_one, ip))
            .setPositiveButton(R.string.remove) { _, _ -> results.remove(ip); e2e.remove(ip); store.saveResults(results.values); store.saveE2e(e2e); renderResults() }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun confirmClear() {
        if (running || results.isEmpty()) return
        AlertDialog.Builder(this)
            .setMessage(R.string.clear_confirm)
            .setPositiveButton(R.string.clear) { _, _ -> results.clear(); e2e.clear(); store.saveResults(emptyList()); store.saveE2e(e2e); renderResults() }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun copy(text: String) {
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("resolvers", text))
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}
