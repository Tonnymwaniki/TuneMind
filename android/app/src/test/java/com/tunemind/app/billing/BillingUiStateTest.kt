package com.tunemind.app.billing

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BillingUiStateTest {
    @Test
    fun unknownEntitlementAllowsTheSignedInFeatureToAskTheServer() {
        val state = BillingUiState(plans = emptyList(), topUpPacks = emptyList())
        assertTrue(state.hasAiFeatureAccess)
        assertFalse(state.hasConfirmedPaywall)
    }

    @Test
    fun onlyAConfirmedPaywallAppliesTheSubscriptionGate() {
        val state = BillingUiState(
            entitlementConfirmed = true,
            paywallEnforced = true,
            plans = emptyList(),
            topUpPacks = emptyList()
        )
        assertFalse(state.hasAiFeatureAccess)
        assertTrue(state.copy(paywallEnforced = false).hasAiFeatureAccess)
        assertTrue(state.copy(
            tier = TuneMindTier.PRO,
            premiumAccessUntilMs = Long.MAX_VALUE
        ).hasAiFeatureAccess)
    }
}
