package com.hark.taghvim

import com.hark.taghvim.data.EventRepository
import com.hark.taghvim.data.EventSource
import com.hark.taghvim.data.weekdayOf
import io.github.persiancalendar.calendar.CivilDate
import io.github.persiancalendar.calendar.PersianDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class EventsTest {
    private val repo = EventRepository(File("src/main/assets/events.json").readText())

    private fun day(y: Int, m: Int, d: Int) = repo.day(PersianDate(y, m, d).toJdn())

    @Test fun conversions() {
        val d = day(1405, 10, 8)
        assertEquals(CivilDate(2026, 12, 29), d.civil)
        assertEquals(3, d.weekday) // Tuesday
        assertEquals(6, weekdayOf(CivilDate(2027, 1, 1).toJdn())) // Friday
        assertEquals(7, d.islamic.month)
    }

    @Test fun officialHolidays1405() {
        val holidays = listOf(1 to 1, 1 to 2, 1 to 3, 1 to 4, 1 to 12, 1 to 13, 1 to 25, 3 to 6, 3 to 14, 3 to 15,
            4 to 3, 4 to 4, 10 to 2, 10 to 16, 11 to 4, 11 to 22, 12 to 9, 12 to 19, 12 to 20, 12 to 29)
        for ((m, d) in holidays) assertTrue("$m/$d ${day(1405, m, d).events}", day(1405, m, d).events.any { it.holiday })
        assertFalse(day(1405, 10, 1).events.any { it.holiday })
        assertFalse(day(1405, 10, 15).events.any { it.holiday })
        val total = (0 until 365).map { repo.day(PersianDate(1405, 1, 1).toJdn() + it) }.count { d -> d.events.any { it.holiday } }
        println("holiday days 1405 = $total")
        println(day(1405, 10, 16).events)
    }

    /** Official 1406 calendar (Univ. of Tehran Calendar Center): all 27 holidays, incl. lunar ones. */
    @Test fun officialHolidays1406() {
        val holidays = listOf(1 to 1, 1 to 2, 1 to 3, 1 to 4, 1 to 12, 1 to 13, 1 to 14, 2 to 27, 3 to 4, 3 to 14, 3 to 15,
            3 to 24, 3 to 25, 5 to 3, 5 to 11, 5 to 12, 5 to 20, 5 to 29, 8 to 11, 9 to 21, 10 to 5, 10 to 23,
            11 to 22, 11 to 28, 12 to 8, 12 to 9, 12 to 29)
        for ((m, d) in holidays) assertTrue("1406/$m/$d ${day(1406, m, d).events}", day(1406, m, d).events.any { it.holiday })
        val total = (0 until 365).map { repo.day(PersianDate(1406, 1, 1).toJdn() + it) }.count { d -> d.events.any { it.holiday } }
        assertEquals(27, total)
        assertEquals(3, day(1406, 8, 11).islamic.dayOfMonth)  // 11 Aban = 3 Jumada II (Shahadat Hazrat Fatimah)
        assertEquals(6, day(1406, 8, 11).islamic.month)
        assertEquals(20, day(1406, 8, 28).islamic.dayOfMonth) // 28 Aban = 20 Jumada II
        assertEquals(1, day(1406, 11, 8).islamic.dayOfMonth)  // 8 Bahman = 1 Ramadan
    }

    @Test fun sources() {
        repo.enabled = setOf(EventSource.IRAN, EventSource.ANCIENT, EventSource.INTERNATIONAL)
        assertTrue(day(1405, 10, 4).events.isNotEmpty())
        println(repo.upcoming(PersianDate(1405, 10, 8).toJdn(), 5).map { it.persianTitle() + " " + it.events.map { e -> e.title } })
    }
}
