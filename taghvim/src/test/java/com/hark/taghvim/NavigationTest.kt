package com.hark.taghvim

import com.hark.taghvim.ui.monthNavTarget
import io.github.persiancalendar.calendar.PersianDate
import org.junit.Assert.assertEquals
import org.junit.Test

class NavigationTest {
    private fun nav(base: PersianDate, offset: Int, anchor: Int) =
        PersianDate(monthNavTarget(base, offset, anchor))

    @Test fun monthPagingKeepsDayOfMonth() {
        val dey8 = PersianDate(1405, 10, 8)
        assertEquals(PersianDate(1405, 11, 8), nav(dey8, 1, 8))   // 8 Dey -> 8 Bahman
        assertEquals(PersianDate(1405, 10, 8), nav(dey8, 0, 8))   // back -> 8 Dey
        assertEquals(PersianDate(1405, 9, 8), nav(dey8, -1, 8))   // 8 Azar
        assertEquals(PersianDate(1406, 10, 8), nav(dey8, 12, 8))  // year rollover
    }

    @Test fun monthPagingClampsToShorterMonth() {
        val shahrivar31 = PersianDate(1405, 6, 31)
        assertEquals(PersianDate(1405, 7, 30), nav(shahrivar31, 1, 31)) // Mehr has 30
        // Anchor stays 31, so paging back restores the 31st.
        assertEquals(PersianDate(1405, 6, 31), nav(shahrivar31, 0, 31))
        assertEquals(PersianDate(1405, 12, 29), nav(PersianDate(1405, 11, 30), 1, 30)) // Esfand 1405: 29
    }
}
