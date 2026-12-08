package com.tunemind.app.domain.vault

import com.tunemind.app.domain.model.TrackIdentityResolver
import java.util.Locale
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Authoritative Mathematical Dopamine Vault Engine (Android & Backend parity, V1 = dv-v1.0.0).
 *
 * Core equations:
 * 1. Exposure Decay:
 *      E_s(t) = sum_i( D_i * exp(-lambda_s * (t - t_i) / DAY_MS) ) + manualAnchor * exp(-lambda_s * dt / DAY_MS)
 * 2. Normalized Freshness [0, 100]:
 *      Freshness = round(100 * (1 - clamp(E_s / E_max, 0, 1)))
 * 3. Monotonic State Progress & Hysteresis:
 *      - FRESH -> RESTING when Freshness <= enterRestingFreshnessThreshold (default 32)
 *        with >= 2 recent sessions (or critical exposure) after minTransitionIntervalMs (6h)
 *      - RESTING -> FRESH when Freshness >= graduateToFreshFreshnessThreshold (default 78)
 *        after minTransitionIntervalMs (6h)
 *      - In RESTING, recoveryProgress grows monotonically [0.0..1.0] as exposure decays.
 *      - In FRESH, freshnessProgress represents freshnessScore / 100f remaining.
 *
 * Strictly personal exposure & familiarity intelligence (does NOT claim biological/neurological measurement).
 */
object DopamineVaultEngine {
    const val DAY_MS: Long = 86_400_000L
    const val HOUR_MS: Long = 3_600_000L

    enum class VaultSongState {
        FRESH,
        RESTING
    }

    enum class EvidenceQuality(val rank: Int) {
        UNAVAILABLE(1),
        INFERRED_SUMMARY(2),
        OBSERVED_SESSION(3),
        DIRECT_TIMED(4)
    }

    enum class TransitionReason {
        EXPOSURE_THRESHOLD_REACHED,
        RECOVERY_THRESHOLD_REACHED,
        MANUAL_REST,
        MANUAL_RESTORE,
        MODEL_RECALIBRATION,
        LEGACY_MIGRATION
    }

    enum class FreshCategory {
        COMEBACK,
        UNPLAYED_GEM,
        PEAK_FRESH,
        WARMING_UP
    }

    data class VaultModelConfiguration(
        val modelVersion: String = "dv-v1.0.0",
        val defaultRecoveryRateLambdaPerDay: Float = 0.28f,
        val eMax: Float = 4.0f,
        val enterRestingFreshnessThreshold: Int = 32,
        val graduateToFreshFreshnessThreshold: Int = 78,
        val minTransitionIntervalMs: Long = 6L * HOUR_MS,
        val shortReplayGapMs: Long = 4L * HOUR_MS,
        val duplicateWindowMs: Long = 30_000L,
        val minSessionDurationMs: Long = 15_000L
    )

    val DEFAULT_CONFIG = VaultModelConfiguration()

    data class VaultListeningEvidence(
        val eventId: String,
        val recordingId: String,
        val observedAtMs: Long,
        val listenedMs: Long? = null,
        val durationMs: Long? = null,
        val sourcePlatform: String = "unknown_player",
        val wasSkipped: Boolean? = null,
        val isInterrupted: Boolean? = null,
        val evidenceQuality: EvidenceQuality = EvidenceQuality.OBSERVED_SESSION
    )

    // V2: Personal Tolerance Learning Interface
    data class PersonalToleranceProfile(
        val userId: String,
        val userFatigueRepeatBaseline: Int? = null,
        val typicalRecoveryDays: Float? = null,
        val personalRecoveryRatePerDay: Float? = null,
        val resilienceScore: Float? = null,
        val renewedInterestScore: Float? = null,
        val updatedAtMs: Long = 0L
    )

    // V3: Predictive Intelligence Estimate (explicitly probabilistic)
    data class VaultPredictiveEstimate(
        val estimatedOverexposureAtMs: Long? = null,
        val estimatedRecoveryReadyAtMs: Long? = null,
        val confidence: Float = 0.5f,
        val behaviorChangeFlag: String? = null,
        val basisSummary: String = ""
    )

