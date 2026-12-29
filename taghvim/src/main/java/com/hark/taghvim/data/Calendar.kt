package com.hark.taghvim.data

import io.github.persiancalendar.calendar.CivilDate
import io.github.persiancalendar.calendar.IslamicDate
import io.github.persiancalendar.calendar.PersianDate
import java.util.Calendar
import java.util.TimeZone

val persianMonths = listOf(
    "فروردین", "اردیبهشت", "خرداد", "تیر", "مرداد", "شهریور",
    "مهر", "آبان", "آذر", "دی", "بهمن", "اسفند"
)
val islamicMonths = listOf(
    "محرم", "صفر", "ربیع‌الاول", "ربیع‌الثانی", "جمادی‌الاول", "جمادی‌الثانی",
    "رجب", "شعبان", "رمضان", "شوال", "ذی‌القعده", "ذی‌الحجه"
)
val gregorianMonthsFa = listOf(
    "ژانویه", "فوریه", "مارس", "آوریل", "مه", "ژوئن",
    "ژوئیه", "اوت", "سپتامبر", "اکتبر", "نوامبر", "دسامبر"
)
val gregorianMonthsEn = listOf(
    "Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"
)
val gregorianMonthsEnFull = listOf(
    "January", "February", "March", "April", "May", "June",
    "July", "August", "September", "October", "November", "December"
)
/** Saturday-first. */
val weekdayNames = listOf("شنبه", "یکشنبه", "دوشنبه", "سه‌شنبه", "چهارشنبه", "پنجشنبه", "جمعه")
val weekdayShort = listOf("ش", "ی", "د", "س", "چ", "پ", "ج")
val weekdayEn = listOf("Saturday", "Sunday", "Monday", "Tuesday", "Wednesday", "Thursday", "Friday")

private const val FA_DIGITS = "۰۱۲۳۴۵۶۷۸۹"
fun Int.fa(): String = toString().fa()
fun Long.fa(): String = toString().fa()
fun String.fa(): String = buildString(length) {
    for (c in this@fa) append(if (c in '0'..'9') FA_DIGITS[c - '0'] else c)
}

/** Saturday = 0 … Friday = 6. JDN 0 is a Monday. */
fun weekdayOf(jdn: Long): Int = ((jdn % 7 + 2) % 7).toInt()

fun todayJdn(): Long {
    val c = Calendar.getInstance(TimeZone.getDefault())
    return CivilDate(c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH)).toJdn()
}

fun persianMonthLength(year: Int, month: Int): Int {
    val start = PersianDate(year, month, 1).toJdn()
    val (ny, nm) = if (month == 12) year + 1 to 1 else year to month + 1
    return (PersianDate(ny, nm, 1).toJdn() - start).toInt()
}

fun persianYearLength(year: Int): Int =
    (PersianDate(year + 1, 1, 1).toJdn() - PersianDate(year, 1, 1).toJdn()).toInt()

fun islamicMonthLength(year: Int, month: Int): Int {
    val start = IslamicDate(year, month, 1).toJdn()
    val (ny, nm) = if (month == 12) year + 1 to 1 else year to month + 1
    return (IslamicDate(ny, nm, 1).toJdn() - start).toInt()
}

data class Day(
    val jdn: Long,
    val persian: PersianDate,
    val civil: CivilDate,
    val islamic: IslamicDate,
    val weekday: Int,
    val events: List<Event>,
) {
    val isFriday get() = weekday == 6
    val isHoliday get() = isFriday || events.any { it.holiday }
    val holidayEvents get() = events.filter { it.holiday }

    fun persianTitle() = "${persian.dayOfMonth.fa()} ${persianMonths[persian.month - 1]} ${persian.year.fa()}"
    fun islamicTitle() = "${islamic.dayOfMonth.fa()} ${islamicMonths[islamic.month - 1]} ${islamic.year.fa()}"
    fun civilTitleEn() = "${civil.dayOfMonth} ${gregorianMonthsEn[civil.month - 1]} ${civil.year}"
    fun civilTitleEnFull() =
        "${weekdayEn[weekday]}, ${civil.dayOfMonth} ${gregorianMonthsEnFull[civil.month - 1]} ${civil.year}"
    /** Numeric Gregorian date, e.g. 2026/12/29 (MP variant header). */
    fun civilNumeric() = "%04d/%02d/%02d".format(civil.year, civil.month, civil.dayOfMonth)
    fun civilTitleFa() = "${civil.dayOfMonth.fa()} ${gregorianMonthsFa[civil.month - 1]} ${civil.year.fa()}"
}

fun relativeDays(from: Long, to: Long): String {
    val d = (to - from).toInt()
    return when {
        d == 0 -> "امروز"
        d == 1 -> "فردا"
        d == 2 -> "پس‌فردا"
        d == -1 -> "دیروز"
        d > 0 -> "${d.fa()} روز دیگر"
        else -> "${(-d).fa()} روز پیش"
    }
}
