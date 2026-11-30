package com.hark.netdoctor

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.EditText
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/**
 * The resolver-scanner section at the bottom of the main screen: sweep
 * a range for resolvers that reach the tunnel server, then rank the ones
 * found by latency, loss and EDNS. Good resolvers are saved so that,
 * during a shutdown, "re-test saved" checks only them.
 */
class ResolverPanel(private val activity: AppCompatActivity) {

    private val prefs = activity.getSharedPreferences("resolver_scan", Context.MODE_PRIVATE)
    private val zone: EditText = activity.findViewById(R.id.zone)
    private val source: Spinner = activity.findViewById(R.id.rangeSource)
    private val manual: EditText = activity.findViewById(R.id.manualRange)
    private val rate: EditText = activity.findViewById(R.id.rate)
    private val estimate: TextView = activity.findViewById(R.id.scanEstimate)
    private val status: TextView = activity.findViewById(R.id.scanStatus)
    private val results: TextView = activity.findViewById(R.id.scanResults)
    private val btnScan: MaterialButton = activity.findViewById(R.id.btnScan)
    private val btnRecheck: MaterialButton = activity.findViewById(R.id.btnRecheck)
    private val btnCopy: MaterialButton = activity.findViewById(R.id.btnCopyResolvers)
    private val sources: List<RangeSource> = DnsScan.loadSources(activity)
    private var job: Job? = null
    private var sweepJob: Job? = null
    private var ranked: List<RankedResolver> = emptyList()

    private val manualIndex get() = sources.size

