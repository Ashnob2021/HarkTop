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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hark.taghvim.data.EventRepository
import com.hark.taghvim.data.Note
import com.hark.taghvim.data.fa
import com.hark.taghvim.data.persianMonths
import com.hark.taghvim.data.persianYearLength
import com.hark.taghvim.data.relativeDays
import com.hark.taghvim.data.weekdayNames
import io.github.persiancalendar.calendar.PersianDate

@Composable
fun DayScreen(
    repo: EventRepository,
    jdn: Long,
    today: Long,
    note: Note?,
    reminderLabel: String,
    onNote: (Note?) -> Unit,
    onBack: () -> Unit,
    onPrev: () -> Unit,
    onNext: () -> Unit,
) {
    val day = remember(jdn, repo.enabled) { repo.day(jdn) }
    var text by remember(jdn) { mutableStateOf(note?.text.orEmpty()) }
    var remind by remember(jdn) { mutableStateOf(note?.remind ?: false) }
    fun save(t: String = text, r: Boolean = remind) = onNote(Note(t, r))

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

        if (day.events.isNotEmpty()) {
            SectionLabel("مناسبت‌ها")
            Column(Modifier.padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                day.events.forEach { e ->
                    Row(
                        Modifier.fillMaxWidth().inset(20.dp, 4.dp).padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            T(e.title, 14.sp, FontWeight.Medium, lineHeight = 21.sp)
                            T(e.kindLabel + if (e.holiday) "، تعطیل" else "", 11.5.sp, color = Neu.muted)
                        }
                        if (e.holiday) T("✦", 16.sp, color = Neu.accent)
                    }
                }
            }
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
        Row(
            Modifier.padding(start = 18.dp, end = 18.dp, top = 14.dp).fillMaxWidth().raised(20.dp, 4.dp)
                .clip(RoundedCornerShape(20.dp)).padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                T("یادآوری یادداشت", 14.sp)
                T("شب قبل، ساعت $reminderLabel", 11.5.sp, color = Neu.muted)
            }
            Toggle(remind) { remind = it; save(r = it) }
        }

        // Counters
        val yearStart = PersianDate(day.persian.year, 1, 1).toJdn()
        Row(Modifier.padding(start = 18.dp, end = 18.dp, top = 16.dp), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Counter("فاصله تا امروز", relativeDays(today, jdn), Modifier.weight(1f))
            Counter("روز سال", "${(jdn - yearStart + 1).fa()} از ${persianYearLength(day.persian.year).fa()}", Modifier.weight(1f))
        }
        Spacer(Modifier.height(28.dp))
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