    // V4: Optional MPE Acoustic Interface (V1 does not depend on MPE)
    data class MpeVaultSignal(
        val recordingId: String,
        val primaryBpm: Double? = null,
        val vocalPresenceRatio: Double? = null,
        val timbreSpectralCentroid: Double? = null,
        val harmonicComplexity: Double? = null
    )

    interface MpeVaultSignalAdapter {
        fun getOptionalSignalsForRecording(recordingId: String): MpeVaultSignal?
    }

    data class UserSongVaultState(
        val userId: String,
        val recordingId: String,
        val canonicalTrackKey: String,
        val title: String,
        val artist: String,
        val spotifyUri: String? = null,
        val albumArtUrl: String? = null,
        val sourcePackage: String = "unknown_player",
        val currentState: VaultSongState,
        val exposureLoad: Float,
        val manualAnchorExposure: Float = 0f,
        val freshnessScore: Int,
        val recoveryProgress: Float,
        val statusLabel: String,
        val totalListeningMs: Long,
        val recentListeningCount: Int,
        val listeningSinceTransitionCount: Int,
        val lastPlayedAtMs: Long,
        val enteredCurrentStateAtMs: Long,
        val entryFreshnessScore: Int,
        val recoveryRate: Float,
        val modelVersion: String,
        val lastCalculatedAtMs: Long,
        val lastEvidenceQuality: EvidenceQuality,
        val explanationSummary: String,
        val pinnedManualFresh: Boolean = false,
        val predictiveEstimate: VaultPredictiveEstimate? = null
    )

    data class VaultStateTransition(
        val transitionId: String,
        val userId: String,
        val recordingId: String,
        val title: String,
        val artist: String,
        val previousState: VaultSongState?,
        val newState: VaultSongState,
        val transitionedAtMs: Long,
        val triggeringEvidence: String,
        val reasonCode: TransitionReason,
        val modelVersion: String,
        val exposureAtTransition: Float,
        val freshnessAtTransition: Int,
        val seenByUser: Boolean = false,
        val notifiedAtMs: Long? = null
    )

    data class EvaluateSongInput(
        val userId: String,
        val recordingId: String? = null,
        val title: String,
        val artist: String,
        val spotifyUri: String? = null,
        val albumArtUrl: String? = null,
        val sourcePackage: String = "unknown_player",
        val previousState: UserSongVaultState? = null,
        val evidence: List<VaultListeningEvidence>,
        val sensitivity: Float? = null,
        val personalProfile: PersonalToleranceProfile? = null,
        val mpeSignal: MpeVaultSignal? = null,
        val configOverride: VaultModelConfiguration? = null,
        val nowMs: Long = System.currentTimeMillis()
    )

    data class EvaluateSongResult(
        val state: UserSongVaultState,
        val transition: VaultStateTransition?,
        val deduplicatedEvidenceCount: Int
    )

    data class FreshReadinessResult(
        val readinessScore: Int,
        val freshnessScore: Int,
        val statusLabel: String,
        val category: FreshCategory,
        val freshReason: String
    )

    private fun roundTo(v: Double, decimals: Int): Float {
        var factor = 1.0
        repeat(decimals) { factor *= 10.0 }
        return ((v * factor).roundToInt() / factor).toFloat()
    }

    fun normalizeTrackKey(title: String?, artist: String?): String {
        val t = (title ?: "").trim().lowercase(Locale.ROOT)
        val a = (artist ?: "").trim().lowercase(Locale.ROOT)
        return "$t::$a"
    }

    fun resolveConfig(
        override: VaultModelConfiguration? = null,
        sensitivity: Float? = null
    ): VaultModelConfiguration {
        var cfg = override ?: DEFAULT_CONFIG
        if (sensitivity != null && sensitivity.isFinite()) {
            val s = sensitivity.coerceIn(0.2f, 1.0f).toDouble()
            val scale = 0.72 + 0.56 * s
            cfg = cfg.copy(
                eMax = roundTo(DEFAULT_CONFIG.eMax / scale, 3),
                defaultRecoveryRateLambdaPerDay = roundTo(
                    DEFAULT_CONFIG.defaultRecoveryRateLambdaPerDay / sqrt(scale),
                    4
                )
            )
        }
        return cfg
    }

