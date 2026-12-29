package com.hark.taghvim.system

import android.Manifest
import android.app.AlarmManager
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
import com.hark.taghvim.MainActivity
import com.hark.taghvim.R
import com.hark.taghvim.data.Repo
import com.hark.taghvim.data.Store
import com.hark.taghvim.data.todayJdn
import com.hark.taghvim.data.weekdayNames
import com.hark.taghvim.widget.Widgets
import java.util.Calendar

object Scheduler {
    const val ACTION_REMIND = "com.hark.taghvim.REMIND"
    const val ACTION_MIDNIGHT = "com.hark.taghvim.MIDNIGHT"

    private fun pi(context: Context, action: String, code: Int): PendingIntent =
        PendingIntent.getBroadcast(
            context, code, Intent(context, DailyReceiver::class.java).setAction(action),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    private fun nextAt(minuteOfDay: Int): Long {
        val c = Calendar.getInstance()
        val now = c.timeInMillis
        c.set(Calendar.HOUR_OF_DAY, minuteOfDay / 60)
        c.set(Calendar.MINUTE, minuteOfDay % 60)
        c.set(Calendar.SECOND, if (minuteOfDay == 0) 5 else 0)
        c.set(Calendar.MILLISECOND, 0)
        if (c.timeInMillis <= now + 1000) c.add(Calendar.DAY_OF_YEAR, 1)
        return c.timeInMillis
    }

    fun scheduleAll(context: Context) {
        val am = context.getSystemService(AlarmManager::class.java) ?: return
        val store = Store(context)
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextAt(store.reminderMinute), pi(context, ACTION_REMIND, 1))
        am.setAndAllowWhileIdle(AlarmManager.RTC, nextAt(0), pi(context, ACTION_MIDNIGHT, 2))
    }
}

class DailyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Scheduler.ACTION_REMIND -> Notifier.eveningCheck(context)
        }
        Widgets.updateAll(context)
        Scheduler.scheduleAll(context)
    }
}

object Notifier {
    private const val CHANNEL = "reminders"

    private fun ensureChannel(context: Context) {
        val nm = context.getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "یادآوری تعطیلات و یادداشت‌ها", NotificationManager.IMPORTANCE_DEFAULT)
            )
        }
    }

    fun eveningCheck(context: Context) {
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        val store = Store(context)
        val tomorrow = todayJdn() + 1
        val day = Repo.get(context).day(tomorrow)
        val holidays = day.events.filter { it.holiday }
        if (store.holidayReminder && holidays.isNotEmpty()) {
            notify(
                context, 10, tomorrow, "فردا تعطیل است",
                "${holidays.joinToString("، ") { it.title }}، ${weekdayNames[day.weekday]} ${day.persianTitle()}"
            )
        }
        val note = store.note(tomorrow)
        if (note != null && note.remind && note.text.isNotBlank()) {
            notify(context, 11, tomorrow, "یادداشت فردا", note.text)
        }
    }

    private fun notify(context: Context, id: Int, jdn: Long, title: String, text: String) {
        ensureChannel(context)
        val open = PendingIntent.getActivity(
            context, id, Intent(context, MainActivity::class.java).putExtra(MainActivity.EXTRA_JDN, jdn)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val n = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat)
            .setColor(0xFFF0643A.toInt())
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(id, n) }
    }
}
