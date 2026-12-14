package com.tunemind.app.domain.memory

import android.content.Context
import com.tunemind.app.data.auth.TuneMindAuthSessionManager
import com.tunemind.app.data.local.TuneMindDatabase
import com.tunemind.app.domain.model.IdentityStatus
import com.tunemind.app.domain.model.RecordingVersion
import com.tunemind.app.domain.model.TrackIdentityResolver
import com.tunemind.app.domain.network.BackendEndpointManager
import com.tunemind.app.ui.TrackVaultUiStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class PlatformPlaySummary(
    val platform: String,
    val displayName: String,
    val playCount: Int,
    val listenedMs: Long,
    val lastPlayedAtMs: Long?
)

data class PlatformLinkSummary(
    val platformIdentityId: String,
    val platform: String,
    val displayName: String,
    val externalTrackId: String?,
    val matchingMethod: String,
    val matchingConfidence: Double,
    val verificationStatus: String,
    val firstObservedAtMs: Long?,
    val lastObservedAtMs: Long?
)

data class SongTimelineItem(
    val id: String,
    val kind: String, // "PLAY_OBSERVATION" | "VAULT_TRANSITION"
    val occurredAtMs: Long,
    val platformDisplayName: String?,
    val listenedMs: Long?,
    val title: String,
    val detail: String
)

data class SongMpePerceptionSummary(
    val primaryBpm: Double?,
    val estimatedKey: String?,
    val estimatedScale: String?,
    val vocalPresenceRatio: Double?,
    val percussiveEnergyRatio: Double?,
    val overallConfidence: Double?
)

data class SongVaultSummary(
    val currentState: String, // "FRESH" | "RESTING" | "ACTIVE_ROTATION" | "UNOBSERVED"
    val freshnessScore: Int?,
    val recoveryProgressPercent: Int?,
    val enteredStateAtMs: Long?,
    val cooldownRemainingLabel: String?,
    val reason: String?,
    val isInVault: Boolean
)

data class SongRecommendationContext(
    val genre: String,
    val matchScorePercent: Int?,
    val reason: String,
    val outcomeStatus: String,
    val dropDate: String
)

/**
 * Genuine, zero-fabrication Song Memory Profile assembled offline-first from Room
 * (`cross_app_track_library`, `cross_app_play_log`, `recording_identities`, `recording_platform_identities`,
 * `vault_song_states`, `vault_state_transitions`, `ai_recommendation_crate`) and enriched
 * from `GET /api/v1/songs/:recordingId` when network is available.
 */
data class UniversalSongMemoryProfile(
    val recordingId: String,
    val trackId: String,
    val title: String,
    val artist: String,
    val album: String?,
    val albumArtUrl: String?,
    val spotifyUri: String?,
    val recordingVersion: RecordingVersion,
    val identityConfidence: Double,
    val identityStatus: IdentityStatus,
    val observedPlayCount: Int,
    val totalListenedMs: Long,
    val firstObservedAtMs: Long?,
    val lastPlayedAtMs: Long?,
    val observedDaysCount: Int,
    val lastPlayedPlatform: String?,
    val mostOftenPlayedPlatform: String?,
    val perPlatformCounts: List<PlatformPlaySummary>,
    val platformLinks: List<PlatformLinkSummary>,
    val timeline: List<SongTimelineItem>,
    val vaultSummary: SongVaultSummary,
    val mpeSummary: SongMpePerceptionSummary?,
    val recommendationContext: SongRecommendationContext?,
    val dataNotices: List<String>
)

object SongMemoryProfileRepository {

    private val client = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .build()

