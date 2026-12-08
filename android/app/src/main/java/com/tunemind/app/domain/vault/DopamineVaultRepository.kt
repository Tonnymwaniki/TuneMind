package com.tunemind.app.domain.vault

import android.content.Context
import com.tunemind.app.data.local.CrossAppLibraryDao
import com.tunemind.app.data.local.CrossAppPlayLogEntity
import com.tunemind.app.data.local.TuneMindDatabase
import com.tunemind.app.domain.model.TrackIdentityResolver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * Local-first repository bridging existing `CrossAppPlayLogEntity` evidence into Room-persisted
 * `vault_song_states`, `vault_state_transitions`, and `vault_model_configs`.
 */
class DopamineVaultRepository(
    private val context: Context,
    private val vaultDao: DopamineVaultDao,
    private val crossAppDao: CrossAppLibraryDao
) {
    companion object {
        private const val LEGACY_VAULT_PREFS = "tunemind_vault_prefs"
        private const val LEGACY_MANUAL_FRESH_PREFS = "tunemind_fresh_prefs"
        private const val MIGRATION_MARKER_PREFIX = "dv_v1_migrated_"

        fun getInstance(context: Context): DopamineVaultRepository {
            val db = TuneMindDatabase.getInstance(context)
            return DopamineVaultRepository(
                context = context.applicationContext,
                vaultDao = db.dopamineVaultDao(),
                crossAppDao = db.crossAppLibraryDao()
            )
        }
    }

    fun observeStates(userId: String): Flow<List<VaultSongStateEntity>> =
        vaultDao.observeStatesForUser(userId)

    fun observeTransitions(userId: String, limit: Int = 200): Flow<List<VaultStateTransitionEntity>> =
        vaultDao.observeTransitionsForUser(userId, limit)

    suspend fun getStatesSnapshot(userId: String): List<VaultSongStateEntity> =
        withContext(Dispatchers.IO) { vaultDao.getStatesForUserSnapshot(userId) }

    suspend fun getTransitionsForRecording(userId: String, recordingId: String): List<VaultStateTransitionEntity> =
        withContext(Dispatchers.IO) { vaultDao.getTransitionsForRecording(userId, recordingId, 50) }

    suspend fun getRecentEvidenceForRecording(
        canonicalTrackKey: String,
        recordingId: String,
        limit: Int = 60
    ): List<CrossAppPlayLogEntity> = withContext(Dispatchers.IO) {
        val all = crossAppDao.getPlayLogsOnce(1000)
        all.filter {
            it.canonicalTrackKey == canonicalTrackKey || it.trackId == recordingId
        }.take(limit)
    }

    suspend fun ensureConfigPersisted(config: DopamineVaultEngine.VaultModelConfiguration = DopamineVaultEngine.DEFAULT_CONFIG) {
        withContext(Dispatchers.IO) {
            val existing = vaultDao.getModelConfig(config.modelVersion)
            if (existing == null) {
                vaultDao.upsertModelConfig(
                    VaultModelConfigEntity(
                        modelVersion = config.modelVersion,
                        defaultRecoveryRate = config.defaultRecoveryRateLambdaPerDay,
                        eMax = config.eMax,
                        enterRestingFreshnessThreshold = config.enterRestingFreshnessThreshold,
                        graduateFreshFreshnessThreshold = config.graduateToFreshFreshnessThreshold,
                        minTransitionIntervalMs = config.minTransitionIntervalMs,
                        configJson = JSONObject().apply {
                            put("shortReplayGapMs", config.shortReplayGapMs)
                            put("duplicateWindowMs", config.duplicateWindowMs)
                            put("minSessionDurationMs", config.minSessionDurationMs)
                        }.toString()
                    )
                )
            }
        }
    }

    /**
     * Safely imports legacy SharedPreferences Vault items and manual Fresh pins once into Room
     * without destroying historical logs.
     */
    suspend fun migrateLegacyPrefsIfNeeded(userId: String) = withContext(Dispatchers.IO) {
        val prefs = com.tunemind.app.data.auth.TuneMindAccountStorage.getUserPrefs(context, LEGACY_VAULT_PREFS)
        val markerKey = "$MIGRATION_MARKER_PREFIX$userId"
        if (prefs.getBoolean(markerKey, false)) return@withContext

        val existingStates = vaultDao.getStatesForUserSnapshot(userId)
        val existingIds = existingStates.mapTo(HashSet()) { it.recordingId }
        val toInsertStates = mutableListOf<VaultSongStateEntity>()
        val toInsertTransitions = mutableListOf<VaultStateTransitionEntity>()
        val nowMs = System.currentTimeMillis()

        val rawVault = prefs.getString("vault_items", null)
        if (!rawVault.isNullOrBlank()) {
            runCatching {
                val arr = JSONArray(rawVault)
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val title = obj.optString("title", "").trim()
                    val artist = obj.optString("artist", "Unknown Artist").trim()
                    if (title.isBlank()) continue
                    val spUri = TrackIdentityResolver.normalizeSpotifyUri(obj.optString("spotifyUri").takeIf { it.isNotBlank() })
                    val recId = TrackIdentityResolver.resolveCanonicalTrackId(
                        trackId = obj.optString("trackId").takeIf { it.isNotBlank() },
                        spotifyUri = spUri,
                        title = title,
                        artist = artist
                    )
                    if (recId in existingIds) continue
                    val qAt = obj.optLong("quarantinedAtMs", nowMs)
                    val totalDays = obj.optDouble("totalDays", 3.5).toFloat().coerceIn(0.5f, 14f)
                    val elapsedDays = ((nowMs - qAt).coerceAtLeast(0L)).toDouble() / DopamineVaultEngine.DAY_MS.toDouble()
                    val entrySatiety = obj.optInt("satietyScore", 82).coerceIn(40, 99)
                    val entryFreshness = (100 - entrySatiety).coerceIn(1, DopamineVaultEngine.DEFAULT_CONFIG.enterRestingFreshnessThreshold)
                    val entryExposure = DopamineVaultEngine.DEFAULT_CONFIG.eMax * (1f - entryFreshness / 100f)
                    val expRemaining = (entryExposure * kotlin.math.exp(-DopamineVaultEngine.DEFAULT_CONFIG.defaultRecoveryRateLambdaPerDay * elapsedDays)).toFloat()
                    val freshness = DopamineVaultEngine.computeFreshnessScore(expRemaining, DopamineVaultEngine.DEFAULT_CONFIG.eMax)
                    val isStillResting = freshness < DopamineVaultEngine.DEFAULT_CONFIG.graduateToFreshFreshnessThreshold && elapsedDays < totalDays
                    val state = if (isStillResting) DopamineVaultEngine.VaultSongState.RESTING else DopamineVaultEngine.VaultSongState.FRESH
                    val progress = DopamineVaultEngine.computeRecoveryProgress(freshness, state, entryFreshness)
                    val label = DopamineVaultEngine.computeStatusLabel(state, freshness, progress)

                    toInsertStates.add(
                        VaultSongStateEntity(
                            userId = userId,
                            recordingId = recId,
                            canonicalTrackKey = DopamineVaultEngine.normalizeTrackKey(title, artist),
                            title = title,
                            artist = artist,
                            spotifyUri = spUri,
                            sourcePackage = obj.optString("sourcePackage", "unknown_player"),
                            currentState = state.name,
                            exposureLoad = expRemaining,
                            manualAnchorExposure = if (state == DopamineVaultEngine.VaultSongState.RESTING) expRemaining else 0f,
                            freshnessScore = freshness,
                            recoveryProgress = progress,
                            statusLabel = label,
                            enteredCurrentStateAtMs = if (state == DopamineVaultEngine.VaultSongState.RESTING) qAt else nowMs,
                            entryFreshnessScore = entryFreshness,
                            recoveryRate = DopamineVaultEngine.DEFAULT_CONFIG.defaultRecoveryRateLambdaPerDay,
                            modelVersion = DopamineVaultEngine.DEFAULT_CONFIG.modelVersion,
                            lastCalculatedAtMs = nowMs,
                            lastEvidenceQuality = DopamineVaultEngine.EvidenceQuality.INFERRED_SUMMARY.name,
                            explanationSummary = DopamineVaultEngine.buildPlainExplanation(
                                state, label, 0, 0, freshness, progress, DopamineVaultEngine.EvidenceQuality.INFERRED_SUMMARY
                            )
                        )
                    )
                    toInsertTransitions.add(
                        VaultStateTransitionEntity(
                            transitionId = "tr_mig_${recId}_$qAt",
                            userId = userId,
                            recordingId = recId,
                            title = title,
                            artist = artist,
                            previousState = null,
                            newState = state.name,
                            transitionedAtMs = qAt,
                            triggeringEvidence = obj.optString("entryReason", "Migrated from prior Resting Vault"),
                            reasonCode = DopamineVaultEngine.TransitionReason.LEGACY_MIGRATION.name,
                            modelVersion = DopamineVaultEngine.DEFAULT_CONFIG.modelVersion,
                            exposureAtTransition = entryExposure,
                            freshnessAtTransition = entryFreshness,
                            seenByUser = true
                        )
                    )
                    existingIds.add(recId)
                }
            }
        }

        if (toInsertStates.isNotEmpty()) {
            vaultDao.upsertStates(toInsertStates)
        }
        if (toInsertTransitions.isNotEmpty()) {
            vaultDao.insertTransitions(toInsertTransitions)
        }
        prefs.edit().putBoolean(markerKey, true).apply()
    }

    suspend fun markAllTransitionsSeen(userId: String) = withContext(Dispatchers.IO) {
        vaultDao.markAllTransitionsSeen(userId)
    }

    suspend fun getPendingDigestTransitions(userId: String): List<VaultStateTransitionEntity> =
        withContext(Dispatchers.IO) { vaultDao.getPendingDigestTransitions(userId) }

    suspend fun markTransitionsNotified(transitionIds: List<String>, notifiedAtMs: Long) =
        withContext(Dispatchers.IO) {
            if (transitionIds.isNotEmpty()) {
                vaultDao.markTransitionsNotified(transitionIds, notifiedAtMs)
            }
        }

    fun toDomainState(entity: VaultSongStateEntity): DopamineVaultEngine.UserSongVaultState {
        val stateEnum = runCatching {
            DopamineVaultEngine.VaultSongState.valueOf(entity.currentState)
        }.getOrDefault(DopamineVaultEngine.VaultSongState.FRESH)
        val qualityEnum = runCatching {
            DopamineVaultEngine.EvidenceQuality.valueOf(entity.lastEvidenceQuality)
        }.getOrDefault(DopamineVaultEngine.EvidenceQuality.UNAVAILABLE)
        return DopamineVaultEngine.UserSongVaultState(
            userId = entity.userId,
            recordingId = entity.recordingId,
            canonicalTrackKey = entity.canonicalTrackKey,
            title = entity.title,
            artist = entity.artist,
            spotifyUri = entity.spotifyUri,
            albumArtUrl = entity.albumArtUrl,
            sourcePackage = entity.sourcePackage,
            currentState = stateEnum,
            exposureLoad = entity.exposureLoad,
            manualAnchorExposure = entity.manualAnchorExposure,
            freshnessScore = entity.freshnessScore,
            recoveryProgress = entity.recoveryProgress,
            statusLabel = entity.statusLabel,
            totalListeningMs = entity.totalListeningMs,
            recentListeningCount = entity.recentListeningCount,
            listeningSinceTransitionCount = entity.listeningSinceTransitionCount,
            lastPlayedAtMs = entity.lastPlayedAtMs,
            enteredCurrentStateAtMs = entity.enteredCurrentStateAtMs,
            entryFreshnessScore = entity.entryFreshnessScore,
            recoveryRate = entity.recoveryRate,
            modelVersion = entity.modelVersion,
            lastCalculatedAtMs = entity.lastCalculatedAtMs,
            lastEvidenceQuality = qualityEnum,
            explanationSummary = entity.explanationSummary,
            pinnedManualFresh = entity.pinnedManualFresh
        )
    }

    fun toEntity(domain: DopamineVaultEngine.UserSongVaultState): VaultSongStateEntity =
        VaultSongStateEntity(
            userId = domain.userId,
            recordingId = domain.recordingId,
            canonicalTrackKey = domain.canonicalTrackKey,
            title = domain.title,
            artist = domain.artist,
            spotifyUri = domain.spotifyUri,
            albumArtUrl = domain.albumArtUrl,
            sourcePackage = domain.sourcePackage,
            currentState = domain.currentState.name,
            exposureLoad = domain.exposureLoad,
            manualAnchorExposure = domain.manualAnchorExposure,
            freshnessScore = domain.freshnessScore,
            recoveryProgress = domain.recoveryProgress,
            statusLabel = domain.statusLabel,
            totalListeningMs = domain.totalListeningMs,
            recentListeningCount = domain.recentListeningCount,
            listeningSinceTransitionCount = domain.listeningSinceTransitionCount,
            lastPlayedAtMs = domain.lastPlayedAtMs,
            enteredCurrentStateAtMs = domain.enteredCurrentStateAtMs,
            entryFreshnessScore = domain.entryFreshnessScore,
            recoveryRate = domain.recoveryRate,
            modelVersion = domain.modelVersion,
            lastCalculatedAtMs = domain.lastCalculatedAtMs,
            lastEvidenceQuality = domain.lastEvidenceQuality.name,
            explanationSummary = domain.explanationSummary,
            pinnedManualFresh = domain.pinnedManualFresh
        )

    fun toTransitionEntity(t: DopamineVaultEngine.VaultStateTransition): VaultStateTransitionEntity =
        VaultStateTransitionEntity(
            transitionId = t.transitionId,
            userId = t.userId,
            recordingId = t.recordingId,
            title = t.title,
            artist = t.artist,
            previousState = t.previousState?.name,
            newState = t.newState.name,
            transitionedAtMs = t.transitionedAtMs,
            triggeringEvidence = t.triggeringEvidence,
            reasonCode = t.reasonCode.name,
            modelVersion = t.modelVersion,
            exposureAtTransition = t.exposureAtTransition,
            freshnessAtTransition = t.freshnessAtTransition,
            seenByUser = t.seenByUser,
            notifiedAtMs = t.notifiedAtMs
        )

    suspend fun persistEvaluationBatch(
        userId: String,
        states: List<DopamineVaultEngine.UserSongVaultState>,
        transitions: List<DopamineVaultEngine.VaultStateTransition>
    ) = withContext(Dispatchers.IO) {
        ensureConfigPersisted()
        if (states.isNotEmpty()) {
            vaultDao.upsertStates(states.map(::toEntity))
        }
        if (transitions.isNotEmpty()) {
            vaultDao.insertTransitions(transitions.map(::toTransitionEntity))
        }
    }
}
