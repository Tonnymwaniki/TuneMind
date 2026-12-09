package com.tunemind.app.domain.retention

import com.tunemind.app.domain.wrap.WrapPlayRecord
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.random.Random

data class TimeMachineSongItem(
    val canonicalSongKey: String,
    val title: String,
    val artist: String,
    val plays: Int,
    val listenedMinutes: Int,
    val dateLabel: String,
    val detailNote: String,
)

data class HistoricalDateSnapshot(
    val dateLabel: String,
    val totalPlays: Int,
    val totalMinutes: Int,
    val topSongs: List<TimeMachineSongItem>,
    val topArtists: List<Pair<String, Int>>,
)

data class MusicTimeMachineReport(
    val earliestObservedDateLabel: String?,
    val historySpanDays: Int,
    val onThisDay: List<TimeMachineSongItem>,
    val oneWeekAgo: List<TimeMachineSongItem>,
    val oneMonthAgo: List<TimeMachineSongItem>,
    val forgottenFavourites: List<TimeMachineSongItem>,
    val musicalComebacks: List<TimeMachineSongItem>,
    val availableDates: List<LocalDate>,
)

/**
 * Deterministic Music Time Machine engine.
 *
 * Always discloses earliest observed TuneMind history and never claims lifetime absence
 * across observation gaps.
 */
object MusicTimeMachineEngine {
    const val DEFAULT_FORGOTTEN_MIN_PLAYS = 4
    const val DEFAULT_FORGOTTEN_ABSENCE_DAYS = 30
    const val DEFAULT_COMEBACK_MIN_GAP_DAYS = 30

