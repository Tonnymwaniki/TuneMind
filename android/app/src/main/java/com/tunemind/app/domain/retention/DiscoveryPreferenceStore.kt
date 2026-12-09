package com.tunemind.app.domain.retention

import android.content.Context
import com.tunemind.app.data.auth.TuneMindAuthSessionManager
import com.tunemind.app.data.local.TuneMindDatabase
import com.tunemind.app.domain.model.TrackIdentityResolver
import com.tunemind.app.domain.recommendation.AiRecommendationEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.UUID

enum class DiscoveryMode(val wireValue: String, val label: String, val tagline: String) {
    FAMILIAR("familiar", "Familiar", "Closer to your proven favourites & core genres"),
    BALANCED("balanced", "Balanced", "Steady mix of familiar energy and fresh picks"),
    EXPLORE("explore", "Explore", "Higher diversity, new artists, and deeper cuts");

    companion object {
        fun fromWire(value: String?): DiscoveryMode =
            entries.firstOrNull { it.wireValue.equals(value, ignoreCase = true) } ?: BALANCED
    }
}

enum class ExplicitFeedbackType(val wireValue: String, val label: String) {
    LIKE("LIKE", "Like"),
    NOT_INTERESTED("NOT_INTERESTED", "Not interested"),
    MORE_LIKE_THIS("MORE_LIKE_THIS", "More like this"),
    LESS_LIKE_THIS("LESS_LIKE_THIS", "Less like this"),
    ALREADY_KNOW("ALREADY_KNOW", "Already know"),
    SAVE_FOR_LATER("SAVE_FOR_LATER", "Save for later");
}

/**
 * Interactive Discovery preference & explicit feedback store (100% free, zero LLM cost).
 *
 * Persists user discovery mode + structured explicit feedback in Room (`discovery_feedback`)
 * and deterministically re-ranks recommendations so mode & feedback immediately change ranking.
 */
object DiscoveryPreferenceStore {
    private const val PREFS = "tunemind_discovery_preferences"
    private const val KEY_MODE = "discovery_mode"

    private val _modeFlow = MutableStateFlow(DiscoveryMode.BALANCED)
    val modeFlow: StateFlow<DiscoveryMode> = _modeFlow.asStateFlow()

    fun getMode(context: Context): DiscoveryMode {
        val raw = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_MODE, DiscoveryMode.BALANCED.wireValue)
        val parsed = DiscoveryMode.fromWire(raw)
        if (_modeFlow.value != parsed) _modeFlow.value = parsed
        return parsed
    }

    fun setMode(context: Context, mode: DiscoveryMode) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_MODE, mode.wireValue)
            .apply()
        _modeFlow.value = mode
    }

    suspend fun recordExplicitFeedback(
        context: Context,
        title: String,
        artist: String,
        feedbackType: ExplicitFeedbackType,
        modelVersion: String = "for-you-v1",
    ) = withContext(Dispatchers.IO) {
        val uid = runCatching { TuneMindAuthSessionManager.getInstance(context).sessionFlow.value.userId }
            .getOrNull()?.takeIf { it.isNotBlank() } ?: "local_device_user"
        val recId = TrackIdentityResolver.resolveCanonicalRecordingId(title = title, artist = artist)
        val mode = getMode(context)
        TuneMindDatabase.getInstance(context).retentionDao().recordDiscoveryFeedback(
            DiscoveryFeedbackEntity(
                feedbackId = UUID.randomUUID().toString(),
                userId = uid,
                recordingId = recId,
                title = title,
                artist = artist,
                feedbackType = feedbackType.wireValue,
                discoveryMode = mode.wireValue,
                modelVersion = modelVersion,
                createdAtMs = System.currentTimeMillis(),
            )
        )
        RetentionAnalyticsClient.track(context, "recommendation_feedback", "for_you", feedbackType.wireValue)
    }

    /**
     * Deterministic mathematical reranker combining DiscoveryMode + explicit user feedback.
     * Operates offline with zero LLM inference.
     */
    fun rerankRecommendations(
        items: List<AiRecommendationEntity>,
        mode: DiscoveryMode,
        feedbackHistory: List<DiscoveryFeedbackEntity>,
    ): List<AiRecommendationEntity> {
        if (items.isEmpty()) return emptyList()

        val negativeTrackIds = HashSet<String>()
        val negativeArtists = HashSet<String>()
        val boostedArtists = HashSet<String>()
        val knownTrackIds = HashSet<String>()

        for (fb in feedbackHistory) {
            val aKey = fb.artist.trim().lowercase(Locale.ROOT)
            when (fb.feedbackType) {
                ExplicitFeedbackType.NOT_INTERESTED.wireValue -> {
                    negativeTrackIds.add(fb.recordingId)
                    if (aKey.isNotBlank()) negativeArtists.add(aKey)
                }
                ExplicitFeedbackType.LESS_LIKE_THIS.wireValue -> {
                    negativeTrackIds.add(fb.recordingId)
                    if (aKey.isNotBlank()) negativeArtists.add(aKey)
                }
                ExplicitFeedbackType.ALREADY_KNOW.wireValue -> knownTrackIds.add(fb.recordingId)
                ExplicitFeedbackType.LIKE.wireValue,
                ExplicitFeedbackType.MORE_LIKE_THIS.wireValue -> {
                    if (aKey.isNotBlank()) boostedArtists.add(aKey)
                }
            }
        }

        val seenArtistCounts = HashMap<String, Int>()
        return items
            .filterNot { rec ->
                val recId = TrackIdentityResolver.resolveCanonicalRecordingId(title = rec.title, artist = rec.artist)
                recId in negativeTrackIds
            }
            .map { rec ->
                val recId = TrackIdentityResolver.resolveCanonicalRecordingId(title = rec.title, artist = rec.artist)
                val aKey = rec.artist.trim().lowercase(Locale.ROOT)
                val base = rec.matchScorePercent.toDouble()
                val isWild = rec.isWildcard || rec.subTier.equals("GLOBAL_WILDCARD", ignoreCase = true)

                var score = when (mode) {
                    DiscoveryMode.FAMILIAR -> base + (if (isWild) -25.0 else +12.0) + (if (rec.wasPlayed) 6.0 else 0.0)
                    DiscoveryMode.BALANCED -> base
                    DiscoveryMode.EXPLORE -> (100.0 - base * 0.25) + (if (isWild) +28.0 else 0.0) + (if (!rec.wasPlayed) 12.0 else -10.0)
                }

                if (aKey in boostedArtists) score += 18.0
                if (aKey in negativeArtists) score -= 22.0
                if (recId in knownTrackIds) {
                    score += if (mode == DiscoveryMode.EXPLORE) -24.0 else -8.0
                }

                // Encourage artist diversity in Explore mode
                val dupCount = seenArtistCounts[aKey] ?: 0
                if (mode == DiscoveryMode.EXPLORE && dupCount > 0) score -= dupCount * 10.0
                seenArtistCounts[aKey] = dupCount + 1

                rec to score
            }
            .sortedByDescending { it.second }
            .map { it.first }
    }
}
