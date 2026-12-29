package com.hark.taghvim.data

import io.github.persiancalendar.calendar.PersianDate

/** MP variant only: an occasion the user added by hand (Jalali date). */
data class CustomOccasion(
    val id: Long,
    val title: String,
    val year: Int,
    val month: Int,
    val day: Int,
    val repeatYearly: Boolean = true,
    val holiday: Boolean = false,
) {
    /**
     * Yearly occasions match month/day every year. A day that does not exist
     * in a given year (30 Esfand in a non-leap year) is shown on the last
     * day of that month instead of disappearing.
     */
    fun matches(jdn: Long): Boolean {
        val p = PersianDate(jdn)
        if (p.month != month) return false
        if (!repeatYearly) return p.year == year && p.dayOfMonth == day
        val len = persianMonthLength(p.year, month)
        return p.dayOfMonth == minOf(day, len)
    }

    fun toEvent(): Event = Event(
        title = title,
        holiday = holiday,
        source = EventSource.CUSTOM,
        calendar = EventCalendar.PERSIAN,
        customId = id,
    )
}
