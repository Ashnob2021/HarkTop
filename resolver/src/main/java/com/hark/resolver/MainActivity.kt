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
import com.hark.resolver.core.DnsTransport
import com.hark.resolver.core.SlipnetLink
import com.hark.resolver.core.TunnelProfile
import com.hark.resolver.core.TunnelType
import com.hark.resolver.core.Ipv4
import com.hark.resolver.core.RangeSet
import com.hark.resolver.core.Ranges
import com.hark.resolver.core.DnsScanResult
import com.hark.resolver.core.DnsScanner
import com.hark.resolver.core.PipelineStats
import com.hark.resolver.core.ResolverResult
import com.hark.resolver.core.ScanPipeline
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean

class MainActivity : AppCompatActivity() {

    private lateinit var store: Store
    private lateinit var ranges: List<RangeSet>
    private var net: NetworkInfo? = null
    private var detected: RangeSet? = null

    private lateinit var link: EditText
    private lateinit var linkSummary: TextView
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

    private val results = ConcurrentHashMap<String, ResolverResult>()
    private val e2eTester = E2eTester(GoTunnel)
    private var stopFlag: AtomicBoolean? = null
    private val running get() = stopFlag != null

    private val rateSteps = intArrayOf(25, 50, 100, 150, 200, 300, 400, 500, 700, 1000, 1500, 2000)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        store = Store(this)
        ranges = Network.loadRanges(this)

        link = findViewById(R.id.link)
        linkSummary = findViewById(R.id.linkSummary)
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
        findViewById<Button>(R.id.importLink).setOnClickListener { importLink(link.text.toString()) }
        findViewById<Button>(R.id.pasteLink).setOnClickListener {
            val clip = getSystemService(ClipboardManager::class.java).primaryClip
            val text = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(this)?.toString().orEmpty()
            if (text.isBlank()) toast(getString(R.string.link_clip_empty)) else importLink(text)
        }
        findViewById<Button>(R.id.forgetTunnel).setOnClickListener { confirmForget() }
        updateLinkSummary()
        startBtn.setOnClickListener { if (running) stopFlag?.set(true) else startScan() }
        retestBtn.setOnClickListener { if (!running) retestSaved() }
        findViewById<Button>(R.id.copyList).setOnClickListener { copyList() }
        findViewById<Button>(R.id.share).setOnClickListener { shareList() }
        findViewById<Button>(R.id.clear).setOnClickListener { confirmClear() }

        store.loadResults().forEach { results[it.ip] = it }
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

    // ---- SlipNet profile link ----

    private fun importLink(text: String) {
        when (val r = SlipnetLink.parse(text)) {
            is SlipnetLink.Result.Ok -> {
                val p = r.profile
                zone.setText(p.domain)
                zone.error = null
                pubkey.setText(p.publicKey)
                pubkey.error = null
                tunnelType.check(if (p.type == TunnelType.NOIZDNS) R.id.typeNoiz else R.id.typeDnstt)
                socksUser.setText(p.socksUser.orEmpty())
                socksPass.setText(p.socksPass.orEmpty())
                store.zone = p.domain
                saveTunnelFields()
                store.linkName = r.name
                store.ssh = p.ssh
                store.payloadSize = p.payloadSize
                store.authoritative = p.authoritative
                store.tcp = p.transport == DnsTransport.TCP
                link.setText("")
                link.error = null
                updateLinkSummary(r.transportReplaced)
                toast(getString(R.string.link_ok, r.name))
            }
            is SlipnetLink.Result.Failed -> {
                link.error = linkError(r)
                link.requestFocus()
            }
        }
    }

    private fun linkError(r: SlipnetLink.Result.Failed): String = when (r.error) {
        SlipnetLink.Error.EMPTY -> getString(R.string.le_empty)
        SlipnetLink.Error.NOT_A_LINK -> getString(R.string.le_not_link)
        SlipnetLink.Error.ENCRYPTED -> getString(R.string.le_encrypted)
        SlipnetLink.Error.BAD_BASE64 -> getString(R.string.le_base64)
        SlipnetLink.Error.UNSUPPORTED_VERSION -> getString(R.string.le_version)
        SlipnetLink.Error.TOO_FEW_FIELDS -> getString(R.string.le_fields)
        SlipnetLink.Error.UNSUPPORTED_TYPE, SlipnetLink.Error.UNKNOWN_TYPE -> getString(R.string.le_type, r.detail)
        SlipnetLink.Error.NAME_REQUIRED -> getString(R.string.le_name)
        SlipnetLink.Error.DOMAIN_REQUIRED -> getString(R.string.le_domain)
        SlipnetLink.Error.RESOLVER_REQUIRED -> getString(R.string.le_resolver)
        SlipnetLink.Error.BAD_PORT -> getString(R.string.le_port)
        SlipnetLink.Error.BAD_PUBLIC_KEY -> getString(R.string.le_key)
    }

