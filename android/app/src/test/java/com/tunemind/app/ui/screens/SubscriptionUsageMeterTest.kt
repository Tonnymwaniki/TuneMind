package com.tunemind.app.ui.screens

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SubscriptionUsageMeterTest {
    @Test
    fun nearLimitEntryUsesTodaysCounter() {
        val reading = selectAiUsageMeter(showDaily = true, dailyLimit = 5, dailyUsed = 4, monthlyLimit = 15, monthlyUsed = 7)

        assertTrue(reading.daily)
        assertEquals(1, reading.remaining)
        assertEquals(0.8f, reading.progress, 0.001f)
    }

    @Test
    fun normalEntryKeepsTheMonthlyCounter() {
        val reading = selectAiUsageMeter(showDaily = false, dailyLimit = 5, dailyUsed = 4, monthlyLimit = 15, monthlyUsed = 7)

        assertFalse(reading.daily)
        assertEquals(8, reading.remaining)
        assertEquals(7f / 15f, reading.progress, 0.001f)
    }

    @Test
    fun missingDailyLimitFallsBackToMonthAndCapsProgress() {
        val reading = selectAiUsageMeter(showDaily = true, dailyLimit = 0, dailyUsed = 4, monthlyLimit = 15, monthlyUsed = 99)
        val unavailable = selectAiUsageMeter(showDaily = true, dailyLimit = 0, dailyUsed = 0, monthlyLimit = 0, monthlyUsed = 0)

        assertFalse(reading.daily)
        assertEquals(0, reading.remaining)
        assertEquals(1f, reading.progress, 0f)
        assertEquals(0f, unavailable.progress, 0f)
    }
}