    suspend fun loadProfile(
        context: Context,
        title: String,
        artist: String,
        album: String? = null,
        recordingIdHint: String? = null,
        trackIdHint: String? = null,
        spotifyUriHint: String? = null,
        sourcePackageHint: String? = null,
        albumArtUrlHint: String? = null,
        fallbackPlayCount: Int = 0,
        vaultStatusHint: TrackVaultUiStatus? = null,
        recommendationHint: SongRecommendationContext? = null
    ): UniversalSongMemoryProfile = withContext(Dispatchers.IO) {
        val appCtx = context.applicationContext
        val identity = TrackIdentityResolver.resolveCanonicalIdentity(
            trackId = trackIdHint,
            spotifyUri = spotifyUriHint,
            title = title,
            artist = artist,
            recordingId = recordingIdHint,
            album = album
        )

        val db = TuneMindDatabase.getInstance(appCtx)
        val crossDao = db.crossAppLibraryDao()
        val vaultDao = db.dopamineVaultDao()

        val normKey = identity.versionAwareKey.let {
            if (identity.recordingVersion == RecordingVersion.STUDIO || identity.recordingVersion == RecordingVersion.UNKNOWN) {
                identity.normalizedMatchKey
            } else {
                it
            }
        }

        val roomTrack = crossDao.getTrackByRecordingId(identity.recordingId)
            ?: crossDao.getTrackByKey(identity.normalizedMatchKey)
            ?: crossDao.getTrackByKey(normKey)

        val roomLogs = crossDao.getPlayLogsForRecording(
            canonicalTrackKey = roomTrack?.canonicalTrackKey ?: identity.normalizedMatchKey,
            recordingId = identity.recordingId,
            limit = 120
        )

        val storedRec = crossDao.getRecordingIdentity(identity.recordingId)
        val storedPlats = crossDao.getPlatformIdentitiesForRecording(identity.recordingId)

        val authMgr = TuneMindAuthSessionManager.getInstance(appCtx)
        val authSession = authMgr.sessionFlow.value
        val userId = authSession.userId.ifBlank { "tunemind-dev" }

        val roomVaultState = vaultDao.getStateByRecording(userId, identity.recordingId)
            ?: if (identity.trackId.isNotBlank()) vaultDao.getStateByRecording(userId, identity.trackId) else null
        val roomTransitions = vaultDao.getTransitionsForRecording(userId, identity.recordingId).ifEmpty {
            if (identity.trackId.isNotBlank()) vaultDao.getTransitionsForRecording(userId, identity.trackId) else emptyList()
        }

        // Aggregate per-platform observed counts accurately from Room play logs
        val nonSkippedLogs = roomLogs.filter { !it.wasSkipped }
        val byPlat = linkedMapOf<String, MutableList<com.tunemind.app.data.local.CrossAppPlayLogEntity>>()
        val dayKeys = hashSetOf<String>()
        val dayFmt = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)

        for (log in nonSkippedLogs) {
            dayKeys.add(dayFmt.format(java.util.Date(log.playedAtMs)))
            val plat = TrackIdentityResolver.normalizePlatform(log.sourcePackage)
            if (plat != "unknown") {
                byPlat.getOrPut(plat) { mutableListOf() }.add(log)
            }
        }

        val perPlatform = byPlat.entries.mapNotNull { (plat, logs) ->
            val label = TrackIdentityResolver.getReliablePlatformDisplayName(plat) ?: return@mapNotNull null
            PlatformPlaySummary(
                platform = plat,
                displayName = label,
                playCount = logs.size,
                listenedMs = logs.sumOf { it.listenedMs },
                lastPlayedAtMs = logs.maxOfOrNull { it.playedAtMs }
            )
        }.sortedWith(compareByDescending<PlatformPlaySummary> { it.playCount }.thenByDescending { it.listenedMs })

        val latestLogPlatform = nonSkippedLogs.maxByOrNull { it.playedAtMs }
            ?.let { TrackIdentityResolver.getReliablePlatformDisplayName(it.sourcePackage) }
        val fallbackReliablePlat = TrackIdentityResolver.getReliablePlatformDisplayName(
            roomTrack?.primarySourcePackage ?: sourcePackageHint
        )

        val localPlayCount = if (roomLogs.isNotEmpty()) {
            nonSkippedLogs.size
        } else {
            maxOf(roomTrack?.playCount ?: 0, fallbackPlayCount)
        }
        val lastPlayedPlatform = latestLogPlatform
            ?: if ((roomTrack?.lastPlayedAtMs ?: 0L) > 0L || localPlayCount > 0) fallbackReliablePlat else null
        val mostOftenPlayedPlatform = perPlatform.firstOrNull()?.displayName
            ?: if (localPlayCount > 0) fallbackReliablePlat else null