    fun resolveRecoveryRatePerDay(
        previousState: UserSongVaultState? = null,
        personalProfile: PersonalToleranceProfile? = null,
        config: VaultModelConfiguration = DEFAULT_CONFIG
    ): Float {
        val profRate = personalProfile?.personalRecoveryRatePerDay
        if (profRate != null && profRate.isFinite() && profRate > 0.02f) {
            return profRate.coerceIn(0.05f, 1.5f)
        }
        if (
            previousState != null &&
            previousState.recoveryRate.isFinite() &&
            previousState.recoveryRate > 0.02f &&
            previousState.modelVersion == config.modelVersion
        ) {
            return previousState.recoveryRate.coerceIn(0.05f, 1.5f)
        }
        return config.defaultRecoveryRateLambdaPerDay.coerceIn(0.05f, 1.5f)
    }

    fun deduplicateEvidence(
        rawEvidence: List<VaultListeningEvidence>,
        duplicateWindowMs: Long = DEFAULT_CONFIG.duplicateWindowMs
    ): List<VaultListeningEvidence> {
        val sorted = rawEvidence
            .filter { it.observedAtMs > 0L }
            .sortedBy { it.observedAtMs }
        val out = ArrayList<VaultListeningEvidence>(sorted.size)
        val seenIds = HashSet<String>()

        for (ev in sorted) {
            if (ev.eventId.isNotBlank() && !seenIds.add(ev.eventId)) continue
            val prev = out.lastOrNull()
            if (prev != null && abs(ev.observedAtMs - prev.observedAtMs) <= duplicateWindowMs) {
                val curScore = ev.evidenceQuality.rank * 10_000_000L + (ev.listenedMs ?: 0L)
                val prevScore = prev.evidenceQuality.rank * 10_000_000L + (prev.listenedMs ?: 0L)
                if (curScore > prevScore) {
                    out[out.lastIndex] = ev
                }
                continue
            }
            out.add(ev)
        }
        return out
    }

    fun computeSessionExposureContribution(
        event: VaultListeningEvidence,
        shortReplayCountNearby: Int = 0,
        config: VaultModelConfiguration = DEFAULT_CONFIG
    ): Float {
        if (event.isInterrupted == true) return 0.25f

        val listened = event.listenedMs?.takeIf { it > 0L }
        val duration = event.durationMs?.takeIf { it > 20_000L }

        val baseWeight: Double = when {
            event.evidenceQuality == EvidenceQuality.UNAVAILABLE && listened == null -> 0.55
            listened != null && listened < config.minSessionDurationMs -> 0.18
            listened != null && duration != null -> {
                val ratio = (listened.toDouble() / duration.toDouble()).coerceIn(0.0, 1.0)
                when {
                    ratio >= 0.75 -> 1.0
                    ratio >= 0.35 -> 0.75
                    ratio >= 0.12 -> 0.55
                    else -> 0.25
                }
            }
            listened != null -> {
                val approx = (listened.toDouble() / 180_000.0).coerceIn(0.15, 1.0)
                0.35 + 0.65 * approx
            }
            event.wasSkipped == true -> 0.45
            else -> if (event.evidenceQuality == EvidenceQuality.OBSERVED_SESSION) 0.72 else 0.55
        }

        val clusterBoost = if (shortReplayCountNearby > 0) {
            (1.0 + min(shortReplayCountNearby, 3) * 0.10).coerceIn(1.0, 1.30)
        } else {
            1.0
        }

        return roundTo(baseWeight * clusterBoost, 4)
    }

