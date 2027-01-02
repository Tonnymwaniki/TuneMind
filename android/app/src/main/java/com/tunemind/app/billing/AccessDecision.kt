package com.tunemind.app.billing

import org.json.JSONObject

/** Only an account-matched billing response can establish that an upgrade is needed. */
internal enum class AiEntry { ALLOW, CHECK, UPGRADE, UNAVAILABLE }

internal fun BillingUiState.aiEntry(account: String): AiEntry = when {
    account.isBlank() -> AiEntry.UNAVAILABLE
    entitlementOwner.isNotEmpty() && entitlementOwner != account -> AiEntry.CHECK
    aiOpenAccess -> AiEntry.ALLOW
    !entitlementConfirmed || entitlementOwner != account -> AiEntry.CHECK
    hasAiFeatureAccess -> AiEntry.ALLOW
    !premiumAiEnabled || !paywallEnforced -> AiEntry.UNAVAILABLE
    // Refresh a lapsed period before showing an upgrade. It may have renewed.
    isTrial || billingSource == "google_play" || reviewer != null -> AiEntry.CHECK
    else -> AiEntry.UPGRADE
}

/** AI responses may arrive late or omit billing fields. They may update usage, never membership. */
internal fun BillingUiState.withUsageFrom(json: JSONObject, account: String): BillingUiState {
    if (!entitlementConfirmed || account.isBlank() || account != entitlementOwner ||
        json.optString("userId") != account || json.optString("billingSource") != billingSource ||
        json.optString("tier") != tier.name || json.optBoolean("isTrial") != isTrial ||
        (isTrial && json.optLong("trialEndsAtMs") != trialEndsAtMs) ||
        (hasPaidAccess && json.optLong("currentPeriodEndMs") != premiumAccessUntilMs) ||
        reviewer?.id != json.optJSONObject("reviewerGrant")?.optString("id")) return this
    val wallet = json.optJSONObject("boostWallet")
    return copy(
        dailyAgentUsed = json.optInt("dailyAgentUsed", dailyAgentUsed),
        dailyAgentRemaining = json.optInt("dailyAgentRemaining", dailyAgentRemaining),
        weeklyAgentUsed = json.optInt("weeklyAgentUsed", weeklyAgentUsed),
        monthlyAgentUsed = json.optInt("monthlyAgentUsed", monthlyAgentUsed),
        dailyVoiceMinutesUsed = json.optInt("dailyVoiceMinutesUsed", dailyVoiceMinutesUsed),
        dailyVoiceSecondsUsed = json.optInt("dailyVoiceSecondsUsed", dailyVoiceSecondsUsed),
        weeklyVoiceMinutesUsed = json.optInt("weeklyVoiceMinutesUsed", weeklyVoiceMinutesUsed),
        weeklyVoiceSecondsUsed = json.optInt("weeklyVoiceSecondsUsed", weeklyVoiceSecondsUsed),
        monthlyVoiceMinutesUsed = json.optInt("monthlyVoiceMinutesUsed", monthlyVoiceMinutesUsed),
        monthlyVoiceSecondsUsed = json.optInt("monthlyVoiceSecondsUsed", monthlyVoiceSecondsUsed),
        monthlyDeepResearchUsed = json.optInt("monthlyDeepResearchUsed", monthlyDeepResearchUsed),
        dailyForYouRefreshesUsed = json.optInt("dailyForYouRefreshesUsed", dailyForYouRefreshesUsed),
        monthlyForYouUsed = json.optInt("monthlyForYouUsed", monthlyForYouUsed),
        boostVoiceMinutesRemaining = wallet?.optInt("voiceMinutesRemaining", boostVoiceMinutesRemaining) ?: boostVoiceMinutesRemaining,
        boostResearchRemaining = wallet?.optInt("researchRemaining", boostResearchRemaining) ?: boostResearchRemaining,
        boostDeepResearchRemaining = wallet?.optInt("deepResearchRemaining", boostDeepResearchRemaining) ?: boostDeepResearchRemaining,
        boostForYouRemaining = wallet?.optInt("forYouRemaining", boostForYouRemaining) ?: boostForYouRemaining
    )
}

internal fun BillingUiState.forAccountReload(account: String, cached: BillingUiState): BillingUiState =
    if (account.isNotBlank() && entitlementOwner == account && entitlementConfirmed) this else cached

internal fun JSONObject.isBillingSnapshotFor(account: String): Boolean {
    if (account.isBlank() || optString("userId") != account ||
        opt("premiumAiEnabled") !is Boolean || opt("paywallEnforced") !is Boolean) return false
    return when (optString("billingSource")) {
        "google_play" -> optString("verificationMode") == "google_play_v2_verified" &&
            optString("tier") in setOf("PRO", "ULTRA") && optLong("currentPeriodEndMs") > 0
        "discovery_trial" -> optString("verificationMode") == "discovery_trial_verified" &&
            optBoolean("isTrial") && optLong("trialEndsAtMs") > 0
        "none" -> optString("tier") == "FREE" && !optBoolean("isTrial")
        else -> false
    }
}
