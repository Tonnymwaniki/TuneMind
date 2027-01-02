package com.tunemind.app.sync

import com.tunemind.app.billing.BillingUiState
import com.tunemind.app.billing.TuneMindTier
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UpgradeNudgePlannerTest {

    @Test
    fun `free upgrade nudge requires 8 tracked songs, non-quiet hours, and 5-day cooldown`() {
        val now = 1_760_000_000_000L

        assertFalse(
            UpgradeNudgePlanner.shouldSendFreeUpgradeNudge(
                hasActivePremium = false,
                observedTrackCount = 3,
                isQuietHours = false,
                nowMs = now,
                lastSentAtMs = 0L
            )
        )
        assertFalse(
            UpgradeNudgePlanner.shouldSendFreeUpgradeNudge(
                hasActivePremium = false,
                observedTrackCount = 20,
                isQuietHours = true,
                nowMs = now,
                lastSentAtMs = 0L
            )
        )
        assertTrue(
            UpgradeNudgePlanner.shouldSendFreeUpgradeNudge(
                hasActivePremium = false,
                observedTrackCount = 12,
                isQuietHours = false,
                nowMs = now,
                lastSentAtMs = 0L
            )
        )
        assertFalse(
            UpgradeNudgePlanner.shouldSendFreeUpgradeNudge(
                hasActivePremium = false,
                observedTrackCount = 12,
                isQuietHours = false,
                nowMs = now,
                lastSentAtMs = now - 2L * 24L * 3_600_000L
            )
        )
        assertFalse(
            UpgradeNudgePlanner.shouldSendFreeUpgradeNudge(
                hasActivePremium = true,
                observedTrackCount = 50,
                isQuietHours = false,
                nowMs = now,
                lastSentAtMs = 0L
            )
        )
    }

    @Test
    fun `boost nudge only fires for premium users near daily cap without active boost balance`() {
        val now = 1_760_000_000_000L
        assertTrue(
            UpgradeNudgePlanner.shouldSendBoostNudge(
                hasActivePremium = true,
                isNearDailyLimit = true,
                hasAnyBoostBalance = false,
                isQuietHours = false,
                nowMs = now,
                lastSentAtMs = 0L
            )
        )
        assertFalse(
            UpgradeNudgePlanner.shouldSendBoostNudge(
                hasActivePremium = true,
                isNearDailyLimit = true,
                hasAnyBoostBalance = true,
                isQuietHours = false,
                nowMs = now,
                lastSentAtMs = 0L
            )
        )
    }

    @Test
    fun `billing state computes near daily limit and active boost flags accurately`() {
        val nearCap = BillingUiState(
            billingSource = "google_play",
            tier = TuneMindTier.PRO,
            hasProAccess = true,
            entitlementConfirmed = true,
            paywallEnforced = true,
            premiumAccessUntilMs = System.currentTimeMillis() + 60_000L,
            dailyAgentLimit = 12,
            dailyAgentUsed = 11,
            dailyVoiceMinutesLimit = 8,
            dailyVoiceMinutesUsed = 2
        )
        assertTrue(nearCap.isNearDailyLimit)
        assertFalse(nearCap.copy(dailyAgentUsed = 10).isNearDailyLimit)
        assertFalse(nearCap.hasAnyBoostBalance)
        assertFalse(nearCap.copy(paywallEnforced = false).isNearDailyLimit)
        assertFalse(nearCap.copy(entitlementConfirmed = false).isNearDailyLimit)
    }
}
