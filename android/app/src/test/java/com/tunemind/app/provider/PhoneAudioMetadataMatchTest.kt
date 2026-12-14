package com.tunemind.app.provider

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PhoneAudioMetadataMatchTest {
    @Test
    fun normalizesPunctuationAndAccentsForNamedSongs() {
        val matcher = PhoneAudioMetadataMatch("Café Azul", "Iona Vale")
        assertEquals(PhoneAudioMetadataMatch.Quality.EXACT, matcher.score("cafe_azul", "IONA VALE"))
        assertNull(matcher.score("Cafe Azul", "Different Artist"))
    }

    @Test
    fun findsAnArtistInTagsOrFilenameMetadata() {
        val matcher = PhoneAudioMetadataMatch("", "Iona Vale")
        assertEquals(PhoneAudioMetadataMatch.Quality.EXACT, matcher.score("Velvet Dawn", "Iona Vale"))
        assertEquals(PhoneAudioMetadataMatch.Quality.PARTIAL, matcher.score("Iona_Vale_Velvet_Dawn", "<unknown>"))
        assertNull(matcher.score("Song About Iona Vale", "Different Artist"))
        assertNull(matcher.score("Vale Iona", ""))
    }

    @Test
    fun distinguishesFilenameMatchesFromSpellingSuggestions() {
        val matcher = PhoneAudioMetadataMatch("velvet dawn", "")
        assertEquals(PhoneAudioMetadataMatch.Quality.PARTIAL, matcher.score("Iona Vale - Velvet Dawn remaster", ""))
        assertEquals(PhoneAudioMetadataMatch.Quality.SUGGESTION, matcher.score("Vevet Dawn", ""))
        assertNull(matcher.score("Velvet Blue", ""))
        assertNull(PhoneAudioMetadataMatch("???", "").score("Velvet Dawn", "Iona Vale"))
    }
}
