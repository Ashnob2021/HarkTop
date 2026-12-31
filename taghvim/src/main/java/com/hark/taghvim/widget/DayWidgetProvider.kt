package com.hark.taghvim.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.os.Bundle
import android.widget.RemoteViews
import androidx.core.content.res.ResourcesCompat
import com.hark.taghvim.MainActivity
import com.hark.taghvim.R
import com.hark.taghvim.data.fa
import com.hark.taghvim.data.persianMonths
import com.hark.taghvim.data.todayJdn
import io.github.persiancalendar.calendar.PersianDate
import kotlin.math.max
import kotlin.math.min

/** Home-screen widget: month name + day number only, as Ashkan approved 2026-12-31. */
class DayWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        ids.forEach { updateWidget(context, manager, it) }
    }

    override fun onAppWidgetOptionsChanged(
        context: Context, manager: AppWidgetManager, id: Int, newOptions: Bundle
    ) = updateWidget(context, manager, id)

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_TIME_CHANGED,
            Intent.ACTION_DATE_CHANGED, Intent.ACTION_TIMEZONE_CHANGED -> {
                val manager = AppWidgetManager.getInstance(context)
                val ids = manager.getAppWidgetIds(ComponentName(context, DayWidgetProvider::class.java))
                ids.forEach { updateWidget(context, manager, it) }
            }
        }
    }

    private fun updateWidget(context: Context, manager: AppWidgetManager, id: Int) {
        val options = manager.getAppWidgetOptions(id)
        val density = context.resources.displayMetrics.density
        val widthDp = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH, 110)
        val heightDp = options.getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_HEIGHT, 110)
        val w = (max(widthDp, 70) * density).toInt().coerceIn(200, 900)
        val h = (max(heightDp, 70) * density).toInt().coerceIn(200, 900)

        val today = PersianDate(todayJdn())
        val bitmap = render(context, w, h, persianMonths[today.month - 1], today.dayOfMonth.fa())

        val views = RemoteViews(context.packageName, R.layout.widget_day)
        views.setImageViewBitmap(R.id.widget_image, bitmap)
        val open = PendingIntent.getActivity(
            context, id,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        views.setOnClickPendingIntent(R.id.widget_image, open)
        manager.updateAppWidget(id, views)
    }

    private fun render(context: Context, w: Int, h: Int, month: String, day: String): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val size = min(w, h).toFloat()
        val pad = size * 0.035f
        val rect = RectF(pad, pad, w - pad, h - pad)
        val radius = size * 0.23f
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        // White glossy body, fully opaque. (No translucent glow fill first:
        // its low alpha stayed on the paint and made the card see-through.)
        paint.alpha = 255
        paint.setShadowLayer(size * 0.06f, 0f, size * 0.035f, 0x55FF6A3D)
        paint.shader = LinearGradient(
            0f, rect.top, w * 0.35f, rect.bottom,
            intArrayOf(0xFFFFFFFF.toInt(), 0xFFF4F7FB.toInt(), 0xFFE8EDF4.toInt()),
            floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(rect, radius, radius, paint)
        paint.clearShadowLayer()
        paint.shader = null
        paint.alpha = 255

        // Light gray frame.
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = max(2f, size * 0.022f)
        paint.color = 0xFFD7DDE6.toInt()
        val inset = paint.strokeWidth / 2
        canvas.drawRoundRect(
            RectF(rect.left + inset, rect.top + inset, rect.right - inset, rect.bottom - inset),
            radius - inset, radius - inset, paint
        )
        paint.style = Paint.Style.FILL

        val bold: Typeface = ResourcesCompat.getFont(context, R.font.vazir_bold)
            ?: Typeface.DEFAULT_BOLD

        // Month name, dark slate, Vazirmatn bold.
        paint.typeface = bold
        paint.textAlign = Paint.Align.CENTER
        paint.color = 0xFF2F3A4A.toInt()
        paint.textSize = size * 0.165f
        val monthY = rect.top + size * 0.19f
        canvas.drawText(month, w / 2f, monthY, paint)

        // Big orange day number with depth.
        paint.textSize = size * 0.52f
        val dayY = h / 2f + size * 0.21f
        paint.setShadowLayer(size * 0.02f, 0f, size * 0.018f, 0x66FF6A3D)
        paint.shader = LinearGradient(
            0f, dayY - size * 0.5f, 0f, dayY,
            intArrayOf(0xFFFFB199.toInt(), 0xFFFF6A3D.toInt()),
            null, Shader.TileMode.CLAMP
        )
        canvas.drawText(day, w / 2f, dayY, paint)
        return bmp
    }
}
