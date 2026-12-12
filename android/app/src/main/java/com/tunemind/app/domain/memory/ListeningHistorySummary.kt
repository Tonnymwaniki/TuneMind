package com.tunemind.app.domain.memory

import com.tunemind.app.domain.model.RecordingVersion
import com.tunemind.app.domain.model.TrackIdentityResolver
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

internal data class HistorySongSummary(
    val key: String,
    val latest: UnifiedPlayEvent,
    val firstPlayedAtMs: Long,
    val plays: Int,
    val listeningMs: Long,
    val isPlaying: Boolean
)

internal data class HistoryListeningSlice(val songs: List<HistorySongSummary>) {
    val plays: Int get() = songs.sumOf { it.plays }
    val listeningMs: Long get() = songs.sumOf { it.listeningMs }
}

internal data class RecentListeningHistory(
    val recent: HistoryListeningSlice,
    val today: HistoryListeningSlice,
    val yesterday: HistoryListeningSlice
)

internal fun summarizeRecentHistory(
    plays: List<UnifiedPlayEvent>,
    today: LocalDate,
    zone: ZoneId
): RecentListeningHistory {
    fun startOf(day: LocalDate): Long = day.atStartOfDay(zone).toInstant().toEpochMilli()
    val weekStart = startOf(today.minusDays(6))
    val yesterdayStart = startOf(today.minusDays(1))
    val todayStart = startOf(today)
    val tomorrowStart = startOf(today.plusDays(1))
    val recent = plays.filter { it.playedAtMs in weekStart until tomorrowStart }

    fun summarize(events: List<UnifiedPlayEvent>): HistoryListeningSlice {
        val groups = events.groupBy { play ->
            val recording = TrackIdentityResolver.buildVersionAwareMatchKey(play.title, play.artist, play.album)
            if (recording.version == RecordingVersion.STUDIO || recording.version == RecordingVersion.UNKNOWN) {
                ListeningPlayDeduplicator.canonicalTrackKey(play.title, play.artist)
            } else recording.key
        }
        return HistoryListeningSlice(groups.map { (key, group) ->
            HistorySongSummary(
                key = key,
                latest = group.maxBy { it.playedAtMs },
                firstPlayedAtMs = group.minOf { it.playedAtMs },
                plays = group.size,
                listeningMs = group.sumOf { it.listenedMs.coerceAtLeast(0L) },
                isPlaying = group.any { it.isNowPlaying }
            )
        }.sortedWith(compareByDescending<HistorySongSummary> { it.isPlaying }
            .thenByDescending { it.latest.playedAtMs }
            .thenBy { it.key }))
    }

    return RecentListeningHistory(
        recent = summarize(recent),
        today = summarize(recent.filter { it.playedAtMs >= todayStart }),
        yesterday = summarize(recent.filter { it.playedAtMs in yesterdayStart until todayStart })
    )
}

internal fun nextListeningMidnight(now: Instant, zone: ZoneId): Instant =
    now.atZone(zone).toLocalDate().plusDays(1).atStartOfDay(zone).toInstant()
