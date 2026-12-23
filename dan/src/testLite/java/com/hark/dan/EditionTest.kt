package com.hark.dan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The lite session ships as DAN itself: DAN's id, so it installs over DAN and keeps its settings. */
class EditionTest {
    @Test fun liteShipsAsDan() {
        assertTrue(BuildConfig.LITE)
        assertEquals("com.hark.dan.temp2", BuildConfig.APPLICATION_ID)
        assertEquals("2.0.0", BuildConfig.VERSION_NAME)
        assertEquals(30, BuildConfig.VERSION_CODE)
    }
}
