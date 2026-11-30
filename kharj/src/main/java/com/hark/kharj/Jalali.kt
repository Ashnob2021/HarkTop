package com.hark.kharj

import java.util.Calendar
import java.util.GregorianCalendar

/** A Jalali (Shamsi) date. Stored in the database as one Int: yyyymmdd. */
data class JDate(val y: Int, val m: Int, val d: Int) : Comparable<JDate> {
    val key: Int get() = y * 10000 + m * 100 + d
    override fun compareTo(other: JDate) = key.compareTo(other.key)
    override fun toString() = Fa.digits(String.format(java.util.Locale.US, "%04d/%02d/%02d", y, m, d))

    fun plusDays(n: Int): JDate {
        val (gy, gm, gd) = Jalali.toGregorian(y, m, d)
        val c = GregorianCalendar(gy, gm - 1, gd)
        c.add(Calendar.DAY_OF_MONTH, n)
        return Jalali.fromGregorian(c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH))
    }

    fun weekday(): String {
        val (gy, gm, gd) = Jalali.toGregorian(y, m, d)
        return when (GregorianCalendar(gy, gm - 1, gd).get(Calendar.DAY_OF_WEEK)) {
            Calendar.SATURDAY -> "شنبه"
            Calendar.SUNDAY -> "یکشنبه"
            Calendar.MONDAY -> "دوشنبه"
            Calendar.TUESDAY -> "سه‌شنبه"
            Calendar.WEDNESDAY -> "چهارشنبه"
            Calendar.THURSDAY -> "پنجشنبه"
            else -> "جمعه"
        }
    }

    companion object {
        fun fromKey(k: Int) = JDate(k / 10000, (k / 100) % 100, k % 100)
        fun today(): JDate {
            val c = Calendar.getInstance()
            return Jalali.fromGregorian(c.get(Calendar.YEAR), c.get(Calendar.MONTH) + 1, c.get(Calendar.DAY_OF_MONTH))
        }
    }
}

object Jalali {
    val MONTHS = arrayOf("فروردین", "اردیبهشت", "خرداد", "تیر", "مرداد", "شهریور", "مهر", "آبان", "آذر", "دی", "بهمن", "اسفند")

    fun fromGregorian(gy: Int, gm: Int, gd: Int): JDate {
        val gdm = intArrayOf(0, 31, 59, 90, 120, 151, 181, 212, 243, 273, 304, 334)
        val gy2 = if (gm > 2) gy + 1 else gy
        var days = 355666 + 365 * gy + (gy2 + 3) / 4 - (gy2 + 99) / 100 + (gy2 + 399) / 400 + gd + gdm[gm - 1]
        var jy = -1595 + 33 * (days / 12053); days %= 12053
        jy += 4 * (days / 1461); days %= 1461
        if (days > 365) { jy += (days - 1) / 365; days = (days - 1) % 365 }
        return if (days < 186) JDate(jy, 1 + days / 31, 1 + days % 31)
        else JDate(jy, 7 + (days - 186) / 30, 1 + (days - 186) % 30)
    }

    fun toGregorian(jy0: Int, jm: Int, jd: Int): Triple<Int, Int, Int> {
        val jy = jy0 + 1595
        var days = -355668 + 365 * jy + (jy / 33) * 8 + ((jy % 33) + 3) / 4 + jd +
            if (jm < 7) (jm - 1) * 31 else (jm - 7) * 30 + 186
        var gy = 400 * (days / 146097); days %= 146097
        if (days > 36524) {
            days--; gy += 100 * (days / 36524); days %= 36524
            if (days >= 365) days++
        }
        gy += 4 * (days / 1461); days %= 1461
        if (days > 365) { gy += (days - 1) / 365; days = (days - 1) % 365 }
        var gd = days + 1
        val leap = (gy % 4 == 0 && gy % 100 != 0) || gy % 400 == 0
        val sa = intArrayOf(0, 31, if (leap) 29 else 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31)
        var gm = 0
        while (gm < 13 && gd > sa[gm]) { gd -= sa[gm]; gm++ }
        return Triple(gy, gm, gd)
    }

    fun monthLength(y: Int, m: Int): Int = when {
        m <= 6 -> 31
        m <= 11 -> 30
        else -> if (JDate(y, 12, 29).plusDays(1).m == 12) 30 else 29
    }
}

object Fa {
    private const val FA = "۰۱۲۳۴۵۶۷۸۹"
    fun digits(s: String) = buildString { s.forEach { append(if (it in '0'..'9') FA[it - '0'] else it) } }
    /** Accepts Persian, Arabic and Latin digits and separators; returns the number or null. */
    fun parseNumber(s: String): Long? {
        val latin = buildString {
            s.forEach { ch ->
                when (ch) {
                    in '0'..'9' -> append(ch)
                    in '۰'..'۹' -> append('0' + (ch - '۰'))
                    in '٠'..'٩' -> append('0' + (ch - '٠'))
                }
            }
        }
        return latin.takeIf { it.isNotEmpty() && it.length <= 15 }?.toLong()
    }
    fun money(v: Long): String = digits(String.format(java.util.Locale.US, "%,d", v).replace(',', '٬')) + " تومان"
    /** One spelling for an item name, so "نان", " نان " and "نان" with Arabic letters match. */
    fun normItem(s: String) = s.trim().replace(Regex("\\s+"), " ").replace('ي', 'ی').replace('ك', 'ک')
}