        val timeline = mutableListOf<SongTimelineItem>()
        for (ev in roomLogs.take(40)) {
            val platLabel = TrackIdentityResolver.getReliablePlatformDisplayName(ev.sourcePackage)
            val sec = (ev.listenedMs / 1000L).toInt()
            timeline.add(
                SongTimelineItem(
                    id = "play_${ev.playLogId}",
                    kind = "PLAY_OBSERVATION",
                    occurredAtMs = ev.playedAtMs,
                    platformDisplayName = platLabel,
                    listenedMs = ev.listenedMs,
                    title = if (ev.wasSkipped) "Skipped play" else "Observed play",
                    detail = listOfNotNull(
                        platLabel ?: "Music player",
                        if (sec > 0) "${sec}s listened" else null
                    ).joinToString(" · ")
                )
            )
        }
        for (tr in roomTransitions.take(20)) {
            timeline.add(
                SongTimelineItem(
                    id = "tr_${tr.transitionId}",
                    kind = "VAULT_TRANSITION",
                    occurredAtMs = tr.transitionedAtMs,
                    platformDisplayName = null,
                    listenedMs = null,
                    title = if (tr.newState == "RESTING") "Moved to Resting" else "Graduated to Fresh",
                    detail = tr.triggeringEvidence
                )
            )
        }
        timeline.sortByDescending { it.occurredAtMs }

        val platformLinks = storedPlats.mapNotNull { p ->
            val label = TrackIdentityResolver.getReliablePlatformDisplayName(p.platform) ?: return@mapNotNull null
            PlatformLinkSummary(
                platformIdentityId = p.platformIdentityId,
                platform = p.platform,
                displayName = label,
                externalTrackId = p.externalTrackId,
                matchingMethod = p.matchingMethod,
                matchingConfidence = p.matchingConfidence,
                verificationStatus = p.verificationStatus,
                firstObservedAtMs = p.firstObservedAtMs,
                lastObservedAtMs = p.lastObservedAtMs
            )
        }.toMutableList()

        // Include reliable source packages / Spotify URI even if RecordingPlatformIdentityEntity hasn't been backfilled yet
        if (platformLinks.none { it.platform == "spotify" } && identity.spotifyUri != null) {
            platformLinks.add(
                PlatformLinkSummary(
                    platformIdentityId = "local_spotify_${identity.trackId}",
                    platform = "spotify",
                    displayName = "Spotify",
                    externalTrackId = TrackIdentityResolver.extractSpotifyBase62Id(identity.spotifyUri),
                    matchingMethod = "external_id",
                    matchingConfidence = 0.94,
                    verificationStatus = "verified",
                    firstObservedAtMs = roomTrack?.firstPlayedAtMs,
                    lastObservedAtMs = roomTrack?.lastPlayedAtMs
                )
            )
        }
        if (platformLinks.isEmpty() && fallbackReliablePlat != null) {
            val platSlug = TrackIdentityResolver.normalizePlatform(roomTrack?.primarySourcePackage ?: sourcePackageHint)
            platformLinks.add(
                PlatformLinkSummary(
                    platformIdentityId = "local_obs_$platSlug",
                    platform = platSlug,
                    displayName = fallbackReliablePlat,
                    externalTrackId = roomTrack?.ytmVideoId,
                    matchingMethod = "strict_metadata",
                    matchingConfidence = identity.identityConfidence,
                    verificationStatus = identity.identityStatus.wireValue,
                    firstObservedAtMs = roomTrack?.firstPlayedAtMs,
                    lastObservedAtMs = roomTrack?.lastPlayedAtMs
                )
            )
        }

