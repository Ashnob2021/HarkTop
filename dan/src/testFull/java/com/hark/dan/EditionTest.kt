package com.hark.dan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/** The full build keeps DAN's own id, version and session (kill switch, checks, restarts). */
class EditionTest {
    @Test fun fullIsNotLite() {
        assertFalse(BuildConfig.LITE)
        assertEquals("com.hark.dan", BuildConfig.APPLICATION_ID)
        assertEquals("1.2", BuildConfig.VERSION_NAME)
        assertEquals(6, BuildConfig.VERSION_CODE)
    }
}