    /** Name, type and the options only a link sets; never the key or the password. */
    private fun updateLinkSummary(transportReplaced: Boolean = false) {
        val name = store.linkName
        if (name.isEmpty()) { linkSummary.visibility = View.GONE; return }
        val type = getString(if (store.noizdns) R.string.type_noizdns else R.string.type_dnstt)
        val opts = ArrayList<String>()
        if (store.ssh) opts.add(getString(R.string.opt_ssh))
        if (store.socksUser.isNotBlank() && store.socksPass.isNotBlank()) opts.add(getString(R.string.opt_auth))
        if (store.payloadSize > 0) opts.add(getString(R.string.opt_payload, store.payloadSize))
        if (store.authoritative) opts.add(getString(R.string.opt_authoritative))
        if (store.tcp) opts.add(getString(R.string.opt_tcp))
        var text = getString(R.string.link_summary, name, type, store.zone) + (if (opts.isEmpty()) "" else "\n" + opts.joinToString(" · "))
        if (transportReplaced) text += "\n" + getString(R.string.opt_transport_replaced)
        linkSummary.text = text
        linkSummary.visibility = View.VISIBLE
    }

    private fun confirmForget() {
        if (running) return
        AlertDialog.Builder(this)
            .setMessage(R.string.link_forget_confirm)
            .setPositiveButton(R.string.clear) { _, _ ->
                store.forgetTunnel()
                for (e in listOf(link, zone, pubkey, socksUser, socksPass)) { e.setText(""); e.error = null }
                tunnelType.check(R.id.typeDnstt)
                updateLinkSummary()
                toast(getString(R.string.link_forgot))
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    // ---- Scan ----

    private fun validZone(): String? {
        val z = TunnelProfile.normalizeDomain(zone.text.toString())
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
            ssh = store.ssh,
            payloadSize = store.payloadSize,
            authoritative = store.authoritative,
            transport = if (store.tcp) DnsTransport.TCP else DnsTransport.UDP,
        )
    }

    private fun currentProfile(): TunnelProfile? {
        val z = validZone() ?: return null
        return validProfile(z)
    }

    private fun startScan() {
        val profile = currentProfile() ?: return
        store.manual = manual.text.toString()
        val blocks = buildBlocks()
        if (blocks.isEmpty()) { toast(getString(R.string.estimate_empty)); return }
        if (net?.vpnActive == true) {
            AlertDialog.Builder(this)
                .setMessage(R.string.warn_vpn_dialog)
                .setPositiveButton(R.string.scan_anyway) { _, _ -> runScan(profile, blocks) }
                .setNegativeButton(R.string.cancel, null)
                .show()
            return
        }
        runScan(profile, blocks)
    }

    private fun newPipeline(profile: TunnelProfile, dns: DnsScanner) =
        ScanPipeline(dns, e2eTester, profile, full = fullMode.isChecked)

    private fun listener(retest: Boolean) = object : ScanPipeline.Listener {
        override fun onProgress(stats: PipelineStats) = runOnUiThread { showProgress(stats, retest) }
        override fun onResult(result: ResolverResult) {
            results[result.ip] = result
            runOnUiThread { renderResults() }
        }
    }

    private fun runScan(profile: TunnelProfile, blocks: List<Cidr>) {
        val stop = AtomicBoolean(false)
        setRunning(stop)
        val rate = rateSteps[rateBar.progress]
        val total = Ranges.total(blocks)
        stage.text = getString(R.string.stage_scan)
        Thread {
            try {
                DnsScanner(profile.domain, transport = profile.transport, querySize = profile.payloadSize).use { dns ->
                    newPipeline(profile, dns).run(Ranges.addresses(blocks), total, rate, stop, listener(false))
                }
            } catch (e: Exception) {
                runOnUiThread { toast(e.message ?: e.toString()) }
            } finally {
                runOnUiThread {
                    stage.text = getString(if (stop.get()) R.string.stage_stopped else R.string.stage_done)
                    finishRun()
                }
            }
        }.start()
    }

    private fun retestSaved() {
        val profile = currentProfile() ?: return
        val ips = sorted().map { it.ip }
        if (ips.isEmpty()) { toast(getString(R.string.no_results)); return }
        val stop = AtomicBoolean(false)
        setRunning(stop)
        stage.text = getString(R.string.stage_retest)
        Thread {
            try {
                DnsScanner(profile.domain, transport = profile.transport, querySize = profile.payloadSize).use { dns ->
                    newPipeline(profile, dns).retest(ips, stop, listener(true))
                }
            } catch (e: Exception) {
                runOnUiThread { toast(e.message ?: e.toString()) }
            } finally {
                runOnUiThread {
                    stage.text = getString(if (stop.get()) R.string.stage_stopped else R.string.stage_done)
                    finishRun()
                }
            }
        }.start()
    }

    private fun showProgress(s: PipelineStats, retest: Boolean) {
        progress.progress = if (s.total == 0L) 0 else (s.sent * 1000 / s.total).toInt().coerceIn(0, 1000)
        progressText.text = if (retest) {
            getString(R.string.retest_progress, s.dnsDone, s.total)
        } else {
            getString(R.string.scan_progress, formatCount(s.sent), formatCount(s.total), s.alive)
        }
        breakdown.text = getString(R.string.pipeline_progress, s.dnsDone, s.dnsPassed, ScanPipeline.DEFAULT_MIN_SCORE,
            s.e2eDone, s.e2eQueued, s.e2ePassed)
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
        renderResults()
    }

    // ---- Results ----

    private fun sorted(): List<ResolverResult> = results.values.sortedWith(ResolverResult.RANKING)

    private fun renderResults() {
        val list = sorted()
        resultsBox.removeAllViews()
        resultsTitle.text = getString(R.string.results_count, list.size, list.count { it.works })
        empty.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
        for (v in list.take(300)) resultsBox.addView(row(v))
    }

    private fun row(v: ResolverResult): View {
        val r = v.e2e
        val color = ContextCompat.getColor(this, when {
            r == null -> R.color.muted
            r.success -> R.color.ok
            else -> R.color.fail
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
            text = when {
                r == null -> getString(R.string.badge_untested)
                r.success -> getString(R.string.badge_ok)
                else -> getString(R.string.badge_fail)
            }
            textSize = 13f
            setTextColor(color)
        }
        top.addView(ip); top.addView(badge)
        val dnsLine = TextView(this).apply {
            val d = v.dns
            text = if (d == null) getString(R.string.dns_dead, ago(v.testedAt))
                else getString(R.string.dns_line, d.score, DnsScanResult.MAX_SCORE, d.responseMs, ago(v.testedAt))
            textSize = 12f
            setTextColor(ContextCompat.getColor(context, R.color.muted))
            setPadding(0, dp(3), 0, 0)
        }
        val checks = TextView(this).apply {
            text = v.dns?.details ?: ""
            visibility = if (v.dns == null) View.GONE else View.VISIBLE
            textSize = 11f
            typeface = Typeface.MONOSPACE
            textDirection = View.TEXT_DIRECTION_LTR
            setTextColor(ContextCompat.getColor(context, R.color.muted))
            setPadding(0, dp(2), 0, 0)
        }
        val tunnel = TextView(this).apply {
            text = when {
                r == null -> getString(if (v.dns == null) R.string.e2e_skipped_dead else R.string.e2e_skipped)
                r.success && r.full -> getString(R.string.e2e_ok_full, r.handshakeMs, r.httpMs)
                r.success -> getString(R.string.e2e_ok, r.handshakeMs)
                else -> getString(R.string.e2e_fail, phaseLabel(r.phase), errorLabel(r))
            }
            textSize = 13f
            setTextColor(color)
            setPadding(0, dp(3), 0, 0)
        }
        box.addView(top); box.addView(dnsLine); box.addView(checks); box.addView(tunnel)
        box.setOnClickListener { copy(v.ip); toast(getString(R.string.copied_one, v.ip)) }
        box.setOnLongClickListener { confirmRemove(v.ip); true }
        return box
    }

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

    /** Copy/share: only resolvers a real tunnel came up through, best first. */
    private fun usable() = sorted().filter { it.works }

    private fun copyList() {
        val list = usable()
        if (list.isEmpty()) { toast(getString(R.string.no_working)); return }
        copy(list.joinToString("\n") { it.ip })
        toast(getString(R.string.copied_n, list.size))
    }

    private fun shareList() {
        val list = usable()
        if (list.isEmpty()) { toast(getString(R.string.no_working)); return }
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, list.joinToString("\n") { it.ip })
        }
        startActivity(Intent.createChooser(send, getString(R.string.share)))
    }

    private fun confirmRemove(ip: String) {
        if (running) return
        AlertDialog.Builder(this)
            .setMessage(getString(R.string.remove_one, ip))
            .setPositiveButton(R.string.remove) { _, _ -> results.remove(ip); store.saveResults(results.values); renderResults() }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun confirmClear() {
        if (running || results.isEmpty()) return
        AlertDialog.Builder(this)
            .setMessage(R.string.clear_confirm)
            .setPositiveButton(R.string.clear) { _, _ -> results.clear(); store.saveResults(emptyList()); renderResults() }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun copy(text: String) {
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("resolvers", text))
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
}