    fun calculateExposureAtTime(
        evidence: List<VaultListeningEvidence>,
        recoveryRateLambdaPerDay: Float,
        nowMs: Long,
        config: VaultModelConfiguration = DEFAULT_CONFIG,
        manualAnchorExposure: Float = 0f,
        manualAnchoredAtMs: Long = 0L
    ): Float {
        val lambda = recoveryRateLambdaPerDay.coerceIn(0.02f, 2.0f).toDouble()
        val ordered = deduplicateEvidence(evidence, config.duplicateWindowMs)
        var sum = 0.0

        for (i in ordered.indices) {
            val ev = ordered[i]
            if (ev.observedAtMs > nowMs) continue
            val ageDays = max(0L, nowMs - ev.observedAtMs).toDouble() / DAY_MS.toDouble()
            if (ageDays * lambda > 18.0) continue

            var nearbyReplays = 0
            for (j in i - 1 downTo 0) {
                if (ev.observedAtMs - ordered[j].observedAtMs <= config.shortReplayGapMs) {
                    nearbyReplays++
                } else {
                    break
                }
            }
            val dI = computeSessionExposureContribution(ev, nearbyReplays, config).toDouble()
            sum += dI * exp(-lambda * ageDays)
        }

        if (manualAnchorExposure > 0f && manualAnchoredAtMs > 0L && nowMs >= manualAnchoredAtMs) {
            val anchorAgeDays = max(0L, nowMs - manualAnchoredAtMs).toDouble() / DAY_MS.toDouble()
            sum += manualAnchorExposure.toDouble() * exp(-lambda * anchorAgeDays)
        }

        return roundTo(sum, 4)
    }

    fun computeFreshnessScore(
        exposureLoad: Float,
        eMax: Float = DEFAULT_CONFIG.eMax
    ): Int {
        val safeEMax = max(0.5f, eMax)
        val norm = (max(0f, exposureLoad) / safeEMax).coerceIn(0f, 1f)
        return (100f * (1f - norm)).roundToInt()
    }

    fun computeRecoveryProgress(
        freshnessScore: Int,
        currentState: VaultSongState,
        entryFreshnessScore: Int,
        config: VaultModelConfiguration = DEFAULT_CONFIG
    ): Float {
        if (currentState == VaultSongState.FRESH) return 1.0f
        val targetExit = config.graduateToFreshFreshnessThreshold.coerceIn(50, 99)
        val baseEntry = min(entryFreshnessScore, config.enterRestingFreshnessThreshold).coerceIn(0, targetExit - 10)
        if (freshnessScore >= targetExit) return 1.0f
        val span = max(10, targetExit - baseEntry).toDouble()
        val raw = ((freshnessScore - baseEntry).toDouble() / span).coerceIn(0.0, 1.0)
        return roundTo(raw, 3)
    }

    fun computeStatusLabel(
        currentState: VaultSongState,
        freshnessScore: Int,
        recoveryProgress: Float
    ): String {
        if (currentState == VaultSongState.RESTING) {
            return when {
                recoveryProgress >= 1.0f -> "Ready to rediscover"
                recoveryProgress >= 0.70f -> "Almost recovered"
                else -> "Recovering"
            }
        }
        return when {
            freshnessScore >= 70 -> "Fresh"
            freshnessScore >= 42 -> "Freshness declining"
            else -> "Ready for rest"
        }
    }

    fun buildPlainExplanation(
        currentState: VaultSongState,
        statusLabel: String,
        recentListeningCount: Int,
        listeningSinceTransitionCount: Int,
        freshnessScore: Int,
        recoveryProgress: Float,
        lastEvidenceQuality: EvidenceQuality
    ): String {
        val gapNote = if (lastEvidenceQuality == EvidenceQuality.UNAVAILABLE) {
            " Detailed playback duration was unavailable for some listens, so estimates remain conservative."
        } else {
            ""
        }
        return when (currentState) {
            VaultSongState.RESTING -> when (statusLabel) {
                "Ready to rediscover" -> "Listening exposure has faded enough for this song to return to Fresh.$gapNote"
                "Almost recovered" -> "This song is almost ready to rediscover (${(recoveryProgress * 100).roundToInt()}% recovered). Giving it a little more space will restore its spark.$gapNote"
                else -> "This song was played repeatedly ($recentListeningCount recent sessions). Its exposure is gradually fading while it rests.$gapNote"
            }
            VaultSongState.FRESH -> when (statusLabel) {
                "Ready for rest" -> "Freshness is getting low ($freshnessScore%) after $listeningSinceTransitionCount listens in Fresh rotation. A short rest will keep it from feeling worn out.$gapNote"
                "Freshness declining" -> "You've listened $listeningSinceTransitionCount times since recovery ($freshnessScore% fresh remaining). Still enjoyable, with exposure building gradually.$gapNote"
                else -> if (recentListeningCount <= 0) {
                    "Little to no recent listening detected — sitting at high musical freshness and ready whenever you want to play it."
                } else {
                    "Well-spaced listening keeps this song crisp ($freshnessScore% fresh across $recentListeningCount recent sessions).$gapNote"
                }
            }
        }
    }

