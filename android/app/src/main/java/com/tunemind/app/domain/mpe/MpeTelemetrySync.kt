package com.tunemind.app.domain.mpe

import android.content.Context
import android.util.Log
import com.tunemind.app.data.auth.TuneMindAuthSessionManager
import com.tunemind.app.domain.network.BackendEndpointManager
import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

/**
 * Lightweight background uploader that syncs phone-extracted MPE perception summaries
 * to Render (`POST /api/v1/discovery/mpe/ingest`), caching analyzed keys locally so
 * repeat plays consume zero network or CPU.
 */
object MpeTelemetrySync {
    private const val TAG = "MpeTelemetrySync"
    private const val PREFS_NAME = "tunemind_mpe_sync_prefs"
    private const val KEY_ANALYZED_KEYS = "analyzed_track_keys_v1"
    private const val MAX_LOCAL_KEYS = 500

    fun wasRecentlyAnalyzed(context: Context, canonicalTrackKey: String): Boolean {
        val clean = canonicalTrackKey.trim().lowercase()
        if (clean.isBlank()) return true
        return readAnalyzedSet(context).contains(clean)
    }

    private fun markAnalyzed(context: Context, canonicalTrackKey: String) {
        val clean = canonicalTrackKey.trim().lowercase()
        if (clean.isBlank()) return
        val existing = readAnalyzedSet(context).toMutableList()
        if (!existing.contains(clean)) {
            existing.add(clean)
        }
        val bounded = if (existing.size > MAX_LOCAL_KEYS) existing.takeLast(MAX_LOCAL_KEYS) else existing
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_ANALYZED_KEYS, JSONArray(bounded).toString())
            .apply()
    }

    private fun readAnalyzedSet(context: Context): Set<String> {
        return try {
            val raw = context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_ANALYZED_KEYS, null) ?: return emptySet()
            val arr = JSONArray(raw)
            buildSet(arr.length()) {
                for (i in 0 until arr.length()) {
                    val v = arr.optString(i).trim().lowercase()
                    if (v.isNotBlank()) add(v)
                }
            }
        } catch (_: Exception) {
            emptySet()
        }
    }

    fun uploadSummarySync(context: Context, summary: OnDeviceMpeSummary): Boolean {
        val baseUrl = BackendEndpointManager.getActiveHttpBaseUrl(context).trim().trimEnd('/')
        if (baseUrl.isBlank()) return false

        var conn: HttpURLConnection? = null
        return try {
            val url = URL("$baseUrl/api/v1/discovery/mpe/ingest")
            conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                setRequestProperty("Content-Type", "application/json; charset=utf-8")
                setRequestProperty("Accept", "application/json")
                val token = runCatching { TuneMindAuthSessionManager.getInstance(context).getAccessToken() }.getOrDefault("")
                if (token.isNotBlank()) {
                    setRequestProperty("Authorization", "Bearer $token")
                }
                connectTimeout = 6_000
                readTimeout = 8_000
                doOutput = true
            }

            val payload = JSONObject().apply {
                put("canonicalTrackKey", summary.canonicalTrackKey)
                summary.trackId?.let { put("trackId", it) }
                put("title", summary.title)
                put("artist", summary.artist)
                summary.durationMs?.let { put("durationMs", it) }
                put("sourceType", summary.sourceType)
                put("sourceScope", summary.sourceScope)
                put("engineVersion", "mpe-android-v1")
                summary.primaryBpm?.let { put("primaryBpm", it) }
                summary.primaryBpmConfidence?.let { put("primaryBpmConfidence", it) }
                summary.estimatedKey?.let { put("estimatedKey", it) }
                summary.estimatedScale?.let { put("estimatedScale", it) }
                summary.keyConfidence?.let { put("keyConfidence", it) }
                summary.vocalPresenceRatio?.let { put("vocalPresenceRatio", it) }
                summary.percussiveEnergyRatio?.let { put("percussiveEnergyRatio", it) }
                summary.timbralBrightness?.let { put("timbralBrightness", it) }
                summary.dynamicRangeDb?.let { put("dynamicRangeDb", it) }
                summary.meanRmsDb?.let { put("meanRmsDb", it) }
                summary.spectralCentroidHzMean?.let { put("spectralCentroidHzMean", it) }
                put("overallConfidence", summary.overallConfidence)
            }

            OutputStreamWriter(conn.outputStream, "UTF-8").use { writer ->
                writer.write(payload.toString())
                writer.flush()
            }

            val code = conn.responseCode
            if (code in 200..299) {
                markAnalyzed(context, summary.canonicalTrackKey)
                Log.i(TAG, "Uploaded MPE DNA for '${summary.title}' (BPM=${summary.primaryBpm}, Key=${summary.estimatedKey})")
                true
            } else {
                Log.d(TAG, "MPE ingest returned HTTP $code for '${summary.title}'")
                false
            }
        } catch (e: Exception) {
            Log.d(TAG, "MPE ingest deferred (${e.message})")
            false
        } finally {
            conn?.disconnect()
        }
    }
}
