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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.hark.taghvim.data.CustomOccasion
import com.hark.taghvim.data.fa
import com.hark.taghvim.data.persianMonthLength
import com.hark.taghvim.data.persianMonths
import io.github.persiancalendar.calendar.PersianDate

/** MP variant: manage occasions added by hand. */
@Composable
fun CustomOccasionsScreen(
    occasions: List<CustomOccasion>,
    today: Long,
    onSave: (CustomOccasion) -> Unit,
    onDelete: (CustomOccasion) -> Unit,
    onBack: () -> Unit,
) {
    var editing by remember { mutableStateOf<CustomOccasion?>(null) }
    var adding by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState())) {
        Row(Modifier.fillMaxWidth().padding(start = 22.dp, end = 22.dp, top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            CircleButton("→", onClick = onBack)
            Spacer(Modifier.weight(1f))
            T("مناسبت‌های شخصی", 16.sp, FontWeight.SemiBold)
            Spacer(Modifier.weight(1f))
            Spacer(Modifier.width(44.dp))
        }
        Spacer(Modifier.height(18.dp))
        Box(
            Modifier.padding(horizontal = 18.dp).fillMaxWidth().raised(20.dp, 4.dp)
                .clip(RoundedCornerShape(20.dp)).tap { adding = true }
                .padding(horizontal = 16.dp, vertical = 14.dp),
            contentAlignment = Alignment.Center
        ) { T("+ افزودن مناسبت", 14.sp, FontWeight.SemiBold, Neu.accent) }
        Spacer(Modifier.height(16.dp))
        if (occasions.isEmpty()) {
            T(
                "هنوز مناسبتی اضافه نکرده‌ای؛ مثلاً تولد یا سالگرد را اینجا اضافه کن تا هر سال در تقویم دیده شود.",
                13.sp, color = Neu.muted,
                modifier = Modifier.padding(horizontal = 26.dp)
            )
        } else {
            Column(Modifier.padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                occasions.sortedWith(compareBy({ it.month }, { it.day }, { it.year })).forEach { o ->
                    EventRow(
                        badge = o.day.fa(), title = o.title,
                        subtitle = "${o.day.fa()} ${persianMonths[o.month - 1]}" +
                            (if (o.repeatYearly) "، هر سال" else " ${o.year.fa()}") +
                            (if (o.holiday) "، تعطیل" else ""),
                        holiday = o.holiday, tag = "شخصی"
                    ) { editing = o }
                }
            }
        }
        Spacer(Modifier.height(28.dp))
    }
    if (adding) {
        val p = PersianDate(today)
        OccasionDialog(
            initial = CustomOccasion(0L, "", p.year, p.month, p.dayOfMonth),
            onDismiss = { adding = false },
            onSave = { onSave(it); adding = false },
            onDelete = null,
        )
    }
    editing?.let { o ->
        OccasionDialog(
            initial = o,
            onDismiss = { editing = null },
            onSave = { onSave(it); editing = null },
            onDelete = { onDelete(o); editing = null },
        )
    }
}

