package com.hark.taghvim.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.hark.taghvim.data.Day
import com.hark.taghvim.data.EventRepository
import com.hark.taghvim.data.MonthPhotos
import com.hark.taghvim.data.Note
import com.hark.taghvim.data.fa
import com.hark.taghvim.data.persianMonthLength
import com.hark.taghvim.data.persianMonths
import com.hark.taghvim.data.relativeDays
import com.hark.taghvim.data.weekdayOf
import com.hark.taghvim.data.weekdayShort
import io.github.persiancalendar.calendar.PersianDate
import kotlinx.coroutines.launch

private const val PAGES = 2400
private const val MID = PAGES / 2

fun monthAt(base: PersianDate, offset: Int): Pair<Int, Int> {
    val total = base.year * 12 + (base.month - 1) + offset
    return total / 12 to total % 12 + 1
}

/** Day selected when paging [offset] months from [base]'s month: same day-of-month
 *  ([anchorDay]), clamped to the target month's length. */
fun monthNavTarget(base: PersianDate, offset: Int, anchorDay: Int): Long {
    val (y, m) = monthAt(base, offset)
    return PersianDate(y, m, minOf(anchorDay, persianMonthLength(y, m))).toJdn()
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MainScreen(
    repo: EventRepository,
    today: Long,
    selected: Long,
    weekMode: Boolean,
    notes: Map<Long, Note>,
    onSelect: (Long) -> Unit,
    onOpenDay: (Long) -> Unit,
    onWeekMode: (Boolean) -> Unit,
    onSettings: () -> Unit,
    monthPhotoVersion: Int = 0,
) {
    val sel = remember(selected, repo.enabled) { repo.day(selected) }
    val base = remember(today) { PersianDate(today) }
    val context = LocalContext.current
    val monthPhoto = remember(sel.persian.month, monthPhotoVersion, weekMode) {
        if (weekMode) null else MonthPhotos.file(context, sel.persian.month)?.let { MonthPhotos.load(it) }
    }
    val scope = rememberCoroutineScope()
    val pager = rememberPagerState(initialPage = MID) { PAGES }

    // Day-of-month kept across month paging (8 Dey -> 8 Bahman -> back to 8 Dey).
    // Clamping to a shorter month does not move the anchor, so 31 Shahrivar ->
    // 30 Mehr -> back to 31 Shahrivar. Only a manual pick moves the anchor.
    var anchorDay by remember { mutableIntStateOf(PersianDate(selected).dayOfMonth) }
    var pagerPick by remember { mutableStateOf<Long?>(null) }
    val selectManual: (Long) -> Unit = { jdn ->
        anchorDay = PersianDate(jdn).dayOfMonth
        onSelect(jdn)
    }
    val latestSelected by rememberUpdatedState(selected)
    val latestAnchor by rememberUpdatedState(anchorDay)

    // Keep the shown month in step with the selected day (e.g. "today" button, week paging).
    LaunchedEffect(selected) {
        if (selected != pagerPick) anchorDay = PersianDate(selected).dayOfMonth
        val p = PersianDate(selected)
        val target = MID + (p.year * 12 + p.month - 1) - (base.year * 12 + base.month - 1)
        if (pager.currentPage != target) pager.animateScrollToPage(target)
    }
    // When the user swipes to another month, select the anchor day in it so the
    // header, photo and grid all describe the same day. Read the LATEST selected
    // day here: capturing the initial value made paging back to the start month
    // a no-op, leaving the header on the previous month.
    LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage }.collect { page ->
            val (y, m) = monthAt(base, page - MID)
            val p = PersianDate(latestSelected)
            if (p.year != y || p.month != m) {
                val target = monthNavTarget(base, page - MID, latestAnchor)
                pagerPick = target
                onSelect(target)
            }
        }
    }

    Column(
        Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().verticalScroll(rememberScrollState())
    ) {
        // Top bar
        Row(
            Modifier.fillMaxWidth().padding(start = 22.dp, end = 22.dp, top = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Segmented(listOf("ماه", "هفته"), if (weekMode) 1 else 0, { onWeekMode(it == 1) }, Modifier.width(190.dp))
            Spacer(Modifier.weight(1f))
            if (selected != today) {
                Box(
                    Modifier.raised(14.dp, 4.dp).clip(RoundedCornerShape(14.dp)).tap { selectManual(today) }
                        .padding(horizontal = 14.dp, vertical = 9.dp)
                ) { T("امروز", 13.sp, FontWeight.SemiBold, Neu.accent) }
                Spacer(Modifier.width(14.dp))
            }
            CircleButton("☰", onClick = onSettings)
        }

        // Selected-day header; with a month photo it sits on the photo.
        if (monthPhoto != null) {
            Box(
                Modifier.fillMaxWidth().padding(start = 18.dp, end = 18.dp, top = 18.dp)
                    .height(232.dp).clip(RoundedCornerShape(26.dp)).tap { onOpenDay(selected) }
            ) {
                Image(
                    monthPhoto.asImageBitmap(), contentDescription = null,
                    modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop
                )
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(
                            listOf(Color.Black.copy(alpha = 0.28f), Color.Transparent, Color.Black.copy(alpha = 0.22f))
                        )
                    )
                )
                Column(Modifier.align(Alignment.TopStart).padding(start = 20.dp, top = 16.dp)) {
                    T("${persianMonths[sel.persian.month - 1]} ${sel.persian.year.fa()}", 15.sp, FontWeight.SemiBold, Color.White)
                    T(sel.persian.dayOfMonth.fa(), 72.sp, FontWeight.Light, Color.White, lineHeight = 76.sp)
                    T(com.hark.taghvim.data.weekdayNames[sel.weekday], 16.sp, FontWeight.SemiBold, Color.White)
                }
                T(
                    "${sel.islamicTitle()}، \u2066${sel.civilTitleEn()}\u2069", 12.sp, color = Color.White.copy(alpha = 0.9f),
                    modifier = Modifier.align(Alignment.BottomStart).padding(start = 20.dp, bottom = 36.dp)
                )
                // Numeric Gregorian date, bottom-left over the photo edge.
                Box(
                    Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = 34.dp)
                        .background(Color.Black.copy(alpha = 0.38f), RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    T("\u2066${sel.civilNumeric()}\u2069", 14.sp, FontWeight.SemiBold, Color.White)
                }
            }
        } else {
            Row(
                Modifier.fillMaxWidth().padding(start = 26.dp, end = 26.dp, top = 18.dp, bottom = 12.dp).tap { onOpenDay(selected) },
                verticalAlignment = Alignment.Bottom
            ) {
                T(sel.persian.dayOfMonth.fa(), 84.sp, FontWeight.Light, if (sel.isHoliday) Neu.accent else Neu.text, lineHeight = 84.sp)
                Spacer(Modifier.weight(1f))
                Column(horizontalAlignment = Alignment.End, modifier = Modifier.padding(bottom = 8.dp)) {
                    T(com.hark.taghvim.data.weekdayNames[sel.weekday], 20.sp, FontWeight.SemiBold)
                    T("${persianMonths[sel.persian.month - 1]} ${sel.persian.year.fa()}", 12.5.sp, color = Neu.muted)
                    T("${sel.islamicTitle()}، \u2066${sel.civilTitleEn()}\u2069", 12.5.sp, color = Neu.muted)
                }
            }
        }

        if (monthPhoto == null) {
            // Numeric Gregorian date above the month card, left side.
            Row(
                Modifier.fillMaxWidth().padding(start = 26.dp, end = 26.dp, bottom = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Spacer(Modifier.weight(1f))
                T("\u2066${sel.civilNumeric()}\u2069", 15.sp, FontWeight.SemiBold, Neu.accent)
            }
        }

        // Board
        Column(
            Modifier.padding(horizontal = 18.dp)
                .then(if (monthPhoto != null) Modifier.overlapTop(26.dp) else Modifier)
                .inset(26.dp, color = if (monthPhoto != null) Neu.photoCard else Neu.insetBg)
                .padding(horizontal = 6.dp, vertical = 10.dp)
        ) {
            val title: String
            val prev: () -> Unit
            val next: () -> Unit
            if (!weekMode) {
                val (vy, vm) = monthAt(base, pager.currentPage - MID)
                title = "${persianMonths[vm - 1]} ${vy.fa()}"
                prev = { scope.launch { pager.animateScrollToPage(pager.currentPage - 1) } }
                next = { scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } }
            } else {
                val a = PersianDate(weekStart(selected)); val b = PersianDate(weekStart(selected) + 6)
                title = if (a.month == b.month) "${a.dayOfMonth.fa()} تا ${b.dayOfMonth.fa()} ${persianMonths[b.month - 1]}"
                else "${a.dayOfMonth.fa()} ${persianMonths[a.month - 1]} تا ${b.dayOfMonth.fa()} ${persianMonths[b.month - 1]}"
                prev = { selectManual(selected - 7) }
                next = { selectManual(selected + 7) }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                CircleButton("‹", 34.dp, Neu.text2, 18.sp, prev)
                Spacer(Modifier.weight(1f))
                T(title, 15.sp, FontWeight.SemiBold)
                Spacer(Modifier.weight(1f))
                CircleButton("›", 34.dp, Neu.text2, 18.sp, next)
            }
            Spacer(Modifier.height(6.dp))
            WeekHeader()
            if (weekMode) {
                WeekRow(repo, weekStart(selected), today, selected, notes, selectManual, onOpenDay)
            } else {
                HorizontalPager(state = pager, beyondBoundsPageCount = 1) { page ->
                    val (y, m) = monthAt(base, page - MID)
                    MonthGrid(repo, y, m, today, selected, notes, selectManual, onOpenDay)
                }
            }
        }

        // Note field + add
        val note = notes[selected]
        Row(Modifier.padding(start = 18.dp, end = 18.dp, top = 18.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.weight(1f).height(52.dp).inset(18.dp).clip(RoundedCornerShape(18.dp)).tap { onOpenDay(selected) }
                    .padding(horizontal = 16.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                if (note != null && note.text.isNotBlank())
                    T(note.text, 13.5.sp, color = Neu.text, maxLines = 1)
                else T(if (selected == today) "برای امروز برنامه‌ای نداری" else "برای این روز برنامه‌ای نداری", 13.sp, color = Neu.muted)
            }
            Spacer(Modifier.width(14.dp))
            Box(
                Modifier.size(52.dp).raised(26.dp, 6.dp).clip(CircleShape).tap { onOpenDay(selected) },
                contentAlignment = Alignment.Center
            ) { T("+", 26.sp, FontWeight.Light, Neu.accent) }
        }

        // Events of the selected day / the week
        if (weekMode) {
            WeekList(repo, weekStart(selected), today, onOpenDay)
        } else {
            DayEvents(sel, onOpenDay)
            NextHoliday(repo, today, selected, onOpenDay)
        }
        Spacer(Modifier.height(24.dp))
    }
}

