package com.tunemind.app.domain.wrap

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate
import java.time.Year
import java.time.YearMonth
import java.time.ZoneId

class WrapEngineTest {

    @Test
    fun `sunday wrap periods are exact 7 local days with zero overlap across DST`() {
        val nyZone = ZoneId.of("America/New_York")
        // Week containing US spring-forward DST (March 10, 2024)
        val w1 = WrapPeriodResolver.buildSundayWrapForStartDate(LocalDate.of(2024, 3, 10), nyZone)
        val w2 = WrapPeriodResolver.buildSundayWrapForStartDate(LocalDate.of(2024, 3, 17), nyZone)
        assertEquals(w1.endMs + 1L, w2.startMs)
        assertEquals("sunday:2024-03-10", w1.periodKey)
        assertEquals("sunday:2024-03-03", w1.previousPeriodKey)
    }

    @Test
    fun `monthly wrap handles leap year February 2024 accurately`() {
        val utc = ZoneId.of("UTC")
        val feb = WrapPeriodResolver.buildMonthlyWrap(YearMonth.of(2024, 2), utc)
        val mar = WrapPeriodResolver.buildMonthlyWrap(YearMonth.of(2024, 3), utc)
        assertEquals(feb.endMs + 1L, mar.startMs)
        assertTrue(feb.dateRangeLabel.contains("Feb 29, 2024"))
    }

    @Test
    fun `yearly wrap covers exact calendar year boundaries`() {
        val nairobi = ZoneId.of("Africa/Nairobi")
        val y2025 = WrapPeriodResolver.buildYearlyWrap(Year.of(2025), nairobi)
        val y2026 = WrapPeriodResolver.buildYearlyWrap(Year.of(2026), nairobi)
        assertEquals(y2025.endMs + 1L, y2026.startMs)
        assertEquals("yearly:2025", y2025.periodKey)
    }

    @Test
    fun `empty and insufficient listening history never fabricates stats or archetypes`() {
        val period = WrapPeriodResolver.buildSundayWrapForStartDate(LocalDate.of(2026, 12, 6), ZoneId.of("UTC"))
        val emptyStats = WrapStatisticsAggregator.aggregate(period, emptyList())
        assertEquals(0, emptyStats.totalPlays)
        assertFalse(emptyStats.dna.sufficientEvidence)
        assertNull(emptyStats.dna.archetype)
        assertTrue(WrapRelevanceEngine.selectStoryCards(emptyStats).isEmpty())
    }

