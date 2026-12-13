package com.tunemind.app.domain

import com.tunemind.app.domain.memory.UnifiedPlayEvent
import com.tunemind.app.domain.memory.nextListeningMidnight
import com.tunemind.app.domain.memory.summarizeDailyReplay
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
            play("last-week", "2026-12-26T12:00:00Z"),
            play("two-days-back", "2026-12-30T12:00:00Z"),
            play("before", "2026-12-31T20:59:59Z"),
            play("after", "2026-12-31T21:00:00Z")
        )
        val midnight = nextListeningMidnight(Instant.parse("2026-12-31T20:59:59Z"), nairobi)
        assertEquals(Instant.parse("2026-12-31T21:00:00Z"), midnight)
        val result = summarizeDailyReplay(events, LocalDate.of(2027, 1, 1), nairobi)
        assertEquals(listOf(LocalDate.of(2027, 1, 1), LocalDate.of(2026, 12, 31)), result.map { it.date })
        assertEquals(listOf("after", "before"), result.map { it.topSongs.single().latest.playId })
        assertEquals(2, result.sumOf { it.plays })
        val (nextToday, nextYesterday) = summarizeDailyReplay(events, LocalDate.of(2027, 1, 2), nairobi)
        assertTrue(nextToday.topSongs.isEmpty())
        assertTrue(nextToday.topArtists.isEmpty())
        assertEquals("after", nextYesterday.topSongs.single().latest.playId)
        assertEquals(1, nextYesterday.topArtists.single().playCount)
    }

    @Test fun replayGroupsDifferentPlayerPlaysAndKeepsDistinctRecordings() {
        val events = listOf(
            play("one", "2026-12-12T08:00:00Z", player = "Spotify"),
            play("two", "2026-12-12T10:00:00Z", artist = "ARTIST", player = "Boomplay"),
            play("live", "2026-12-12T11:00:00Z", title = "Midnight (Live)"),
            play("cover", "2026-12-12T12:00:00Z", artist = "Other Artist"),
            play("archived", "2026-12-01T10:00:00Z")
        )
        val date = LocalDate.of(2026, 12, 12)
        val result = summarizeDailyReplay(events, date, nairobi).first()
        assertEquals(4, result.plays)
        assertEquals(3, result.topSongs.size)
        assertEquals(4, summarizeRecentHistory(events, date, nairobi).plays)
        val repeated = result.topSongs.first()
        assertEquals(2, repeated.plays)
        assertEquals("two", repeated.latest.playId)
        assertEquals(120_000L, repeated.listeningMs)
        assertEquals(3, result.topArtists.first().playCount)
        assertEquals(2, result.topArtists.first().uniqueTrackCount)
    }

    @Test fun eachDayLimitsSongsAndArtistsToTenAfterCountingAllPlays() {
        val events = (11..12).flatMap { day ->
            val time = "2026-12-${day}T08:00:00Z"
            (1..30).map { play("$day-$it", time, "Song $it", "Artist $it") } + listOf(
                play("$day-repeat", time, "Song 30", "Artist 30", "Other player"),
                play("$day-second-song", time, "Another song", "artist 30"),
                play("$day-unknown", time, "Uncredited song", "Unknown Artist")
            )
        } + play("tomorrow", "2026-12-12T21:00:00Z", "Future song", "Future artist")
        val days = summarizeDailyReplay(events, LocalDate.of(2026, 12, 12), nairobi)

        for (day in days) {
            assertEquals(33, day.plays)
            assertEquals(33 * 60_000L, day.listeningMs)
            assertEquals(10, day.topSongs.size)
            assertEquals(10, day.topArtists.size)
            assertEquals("Song 30", day.topSongs.first().latest.title)
            assertEquals(2, day.topSongs.first().plays)
            assertTrue(day.topSongs.none { it.latest.title == "Future song" })
            assertTrue(day.topArtists.first().artistName.equals("Artist 30", ignoreCase = true))
            assertEquals(3, day.topArtists.first().playCount)
            assertEquals(2, day.topArtists.first().uniqueTrackCount)
            assertTrue(day.topArtists.none { it.artistName == "Unknown Artist" })
        }
    }

    @Test fun nextDayUsesCalendarMidnightOnDaylightSavingChanges() {
        val zone = ZoneId.of("America/New_York")
        val start = LocalDate.of(2026, 3, 8).atStartOfDay(zone).toInstant()
        assertEquals(23L, Duration.between(start, nextListeningMidnight(start, zone)).toHours())
    }

    @Test fun replayOnlyRanksRecordedPlays() {
        val nowPlaying = play("preview", "2026-12-12T07:00:00Z")
            .copy(isNowPlaying = true, isProvisional = true)
        val confirmed = play("recorded", "2026-12-12T08:00:00Z").copy(isNowPlaying = true)
        val (today, yesterday) = summarizeDailyReplay(
            listOf(nowPlaying, confirmed), LocalDate.of(2026, 12, 12), nairobi
        )
        assertEquals(1, today.plays)
        assertEquals(1, today.topArtists.single().playCount)
        assertEquals("recorded", today.topSongs.single().latest.playId)
        assertTrue(today.topSongs.single().isPlaying)
        assertTrue(yesterday.topSongs.isEmpty())
    }
}
