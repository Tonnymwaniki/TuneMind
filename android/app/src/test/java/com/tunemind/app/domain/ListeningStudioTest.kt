package com.tunemind.app.domain

import com.tunemind.app.data.local.ListeningFact
import com.tunemind.app.domain.event.ObservationEventType
import com.tunemind.app.domain.memory.ListeningRange
import com.tunemind.app.domain.memory.ListeningReviewAccumulator
import com.tunemind.app.domain.memory.SupportedPlayback
import com.tunemind.app.domain.memory.TasteCard
import com.tunemind.app.domain.model.PlaybackObservation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class ListeningStudioTest {
    @Test
    fun measuredPlaybackRequiresPlausibleMovementAndFreshSamples() {
        val first = PlaybackObservation(
            eventId = "start",
            observerSessionId = "observer",
            eventType = ObservationEventType.PLAYBACK_STATE_CHANGED,
            eventTimeMs = 1_000_000,
            sourcePackage = "test.player",
            trackId = "song",
            playbackStateCode = 3,
            positionMs = 15_000,
            playbackSpeed = 1f,
            positionUpdateElapsedRealtimeMs = 61_000
        )
        val paused = first.copy(
            eventId = "pause", eventTimeMs = 1_008_000, playbackStateCode = 2,
            positionMs = 23_000, positionUpdateElapsedRealtimeMs = 69_000
        )
        assertEquals(8_000L, SupportedPlayback.between(first, paused))
        assertEquals(0L, SupportedPlayback.between(first, paused.copy(positionMs = 115_000)))
        assertEquals(0L, SupportedPlayback.between(first, paused.copy(eventTimeMs = 1_058_000)))
        assertEquals(0L, SupportedPlayback.between(first, paused.copy(positionUpdateElapsedRealtimeMs = 61_000)))
        assertEquals(0L, SupportedPlayback.between(first, paused.copy(trackId = "other")))
    }

    @Test
    fun calendarUsesLocalDayBoundariesAndUnknownTimeStaysUnknown() {
        val zone = ZoneId.of("America/New_York")
        val day = LocalDate.of(2026, 3, 8)
        val range = ListeningRange.of(day, day, zone, Instant.parse("2026-03-10T00:00:00Z"))
        assertEquals(23L * 3_600_000, range.endMs - range.startMs)

        val earlier = ListeningFact(
            "a", "song-a", "Title", "Artist", "Album", "Jazz", "test.player", "Player",
            range.startMs - 100, estimatedMs = null, measuredMs = null, skipped = false
        )
        val next = earlier.copy(id = "b", atMs = range.startMs + 100, estimatedMs = 15_000, measuredMs = 8_000)
        val review = ListeningReviewAccumulator(zone).apply {
            add(next)
            add(earlier)
        }.build(firstPlays = 1, firstArtists = 1)
        assertEquals(listOf(day.minusDays(1), day), review.days.keys.toList())
        assertEquals(2, review.plays)
        assertEquals(15_000L, review.playbackMs)
        assertEquals(1, review.knownDuration)
        assertEquals(1, review.measuredPlays)
        assertEquals(1, review.replays)
        assertEquals(2, review.longestStreak)
    }

    @Test
    fun tasteCardExchangesOnlySupportedSelectionsAndMeasuresOverlap() {
        val own = setOf("Jazz", "Soul")
        val peer = setOf("Afrobeats", "Soul")
        assertEquals(own, TasteCard.decode(TasteCard.encode(own)))
        assertEquals(33, TasteCard.compare(own, peer))
        assertNull(TasteCard.decode("TuneMind taste card\nSoul, someone@example.com"))
        assertNull(TasteCard.compare(emptySet(), peer))
    }
}
