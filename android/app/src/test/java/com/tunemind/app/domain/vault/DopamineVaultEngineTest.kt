package com.tunemind.app.domain.vault

import com.tunemind.app.sync.VaultDigestPlanner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DopamineVaultEngineTest {
    private val now = 1_760_000_000_000L

    private fun makeEvidence(
        recordingId: String,
        agesMs: List<Long>,
        listenedMs: Long? = 190_000L,
        durationMs: Long? = 200_000L,
        isInterrupted: Boolean = false,
        quality: DopamineVaultEngine.EvidenceQuality = DopamineVaultEngine.EvidenceQuality.DIRECT_TIMED
    ): List<DopamineVaultEngine.VaultListeningEvidence> {
        return agesMs.mapIndexed { idx, age ->
            DopamineVaultEngine.VaultListeningEvidence(
                eventId = "${recordingId}_ev_${idx}_$age",
                recordingId = recordingId,
                observedAtMs = now - age,
                listenedMs = listenedMs,
                durationMs = durationMs,
                sourcePlatform = "com.spotify.music",
                wasSkipped = false,
                isInterrupted = isInterrupted,
                evidenceQuality = quality
            )
        }
    }

    @Test
    fun exposureAccumulatesOnClusterAndDecaysOverTime() {
        val cluster = makeEvidence(
            "trk:cluster",
            listOf(1L * DopamineVaultEngine.HOUR_MS, 2L * DopamineVaultEngine.HOUR_MS, 3L * DopamineVaultEngine.HOUR_MS)
        )
        val initial = DopamineVaultEngine.evaluateSong(
            DopamineVaultEngine.EvaluateSongInput(
                userId = "u1",
                recordingId = "trk:cluster",
                title = "Cluster Song",
                artist = "Artist A",
                evidence = cluster,
                nowMs = now
            )
        )
        assertTrue(initial.state.exposureLoad > 2.5f)
        assertTrue(initial.state.freshnessScore < 40)

        val later = DopamineVaultEngine.evaluateSong(
            DopamineVaultEngine.EvaluateSongInput(
                userId = "u1",
                recordingId = "trk:cluster",
                title = "Cluster Song",
                artist = "Artist A",
                evidence = cluster,
                nowMs = now + 10L * DopamineVaultEngine.DAY_MS
            )
        )
        assertTrue(later.state.exposureLoad < 0.35f)
        assertTrue(later.state.freshnessScore >= 90)
    }

    @Test
    fun stateTransitionsFreshToRestingAndBackWithHysteresis() {
        val binge = makeEvidence(
            "trk:burn",
            listOf(1L, 2L, 3L, 5L).map { it * DopamineVaultEngine.HOUR_MS }
        )
        val entered = DopamineVaultEngine.evaluateSong(
            DopamineVaultEngine.EvaluateSongInput(
                userId = "u1",
                recordingId = "trk:burn",
                title = "Burnout",
                artist = "Artist B",
                evidence = binge,
                nowMs = now
            )
        )
        assertEquals(DopamineVaultEngine.VaultSongState.RESTING, entered.state.currentState)
        assertEquals(0f, entered.state.recoveryProgress, 0.001f)
        assertEquals("Recovering", entered.state.statusLabel)
        assertEquals(DopamineVaultEngine.TransitionReason.EXPOSURE_THRESHOLD_REACHED, entered.transition?.reasonCode)

        // Inside [32..78] hysteresis band at 3d: stays RESTING with partial recovery progress
        val mid = DopamineVaultEngine.evaluateSong(
            DopamineVaultEngine.EvaluateSongInput(
                userId = "u1",
                recordingId = "trk:burn",
                title = "Burnout",
                artist = "Artist B",
                previousState = entered.state,
                evidence = binge,
                nowMs = now + 3L * DopamineVaultEngine.DAY_MS
            )
        )
        assertEquals(DopamineVaultEngine.VaultSongState.RESTING, mid.state.currentState)
        assertTrue(mid.state.recoveryProgress > 0.2f && mid.state.recoveryProgress < 1f)
        assertNull(mid.transition)

        // 9 days later: exposure faded past graduation threshold -> FRESH
        val done = DopamineVaultEngine.evaluateSong(
            DopamineVaultEngine.EvaluateSongInput(
                userId = "u1",
                recordingId = "trk:burn",
                title = "Burnout",
                artist = "Artist B",
                previousState = mid.state,
                evidence = binge,
                nowMs = now + 9L * DopamineVaultEngine.DAY_MS
            )
        )
        assertEquals(DopamineVaultEngine.VaultSongState.FRESH, done.state.currentState)
        assertEquals(1f, done.state.recoveryProgress, 0.001f)
        assertEquals(DopamineVaultEngine.TransitionReason.RECOVERY_THRESHOLD_REACHED, done.transition?.reasonCode)
    }

    @Test
    fun deduplicatesEventsAndProtectsShortInterruptionsAndMultiUserIsolation() {
        val dupEvs = makeEvidence("trk:dup", listOf(50_000L, 65_000L, 74_000L))
        val dupRes = DopamineVaultEngine.evaluateSong(
            DopamineVaultEngine.EvaluateSongInput(
                userId = "u1",
                recordingId = "trk:dup",
                title = "Dup Track",
                artist = "Artist C",
                evidence = dupEvs,
                nowMs = now
            )
        )
        assertEquals(1, dupRes.deduplicatedEvidenceCount)

        val interrupted = makeEvidence(
            "trk:int",
            listOf(1L, 2L, 3L, 4L).map { it * DopamineVaultEngine.HOUR_MS },
            listenedMs = 6_000L,
            isInterrupted = true
        )
        val intRes = DopamineVaultEngine.evaluateSong(
            DopamineVaultEngine.EvaluateSongInput(
                userId = "u1",
                recordingId = "trk:int",
                title = "Interrupted",
                artist = "Artist C",
                evidence = interrupted,
                nowMs = now
            )
        )
        assertEquals(DopamineVaultEngine.VaultSongState.FRESH, intRes.state.currentState)

        // Same 5 plays: RESTING for sensitive user A, FRESH for resilient user B
        val fivePlays = makeEvidence("trk:shared", listOf(1L, 3L, 6L, 12L, 24L).map { it * DopamineVaultEngine.HOUR_MS })
        val userSensitive = DopamineVaultEngine.evaluateSong(
            DopamineVaultEngine.EvaluateSongInput(
                userId = "user-a",
                recordingId = "trk:shared",
                title = "Shared Track",
                artist = "Artist S",
                evidence = fivePlays,
                sensitivity = 0.95f,
                nowMs = now
            )
        )
        val userResilient = DopamineVaultEngine.evaluateSong(
            DopamineVaultEngine.EvaluateSongInput(
                userId = "user-b",
                recordingId = "trk:shared",
                title = "Shared Track",
                artist = "Artist S",
                evidence = fivePlays,
                personalProfile = DopamineVaultEngine.PersonalToleranceProfile(
                    userId = "user-b",
                    userFatigueRepeatBaseline = 30,
                    personalRecoveryRatePerDay = 0.95f,
                    updatedAtMs = now
                ),
                configOverride = DopamineVaultEngine.DEFAULT_CONFIG.copy(eMax = 8.5f),
                nowMs = now
            )
        )
        assertEquals(DopamineVaultEngine.VaultSongState.RESTING, userSensitive.state.currentState)
        assertEquals(DopamineVaultEngine.VaultSongState.FRESH, userResilient.state.currentState)
    }

    @Test
    fun unavailableDurationAndModelUpgradeRemainSafe() {
        val unavailable = listOf(
            DopamineVaultEngine.VaultListeningEvidence(
                eventId = "unav_1",
                recordingId = "trk:gap",
                observedAtMs = now - 2L * DopamineVaultEngine.HOUR_MS,
                listenedMs = null,
                durationMs = null,
                sourcePlatform = "unknown_player",
                evidenceQuality = DopamineVaultEngine.EvidenceQuality.UNAVAILABLE
            )
        )
        val v1 = DopamineVaultEngine.evaluateSong(
            DopamineVaultEngine.EvaluateSongInput(
                userId = "u1",
                recordingId = "trk:gap",
                title = "Gap Song",
                artist = "Artist D",
                evidence = unavailable,
                nowMs = now
            )
        )
        assertEquals(DopamineVaultEngine.EvidenceQuality.UNAVAILABLE, v1.state.lastEvidenceQuality)
        assertTrue(v1.state.explanationSummary.contains("unavailable", ignoreCase = true))

        val v2 = DopamineVaultEngine.evaluateSong(
            DopamineVaultEngine.EvaluateSongInput(
                userId = "u1",
                recordingId = "trk:gap",
                title = "Gap Song",
                artist = "Artist D",
                previousState = v1.state,
                evidence = unavailable,
                configOverride = DopamineVaultEngine.DEFAULT_CONFIG.copy(
                    modelVersion = "dv-v1.1.0",
                    defaultRecoveryRateLambdaPerDay = 0.36f
                ),
                nowMs = now + DopamineVaultEngine.DAY_MS
            )
        )
        assertEquals("dv-v1.1.0", v2.state.modelVersion)
        assertTrue(v2.state.freshnessScore >= v1.state.freshnessScore)
    }

    @Test
    fun groupedNotificationsRespectQuietHoursDeduplicationAndSeenSuppression() {
        val transitions = listOf(
            VaultStateTransitionEntity(
                transitionId = "tr1",
                userId = "u1",
                recordingId = "r1",
                title = "Song 1",
                artist = "Artist",
                previousState = "RESTING",
                newState = "FRESH",
                transitionedAtMs = now - 3_600_000L,
                triggeringEvidence = "Recovered",
                reasonCode = "RECOVERY_THRESHOLD_REACHED"
            ),
            VaultStateTransitionEntity(
                transitionId = "tr2",
                userId = "u1",
                recordingId = "r2",
                title = "Song 2",
                artist = "Artist",
                previousState = "RESTING",
                newState = "FRESH",
                transitionedAtMs = now - 1_800_000L,
                triggeringEvidence = "Recovered",
                reasonCode = "RECOVERY_THRESHOLD_REACHED"
            ),
            // Already seen in app -> excluded from notification
            VaultStateTransitionEntity(
                transitionId = "tr_seen",
                userId = "u1",
                recordingId = "r3",
                title = "Song 3",
                artist = "Artist",
                previousState = "RESTING",
                newState = "FRESH",
                transitionedAtMs = now - 900_000L,
                triggeringEvidence = "Recovered",
                reasonCode = "RECOVERY_THRESHOLD_REACHED",
                seenByUser = true
            )
        )

        assertTrue(VaultDigestPlanner.isWithinQuietHours(23))
        assertTrue(VaultDigestPlanner.isWithinQuietHours(5))
        assertFalse(VaultDigestPlanner.isWithinQuietHours(14))

        // Quiet hours block notification
        assertNull(
            VaultDigestPlanner.buildGroupedDigest(
                pendingTransitions = transitions,
                alertsEnabled = true,
                isQuietNow = true,
                nowMs = now,
                lastNotifiedAtMs = 0L
            )
        )

        // Disabled alerts block notification
        assertNull(
            VaultDigestPlanner.buildGroupedDigest(
                pendingTransitions = transitions,
                alertsEnabled = false,
                isQuietNow = false,
                nowMs = now,
                lastNotifiedAtMs = 0L
            )
        )

        // Active window groups 2 unseen transitions into 1 digest and skips seen one
        val digest = VaultDigestPlanner.buildGroupedDigest(
            pendingTransitions = transitions,
            alertsEnabled = true,
            isQuietNow = false,
            nowMs = now,
            lastNotifiedAtMs = 0L
        )
        assertNotNull(digest)
        assertEquals(listOf("tr1", "tr2"), digest?.transitionIds)
        assertTrue(digest?.body?.contains("2 songs have completed their recovery") == true)

        // Already notified within cooldown interval -> suppressed
        assertNull(
            VaultDigestPlanner.buildGroupedDigest(
                pendingTransitions = transitions,
                alertsEnabled = true,
                isQuietNow = false,
                nowMs = now + 2L * 3_600_000L,
                lastNotifiedAtMs = now
            )
        )
    }
}