    @Test
    fun `aggregator deduplicates plays, separates quick skips, and computes comebacks & vault cards`() {
        val utc = ZoneId.of("UTC")
        val period = WrapPeriodResolver.buildSundayWrapForStartDate(LocalDate.of(2026, 11, 29), utc)
        val base = period.startMs + 3_600_000L

        val plays = mutableListOf<WrapPlayRecord>()
        // Historical play 60 days earlier for Comeback test
        plays += WrapPlayRecord(
            playId = "old_1",
            canonicalSongKey = "rec_comeback",
            title = "Suzanna",
            artist = "Sauti Sol",
            album = "Midnight Train",
            genre = "Afropop",
            sourcePackage = "com.spotify.music",
            sourceAppName = "Spotify",
            playedAtMs = period.startMs - 60L * 86_400_000L,
            listenedMs = 210_000L,
            measuredPlaybackMs = 205_000L,
            trackDurationMs = 220_000L,
            completionRatio = 0.95f,
            wasSkipped = false,
        )

        // 12 verified plays + 1 duplicate ID + 2 quick skips in period across 2 platforms
        for (i in 0 until 12) {
            val isComeback = i == 0
            val title = if (isComeback) "Suzanna" else "Track ${i % 4}"
            val key = if (isComeback) "rec_comeback" else "rec_${i % 4}"
            val artist = if (isComeback) "Sauti Sol" else "Artist ${i % 3}"
            val app = if (i % 2 == 0) "Spotify" else "YouTube Music"
            val pkg = if (i % 2 == 0) "com.spotify.music" else "com.google.android.apps.youtube.music"
            plays += WrapPlayRecord(
                playId = "p_$i",
                canonicalSongKey = key,
                title = title,
                artist = artist,
                album = "Album ${i % 2}",
                genre = "Afrobeats",
                sourcePackage = pkg,
                sourceAppName = app,
                playedAtMs = base + i * 7_200_000L,
                listenedMs = 190_000L,
                measuredPlaybackMs = 185_000L,
                trackDurationMs = 200_000L,
                completionRatio = 0.95f,
                wasSkipped = false,
            )
        }
        // Duplicate playId must not double count
        plays += plays.last()
        // 2 quick skips must not inflate totalPlays, but must surface in mostSkippedSong
        for (s in 0 until 2) {
            plays += WrapPlayRecord(
                playId = "skip_$s",
                canonicalSongKey = "rec_skip",
                title = "Skipped Song",
                artist = "Skip Artist",
                album = "",
                genre = "",
                sourcePackage = "com.spotify.music",
                sourceAppName = "Spotify",
                playedAtMs = base + 90_000_000L + s * 10_000L,
                listenedMs = 8_000L,
                measuredPlaybackMs = 8_000L,
                trackDurationMs = 210_000L,
                completionRatio = 0.04f,
                wasSkipped = true,
            )
        }

        val vaultTransitions = listOf(
            WrapVaultTransitionRecord(
                recordingId = "rec_0",
                canonicalSongKey = "rec_0",
                title = "Track 0",
                artist = "Artist 0",
                fromState = "FRESH",
                toState = "RESTING",
                transitionedAtMs = base + 5_000L,
                freshnessAtTransition = 28,
                reasonCode = "EXPOSURE_THRESHOLD_REACHED",
            )
        )

        val stats = WrapStatisticsAggregator.aggregate(period, plays, vaultTransitions = vaultTransitions)
        assertEquals(12, stats.totalPlays)
        assertEquals("Skipped Song", stats.mostSkippedSong?.title)
        assertEquals(1, stats.comebacks.size)
        assertEquals("Suzanna", stats.comebacks.first().title)
        assertTrue(stats.comebacks.first().absenceDays >= 59)
        assertEquals(1, stats.vaultEnteredResting.size)
        assertEquals(2, stats.platforms.size)
        assertTrue(stats.dna.sufficientEvidence)
        assertNotNull(stats.dna.archetype)

        // Musical DNA determinism check
        val statsAgain = WrapStatisticsAggregator.aggregate(period, plays, vaultTransitions = vaultTransitions)
        assertEquals(stats.dna.fingerprintSeed, statsAgain.dna.fingerprintSeed)
        assertEquals(stats.dna.dimensionList(), statsAgain.dna.dimensionList())

        // Relevance engine selects balanced arc with Opening first and Summary last
        val story = WrapRelevanceEngine.selectStoryCards(stats)
        assertTrue(story.size in 6..10)
        assertEquals(WrapCardCategory.OPENING, story.first().category)
        assertEquals(WrapCardCategory.OUTRO, story.last().category)
    }

    @Test
    fun `privacy redactor hides durations, platforms, clock times, and excluded songs`() {
        val cards = listOf(
            WrapCard(
                templateId = "activity_total_time",
                category = WrapCardCategory.LISTENING_ACTIVITY,
                metricFamily = WrapMetricFamily.TOTAL_TIME,
                visualType = WrapVisualType.HERO_STAT,
                eyebrow = "TIME",
                headline = "Listening Time",
                heroValue = "140",
                heroUnit = "minutes",
                narrative = "You listened for 140 minutes.",
                containsDuration = true,
            ),
            WrapCard(
                templateId = "activity_peak_hour_clock",
                category = WrapCardCategory.LISTENING_ACTIVITY,
                metricFamily = WrapMetricFamily.ACTIVE_TIMING,
                visualType = WrapVisualType.CLOCK_24H,
                eyebrow = "CLOCK",
                headline = "11 PM",
                heroValue = "11 PM",
                narrative = "Late night",
                containsClockTime = true,
            ),
            WrapCard(
                templateId = "platform_distribution",
                category = WrapCardCategory.CROSS_PLATFORM,
                metricFamily = WrapMetricFamily.PLATFORM_SPLIT,
                visualType = WrapVisualType.PLATFORM_RINGS,
                eyebrow = "PLATFORMS",
                headline = "Spotify",
                heroValue = "80%",
                narrative = "Mostly Spotify",
                platformNameRef = "Spotify",
            ),
            WrapCard(
                templateId = "song_obsession",
                category = WrapCardCategory.SONG_RELATIONSHIPS,
                metricFamily = WrapMetricFamily.TOP_SONG,
                visualType = WrapVisualType.HERO_STAT,
                eyebrow = "TOP SONG",
                headline = "Secret Song",
                heroValue = "20",
                narrative = "Secret Song",
                songTitleRef = "Secret Song",
            ),
        )

        val redacted = WrapPrivacyRedactor.redactCards(
            cards,
            WrapSharePrivacyConfig(
                hideListeningDuration = true,
                hideListeningTimes = true,
                hidePlatformNames = true,
                hiddenSongs = setOf("Secret Song"),
            ),
        )
        assertEquals(1, redacted.size)
        assertEquals("••", redacted.first().heroValue)
        assertFalse(redacted.first().narrative.contains("140 minutes"))
    }

