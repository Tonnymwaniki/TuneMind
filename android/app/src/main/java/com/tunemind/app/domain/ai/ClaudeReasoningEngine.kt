package com.tunemind.app.domain.ai

import android.content.Context
import android.util.Log
import com.tunemind.app.BuildConfig
import com.tunemind.app.data.auth.TuneMindAuthSessionManager
import com.tunemind.app.domain.execution.OsExecutionCommand
import com.tunemind.app.domain.execution.ReasoningResponse
import com.tunemind.app.domain.execution.TuneMindExecutionEngine
import com.tunemind.app.domain.model.TrackIdentityResolver
import com.tunemind.app.domain.model.TrackMemoryEntry
import com.tunemind.app.domain.network.BackendEndpointManager
import com.tunemind.app.domain.recommendation.AiRecommendationEntity
import com.tunemind.app.domain.recommendation.RecommendationCategory
import com.tunemind.app.domain.recommendation.RecommendedTrack
import com.tunemind.app.ui.NowPlayingObservation
import com.tunemind.app.ui.VaultTrack
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import java.util.UUID
import kotlin.math.roundToInt

data class ForYouLearningSummary(
    val intelligenceScorePercent: Int = 42,
    val evolutionStage: String = "STAGE_1_CALIBRATING",
    val evolutionLabel: String = "Stage 1 · Calibrating Your Taste",
    val learningIterations: Int = 0,
    val evaluatedOutcomes: Int = 0,
    val hitRatePercent: Int = 70,
    val risingGenres: List<String> = emptyList(),
    val coolingGenres: List<String> = emptyList(),
    val avgVolumePercent: Int = 62,
    val learnedTraits: List<String> = emptyList(),
    val narrative: String = "AI learns from every track you play, lock, preview, or pass and refreshes picks daily at 12:00 AM.",
    val isAiGenerated: Boolean = true,
    val modelUsed: String = "Claude Reasoning + Neural Bandit",
    val dropDateKey: String = "",
    val nextRefreshLocalLabel: String = "12:00 AM local time",
    val lastUpdatedMs: Long = System.currentTimeMillis()
) {
    fun toJsonString(): String {
        return JSONObject().apply {
            put("intelligenceScorePercent", intelligenceScorePercent)
            put("evolutionStage", evolutionStage)
            put("evolutionLabel", evolutionLabel)
            put("learningIterations", learningIterations)
            put("evaluatedOutcomes", evaluatedOutcomes)
            put("hitRatePercent", hitRatePercent)
            put("risingGenres", JSONArray(risingGenres))
            put("coolingGenres", JSONArray(coolingGenres))
            put("avgVolumePercent", avgVolumePercent)
            put("learnedTraits", JSONArray(learnedTraits))
            put("narrative", narrative)
            put("isAiGenerated", isAiGenerated)
            put("modelUsed", modelUsed)
            put("dropDateKey", dropDateKey)
            put("nextRefreshLocalLabel", nextRefreshLocalLabel)
            put("lastUpdatedMs", lastUpdatedMs)
        }.toString()
    }

    companion object {
        fun fromJsonString(raw: String): ForYouLearningSummary? {
            return try {
                val obj = JSONObject(raw)
                val risingArr = obj.optJSONArray("risingGenres")
                val coolingArr = obj.optJSONArray("coolingGenres")
                val traitsArr = obj.optJSONArray("learnedTraits")
                ForYouLearningSummary(
                    intelligenceScorePercent = obj.optInt("intelligenceScorePercent", 42).coerceIn(10, 99),
                    evolutionStage = obj.optString("evolutionStage", "STAGE_1_CALIBRATING"),
                    evolutionLabel = obj.optString("evolutionLabel", "Stage 1 · Calibrating Your Taste"),
                    learningIterations = obj.optInt("learningIterations", 0),
                    evaluatedOutcomes = obj.optInt("evaluatedOutcomes", 0),
                    hitRatePercent = obj.optInt("hitRatePercent", 70).coerceIn(0, 100),
                    risingGenres = List(risingArr?.length() ?: 0) { idx -> risingArr!!.optString(idx) }.filter { it.isNotBlank() },
                    coolingGenres = List(coolingArr?.length() ?: 0) { idx -> coolingArr!!.optString(idx) }.filter { it.isNotBlank() },
                    avgVolumePercent = obj.optInt("avgVolumePercent", 62).coerceIn(5, 100),
                    learnedTraits = List(traitsArr?.length() ?: 0) { idx -> traitsArr!!.optString(idx) }.filter { it.isNotBlank() },
                    narrative = obj.optString("narrative", ""),
                    isAiGenerated = obj.optBoolean("isAiGenerated", true),
                    modelUsed = obj.optString("modelUsed", "Claude Reasoning + Neural Bandit"),
                    dropDateKey = obj.optString("dropDateKey", ""),
                    nextRefreshLocalLabel = obj.optString("nextRefreshLocalLabel", "12:00 AM local time"),
                    lastUpdatedMs = obj.optLong("lastUpdatedMs", System.currentTimeMillis())
                )
            } catch (_: Exception) {
                null
            }
        }
    }
}

object MidnightDropSchedule {
    fun getCycleKey(calendar: Calendar = Calendar.getInstance()): String {
        val day = java.time.Instant.ofEpochMilli(calendar.timeInMillis)
            .atZone(calendar.timeZone.toZoneId()).toLocalDate()
        return "$day@12AM"
    }

    fun millisUntilNextMidnight(calendar: Calendar = Calendar.getInstance()): Long {
        val zone = calendar.timeZone.toZoneId()
        val now = java.time.Instant.ofEpochMilli(calendar.timeInMillis)
        val midnight = now.atZone(zone).toLocalDate().plusDays(1).atStartOfDay(zone).toInstant()
        return java.time.Duration.between(now, midnight).toMillis()
    }
}


/**
 * Cognitive Reasoning Engine powered exclusively by the TuneMind Backend
 * (Anthropic Claude via paid server-side `ANTHROPIC_API_KEY`), with local
 * neuro-acoustic heuristic fallbacks when offline.
 */
object ClaudeReasoningEngine {

    private const val PREFS_REPORT = "tunemind_telemetry_reasoning_prefs"
    private const val KEY_LATEST_REPORT = "latest_reasoning_report_json"
    private const val PREFS_FOR_YOU = "tunemind_foryou_prefs"
    private const val KEY_LEARNING_SUMMARY = "latest_foryou_learning_summary_json"

    fun getApiKey(@Suppress("UNUSED_PARAMETER") context: Context): String = ""

    fun saveApiKey(@Suppress("UNUSED_PARAMETER") context: Context, @Suppress("UNUSED_PARAMETER") key: String) {
        // AI credentials live strictly on the backend (paid ANTHROPIC_API_KEY).
    }

    fun isConfigured(@Suppress("UNUSED_PARAMETER") context: Context): Boolean {
        return BuildConfig.TUNEMIND_BASE_URL.trim().isNotBlank() ||
            BackendEndpointManager.PRIMARY_PRODUCTION_URL.isNotBlank()
    }

