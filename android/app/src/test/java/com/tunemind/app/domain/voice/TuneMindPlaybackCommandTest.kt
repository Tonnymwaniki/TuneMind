package com.tunemind.app.domain.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TuneMindPlaybackCommandTest {
    @Test
    fun directPhoneAudioCommandKeepsTitleAndArtist() {
        assertEquals(
            TuneMindPlaybackCommand.PhoneAudio("Malaika", "Fadhili Williams"),
            TuneMindPlaybackCommand.parse("Hey TuneMind, play Malaika by Fadhili Williams from Phone Audio.")
        )
        assertEquals(TuneMindPlaybackCommand.PhoneAudio("Malaika", ""), TuneMindPlaybackCommand.parse("Play Malaika"))
    }

    @Test
    fun localLibraryPickRequiresAnExplicitSource() {
        assertEquals(TuneMindPlaybackCommand.PickPhoneAudio, TuneMindPlaybackCommand.parse("Play me a song from my phone files"))
        assertEquals(TuneMindPlaybackCommand.PickPhoneAudio, TuneMindPlaybackCommand.parse("Could you play something from my downloads?"))
        assertEquals(TuneMindPlaybackCommand.PickPhoneAudio, TuneMindPlaybackCommand.parse("Play phone audio"))
        assertEquals(TuneMindPlaybackCommand.ClarifySource, TuneMindPlaybackCommand.parse("Play for me a song from my log."))
        assertEquals(TuneMindPlaybackCommand.ClarifySource, TuneMindPlaybackCommand.parse("Play a song"))
    }

    @Test
    fun spotifyCommandIsARequestToOpenOrSearch() {
        assertEquals(TuneMindPlaybackCommand.Spotify(null), TuneMindPlaybackCommand.parse("Open Spotify."))
        assertEquals(TuneMindPlaybackCommand.Spotify("Malaika"), TuneMindPlaybackCommand.parse("Open Malaika in Spotify"))
    }

    @Test
    fun questionsAndQuotedCommandsDoNotTriggerPlayback() {
        assertNull(TuneMindPlaybackCommand.parse("What did I play today?"))
        assertNull(TuneMindPlaybackCommand.parse("Who are my top artists?"))
        assertNull(TuneMindPlaybackCommand.parse("She said play Malaika."))
        assertNull(TuneMindPlaybackCommand.parse("\"Open Spotify\""))
    }
}
