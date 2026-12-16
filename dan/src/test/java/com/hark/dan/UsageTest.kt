package com.hark.dan

import org.junit.Assert.assertEquals
import org.junit.Test

class UsageTest {
    @Test fun growth() = assertEquals(500, Usage.delta(1_500, 1_000))
    @Test fun firstReading() = assertEquals(1_200, Usage.delta(1_200, 0))
    @Test fun hevRestarted() = assertEquals(300, Usage.delta(300, 9_999_999))
    @Test fun badCounter() = assertEquals(0, Usage.delta(-1, 1_000))

    @Test fun format() {
        assertEquals("512 B", Usage.format(512))
        assertEquals("2 KB", Usage.format(2048))
        assertEquals("1.5 MB", Usage.format(1_572_864))
        assertEquals("1.24 GB", Usage.format(1_331_439_862))
    }
}
