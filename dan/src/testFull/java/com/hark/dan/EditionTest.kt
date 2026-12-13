package com.hark.dan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** The full flavor (1.2 session: kill switch, checks, restarts) is kept in the source, not released. */
class EditionTest {
    @Test fun fullIsNotLite() {
        assertFalse(BuildConfig.LITE)
        assertEquals("com.hark.dan", BuildConfig.APPLICATION_ID)
        assertEquals("1.3.11", BuildConfig.VERSION_NAME)
        assertEquals(18, BuildConfig.VERSION_CODE)
    }
}