fun weekStart(jdn: Long): Long = jdn - weekdayOf(jdn)

@Composable
private fun WeekHeader() {
    Row(Modifier.fillMaxWidth().padding(bottom = 2.dp)) {
        weekdayShort.forEachIndexed { i, s ->
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                T(s, 11.sp, color = if (i == 6) Neu.accent else Neu.muted)
            }
        }
    }
}


@Composable
private fun MonthGrid(
    repo: EventRepository, year: Int, month: Int, today: Long, selected: Long, notes: Map<Long, Note>,
    onSelect: (Long) -> Unit, onOpenDay: (Long) -> Unit,
) {
    val first = remember(year, month) { PersianDate(year, month, 1).toJdn() }
    val len = remember(year, month) { persianMonthLength(year, month) }
    val lead = weekdayOf(first)
    val rows = (lead + len + 6) / 7
    Column {
        for (r in 0 until rows) {
            Row(Modifier.fillMaxWidth()) {
                for (c in 0 until 7) {
                    val idx = r * 7 + c - lead
                    val jdn = first + idx
                    Box(Modifier.weight(1f)) {
                        val outside = idx < 0 || idx >= len
                        DayCell(repo.day(jdn), outside, jdn == today, jdn == selected, notes.containsKey(jdn), 54) {
                            if (outside) onSelect(jdn) else if (jdn == selected) onOpenDay(jdn) else onSelect(jdn)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WeekRow(
    repo: EventRepository, start: Long, today: Long, selected: Long, notes: Map<Long, Note>,
    onSelect: (Long) -> Unit, onOpenDay: (Long) -> Unit,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.weight(1f)) {
            for (i in 0 until 7) {
                val jdn = start + i
                Box(Modifier.weight(1f)) {
                    DayCell(repo.day(jdn), false, jdn == today, jdn == selected, notes.containsKey(jdn), 64) {
                        if (jdn == selected) onOpenDay(jdn) else onSelect(jdn)
                    }
                }
            }
        }
    }
}

@Composable
private fun DayCell(day: Day, outside: Boolean, isToday: Boolean, isSelected: Boolean, hasNote: Boolean, heightDp: Int, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    val surface = when {
        outside -> Modifier
        isToday -> Modifier.raised(14.dp, 4.dp)
        isSelected -> Modifier.inset(14.dp, 3.dp)
        else -> Modifier
    }
    Box(
        Modifier.padding(horizontal = 2.dp, vertical = 2.dp).fillMaxWidth().height(heightDp.dp).then(surface).clip(shape).tap(onClick),
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            val color = when {
                outside -> Neu.faint
                day.isHoliday -> Neu.accent
                else -> Neu.text
            }
            T(day.persian.dayOfMonth.fa(), 17.sp, if (isToday) FontWeight.Bold else FontWeight.Medium, color, lineHeight = 20.sp)
            if (!outside) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    T(day.islamic.dayOfMonth.fa(), 8.5.sp, color = Neu.muted, lineHeight = 11.sp)
                    T(day.civil.dayOfMonth.toString(), 8.5.sp, color = Neu.muted, lineHeight = 11.sp)
                }
                Row(Modifier.height(6.dp).padding(top = 2.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    if (day.events.isNotEmpty()) Box(
                        Modifier.size(4.dp).clip(CircleShape)
                            .raised(2.dp, 0.dp, if (day.events.any { it.holiday }) Neu.accent else Neu.muted)
                    )
                    if (hasNote) Box(Modifier.size(4.dp).clip(CircleShape).raised(2.dp, 0.dp, Neu.accent))
                }
            }
        }
    }
}

@Composable
private fun DayEvents(day: Day, onOpenDay: (Long) -> Unit) {
    if (day.events.isEmpty()) return
    SectionLabel("مناسبت‌های این روز")
    Column(Modifier.padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        day.events.take(4).forEach { e ->
            EventRow(
                badge = if (e.holiday) "✦" else "•", title = e.title, subtitle = e.kindLabel, holiday = e.holiday,
                tag = if (e.holiday) "تعطیل" else null
            ) { onOpenDay(day.jdn) }
        }
        if (day.events.size > 4) T("و ${(day.events.size - 4).fa()} مناسبت دیگر…", 12.sp, color = Neu.muted,
            modifier = Modifier.padding(start = 8.dp).tap { onOpenDay(day.jdn) })
    }
}

@Composable
private fun NextHoliday(repo: EventRepository, today: Long, selected: Long, onOpenDay: (Long) -> Unit) {
    val next = remember(today, selected, repo.enabled) { repo.upcoming(maxOf(today, selected), 2, 200, holidaysOnly = true) }
    if (next.isEmpty()) return
    SectionLabel("تعطیلات پیش رو")
    Column(Modifier.padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        next.forEach { d ->
            val h = d.holidayEvents.first()
            EventRow(
                badge = d.persian.dayOfMonth.fa(), title = h.title,
                subtitle = "${com.hark.taghvim.data.weekdayNames[d.weekday]} ${d.persianTitle()}، ${relativeDays(today, d.jdn)}",
                holiday = true, tag = "تعطیل"
            ) { onOpenDay(d.jdn) }
        }
    }
}

@Composable
private fun WeekList(repo: EventRepository, start: Long, today: Long, onOpenDay: (Long) -> Unit) {
    SectionLabel("این هفته")
    Column(Modifier.padding(horizontal = 18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        for (i in 0 until 7) {
            val d = repo.day(start + i)
            val title = d.events.firstOrNull()?.title ?: if (d.isFriday) "جمعه" else "بدون مناسبت"
            val more = if (d.events.size > 1) " و ${(d.events.size - 1).fa()} مناسبت دیگر" else ""
            EventRow(
                badge = d.persian.dayOfMonth.fa(),
                title = title,
                subtitle = "${com.hark.taghvim.data.weekdayNames[d.weekday]}${if (d.jdn == today) "، امروز" else ""}$more",
                holiday = d.isHoliday,
                tag = if (d.events.any { it.holiday }) "تعطیل" else null
            ) { onOpenDay(d.jdn) }
        }
    }
}

/** Pull this block up over the previous one by [overlap], keeping layout height consistent. */
private fun Modifier.overlapTop(overlap: androidx.compose.ui.unit.Dp): Modifier = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints)
    val o = overlap.roundToPx()
    layout(placeable.width, (placeable.height - o).coerceAtLeast(0)) { placeable.place(0, -o) }
}
