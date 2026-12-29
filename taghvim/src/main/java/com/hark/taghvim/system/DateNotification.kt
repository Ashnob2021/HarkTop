package com.hark.taghvim.system

import android.app.AlarmManager
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.hark.taghvim.MainActivity
import com.hark.taghvim.R
import com.hark.taghvim.data.Day
import com.hark.taghvim.data.Repo
import com.hark.taghvim.data.Store
import com.hark.taghvim.data.todayJdn
import com.hark.taghvim.data.weekdayNames
import java.util.Calendar

/**
 * MP variant only: an ongoing, silent notification with today's date
 * (Jalali title; Gregorian + Hijri underneath), refreshed at midnight.
 * Controlled by the «نمایش تاریخ در نوتیف» settings toggle (default on).
 */
object DateNotification {
    private const val CHANNEL = "date"
    private const val ID = 1405
    private const val REQ_ALARM = 1406
    private const val REQ_OPEN = 1407
    private const val ACCENT = 0xFFF0643A.toInt()

    fun hasPermission(context: Context): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(
                context, android.Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED

    /** Show (or refresh) the notification if the toggle is on; schedule the midnight refresh. */
    fun refresh(context: Context) {
        val ctx = context.applicationContext
        if (!Store(ctx).showNotification) {
            cancel(ctx)
            return
        }
        scheduleMidnight(ctx)
        if (!hasPermission(ctx)) return
        val day: Day = Repo.get(ctx).day(todayJdn())
        val open = PendingIntent.getActivity(
            ctx, REQ_OPEN,
            Intent(ctx, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        ensureChannel(ctx)
        val notification: Notification = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_calendar)
            .setColor(ACCENT)
            .setContentTitle("${weekdayNames[day.weekday]}، ${day.persianTitle()}")
            .setContentText("${day.civilTitleFa()}، ${day.islamicTitle()}")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setContentIntent(open)
            .build()
        runCatching { NotificationManagerCompat.from(ctx).notify(ID, notification) }
    }

    fun cancel(context: Context) {
        val ctx = context.applicationContext
        NotificationManagerCompat.from(ctx).cancel(ID)
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        am.cancel(alarmIntent(ctx))
    }

    private fun ensureChannel(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL) == null) {
            val channel = NotificationChannel(
                CHANNEL, "تاریخ امروز", NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "نمایش ثابت تاریخ شمسی، میلادی و قمری"
                setShowBadge(false)
                enableVibration(false)
                setSound(null, null)
            }
            nm.createNotificationChannel(channel)
        }
    }

    private fun alarmIntent(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context, REQ_ALARM,
        Intent(context, MidnightReceiver::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    private fun scheduleMidnight(context: Context) {
        val next = Calendar.getInstance().apply {
            add(Calendar.DAY_OF_YEAR, 1)
            set(Calendar.HOUR_OF_DAY, 0)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 5)
            set(Calendar.MILLISECOND, 0)
        }
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        // Inexact on purpose: no exact-alarm permission; a few minutes late is fine,
        // and opening the app / boot / date change also refreshes it.
        am.setAndAllowWhileIdle(AlarmManager.RTC, next.timeInMillis, alarmIntent(context))
    }
}

/** Fires shortly after midnight to roll the date over. */
class MidnightReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) = DateNotification.refresh(context)
}

/** Boot / clock / timezone / app-update: put the date back, re-arm midnight and note reminders. */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        DateNotification.refresh(context)
        NoteReminders.rescheduleAll(context)
    }
}