    init {
        zone.setText(prefs.getString("zone", ""))
        val labels = sources.map { "${it.label} — ${fmtCount(it.addressCount)} آدرس" } + "بازه‌ی دستی"
        source.adapter = ArrayAdapter(activity, android.R.layout.simple_spinner_dropdown_item, labels)
        source.setSelection(prefs.getInt("source", 0).coerceIn(0, manualIndex))
        source.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                (view as? TextView)?.setTextColor(ContextCompat.getColor(activity, R.color.text))
                manual.visibility = if (position == manualIndex) View.VISIBLE else View.GONE
                prefs.edit().putInt("source", position).apply()
                updateEstimate()
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }
        val watcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) = updateEstimate()
        }
        manual.addTextChangedListener(watcher)
        rate.addTextChangedListener(watcher)
        btnScan.setOnClickListener { if (job?.isActive == true) stop() else scan() }
        btnRecheck.setOnClickListener { if (job?.isActive == true) stop() else recheck() }
        btnCopy.setOnClickListener {
            val text = ranked.filter { it.lossPercent < 100 }.joinToString("\n") { it.ip }
            val cm = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("resolvers", text))
            toast("ریزالورها کپی شد")
        }
        val saved = savedResolvers()
        status.text = if (saved.isEmpty()) "هنوز ریزالوری ذخیره نشده." else "${saved.size} ریزالور ذخیره‌شده از اسکن‌های قبلی."
        updateEstimate()
    }

    private fun toast(s: String) = Toast.makeText(activity, s, Toast.LENGTH_LONG).show()

    private fun fmtCount(n: Long) = "%,d".format(n)

    private fun rateValue() = rate.text.toString().toIntOrNull()?.coerceIn(10, 5000) ?: 300

    private fun selectedCidrs(): List<String> =
        if (source.selectedItemPosition == manualIndex) DnsScan.parseManual(manual.text.toString())
        else sources.getOrNull(source.selectedItemPosition)?.cidrs.orEmpty()

    private fun updateEstimate() {
        val total = selectedCidrs().sumOf { DnsScan.cidrSize(it) }
        val seconds = total / rateValue()
        val time = when {
            seconds < 90 -> "$seconds ثانیه"
            seconds < 5400 -> "${seconds / 60} دقیقه"
            else -> "${seconds / 3600} ساعت"
        }
        estimate.text = "${fmtCount(total)} آدرس · حدود $time با این سرعت. هر وقت بخواهی می‌توانی متوقفش کنی."
    }

    private fun savedResolvers(): List<String> =
        prefs.getString("saved", "").orEmpty().split("\n").filter { it.isNotBlank() }

    private fun save(ips: Collection<String>) {
        prefs.edit().putString("saved", ips.distinct().joinToString("\n")).apply()
    }

    private fun zoneOrNull(): String? {
        val z = DnsScan.normalizeZone(zone.text.toString())
        if (z == null) { toast("دامنه‌ی تونل را درست وارد کن، مثل t.example.com"); return null }
        prefs.edit().putString("zone", z).apply()
        return z
    }

    private fun setRunning(running: Boolean, scanning: Boolean) {
        btnScan.text = if (running && scanning) "توقف" else "شروع اسکن"
        btnRecheck.text = if (running && !scanning) "توقف" else "تست دوباره‌ی ذخیره‌ها"
        btnScan.isEnabled = !running || scanning
        btnRecheck.isEnabled = !running || !scanning
    }

    /** During a sweep, stops only the sweep; otherwise stops the ranking. */
    private fun stop() {
        val sweep = sweepJob
        if (sweep != null && sweep.isActive) sweep.cancel() else job?.cancel()
    }

    private fun scan() {
        val z = zoneOrNull() ?: return
        val cidrs = selectedCidrs()
        if (cidrs.isEmpty()) { toast("بازه‌ای برای اسکن نیست"); return }
        val found = ConcurrentHashMap<String, FoundResolver>()
        results.visibility = View.GONE
        btnCopy.visibility = View.GONE
        setRunning(true, scanning = true)
        job = activity.lifecycleScope.launch {
            // The sweep runs as its own child so that a stop ends only the sweep:
            // what it found is then still saved, ranked and shown.
            val sweep = launch {
                DnsScan.sweep(cidrs, z, rateValue(), onFound = { found[it.ip] = it }) { p ->
                    activity.runOnUiThread {
                        val pct = if (p.total == 0L) 0 else (p.sent * 100 / p.total)
                        status.text = "اسکن: ${fmtCount(p.sent)} از ${fmtCount(p.total)} ($pct٪) · جواب داد: ${p.alive} · به بیرون رسید: ${p.good}"
                    }
                }
            }
            sweepJob = sweep
            sweep.join()
            sweepJob = null
            val goodIps = good(found)
            val noOut = found.values.count { it.kind == ResolverKind.NO_OUTSIDE }
            if (goodIps.isNotEmpty()) save(savedResolvers() + goodIps)
            status.append(if (sweep.isCancelled) "\nاسکن متوقف شد." else "\nپایان اسکن.")
            status.append(" ${goodIps.size} ریزالور به سرور تو رسید و ذخیره شد؛ $noOut ریزالور جواب داد ولی نرسید.")
            if (goodIps.isEmpty()) {
                setRunning(false, scanning = true)
            } else {
                setRunning(true, scanning = false)
                rankAndShow(goodIps, z, header = "رتبه‌بندی ${goodIps.size} ریزالور پیدا شده…")
            }
        }
    }

    private fun good(found: Map<String, FoundResolver>) =
        found.values.filter { it.kind == ResolverKind.REACHES_OUT }.sortedBy { it.latencyMs }.map { it.ip }

    private fun recheck() {
        val z = zoneOrNull() ?: return
        val saved = savedResolvers()
        if (saved.isEmpty()) { toast("هنوز ریزالوری ذخیره نشده؛ اول اسکن کن"); return }
        setRunning(true, scanning = false)
        job = activity.lifecycleScope.launch {
            rankAndShow(saved, z, header = "تست دوباره‌ی ${saved.size} ریزالور ذخیره‌شده…")
        }
    }

    /** Ranks [ips] and shows them; must run inside the panel's job. */
    private suspend fun rankAndShow(ips: List<String>, z: String, header: String) {
        val out = mutableListOf<RankedResolver>()
        activity.runOnUiThread { status.append("\n$header") }
        try {
            DnsScan.rank(ips, z) { r ->
                out.add(r)
                val snapshot = out.toList()
                activity.runOnUiThread { show(snapshot) }
            }
        } finally {
            val working = out.filter { it.lossPercent < 100 }
            ranked = out.toList()
            activity.runOnUiThread {
                show(out.toList())
                status.append("\nسالم: ${working.size} از ${out.size}.")
                setRunning(false, scanning = false)
            }
        }
    }

    private fun show(list: List<RankedResolver>) {
        val sorted = list.sortedWith(compareBy<RankedResolver> { it.lossPercent }.thenBy { if (it.medianMs < 0) Long.MAX_VALUE else it.medianMs })
        ranked = sorted
        val lines = sorted.take(100).joinToString("\n") { r ->
            if (r.lossPercent >= 100) "${r.ip.padEnd(16)} dead"
            else "${r.ip.padEnd(16)} ${"${r.medianMs}ms".padEnd(7)} loss ${r.lossPercent}%  ${if (r.edns) "EDNS" else "no-EDNS"}"
        }
        results.text = lines
        results.visibility = if (lines.isEmpty()) View.GONE else View.VISIBLE
        btnCopy.visibility = if (sorted.any { it.lossPercent < 100 }) View.VISIBLE else View.GONE
    }
}