    fun estimateV3Trajectory(
        currentState: VaultSongState,
        exposureLoad: Float,
        lambdaPerDay: Float,
        config: VaultModelConfiguration,
        evidenceCount: Int,
        nowMs: Long
    ): VaultPredictiveEstimate {
        val confidence = roundTo((0.35 + min(evidenceCount, 10) * 0.055).coerceIn(0.35, 0.90), 2)
        val eExit = config.eMax * (1f - config.graduateToFreshFreshnessThreshold / 100f)
        if (currentState == VaultSongState.RESTING) {
            if (exposureLoad <= eExit || lambdaPerDay <= 0f) {
                return VaultPredictiveEstimate(
                    estimatedRecoveryReadyAtMs = nowMs,
                    confidence = confidence,
                    basisSummary = "Estimated ready based on current decayed exposure."
                )
            }
            val daysNeeded = (ln(exposureLoad.toDouble() / max(0.05, eExit.toDouble())) / lambdaPerDay.toDouble())
                .coerceIn(0.0, 21.0)
            return VaultPredictiveEstimate(
                estimatedRecoveryReadyAtMs = nowMs + (daysNeeded * DAY_MS).toLong(),
                confidence = confidence,
                basisSummary = "Estimated ~${String.format(Locale.US, "%.1f", daysNeeded)} days until recovery threshold."
            )
        }
        return VaultPredictiveEstimate(
            confidence = confidence,
            basisSummary = "Fresh rotation; overexposure timing depends on upcoming play frequency."
        )
    }

