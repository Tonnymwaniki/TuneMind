package com.tunemind.app.ui.screens

import com.tunemind.app.domain.memory.UnifiedPlayEvent
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Test

class HistoryReplayHoursTest {
    private fun play(time: String, provisional: Boolean = false) = UnifiedPlayEvent(
        playId = time, trackKey = "song", title = "Title", artist = "Artist",
        album = null, albumArtUrl = null, spotifyUri = null, sourcePackage = "player",
        appDisplayName = "Player", playedAtMs = Instant.parse(time).toEpochMilli(),
        durationMs = 180000L, listenedMs = 120000L, isProvisional = provisional
    )

    @Test fun localDayBoundariesAndProvisionalEvents() {
        val counts = replayHours(listOf(
            play("2026-12-27T20:59:59Z"), play("2026-12-27T21:00:00Z"),
            play("2026-12-27T21:59:00Z"), play("2026-12-28T20:59:59Z"),
            play("2026-12-28T21:00:00Z"), play("2026-12-28T10:00:00Z", true)
        ), LocalDate.parse("2026-12-28"), ZoneId.of("Africa/Nairobi"))
        assertEquals(24, counts.size)
        assertEquals(2, counts.first())
        assertEquals(1, counts.last())
        assertEquals(3, counts.sum())
    }

    @Test fun repeatedClockHourCombinesBothPlays() {
        val counts = replayHours(listOf(play("2026-11-01T05:15:00Z"), play("2026-11-01T06:15:00Z")),
            LocalDate.parse("2026-11-01"), ZoneId.of("America/New_York"))
        assertEquals(2, counts[1])
        assertEquals(2, counts.sum())
    }
}