        val effectiveVault = when {
            roomVaultState != null -> SongVaultSummary(
                currentState = roomVaultState.currentState,
                freshnessScore = roomVaultState.freshnessScore,
                recoveryProgressPercent = (roomVaultState.recoveryProgress * 100f).toInt().coerceIn(0, 100),
                enteredStateAtMs = roomVaultState.enteredCurrentStateAtMs,
                cooldownRemainingLabel = vaultStatusHint?.cooldownRemainingLabel,
                reason = roomVaultState.explanationSummary.takeIf { it.isNotBlank() },
                isInVault = roomVaultState.currentState == "RESTING"
            )
            vaultStatusHint != null -> SongVaultSummary(
                currentState = when {
                    vaultStatusHint.isInVault || vaultStatusHint.isCoolingDown -> "RESTING"
                    vaultStatusHint.isInFresh -> "FRESH"
                    localPlayCount > 0 -> "ACTIVE_ROTATION"
                    else -> "UNOBSERVED"
                },
                freshnessScore = vaultStatusHint.freshnessPercent,
                recoveryProgressPercent = if (vaultStatusHint.isInVault) vaultStatusHint.recoveryPercent else vaultStatusHint.freshnessPercent,
                enteredStateAtMs = null,
                cooldownRemainingLabel = vaultStatusHint.cooldownRemainingLabel,
                reason = vaultStatusHint.entryReason?.takeIf { it.isNotBlank() },
                isInVault = vaultStatusHint.isInVault || vaultStatusHint.isCoolingDown
            )
            else -> SongVaultSummary(
                currentState = if (localPlayCount > 0) "ACTIVE_ROTATION" else "UNOBSERVED",
                freshnessScore = null,
                recoveryProgressPercent = null,
                enteredStateAtMs = roomTrack?.firstPlayedAtMs,
                cooldownRemainingLabel = null,
                reason = null,
                isInVault = false
            )
        }

        val baseProfile = UniversalSongMemoryProfile(
            recordingId = identity.recordingId,
            trackId = roomTrack?.trackId ?: identity.trackId,
            title = storedRec?.canonicalTitle ?: roomTrack?.title ?: identity.canonicalTitle,
            artist = storedRec?.primaryArtistName ?: roomTrack?.artist ?: identity.primaryArtistName,
            album = storedRec?.albumName ?: roomTrack?.album?.takeIf { it.isNotBlank() } ?: album,
            albumArtUrl = albumArtUrlHint?.takeIf { it.isNotBlank() } ?: roomTrack?.albumArtUrl ?: storedRec?.artworkReference,
            spotifyUri = identity.spotifyUri ?: roomTrack?.trackId?.takeIf { it.startsWith("spotify:track:") },
            recordingVersion = identity.recordingVersion,
            identityConfidence = storedRec?.identityConfidence ?: identity.identityConfidence,
            identityStatus = identity.identityStatus,
            observedPlayCount = localPlayCount,
            totalListenedMs = roomTrack?.totalListenedMs ?: nonSkippedLogs.sumOf { it.listenedMs },
            firstObservedAtMs = roomTrack?.firstPlayedAtMs?.takeIf { it > 0L } ?: nonSkippedLogs.minOfOrNull { it.playedAtMs },
            lastPlayedAtMs = roomTrack?.lastPlayedAtMs?.takeIf { it > 0L } ?: nonSkippedLogs.maxOfOrNull { it.playedAtMs },
            observedDaysCount = dayKeys.size,
            lastPlayedPlatform = lastPlayedPlatform,
            mostOftenPlayedPlatform = mostOftenPlayedPlatform,
            perPlatformCounts = perPlatform,
            platformLinks = platformLinks,
            timeline = timeline,
            vaultSummary = effectiveVault,
            mpeSummary = null,
            recommendationContext = recommendationHint,
            dataNotices = buildList {
                if (localPlayCount == 0) add("No observed playback sessions recorded yet.")
                add("Musical Perception (MPE) summary unavailable locally.")
            }
        )

