package com.hark.taghvim

import com.hark.taghvim.data.CustomOccasion
import com.hark.taghvim.data.EventRepository
import com.hark.taghvim.data.EventSource
import io.github.persiancalendar.calendar.PersianDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class CustomOccasionsTest {
    private fun jdn(y: Int, m: Int, d: Int) = PersianDate(y, m, d).toJdn()

    @Test
    fun yearlyRepeatMatchesEveryYear() {
        val o = CustomOccasion(1L, "تولد", 1400, 10, 8, repeatYearly = true)
        assertTrue(o.matches(jdn(1405, 10, 8)))
        assertTrue(o.matches(jdn(1406, 10, 8)))
        assertFalse(o.matches(jdn(1406, 10, 9)))
    }

    @Test
    fun oneOffMatchesOnlyItsYear() {
        val o = CustomOccasion(1L, "مهمانی", 1405, 10, 8, repeatYearly = false)
        assertTrue(o.matches(jdn(1405, 10, 8)))
        assertFalse(o.matches(jdn(1406, 10, 8)))
    }

    @Test
    fun esfand30FallsBackToLastDayInNonLeapYear() {
        // 1405 is not a leap year (Esfand has 29 days); 1403 is leap (30).
        val o = CustomOccasion(1L, "آخر سال", 1403, 12, 30, repeatYearly = true)
        assertTrue(o.matches(jdn(1403, 12, 30)))
        assertTrue(o.matches(jdn(1405, 12, 29)))
        assertFalse(o.matches(jdn(1405, 12, 28)))
    }

    @Test
    fun customOccasionAppearsInDayEventsAndHolidayFlagWorks() {
        val repo = EventRepository(File("src/main/assets/events.json").readText())
        repo.customOccasions = listOf(
            CustomOccasion(7L, "روز شخصی", 1405, 10, 8, repeatYearly = true, holiday = true)
        )
        val day = repo.day(jdn(1405, 10, 8))
        val custom = day.events.first { it.source == EventSource.CUSTOM }
        assertEquals("روز شخصی", custom.title)
        assertEquals(7L, custom.customId)
        assertEquals("شخصی", custom.kindLabel)
        assertTrue(day.isHoliday)
        // Cache must refresh when the list changes.
        repo.customOccasions = emptyList()
        assertTrue(repo.day(jdn(1405, 10, 8)).events.none { it.source == EventSource.CUSTOM })
    }
}
