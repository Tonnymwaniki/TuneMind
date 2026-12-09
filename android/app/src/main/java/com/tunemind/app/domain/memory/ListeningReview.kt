package com.tunemind.app.domain.memory

import com.tunemind.app.data.local.ListeningHistoryDao
import com.tunemind.app.data.local.ListeningRank
import com.tunemind.app.data.local.ListeningFact
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import kotlin.math.ln

enum class ListeningPeriod(val label: String) {
    DAY("Day"), WEEK("Week"), MONTH("Month"), QUARTER("Quarter"), YEAR("Year"), HISTORY("History"), CUSTOM("Custom");

    fun dates(anchor: LocalDate, customFrom: LocalDate? = null, customTo: LocalDate? = null): Pair<LocalDate?, LocalDate> {
        val weekStart = anchor.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val monthStart = anchor.withDayOfMonth(1)
        val quarterStart = monthStart.minusMonths(((anchor.monthValue - 1) % 3).toLong())
        return when (this) {
            DAY -> anchor to anchor
            WEEK -> weekStart to weekStart.plusDays(6)
            MONTH -> monthStart to YearMonth.from(anchor).atEndOfMonth()
            QUARTER -> quarterStart to quarterStart.plusMonths(3).minusDays(1)
            YEAR -> anchor.withDayOfYear(1) to anchor.withDayOfYear(anchor.lengthOfYear())
            HISTORY -> null to anchor
            CUSTOM -> (customFrom ?: anchor) to (customTo ?: anchor)
        }
    }
}

data class ListeningRange(val startMs: Long, val endMs: Long) {
    companion object {
        fun of(first: LocalDate?, last: LocalDate, zone: ZoneId, now: Instant): ListeningRange {
            val start = first?.atStartOfDay(zone)?.toInstant()?.toEpochMilli() ?: 0L
            val end = minOf(last.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli(), now.toEpochMilli() + 1)
            return ListeningRange(start, maxOf(start, end))
        }
    }
}

data class ListeningBucket(val plays: Int = 0, val playbackMs: Long = 0) {
    operator fun plus(other: ListeningBucket) = ListeningBucket(plays + other.plays, playbackMs + other.playbackMs)
}

data class ListeningReview(
    val plays: Int,
    val playbackMs: Long,
    val knownDuration: Int,
    val measuredPlays: Int,
    val skipped: Int,
    val replays: Int,
    val first: LocalDate?,
    val last: LocalDate?,
    val longestGapDays: Long?,
    val days: Map<LocalDate, ListeningBucket>,
    val hours: List<ListeningBucket>,
    val weekdayHours: List<ListeningBucket>,
    val sources: Map<String, ListeningBucket>,
    val genres: Map<String, ListeningBucket>,
    val songs: Int,
    val artists: Int,
    val albums: Int,
    val songDiversity: Double?,
    val artistDiversity: Double?,
    val genreDiversity: Double?,
    val concentration: Double?,
    val longestStreak: Int,
    val bestWeek: ListeningBucket?,
    val bestMonth: ListeningBucket?,
    val currentFirstPlays: Int,
    val currentFirstArtists: Int
) {
    val activeDayAverageMs: Long? get() = days.size.takeIf { it > 0 && knownDuration > 0 }?.let { playbackMs / it }
    val averagePlayMs: Long? get() = knownDuration.takeIf { it > 0 }?.let { playbackMs / it }
    val peakHour: Int? get() = hours.indices.maxByOrNull { hours[it].plays }.takeIf { plays > 0 }
    val bestDay: Map.Entry<LocalDate, ListeningBucket>? get() = days.maxByOrNull { it.value.playbackMs }
}

class ListeningReviewRepository(private val dao: ListeningHistoryDao, val zone: ZoneId = ZoneId.systemDefault()) {
    suspend fun review(
        range: ListeningRange, source: String, recording: String = "",
        groupKind: String = "", groupKey: String = ""
    ): ListeningReview {
        val accumulator = ListeningReviewAccumulator(zone)
        var beforeMs = range.endMs
        var beforeId = ""
        while (true) {
            currentCoroutineContext().ensureActive()
            val rows = dao.facts(range.startMs, range.endMs, source, recording, beforeMs, beforeId, groupKind, groupKey)
            rows.forEach(accumulator::add)
            val last = rows.lastOrNull() ?: break
            if (rows.size < 500) break
            beforeMs = last.atMs
            beforeId = last.id
        }
        return accumulator.build(
            firstPlays = if (recording.isEmpty() && groupKey.isEmpty()) dao.discoveries(range.startMs, range.endMs, source, false) else 0,
            firstArtists = if (recording.isEmpty() && groupKey.isEmpty()) dao.discoveries(range.startMs, range.endMs, source, true) else 0
        )
    }

    suspend fun ranks(range: ListeningRange, source: String, dimension: String, byTime: Boolean, after: ListeningRank? = null, limit: Int = 50) =
        dao.ranks(range.startMs, range.endMs, source, dimension, byTime, after?.score, after?.tieValue, after?.itemKey, limit)