    private val dateFmt = DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.ENGLISH)

    fun buildReport(
        allPlays: List<WrapPlayRecord>,
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
        forgottenMinPlays: Int = DEFAULT_FORGOTTEN_MIN_PLAYS,
        forgottenAbsenceDays: Int = DEFAULT_FORGOTTEN_ABSENCE_DAYS,
    ): MusicTimeMachineReport {
        val valid = allPlays.distinctBy { it.playId }.filterNot { it.wasSkipped }.sortedBy { it.playedAtMs }
        if (valid.isEmpty()) {
            return MusicTimeMachineReport(null, 0, emptyList(), emptyList(), emptyList(), emptyList(), emptyList(), emptyList())
        }

        val today = Instant.ofEpochMilli(nowMs).atZone(zoneId).toLocalDate()
        val earliestDate = Instant.ofEpochMilli(valid.first().playedAtMs).atZone(zoneId).toLocalDate()
        val spanDays = ChronoUnit.DAYS.between(earliestDate, today).toInt().coerceAtLeast(0)

        val playsWithDate = valid.map { it to Instant.ofEpochMilli(it.playedAtMs).atZone(zoneId).toLocalDate() }
        val availableDates = playsWithDate.map { it.second }.distinct().sortedDescending()

        // 1. On This Day (same calendar day-of-month >= 28 days earlier)
        val onThisDayPlays = playsWithDate.filter { (_, d) ->
            d.dayOfMonth == today.dayOfMonth && ChronoUnit.DAYS.between(d, today) >= 28
        }
        val onThisDay = summarizeSongs(onThisDayPlays) { d -> "Observed on ${d.format(dateFmt)}" }

        // 2. One Week Ago (7 days earlier)
        val targetWeekAgo = today.minusDays(7)
        val weekAgoPlays = playsWithDate.filter { (_, d) -> d == targetWeekAgo }
        val oneWeekAgo = summarizeSongs(weekAgoPlays) { d -> "7 days ago · ${d.format(dateFmt)}" }

        // 3. One Month Ago (+/- 1 day window around today.minusMonths(1))
        val targetMonthAgo = today.minusMonths(1)
        val monthAgoPlays = playsWithDate.filter { (_, d) ->
            kotlin.math.abs(ChronoUnit.DAYS.between(d, targetMonthAgo)) <= 1L && d != today
        }
        val oneMonthAgo = summarizeSongs(monthAgoPlays) { d -> "1 month ago · ${d.format(dateFmt)}" }

        // 4. Forgotten Favourites (frequently played historically, not observed recently)
        val bySong = playsWithDate.groupBy { it.first.canonicalSongKey }
        val forgotten = bySong.mapNotNull { (key, list) ->
            if (list.size < forgottenMinPlays) return@mapNotNull null
            val last = list.maxByOrNull { it.first.playedAtMs } ?: return@mapNotNull null
            val daysAgo = ChronoUnit.DAYS.between(last.second, today).toInt()
            if (daysAgo >= forgottenAbsenceDays) {
                TimeMachineSongItem(
                    canonicalSongKey = key,
                    title = last.first.title,
                    artist = last.first.artist.ifBlank { "Unknown Artist" },
                    plays = list.size,
                    listenedMinutes = (list.sumOf { it.first.listenedMs } / 60_000L).toInt(),
                    dateLabel = last.second.format(dateFmt),
                    detailNote = "${list.size} recorded plays · last observed $daysAgo days ago",
                )
            } else null
        }.sortedWith(compareByDescending<TimeMachineSongItem> { it.plays }.thenByDescending { it.listenedMinutes }).take(15)

        // 5. Musical Comebacks (played in last 14 days after >= 30 days gap in TuneMind history)
        val recentCutoff = today.minusDays(14)
        val comebacks = bySong.mapNotNull { (key, list) ->
            if (list.size < 2) return@mapNotNull null
            val sorted = list.sortedBy { it.first.playedAtMs }
            val latest = sorted.last()
            if (latest.second.isBefore(recentCutoff)) return@mapNotNull null
            var maxGap = 0
            for (i in sorted.lastIndex downTo 1) {
                val gap = ChronoUnit.DAYS.between(sorted[i - 1].second, sorted[i].second).toInt()
                if (sorted[i].second >= recentCutoff && gap >= DEFAULT_COMEBACK_MIN_GAP_DAYS) {
                    maxGap = maxOf(maxGap, gap)
                }
            }
            if (maxGap >= DEFAULT_COMEBACK_MIN_GAP_DAYS) {
                TimeMachineSongItem(
                    canonicalSongKey = key,
                    title = latest.first.title,
                    artist = latest.first.artist.ifBlank { "Unknown Artist" },
                    plays = list.size,
                    listenedMinutes = (list.sumOf { it.first.listenedMs } / 60_000L).toInt(),
                    dateLabel = latest.second.format(dateFmt),
                    detailNote = "Returned after $maxGap days in your TuneMind history",
                )
            } else null
        }.sortedByDescending { it.plays }.take(15)

        return MusicTimeMachineReport(
            earliestObservedDateLabel = earliestDate.format(dateFmt),
            historySpanDays = spanDays,
            onThisDay = onThisDay,
            oneWeekAgo = oneWeekAgo,
            oneMonthAgo = oneMonthAgo,
            forgottenFavourites = forgotten,
            musicalComebacks = comebacks,
            availableDates = availableDates,
        )
    }

    fun randomMemory(allPlays: List<WrapPlayRecord>, seed: Long = System.currentTimeMillis(), zoneId: ZoneId = ZoneId.systemDefault()): TimeMachineSongItem? {
        val valid = allPlays.distinctBy { it.playId }.filterNot { it.wasSkipped }
        if (valid.isEmpty()) return null
        val grouped = valid.groupBy { it.canonicalSongKey }.values.toList()
        val pick = grouped[Random(seed).nextInt(grouped.size)]
        val rep = pick.last()
        val firstDate = Instant.ofEpochMilli(pick.minOf { it.playedAtMs }).atZone(zoneId).toLocalDate()
        return TimeMachineSongItem(
            canonicalSongKey = rep.canonicalSongKey,
            title = rep.title,
            artist = rep.artist.ifBlank { "Unknown Artist" },
            plays = pick.size,
            listenedMinutes = (pick.sumOf { it.listenedMs } / 60_000L).toInt(),
            dateLabel = firstDate.format(dateFmt),
            detailNote = "First observed ${firstDate.format(dateFmt)} · ${pick.size} recorded plays",
        )
    }

    fun snapshotForDate(
        allPlays: List<WrapPlayRecord>,
        date: LocalDate,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): HistoricalDateSnapshot {
        val dayPlays = allPlays
            .distinctBy { it.playId }
            .filterNot { it.wasSkipped }
            .filter { Instant.ofEpochMilli(it.playedAtMs).atZone(zoneId).toLocalDate() == date }
        val topSongs = summarizeSongs(dayPlays.map { it to date }) { d -> d.format(dateFmt) }
        val topArtists = dayPlays
            .filter { it.artist.isNotBlank() && !it.artist.equals("Unknown Artist", ignoreCase = true) }
            .groupingBy { it.artist.trim() }
            .eachCount()
            .entries
            .sortedByDescending { it.value }
            .take(5)
            .map { it.key to it.value }
        return HistoricalDateSnapshot(
            dateLabel = date.format(dateFmt),
            totalPlays = dayPlays.size,
            totalMinutes = (dayPlays.sumOf { it.listenedMs } / 60_000L).toInt(),
            topSongs = topSongs,
            topArtists = topArtists,
        )
    }

    private fun summarizeSongs(
        items: List<Pair<WrapPlayRecord, LocalDate>>,
        noteBuilder: (LocalDate) -> String,
    ): List<TimeMachineSongItem> = items
        .groupBy { it.first.canonicalSongKey }
        .map { (key, list) ->
            val rep = list.last()
            TimeMachineSongItem(
                canonicalSongKey = key,
                title = rep.first.title,
                artist = rep.first.artist.ifBlank { "Unknown Artist" },
                plays = list.size,
                listenedMinutes = (list.sumOf { it.first.listenedMs } / 60_000L).toInt(),
                dateLabel = rep.second.format(dateFmt),
                detailNote = noteBuilder(rep.second),
            )
        }
        .sortedByDescending { it.plays }
        .take(12)
}