    fun evaluateSong(input: EvaluateSongInput): EvaluateSongResult {
        val nowMs = input.nowMs
        val config = resolveConfig(input.configOverride, input.sensitivity)
        val identity = TrackIdentityResolver.resolveCanonicalIdentity(
            trackId = input.recordingId,
            spotifyUri = input.spotifyUri,
            title = input.title,
            artist = input.artist
        )
        val recordingId = identity.trackId
        val canonicalKey = normalizeTrackKey(input.title, input.artist)
        val prev = input.previousState
        val lambdaPerDay = resolveRecoveryRatePerDay(prev, input.personalProfile, config)

        val deduped = deduplicateEvidence(input.evidence, config.duplicateWindowMs)
            .filter { it.observedAtMs <= nowMs }

        val exposureLoad = calculateExposureAtTime(
            evidence = deduped,
            recoveryRateLambdaPerDay = lambdaPerDay,
            nowMs = nowMs,
            config = config,
            manualAnchorExposure = prev?.manualAnchorExposure ?: 0f,
            manualAnchoredAtMs = prev?.enteredCurrentStateAtMs ?: 0L
        )
        val freshnessScore = computeFreshnessScore(exposureLoad, config.eMax)

        val sevenDaysAgo = nowMs - 7L * DAY_MS
        var totalListeningMs = 0L
        var recentCount = 0
        var sinceTransitionCount = 0
        var lastPlayedAtMs = prev?.lastPlayedAtMs ?: 0L
        var bestQuality = prev?.lastEvidenceQuality ?: EvidenceQuality.UNAVAILABLE

        val enteredPrev = prev?.enteredCurrentStateAtMs ?: 0L
        for (ev in deduped) {
            val lms = ev.listenedMs ?: 0L
            if (lms > 0L) totalListeningMs += lms
            if (ev.observedAtMs >= sevenDaysAgo) recentCount++
            if (enteredPrev <= 0L || ev.observedAtMs > enteredPrev) sinceTransitionCount++
            if (ev.observedAtMs > lastPlayedAtMs) lastPlayedAtMs = ev.observedAtMs
            if (ev.evidenceQuality.rank >= bestQuality.rank) bestQuality = ev.evidenceQuality
        }

        val prevState = prev?.currentState ?: VaultSongState.FRESH
        val dwellElapsed = if (prev != null) {
            max(0L, nowMs - prev.enteredCurrentStateAtMs) >= config.minTransitionIntervalMs
        } else {
            true
        }

        var nextState = prevState
        var enteredAtMs = prev?.enteredCurrentStateAtMs ?: nowMs
        var entryFreshness = prev?.entryFreshnessScore ?: freshnessScore
        var nextManualAnchor = prev?.manualAnchorExposure ?: 0f
        var transition: VaultStateTransition? = null
        var pinnedManualFresh = prev?.pinnedManualFresh ?: false

        if (prevState == VaultSongState.FRESH) {
            val hitEnter = freshnessScore <= config.enterRestingFreshnessThreshold
            val enoughEvidence = recentCount >= 2 || exposureLoad >= config.eMax * 0.72f
            if (hitEnter && enoughEvidence && dwellElapsed && (!pinnedManualFresh || sinceTransitionCount >= 2)) {
                nextState = VaultSongState.RESTING
                enteredAtMs = nowMs
                entryFreshness = freshnessScore
                nextManualAnchor = 0f
                pinnedManualFresh = false
                transition = VaultStateTransition(
                    transitionId = "tr_${recordingId}_${nowMs}_FR",
                    userId = input.userId,
                    recordingId = recordingId,
                    title = input.title.trim(),
                    artist = input.artist.trim().ifBlank { "Unknown Artist" },
                    previousState = if (prev != null) VaultSongState.FRESH else null,
                    newState = VaultSongState.RESTING,
                    transitionedAtMs = nowMs,
                    triggeringEvidence = "Freshness dropped to $freshnessScore% across $recentCount recent sessions.",
                    reasonCode = TransitionReason.EXPOSURE_THRESHOLD_REACHED,
                    modelVersion = config.modelVersion,
                    exposureAtTransition = exposureLoad,
                    freshnessAtTransition = freshnessScore
                )
            }
        } else if (prevState == VaultSongState.RESTING) {
            if (freshnessScore >= config.graduateToFreshFreshnessThreshold && dwellElapsed) {
                nextState = VaultSongState.FRESH
                enteredAtMs = nowMs
                entryFreshness = freshnessScore
                nextManualAnchor = 0f
                transition = VaultStateTransition(
                    transitionId = "tr_${recordingId}_${nowMs}_RF",
                    userId = input.userId,
                    recordingId = recordingId,
                    title = input.title.trim(),
                    artist = input.artist.trim().ifBlank { "Unknown Artist" },
                    previousState = VaultSongState.RESTING,
                    newState = VaultSongState.FRESH,
                    transitionedAtMs = nowMs,
                    triggeringEvidence = "Listening exposure faded, restoring freshness to $freshnessScore%.",
                    reasonCode = TransitionReason.RECOVERY_THRESHOLD_REACHED,
                    modelVersion = config.modelVersion,
                    exposureAtTransition = exposureLoad,
                    freshnessAtTransition = freshnessScore
                )
            }
        }

        val recoveryProgress = computeRecoveryProgress(freshnessScore, nextState, entryFreshness, config)
        val statusLabel = computeStatusLabel(nextState, freshnessScore, recoveryProgress)
        val explanation = buildPlainExplanation(
            currentState = nextState,
            statusLabel = statusLabel,
            recentListeningCount = recentCount,
            listeningSinceTransitionCount = if (transition != null) 0 else sinceTransitionCount,
            freshnessScore = freshnessScore,
            recoveryProgress = recoveryProgress,
            lastEvidenceQuality = bestQuality
        )

        val state = UserSongVaultState(
            userId = input.userId,
            recordingId = recordingId,
            canonicalTrackKey = canonicalKey,
            title = input.title.trim(),
            artist = input.artist.trim().ifBlank { "Unknown Artist" },
            spotifyUri = TrackIdentityResolver.normalizeSpotifyUri(input.spotifyUri ?: identity.spotifyUri),
            albumArtUrl = input.albumArtUrl ?: prev?.albumArtUrl,
            sourcePackage = input.sourcePackage.ifBlank { prev?.sourcePackage ?: "unknown_player" },
            currentState = nextState,
            exposureLoad = exposureLoad,
            manualAnchorExposure = if (nextState == VaultSongState.RESTING) nextManualAnchor else 0f,
            freshnessScore = freshnessScore,
            recoveryProgress = recoveryProgress,
            statusLabel = statusLabel,
            totalListeningMs = totalListeningMs,
            recentListeningCount = recentCount,
            listeningSinceTransitionCount = if (transition != null) 0 else sinceTransitionCount,
            lastPlayedAtMs = lastPlayedAtMs,
            enteredCurrentStateAtMs = enteredAtMs,
            entryFreshnessScore = entryFreshness,
            recoveryRate = lambdaPerDay,
            modelVersion = config.modelVersion,
            lastCalculatedAtMs = nowMs,
            lastEvidenceQuality = bestQuality,
            explanationSummary = explanation,
            pinnedManualFresh = pinnedManualFresh,
            predictiveEstimate = estimateV3Trajectory(
                currentState = nextState,
                exposureLoad = exposureLoad,
                lambdaPerDay = lambdaPerDay,
                config = config,
                evidenceCount = deduped.size,
                nowMs = nowMs
            )
        )

        return EvaluateSongResult(
            state = state,
            transition = transition,
            deduplicatedEvidenceCount = deduped.size
        )
    }

