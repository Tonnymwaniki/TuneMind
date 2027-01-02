package com.tunemind.app.billing

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class PlayPricesTest {
    @Test fun stopsAfterRecovery() = runBlocking {
        var calls = 0
        refreshPlayPrices({ calls++ }, { calls == 2 })
        assertEquals(2, calls)
    }

    @Test fun permanentFailureHasBoundedRetries() = runBlocking {
        var calls = 0
        refreshPlayPrices({ calls++ }, { false })
        assertEquals(3, calls)
    }

    @Test fun partialCatalogDoesNotBlockSecondPlanOrChangeMembership() {
        val plans = defaultFallbackPlans().map { it.copy(isPlayProductReady = true) }
        val active = BillingUiState(isPlayBillingReady = true, plans = plans,
            billingSource = "google_play", entitlementConfirmed = true,
            hasProAccess = true, tier = TuneMindTier.PRO, premiumAccessUntilMs = Long.MAX_VALUE)
        assertTrue(active.hasAllPrices)
        val partial = active.copy(plans = listOf(plans.first(), defaultFallbackPlans().last()))
        assertFalse(partial.hasAllPrices)
        assertTrue(partial.plans.first().isPlayProductReady)
        val offline = active.disconnectedFromPlay()
        assertFalse(offline.isPlayBillingReady)
        assertTrue(offline.plans.none { it.isPlayProductReady })
        assertTrue(offline.hasPaidAccess)
        assertFalse(offline.playPurchasesEnabled)
    }
}
