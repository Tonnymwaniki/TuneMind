package com.tunemind.app

import com.tunemind.app.domain.memory.ListeningPlayDeduplicator
import com.tunemind.app.domain.memory.OverallListeningStats
import com.tunemind.app.domain.memory.StatsTimeWindow
import com.tunemind.app.domain.memory.UnifiedPlayEvent
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.OffsetDateTime
import java.time.ZoneId

class ListeningPlayWindowTest {
    private val zone = ZoneId.of("America/New_York")

    @Test
    fun sevenDaysStartsAtLocalMidnightAcrossSpringForward() {
        val plays = listOf(
            event("2026-03-02T23:30:00-05:00"),
            event("2026-03-03T00:30:00-05:00"),
            event("2026-03-08T23:30:00-04:00"),
            event("2026-03-09T18:00:00-04:00")
        )
        val stats = ListeningPlayDeduplicator.buildWindowedStats(
            plays, OverallListeningStats(), StatsTimeWindow.SEVEN_DAYS,
            nowMs = instant("2026-03-09T10:00:00-04:00"), zone = zone
        )
        assertEquals(2, stats.totalVerifiedPlays)
        assertEquals(listOf(1, 0, 0, 0, 0, 1, 0), stats.chartBuckets.map { it.playCount })
    }

    @Test
    fun bothOccurrencesOfRepeatedLocalHourCountInSameDisplayedHour() {
        val plays = listOf(
            event("2026-11-01T01:30:00-04:00"),
            event("2026-11-01T01:30:00-05:00"),
            event("2026-11-01T04:00:00-05:00")
        )
        val stats = ListeningPlayDeduplicator.buildWindowedStats(
            plays, OverallListeningStats(), StatsTimeWindow.TODAY,
            nowMs = instant("2026-11-01T10:00:00-05:00"), zone = zone
        )
        assertEquals(3, stats.totalVerifiedPlays)
        assertEquals(2, stats.hourlyPlayCounts[1])
        assertEquals(listOf(2, 1, 0, 0, 0, 0), stats.chartBuckets.map { it.playCount })
    }

    private fun instant(value: String) = OffsetDateTime.parse(value).toInstant().toEpochMilli()

    private fun event(timestamp: String) = UnifiedPlayEvent(
        playId = timestamp,
        trackKey = "song|artist",
        title = "Song",
        artist = "Artist",
        album = null,
        albumArtUrl = null,
        spotifyUri = null,
        sourcePackage = "player",
        appDisplayName = "Player",
        playedAtMs = instant(timestamp),
        durationMs = 180_000,
        listenedMs = 30_000
    )
}
