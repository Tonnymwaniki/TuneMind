package com.tunemind.app.domain.links

import android.content.Context
import com.tunemind.app.data.local.TuneMindDatabase
import com.tunemind.app.domain.health.UniversalLinkCacheEntity
import com.tunemind.app.domain.model.TrackIdentityResolver
import com.tunemind.app.domain.network.BackendEndpointManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

data class UniversalProviderOption(
    val providerId: String,
    val providerName: String,
    val matchState: String,
    val url: String,
    val isDirectTrackLink: Boolean,
    val actionLabel: String,
)

data class UniversalMusicLinkResult(
    val slug: String,
    val recordingId: String,
    val publicUrl: String,
    val title: String,
    val artist: String,
    val album: String,
    val providers: List<UniversalProviderOption>,
    val fromOfflineCache: Boolean = false,
)

/**
 * Generates, caches, and formats TuneMind Universal Music Links (`/s/<slug>`).
 *
 * Offline behavior:
 * - Returns an existing cached universal link if previously generated.
 * - Never fabricates a dead `/s/<slug>` URL when offline; instead reports offline status
 *   so the UI can offer an existing verified provider link or retry later.
 */
object UniversalMusicLinkClient {

    fun formatShareMessage(title: String, artist: String, publicUrl: String): String =
        buildString {
            append("${title.trim()} — ${artist.trim()}\n\n")
            append("Listen on your favourite music platform.\n")
            append("Shared through TuneMind.\n\n")
            append(publicUrl.trim())
        }

    suspend fun resolveOrCreate(
        context: Context,
        title: String,
        artist: String,
        album: String = "",
        durationMs: Long = 0L,
        knownSpotifyUri: String? = null,
        knownYtmVideoId: String? = null,
        knownDeezerUrl: String? = null,
    ): Result<UniversalMusicLinkResult> = withContext(Dispatchers.IO) {
        val cleanTitle = title.trim()
        val cleanArtist = artist.trim().ifBlank { "Unknown Artist" }
        val recId = TrackIdentityResolver.resolveCanonicalRecordingId(title = cleanTitle, artist = cleanArtist)
        val db = TuneMindDatabase.getInstance(context)

        // Check local offline cache first
        val cached = runCatching { db.healthAndLinksDao().getCachedUniversalLink(recId) }.getOrNull()

        // Extract known Spotify base62 ID if present
        val spotifyTrackId = knownSpotifyUri?.trim()?.let { raw ->
            Regex("^spotify:track:([A-Za-z0-9]{22})$", RegexOption.IGNORE_CASE).find(raw)?.groupValues?.getOrNull(1)
        }

        val networkAttempt = runCatching {
            val baseUrl = BackendEndpointManager.getCustomBaseUrl(context)
                .ifBlank { BackendEndpointManager.PRIMARY_PRODUCTION_URL }
                .trimEnd('/')
            val payload = JSONObject().apply {
                put("recordingId", recId)
                put("title", cleanTitle)
                put("artist", cleanArtist)
                if (album.isNotBlank()) put("album", album.trim())
                if (durationMs > 0L) put("durationMs", durationMs)
                if (!spotifyTrackId.isNullOrBlank()) put("knownSpotifyTrackId", spotifyTrackId)
                if (!knownYtmVideoId.isNullOrBlank()) put("knownYtmVideoId", knownYtmVideoId)
                if (!knownDeezerUrl.isNullOrBlank()) put("knownDeezerUrl", knownDeezerUrl)
            }
            val conn = (URL("$baseUrl/api/v1/universal-links").openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 8_000
                readTimeout = 10_000
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
            }
            try {
                OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(payload.toString()) }
                val code = conn.responseCode
                val body = (if (code in 200..299) conn.inputStream else conn.errorStream)
                    ?.bufferedReader()?.readText().orEmpty()
                if (code !in 200..299) error("HTTP $code")
                val json = JSONObject(body)
                val providersArr = json.optJSONArray("providers") ?: JSONArray()
                val parsedProviders = parseProviders(providersArr)
                val res = UniversalMusicLinkResult(
                    slug = json.getString("slug"),
                    recordingId = json.optString("recordingId", recId),
                    publicUrl = json.getString("publicUrl"),
                    title = json.optString("title", cleanTitle),
                    artist = json.optString("artist", cleanArtist),
                    album = json.optString("album", album),
                    providers = parsedProviders,
                    fromOfflineCache = false,
                )
                runCatching {
                    db.healthAndLinksDao().upsertUniversalLink(
                        UniversalLinkCacheEntity(
                            recordingId = res.recordingId,
                            slug = res.slug,
                            publicUrl = res.publicUrl,
                            title = res.title,
                            artist = res.artist,
                            album = res.album,
                            providerLinksJson = providersArr.toString(),
                        )
                    )
                }
                res
            } finally {
                conn.disconnect()
            }
        }

        if (networkAttempt.isSuccess) return@withContext networkAttempt

        if (cached != null) {
            val cachedProviders = runCatching { parseProviders(JSONArray(cached.providerLinksJson)) }.getOrDefault(emptyList())
            return@withContext Result.success(
                UniversalMusicLinkResult(
                    slug = cached.slug,
                    recordingId = cached.recordingId,
                    publicUrl = cached.publicUrl,
                    title = cached.title,
                    artist = cached.artist,
                    album = cached.album,
                    providers = cachedProviders,
                    fromOfflineCache = true,
                )
            )
        }

        Result.failure(networkAttempt.exceptionOrNull() ?: IllegalStateException("Offline: could not create universal link"))
    }

    private fun parseProviders(arr: JSONArray): List<UniversalProviderOption> {
        val list = mutableListOf<UniversalProviderOption>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            list += UniversalProviderOption(
                providerId = o.optString("providerId"),
                providerName = o.optString("providerName"),
                matchState = o.optString("matchState", "SEARCH_ONLY"),
                url = o.optString("url"),
                isDirectTrackLink = o.optBoolean("isDirectTrackLink", false),
                actionLabel = o.optString("actionLabel", o.optString("providerName")),
            )
        }
        return list
    }
}
