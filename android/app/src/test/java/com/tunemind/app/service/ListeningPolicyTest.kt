package com.tunemind.app.service

import org.junit.Assert.*
import org.junit.Test

class ListeningPolicyTest {
    @Test fun permissionAloneNeverProvesHealth() {
        for (mask in 0..15) {
            assertEquals(mask == 15, ListeningPolicy.healthy(mask and 1 != 0, mask and 2 != 0,
                mask and 4 != 0, mask and 8 != 0, 1))
        }
    }

    @Test fun staleCallbacksAndClockResetAreUnhealthy() {
        for (age in listOf(-1L, 90_000L, 86_400_000L))
            assertFalse(ListeningPolicy.healthy(true, true, true, true, age))
    }

    @Test fun onlyClosedGapsAfterPrivacyCutoffCanBeRecovered() {
        assertFalse(ListeningPolicy.inGap(5, 1, null, 0))
        assertFalse(ListeningPolicy.inGap(5, 1, 8, 5))
        assertFalse(ListeningPolicy.inGap(9, 1, 8, 0))
        assertFalse(ListeningPolicy.inGap(1, 2, 8, 0))
        assertTrue(ListeningPolicy.inGap(6, 1, 8, 5))
    }

    @Test fun spotifyCanReportNearStartOrEndOfLocalPlay() {
        assertTrue(ListeningPolicy.overlapsCapture(90_000, 100_000, 180_000))
        assertTrue(ListeningPolicy.overlapsCapture(280_000, 100_000, 180_000))
        assertFalse(ListeningPolicy.overlapsCapture(600_000, 100_000, 180_000))
    }

    @Test fun hintsAreSpecificToKnownManufacturers() {
        assertNotNull(ListeningPolicy.guidance("Xiaomi"))
        assertNotNull(ListeningPolicy.guidance("SAMSUNG"))
        assertNull(ListeningPolicy.guidance("unknown"))
    }
}
