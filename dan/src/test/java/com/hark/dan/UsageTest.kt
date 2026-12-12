package com.hark.dan

import org.junit.Assert.assertEquals
import org.junit.Test

class UsageTest {
    @Test fun firstReadStartsFromNow() {
        assertEquals(0, Usage.delta(1_000_000, -1))
    }

    @Test fun normalGrowth() {
        assertEquals(500, Usage.delta(1_500, 1_000))
    }

    @Test fun counterRestartAfterReboot() {
        assertEquals(300, Usage.delta(300, 9_999_999))
    }

    @Test fun unsupportedCounter() {
        assertEquals(0, Usage.delta(-1, 1_000))
    }
}
