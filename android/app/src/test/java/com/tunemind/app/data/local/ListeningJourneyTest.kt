package com.tunemind.app.data.local

import com.tunemind.app.domain.execution.PlaylistTrackInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ListeningJourneyTest {
    private val tracks = listOf(
        PlaylistTrackInput("Start", "Artist", reason = "The starting point"),
        PlaylistTrackInput("Now", "Artist", reason = "The next step"),
        PlaylistTrackInput("Ending", "Artist")
    )
    private val journey = ListeningJourney("journey", "A listening journey", tracks, position = 1)

    @Test
    fun replaceKeepsEarlierTracksAndTheCursor() {
        val replacement = PlaylistTrackInput("New ending", "Another artist")
        val updated = journey.replaceUpcoming(2, 1, listOf(replacement))
        assertEquals(tracks.take(2) + replacement, updated?.tracks)
        assertEquals(tracks[1], updated?.nextTrack)
        assertEquals(1, updated?.position)
    }

    @Test
    fun replaceRejectsTheCurrentTrackDuplicatesAndOutOfBoundsEdits() {
        assertNull(journey.replaceUpcoming(1, 1, listOf(PlaylistTrackInput("New", "Artist"))))
        assertNull(journey.replaceUpcoming(2, 1, listOf(PlaylistTrackInput("START!", "Artist"))))
        assertNull(journey.replaceUpcoming(2, 2, listOf(PlaylistTrackInput("One"), PlaylistTrackInput("Two"))))
    }
}
