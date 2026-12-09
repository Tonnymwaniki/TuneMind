package com.tunemind.app.domain.retention

import com.tunemind.app.domain.model.TrackIdentityResolver
import com.tunemind.app.domain.recommendation.AiRecommendationEntity
import com.tunemind.app.domain.wrap.WrapPlayRecord
import com.tunemind.app.domain.wrap.WrapVaultTransitionRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class RetentionEngineTest {

    private val utc = ZoneOffset.UTC
    private val todayDate = LocalDate.of(2026, 12, 10)
    private val todayNoonMs = todayDate.atTime(12, 0).toInstant(utc).toEpochMilli()

    private fun play(
        id: String,
        title: String,
        artist: String,
        daysAgo: Long = 0,
        hour: Int = 11,
        listenedMs: Long = 200_000L,
        wasSkipped: Boolean = false,
    ): WrapPlayRecord {
        val ts = todayDate.minusDays(daysAgo).atTime(hour, 15).toInstant(utc).toEpochMilli()
        val key = TrackIdentityResolver.resolveCanonicalRecordingId(title = title, artist = artist)
        return WrapPlayRecord(
            playId = id,
            canonicalSongKey = key,
            title = title,
            artist = artist,
            album = "Test Album",
            genre = "Afropop",
            sourcePackage = "com.spotify.music",
            sourceAppName = "Spotify",
            playedAtMs = ts,
            listenedMs = listenedMs,
            measuredPlaybackMs = listenedMs,
            trackDurationMs = 210_000L,
            completionRatio = 0.95f,
            wasSkipped = wasSkipped,
        )
    }

    // --- MODULE B: DAILY MUSIC INTELLIGENCE ---

    @Test
    fun dailyInsights_returnsEmptyForEmptyOrSkippedHistory() {
        assertTrue(DailyInsightEngine.generateDailyInsights(emptyList(), nowMs = todayNoonMs, zoneId = utc).isEmpty())
        val skippedOnly = listOf(play("s1", "Skip", "Artist", wasSkipped = true))
        assertTrue(DailyInsightEngine.generateDailyInsights(skippedOnly, nowMs = todayNoonMs, zoneId = utc).isEmpty())
    }

    @Test
    fun dailyInsights_detectsComebackYesterdayDeltaAndVaultFresh() {
        val plays = listOf(
            // Comeback song last played 48 days ago, returned today
            play("old1", "Suzanna", "Sauti Sol", daysAgo = 48, listenedMs = 240_000L),
            play("t1", "Suzanna", "Sauti Sol", daysAgo = 0, hour = 9, listenedMs = 240_000L),
            play("t2", "Suzanna", "Sauti Sol", daysAgo = 0, hour = 10, listenedMs = 240_000L),
            play("t3", "Midnight Groove", "Burna Boy", daysAgo = 0, hour = 11, listenedMs = 240_000L),
            // Yesterday had shorter listening time (2 min vs 12 min today)
            play("y1", "Yesterday Track", "Wizkid", daysAgo = 1, hour = 14, listenedMs = 120_000L),
        )
        val freshTransitions = listOf(
            WrapVaultTransitionRecord(
                recordingId = "rec_fresh_1",
                canonicalSongKey = "rec_fresh_1",
                title = "Midnight Groove",
                artist = "Burna Boy",
                fromState = "COOLING",
                toState = "FRESH",
                transitionedAtMs = todayNoonMs - 3_600_000L,
                freshnessAtTransition = 92,
                reasonCode = "GRADUATED_TO_FRESH",
            )
        )

        val insights = DailyInsightEngine.generateDailyInsights(
            allPlays = plays,
            recentVaultTransitions = freshTransitions,
            nowMs = todayNoonMs,
            zoneId = utc,
            maxInsights = 3,
        )
        assertTrue("Expected 1..3 daily insights", insights.size in 1..3)
        val ids = insights.map { it.templateId }.toSet()
        assertTrue(
            "Expected comeback or vault fresh or delta insight in top 3, got $ids",
            "daily_comeback" in ids || "daily_vault_fresh" in ids || "daily_vs_yesterday" in ids
        )
    }

    @Test
    fun dailyInsights_appliesRepetitionPenaltyToRecentlyShownTemplates() {
        val plays = listOf(
            play("old1", "Suzanna", "Sauti Sol", daysAgo = 50, listenedMs = 240_000L),
            play("t1", "Suzanna", "Sauti Sol", daysAgo = 0, hour = 8, listenedMs = 240_000L),
            play("t2", "Suzanna", "Sauti Sol", daysAgo = 0, hour = 9, listenedMs = 240_000L),
            play("t3", "New Gem", "New Artist", daysAgo = 0, hour = 10, listenedMs = 240_000L),
            play("y1", "Yesterday Song", "Old Artist", daysAgo = 1, hour = 15, listenedMs = 120_000L),
        )
        val firstPass = DailyInsightEngine.generateDailyInsights(plays, nowMs = todayNoonMs, zoneId = utc, maxInsights = 1)
        assertEquals(1, firstPass.size)
        val firstTemplate = firstPass.first().templateId

        val secondPass = DailyInsightEngine.generateDailyInsights(
            allPlays = plays,
            recentlyShownTemplateIds = setOf(firstTemplate),
            nowMs = todayNoonMs,
            zoneId = utc,
            maxInsights = 1,
        )
        assertEquals(1, secondPass.size)
        assertFalse(
            "Second pass should rotate away from recently shown template $firstTemplate",
            secondPass.first().templateId == firstTemplate
        )
    }

    // --- MODULE C: MUSIC TIME MACHINE ---

    @Test
    fun timeMachine_buildsAllSectionsAndDisclosesEarliestDateHonestly() {
        val plays = mutableListOf<WrapPlayRecord>()
        // 1. On This Day (Nov 10, 2026 = 30 days ago, same day-of-month 10)
        plays += play("otd1", "November Rain", "Guns N Roses", daysAgo = 30)
        // 2. One Week Ago (Dec 3, 2026 = 7 days ago)
        plays += play("w1", "Last Week Anthem", "Tems", daysAgo = 7)
        // 3. Forgotten Favourite (played 5 times 45-50 days ago, absent since)
        for (i in 0 until 5) {
            plays += play("ff$i", "Forgotten Hit", "Olamide", daysAgo = 45L + i)
        }
        // 4. Musical Comeback (played 60 days ago, returned 2 days ago)
        plays += play("cb_old", "Comeback Classic", "Sauti Sol", daysAgo = 60)
        plays += play("cb_new", "Comeback Classic", "Sauti Sol", daysAgo = 2)

        val report = MusicTimeMachineEngine.buildReport(plays, nowMs = todayNoonMs, zoneId = utc)
        assertNotNull(report.earliestObservedDateLabel)
        assertEquals(60, report.historySpanDays)
        assertTrue(report.onThisDay.any { it.title == "November Rain" })
        assertTrue(report.oneWeekAgo.any { it.title == "Last Week Anthem" })
        assertTrue(report.forgottenFavourites.any { it.title == "Forgotten Hit" })
        assertTrue(report.musicalComebacks.any { it.title == "Comeback Classic" })

        val randomMem = MusicTimeMachineEngine.randomMemory(plays, seed = 42L, zoneId = utc)
        assertNotNull(randomMem)

        val snapshot = MusicTimeMachineEngine.snapshotForDate(plays, todayDate.minusDays(7), zoneId = utc)
        assertNotNull(snapshot)
        assertEquals(1, snapshot?.totalPlays)
        assertEquals("Last Week Anthem", snapshot?.topSongs?.first()?.title)
    }

    @Test
    fun timeMachine_handlesEmptyHistoryGracefully() {
        val report = MusicTimeMachineEngine.buildReport(emptyList(), nowMs = todayNoonMs, zoneId = utc)
        assertNull(report.earliestObservedDateLabel)
        assertEquals(0, report.historySpanDays)
        assertTrue(report.onThisDay.isEmpty())
        assertNull(MusicTimeMachineEngine.randomMemory(emptyList(), seed = 1L, zoneId = utc))
    }

    // --- MODULE F: PERSONAL ARTIST JOURNEY ---

    @Test
    fun artistJourney_computesRankStreakMilestoneAnniversaryAndShareCard() {
        val plays = mutableListOf<WrapPlayRecord>()
        // 12 plays for Sauti Sol including 1 year ago + 3-day consecutive streak
        plays += play("ss_anniv", "Suzanna", "Sauti Sol", daysAgo = 370)
        for (i in 1..9) {
            plays += play("ss_bulk_$i", "Suzanna", "Sauti Sol", daysAgo = 20L + i)
        }
        plays += play("ss_s1", "Midnight Train", "Sauti Sol", daysAgo = 2)
        plays += play("ss_s2", "Midnight Train", "Sauti Sol", daysAgo = 1)
        plays += play("ss_s3", "Midnight Train", "Sauti Sol", daysAgo = 0)
        // Secondary artist with fewer plays
        plays += play("other_1", "Essence", "Wizkid", daysAgo = 3)

        val journey = ArtistJourneyEngine.buildJourney("Sauti Sol", plays, nowMs = todayNoonMs, zoneId = utc)
        assertNotNull(journey)
        journey!!
        assertEquals(13, journey.totalPlays)
        assertEquals(2, journey.uniqueSongs)
        assertEquals(1, journey.libraryRank)
        assertEquals("Suzanna", journey.favouriteSongTitle)
        assertTrue("Expected streak >= 3 days, got ${journey.longestStreakDays}", journey.longestStreakDays >= 3)
        assertEquals(10, journey.reachedMilestone)
        assertTrue(journey.hasOneYearAnniversary)

        val shareCard = ArtistJourneyEngine.buildMilestoneWrapCard(journey)
        assertTrue(shareCard.templateId.startsWith("artist_milestone_"))
        assertFalse("Must never claim global top % fan ranking", shareCard.narrative.contains("top 1%", ignoreCase = true))
    }

    // --- MODULE G: INTERACTIVE MUSIC DISCOVERY ---

    @Test
    fun discoveryReranker_changesOrderingBetweenFamiliarAndExploreAndSuppressesNotInterested() {
        val familiarPick = AiRecommendationEntity(
            id = "rec_1",
            title = "Core Favourite",
            artist = "Sauti Sol",
            category = "DOPAMINE_FLOW",
            subTier = "CORE_DOPAMINE",
            reason = "Matches your core energy",
            matchScorePercent = 90,
            isWildcard = false,
        )
        val wildcardPick = AiRecommendationEntity(
            id = "rec_2",
            title = "Deep Discovery",
            artist = "Fresh Indie Act",
            category = "NOVEL_EXPLORATION",
            subTier = "GLOBAL_WILDCARD",
            reason = "Fresh sonic territory",
            matchScorePercent = 82,
            isWildcard = true,
        )
        val dislikedPick = AiRecommendationEntity(
            id = "rec_3",
            title = "Skip Me Forever",
            artist = "Blocked Artist",
            category = "DOPAMINE_FLOW",
            subTier = "GENRE_PICK",
            reason = "Generic pick",
            matchScorePercent = 96,
            isWildcard = false,
        )

        val feedback = listOf(
            DiscoveryFeedbackEntity(
                feedbackId = "fb_1",
                userId = "u1",
                recordingId = TrackIdentityResolver.resolveCanonicalRecordingId(title = "Skip Me Forever", artist = "Blocked Artist"),
                title = "Skip Me Forever",
                artist = "Blocked Artist",
                feedbackType = ExplicitFeedbackType.NOT_INTERESTED.wireValue,
                discoveryMode = DiscoveryMode.BALANCED.wireValue,
                modelVersion = "for-you-v1",
                createdAtMs = todayNoonMs,
            )
        )

        val familiarRanked = DiscoveryPreferenceStore.rerankRecommendations(
            items = listOf(wildcardPick, dislikedPick, familiarPick),
            mode = DiscoveryMode.FAMILIAR,
            feedbackHistory = feedback,
        )
        assertEquals("Core Favourite", familiarRanked.first().title)
        assertFalse("NOT_INTERESTED track must be suppressed", familiarRanked.any { it.title == "Skip Me Forever" })

        val exploreRanked = DiscoveryPreferenceStore.rerankRecommendations(
            items = listOf(familiarPick, dislikedPick, wildcardPick),
            mode = DiscoveryMode.EXPLORE,
            feedbackHistory = feedback,
        )
        assertEquals("Deep Discovery", exploreRanked.first().title)
        assertFalse("NOT_INTERESTED track must be suppressed", exploreRanked.any { it.title == "Skip Me Forever" })
    }
}