@Composable
fun OccasionDialog(
    initial: CustomOccasion,
    onDismiss: () -> Unit,
    onSave: (CustomOccasion) -> Unit,
    onDelete: (() -> Unit)?,
) {
    var title by remember(initial.id) { mutableStateOf(initial.title) }
    var year by remember(initial.id) { mutableIntStateOf(initial.year) }
    var month by remember(initial.id) { mutableIntStateOf(initial.month) }
    var day by remember(initial.id) { mutableIntStateOf(initial.day) }
    var repeat by remember(initial.id) { mutableStateOf(initial.repeatYearly) }
    var holiday by remember(initial.id) { mutableStateOf(initial.holiday) }
    val maxDay = persianMonthLength(year, month)
    if (day > maxDay) day = maxDay

    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.fillMaxWidth().raised(26.dp, 8.dp).padding(20.dp)
                .verticalScroll(rememberScrollState())
        ) {
            T(if (initial.id == 0L) "افزودن مناسبت" else "ویرایش مناسبت", 16.sp, FontWeight.SemiBold)
            Spacer(Modifier.height(14.dp))
            Box(
                Modifier.fillMaxWidth().heightIn(min = 52.dp).inset(16.dp, 3.dp)
                    .padding(horizontal = 14.dp, vertical = 12.dp)
            ) {
                if (title.isEmpty()) T("اسم مناسبت، مثلاً: تولد مامان", 13.5.sp, color = Neu.muted)
                BasicTextField(
                    value = title, onValueChange = { title = it },
                    modifier = Modifier.fillMaxWidth(),
                    textStyle = TextStyle(
                        fontFamily = Vazir, fontSize = 14.sp, color = Neu.text,
                        textDirection = TextDirection.ContentOrRtl, textAlign = TextAlign.Start
                    ),
                    cursorBrush = SolidColor(Neu.accent), singleLine = true
                )
            }
            Spacer(Modifier.height(16.dp))
            JalaliDateSteppers(year, month, day, { year = it }, { month = it }, { day = it })
            Spacer(Modifier.height(16.dp))
            DialogToggle("تکرار هر سال", repeat) { repeat = it }
            Spacer(Modifier.height(10.dp))
            DialogToggle("تعطیل حساب شود", holiday) { holiday = it }
            Spacer(Modifier.height(20.dp))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                if (onDelete != null) {
                    T("حذف", 14.sp, FontWeight.SemiBold, Color(0xFFC0392B),
                        modifier = Modifier.clip(RoundedCornerShape(12.dp)).tap(onDelete).padding(horizontal = 10.dp, vertical = 8.dp))
                }
                Spacer(Modifier.weight(1f))
                T("انصراف", 14.sp, color = Neu.text2,
                    modifier = Modifier.clip(RoundedCornerShape(12.dp)).tap(onDismiss).padding(horizontal = 10.dp, vertical = 8.dp))
                Spacer(Modifier.width(8.dp))
                Box(
                    Modifier.raised(14.dp, 4.dp, if (title.isBlank()) Neu.bg else Neu.accent)
                        .clip(RoundedCornerShape(14.dp))
                        .tap {
                            if (title.isNotBlank()) onSave(
                                initial.copy(
                                    title = title.trim(), year = year, month = month, day = day,
                                    repeatYearly = repeat, holiday = holiday
                                )
                            )
                        }
                        .padding(horizontal = 20.dp, vertical = 10.dp)
                ) {
                    T("ذخیره", 14.sp, FontWeight.SemiBold, if (title.isBlank()) Neu.muted else Color.White)
                }
            }
        }
    }
}

@Composable
fun DialogToggle(label: String, on: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        T(label, 14.sp, modifier = Modifier.weight(1f))
        Toggle(on, onChange)
    }
}

@Composable
fun JalaliDateSteppers(
    year: Int, month: Int, day: Int,
    onYear: (Int) -> Unit, onMonth: (Int) -> Unit, onDay: (Int) -> Unit,
) {
    val maxDay = persianMonthLength(year, month)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Stepper("روز", day.fa(), Modifier.weight(1f),
            onMinus = { onDay(if (day <= 1) maxDay else day - 1) },
            onPlus = { onDay(if (day >= maxDay) 1 else day + 1) })
        Stepper("ماه", persianMonths[month - 1], Modifier.weight(1.4f),
            onMinus = { onMonth(if (month <= 1) 12 else month - 1) },
            onPlus = { onMonth(if (month >= 12) 1 else month + 1) })
        Stepper("سال", year.fa(), Modifier.weight(1.1f),
            onMinus = { onYear(year - 1) }, onPlus = { onYear(year + 1) })
    }
}

@Composable
fun TimeSteppers(hour: Int, minute: Int, onHour: (Int) -> Unit, onMinute: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Stepper("ساعت", hour.fa(), Modifier.weight(1f),
            onMinus = { onHour((hour + 23) % 24) }, onPlus = { onHour((hour + 1) % 24) })
        Stepper("دقیقه", minute.fa().padStart(2, '۰'), Modifier.weight(1f),
            onMinus = { onMinute((minute + 55) % 60) }, onPlus = { onMinute((minute + 5) % 60) })
    }
}

@Composable
private fun Stepper(label: String, value: String, modifier: Modifier, onMinus: () -> Unit, onPlus: () -> Unit) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        T(label, 11.5.sp, color = Neu.muted)
        Spacer(Modifier.height(6.dp))
        Row(
            Modifier.fillMaxWidth().inset(14.dp, 3.dp).padding(horizontal = 4.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            T("−", 18.sp, color = Neu.accent,
                modifier = Modifier.clip(RoundedCornerShape(10.dp)).tap(onMinus).padding(horizontal = 8.dp, vertical = 2.dp))
            T(value, 14.sp, FontWeight.SemiBold, modifier = Modifier.weight(1f), maxLines = 1)
            T("+", 18.sp, color = Neu.accent,
                modifier = Modifier.clip(RoundedCornerShape(10.dp)).tap(onPlus).padding(horizontal = 8.dp, vertical = 2.dp))
        }
    }
}
