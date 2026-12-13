package com.hark.dan

import org.junit.Assert.assertEquals
import org.junit.Test

class UsageTest {
    @Test fun emptyBuckets() {
        assertEquals(Usage.Totals(0, 0), Usage.sumBuckets(emptyList()))
    }

    @Test fun sumsWifiAndMobile() {
        val t = Usage.sumBuckets(listOf(100L to 40L, 50L to 10L))
        assertEquals(150, t.rx)
        assertEquals(50, t.tx)
        assertEquals(200, t.total)
    }
}
