package com.hark.dan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The lite build installs beside full DAN (own id) and runs the core-only session. */
class EditionTest {
    @Test fun liteIsSeparateApp() {
        assertTrue(BuildConfig.LITE)
        assertEquals("com.hark.dan.lite", BuildConfig.APPLICATION_ID)
        assertEquals("1.2-lite", BuildConfig.VERSION_NAME)
        assertEquals(6, BuildConfig.VERSION_CODE)
    }
}
