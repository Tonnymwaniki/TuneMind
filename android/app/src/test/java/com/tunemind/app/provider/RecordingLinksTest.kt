package com.tunemind.app.provider

import org.junit.Assert.*
import org.junit.Test

class RecordingLinksTest {
    @Test fun followsPlayerAtTapTime() {
        val links = listOf("https://open.spotify.com/search/abc","https://music.apple.com/ke/song/example/123")
        assertEquals(links.last(), RecordingLinks.forPlayer("com.apple.android.music", links))
        assertTrue(RecordingLinks.search(RecordingLinks.forPlayer("com.spotify.music", links)!!))
        assertNull(RecordingLinks.forPlayer("unknown", links))
    }
    @Test fun rejectsUnsafeLinksFromHistory() {
        val links = listOf("http://open.spotify.com/track/x","https://open.spotify.com@other.org/",
            "https://open.spotify.com.example.com/", "file:///data", "https://127.0.0.1/")
        assertNull(RecordingLinks.forPlayer("com.spotify.music", links))
    }
}
