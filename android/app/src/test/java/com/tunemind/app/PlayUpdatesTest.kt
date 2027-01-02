package com.tunemind.app

import com.google.android.play.core.install.model.AppUpdateType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PlayUpdatesTest {
    @Test fun preferImmediateAndFallbackToFlexibleOnlyWhenImmediateDisallowed() {
        assertEquals(AppUpdateType.IMMEDIATE, updateMode(false, 0, true, true, false))
        assertEquals(AppUpdateType.IMMEDIATE, updateMode(false, 2, true, true, false))
        assertEquals(AppUpdateType.IMMEDIATE, updateMode(false, 2, true, false, false))
        assertEquals(AppUpdateType.FLEXIBLE, updateMode(false, 2, false, true, false))
        assertNull(updateMode(false, 2, false, false, false))
        assertNull(updateMode(false, 2, true, true, true))
    }

    @Test fun nextOpeningCanPromptButReturningFromPlayOrRotatingCannot() {
        assertEquals(true, resetOfferOnStop(launchingPlay = false, changingConfiguration = false))
        assertEquals(false, resetOfferOnStop(launchingPlay = true, changingConfiguration = false))
        assertEquals(false, resetOfferOnStop(launchingPlay = false, changingConfiguration = true))
        assertNull(updateMode(false, 5, true, true, true))
    }

    @Test fun criticalAndInProgressUpdates() {
        assertEquals(AppUpdateType.IMMEDIATE, updateMode(false, 5, true, true, false))
        assertEquals(AppUpdateType.FLEXIBLE, updateMode(false, 5, false, true, false))
        assertEquals(AppUpdateType.IMMEDIATE, updateMode(true, 5, true, false, true))
    }
}