        // Attempt optional backend enrichment from GET /api/v1/songs/:recordingId
        val accessToken = authMgr.ensureFreshAccessToken().takeIf { it.isNotBlank() }
        fetchRemoteEnrichment(appCtx, baseProfile, accessToken, sourcePackageHint)
    }

    private fun fetchRemoteEnrichment(
        context: Context,
        local: UniversalSongMemoryProfile,
        accessToken: String?,
        sourcePackageHint: String?
    ): UniversalSongMemoryProfile {
        val baseUrl = BackendEndpointManager.getActiveHttpBaseUrl(context).trimEnd('/')
        if (baseUrl.isBlank()) return local

        return runCatching {
            val qs = buildString {
                append("?title=").append(URLEncoder.encode(local.title, "UTF-8"))
                append("&artist=").append(URLEncoder.encode(local.artist, "UTF-8"))
                if (!local.album.isNullOrBlank()) {
                    append("&album=").append(URLEncoder.encode(local.album, "UTF-8"))
                }
                if (!local.spotifyUri.isNullOrBlank()) {
                    append("&spotify_uri=").append(URLEncoder.encode(local.spotifyUri, "UTF-8"))
                }
                if (!sourcePackageHint.isNullOrBlank()) {
                    append("&source_package=").append(URLEncoder.encode(sourcePackageHint, "UTF-8"))
                }
            }
            val url = "$baseUrl/api/v1/songs/${URLEncoder.encode(local.recordingId, "UTF-8")}$qs"
            val reqBuilder = Request.Builder().url(url).get()
            if (!accessToken.isNullOrBlank()) {
                reqBuilder.addHeader("Authorization", "Bearer $accessToken")
            }
            client.newCall(reqBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful) return@use local
                val body = resp.body?.string().orEmpty()
                if (body.isBlank()) return@use local
                val root = JSONObject(body)
                val card = root.optJSONObject("card") ?: return@use local

                val mpeObj = card.optJSONObject("mpeSummary")
                val remoteMpe = if (mpeObj != null) {
                    SongMpePerceptionSummary(
                        primaryBpm = mpeObj.optDouble("primaryBpm").takeIf { !it.isNaN() && it > 0 },
                        estimatedKey = mpeObj.optString("estimatedKey", "").takeIf { it.isNotBlank() && it != "null" },
                        estimatedScale = mpeObj.optString("estimatedScale", "").takeIf { it.isNotBlank() && it != "null" },
                        vocalPresenceRatio = mpeObj.optDouble("vocalPresenceRatio").takeIf { !it.isNaN() },
                        percussiveEnergyRatio = mpeObj.optDouble("percussiveEnergyRatio").takeIf { !it.isNaN() },
                        overallConfidence = mpeObj.optDouble("overallConfidence").takeIf { !it.isNaN() }
                    )
                } else local.mpeSummary

                val playSummary = card.optJSONObject("playSummary")
                val remotePlayCount = playSummary?.optInt("observedPlayCount", 0) ?: 0
                val remoteLastPlat = card.optString("lastPlayedPlatform", "")
                    .takeIf { it.isNotBlank() && it != "null" }
                    ?.let { TrackIdentityResolver.getReliablePlatformDisplayName(it) }
                val remoteTopPlat = card.optString("mostOftenPlayedPlatform", "")
                    .takeIf { it.isNotBlank() && it != "null" }
                    ?.let { TrackIdentityResolver.getReliablePlatformDisplayName(it) }

                val noticesArr = root.optJSONArray("dataNotices")
                val remoteNotices = if (noticesArr != null) {
                    (0 until noticesArr.length()).mapNotNull { i -> noticesArr.optString(i, "").takeIf { it.isNotBlank() } }
                } else emptyList()

                local.copy(
                    album = local.album ?: card.optString("album", "").takeIf { it.isNotBlank() && it != "null" },
                    albumArtUrl = local.albumArtUrl ?: card.optString("artworkUrl", "").takeIf { it.isNotBlank() && it != "null" },
                    observedPlayCount = maxOf(local.observedPlayCount, remotePlayCount),
                    lastPlayedPlatform = local.lastPlayedPlatform ?: remoteLastPlat,
                    mostOftenPlayedPlatform = local.mostOftenPlayedPlatform ?: remoteTopPlat,
                    mpeSummary = remoteMpe,
                    dataNotices = if (remoteMpe != null) remoteNotices.filterNot { it.contains("MPE", true) } else local.dataNotices
                )
            }
        }.getOrElse { local }
    }
}
