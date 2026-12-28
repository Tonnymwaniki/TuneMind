package com.tunemind.app.domain.wrap

import android.content.Context
import com.tunemind.app.domain.network.BackendEndpointManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

data class PublishedPublicWrapResult(
    val slug: String,
    val publicUrl: String,
    val revokeToken: String,
    val expiresAtIso: String?,
)

/**
 * Local-first public Wrap publisher & privacy-preserving growth analytics client.
 *
 * Only sends explicitly user-previewed, redacted Wrap cards when the user opts into a public link.
 * Never transmits raw listening logs, emails, user IDs, device IDs, or private listening history.
 */
object WrapPublicShareClient {

    suspend fun publishSanitizedWrap(
        context: Context,
        payload: WrapSnapshotPayload,
        selectedCards: List<WrapCard>,
        privacy: WrapSharePrivacyConfig,
        expiresInDays: Int = 30,
    ): Result<PublishedPublicWrapResult> = withContext(Dispatchers.IO) {
        runCatching {
            val baseUrl = BackendEndpointManager.getActiveHttpBaseUrl(context).trimEnd('/')
            val redacted = WrapPrivacyRedactor.redactCards(selectedCards, privacy)
            require(redacted.isNotEmpty()) { "At least one visible card is required to create a public link." }

            val body = JSONObject().apply {
                put("snapshotVersion", payload.templateVersion)
                put("periodType", payload.period.type.wireValue)
                put("periodLabel", payload.period.label)
                put("dateRangeLabel", payload.period.dateRangeLabel)
                if (privacy.showDisplayName && privacy.displayName.isNotBlank()) {
                    put("displayName", privacy.displayName.trim().take(36))
                }
                put("themeId", privacy.theme.name.lowercase())
                put("brandPhrase", privacy.brandPhrase.take(80))
                put("expiresInDays", expiresInDays.coerceIn(1, 365))
                put("cards", JSONArray().apply {
                    redacted.take(12).forEach { c ->
                        put(JSONObject().apply {
                            put("templateId", c.templateId)
                            put("category", c.category.wireValue)
                            put("visualType", c.visualType.wireValue)
                            put("eyebrow", c.eyebrow.take(60))
                            put("headline", c.headline.take(120))
                            put("heroValue", c.heroValue.take(40))
                            put("heroUnit", c.heroUnit.take(40))
                            put("narrative", c.narrative.take(280))
                            put("accentHex", c.accentHex)
                            put("items", JSONArray().apply {
                                c.items.take(5).forEach { it ->
                                    put(JSONObject().apply {
                                        put("label", it.label.take(80))
                                        put("sublabel", it.sublabel.take(80))
                                        put("value", it.value.take(40))
                                        put("numericValue", it.numericValue)
                                    })
                                }
                            })
                        })
                    }
                })
                if (payload.dna.sufficientEvidence) {
                    put("dna", payload.dna.toJson())
                }
            }

            val conn = (URL("$baseUrl/api/v1/wraps/public").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 10_000
                readTimeout = 12_000
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
            }
            try {
                OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(body.toString()) }
                val code = conn.responseCode
                val raw = (if (code in 200..299) conn.inputStream else conn.errorStream)
                    ?.bufferedReader()?.readText().orEmpty()
                if (code !in 200..299) {
                    throw IllegalStateException("Could not publish Wrap link (HTTP $code): ${raw.take(160)}")
                }
                val resp = JSONObject(raw)
                PublishedPublicWrapResult(
                    slug = resp.getString("slug"),
                    publicUrl = resp.getString("publicUrl"),
                    revokeToken = resp.getString("revokeToken"),
                    expiresAtIso = resp.optString("expiresAt").takeIf { it.isNotBlank() },
                )
            } finally {
                conn.disconnect()
            }
        }
    }

    suspend fun revokePublicWrap(
        context: Context,
        slug: String,
        revokeToken: String,
    ): Boolean = withContext(Dispatchers.IO) {
        runCatching {
            val baseUrl = BackendEndpointManager.getActiveHttpBaseUrl(context).trimEnd('/')
            val conn = (URL("$baseUrl/api/v1/wraps/public/$slug").openConnection() as HttpURLConnection).apply {
                requestMethod = "DELETE"
                connectTimeout = 8_000
                readTimeout = 10_000
                setRequestProperty("X-Wrap-Revoke-Token", revokeToken)
            }
            try {
                conn.responseCode in 200..299
            } finally {
                conn.disconnect()
            }
        }.getOrDefault(false)
    }

    /**
     * Sends an anonymized, aggregated Wrap lifecycle event (zero song titles, zero user PII).
     */
    suspend fun trackGrowthEvent(
        context: Context,
        eventType: String,
        periodType: WrapPeriodType? = null,
        cardCategory: WrapCardCategory? = null,
        shareSlug: String? = null,
        campaignId: String? = null,
    ) = withContext(Dispatchers.IO) {
        when (eventType) {
            "wrap_opened" -> com.tunemind.app.ProductAnalytics.track(context, com.tunemind.app.ProductAnalytics.Event.wrap_viewed)
            "sharesheet_opened" -> com.tunemind.app.ProductAnalytics.track(context, com.tunemind.app.ProductAnalytics.Event.wrap_share_sheet)
            "public_wrap_published" -> com.tunemind.app.ProductAnalytics.track(context, com.tunemind.app.ProductAnalytics.Event.wrap_shared)
        }
        runCatching {
            val baseUrl = BackendEndpointManager.getActiveHttpBaseUrl(context).trimEnd('/')
            val body = JSONObject().apply {
                put("eventType", eventType)
                if (periodType != null) put("periodType", periodType.wireValue)
                if (cardCategory != null) put("cardCategory", cardCategory.wireValue)
                if (!shareSlug.isNullOrBlank()) put("shareSlug", shareSlug.take(64))
                if (!campaignId.isNullOrBlank()) put("campaignId", campaignId.take(64))
            }
            val conn = (URL("$baseUrl/api/v1/analytics/wrap-events").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 4_000
                readTimeout = 4_000
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
            }
            try {
                OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(body.toString()) }
                conn.responseCode
            } finally {
                conn.disconnect()
            }
        }
    }
}
