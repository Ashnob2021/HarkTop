package com.hark.kharj

import android.graphics.Typeface
import android.os.Bundle
import android.text.Editable
import android.text.InputType
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.inputmethod.EditorInfo
import android.widget.ArrayAdapter
import android.widget.AutoCompleteTextView
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.NumberPicker
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.android.material.button.MaterialButton
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder

class MainActivity : AppCompatActivity() {

    private lateinit var db: Db
    private var day = JDate.today()
    private var from = JDate(day.y, day.m, 1)
    private var to = day

    private lateinit var btnDate: MaterialButton
    private lateinit var itemInput: AutoCompleteTextView
    private lateinit var priceInput: EditText
    private lateinit var priceHint: TextView
    private lateinit var dayTotal: TextView
    private lateinit var dayList: LinearLayout
    private lateinit var btnFrom: MaterialButton
    private lateinit var btnTo: MaterialButton
    private lateinit var filterInput: AutoCompleteTextView
    private lateinit var reportOut: LinearLayout
    private lateinit var scroll: ScrollView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        db = Db(this)
        scroll = findViewById(R.id.scroll)
        btnDate = findViewById(R.id.btnDate)
        itemInput = findViewById(R.id.itemInput)
        priceInput = findViewById(R.id.priceInput)
        priceHint = findViewById(R.id.priceHint)
        dayTotal = findViewById(R.id.dayTotal)
        dayList = findViewById(R.id.dayList)
        btnFrom = findViewById(R.id.btnFrom)
        btnTo = findViewById(R.id.btnTo)
        filterInput = findViewById(R.id.filterInput)
        reportOut = findViewById(R.id.reportOut)

        findViewById<MaterialButtonToggleGroup>(R.id.tabs).addOnButtonCheckedListener { _, id, checked ->
            if (!checked) return@addOnButtonCheckedListener
            val report = id == R.id.tabReport
            findViewById<View>(R.id.addScreen).visibility = if (report) View.GONE else View.VISIBLE
            findViewById<View>(R.id.reportScreen).visibility = if (report) View.VISIBLE else View.GONE
            if (report) refreshSuggestions()
        }