    fun applyManualTransition(
        userId: String,
        recordingId: String? = null,
        title: String,
        artist: String,
        targetState: VaultSongState,
        spotifyUri: String? = null,
        albumArtUrl: String? = null,
        sourcePackage: String = "unknown_player",
        previousState: UserSongVaultState? = null,
        evidence: List<VaultListeningEvidence> = emptyList(),
        sensitivity: Float? = null,
        configOverride: VaultModelConfiguration? = null,
        nowMs: Long = System.currentTimeMillis()
    ): EvaluateSongResult {
        val config = resolveConfig(configOverride, sensitivity)
        val base = evaluateSong(
            EvaluateSongInput(
                userId = userId,
                recordingId = recordingId,
                title = title,
                artist = artist,
                spotifyUri = spotifyUri,
                albumArtUrl = albumArtUrl,
                sourcePackage = sourcePackage,
                previousState = previousState,
                evidence = evidence,
                sensitivity = sensitivity,
                configOverride = config,
                nowMs = nowMs
            )
        ).state

        if (targetState == VaultSongState.RESTING) {
            val targetEnterExposure = config.eMax * (1f - config.enterRestingFreshnessThreshold / 100f) + 0.12f
            val neededAnchor = max(0f, roundTo((targetEnterExposure - base.exposureLoad).toDouble(), 4))
            val nextExposure = roundTo((base.exposureLoad + neededAnchor).toDouble(), 4)
            val nextFresh = computeFreshnessScore(nextExposure, config.eMax)
            val statusLabel = computeStatusLabel(VaultSongState.RESTING, nextFresh, 0f)
            val nextState = base.copy(
                currentState = VaultSongState.RESTING,
                exposureLoad = nextExposure,
                manualAnchorExposure = neededAnchor,
                freshnessScore = nextFresh,
                recoveryProgress = 0f,
                statusLabel = statusLabel,
                listeningSinceTransitionCount = 0,
                enteredCurrentStateAtMs = nowMs,
                entryFreshnessScore = nextFresh,
                pinnedManualFresh = false,
                explanationSummary = "Moved to Resting by you so it can cool down before returning to Fresh.",
                predictiveEstimate = estimateV3Trajectory(
                    currentState = VaultSongState.RESTING,
                    exposureLoad = nextExposure,
                    lambdaPerDay = base.recoveryRate,
                    config = config,
                    evidenceCount = evidence.size,
                    nowMs = nowMs
                )
            )
            val trans = VaultStateTransition(
                transitionId = "tr_${base.recordingId}_${nowMs}_MR",
                userId = userId,
                recordingId = base.recordingId,
                title = base.title,
                artist = base.artist,
                previousState = previousState?.currentState,
                newState = VaultSongState.RESTING,
                transitionedAtMs = nowMs,
                triggeringEvidence = "Listener manually moved song into Resting.",
                reasonCode = TransitionReason.MANUAL_REST,
                modelVersion = config.modelVersion,
                exposureAtTransition = nextExposure,
                freshnessAtTransition = nextFresh
            )
            return EvaluateSongResult(nextState, trans, evidence.size)
        }

        val restoredFresh = maxOf(config.graduateToFreshFreshnessThreshold, base.freshnessScore, 88)
        val nextState = base.copy(
            currentState = VaultSongState.FRESH,
            manualAnchorExposure = 0f,
            freshnessScore = restoredFresh,
            recoveryProgress = 1f,
            statusLabel = computeStatusLabel(VaultSongState.FRESH, restoredFresh, 1f),
            listeningSinceTransitionCount = 0,
            enteredCurrentStateAtMs = nowMs,
            entryFreshnessScore = restoredFresh,
            pinnedManualFresh = true,
            explanationSummary = "Moved back into Fresh by you and ready to play whenever you want."
        )
        val trans = VaultStateTransition(
            transitionId = "tr_${base.recordingId}_${nowMs}_MF",
            userId = userId,
            recordingId = base.recordingId,
            title = base.title,
            artist = base.artist,
            previousState = previousState?.currentState,
            newState = VaultSongState.FRESH,
            transitionedAtMs = nowMs,
            triggeringEvidence = "Listener manually restored song to Fresh.",
            reasonCode = TransitionReason.MANUAL_RESTORE,
            modelVersion = config.modelVersion,
            exposureAtTransition = base.exposureLoad,
            freshnessAtTransition = restoredFresh
        )
        return EvaluateSongResult(nextState, trans, evidence.size)
    }

