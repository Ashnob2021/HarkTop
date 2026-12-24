package com.hark.dan

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfilesTest {

    @Test fun validatedCellBeatsCaptiveWifi() {
        val net = ProfileLogic.chooseNetwork(listOf(
            NetCandidate(Trigger.WIFI, validated = false, captive = true),
            NetCandidate(Trigger.CELL, validated = true, captive = false),
        ))
        assertEquals(Trigger.CELL, net)
    }

    @Test fun validatedCellBeatsUnvalidatedWifi() {
        val net = ProfileLogic.chooseNetwork(listOf(
            NetCandidate(Trigger.WIFI, validated = false, captive = false),
            NetCandidate(Trigger.CELL, validated = true, captive = false),
        ))
        assertEquals(Trigger.CELL, net)
    }

    @Test fun wifiPreferredWhenBothValidatedOrNone() {
        assertEquals(Trigger.WIFI, ProfileLogic.chooseNetwork(listOf(
            NetCandidate(Trigger.CELL, true, false), NetCandidate(Trigger.WIFI, true, false))))
        assertEquals(Trigger.WIFI, ProfileLogic.chooseNetwork(listOf(
            NetCandidate(Trigger.CELL, false, false), NetCandidate(Trigger.WIFI, false, false))))
    }

    @Test fun noUsableNetworkIsNull() {
        assertNull(ProfileLogic.chooseNetwork(emptyList()))
        assertNull(ProfileLogic.chooseNetwork(listOf(NetCandidate(Trigger.WIFI, false, true))))
    }

    @Test fun manualPickHoldsUntilNetworkKindChanges() {
        assertTrue(ProfileLogic.manualHolds("WIFI", Trigger.WIFI))
        assertFalse(ProfileLogic.manualHolds("WIFI", Trigger.CELL))
        assertFalse(ProfileLogic.manualHolds("CELL", Trigger.WIFI))
        assertTrue(ProfileLogic.manualHolds("NONE", null))
        assertFalse(ProfileLogic.manualHolds("NONE", Trigger.WIFI))
        assertFalse(ProfileLogic.manualHolds(null, Trigger.WIFI))
    }

    @Test fun duplicateNamesRejectedCaseInsensitively() {
        val list = listOf(Profile("main", "Main", Trigger.OFF), Profile("a1", "Home", Trigger.WIFI))
        assertTrue(ProfileLogic.nameTaken(list, " home ", null))
        assertTrue(ProfileLogic.nameTaken(list, "MAIN", "a1"))
        assertFalse(ProfileLogic.nameTaken(list, "Home", "a1"))
        assertFalse(ProfileLogic.nameTaken(list, "Mobile", null))
    }

    @Test fun profileFilesAreSeparateAndMainKeepsOldFile() {
        assertEquals("dan", Profiles.fileOf(Profiles.MAIN))
        assertEquals("dan_p_abc", Profiles.fileOf("abc"))
    }
}