    private fun resolveActiveBackendUrl(context: Context): String {
        val preferred = BackendEndpointManager.getActiveHttpBaseUrl(context).trim().trimEnd('/')
        if (preferred.isNotBlank()) return preferred
        return BuildConfig.TUNEMIND_BASE_URL.trim().trimEnd('/')
    }

    fun saveLearningSummary(context: Context, summary: ForYouLearningSummary) {
        try {
            com.tunemind.app.data.auth.TuneMindAccountStorage.getUserPrefs(context, PREFS_FOR_YOU)
                .edit()
                .putString(KEY_LEARNING_SUMMARY, summary.toJsonString())
                .apply()
        } catch (_: Exception) {}
    }

    fun getSavedLearningSummary(context: Context): ForYouLearningSummary {
        return try {
            val raw = com.tunemind.app.data.auth.TuneMindAccountStorage.getUserPrefs(context, PREFS_FOR_YOU)
                .getString(KEY_LEARNING_SUMMARY, null)
            if (!raw.isNullOrBlank()) {
                ForYouLearningSummary.fromJsonString(raw) ?: ForYouLearningSummary(dropDateKey = MidnightDropSchedule.getCycleKey())
            } else {
                ForYouLearningSummary(dropDateKey = MidnightDropSchedule.getCycleKey())
            }
        } catch (_: Exception) {
            ForYouLearningSummary(dropDateKey = MidnightDropSchedule.getCycleKey())
        }
    }

