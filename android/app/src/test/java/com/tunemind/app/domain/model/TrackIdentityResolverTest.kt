package com.tunemind.app.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackIdentityResolverTest {

    @Test
    fun producesDeterministicTmRecordingIdAcrossPlatformsForStudioRecording() {
        val spotify = TrackIdentityResolver.resolveCanonicalIdentity(
            spotifyUri = "spotify:track:5FG7Tl93LdH117jEKYl35v",
            title = "Essence (feat. Tems)",
            artist = "Wizkid"
        )
        val boomplay = TrackIdentityResolver.resolveCanonicalIdentity(
            title = "Essence",
            artist = "Wizkid feat. Tems"
        )
        assertTrue(spotify.recordingId.startsWith("tm_recording_"))
        assertEquals(spotify.recordingId, boomplay.recordingId)
        assertEquals(RecordingVersion.STUDIO, spotify.recordingVersion)
    }

    @Test
    fun keepsDistinctRecordingVersionsSeparate() {
        val studio = TrackIdentityResolver.resolveCanonicalRecordingId(title = "Hotel California", artist = "Eagles")
        val live = TrackIdentityResolver.resolveCanonicalRecordingId(title = "Hotel California (Live)", artist = "Eagles")
        val remix = TrackIdentityResolver.resolveCanonicalRecordingId(title = "Hotel California (Club Remix)", artist = "Eagles")
        val acoustic = TrackIdentityResolver.resolveCanonicalRecordingId(title = "Hotel California - Acoustic", artist = "Eagles")
        val remaster = TrackIdentityResolver.resolveCanonicalRecordingId(title = "Hotel California - 2013 Remaster", artist = "Eagles")
        val cover = TrackIdentityResolver.resolveCanonicalRecordingId(title = "Hotel California (Cover)", artist = "Eagles")

        val unique = setOf(studio, live, remix, acoustic, remaster, cover)
        assertEquals(6, unique.size)
    }

    @Test
    fun filtersOutUnknownOrGenericPlatformPlaceholders() {
        assertNull(TrackIdentityResolver.getReliablePlatformDisplayName("unknown_player"))
        assertNull(TrackIdentityResolver.getReliablePlatformDisplayName("Music Player"))
        assertNull(TrackIdentityResolver.getReliablePlatformDisplayName("Unknown"))
        assertEquals("Spotify", TrackIdentityResolver.getReliablePlatformDisplayName("Spotify Passive"))
        assertEquals("Boomplay", TrackIdentityResolver.getReliablePlatformDisplayName("com.afmobi.boomplay"))
        assertEquals("YouTube Music", TrackIdentityResolver.getReliablePlatformDisplayName("com.google.android.apps.youtube.music"))
    }
}
