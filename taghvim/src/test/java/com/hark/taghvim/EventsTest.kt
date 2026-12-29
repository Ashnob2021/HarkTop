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

    @Test fun sources() {
        repo.enabled = setOf(EventSource.IRAN, EventSource.ANCIENT, EventSource.INTERNATIONAL)
        assertTrue(day(1405, 10, 4).events.isNotEmpty())
        println(repo.upcoming(PersianDate(1405, 10, 8).toJdn(), 5).map { it.persianTitle() + " " + it.events.map { e -> e.title } })
    }
}
