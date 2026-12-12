package com.tunemind.app.domain

import com.tunemind.app.domain.memory.UnifiedPlayEvent
import com.tunemind.app.domain.memory.nextListeningMidnight
import com.tunemind.app.domain.memory.summarizeRecentHistory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

class DailyReplayHistoryTest {
    private val nairobi = ZoneId.of("Africa/Nairobi")

    private fun play(id: String, at: String, title: String = "Midnight", artist: String = "Artist", player: String = "player") =
        UnifiedPlayEvent(id, "", title, artist, null, null, null, player, player, Instant.parse(at).toEpochMilli(), 180_000L, 60_000L)

    @Test fun replayRollsAcrossLocalMidnightAndYearBoundary() {
        val events = listOf(
            play("older", "2026-12-30T12:00:00Z"),
            play("before", "2026-12-31T20:59:59Z"),
            play("after", "2026-12-31T21:00:00Z")
        )
        val midnight = nextListeningMidnight(Instant.parse("2026-12-31T20:59:59Z"), nairobi)
        assertEquals(Instant.parse("2026-12-31T21:00:00Z"), midnight)
        val result = summarizeRecentHistory(events, LocalDate.of(2027, 1, 1), nairobi)
        assertEquals("after", result.today.songs.single().latest.playId)
        assertEquals("before", result.yesterday.songs.single().latest.playId)
        val next = summarizeRecentHistory(events, LocalDate.of(2027, 1, 2), nairobi)
        assertTrue(next.today.songs.isEmpty())
        assertEquals("after", next.yesterday.songs.single().latest.playId)
    }

    @Test fun replayGroupsDifferentPlayerPlaysAndKeepsDistinctRecordings() {
        val result = summarizeRecentHistory(listOf(
            play("one", "2026-12-12T08:00:00Z", player = "Spotify"),
            play("two", "2026-12-12T10:00:00Z", player = "Boomplay"),
            play("live", "2026-12-12T11:00:00Z", title = "Midnight (Live)"),
            play("cover", "2026-12-12T12:00:00Z", artist = "Other Artist"),
            play("archived", "2026-12-01T10:00:00Z")
        ), LocalDate.of(2026, 12, 12), nairobi)
        assertEquals(4, result.today.plays)
        assertEquals(3, result.today.songs.size)
        assertEquals(4, result.recent.plays)
        val repeated = result.today.songs.single { it.plays == 2 }
        assertEquals("two", repeated.latest.playId)
        assertEquals(120_000L, repeated.listeningMs)
    }

    @Test fun nextDayUsesCalendarMidnightOnDaylightSavingChanges() {
        val zone = ZoneId.of("America/New_York")
        val start = LocalDate.of(2026, 3, 8).atStartOfDay(zone).toInstant()
        assertEquals(23L, Duration.between(start, nextListeningMidnight(start, zone)).toHours())
    }
}