    @Test
    fun `sunday auto-update advances cleanly at Sunday midnight and catches up on Monday if offline`() {
        val nairobi = ZoneId.of("Africa/Nairobi")
        // Saturday 23:59 -> previous Sunday's completed week
        val satLateMs = LocalDate.of(2026, 12, 12).atTime(23, 59).atZone(nairobi).toInstant().toEpochMilli()
        // Sunday 00:01 -> immediately advances to the newly completed Dec 6..Dec 12 week
        val sunEarlyMs = LocalDate.of(2026, 12, 13).atTime(0, 1).atZone(nairobi).toInstant().toEpochMilli()

        val satWrap = WrapPeriodResolver.resolveLatestCompletedSundayWrap(satLateMs, nairobi)
        val sunWrap = WrapPeriodResolver.resolveLatestCompletedSundayWrap(sunEarlyMs, nairobi)

        assertEquals("sunday:2026-11-29", satWrap.periodKey)
        assertEquals("sunday:2026-12-06", sunWrap.periodKey)
        assertEquals(satWrap.endMs + 1L, sunWrap.startMs)

        // Worker notification scheduling: Sunday >= 9 AM fires, Monday catch-up fires if Sunday missed, never duplicates
        assertTrue(
            com.tunemind.app.sync.WeeklyShareDropWorker.shouldNotifySundayWrap(
                dayOfWeek = java.util.Calendar.SUNDAY,
                hourOfDay = 9,
                lastNotifiedWeekKey = "sunday:2026-11-29",
                currentWeekKey = "sunday:2026-12-06",
            )
        )
        assertTrue(
            com.tunemind.app.sync.WeeklyShareDropWorker.shouldNotifySundayWrap(
                dayOfWeek = java.util.Calendar.MONDAY,
                hourOfDay = 10,
                lastNotifiedWeekKey = "sunday:2026-11-29",
                currentWeekKey = "sunday:2026-12-06",
            )
        )
        assertFalse(
            com.tunemind.app.sync.WeeklyShareDropWorker.shouldNotifySundayWrap(
                dayOfWeek = java.util.Calendar.MONDAY,
                hourOfDay = 10,
                lastNotifiedWeekKey = "sunday:2026-12-06",
                currentWeekKey = "sunday:2026-12-06",
            )
        )
        assertFalse(
            com.tunemind.app.sync.WeeklyShareDropWorker.shouldNotifySundayWrap(
                dayOfWeek = java.util.Calendar.SUNDAY,
                hourOfDay = 23,
                lastNotifiedWeekKey = "sunday:2026-11-29",
                currentWeekKey = "sunday:2026-12-06",
            )
        )
    }

    @Test
    fun `next drop countdown locks every user to the exact same real Sunday, month-end, and year-end`() {
        val nairobi = ZoneId.of("Africa/Nairobi")
        // User A installs Wednesday Dec 9, User B installs Friday Dec 11 -> BOTH unlock together Sunday Dec 13 at 12:00 AM
        val wedMs = LocalDate.of(2026, 12, 9).atTime(14, 0).atZone(nairobi).toInstant().toEpochMilli()
        val friMs = LocalDate.of(2026, 12, 11).atTime(21, 0).atZone(nairobi).toInstant().toEpochMilli()

        val sunA = WrapPeriodResolver.resolveNextDropCountdown(WrapPeriodType.SUNDAY, wedMs, nairobi)
        val sunB = WrapPeriodResolver.resolveNextDropCountdown(WrapPeriodType.SUNDAY, friMs, nairobi)
        assertEquals(sunA.nextReleaseAtMs, sunB.nextReleaseAtMs)
        assertEquals("Dec 13, 2026 at 12:00 AM", sunA.releaseDateLabel)

        val monthDrop = WrapPeriodResolver.resolveNextDropCountdown(WrapPeriodType.MONTHLY, friMs, nairobi)
        assertEquals("Jan 1, 2027 at 12:00 AM", monthDrop.releaseDateLabel)

        val yearDrop = WrapPeriodResolver.resolveNextDropCountdown(WrapPeriodType.YEARLY, friMs, nairobi)
        assertEquals("Jan 1, 2027 at 12:00 AM", yearDrop.releaseDateLabel)
    }
}
