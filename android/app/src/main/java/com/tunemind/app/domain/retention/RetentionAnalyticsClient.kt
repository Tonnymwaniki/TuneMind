package com.tunemind.app.domain.retention

import android.content.Context
import com.tunemind.app.domain.network.BackendEndpointManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

/**
 * Privacy-preserving product retention analytics client.
 *
 * Tracks only anonymized engagement events (distinguishing active foreground engagement from
 * background observation) and NEVER transmits private song histories or user PII.
 */
object RetentionAnalyticsClient {
    suspend fun track(
        context: Context,
        eventType: String,
        surface: String? = null,
        metadataTag: String? = null,
    ) = withContext(Dispatchers.IO) {
        if (eventType == "recommendation_feedback") com.tunemind.app.ProductAnalytics.track(context, com.tunemind.app.ProductAnalytics.Event.recommendation_feedback)
        runCatching {
            val baseUrl = BackendEndpointManager.getActiveHttpBaseUrl(context).trimEnd('/')
            val body = JSONObject().apply {
                put("eventType", eventType)
                if (!surface.isNullOrBlank()) put("surface", surface.take(40))
                if (!metadataTag.isNullOrBlank()) put("metadataTag", metadataTag.take(64))
            }
            val conn = (URL("$baseUrl/api/v1/analytics/retention-events").openConnection() as HttpURLConnection).apply {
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
