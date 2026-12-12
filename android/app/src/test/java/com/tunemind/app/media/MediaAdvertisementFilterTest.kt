package com.tunemind.app.media

import com.tunemind.app.domain.event.ObservationEventType
import com.tunemind.app.domain.memory.ListeningPlayDeduplicator
import com.tunemind.app.domain.model.PlaybackObservation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaAdvertisementFilterTest {
    @Test fun recognizesProviderIdsAndReservedLabelsAcrossPlayers() {
        assertTrue(MediaAdvertisementFilter.matches("Sponsor campaign", "Brand", "com.spotify.music", "spotify:ad:123"))
        assertTrue(MediaAdvertisementFilter.matches("Advertisement!", "Unknown Artist", "com.example.player"))
        assertTrue(MediaAdvertisementFilter.matches("Publicité", "", "com.deezer.android"))
        assertTrue(MediaAdvertisementFilter.matches("Try Premium", "Spotify", "com.spotify.music"))
        assertFalse(MediaAdvertisementFilter.matches("Advertisement", "A real artist", "com.spotify.music", "spotify:track:abc"))
        assertFalse(MediaAdvertisementFilter.matches("Ad Break in Paris", "A real artist", "com.example.player"))
        assertFalse(MediaAdvertisementFilter.matches("Short intro", null, "com.example.player"))
    }

    @Test fun suppressesStaleFramesAndRecoversWhenTheNextSongArrives() {
        val gate = AdvertisementFilterState()
        assertFalse(gate.update(null, "First song", "Artist", "one", false))
        assertTrue(gate.update(true, null, null, null, false))
        assertTrue(gate.update(null, "First song", "Artist", "one", false))
        assertTrue(gate.update(null, "Advertisement", "Unknown Artist", null, true))
        assertTrue(gate.update(null, "Advertisement", "Sponsor", null, false))
        assertTrue(gate.update(null, null, null, null, false))
        assertFalse(gate.update(null, "Second song", "Artist", "two", false))
    }

    @Test fun aLegacyAdBreakDoesNotExtendTheSongOrAddAnAdPlay() {
        val start = 1_800_000_000_000L
        fun observation(offsetMs: Long, title: String, artist: String, positionMs: Long) = PlaybackObservation(
            eventId = "event-$offsetMs", observerSessionId = "session", sourcePackage = "com.spotify.music",
            eventType = ObservationEventType.PLAYBACK_STATE_CHANGED, eventTimeMs = start + offsetMs,
            trackTitle = title, trackArtist = artist, playbackStateCode = 3, positionMs = positionMs,
            durationMs = if (artist == "Spotify") 30_000L else 180_000L
        )
        val history = ListeningPlayDeduplicator.buildSnapshot(
            rawObservations = listOf(
                observation(0, "Real song", "Artist", 0),
                observation(30_000, "Real song", "Artist", 30_000),
                observation(31_000, "Try Premium", "Spotify", 0),
                observation(59_000, "Try Premium", "Spotify", 28_000)
            ), nowPlayingTitle = null, nowPlayingArtist = null, nowPlayingSourcePkg = null,
            isMusicPlayingNow = false, nowMs = start + 60_000
        )
        val play = history.cleanPlayHistory.single()
        assertEquals("Real song", play.title)
        assertEquals(31_000L, play.listenedMs)
        assertEquals(0, history.stats.skippedCount)
    }
}
