package com.hark.danscanner

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.security.SecureRandom
import java.util.concurrent.TimeUnit

class MainActivity : Activity() {

    private val ui = Handler(Looper.getMainLooper())
    private lateinit var h2: RadioButton
    private lateinit var h3: RadioButton
    private lateinit var fragment: CheckBox
    private lateinit var scanMode: Spinner
    private lateinit var noize: Spinner
    private lateinit var exit: EditText
    private lateinit var tlsVerify: CheckBox
    private lateinit var scanButton: Button
    private lateinit var status: TextView
    private lateinit var empty: TextView
    private lateinit var results: LinearLayout
    private lateinit var logView: TextView

    private val logLines = ArrayDeque<String>()
    private var logDirty = false
    @Volatile private var job: ScanJob? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        h2 = findViewById(R.id.h2)
        h3 = findViewById(R.id.h3)
        fragment = findViewById(R.id.fragment)
        scanMode = findViewById(R.id.scanMode)
        noize = findViewById(R.id.noize)
        exit = findViewById(R.id.exit)
        tlsVerify = findViewById(R.id.tlsVerify)
        scanButton = findViewById(R.id.scan)
        status = findViewById(R.id.status)
        empty = findViewById(R.id.empty)
        results = findViewById(R.id.results)
        logView = findViewById(R.id.log)

