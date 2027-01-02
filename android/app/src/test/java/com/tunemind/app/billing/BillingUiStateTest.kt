package com.tunemind.app.billing

import com.tunemind.app.BuildConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BillingUiStateTest {
    @Test
    fun unknownEntitlementKeepsPremiumClosed() {
        val state = BillingUiState(plans = emptyList())
        assertFalse(state.hasAiFeatureAccess)
        assertFalse(state.copy(premiumAiEnabled = true, paywallEnforced = false).hasAiFeatureAccess)
        assertFalse(state.hasConfirmedPaywall)
    }

    @Test
    fun releasedPremiumRequiresAnActiveSubscription() {
        val state = BillingUiState(
            entitlementConfirmed = true,
            paywallEnforced = true,
            premiumAiEnabled = true,
            plans = emptyList()
        )
        assertFalse(state.hasAiFeatureAccess)
        assertEquals(BuildConfig.DEBUG, state.copy(paywallEnforced = false).hasAiFeatureAccess)
        val paid = state.copy(
            billingSource = "google_play",
            tier = TuneMindTier.PRO,
            hasProAccess = true,
            premiumAccessUntilMs = Long.MAX_VALUE
        )
        assertTrue(paid.hasAiFeatureAccess)
        assertFalse(paid.copy(billingSource = "none").hasAiFeatureAccess)
        assertFalse(paid.copy(entitlementConfirmed = false).hasAiFeatureAccess)
        assertFalse(paid.copy(hasProAccess = false).hasAiFeatureAccess)
        assertFalse(paid.copy(premiumAccessUntilMs = 1L).hasAiFeatureAccess)
        assertFalse(paid.copy(premiumAiEnabled = false).hasAiFeatureAccess)
    }
}
