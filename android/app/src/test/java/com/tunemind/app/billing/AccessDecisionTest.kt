package com.tunemind.app.billing

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class AccessDecisionTest {
    private val account = "listener"
    private val expires = System.currentTimeMillis() + 604_800_000L
    private val trial = BillingUiState(
        entitlementOwner = account, entitlementConfirmed = true, billingSource = "discovery_trial",
        hasProAccess = true, premiumAiEnabled = true, trialDaysRemaining = 7,
        isTrial = true, trialEndsAtMs = expires, premiumAccessUntilMs = expires
    )

    private fun usage() = JSONObject().put("userId", account).put("billingSource", "discovery_trial")
        .put("tier", "FREE").put("trialEndsAtMs", expires).put("isTrial", true)
        .put("dailyAgentUsed", 4)

    @Test fun trialIsNotPaidAndSurvivesReconnectAndSameAccountReload() {
        assertTrue(trial.hasActiveTrial)
        assertFalse(trial.hasPaidAccess)
        val restored = trial.disconnectedFromPlay().forAccountReload(account, BillingUiState())
        assertEquals(AiEntry.ALLOW, restored.aiEntry(account))
        assertFalse(restored.playPurchasesEnabled)
    }

    @Test fun cachedExpiredOrWrongAccountNeverGetsAccessOrAnEarlyPaywall() {
        val unverified = trial.copy(entitlementConfirmed = false)
        assertEquals(AiEntry.CHECK, unverified.aiEntry(account))
        assertFalse(unverified.hasAiFeatureAccess)
        assertEquals(AiEntry.CHECK, trial.aiEntry("other"))
        assertEquals(AiEntry.CHECK, trial.forAccountReload("other", BillingUiState()).aiEntry("other"))
        val expired = trial.copy(trialEndsAtMs = 1L)
        assertFalse(expired.hasAiFeatureAccess)
        assertEquals(AiEntry.CHECK, expired.aiEntry(account))
        val confirmedFree = BillingUiState(entitlementOwner = account, entitlementConfirmed = true, premiumAiEnabled = true)
        assertEquals(AiEntry.UPGRADE, confirmedFree.aiEntry(account))
        assertEquals(AiEntry.UNAVAILABLE, trial.copy(premiumAiEnabled = false).aiEntry(account))
    }

    @Test fun onlyTheMatchingPlanCanUpdateUsageAndItCannotChangeAccess() {
        val update = usage().put("premiumAiEnabled", false).put("hasProAccess", false)
        val state = trial.withUsageFrom(update, account)
        assertEquals(4, state.dailyAgentUsed)
        assertEquals(AiEntry.ALLOW, state.aiEntry(account))
        assertSame(trial, trial.withUsageFrom(usage().put("billingSource", "none"), account))
        assertSame(trial, trial.withUsageFrom(usage().put("trialEndsAtMs", expires - 1L), account))
        assertSame(trial, trial.withUsageFrom(usage(), "other"))
        assertSame(trial, trial.withUsageFrom(JSONObject().put("userId", account), account))
    }

    @Test fun onlyCompleteAccountMatchedServerSnapshotsCanEstablishMembership() {
        val result = usage().put("verificationMode", "discovery_trial_verified")
            .put("premiumAiEnabled", true).put("paywallEnforced", true)
        assertTrue(result.isBillingSnapshotFor(account))
        assertFalse(result.isBillingSnapshotFor("other"))
        assertFalse(result.put("verificationMode", "unknown").isBillingSnapshotFor(account))
        assertFalse(JSONObject().put("userId", account).isBillingSnapshotFor(account))
    }
}