        scanMode.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, ScanArgs.SCAN_MODES)
        noize.adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, ScanArgs.NOIZE)
        loadPrefs()
        h2.setOnCheckedChangeListener { _, _ -> fragment.isEnabled = h2.isChecked }
        fragment.isEnabled = h2.isChecked

        scanButton.setOnClickListener { if (job == null) startScan() else stopScan() }
        findViewById<Button>(R.id.copyLog).setOnClickListener {
            copy("DAN Scanner log", Redactor.all(logLines.toList()))
        }
        findViewById<Button>(R.id.clearLog).setOnClickListener {
            logLines.clear()
            logView.text = ""
        }
    }

    override fun onDestroy() {
        if (isFinishing) job?.cancel()
        super.onDestroy()
    }

    private fun options(): ScanOptions = ScanOptions(
        h2 = h2.isChecked,
        fragment = fragment.isChecked,
        scan = scanMode.selectedItem as String,
        noize = noize.selectedItem as String,
        exit = ScanArgs.exitSpec(exit.text.toString()),
        tlsVerify = tlsVerify.isChecked,
    )

    private fun loadPrefs() {
        val p = getSharedPreferences("scan", MODE_PRIVATE)
        if (p.getBoolean("h2", true)) h2.isChecked = true else h3.isChecked = true
        fragment.isChecked = p.getBoolean("fragment", false)
        scanMode.setSelection(ScanArgs.SCAN_MODES.indexOf(p.getString("scan", "thorough")).coerceAtLeast(0))
        noize.setSelection(ScanArgs.NOIZE.indexOf(p.getString("noize", "gfw")).coerceAtLeast(0))
        exit.setText(p.getString("exit", ""))
        tlsVerify.isChecked = p.getBoolean("tls", true)
    }

    private fun savePrefs() {
        getSharedPreferences("scan", MODE_PRIVATE).edit()
            .putBoolean("h2", h2.isChecked)
            .putBoolean("fragment", fragment.isChecked)
            .putString("scan", scanMode.selectedItem as String)
            .putString("noize", noize.selectedItem as String)
            .putString("exit", exit.text.toString().trim())
            .putBoolean("tls", tlsVerify.isChecked)
            .apply()
    }

    private fun startScan() {
        val o = try {
            options()
        } catch (e: IllegalArgumentException) {
            status.text = e.message
            return
        }
        savePrefs()
        val exe = File(applicationInfo.nativeLibraryDir, "libaether.so")
        if (!exe.isFile) {
            status.text = getString(R.string.core_missing)
            return
        }
        val j = ScanJob(o, exe)
        job = j
        setRunning(true)
        status.text = getString(R.string.scanning, 0)
        Thread({ j.run() }, "dan-scan").start()
    }

    private fun stopScan() {
        job?.cancel()
    }

    private fun setRunning(on: Boolean) {
        scanButton.setText(if (on) R.string.stop else R.string.scan)
        for (v in listOf<View>(h2, h3, fragment, scanMode, noize, exit, tlsVerify)) v.isEnabled = !on
        if (!on) fragment.isEnabled = h2.isChecked
        if (on) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    private fun appendLog(line: String) = ui.post {
        logLines.addLast(line)
        while (logLines.size > MAX_LOG) logLines.removeFirst()
        if (!logDirty) {
            logDirty = true
            ui.postDelayed({
                logDirty = false
                logView.text = logLines.joinToString("\n")
            }, 300)
        }
    }

    private fun addResult(v: Verified) {
        empty.visibility = View.GONE
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 12, 0, 0)
        }
        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        texts.addView(TextView(this).apply {
            text = v.endpoint
            textSize = 20f
            typeface = android.graphics.Typeface.MONOSPACE
            textDirection = View.TEXT_DIRECTION_LTR
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.ok))
        })
        val details = buildList {
            add(getString(R.string.result_line, v.rtt))
            v.exit?.let { add(getString(R.string.result_exit, it)) }
            v.sni?.let { add(getString(R.string.result_sni, it)) }
        }.joinToString("  ·  ")
        texts.addView(TextView(this).apply {
            text = details
            setTextColor(ContextCompat.getColor(this@MainActivity, R.color.muted))
        })
        row.addView(texts, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        row.addView(Button(this, null, 0, com.google.android.material.R.style.Widget_Material3_Button_TextButton).apply {
            setText(R.string.copy)
            setOnClickListener { copy("gateway", v.endpoint) }
        })
        results.addView(row, 0)
    }

    private fun copy(label: String, text: String) {
        getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(label, text))
        Toast.makeText(this, R.string.copied, Toast.LENGTH_SHORT).show()
    }

    /** One run of the core: started, read until [ScanMatcher] has a verified gateway, then stopped. */
    private inner class ScanJob(private val o: ScanOptions, private val exe: File) {
        @Volatile private var cancelled = false
        @Volatile private var proc: Process? = null
        private val lock = Any()

        fun cancel() {
            cancelled = true
            synchronized(lock) { proc }?.let { kill(it) }
        }

        fun run() {
            var outcome: String
            var found: Verified? = null
            try {
                val coreDir = File(filesDir, "core").apply { mkdirs() }
                val host = randomLoopback()
                val port = freePort(host)
                val args = ScanArgs.build(o, File(coreDir, "scan.toml").absolutePath, applicationInfo.nativeLibraryDir, host, port)
                appendLog("$ libaether.so " + args.joinToString(" "))
                val pb = ProcessBuilder(listOf(exe.absolutePath) + args).directory(coreDir).redirectErrorStream(true)
                val ca = CaFile.write(noBackupFilesDir)
                pb.environment().apply {
                    val keep = PASS_THROUGH.mapNotNull { k -> get(k)?.let { k to it } }
                    clear()
                    putAll(keep)
                    put("PATH", "/system/bin:/system/xbin:/vendor/bin")
                    put("HOME", filesDir.absolutePath)
                    put("TMPDIR", cacheDir.absolutePath)
                    ca?.let { put("SSL_CERT_FILE", it.absolutePath) }
                }
                val p = synchronized(lock) {
                    if (cancelled) null else pb.start().also { proc = it }
                }
                if (p == null) {
                    finish(getString(R.string.stopped), null)
                    return
                }
                p.outputStream.close() // every answer comes from a flag
                val matcher = ScanMatcher(exitRuled = o.exit != null)
                var candidates = 0
                val deadline = System.currentTimeMillis() + TIMEOUT_MS
                val watchdog = Thread {
                    try {
                        while (p.isAlive && !cancelled) {
                            if (System.currentTimeMillis() > deadline) { kill(p); break }
                            Thread.sleep(1000)
                        }
                    } catch (_: InterruptedException) {
                    }
                }.apply { isDaemon = true; start() }
                p.inputStream.bufferedReader().useLines { lines ->
                    for (line in lines) {
                        appendLog(line)
                        if (matcher.isCandidate(line)) {
                            candidates++
                            val n = candidates
                            ui.post { if (job === this) status.text = getString(R.string.scanning, n) }
                        }
                        matcher.feed(line)?.let { found = it }
                        if (found != null || cancelled) break
                    }
                }
                kill(p)
                watchdog.interrupt()
                outcome = when {
                    found != null -> getString(R.string.found, found!!.endpoint)
                    cancelled -> getString(R.string.stopped)
                    System.currentTimeMillis() > deadline -> getString(R.string.timeout, TIMEOUT_MS / 60_000)
                    else -> getString(R.string.core_exited, runCatching { p.exitValue() }.getOrDefault(-1))
                }
            } catch (e: Exception) {
                outcome = e.message ?: e.javaClass.simpleName
            }
            finish(outcome, found)
        }

        private fun finish(text: String, v: Verified?) = ui.post {
            if (job !== this) return@post
            job = null
            setRunning(false)
            status.text = text
            v?.let { addResult(it) }
        }

        private fun kill(p: Process) {
            p.destroy()
            val ended = try { p.waitFor(3, TimeUnit.SECONDS) } catch (_: InterruptedException) { false }
            if (!ended) p.destroyForcibly()
        }
    }

    companion object {
        private const val MAX_LOG = 400
        private const val TIMEOUT_MS = 10 * 60_000L
        private val rng = SecureRandom()

        /** System variables passed through; none is read by the core as a setting. */
        private val PASS_THROUGH = listOf(
            "ANDROID_ROOT", "ANDROID_DATA", "ANDROID_STORAGE", "ANDROID_ART_ROOT", "ANDROID_I18N_ROOT",
            "ANDROID_TZDATA_ROOT", "ANDROID_RUNTIME_ROOT",
        )

        /** A random 127/8 address other than 127.0.0.1, for the SOCKS listener the scan never uses. */
        fun randomLoopback(): String {
            while (true) {
                val b = rng.nextInt(256)
                val c = rng.nextInt(256)
                val d = 1 + rng.nextInt(254)
                if (b == 0 && c == 0 && d == 1) continue
                return "127.$b.$c.$d"
            }
        }

        fun freePort(host: String): Int = ServerSocket(0, 1, InetAddress.getByName(host)).use { it.localPort }
    }
}
