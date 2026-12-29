package com.hark.taghvim.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Bundle
import android.text.TextPaint
import android.text.TextUtils
import android.widget.RemoteViews
import androidx.core.content.res.ResourcesCompat
import com.hark.taghvim.MainActivity
import com.hark.taghvim.R
import com.hark.taghvim.data.EventRepository
import com.hark.taghvim.data.Repo
import com.hark.taghvim.data.fa
import com.hark.taghvim.data.persianMonthLength
import com.hark.taghvim.data.persianMonths
import com.hark.taghvim.data.relativeDays
import com.hark.taghvim.data.todayJdn
import com.hark.taghvim.data.weekdayNames
import com.hark.taghvim.data.weekdayOf
import com.hark.taghvim.data.weekdayShort
import io.github.persiancalendar.calendar.PersianDate
import kotlin.math.min

object Widgets {
    fun updateAll(context: Context) {
        val m = AppWidgetManager.getInstance(context) ?: return
        val today = m.getAppWidgetIds(ComponentName(context, TodayWidget::class.java))
        if (today.isNotEmpty()) TodayWidget.update(context, m, today)
        val month = m.getAppWidgetIds(ComponentName(context, MonthWidget::class.java))
        if (month.isNotEmpty()) MonthWidget.update(context, m, month)
    }

    internal fun sizePx(context: Context, m: AppWidgetManager, id: Int, defW: Int, defH: Int): Triple<Int, Int, Float> {
        val o: Bundle = m.getAppWidgetOptions(id)
        val portrait = context.resources.configuration.orientation != android.content.res.Configuration.ORIENTATION_LANDSCAPE
        var wDp = if (portrait) o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH) else o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_WIDTH)
        var hDp = if (portrait) o.getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT) else o.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT)
        if (wDp <= 0) wDp = defW
        if (hDp <= 0) hDp = defH
        // Keep the bitmap well under the RemoteViews memory limit.
        val density = min(context.resources.displayMetrics.density, 2.75f)
        return Triple((wDp * density).toInt(), (hDp * density).toInt(), density)
    }

    internal fun views(context: Context, bmp: Bitmap, jdn: Long? = null): RemoteViews {
        val rv = RemoteViews(context.packageName, R.layout.widget_image)
        rv.setImageViewBitmap(R.id.img, bmp)
        val intent = Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        if (jdn != null) intent.putExtra(MainActivity.EXTRA_JDN, jdn)
        rv.setOnClickPendingIntent(
            R.id.root, PendingIntent.getActivity(context, 100, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        )
        return rv
    }
}

class TodayWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, m: AppWidgetManager, ids: IntArray) = update(context, m, ids)
    override fun onAppWidgetOptionsChanged(context: Context, m: AppWidgetManager, id: Int, newOptions: Bundle) =
        update(context, m, intArrayOf(id))

    companion object {
        fun update(context: Context, m: AppWidgetManager, ids: IntArray) {
            val repo = Repo.get(context)
            for (id in ids) {
                val (w, h, d) = Widgets.sizePx(context, m, id, 250, 110)
                val bmp = WidgetArt(context, d).today(repo, todayJdn(), w, h)
                m.updateAppWidget(id, Widgets.views(context, bmp))
            }
        }
    }
}

class MonthWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, m: AppWidgetManager, ids: IntArray) = update(context, m, ids)
    override fun onAppWidgetOptionsChanged(context: Context, m: AppWidgetManager, id: Int, newOptions: Bundle) =
        update(context, m, intArrayOf(id))

    companion object {
        fun update(context: Context, m: AppWidgetManager, ids: IntArray) {
            val repo = Repo.get(context)
            for (id in ids) {
                val (w, h, d) = Widgets.sizePx(context, m, id, 200, 200)
                val bmp = WidgetArt(context, d).month(repo, todayJdn(), w, h)
                m.updateAppWidget(id, Widgets.views(context, bmp))
            }
        }
    }
}