        // ثبت خرج
        btnDate.setOnClickListener { pickDate(day) { day = it; showDay() } }
        findViewById<MaterialButton>(R.id.btnPrevDay).setOnClickListener { day = day.plusDays(-1); showDay() }
        findViewById<MaterialButton>(R.id.btnNextDay).setOnClickListener { day = day.plusDays(1); showDay() }
        priceInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
            override fun afterTextChanged(s: Editable?) {
                priceHint.text = Fa.parseNumber(s.toString())?.let { Fa.money(it) } ?: ""
            }
        })
        priceInput.setOnEditorActionListener { _, action, _ ->
            if (action == EditorInfo.IME_ACTION_DONE) { add(); true } else false
        }
        findViewById<MaterialButton>(R.id.btnAdd).setOnClickListener { add() }

        // گزارش
        btnFrom.setOnClickListener { pickDate(from) { from = it; showRange() } }
        btnTo.setOnClickListener { pickDate(to) { to = it; showRange() } }
        findViewById<MaterialButton>(R.id.btnThisMonth).setOnClickListener {
            val t = JDate.today(); from = JDate(t.y, t.m, 1); to = JDate(t.y, t.m, Jalali.monthLength(t.y, t.m)); showRange(); report()
        }
        findViewById<MaterialButton>(R.id.btnLastMonth).setOnClickListener {
            val t = JDate.today()
            val (y, m) = if (t.m == 1) (t.y - 1) to 12 else t.y to t.m - 1
            from = JDate(y, m, 1); to = JDate(y, m, Jalali.monthLength(y, m)); showRange(); report()
        }
        findViewById<MaterialButton>(R.id.btnThisYear).setOnClickListener {
            val t = JDate.today(); from = JDate(t.y, 1, 1); to = JDate(t.y, 12, Jalali.monthLength(t.y, 12)); showRange(); report()
        }
        findViewById<MaterialButton>(R.id.btnReport).setOnClickListener { report() }

        showDay()
        showRange()
        refreshSuggestions()
    }

    // ---------- ثبت خرج ----------

    private fun add() {
        val item = Fa.normItem(itemInput.text.toString())
        val price = Fa.parseNumber(priceInput.text.toString())
        if (item.isEmpty()) { toast("اسم کالا را بنویس"); return }
        if (price == null || price <= 0) { toast("قیمت را بنویس"); return }
        db.add(day.key, item, price)
        itemInput.setText("")
        priceInput.setText("")
        itemInput.requestFocus()
        refreshSuggestions()
        showDay()
    }

    private fun showDay() {
        btnDate.text = "${day.weekday()} $day"
        val list = db.onDay(day.key)
        dayTotal.text = if (list.isEmpty()) "برای این روز چیزی ثبت نشده" else "جمع امروز: ${Fa.money(list.sumOf { it.price })}"
        dayList.removeAllViews()
        list.forEach { e ->
            dayList.addView(row(e.item, Fa.money(e.price)).apply { setOnClickListener { edit(e) } })
        }
    }

    private fun edit(e: Expense) {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), 0) }
        val name = EditText(this).apply { setText(e.item); hint = "کالا" }
        val price = EditText(this).apply { setText(e.price.toString()); inputType = InputType.TYPE_CLASS_NUMBER; hint = "قیمت (تومان)" }
        box.addView(name); box.addView(price)
        MaterialAlertDialogBuilder(this)
            .setTitle("ویرایش")
            .setView(box)
            .setPositiveButton("ذخیره") { _, _ ->
                val n = Fa.normItem(name.text.toString())
                val p = Fa.parseNumber(price.text.toString())
                if (n.isNotEmpty() && p != null && p > 0) { db.update(e.id, n, p); refreshSuggestions(); showDay() }
                else toast("کالا و قیمت نباید خالی باشند")
            }
            .setNeutralButton("حذف") { _, _ ->
                MaterialAlertDialogBuilder(this)
                    .setMessage("«${e.item}» به مبلغ ${Fa.money(e.price)} حذف شود؟")
                    .setPositiveButton("حذف") { _, _ -> db.delete(e.id); showDay() }
                    .setNegativeButton("نه", null)
                    .show()
            }
            .setNegativeButton("انصراف", null)
            .show()
    }

    // ---------- گزارش ----------

    private fun showRange() {
        btnFrom.text = "از $from"
        btnTo.text = "تا $to"
    }

    private fun report() {
        if (from > to) { toast("تاریخ «از» بعد از «تا» است"); return }
        reportOut.removeAllViews()
        val filter = Fa.normItem(filterInput.text.toString()).ifEmpty { null }
        val range = "از $from تا $to"
        if (filter != null) {
            val list = db.inRange(from.key, to.key, filter)
            reportOut.addView(summary(
                "«$filter»: ${Fa.money(list.sumOf { it.price })}",
                if (list.isEmpty()) "در این بازه خریده نشده · $range"
                else "${Fa.digits(list.size.toString())} بار در ${Fa.digits(list.map { it.date }.distinct().size.toString())} روز · $range"
            ))
            list.forEach { e -> reportOut.addView(row(JDate.fromKey(e.date).toString(), Fa.money(e.price))) }
        } else {
            val sums = db.sumsByItem(from.key, to.key)
            val total = sums.sumOf { it.total }
            val count = sums.sumOf { it.count }
            reportOut.addView(summary(
                "جمع کل: ${Fa.money(total)}",
                if (count == 0) "در این بازه خرجی ثبت نشده · $range"
                else "${Fa.digits(count.toString())} خرید، ${Fa.digits(sums.size.toString())} کالا · $range"
            ))
            sums.forEach { s ->
                reportOut.addView(row("${s.item}  ×${Fa.digits(s.count.toString())}", Fa.money(s.total)).apply {
                    setOnClickListener { filterInput.setText(s.item); filterInput.dismissDropDown(); report() }
                })
            }
            if (sums.isNotEmpty()) reportOut.addView(TextView(this).apply {
                text = "روی هر کالا بزن تا خریدهایش را جدا ببینی"
                setTextColor(color(R.color.muted)); textSize = 12f; setPadding(0, dp(8), 0, 0)
            })
        }
        scroll.post { scroll.smoothScrollTo(0, reportOut.top) }
    }

    // ---------- ابزار ----------

    private fun refreshSuggestions() {
        val names = db.itemNames()
        itemInput.setAdapter(ArrayAdapter(this, android.R.layout.simple_dropdown_item_1line, names))
        filterInput.setAdapter(ArrayAdapter(this, android.R.layout.simple_dropdown_item_1line, names))
    }

    private fun pickDate(start: JDate, done: (JDate) -> Unit) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER; layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        val yp = NumberPicker(this).apply {
            minValue = 1390; maxValue = 1430; value = start.y.coerceIn(1390, 1430)
            setFormatter { Fa.digits(it.toString()) }
        }
        val mp = NumberPicker(this).apply { minValue = 1; maxValue = 12; displayedValues = Jalali.MONTHS; value = start.m }
        val dp = NumberPicker(this).apply { minValue = 1; maxValue = Jalali.monthLength(start.y, start.m); value = start.d; setFormatter { Fa.digits(it.toString()) } }
        val fix = { dp.maxValue = Jalali.monthLength(yp.value, mp.value) }
        yp.setOnValueChangedListener { _, _, _ -> fix() }
        mp.setOnValueChangedListener { _, _, _ -> fix() }
        box.addView(dp); box.addView(mp); box.addView(yp)
        MaterialAlertDialogBuilder(this)
            .setTitle("انتخاب تاریخ")
            .setView(box)
            .setPositiveButton("تأیید") { _, _ -> done(JDate(yp.value, mp.value, dp.value)) }
            .setNeutralButton("امروز") { _, _ -> done(JDate.today()) }
            .setNegativeButton("انصراف", null)
            .show()
    }

    private fun summary(title: String, sub: String) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        setBackgroundResource(R.drawable.bg_card)
        setPadding(dp(14), dp(12), dp(14), dp(12))
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(12) }
        addView(TextView(context).apply { text = title; textSize = 17f; setTypeface(typeface, Typeface.BOLD); setTextColor(color(R.color.accent)) })
        addView(TextView(context).apply { text = sub; textSize = 13f; setTextColor(color(R.color.muted)); setPadding(0, dp(4), 0, 0) })
    }

    private fun row(left: String, right: String) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        setBackgroundResource(R.drawable.bg_card)
        setPadding(dp(14), dp(12), dp(14), dp(12))
        isClickable = true
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(6) }
        addView(TextView(context).apply {
            text = left; textSize = 15f; setTextColor(color(R.color.text))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        })
        addView(TextView(context).apply { text = right; textSize = 15f; setTextColor(color(R.color.text)); setTypeface(typeface, Typeface.BOLD) })
    }

    private fun color(id: Int) = ContextCompat.getColor(this, id)
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()
    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
}
