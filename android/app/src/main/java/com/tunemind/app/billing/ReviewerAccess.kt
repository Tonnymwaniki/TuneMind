package com.tunemind.app.billing

import org.json.JSONObject

// An ephemeral UI hint. Only the authenticated billing GET may establish this state.
// The server authorizes every premium request and owns both expiry and quota.
@ConsistentCopyVisibility
data class ReviewerAccess internal constructor(
    val owner: String, val id: String, val expiresAtMs: Long, val refreshByMs: Long
) {
    fun activeFor(account: String, now: Long = System.currentTimeMillis()) =
        owner == account && now < expiresAtMs && now < refreshByMs

    companion object {
        private val uuid = Regex("(?i)[0-9a-f]{8}(-[0-9a-f]{4}){3}-[0-9a-f]{12}")
        internal fun verified(json: JSONObject, account: String, now: Long = System.currentTimeMillis()): ReviewerAccess? {
            val grant = json.optJSONObject("reviewerGrant") ?: return null
            val id = grant.optString("id")
            val start = grant.optLong("issuedAtMs", 0L)
            val end = grant.optLong("expiresAtMs", 0L)
            if (!uuid.matches(account) || !uuid.matches(id) || json.optString("userId") != account ||
                grant.optString("userId") != account || grant.optString("source") != "reviewer_grant" ||
                grant.optString("tier") != "ULTRA" || json.optString("effectiveTier") != "ULTRA" ||
                json.opt("hasUltraAccess") != true || json.opt("hasProAccess") != true ||
                start <= 0 || start > now || end <= now || end - start != 604_800_000L) return null
            return ReviewerAccess(account, id, end, minOf(end, now + 90_000L))
        }
    }
}