    /**
     * Checks whether the paid Claude reasoning backend is online and configured.
     */
    suspend fun testConnection(
        context: Context,
        @Suppress("UNUSED_PARAMETER") candidateKey: String? = null
    ): Result<String> = withContext(Dispatchers.IO) {
        try {
            val baseUrl = resolveActiveBackendUrl(context)
            if (baseUrl.isBlank()) {
                return@withContext Result.failure(IllegalStateException("Backend URL is not configured."))
            }
            val url = URL("$baseUrl/api/v1/reasoning/status")
            val conn = url.openConnection() as HttpURLConnection
            conn.requestMethod = "GET"
            conn.setRequestProperty("Accept", "application/json")
            conn.connectTimeout = 10_000
            conn.readTimeout = 12_000

            val code = conn.responseCode
            if (code in 200..299) {
                val text = BufferedReader(InputStreamReader(conn.inputStream, "UTF-8")).use { it.readText() }
                val root = JSONObject(text)
                val claudeReady = root.optBoolean("isClaudeConfigured", false)
                if (claudeReady) {
                    Result.success("TuneMind Claude Reasoning Engine Online.")
                } else {
                    Result.failure(IllegalStateException("Backend reachable, but paid ANTHROPIC_API_KEY is missing on server."))
                }
            } else {
                Result.failure(IllegalStateException("Backend status check failed (HTTP $code)."))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Proxies raw telemetry payload to the TuneMind backend powered by paid Claude (`ANTHROPIC_API_KEY`).
     */
    suspend fun callBackendAnalyze(payload: JSONObject): Result<JSONObject> = withContext(Dispatchers.IO) {
        try {
            val baseUrl = BuildConfig.TUNEMIND_BASE_URL.trim().trimEnd('/')
                .ifBlank { BackendEndpointManager.PRIMARY_PRODUCTION_URL }
            val url = URL("$baseUrl/api/v1/reasoning/analyze")
            val conn = url.openConnection() as HttpURLConnection
            conn.requestMethod = "POST"
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            conn.setRequestProperty("Accept", "application/json")
            conn.connectTimeout = 12_000
            conn.readTimeout = 22_000
            conn.doOutput = true

            OutputStreamWriter(conn.outputStream, "UTF-8").use { writer ->
                writer.write(payload.toString())
                writer.flush()
            }

            val code = conn.responseCode
            if (code in 200..299) {
                val text = BufferedReader(InputStreamReader(conn.inputStream, "UTF-8")).use { it.readText() }
                Result.success(JSONObject(text))
            } else {
                val err = conn.errorStream?.let { BufferedReader(InputStreamReader(it, "UTF-8")).use { r -> r.readText() } } ?: "HTTP $code"
                Result.failure(IllegalStateException("Backend Claude reasoning error ($code): $err"))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Sends telemetry context to POST /api/v1/reasoning/evaluate-satiety (Claude), parses the
     * ReasoningResponse, and dispatches OS media commands and voice agent TTS via TuneMindExecutionEngine.
     */
    suspend fun evaluateSatietyAndExecute(
        context: Context,
        telemetryContext: JSONObject
    ): Result<ReasoningResponse> = withContext(Dispatchers.IO) {
        try {
            val baseUrl = resolveActiveBackendUrl(context)
            if (baseUrl.isBlank()) {
                return@withContext Result.failure(IllegalStateException("No backend URL configured"))
            }
            val url = URL("$baseUrl/api/v1/reasoning/evaluate-satiety")
            val conn = url.openConnection() as HttpURLConnection
            conn.requestMethod = "POST"
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            conn.setRequestProperty("Accept", "application/json")
            conn.connectTimeout = 12_000
            conn.readTimeout = 22_000
            conn.doOutput = true

            OutputStreamWriter(conn.outputStream, "UTF-8").use { writer ->
                writer.write(telemetryContext.toString())
                writer.flush()
            }

            val code = conn.responseCode
            if (code in 200..299) {
                val text = BufferedReader(InputStreamReader(conn.inputStream, "UTF-8")).use { it.readText() }
                val rootJson = JSONObject(text)

                val cmdJson = rootJson.optJSONObject("os_execution_command")
                val rawCmdUri = cmdJson?.optString("spotify_uri", "")?.takeIf { it.isNotBlank() }
                val rawCmdTitle = cmdJson?.optString("track_title", "")?.takeIf { it.isNotBlank() }
                val rawCmdArtist = cmdJson?.optString("track_artist", "")?.takeIf { it.isNotBlank() }
                val rawCmdTrackId = cmdJson?.optString("track_id", "")?.takeIf { it.isNotBlank() }
                    ?: cmdJson?.optString("trackId", "")?.takeIf { it.isNotBlank() }
                val cmdIdentity = if (!rawCmdTitle.isNullOrBlank() || !rawCmdTrackId.isNullOrBlank() || !rawCmdUri.isNullOrBlank()) {
                    TrackIdentityResolver.resolveCanonicalIdentity(
                        trackId = rawCmdTrackId,
                        spotifyUri = rawCmdUri,
                        title = rawCmdTitle,
                        artist = rawCmdArtist
                    )
                } else null
                val osCommand = OsExecutionCommand(
                    intent = cmdJson?.optString("intent", "NONE") ?: "NONE",
                    target_player = cmdJson?.optString("target_player", "unknown_player") ?: "unknown_player",
                    search_query = cmdJson?.optString("search_query", "") ?: "",
                    suggested_bpm_target = if (cmdJson?.has("suggested_bpm_target") == true) cmdJson.optInt("suggested_bpm_target") else null,
                    track_title = rawCmdTitle,
                    track_artist = rawCmdArtist,
                    track_id = cmdIdentity?.trackId,
                    spotify_uri = cmdIdentity?.spotifyUri
                )

                val tagsArray = rootJson.optJSONArray("database_tags")
                val tagsList = mutableListOf<String>()
                if (tagsArray != null) {
                    for (i in 0 until tagsArray.length()) {
                        tagsList.add(tagsArray.getString(i))
                    }
                }

                val response = ReasoningResponse(
                    calculated_satiety_percentage = rootJson.optInt("calculated_satiety_percentage", 30),
                    flow_state_analysis = rootJson.optString("flow_state_analysis", "Cognitive flow optimal."),
                    voice_agent_tts = rootJson.optString("voice_agent_tts", ""),
                    os_execution_command = osCommand,
                    database_tags = tagsList
                )

                val executionEngine = TuneMindExecutionEngine(context)
                executionEngine.executeBackendCommand(response)

                Result.success(response)
            } else {
                val err = conn.errorStream?.let { BufferedReader(InputStreamReader(it, "UTF-8")).use { r -> r.readText() } } ?: "HTTP $code"
                Result.failure(IllegalStateException("Backend evaluate-satiety error ($code): $err"))
            }
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    /**
     * Real-time cognitive analysis of user's active listening session via backend Claude.
     */
    suspend fun analyzeActiveSession(
        @Suppress("UNUSED_PARAMETER") context: Context,
        recentTracks: List<TrackMemoryEntry>,
        nowPlaying: NowPlayingObservation?,
        vaultTracks: List<VaultTrack>,
        timeSlot: String
    ): Result<String> {
        val payload = JSONObject().apply {
            put("timeSlot", timeSlot)
            put("eventCount", recentTracks.sumOf { it.distinctAppearanceCount })
            put("topSourceApp", nowPlaying?.sourcePackage ?: "Music App")
            if (nowPlaying != null && !nowPlaying.title.isNullOrBlank()) {
                put("nowPlaying", JSONObject().apply {
                    put("title", nowPlaying.title)
                    put("artist", nowPlaying.artist ?: "")
                    put("isPlaying", nowPlaying.isPlaying)
                    put("sourcePackage", nowPlaying.sourcePackage ?: "")
                })
            }
            val tracksArray = JSONArray()
            recentTracks.take(6).forEach { t ->
                val identity = TrackIdentityResolver.resolveCanonicalIdentity(
                    trackId = t.trackId.ifBlank { null },
                    spotifyUri = t.providerTrackId,
                    title = t.title,
                    artist = t.artist
                )
                tracksArray.put(JSONObject().apply {
                    put("trackId", identity.trackId)
                    identity.spotifyUri?.let { put("spotifyUri", it) }
                    put("title", t.title)
                    put("artist", t.artist)
                    put("plays", t.distinctAppearanceCount.coerceAtLeast(0))
                    put("satiety", minOf(95, (t.distinctAppearanceCount.coerceAtLeast(0) * 22)))
                })
            }
            put("recentTracks", tracksArray)
            val vaultArray = JSONArray()
            vaultTracks.forEach { v ->
                vaultArray.put(JSONObject().apply {
                    put("title", v.title)
                    put("artist", v.artist)
                    put("cooldownDaysRemaining", v.cooldownDaysRemaining.toInt())
                })
            }
            put("vaultTracks", vaultArray)
        }

        val backendResult = callBackendAnalyze(payload)
        backendResult.getOrNull()?.let { res ->
            val narrative = res.optString("flowNarrative", res.optString("flowStateDescription", ""))
            if (narrative.isNotBlank()) {
                return Result.success(narrative)
            }
        }

        return Result.failure(IllegalStateException("Claude backend reasoning unavailable right now."))
    }

    /**
     * Synthesizes AI-reasoned music recommendations grounded in real user data via backend Claude.
     */
    suspend fun generateReasonedRecommendations(
        context: Context,
        recentTracks: List<TrackMemoryEntry>,
        vaultTracks: List<VaultTrack>,
        preferredProviderId: String
    ): List<RecommendedTrack>? {
        val crate = generateChronoCrateRecommendations(
            context = context,
            recentTracks = recentTracks,
            vaultTracks = vaultTracks,
            timeSlotKey = "session",
            timeSlotLabel = "Active Session",
            satietyPercent = 35,
            preferredProviderId = preferredProviderId
        )
        return crate.take(4).map { rec ->
            val cat = when (rec.category.uppercase()) {
                "PALATE_CLEANSER" -> RecommendationCategory.PALATE_CLEANSER
                "CHRONO_RESTORE" -> RecommendationCategory.COOLDOWN_RESTORED
                "DOPAMINE_FLOW" -> RecommendationCategory.FAMILIAR_RECEPTIVE
                else -> RecommendationCategory.EXPLORATION_DISCOVERY
            }
            RecommendedTrack(
                id = rec.id,
                title = rec.title,
                artist = rec.artist,
                album = rec.album,
                reason = rec.reason,
                confidence = rec.confidence,
                category = cat,
                suggestedProviderId = preferredProviderId,
                observationCountBasis = 0,
                trackId = rec.resolvedCanonicalTrackId(),
                spotifyUri = rec.spotifyUri
            )
        }.takeIf { it.isNotEmpty() }
    }

    /**
     * Generates a neuro-acoustic Song Profile Dossier via backend Claude.
     */
    suspend fun generateSongProfileDossier(
        @Suppress("UNUSED_PARAMETER") context: Context,
        title: String,
        artist: String,
        playCount: Int,
        satietyPercent: Int
    ): Result<String> = withContext(Dispatchers.IO) {
        val satiety = satietyPercent.coerceIn(0, 100)
        val safePlayCount = playCount.coerceAtLeast(0)
        val canonicalId = TrackIdentityResolver.buildDeterministicTrackId(title, artist)
        val payload = JSONObject().apply {
            put("timeSlot", "Track Profile")
            put("eventCount", safePlayCount)
            put("topSourceApp", "Music App")
            put("nowPlaying", JSONObject().apply {
                put("trackId", canonicalId)
                put("title", title)
                put("artist", artist)
                put("isPlaying", safePlayCount > 0)
            })
            put(
                "recentTracks",
                JSONArray().put(
                    JSONObject().apply {
                        put("trackId", canonicalId)
                        put("title", title)
                        put("artist", artist)
                        put("plays", safePlayCount)
                        put("satiety", satiety)
                    }
                )
            )
        }

        val backendResult = callBackendAnalyze(payload)
        backendResult.getOrNull()?.let { res ->
            val narrative = res.optString("flowNarrative", "").trim()
            val statusLabel = res.optString("statusLabel", "Optimal Cognitive Flow").trim()
            val recs = res.optJSONArray("recommendations")
            val firstAction = if (recs != null && recs.length() > 0) {
                recs.optJSONObject(0)?.optString("action", "")?.trim().orEmpty()
            } else ""
            val firstRationale = if (recs != null && recs.length() > 0) {
                recs.optJSONObject(0)?.optString("rationale", "")?.trim().orEmpty()
            } else ""

            if (narrative.isNotBlank()) {
                val dossier = buildString {
                    appendLine("1. ACOUSTIC DNA: '$title' by $artist is operating in $statusLabel ($satiety% satiety across $playCount observed play(s)).")
                    appendLine("2. RECEPTOR DYNAMICS: $narrative")
                    val guidance = if (firstAction.isNotBlank()) {
                        "$firstAction${if (firstRationale.isNotBlank()) " — $firstRationale" else ""}"
                    } else if (satiety >= 70) {
                        "High repetition detected — rotate to a fresh palette track soon to preserve dopamine sensitivity."
                    } else {
                        "Receptors remain fresh; ideal for active rotation or deep-focus playlists."
                    }
                    append("3. AGENT GUIDANCE: $guidance")
                }
                return@withContext Result.success(dossier)
            }
        }

        val fallbackDossier = buildString {
            appendLine("1. ACOUSTIC DNA: '$title' by $artist has $playCount verified play(s) with an estimated $satiety% repetition load.")
            appendLine(
                if (satiety >= 70) {
                    "2. RECEPTOR DYNAMICS: Elevated repetition indicates rising habituation in your auditory reward loop."
                } else {
                    "2. RECEPTOR DYNAMICS: Listening cadence stays balanced with low risk of burnout."
                }
            )
            append(
                if (satiety >= 70) {
                    "3. AGENT GUIDANCE: Rest this track briefly in Dopamine Vault or blend in an unplayed discovery song."
                } else {
                    "3. AGENT GUIDANCE: Great fit for focused or casual sessions while receptors stay sharp."
                }
            )
        }
        Result.success(fallbackDossier)
    }

    private fun parseLearningSummaryJson(
        root: JSONObject,
        dropDateKey: String
    ): ForYouLearningSummary? {
        val ls = root.optJSONObject("learningSummary") ?: return null
        val risingArr = ls.optJSONArray("risingGenres")
        val coolingArr = ls.optJSONArray("coolingGenres")
        val traitsArr = ls.optJSONArray("learnedTraits")
        return ForYouLearningSummary(
            intelligenceScorePercent = ls.optInt("intelligenceScorePercent", 45).coerceIn(10, 99),
            evolutionStage = ls.optString("evolutionStage", "STAGE_1_CALIBRATING"),
            evolutionLabel = ls.optString("evolutionLabel", "Stage 1 · Calibrating Your Taste"),
            learningIterations = ls.optInt("learningIterations", 0),
            evaluatedOutcomes = ls.optInt("evaluatedOutcomes", 0),
            hitRatePercent = ls.optInt("hitRatePercent", 70).coerceIn(0, 100),
            risingGenres = List(risingArr?.length() ?: 0) { idx -> risingArr!!.optString(idx) }.filter { it.isNotBlank() },
            coolingGenres = List(coolingArr?.length() ?: 0) { idx -> coolingArr!!.optString(idx) }.filter { it.isNotBlank() },
            avgVolumePercent = ls.optInt("avgVolumePercent", 62).coerceIn(5, 100),
            learnedTraits = List(traitsArr?.length() ?: 0) { idx -> traitsArr!!.optString(idx) }.filter { it.isNotBlank() },
            narrative = ls.optString("narrative", ""),
            isAiGenerated = root.optBoolean("isAiGenerated", true),
            modelUsed = root.optString("modelUsed", "Claude Reasoning + Neural Bandit"),
            dropDateKey = root.optString("dropDate", dropDateKey).ifBlank { dropDateKey },
            nextRefreshLocalLabel = root.optString("nextRefreshLocalLabel", "12:00 AM local time"),
            lastUpdatedMs = System.currentTimeMillis()
        )
    }

    private const val PREFS_PERM_REC_HISTORY = "tunemind_for_you_perm_history_v1"
    private const val KEY_PERM_REC_KEYS_JSON = "perm_rec_keys_json"

    fun normalizeTitleExclusionKey(rawTitle: String): String {
        return rawTitle.trim().lowercase()
            .replace(Regex("\\s*\\([^)]*\\)"), "")
            .replace(Regex("\\s*\\[[^\\]]*\\]"), "")
            .replace(Regex("\\s+-\\s+(remaster(ed)?|radio edit|single version|live|deluxe|acoustic|explicit|clean).*$"), "")
            .replace(Regex("[^a-z0-9]+"), " ")
            .trim()
    }

    fun getPermanentExcludedKeys(context: Context): List<String> {
        return try {
            val prefs = com.tunemind.app.data.auth.TuneMindAccountStorage.getUserPrefs(context, PREFS_PERM_REC_HISTORY)
            val raw = prefs.getString(KEY_PERM_REC_KEYS_JSON, null) ?: return emptyList()
            val arr = JSONArray(raw)
            buildList(arr.length()) {
                for (i in 0 until arr.length()) {
                    val s = arr.optString(i).trim()
                    if (s.isNotBlank()) add(s)
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun recordPermanentExcludedRecommendations(context: Context, items: List<AiRecommendationEntity>) {
        if (items.isEmpty()) return
        try {
            val prefs = com.tunemind.app.data.auth.TuneMindAccountStorage.getUserPrefs(context, PREFS_PERM_REC_HISTORY)
            val existing = LinkedHashSet<String>(getPermanentExcludedKeys(context))
            items.forEach { rec ->
                val normKey = TrackIdentityResolver.buildNormalizedMatchKey(rec.title, rec.artist)
                if (normKey.isNotBlank()) existing.add(normKey)
                val cleanT = normalizeTitleExclusionKey(rec.title)
                if (cleanT.isNotBlank()) existing.add(cleanT)
                TrackIdentityResolver.normalizeSpotifyUri(rec.spotifyUri)?.let { existing.add(it.lowercase()) }
            }
            val bounded = if (existing.size > 3000) existing.toList().takeLast(3000) else existing.toList()
            prefs.edit().putString(KEY_PERM_REC_KEYS_JSON, JSONArray(bounded).toString()).apply()
        } catch (_: Exception) {}
    }

    /**
     * Generates the 12:00 AM Self-Learning AI Daily Drop (`POST /api/v1/discovery/daily-drop`):
     * - Auto-rotates strictly on the user's local 12:00 AM cycle key.
     * - Delivers 2 unheard songs per active genre + 1 Wildcard Deck (3 songs from uncharted genres).
     * - Feeds back previous drop outcomes, volume ratio, & cross-app listening so the bandit + Claude evolve daily.
     */
    suspend fun generateChronoCrateRecommendations(
        context: Context,
        recentTracks: List<TrackMemoryEntry>,
        vaultTracks: List<VaultTrack>,
        timeSlotKey: String,
        timeSlotLabel: String,
        satietyPercent: Int,
        preferredProviderId: String,
        userTasteAnchors: List<String> = emptyList(),
        nowPlayingArtist: String? = null,
        excludeTitles: List<String> = emptyList(),
        excludeKeys: List<String> = emptyList(),
        excludedSpotifyUris: List<String> = emptyList(),
        excludedTrackIds: List<String> = emptyList(),
        spotifyAccessToken: String? = null,
        playedSignals: List<String> = emptyList(),
        dismissedSignals: List<String> = emptyList(),
        userId: String = "",
        userEmail: String = "",
        avgVolumeRatio: Float? = null,
        yesterdayOutcomes: List<AiRecommendationEntity> = emptyList(),
        forceRefresh: Boolean = false,
        genreDistribution: Map<String, Int> = emptyMap(),
        artistGenres: Map<String, String> = emptyMap(),
        cleanPlayEvents: List<com.tunemind.app.domain.memory.UnifiedPlayEvent> = emptyList(),
        onLearningSummaryUpdated: ((ForYouLearningSummary) -> Unit)? = null,
        onBillingRestriction: ((code: String, message: String) -> Unit)? = null,
        onSyncError: ((String) -> Unit)? = null
    ): List<AiRecommendationEntity> = withContext(Dispatchers.IO) {
        if (!com.tunemind.app.billing.TuneMindBillingManager.getInstance(context).state.value.hasAiFeatureAccess) {
            return@withContext emptyList()
        }
        val auth = TuneMindAuthSessionManager.getInstance(context)
        val session = auth.sessionFlow.value
        val accountStorage = com.tunemind.app.data.auth.TuneMindAccountStorage
        val partition = accountStorage.computePartitionKey(session.userId, session.email)
        val token = auth.getAccessToken()
        if ((userId.isNotBlank() && userId != session.userId) ||
            accountStorage.resolveActivePartitionKey(context) != partition ||
            auth.sessionFlow.value.userId != session.userId) {
            return@withContext emptyList()
        }
        val observedArtists = (recentTracks.mapNotNull { it.artist } + listOfNotNull(nowPlayingArtist))
            .filter { it.isNotBlank() }
            .distinct()
        val allArtists = observedArtists
        val artistsSummary = allArtists.take(8).joinToString(", ").ifEmpty { "Bongo Flava, Gikuyu / Mugithi, Gospel, Afrobeats" }
        val calendar = Calendar.getInstance()
        val midnightCycleKey = MidnightDropSchedule.getCycleKey(calendar)
        val timezoneId = calendar.timeZone.id ?: TimeZone.getDefault().id
        val localHour = calendar.get(Calendar.HOUR_OF_DAY)
        val permanentHistoryKeys = getPermanentExcludedKeys(context)
        val mergedExcludeKeys = (excludeKeys + permanentHistoryKeys).distinct()
        val mergedExcludeTitles = excludeTitles.distinct()

        val payload = JSONObject().apply {
            if (userId.isNotBlank()) put("userId", userId)
            if (userEmail.isNotBlank()) put("userEmail", userEmail)
            put("dropDate", midnightCycleKey)
            put("forceRefresh", forceRefresh)
            put("timezone", timezoneId)
            put("localHour", localHour)
            put("timeSlot", timeSlotLabel)
            put("satietyLevel", satietyPercent)
            put("preferredProvider", preferredProviderId)
            if (avgVolumeRatio != null && avgVolumeRatio > 0f) {
                put("avgVolumeRatio", avgVolumeRatio.toDouble().coerceIn(0.05, 1.0))
            }

            if (genreDistribution.isNotEmpty()) {
                val distObj = JSONObject()
                genreDistribution.forEach { (g, cnt) ->
                    if (g.isNotBlank() && cnt > 0) distObj.put(g, cnt)
                }
                put("genreDistribution", distObj)
            }
            if (artistGenres.isNotEmpty()) {
                val agObj = JSONObject()
                artistGenres.entries.take(80).forEach { (art, g) ->
                    if (art.isNotBlank() && g.isNotBlank()) agObj.put(art, g)
                }
                put("artistGenres", agObj)
            }

            val artistsArray = JSONArray()
            allArtists.take(12).forEach { artistsArray.put(it) }
            put("topArtists", artistsArray)

            val anchorsArray = JSONArray()
            userTasteAnchors.forEach { anchorsArray.put(it) }
            put("userTasteAnchors", anchorsArray)
            put("favoriteGenres", JSONArray(com.tunemind.app.data.local.ProfileCustomizationStore.load(context, partition).favoriteGenres))

            val excludeArray = JSONArray()
            mergedExcludeTitles.take(1500).forEach { excludeArray.put(it) }
            put("excludeTitles", excludeArray)

            if (mergedExcludeKeys.isNotEmpty()) {
                val exKeyArray = JSONArray()
                mergedExcludeKeys.take(2000).forEach { exKeyArray.put(it) }
                put("excludeKeys", exKeyArray)
            }
            if (excludedSpotifyUris.isNotEmpty()) {
                val exUriArray = JSONArray()
                excludedSpotifyUris.distinct().take(1000).forEach { exUriArray.put(it) }
                put("excludedSpotifyUris", exUriArray)
            }
            if (excludedTrackIds.isNotEmpty()) {
                val exIdArray = JSONArray()
                excludedTrackIds.distinct().take(1000).forEach { exIdArray.put(it) }
                put("excludedTrackIds", exIdArray)
            }
            if (!spotifyAccessToken.isNullOrBlank()) {
                put("spotifyAccessToken", spotifyAccessToken)
            }

            val playedArray = JSONArray()
            playedSignals.take(15).forEach { playedArray.put(it) }
            put("playedFeedback", playedArray)

            val dismissedArray = JSONArray()
            dismissedSignals.take(15).forEach { dismissedArray.put(it) }
            put("dismissedFeedback", dismissedArray)

            val playEventByKey = cleanPlayEvents.associateBy {
                TrackIdentityResolver.buildNormalizedMatchKey(it.title, it.artist)
            }
            val tracksArray = JSONArray()
            recentTracks.take(250).forEach { t ->
                val identity = TrackIdentityResolver.resolveCanonicalIdentity(
                    trackId = t.trackId.ifBlank { null },
                    spotifyUri = t.providerTrackId,
                    title = t.title,
                    artist = t.artist
                )
                val safeCount = t.distinctAppearanceCount.coerceAtLeast(0)
                val evKey = TrackIdentityResolver.buildNormalizedMatchKey(t.title, t.artist)
                val matchedEv = playEventByKey[evKey]
                val primaryArtistKey = t.artist.orEmpty().trim().lowercase().split(Regex("[,&]|feat\\.?|ft\\.?", RegexOption.IGNORE_CASE)).firstOrNull()?.trim().orEmpty()
                val explicitGenre = artistGenres[primaryArtistKey] ?: artistGenres[t.artist.orEmpty().trim().lowercase()]
                val evSlot = if (matchedEv != null && matchedEv.playedAtMs > 0L) {
                    val cal = Calendar.getInstance().apply { timeInMillis = matchedEv.playedAtMs }
                    when (cal.get(Calendar.HOUR_OF_DAY)) {
                        in 6..11 -> "Morning"
                        in 12..16 -> "Midday"
                        in 17..21 -> "Evening"
                        else -> "Late Night"
                    }
                } else timeSlotLabel

                tracksArray.put(JSONObject().apply {
                    put("trackId", identity.trackId)
                    identity.spotifyUri?.let { put("spotifyUri", it) }
                    put("title", t.title)
                    put("artist", t.artist)
                    if (!explicitGenre.isNullOrBlank()) put("genre", explicitGenre)
                    put("playCount", safeCount)
                    put("plays", safeCount)
                    put("satiety", minOf(95, safeCount * 22))
                    put("sourceApp", t.sourcePackage ?: "Music App")
                    put("timeSlot", evSlot)
                    if (matchedEv != null) {
                        put("listenedMs", matchedEv.listenedMs)
                        put("durationMs", matchedEv.durationMs)
                        put("playedAtMs", matchedEv.playedAtMs)
                        if (matchedEv.durationMs > 0L) {
                            put("completionRatio", (matchedEv.listenedMs.toDouble() / matchedEv.durationMs.toDouble()).coerceIn(0.05, 1.0))
                        }
                    }
                    if (avgVolumeRatio != null && avgVolumeRatio > 0f) {
                        put("volumeRatio", avgVolumeRatio.toDouble().coerceIn(0.05, 1.0))
                    }
                })
            }
            put("recentTracks", tracksArray)
            val zone = calendar.timeZone.toZoneId()
            val yesterday = java.time.Instant.ofEpochMilli(calendar.timeInMillis)
                .atZone(zone).toLocalDate().minusDays(1)
            val from = yesterday.atStartOfDay(zone).toInstant().toEpochMilli()
            val end = yesterday.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            val yesterdayTracks = JSONArray()
            cleanPlayEvents.asSequence()
                .filter { !it.isNowPlaying && it.playedAtMs in from until end && it.listenedMs > 0 }
                .filter { it.artist.isNotBlank() }
                .groupBy { it.trackKey }
                .values.sortedByDescending { it.size }.take(150).forEach { plays ->
                    val sample = plays.first()
                    yesterdayTracks.put(JSONObject().apply {
                        put("title", sample.title)
                        put("artist", sample.artist)
                        put("playCount", plays.size)
                        put("playedAtMs", sample.playedAtMs)
                    })
                }
            put("yesterdayTracks", yesterdayTracks)

            val vaultArray = JSONArray()
            vaultTracks.forEach { v ->
                vaultArray.put(JSONObject().apply {
                    put("title", v.title)
                    put("artist", v.artist)
                    put("cooldownDaysRemaining", v.cooldownDaysRemaining.toInt())
                })
            }
            put("vaultTracks", vaultArray)

            val outcomesArray = JSONArray()
            yesterdayOutcomes.take(24).forEach { prev ->
                val inferredOutcome = when {
                    prev.isDismissed -> "DISMISSED"
                    prev.completedListenCount > 0 -> "COMPLETED"
                    prev.isSaved -> "SAVED"
                    prev.wasPlayed -> "PLAYED"
                    else -> "IGNORED"
                }
                outcomesArray.put(JSONObject().apply {
                    put("title", prev.title)
                    put("artist", prev.artist)
                    put("genre", prev.genreTag)
                    put("subTier", prev.subTier)
                    put("outcome", inferredOutcome)
                    put("listenedMs", prev.listenedDurationMs)
                    put("durationMs", prev.trackDurationMs)
                    if (prev.avgVolumeUsedRatio > 0f) {
                        put("volumeRatio", prev.avgVolumeUsedRatio.toDouble())
                    }
                    put("timeSlot", prev.timeSlotLabel)
                    put("dropDate", prev.dropDateKey)
                })
            }
            put("yesterdayOutcomes", outcomesArray)
            put("enableMpe", true)
            put("scheduleMpeBackground", true)
        }

        // Route via backend SelfLearningDiscoveryEngine (/api/v1/discovery/daily-drop)
        if (auth.sessionFlow.value.userId != session.userId || accountStorage.resolveActivePartitionKey(context) != partition) {
            return@withContext emptyList()
        }
        val backendUrl = resolveActiveBackendUrl(context)
        if (backendUrl.isNotBlank()) {
            try {
                val url = URL("$backendUrl/api/v1/discovery/daily-drop")
                val conn = url.openConnection() as HttpURLConnection
                conn.requestMethod = "POST"
                conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
                conn.setRequestProperty("Accept", "application/json")
                if (token.isNotBlank()) {
                    conn.setRequestProperty("Authorization", "Bearer $token")
                }
                conn.connectTimeout = 14_000
                conn.readTimeout = 45_000
                conn.doOutput = true

                OutputStreamWriter(conn.outputStream, "UTF-8").use { writer ->
                    writer.write(payload.toString())
                    writer.flush()
                }

                val statusCode = conn.responseCode
                Log.i("ClaudeReasoningEngine", "POST $backendUrl/api/v1/discovery/daily-drop -> HTTP $statusCode (forceRefresh=$forceRefresh)")
                if (statusCode == 402 || statusCode == 429) {
                    val errText = runCatching {
                        val stream = conn.errorStream ?: conn.inputStream
                        if (stream != null) BufferedReader(InputStreamReader(stream, "UTF-8")).use { it.readText() } else ""
                    }.getOrDefault("")
                    val errJson = runCatching { JSONObject(errText) }.getOrNull()
                    errJson?.optJSONObject("entitlement")?.let { entJson ->
                        com.tunemind.app.billing.TuneMindBillingManager.getInstance(context).applyEntitlementJson(entJson)
                    }
                    val code = errJson?.optString("code", if (statusCode == 402) "PRO_TRIAL_REQUIRED" else "QUOTA_REACHED")
                        ?: if (statusCode == 402) "PRO_TRIAL_REQUIRED" else "QUOTA_REACHED"
                    val msg = errJson?.optString(
                        "message",
                        "For You is available with TuneMind Pro."
                    ) ?: "For You is available with TuneMind Pro."
                    onBillingRestriction?.invoke(code, msg)
                    return@withContext emptyList()
                }

                if (statusCode !in 200..299) {
                    onSyncError?.invoke(when (statusCode) {
                        401 -> "Sign in again to sync your picks."
                        409 -> "A new day started. Sync again for today’s picks."
                        else -> "For You couldn’t sync. Try again shortly."
                    })
                    conn.disconnect()
                    return@withContext emptyList()
                }

                run {
                    val text = BufferedReader(InputStreamReader(conn.inputStream, "UTF-8")).use { it.readText() }
                    conn.disconnect()
                    val root = JSONObject(text)
                    val modelLabel = root.optString("modelUsed", "unknown").take(80)
                    Log.i("ClaudeReasoningEngine", "For You source=$modelLabel, cacheHit=${root.optBoolean("cacheHit")}")
                    root.optJSONObject("mpeExperiment")?.let { mpeExp ->
                        Log.i(
                            "ClaudeReasoningEngine",
                            "MPE telemetry: ver=${mpeExp.optString("engineVersion")}, histTtmr=${mpeExp.optInt("historyTracksWithTtmr")}, candTtmr=${mpeExp.optInt("candidatesWithTtmr")}/${mpeExp.optInt("candidatesEvaluated")}"
                        )
                    }
                    root.optJSONObject("entitlement")?.let { entJson ->
                        com.tunemind.app.billing.TuneMindBillingManager.getInstance(context).applyEntitlementJson(entJson)
                    }
                    val parsedSummary = parseLearningSummaryJson(root, midnightCycleKey)
                    if (parsedSummary != null) {
                        saveLearningSummary(context, parsedSummary)
                        onLearningSummaryUpdated?.invoke(parsedSummary)
                    }

                    val recsArray = root.optJSONArray("recommendations")
                    if (recsArray != null && recsArray.length() > 0) {
                        val list = mutableListOf<AiRecommendationEntity>()
                        val seenKeys = mutableSetOf<String>()
                        val nowMs = System.currentTimeMillis()
                        for (i in 0 until recsArray.length()) {
                            val item = recsArray.getJSONObject(i)
                            val title = item.optString("title", "").trim()
                            val artist = item.optString("artist", "").trim()
                            val normMatchKey = TrackIdentityResolver.buildNormalizedMatchKey(title, artist)
                            val key = normMatchKey.ifBlank { "${title.lowercase()}|${artist.lowercase()}" }
                            if (title.isBlank() || artist.isBlank() || seenKeys.contains(key)) continue

                            val recTrackIdRaw = item.optString("trackId", "").ifBlank { item.optString("track_id", "") }
                            val recSpotifyUriRaw = item.optString("spotifyUri", "").ifBlank { item.optString("spotify_uri", "") }
                            val recIdentity = TrackIdentityResolver.resolveCanonicalIdentity(
                                trackId = recTrackIdRaw.ifBlank { null },
                                spotifyUri = recSpotifyUriRaw.ifBlank { null },
                                title = title,
                                artist = artist
                            )
                            seenKeys.add(key)

                            val genreTag = item.optString("genre", "Discovery").trim().ifBlank { "Discovery" }
                            val subTier = item.optString("subTier", "GENRE_PICK").trim().ifBlank { "GENRE_PICK" }
                            if (subTier !in setOf("FAMILIAR", "BALANCED", "EXPLORE")) continue
                            val confidence = item.optDouble("confidence", 0.91).toFloat().coerceIn(0.65f, 0.99f)
                            val mlScoreRaw = item.optDouble("mpeExperimentalScore", item.optDouble("mlScore", confidence.toDouble()))
                            val matchPercent = (mlScoreRaw * 100.0).roundToInt().coerceIn(0, 100)
                            val previewUrl = item.optString("previewUrl", "").trim().takeIf { it.startsWith("http") }
                            val mpeObj = item.optJSONObject("mpePerception")
                            val mpeSummaryLabel = if (mpeObj != null) {
                                buildList {
                                    val bpm = mpeObj.optDouble("primaryBpm", Double.NaN)
                                    val bpmConf = mpeObj.optDouble("primaryBpmConfidence", 0.0)
                                    if (!bpm.isNaN() && bpm > 0.0 && bpmConf >= 0.45) {
                                        add("${bpm.roundToInt()} BPM")
                                    }
                                    val voc = mpeObj.optDouble("vocalPresenceRatio", Double.NaN)
                                    if (!voc.isNaN()) {
                                        when {
                                            voc >= 0.55 -> add("Vocal")
                                            voc <= 0.15 -> add("Instrumental")
                                        }
                                    }
                                    val keyName = mpeObj.optString("estimatedKey", "").trim()
                                    val scaleName = mpeObj.optString("estimatedScale", "").trim()
                                    val keyConf = mpeObj.optDouble("keyConfidence", 0.0)
                                    if (keyName.isNotBlank() && scaleName.isNotBlank() && keyConf >= 0.60) {
                                        add("$keyName $scaleName")
                                    }
                                }.take(3).joinToString(" · ")
                            } else ""
                            val telemetrySummary = if (mpeSummaryLabel.isNotBlank()) {
                                "MPE:$mpeSummaryLabel"
                            } else {
                                "Demonstrated Rotation: $artistsSummary"
                            }

                            list.add(
                                AiRecommendationEntity(
                                    id = AiRecommendationEntity.createDeterministicId(title, artist),
                                    title = title,
                                    artist = artist,
                                    album = item.optString("album", "").trim().takeIf { it.isNotBlank() },
                                    category = item.optString("category", "DOPAMINE_FLOW"),
                                    subTier = subTier,
                                    reason = item.optString("reason", "Predicted for your $timeSlotLabel mood."),
                                    confidence = confidence,
                                    timeSlotKey = timeSlotKey,
                                    timeSlotLabel = timeSlotLabel,
                                    recommendedAtMs = nowMs - i,
                                    suggestedProviderId = preferredProviderId,
                                    telemetryBasisSummary = telemetrySummary,
                                    genreTag = genreTag,
                                    dropDateKey = root.optString("dropDate", midnightCycleKey),
                                    matchScorePercent = matchPercent,
                                    spotifyUri = TrackIdentityResolver.normalizeSpotifyUri(recIdentity.spotifyUri),
                                    previewUrl = previewUrl,
                                    trackDurationMs = item.optLong("durationMs", 0L),
                                    trackId = recIdentity.trackId
                                )
                            )
                        }
                        if (list.isNotEmpty()) {
                            recordPermanentExcludedRecommendations(context, list)
                            return@withContext list
                        }
                    }
                }
                return@withContext emptyList()
            } catch (e: Exception) {
                Log.w("ClaudeReasoningEngine", "daily-drop network error: ${e.message}")
            }
        }

        onSyncError?.invoke("For You couldn’t sync. Try again shortly.")
        emptyList()
    }

    /**
     * Records real-time recommendation feedback (`PLAYED`, `COMPLETED`, `SAVED`, `SKIPPED`, `DISMISSED`)
     * to POST /api/v1/discovery/feedback so the Bayesian bandit + EMA taste weights evolve immediately.
     */
    suspend fun sendDiscoveryFeedback(
        context: Context,
        userId: String,
        item: AiRecommendationEntity,
        outcome: String,
        listenedMs: Long = 0L,
        durationMs: Long = item.trackDurationMs,
        volumeRatio: Float? = null,
        timeSlot: String = item.timeSlotLabel
    ): ForYouLearningSummary? = withContext(Dispatchers.IO) {
        val baseUrl = resolveActiveBackendUrl(context)
        if (baseUrl.isBlank()) return@withContext null
        try {
            val payload = JSONObject().apply {
                if (userId.isNotBlank()) put("userId", userId)
                put("title", item.title)
                put("artist", item.artist)
                put("genre", item.genreTag)
                put("subTier", item.subTier)
                put("outcome", outcome)
                put("listenedMs", listenedMs.coerceAtLeast(0L))
                put("durationMs", durationMs.coerceAtLeast(0L))
                if (volumeRatio != null && volumeRatio > 0f) {
                    put("volumeRatio", volumeRatio.toDouble().coerceIn(0.05, 1.0))
                }
                put("timeSlot", timeSlot)
                put("dropDate", item.dropDateKey.ifBlank { MidnightDropSchedule.getCycleKey() })
            }
            val url = URL("$baseUrl/api/v1/discovery/feedback")
            val conn = url.openConnection() as HttpURLConnection
            conn.requestMethod = "POST"
            conn.setRequestProperty("Content-Type", "application/json; charset=utf-8")
            conn.setRequestProperty("Accept", "application/json")
            val token = runCatching { TuneMindAuthSessionManager.getInstance(context).getAccessToken() }.getOrDefault("")
            if (token.isNotBlank()) {
                conn.setRequestProperty("Authorization", "Bearer $token")
            }
            conn.connectTimeout = 8_000
            conn.readTimeout = 12_000
            conn.doOutput = true

            OutputStreamWriter(conn.outputStream, "UTF-8").use { writer ->
                writer.write(payload.toString())
                writer.flush()
            }

            if (conn.responseCode in 200..299) {
                val text = BufferedReader(InputStreamReader(conn.inputStream, "UTF-8")).use { it.readText() }
                val root = JSONObject(text)
                val updated = parseLearningSummaryJson(root, MidnightDropSchedule.getCycleKey())
                if (updated != null) {
                    saveLearningSummary(context, updated)
                }
                return@withContext updated
            }
        } catch (_: Exception) {}
        null
    }

    fun saveLatestReport(context: Context, report: ReasoningReport) {
        try {
            com.tunemind.app.data.auth.TuneMindAccountStorage.getUserPrefs(context, PREFS_REPORT)
                .edit()
                .putString(KEY_LATEST_REPORT, report.toJson())
                .apply()
        } catch (_: Exception) {}
    }

    fun getLatestReport(context: Context): ReasoningReport? {
        return try {
            val json = com.tunemind.app.data.auth.TuneMindAccountStorage.getUserPrefs(context, PREFS_REPORT)
                .getString(KEY_LATEST_REPORT, null) ?: return null
            ReasoningReport.fromJson(json)
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Synthesizes a Cognitive Reasoning Report from telemetry database events using paid Claude backend.
     */
    suspend fun generateTelemetryReasoningReport(
        context: Context,
        eventCount: Int,
        topSourceApp: String,
        recentTracks: List<TrackMemoryEntry>,
        vaultTracks: List<VaultTrack>,
        nowPlaying: NowPlayingObservation?,
        timeSlot: String,
        forceRefresh: Boolean = false
    ): Result<ReasoningReport> {
        val existingCached = getLatestReport(context)
        if (!forceRefresh && existingCached != null) {
            val ageMs = System.currentTimeMillis() - existingCached.generatedAtMs
            val eventDelta = kotlin.math.abs(eventCount - existingCached.analyzedEventCount)
            if (ageMs in 0L..(4 * 60 * 60_000L) && eventDelta < 8) {
                return Result.success(existingCached)
            }
        }

        val currentTrackName = nowPlaying?.title ?: recentTracks.firstOrNull()?.title
        val currentTrackPlays = recentTracks.firstOrNull()?.distinctAppearanceCount ?: 0
        val estSatiety = minOf(95, currentTrackPlays * 22)

        val payload = JSONObject().apply {
            put("timeSlot", timeSlot)
            put("eventCount", eventCount)
            put("topSourceApp", topSourceApp)
            if (nowPlaying != null && !nowPlaying.title.isNullOrBlank()) {
                put("nowPlaying", JSONObject().apply {
                    put("title", nowPlaying.title)
                    put("artist", nowPlaying.artist ?: "")
                    put("isPlaying", nowPlaying.isPlaying)
                    put("sourcePackage", nowPlaying.sourcePackage ?: topSourceApp)
                })
            }
            val tracksArray = JSONArray()
            recentTracks.take(8).forEach { t ->
                val identity = TrackIdentityResolver.resolveCanonicalIdentity(
                    trackId = t.trackId.ifBlank { null },
                    spotifyUri = t.providerTrackId,
                    title = t.title,
                    artist = t.artist
                )
                tracksArray.put(JSONObject().apply {
                    put("trackId", identity.trackId)
                    identity.spotifyUri?.let { put("spotifyUri", it) }
                    put("title", t.title)
                    put("artist", t.artist)
                    put("plays", t.distinctAppearanceCount.coerceAtLeast(0))
                    put("satiety", minOf(95, t.distinctAppearanceCount.coerceAtLeast(0) * 22))
                })
            }
            put("recentTracks", tracksArray)
            val vaultArray = JSONArray()
            vaultTracks.forEach { v ->
                vaultArray.put(JSONObject().apply {
                    put("title", v.title)
                    put("artist", v.artist)
                    put("cooldownDaysRemaining", v.cooldownDaysRemaining.toInt())
                })
            }
            put("vaultTracks", vaultArray)
        }

        val backendResult = callBackendAnalyze(payload)
        backendResult.getOrNull()?.let { res ->
            try {
                val score = res.optInt("receptivityScore", res.optInt("receptorPotencyScore", 85))
                val state = res.optString("cognitiveState", res.optString("state", "OPTIMAL_FLOW"))
                val label = res.optString("statusLabel", "Optimal Cognitive Flow")
                val narrative = res.optString("flowNarrative", res.optString("flowStateDescription", ""))
                val recsArray = res.optJSONArray("recommendations") ?: res.optJSONArray("acousticShiftRecommendations")
                val shiftRec = if (recsArray != null && recsArray.length() > 0) {
                    val r = recsArray.getJSONObject(0)
                    r.optString("action", r.optString("recommendation", "Maintain balanced frequency range."))
                } else "Maintain balanced frequency dynamic range."
                val steer = if (recsArray != null && recsArray.length() > 1) {
                    val r = recsArray.getJSONObject(1)
                    r.optString("action", r.optString("recommendation", "Continue current listening curve."))
                } else "Continue current listening curve; receptor fatigue remains optimal."

                val report = ReasoningReport(
                    id = UUID.randomUUID().toString(),
                    generatedAtMs = System.currentTimeMillis(),
                    analyzedEventCount = eventCount.coerceAtLeast(0),
                    topSourceApp = topSourceApp,
                    receptorPotencyScore = score.coerceIn(5, 100),
                    fatigueRiskLevel = state,
                    fatigueRiskLabel = label,
                    flowStateDescription = narrative.ifBlank { "Auditory receptor recovery is balanced with dopamine engagement." },
                    acousticShiftRecommendation = shiftRec,
                    steerAction = steer,
                    observedTrackContext = currentTrackName,
                    isClaudeGenerated = res.optBoolean("isAiGenerated", true)
                )
                saveLatestReport(context, report)
                return Result.success(report)
            } catch (e: Exception) {
                Log.w("ClaudeReasoningEngine", "daily-drop network error: ${e.message}")
            }
        }

        val fallback = ReasoningReport.createHeuristicBaseline(
            eventCount = eventCount,
            topSource = topSourceApp,
            satietyPercent = estSatiety,
            currentTrack = currentTrackName
        )
        saveLatestReport(context, fallback)
        return Result.success(fallback)
    }
}
