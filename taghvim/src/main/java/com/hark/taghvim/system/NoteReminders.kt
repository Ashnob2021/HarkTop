package com.hark.taghvim.system

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.hark.taghvim.MainActivity
import com.hark.taghvim.R
import com.hark.taghvim.data.Note
import com.hark.taghvim.data.Store

/**
 * MP variant only: per-note reminders. At the chosen time a high-importance
 * notification arrives with the default notification sound and vibration.
 * It is deliberately not a full-screen ringing alarm.
 */
object NoteReminders {
    private const val CHANNEL = "note_reminders"
    private const val ACCENT = 0xFFF0643A.toInt()
    const val EXTRA_OPEN_JDN = "open_jdn"

    private fun requestCode(jdn: Long): Int = 20000 + (jdn % 100000).toInt()
    private fun notificationId(jdn: Long): Int = 30000 + (jdn % 100000).toInt()

    private fun alarmIntent(context: Context, jdn: Long): PendingIntent = PendingIntent.getBroadcast(
        context, requestCode(jdn),
        Intent(context, NoteReminderReceiver::class.java).putExtra(EXTRA_OPEN_JDN, jdn),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    /** True when exact alarms are allowed (always true before Android 12). */
    fun canExact(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < 31) return true
        val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        return am.canScheduleExactAlarms()
    }

    /** (Re)schedule one note's reminder; cancels when cleared or in the past. */
    fun schedule(context: Context, jdn: Long, note: Note?) {
        val ctx = context.applicationContext
        val am = ctx.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = alarmIntent(ctx, jdn)
        am.cancel(pi)
        val at = note?.reminderAt ?: return
        if (note.text.isBlank() || at <= System.currentTimeMillis()) return
        // Exact when the user granted it; otherwise inexact (may arrive a
        // few minutes late) instead of crashing or silently doing nothing.
        runCatching {
            if (canExact(ctx)) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
            else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi)
        }.onFailure {
            runCatching { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi) }
        }
    }

    fun cancel(context: Context, jdn: Long) = schedule(context, jdn, null)

    /** Re-arm every future reminder (boot, clock change, app open/update). */
    fun rescheduleAll(context: Context) {
        val ctx = context.applicationContext
        val store = Store(ctx)
        store.noteDays().forEach { jdn -> schedule(ctx, jdn, store.note(jdn)) }
    }

    fun fire(context: Context, jdn: Long) {
        val ctx = context.applicationContext
        val store = Store(ctx)
        val note = store.note(jdn) ?: return
        if (note.text.isBlank()) return
        // One-shot: clear the reminder so boot/app-open never re-fires it.
        store.setNote(jdn, note.copy(reminderAt = null))
        if (!DateNotification.hasPermission(ctx)) return
        ensureChannel(ctx)
        val open = PendingIntent.getActivity(
            ctx, requestCode(jdn),
            Intent(ctx, MainActivity::class.java)
                .putExtra(EXTRA_OPEN_JDN, jdn)
                .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_calendar)
            .setColor(ACCENT)
            .setContentTitle("یادآوری")
            .setContentText(note.text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(note.text))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setDefaults(NotificationCompat.DEFAULT_SOUND or NotificationCompat.DEFAULT_VIBRATE)
            .setAutoCancel(true)
            .setContentIntent(open)
            .build()
        runCatching { NotificationManagerCompat.from(ctx).notify(notificationId(jdn), notification) }
    }

    private fun ensureChannel(context: Context) {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (nm.getNotificationChannel(CHANNEL) == null) {
            val channel = NotificationChannel(
                CHANNEL, "یادآوری یادداشت‌ها", NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "یادآوری یادداشت‌هایی که برایشان ساعت تعیین کرده‌ای"
                enableVibration(true)
                setSound(
                    RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION),
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_NOTIFICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
            }
            nm.createNotificationChannel(channel)
        }
    }
}

class NoteReminderReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val jdn = intent?.getLongExtra(NoteReminders.EXTRA_OPEN_JDN, 0L) ?: 0L
        if (jdn != 0L) NoteReminders.fire(context, jdn)
    }
}