    suspend fun random(range: ListeningRange, source: String, dimension: String) =
        dao.ranks(range.startMs, range.endMs, source, dimension, false, null, null, null, 1, randomOrder = true).firstOrNull()

    suspend fun forgotten(range: ListeningRange, source: String, beforeMs: Long) =
        dao.ranks(range.startMs, range.endMs, source, "songs", false, null, null, null, 4, beforeMs, minimumPlays = 2)
}

/** Consumes a chronologically descending projection of the existing play ledger. */
internal class ListeningReviewAccumulator(private val zone: ZoneId) {
    private val days = sortedMapOf<LocalDate, ListeningBucket>()
    private val hours = MutableList(24) { ListeningBucket() }
    private val weekdayHours = MutableList(168) { ListeningBucket() }
    private val sources = mutableMapOf<String, ListeningBucket>()
    private val genres = mutableMapOf<String, ListeningBucket>()
    private val songCounts = mutableMapOf<String, Int>()
    private val artistCounts = mutableMapOf<String, Int>()
    private val albums = mutableSetOf<Pair<String, String>>()
    private val nextByRecording = mutableMapOf<String, Long>()
    private var plays = 0
    private var playbackMs = 0L
    private var knownDuration = 0
    private var measuredPlays = 0
    private var skipped = 0
    private var replays = 0

    fun add(fact: ListeningFact) {
        if (fact.skipped) {
            skipped++
            return
        }
        val time = Instant.ofEpochMilli(fact.atMs).atZone(zone)
        val day = time.toLocalDate()
        val playback = fact.estimatedMs?.coerceAtLeast(0)
        val bucket = ListeningBucket(1, playback ?: 0)
        days[day] = (days[day] ?: ListeningBucket()) + bucket
        hours[time.hour] += bucket
        val weekdayHour = (time.dayOfWeek.value - 1) * 24 + time.hour
        weekdayHours[weekdayHour] += bucket
        val source = fact.sourceLabel.ifBlank { fact.source.ifBlank { "Unknown player" } }
        sources[source] = (sources[source] ?: ListeningBucket()) + bucket
        fact.genre?.takeIf { it.isNotBlank() }?.let { genre ->
            genres[genre] = (genres[genre] ?: ListeningBucket()) + bucket
        }
        val key = fact.recordingKey
        songCounts[key] = (songCounts[key] ?: 0) + 1
        val artist = fact.artist.trim().lowercase()
        if (artist.isNotBlank() && artist != "unknown artist") artistCounts[artist] = (artistCounts[artist] ?: 0) + 1
        if (fact.album.isNotBlank()) albums.add(artist to fact.album.trim().lowercase())
        val following = nextByRecording.put(key, fact.atMs)
        if (following != null && following - fact.atMs in 1..1_800_000) replays++
        if (playback != null) knownDuration++
        if (fact.measuredMs != null) measuredPlays++
        plays++
        playbackMs += bucket.playbackMs
    }

    fun build(firstPlays: Int, firstArtists: Int): ListeningReview {
        val recordedDays = days.keys.toList()
        val gaps = recordedDays.zipWithNext { a, b -> ChronoUnit.DAYS.between(a, b) }
        var streak = 0
        var longest = 0
        var previous: LocalDate? = null
        val weeks = mutableMapOf<LocalDate, ListeningBucket>()
        val months = mutableMapOf<YearMonth, ListeningBucket>()
        for ((day, bucket) in days) {
            streak = if (previous?.plusDays(1) == day) streak + 1 else 1
            longest = maxOf(longest, streak)
            previous = day
            val week = day.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
            val month = YearMonth.from(day)
            weeks[week] = (weeks[week] ?: ListeningBucket()) + bucket
            months[month] = (months[month] ?: ListeningBucket()) + bucket
        }
        val concentration = plays.takeIf { it > 0 }?.let { total ->
            songCounts.values.sumOf { count -> (count.toDouble() / total).let { it * it } }
        }
        return ListeningReview(
            plays, playbackMs, knownDuration, measuredPlays, skipped, replays, recordedDays.firstOrNull(),
            recordedDays.lastOrNull(), gaps.maxOrNull(), days.toMap(), hours.toList(), weekdayHours.toList(),
            sources.toMap(), genres.toMap(), songCounts.size, artistCounts.size, albums.size,
            diversity(songCounts.values), diversity(artistCounts.values), diversity(genres.values.map { it.plays }),
            concentration, longest, weeks.values.maxByOrNull { it.playbackMs },
            months.values.maxByOrNull { it.playbackMs }, firstPlays, firstArtists
        )
    }

    private fun diversity(counts: Collection<Int>): Double? {
        val total = counts.sum()
        if (total == 0) return null
        if (counts.size == 1) return 0.0
        return -counts.sumOf { count ->
            val p = count.toDouble() / total
            p * ln(p)
        } / ln(counts.size.toDouble())
    }
}
