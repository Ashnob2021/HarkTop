package com.hark.taghvim.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hark.taghvim.data.CustomOccasion
import com.hark.taghvim.data.EventRepository
import com.hark.taghvim.data.Note
import com.hark.taghvim.data.fa
import com.hark.taghvim.data.persianMonths
import com.hark.taghvim.data.persianYearLength
import com.hark.taghvim.data.relativeDays
import com.hark.taghvim.data.weekdayNames
import com.hark.taghvim.system.DateNotification
import com.hark.taghvim.system.NoteReminders
import io.github.persiancalendar.calendar.PersianDate
import java.util.Calendar

@Composable
fun DayScreen(
    repo: EventRepository,
    jdn: Long,
    today: Long,
    note: Note?,
    onNote: (Note?) -> Unit,
    occasions: List<CustomOccasion> = emptyList(),
    onSaveOccasion: (CustomOccasion) -> Unit = {},
    onDeleteOccasion: (CustomOccasion) -> Unit = {},
    onBack: () -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
) {
    val day = remember(jdn, repo.enabled, occasions) { repo.day(jdn) }
    var text by remember(jdn) { mutableStateOf(note?.text.orEmpty()) }
    var reminderAt by remember(jdn) { mutableStateOf(note?.reminderAt) }
    var editingOccasion by remember { mutableStateOf<CustomOccasion?>(null) }
    var addingOccasion by remember { mutableStateOf(false) }
    fun save(t: String = text, r: Long? = reminderAt) = onNote(Note(t, r))

    Column(
        Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().imePadding().verticalScroll(rememberScrollState())
    ) {
        Row(Modifier.fillMaxWidth().padding(start = 22.dp, end = 22.dp, top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            CircleButton("→", onClick = onBack)
            Spacer(Modifier.weight(1f))
            T("جزئیات روز", 16.sp, FontWeight.SemiBold)
            Spacer(Modifier.weight(1f))
            Spacer(Modifier.width(44.dp))
        }

        // Hero
        Column(
            Modifier.padding(start = 18.dp, end = 18.dp, top = 20.dp).fillMaxWidth().raised(30.dp, 8.dp)
                .padding(vertical = 20.dp, horizontal = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                CircleButton("‹", 36.dp, Neu.text2, 18.sp, onPrev)
                Spacer(Modifier.weight(1f))
                T(day.persian.dayOfMonth.fa(), 92.sp, FontWeight.Light, if (day.isHoliday) Neu.accent else Neu.text, lineHeight = 96.sp)
                Spacer(Modifier.weight(1f))
                CircleButton("›", 36.dp, Neu.text2, 18.sp, onNext)
            }
            T("${weekdayNames[day.weekday]}، ${persianMonths[day.persian.month - 1]} ${day.persian.year.fa()}", 19.sp, FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            T(day.islamicTitle(), 12.5.sp, color = Neu.muted)
            T(day.civilTitleEnFull(), 12.5.sp, color = Neu.muted)
            if (day.isHoliday) {
                Spacer(Modifier.height(12.dp))
                Box(Modifier.inset(12.dp, 3.dp).padding(horizontal = 14.dp, vertical = 6.dp)) {
                    T(if (day.events.any { it.holiday }) "تعطیل رسمی" else "جمعه", 12.sp, FontWeight.SemiBold, Neu.accent)
                }
            }
        }

        SectionLabel("مناسبت‌ها")
        Column(Modifier.padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            day.events.forEach { e ->
                val custom = occasions.firstOrNull { it.id == e.customId }
                Row(
                    Modifier.fillMaxWidth().inset(20.dp, 4.dp)
                        .then(if (custom != null) Modifier.clip(RoundedCornerShape(20.dp)).tap { editingOccasion = custom } else Modifier)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        T(e.title, 14.sp, FontWeight.Medium, lineHeight = 21.sp)
                        T(e.kindLabel + if (e.holiday) "، تعطیل" else "", 11.5.sp, color = Neu.muted)
                    }
                    if (e.holiday) T("✦", 16.sp, color = Neu.accent)
                }
            }
            Box(
                Modifier.fillMaxWidth().raised(20.dp, 4.dp).clip(RoundedCornerShape(20.dp))
                    .tap { addingOccasion = true }.padding(horizontal = 16.dp, vertical = 12.dp),
                contentAlignment = Alignment.Center
            ) { T("+ افزودن مناسبت", 13.5.sp, FontWeight.SemiBold, Neu.accent) }
        }

        SectionLabel("یادداشت من")
        Box(
            Modifier.padding(horizontal = 18.dp).fillMaxWidth().heightIn(min = 64.dp).inset(20.dp, 4.dp)
                .padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            if (text.isEmpty()) T("مثلاً: مهمانی خانهٔ مامان، ساعت ۸ شب…", 13.5.sp, color = Neu.muted)
            BasicTextField(
                value = text,
                onValueChange = { text = it; save(t = it) },
                modifier = Modifier.fillMaxWidth(),
                textStyle = TextStyle(
                    fontFamily = Vazir, fontSize = 14.sp, color = Neu.text, lineHeight = 22.sp,
                    textDirection = TextDirection.ContentOrRtl, textAlign = TextAlign.Start
                ),
                cursorBrush = SolidColor(Neu.accent)
            )
        }
        ReminderRow(
            jdn = jdn, reminderAt = reminderAt,
            onChange = { r -> reminderAt = r; save(r = r) }
        )
        // Counters
        val yearStart = PersianDate(day.persian.year, 1, 1).toJdn()
        Row(Modifier.padding(start = 18.dp, end = 18.dp, top = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Counter("فاصله تا امروز", relativeDays(today, jdn), Modifier.weight(1f))
            Counter("روز سال", "${(jdn - yearStart + 1).fa()} از ${persianYearLength(day.persian.year).fa()}", Modifier.weight(1f))
        }
        Spacer(Modifier.height(28.dp))
    }
    if (addingOccasion) {
        OccasionDialog(
            initial = CustomOccasion(
                0L, "", day.persian.year, day.persian.month, day.persian.dayOfMonth
            ),
            onDismiss = { addingOccasion = false },
            onSave = { onSaveOccasion(it); addingOccasion = false },
            onDelete = null,
        )
    }
    editingOccasion?.let { o ->
        OccasionDialog(
            initial = o,
            onDismiss = { editingOccasion = null },
            onSave = { onSaveOccasion(it); editingOccasion = null },
            onDelete = { onDeleteOccasion(o); editingOccasion = null },
        )
    }
}

/**
 * MP variant: optional reminder for this day's note. Fires a notification
 * with sound and vibration (not a full-screen ringing alarm).
 */
@Composable
private fun ReminderRow(jdn: Long, reminderAt: Long?, onChange: (Long?) -> Unit) {
    val context = LocalContext.current
    var picking by remember(jdn) { mutableStateOf(false) }
    val cal = remember(reminderAt, jdn) {
        Calendar.getInstance().apply {
            if (reminderAt != null) timeInMillis = reminderAt
            else {
                val p = PersianDate(jdn)
                val civil = io.github.persiancalendar.calendar.CivilDate(p.toJdn())
                set(civil.year, civil.month - 1, civil.dayOfMonth, 9, 0, 0)
                set(Calendar.MILLISECOND, 0)
                if (timeInMillis <= System.currentTimeMillis()) {
                    timeInMillis = System.currentTimeMillis() + 60 * 60 * 1000L
                    set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
                }
            }
        }
    }
    var year by remember(jdn, reminderAt) { mutableStateOf(PersianDate(jdn).year) }
    var month by remember(jdn, reminderAt) { mutableStateOf(PersianDate(jdn).month) }
    var dayOfMonth by remember(jdn, reminderAt) { mutableStateOf(PersianDate(jdn).dayOfMonth) }
    var hour by remember(jdn, reminderAt) { mutableStateOf(cal.get(Calendar.HOUR_OF_DAY)) }
    var minute by remember(jdn, reminderAt) { mutableStateOf(cal.get(Calendar.MINUTE)) }
    // When a reminder exists, the pickers start from its Jalali date.
    androidx.compose.runtime.LaunchedEffect(reminderAt) {
        if (reminderAt != null) {
            val c = Calendar.getInstance().apply { timeInMillis = reminderAt }
            val cj = io.github.persiancalendar.calendar.CivilDate(
                c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH)
            ).toJdn()
            val p = PersianDate(cj)
            year = p.year; month = p.month; dayOfMonth = p.dayOfMonth
            hour = c.get(Calendar.HOUR_OF_DAY); minute = c.get(Calendar.MINUTE)
        }
    }
    fun millis(): Long {
        val cj = PersianDate(year, month, dayOfMonth).toJdn()
        val civil = io.github.persiancalendar.calendar.CivilDate(cj)
        return Calendar.getInstance().apply {
            set(civil.year, civil.month - 1, civil.dayOfMonth, hour, minute, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    Column(Modifier.padding(start = 18.dp, end = 18.dp, top = 14.dp).fillMaxWidth().raised(20.dp, 4.dp).padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                T("یادآوری", 14.sp, FontWeight.Medium)
                T(
                    if (reminderAt == null) "سر ساعت انتخابی نوتیف با صدا و لرزش میاد"
                    else {
                        val p = PersianDate(
                            io.github.persiancalendar.calendar.CivilDate(
                                Calendar.getInstance().apply { timeInMillis = reminderAt }.let {
                                    io.github.persiancalendar.calendar.CivilDate(
                                        it.get(Calendar.YEAR), it.get(Calendar.MONTH) + 1, it.get(Calendar.DAY_OF_MONTH)
                                    ).toJdn()
                                }
                            ).toJdn()
                        )
                        "${p.dayOfMonth.fa()} ${persianMonths[p.month - 1]} ${p.year.fa()}، ساعت ${hour.fa()}:${minute.fa().padStart(2, '۰')}" +
                            if (reminderAt <= System.currentTimeMillis()) " (گذشته)" else ""
                    },
                    11.5.sp, color = Neu.muted
                )
            }
            Toggle(reminderAt != null) { on ->
                if (on) { picking = true; onChange(millis()) } else { picking = false; onChange(null) }
            }
        }
        if (reminderAt != null) {
            Spacer(Modifier.height(12.dp))
            JalaliDateSteppers(year, month, dayOfMonth,
                { year = it; onChange(millis()) }, { month = it; onChange(millis()) }, { dayOfMonth = it; onChange(millis()) })
            Spacer(Modifier.height(10.dp))
            TimeSteppers(hour, minute,
                { hour = it; onChange(millis()) }, { minute = it; onChange(millis()) })
            if (!NoteReminders.canExact(context)) {
                Spacer(Modifier.height(10.dp))
                T(
                    "برای یادآوری دقیق سر ساعت، اجازهٔ «آلارم و یادآوری» را بده؛ بدون آن ممکن است چند دقیقه دیر برسد. برای دادن اجازه اینجا بزن.",
                    11.5.sp, color = Neu.accent, lineHeight = 19.sp,
                    modifier = Modifier.clip(RoundedCornerShape(12.dp)).tap {
                        runCatching {
                            context.startActivity(
                                android.content.Intent(
                                    android.provider.Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                                    android.net.Uri.parse("package:" + context.packageName)
                                )
                            )
                        }
                    }.padding(horizontal = 6.dp, vertical = 4.dp)
                )
            }
            if (!DateNotification.hasPermission(context)) {
                Spacer(Modifier.height(6.dp))
                T("اجازهٔ نوتیف داده نشده؛ از تنظیمات گوشی برای MP Calendar روشنش کن تا یادآوری دیده شود.",
                    11.5.sp, color = Neu.accent, lineHeight = 19.sp)
            }
        }
    }
}

@Composable
private fun Counter(label: String, value: String, modifier: Modifier) {
    Column(
        modifier.raised(20.dp, 4.dp).padding(vertical = 14.dp, horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        T(label, 11.5.sp, color = Neu.muted)
        T(value, 17.sp, FontWeight.SemiBold)
    }
}
