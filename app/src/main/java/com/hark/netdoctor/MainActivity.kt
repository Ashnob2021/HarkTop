package com.hark.netdoctor

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.google.android.material.button.MaterialButton
import com.google.android.material.materialswitch.MaterialSwitch
import com.google.android.material.progressindicator.LinearProgressIndicator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : AppCompatActivity() {

    private lateinit var input: EditText
    private lateinit var steps: LinearLayout
    private lateinit var verdict: TextView
    private lateinit var progress: LinearProgressIndicator
    private lateinit var resultBox: LinearLayout
    private lateinit var jsonView: TextView
    private lateinit var btnRun: MaterialButton
    private lateinit var scroll: ScrollView
    private val stepViews = LinkedHashMap<String, Pair<TextView, TextView>>()
    private var job: Job? = null
    private var lastJson: String = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        input = findViewById(R.id.input)
        steps = findViewById(R.id.steps)
        verdict = findViewById(R.id.verdict)
        progress = findViewById(R.id.progress)
        resultBox = findViewById(R.id.resultBox)
        jsonView = findViewById(R.id.json)
        btnRun = findViewById(R.id.btnRun)
        scroll = findViewById(R.id.scroll)

        findViewById<MaterialButton>(R.id.btnPaste).setOnClickListener {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val t = cm.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString()
            if (!t.isNullOrBlank()) input.setText(t.trim()) else toast("کلیپ‌بورد خالی است")
        }
        btnRun.setOnClickListener { if (job?.isActive == true) cancel() else start() }
        findViewById<MaterialButton>(R.id.btnCopy).setOnClickListener {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("xray-config", lastJson))
            toast("کانفیگ کپی شد. در v2rayNG: + ← وارد کردن از کلیپ‌بورد")
        }
        findViewById<MaterialButton>(R.id.btnShare).setOnClickListener {
            val i = Intent(Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(Intent.EXTRA_TEXT, lastJson) }
            startActivity(Intent.createChooser(i, "ارسال کانفیگ"))
        }

        setupIos()

        if (intent?.action == Intent.ACTION_SEND) {
            intent.getStringExtra(Intent.EXTRA_TEXT)?.let { input.setText(it.trim()) }
        }
    }

    private var lastIosJson: String = ""

    /** The "convert for iOS" section under the diagnosis result. */
    private fun setupIos() {
        val iosInput = findViewById<EditText>(R.id.iosInput)
        val changes = findViewById<TextView>(R.id.iosChanges)
        val outBox = findViewById<View>(R.id.iosOutBox)
        val out = findViewById<TextView>(R.id.iosOut)
        val copy = findViewById<MaterialButton>(R.id.btnIosCopy)
        findViewById<MaterialButton>(R.id.btnIosPaste).setOnClickListener {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val t = cm.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString()
            if (!t.isNullOrBlank()) iosInput.setText(t.trim()) else toast("کلیپ‌بورد خالی است")
        }
        findViewById<MaterialButton>(R.id.btnIosFromResult).setOnClickListener {
            if (lastJson.isBlank()) toast("هنوز نتیجه‌ای از عیب‌یابی نیست") else iosInput.setText(lastJson)
        }
        findViewById<MaterialButton>(R.id.btnIosConvert).setOnClickListener {
            val text = iosInput.text.toString().trim()
            if (text.isEmpty()) { toast("اول کانفیگ JSON را بگذار"); return@setOnClickListener }
            try {
                val r = IosConverter.convert(text)
                lastIosJson = r.json
                changes.text = r.changes.joinToString("\n") { "• $it" }
                changes.setTextColor(color(R.color.ok))
                out.text = r.json
                outBox.visibility = View.VISIBLE
                copy.visibility = View.VISIBLE
            } catch (e: Exception) {
                changes.text = "این متن JSON معتبر نیست. لینک vless:// را اول بالا عیب‌یابی کن، بعد «از نتیجه‌ی بالا» را بزن."
                changes.setTextColor(color(R.color.fail))
                outBox.visibility = View.GONE
                copy.visibility = View.GONE
            }
            changes.visibility = View.VISIBLE
        }
        copy.setOnClickListener {
            val cm = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("xray-ios-config", lastIosJson))
            toast("کانفیگ iOS کپی شد")
        }
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    private fun cancel() {
        job?.cancel()
        progress.visibility = View.GONE
        btnRun.text = "شروع عیب‌یابی"
    }

    private fun start() {
        val link = input.text.toString().trim()
        if (link.isEmpty()) { toast("اول لینک کانفیگ را بگذار"); return }
        steps.removeAllViews(); stepViews.clear()
        verdict.visibility = View.GONE
        resultBox.visibility = View.GONE
        progress.visibility = View.VISIBLE
        btnRun.text = "توقف"
        val opts = Options(
            cfScan = findViewById<MaterialSwitch>(R.id.cfScan).isChecked,
            format = if (findViewById<RadioGroup>(R.id.format).checkedRadioButtonId == R.id.fmtClassic) OutputFormat.CLASSIC else OutputFormat.FINALMASK
        )
        job = lifecycleScope.launch {
            try {
                val report = Diagnoser(opts) { step -> runOnUiThread { render(step) } }.run(link)
                withContext(Dispatchers.Main) { showReport(report) }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                verdict.visibility = View.VISIBLE
                verdict.text = "خطا: ${e.message}"
                verdict.setTextColor(color(R.color.fail))
            } finally {
                progress.visibility = View.GONE
                btnRun.text = "شروع عیب‌یابی"
            }
        }
    }

    private fun color(id: Int) = ContextCompat.getColor(this, id)

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun render(step: Step) {
        val (title, detail) = stepViews.getOrPut(step.id) {
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundResource(R.drawable.bg_card)
                setPadding(dp(14), dp(12), dp(14), dp(12))
                layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT)
                    .apply { topMargin = dp(8) }
            }
            val t = TextView(this).apply { textSize = 15f; setTypeface(typeface, Typeface.BOLD) }
            val d = TextView(this).apply { textSize = 13f; setTextColor(color(R.color.muted)); setPadding(0, dp(4), 0, 0) }
            card.addView(t); card.addView(d)
            steps.addView(card)
            t to d
        }
        val (icon, col) = when (step.status) {
            Status.RUNNING -> "⏳" to R.color.text
            Status.OK -> "✅" to R.color.ok
            Status.WARN -> "⚠️" to R.color.warn
            Status.FAIL -> "❌" to R.color.fail
            Status.INFO -> "ℹ️" to R.color.info
        }
        title.text = "$icon  ${step.title}"
        title.setTextColor(color(col))
        detail.text = step.detail
        detail.visibility = if (step.detail.isBlank()) View.GONE else View.VISIBLE
        scroll.post { scroll.smoothScrollTo(0, steps.bottom) }
    }

    private fun showReport(r: Report) {
        verdict.visibility = View.VISIBLE
        verdict.text = (if (r.healthy) "✅ " else "⚠️ ") + r.verdict
        verdict.setTextColor(color(if (r.healthy) R.color.ok else R.color.warn))
        lastJson = r.json
        jsonView.text = r.json
        resultBox.visibility = View.VISIBLE
        scroll.post { scroll.smoothScrollTo(0, resultBox.top) }
    }
}