/** Draws the neumorphic widgets into bitmaps (RemoteViews can't do soft shadows). */
class WidgetArt(context: Context, private val dp: Float) {
    private val bg = 0xFFE4E8EE.toInt()
    private val text = 0xFF2B2F36.toInt()
    private val muted = 0xFF9AA1AB.toInt()
    private val accent = 0xFFF0643A.toInt()
    private val dark = 0xFFB8BFCA.toInt()
    private val line = 0xFFD3D8DF.toInt()

    private val light: Typeface = ResourcesCompat.getFont(context, R.font.vazir_light) ?: Typeface.DEFAULT
    private val regular: Typeface = ResourcesCompat.getFont(context, R.font.vazir_regular) ?: Typeface.DEFAULT
    private val semibold: Typeface = ResourcesCompat.getFont(context, R.font.vazir_semibold) ?: Typeface.DEFAULT_BOLD
    private val bold: Typeface = ResourcesCompat.getFont(context, R.font.vazir_bold) ?: Typeface.DEFAULT_BOLD

    private fun tp(size: Float, color: Int, face: Typeface, align: Paint.Align = Paint.Align.RIGHT) =
        TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size * dp; this.color = color; typeface = face; textAlign = align }

    private fun card(c: Canvas, r: RectF, radius: Float) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val off = 4 * dp
        p.maskFilter = BlurMaskFilter(9 * dp, BlurMaskFilter.Blur.NORMAL)
        p.color = dark
        c.drawRoundRect(RectF(r.left + off, r.top + off, r.right + off, r.bottom + off), radius, radius, p)
        p.color = 0xCCFFFFFF.toInt()
        c.drawRoundRect(RectF(r.left - off * 0.6f, r.top - off * 0.6f, r.right - off * 0.6f, r.bottom - off * 0.6f), radius, radius, p)
        p.maskFilter = null
        p.color = bg
        c.drawRoundRect(r, radius, radius, p)
    }

    private fun raisedSmall(c: Canvas, r: RectF, radius: Float) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val off = 1.6f * dp
        p.maskFilter = BlurMaskFilter(3.5f * dp, BlurMaskFilter.Blur.NORMAL)
        p.color = dark
        c.drawRoundRect(RectF(r.left + off, r.top + off, r.right + off, r.bottom + off), radius, radius, p)
        p.color = 0xFFFFFFFF.toInt()
        c.drawRoundRect(RectF(r.left - off, r.top - off, r.right - off, r.bottom - off), radius, radius, p)
        p.maskFilter = null
        p.color = bg
        c.drawRoundRect(r, radius, radius, p)
    }

    private fun Canvas.text(s: String, x: Float, baseline: Float, paint: TextPaint, maxWidth: Float = Float.MAX_VALUE) {
        val t = if (maxWidth < Float.MAX_VALUE) TextUtils.ellipsize(s, paint, maxWidth, TextUtils.TruncateAt.END).toString() else s
        drawText(t, x, baseline, paint)
    }

    fun today(repo: EventRepository, todayJdn: Long, w: Int, h: Int): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val m = 10 * dp
        val r = RectF(m, m, w - m, h - m)
        card(c, r, 26 * dp)
        val day = repo.day(todayJdn)
        val pad = 18 * dp
        val right = r.right - pad
        val wide = r.width() > 230 * dp
        // Date column on the right.
        val numSize = min(64f, (r.height() / dp) * 0.52f)
        val num = tp(numSize, if (day.isHoliday) accent else text, light)
        val fm = num.fontMetrics
        val numW = num.measureText(day.persian.dayOfMonth.fa())
        val cy = r.centerY()
        c.text(day.persian.dayOfMonth.fa(), right, cy - (fm.ascent + fm.descent) / 2 - 2 * dp, num)
        val tx = right - numW - 12 * dp
        val sxLine = r.left + r.width() * 0.5f
        val colW = if (wide) tx - sxLine - 12 * dp else tx - r.left - pad
        val l1 = tp(15f, text, semibold)
        val l2 = tp(11f, muted, regular)
        val lh = 18 * dp
        c.text(weekdayNames[day.weekday], tx, cy - lh * 1.05f, l1, colW)
        c.text("${persianMonths[day.persian.month - 1]} ${day.persian.year.fa()}", tx, cy - lh * 0.05f, tp(12f, text, regular), colW)
        c.text(day.islamicTitle(), tx, cy + lh * 0.85f, l2, colW)
        c.text(day.civilTitleEn(), tx, cy + lh * 1.7f, l2, colW)
        if (wide) {
            val sx = r.left + r.width() * 0.5f
            val lp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = line; strokeWidth = 1 * dp }
            c.drawLine(sx, r.top + pad, sx, r.bottom - pad, lp)
            val items = buildList {
                day.events.firstOrNull()?.let { add(Triple(it.title, "امروز", it.holiday)) }
                repo.upcoming(todayJdn, 3).forEach { d ->
                    val e = d.events.first()
                    add(Triple(e.title, relativeDays(todayJdn, d.jdn), e.holiday))
                }
            }.take(if (r.height() > 120 * dp) 3 else 2)
            val listRight = sx - 14 * dp
            val listLeft = r.left + pad
            val rowH = (r.height() - 2 * pad) / maxOf(items.size, 1)
            items.forEachIndexed { i, (title, rel, hol) ->
                val top = r.top + pad + rowH * i
                val t = tp(12.5f, if (hol) accent else text, semibold)
                val s = tp(10.5f, muted, regular)
                c.text(title, listRight, top + rowH / 2 - 3 * dp, t, listRight - listLeft)
                c.text(rel, listRight, top + rowH / 2 + 15 * dp, s, listRight - listLeft)
            }
        }
        return bmp
    }

    fun month(repo: EventRepository, todayJdn: Long, w: Int, h: Int): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val m = 10 * dp
        val r = RectF(m, m, w - m, h - m)
        card(c, r, 26 * dp)
        val p = PersianDate(todayJdn)
        val pad = 14 * dp
        val title = tp(14f, text, semibold)
        c.text("${persianMonths[p.month - 1]} ${p.year.fa()}", r.right - pad, r.top + pad + 12 * dp, title)
        val next = repo.upcoming(todayJdn, 1, 60, holidaysOnly = true).firstOrNull()
        if (next != null) {
            val s = tp(10.5f, accent, regular, Paint.Align.LEFT)
            c.text("تعطیلی: ${relativeDays(todayJdn, next.jdn)}", r.left + pad, r.top + pad + 12 * dp, s, r.width() * 0.55f - pad)
        }
        val first = PersianDate(p.year, p.month, 1).toJdn()
        val len = persianMonthLength(p.year, p.month)
        val lead = weekdayOf(first)
        val rows = (lead + len + 6) / 7
        val gridTop = r.top + pad + 26 * dp
        val colW = (r.width() - 2 * pad) / 7
        val headH = 18 * dp
        val rowH = (r.bottom - pad - gridTop - headH) / rows
        val fs = min(13f, rowH / dp * 0.5f).coerceAtLeast(8f)
        for (i in 0 until 7) {
            val x = r.right - pad - colW * i - colW / 2
            c.text(weekdayShort[i], x, gridTop + 12 * dp, tp(10f, if (i == 6) accent else muted, regular, Paint.Align.CENTER))
        }
        for (idx in 0 until len) {
            val cell = idx + lead
            val row = cell / 7
            val col = cell % 7
            val jdn = first + idx
            val cx = r.right - pad - colW * col - colW / 2
            val top = gridTop + headH + rowH * row
            val cyy = top + rowH / 2
            val day = repo.day(jdn)
            if (jdn == todayJdn) {
                val half = min(colW, rowH) * 0.44f
                raisedSmall(c, RectF(cx - half * 1.1f, cyy - half, cx + half * 1.1f, cyy + half), 8 * dp)
            }
            val paint = tp(fs, if (day.isHoliday) accent else text, if (jdn == todayJdn) bold else regular, Paint.Align.CENTER)
            val fm = paint.fontMetrics
            c.text(idx.plus(1).fa(), cx, cyy - (fm.ascent + fm.descent) / 2, paint)
        }
        return bmp
    }
}
