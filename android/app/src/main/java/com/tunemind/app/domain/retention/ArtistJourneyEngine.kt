package com.tunemind.app.domain.retention

import com.tunemind.app.domain.wrap.WrapCard
import com.tunemind.app.domain.wrap.WrapCardCategory
import com.tunemind.app.domain.wrap.WrapCardItem
import com.tunemind.app.domain.wrap.WrapMetricFamily
import com.tunemind.app.domain.wrap.WrapPlayRecord
import com.tunemind.app.domain.wrap.WrapVisualType
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

data class ArtistJourneyProfile(
    val artistKey: String,
    val artistName: String,
    val totalPlays: Int,
    val totalMinutes: Int,
    val uniqueSongs: Int,
    val firstObservedDateLabel: String,
    val lastObservedDateLabel: String,
    val daysSinceFirstListen: Int,
    val favouriteSongTitle: String?,
    val favouriteSongPlays: Int,
    val longestStreakDays: Int,
    val libraryRank: Int,
    val reachedMilestone: Int?,
    val hasOneYearAnniversary: Boolean,
    val topSongs: List<Pair<String, Int>>,
)

/**
 * Personal Artist Journey & Milestone Engine.
 *
 * Computes grounded personal artist statistics without claiming unauthorized global fan percentiles.
 */
object ArtistJourneyEngine {
    private val ARTIST_MILESTONES = listOf(10, 25, 50, 100, 250, 500, 1_000, 2_500)
    private val dateFmt = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.ENGLISH)

    fun normalizeArtistKey(name: String): String =
        name.trim().lowercase(Locale.ROOT).replace(Regex("""\s+"""), " ")

    private fun artistCredits(raw: String): Set<String> =
        raw.split(Regex("""(?i)\s*(?:,|&|\bfeat\.?\b|\bft\.?\b|\bx\b)\s*"""))
            .map { normalizeArtistKey(it) }
            .filter { it.isNotBlank() && it != "unknown artist" }
            .toSet()

    fun buildJourney(
        artistName: String,
        allPlays: List<WrapPlayRecord>,
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): ArtistJourneyProfile? {
        val targetKey = normalizeArtistKey(artistName)
        if (targetKey.isBlank()) return null

        val valid = allPlays.distinctBy { it.playId }.filterNot { it.wasSkipped }.sortedBy { it.playedAtMs }
        val artistPlays = valid.filter { p ->
            val norm = normalizeArtistKey(p.artist)
            norm == targetKey || targetKey in artistCredits(p.artist)
        }
        if (artistPlays.isEmpty()) return null

        // Library rank among all artists in user's personal archive
        val artistCounts = valid
            .filter { it.artist.isNotBlank() && !it.artist.equals("Unknown Artist", ignoreCase = true) }
            .groupingBy { normalizeArtistKey(it.artist) }
            .eachCount()
            .entries
            .sortedByDescending { it.value }
        val rank = (artistCounts.indexOfFirst { it.key == targetKey }.takeIf { it >= 0 } ?: artistCounts.size) + 1

        val firstDate = Instant.ofEpochMilli(artistPlays.first().playedAtMs).atZone(zoneId).toLocalDate()
        val lastDate = Instant.ofEpochMilli(artistPlays.last().playedAtMs).atZone(zoneId).toLocalDate()
        val today = Instant.ofEpochMilli(nowMs).atZone(zoneId).toLocalDate()
        val daysSinceFirst = ChronoUnit.DAYS.between(firstDate, today).toInt().coerceAtLeast(0)

        val bySong = artistPlays.groupBy { it.canonicalSongKey }
            .map { (_, list) -> list.last().title to list.size }
            .sortedByDescending { it.second }

        val activeDates = artistPlays
            .map { Instant.ofEpochMilli(it.playedAtMs).atZone(zoneId).toLocalDate() }
            .distinct()
            .sorted()
        var bestStreak = 1
        var cur = 1
        for (i in 1 until activeDates.size) {
            if (ChronoUnit.DAYS.between(activeDates[i - 1], activeDates[i]) == 1L) {
                cur++
                if (cur > bestStreak) bestStreak = cur
            } else cur = 1
        }

        val totalPlays = artistPlays.size
        val milestone = ARTIST_MILESTONES.lastOrNull { totalPlays >= it }

        return ArtistJourneyProfile(
            artistKey = targetKey,
            artistName = artistName.trim(),
            totalPlays = totalPlays,
            totalMinutes = (artistPlays.sumOf { it.listenedMs } / 60_000L).toInt(),
            uniqueSongs = bySong.size,
            firstObservedDateLabel = firstDate.format(dateFmt),
            lastObservedDateLabel = lastDate.format(dateFmt),
            daysSinceFirstListen = daysSinceFirst,
            favouriteSongTitle = bySong.firstOrNull()?.first,
            favouriteSongPlays = bySong.firstOrNull()?.second ?: 0,
            longestStreakDays = bestStreak,
            libraryRank = rank,
            reachedMilestone = milestone,
            hasOneYearAnniversary = daysSinceFirst >= 365,
            topSongs = bySong.take(8),
        )
    }

    /** Reuses WrapCard + WrapShareExporter for optional shareable Artist Milestone cards. */
    fun buildMilestoneWrapCard(profile: ArtistJourneyProfile): WrapCard {
        val headline = when {
            profile.hasOneYearAnniversary -> "One year with ${profile.artistName}"
            profile.reachedMilestone != null -> "${profile.reachedMilestone} observed plays of ${profile.artistName}"
            else -> "${profile.artistName} · #${profile.libraryRank} in your library"
        }
        val narrative = buildString {
            append("Since ${profile.firstObservedDateLabel}, TuneMind recorded ${profile.totalPlays} plays ")
            append("(${profile.totalMinutes} min) across ${profile.uniqueSongs} unique songs.")
            profile.favouriteSongTitle?.let { append(" Favourite: $it (${profile.favouriteSongPlays} plays).") }
        }
        return WrapCard(
            templateId = "artist_milestone_${profile.artistKey.hashCode()}",
            category = WrapCardCategory.ARTIST_RELATIONSHIPS,
            metricFamily = WrapMetricFamily.RECORD_MILESTONE,
            visualType = WrapVisualType.MILESTONE_BADGE,
            eyebrow = "ARTIST JOURNEY",
            headline = headline,
            heroValue = "${profile.totalPlays}",
            heroUnit = "observed plays",
            narrative = narrative,
            footnote = "Personal TuneMind Archive · Rank #${profile.libraryRank} in your library",
            accentHex = "#F59E0B",
            items = profile.topSongs.take(3).mapIndexed { i, (t, c) ->
                WrapCardItem("${i + 1}. $t", profile.artistName, "$c plays", c.toDouble())
            },
            artistNameRef = profile.artistName,
            containsDuration = true,
        )
    }
}