    fun computeFreshReadiness(
        freshnessScore: Int,
        playCount: Int,
        lastPlayedAtMs: Long = 0L,
        isLikedOrSaved: Boolean = false,
        wasRecentlyRecovered: Boolean = false,
        sourceLabel: String? = null,
        nowMs: Long = System.currentTimeMillis()
    ): FreshReadinessResult {
        val safeFresh = freshnessScore.coerceIn(0, 100)
        val plays = max(0, playCount)
        val daysSinceLast = if (lastPlayedAtMs > 0L) {
            max(0.0, (nowMs - lastPlayedAtMs).toDouble() / DAY_MS.toDouble())
        } else {
            0.0
        }

        val dormancyBoost = if (plays == 0) 5.0 else (ln(1.0 + daysSinceLast) * 3.5).coerceIn(0.0, 8.0)
        val comebackBoost = if (wasRecentlyRecovered) 6.0 else 0.0
        val savedBoost = if (isLikedOrSaved) 3.0 else 0.0
        val readinessScore = (safeFresh + dormancyBoost + comebackBoost + savedBoost).roundToInt().coerceIn(0, 100)
        val statusLabel = computeStatusLabel(VaultSongState.FRESH, safeFresh, 1f)

        val category: FreshCategory
        val reason: String
        when {
            wasRecentlyRecovered -> {
                category = FreshCategory.COMEBACK
                reason = "Recovered cleanly · Ready to rediscover"
            }
            plays == 0 -> {
                category = FreshCategory.UNPLAYED_GEM
                val src = sourceLabel?.takeIf { it.isNotBlank() } ?: if (isLikedOrSaved) "Saved" else "Library"
                reason = "$src · Untouched"
            }
            safeFresh >= 70 -> {
                category = FreshCategory.PEAK_FRESH
                reason = if (daysSinceLast >= 2.0) {
                    "Fresh · ${daysSinceLast.toInt()}d since last play"
                } else {
                    "Fresh · $plays ${if (plays == 1) "listen" else "listens"}"
                }
            }
            else -> {
                category = FreshCategory.WARMING_UP
                reason = "$statusLabel · $safeFresh% remaining"
            }
        }

        return FreshReadinessResult(
            readinessScore = readinessScore,
            freshnessScore = safeFresh,
            statusLabel = statusLabel,
            category = category,
            freshReason = reason
        )
    }
}
