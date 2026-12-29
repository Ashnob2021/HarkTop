package com.hark.taghvim.data

import io.github.persiancalendar.calendar.CivilDate
import io.github.persiancalendar.calendar.IslamicDate
import io.github.persiancalendar.calendar.PersianDate
import org.json.JSONArray

enum class EventSource { IRAN, ANCIENT, INTERNATIONAL, CUSTOM }
enum class EventCalendar { PERSIAN, HIJRI, GREGORIAN }

data class Event(
    val title: String,
    val holiday: Boolean,
    val source: EventSource,
    val calendar: EventCalendar,
    /** Set for occasions the user added by hand (MP variant); null for built-in ones. */
    val customId: Long? = null,
) {
    val kindLabel: String
        get() = when (source) {
            EventSource.CUSTOM -> "شخصی"
            EventSource.ANCIENT -> "ایران باستان"
            EventSource.INTERNATIONAL -> "بین‌المللی"
            EventSource.IRAN -> when (calendar) {
                EventCalendar.HIJRI -> "مذهبی"
                EventCalendar.GREGORIAN -> "میلادی"
                EventCalendar.PERSIAN -> "ملی"
            }
        }
}

private sealed interface Rule {
    data class Simple(val month: Int, val day: Int) : Rule
    data class EndOfMonth(val month: Int) : Rule
    data class LastWeekday(val month: Int, val weekday: Int, val offset: Int) : Rule
    data class NthWeekday(val month: Int, val weekday: Int, val nth: Int) : Rule
    data class NthDayFrom(val month: Int, val day: Int, val nth: Int) : Rule
}

private class RuledEvent(val event: Event, val rule: Rule)

/** Official Iranian calendar events (persian-calendar/events, CC0; source: calendar.ut.ac.ir 1405). */
class EventRepository(json: String) {
    private val all: List<RuledEvent>

    init {
        val arr = JSONArray(json)
        val list = ArrayList<RuledEvent>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val source = when (o.getString("type")) {
                "Iran" -> EventSource.IRAN
                "AncientIran" -> EventSource.ANCIENT
                "International" -> EventSource.INTERNATIONAL
                else -> continue
            }
            val cal = when (o.getString("calendar")) {
                "Persian" -> EventCalendar.PERSIAN
                "Hijri" -> EventCalendar.HIJRI
                "Gregorian" -> EventCalendar.GREGORIAN
                else -> continue
            }
            val month = o.getInt("month")
            val rule = when (o.getString("rule")) {
                "simple" -> Rule.Simple(month, o.getInt("day"))
                "end of month" -> Rule.EndOfMonth(month)
                "last weekday of month" -> Rule.LastWeekday(month, o.getInt("weekday"), o.optInt("offset", 0))
                "nth weekday of month" -> Rule.NthWeekday(month, o.getInt("weekday"), o.getInt("nth"))
                "nth day from" -> Rule.NthDayFrom(month, o.getInt("day"), o.getInt("nth"))
                else -> continue
            }
            list += RuledEvent(Event(o.getString("title"), o.getBoolean("holiday"), source, cal), rule)
        }
        all = list
    }

    var enabled: Set<EventSource> = setOf(EventSource.IRAN)

    /** MP variant: occasions added by hand; merged into every day. */
    var customOccasions: List<CustomOccasion> = emptyList()

    /** Data weekday: 1 = Sunday … 6 = Friday, 7 = Saturday. Ours: 0 = Saturday … 6 = Friday. */
    private fun dataWeekday(ourWeekday: Int) = if (ourWeekday == 0) 7 else ourWeekday

    private class Ymd(val y: Int, val m: Int, val d: Int, val len: Int)

    private fun ymdFor(cal: EventCalendar, jdn: Long): Ymd = when (cal) {
        EventCalendar.PERSIAN -> PersianDate(jdn).let { Ymd(it.year, it.month, it.dayOfMonth, persianMonthLength(it.year, it.month)) }
        EventCalendar.HIJRI -> IslamicDate(jdn).let { Ymd(it.year, it.month, it.dayOfMonth, islamicMonthLength(it.year, it.month)) }
        EventCalendar.GREGORIAN -> CivilDate(jdn).let {
            val len = (CivilDate(if (it.month == 12) it.year + 1 else it.year, if (it.month == 12) 1 else it.month + 1, 1).toJdn() -
                CivilDate(it.year, it.month, 1).toJdn()).toInt()
            Ymd(it.year, it.month, it.dayOfMonth, len)
        }
    }

    private fun matches(rule: Rule, cal: EventCalendar, jdn: Long, cache: HashMap<EventCalendar, Ymd>): Boolean {
        fun ymd(j: Long) = if (j == jdn) cache.getOrPut(cal) { ymdFor(cal, j) } else ymdFor(cal, j)
        return when (rule) {
            is Rule.Simple -> ymd(jdn).let { it.m == rule.month && it.d == rule.day }
            is Rule.EndOfMonth -> ymd(jdn).let { it.m == rule.month && it.d == it.len }
            is Rule.LastWeekday -> {
                val target = jdn - rule.offset
                dataWeekday(weekdayOf(target)) == rule.weekday &&
                    ymd(target).let { it.m == rule.month && it.d + 7 > it.len }
            }
            is Rule.NthWeekday -> dataWeekday(weekdayOf(jdn)) == rule.weekday &&
                ymd(jdn).let { it.m == rule.month && (it.d - 1) / 7 + 1 == rule.nth }
            is Rule.NthDayFrom -> {
                val y = ymd(jdn).y
                val start = when (cal) {
                    EventCalendar.PERSIAN -> PersianDate(y, rule.month, rule.day).toJdn()
                    EventCalendar.HIJRI -> IslamicDate(y, rule.month, rule.day).toJdn()
                    EventCalendar.GREGORIAN -> CivilDate(y, rule.month, rule.day).toJdn()
                }
                jdn - start + 1 == rule.nth.toLong()
            }
        }
    }

    private val dayCache = HashMap<Long, List<Event>>()
    private var cacheKey: Pair<Set<EventSource>, List<CustomOccasion>>? = null

    fun eventsOn(jdn: Long): List<Event> {
        val key = enabled to customOccasions
        if (cacheKey != key) { dayCache.clear(); cacheKey = key }
        return dayCache.getOrPut(jdn) {
            val cache = HashMap<EventCalendar, Ymd>()
            val builtIn = all.asSequence()
                .filter { it.event.source in enabled }
                .filter { matches(it.rule, it.event.calendar, jdn, cache) }
                .map { it.event }
            val custom = customOccasions.asSequence()
                .filter { it.matches(jdn) }
                .map { it.toEvent() }
            // Holidays first, then Iranian, then the rest.
            (builtIn + custom)
                .sortedWith(compareBy<Event>({ !it.holiday }, { it.source.ordinal }))
                .toList()
        }
    }

    fun day(jdn: Long): Day = Day(
        jdn, PersianDate(jdn), CivilDate(jdn), IslamicDate(jdn), weekdayOf(jdn), eventsOn(jdn)
    )

    /** Upcoming days with events, starting after [fromJdn] (exclusive), within [horizon] days. */
    fun upcoming(fromJdn: Long, count: Int, horizon: Int = 120, holidaysOnly: Boolean = false): List<Day> {
        val out = ArrayList<Day>()
        var j = fromJdn + 1
        while (out.size < count && j <= fromJdn + horizon) {
            val d = day(j)
            val ok = if (holidaysOnly) d.events.any { it.holiday } else d.events.isNotEmpty()
            if (ok) out += d
            j++
        }
        return out
    }
}
