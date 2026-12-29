package com.tunemind.app.billing

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

class ReviewerAccessTest {
    private val owner = UUID.randomUUID().toString()
    private val other = UUID.randomUUID().toString()
    private val now = System.currentTimeMillis()
    private val expiry = now + 604_799_000L
    private fun snapshot() = JSONObject().put("userId", owner).put("effectiveTier", "ULTRA")
        .put("hasUltraAccess", true).put("hasProAccess", true)
        .put("reviewerGrant", JSONObject().put("id", UUID.randomUUID().toString())
            .put("source", "reviewer_grant").put("tier", "ULTRA").put("userId",owner)
            .put("issuedAtMs", now - 1000).put("expiresAtMs",expiry))

    @Test fun reviewExpiresAndNeverConfersPaidStatus() {
        val reviewer = ReviewerAccess.verified(snapshot(),owner,now)!!
        val state = BillingUiState(entitlementConfirmed = true, entitlementOwner = owner,
            premiumAiEnabled = true, reviewer = reviewer)
        assertTrue(state.hasAiFeatureAccess)
        assertFalse(state.hasPaidAccess)
        assertFalse(state.autoRenewing)
        assertNull(state.activePlanId)
        assertFalse(state.copy(premiumAiEnabled = false).hasAiFeatureAccess)
        assertFalse(state.copy(entitlementOwner = other).hasAiFeatureAccess)
        assertFalse(state.copy(reviewer = null).hasAiFeatureAccess)
        assertFalse(reviewer.activeFor(owner,now + 90_000))
        assertTrue(ReviewerAccess.verified(snapshot(),owner,expiry-1)!!.activeFor(owner,expiry-1))
        assertNull(ReviewerAccess.verified(snapshot(),owner,expiry))
    }

    @Test fun wrongOwnerMissingOrInflatedGrantCannotUnlock() {
        assertNull(ReviewerAccess.verified(snapshot(),other,now))
        assertNull(ReviewerAccess.verified(snapshot().put("userId",other),other,now))
        assertNull(ReviewerAccess.verified(snapshot().put("reviewerGrant",JSONObject.NULL),owner,now))
        for ((field,value) in listOf("source" to "google_play","tier" to "PRO",
            "userId" to other,"expiresAtMs" to expiry+1)) {
            val json = snapshot()
            json.getJSONObject("reviewerGrant").put(field,value)
            assertNull(ReviewerAccess.verified(json,owner,now))
        }
    }

    @Test fun revokedOverlayKeepsProSubscription() {
        val state = BillingUiState(entitlementConfirmed = true, entitlementOwner = owner,
            premiumAiEnabled = true, reviewer = ReviewerAccess.verified(snapshot(),owner,now),
            tier = TuneMindTier.PRO, billingSource = "google_play", autoRenewing = true,
            activePlanId = "tunemind_pro", hasProAccess = true, premiumAccessUntilMs = expiry)
        assertTrue(state.hasReviewerAccess)
        val restored = state.copy(reviewer = null)
        assertTrue(restored.hasPaidAccess)
        assertTrue(restored.hasAiFeatureAccess)
        assertTrue(restored.autoRenewing)
        assertEquals("tunemind_pro",restored.activePlanId)
    }
}
