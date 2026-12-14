package com.tunemind.app

import com.tunemind.app.data.local.CrossAppPlayRecorder
import com.tunemind.app.domain.event.ObservationEventType
import com.tunemind.app.domain.memory.ListeningPlayDeduplicator
import com.tunemind.app.domain.model.PlaybackObservation
import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackPlayAccuracyTest {

    private val baseTimeMs = 1_800_000_000_000L

    private fun obs(
        offsetMs: Long,
        title: String,
        artist: String,
        stateCode: Int?,
        positionMs: Long,
        durationMs: Long = 198_973L,
        pkg: String = "com.spotify.music",
        eventType: ObservationEventType = ObservationEventType.PLAYBACK_STATE_CHANGED
    ) = PlaybackObservation(
        eventId = "ev-$offsetMs-$title-$stateCode",
        observerSessionId = "test-observer",
        eventType = eventType,
        eventTimeMs = baseTimeMs + offsetMs,
        sourcePackage = pkg,
        trackTitle = title,
        trackArtist = artist,
        playbackStateCode = stateCode,
        positionMs = positionMs,
        durationMs = durationMs
    )

    @Test
    fun pausedSpotifySessionRefreshedRepeatedlyNeverCountsAsPlays() {
        // Song sits paused at 3:13 (193,126ms) across 30 minutes of periodic refreshes / reopen events
        val pausedObservations = listOf(
            obs(0L, "God's Plan", "Drake", stateCode = 2, positionMs = 193_126L, eventType = ObservationEventType.SESSION_CREATED),
            obs(5 * 60_000L, "God's Plan", "Drake", stateCode = 2, positionMs = 193_126L),
            obs(11 * 60_000L, "God's Plan", "Drake", stateCode = 2, positionMs = 193_126L),
            obs(18 * 60_000L, "God's Plan", "Drake", stateCode = 2, positionMs = 193_126L),
            obs(26 * 60_000L, "God's Plan", "Drake", stateCode = 2, positionMs = 193_126L)
        )

        val snapshot = ListeningPlayDeduplicator.buildSnapshot(
            rawObservations = pausedObservations,
            nowPlayingTitle = "God's Plan",
            nowPlayingArtist = "Drake",
            nowPlayingSourcePkg = "com.spotify.music",
            isMusicPlayingNow = false,
            nowMs = baseTimeMs + 27 * 60_000L,
            nowPlayingPositionMs = 193_126L,
            nowPlayingDurationMs = 198_973L,
            nowPlayingUpdatedAtMs = baseTimeMs + 26 * 60_000L
        )

        assertEquals(0, snapshot.stats.totalVerifiedPlays)
        assertEquals(0, snapshot.unifiedTracks.size)
        assertEquals(0, snapshot.stats.skippedCount)
    }

    @Test
    fun singlePlayFollowedByLongPausedRefreshesStaysExactlyOnePlay() {
        val observations = listOf(
            obs(0L, "God's Plan", "Drake", stateCode = 3, positionMs = 0L),
            obs(45_000L, "God's Plan", "Drake", stateCode = 3, positionMs = 45_000L),
            obs(193_000L, "God's Plan", "Drake", stateCode = 2, positionMs = 193_126L),
            // Sits paused for 25 minutes emitting periodic state refreshes
            obs(10 * 60_000L, "God's Plan", "Drake", stateCode = 2, positionMs = 193_126L),
            obs(18 * 60_000L, "God's Plan", "Drake", stateCode = 2, positionMs = 193_126L),
            obs(25 * 60_000L, "God's Plan", "Drake", stateCode = 2, positionMs = 193_126L)
        )

        val snapshot = ListeningPlayDeduplicator.buildSnapshot(
            rawObservations = observations,
            nowPlayingTitle = "God's Plan",
            nowPlayingArtist = "Drake",
            nowPlayingSourcePkg = "com.spotify.music",
            isMusicPlayingNow = false,
            nowMs = baseTimeMs + 26 * 60_000L,
            nowPlayingPositionMs = 193_126L,
            nowPlayingDurationMs = 198_973L,
            nowPlayingUpdatedAtMs = baseTimeMs + 25 * 60_000L
        )

        assertEquals(1, snapshot.stats.totalVerifiedPlays)
        assertEquals(1, snapshot.unifiedTracks.single().verifiedPlayCount)
    }

    @Test
    fun pauseMidTrackWaitTenMinutesAndResumeCountsAsOnePlayNotTwo() {
        val observations = listOf(
            obs(0L, "God's Plan", "Drake", stateCode = 3, positionMs = 0L),
            obs(90_000L, "God's Plan", "Drake", stateCode = 2, positionMs = 90_000L),
            // Resumed 10 minutes later from 90s -> 180s
            obs(11 * 60_000L, "God's Plan", "Drake", stateCode = 3, positionMs = 90_000L),
            obs(12 * 60_000L + 30_000L, "God's Plan", "Drake", stateCode = 2, positionMs = 180_000L)
        )

        val snapshot = ListeningPlayDeduplicator.buildSnapshot(
            rawObservations = observations,
            nowPlayingTitle = "God's Plan",
            nowPlayingArtist = "Drake",
            nowPlayingSourcePkg = "com.spotify.music",
            isMusicPlayingNow = false,
            nowMs = baseTimeMs + 13 * 60_000L,
            nowPlayingPositionMs = 180_000L,
            nowPlayingDurationMs = 198_973L
        )

        assertEquals(1, snapshot.stats.totalVerifiedPlays)
        assertEquals(1, snapshot.unifiedTracks.single().verifiedPlayCount)
        assertEquals(180_000L, snapshot.unifiedTracks.single().totalListeningMs)
    }

    @Test
    fun genuineReplayFromBeginningCountsAsTwoPlays() {
        val observations = listOf(
            obs(0L, "God's Plan", "Drake", stateCode = 3, positionMs = 0L),
            obs(180_000L, "God's Plan", "Drake", stateCode = 3, positionMs = 180_000L),
            // User genuinely restarts song 5 minutes later from 0:00 and listens for 60s
            obs(5 * 60_000L, "God's Plan", "Drake", stateCode = 3, positionMs = 0L),
            obs(6 * 60_000L, "God's Plan", "Drake", stateCode = 2, positionMs = 60_000L)
        )

        val snapshot = ListeningPlayDeduplicator.buildSnapshot(
            rawObservations = observations,
            nowPlayingTitle = "God's Plan",
            nowPlayingArtist = "Drake",
            nowPlayingSourcePkg = "com.spotify.music",
            isMusicPlayingNow = false,
            nowMs = baseTimeMs + 7 * 60_000L
        )

        assertEquals(2, snapshot.stats.totalVerifiedPlays)
        assertEquals(2, snapshot.unifiedTracks.single().verifiedPlayCount)
    }

    @Test
    fun liveProvisionalTwoSecondPlaybackDoesNotInflateVerifiedPlayCount() {
        val snapshot = ListeningPlayDeduplicator.buildSnapshot(
            rawObservations = listOf(
                obs(0L, "Fresh Track", "Artist", stateCode = 3, positionMs = 0L)
            ),
            nowPlayingTitle = "Fresh Track",
            nowPlayingArtist = "Artist",
            nowPlayingSourcePkg = "com.spotify.music",
            isMusicPlayingNow = true,
            nowMs = baseTimeMs + 2_000L,
            nowPlayingPositionMs = 2_000L,
            nowPlayingDurationMs = 200_000L,
            nowPlayingUpdatedAtMs = baseTimeMs + 2_000L
        )

        assertEquals(0, snapshot.stats.totalVerifiedPlays)
        assertEquals(0, snapshot.unifiedTracks.size)
    }

    @Test
    fun recorderTransitionClassifierDistinguishesPauseResumeFromGenuineReplay() {
        // Paused at 3:13 -> 10 min later still paused at 3:13 => CONTINUE_EXISTING (never new play)
        assertEquals(
            CrossAppPlayRecorder.TransitionDecision.CONTINUE_EXISTING,
            CrossAppPlayRecorder.classifySamePackageTransition(
                sameTrack = true,
                prevFlushed = true,
                prevEverPlaying = true,
                prevLastEventAtMs = baseTimeMs,
                prevLastPositionMs = 193_126L,
                newEventTimeMs = baseTimeMs + 10 * 60_000L,
                newPositionMs = 193_126L,
                newIsPlaying = false
            )
        )

        // Paused at 1:30 -> 10 min later resumed playing at 1:30 => CONTINUE_EXISTING (same play)
        assertEquals(
            CrossAppPlayRecorder.TransitionDecision.CONTINUE_EXISTING,
            CrossAppPlayRecorder.classifySamePackageTransition(
                sameTrack = true,
                prevFlushed = true,
                prevEverPlaying = true,
                prevLastEventAtMs = baseTimeMs,
                prevLastPositionMs = 90_000L,
                newEventTimeMs = baseTimeMs + 10 * 60_000L,
                newPositionMs = 90_000L,
                newIsPlaying = true
            )
        )

        // Played to 3:10 -> restarted from 0:00 while playing => START_EXPLICIT_REPLAY
        assertEquals(
            CrossAppPlayRecorder.TransitionDecision.START_EXPLICIT_REPLAY,
            CrossAppPlayRecorder.classifySamePackageTransition(
                sameTrack = true,
                prevFlushed = true,
                prevEverPlaying = true,
                prevLastEventAtMs = baseTimeMs,
                prevLastPositionMs = 190_000L,
                newEventTimeMs = baseTimeMs + 5_000L,
                newPositionMs = 0L,
                newIsPlaying = true
            )
        )

        // Different track => START_NEW
        assertEquals(
            CrossAppPlayRecorder.TransitionDecision.START_NEW,
            CrossAppPlayRecorder.classifySamePackageTransition(
                sameTrack = false,
                prevFlushed = true,
                prevEverPlaying = true,
                prevLastEventAtMs = baseTimeMs,
                prevLastPositionMs = 190_000L,
                newEventTimeMs = baseTimeMs + 5_000L,
                newPositionMs = 0L,
                newIsPlaying = true
            )
        )
    }
}
