package com.tunemind.app.domain.memory

import com.tunemind.app.domain.model.RecordingVersion
import com.tunemind.app.domain.model.TrackIdentityResolver
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

private const val DAILY_REPLAY_LIMIT = 10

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

internal data class DailyReplaySummary(
    val date: LocalDate,
    val plays: Int,
    val listeningMs: Long,
    val topSongs: List<HistorySongSummary>,
    val topArtists: List<ArtistListeningStats>
)

internal fun summarizeRecentHistory(
    plays: List<UnifiedPlayEvent>,
    today: LocalDate,
    zone: ZoneId
): HistoryListeningSlice {
    val range = today.minusDays(6).startMs(zone) until today.plusDays(1).startMs(zone)
    return HistoryListeningSlice(
        summarizeSongs(plays.filter { it.playedAtMs in range })
            .sortedWith(compareByDescending<HistorySongSummary> { it.isPlaying }
                .thenByDescending { it.latest.playedAtMs }
                .thenBy { it.key })
    )
}

internal fun summarizeDailyReplay(
    plays: List<UnifiedPlayEvent>,
    today: LocalDate,
    zone: ZoneId
): List<DailyReplaySummary> {
    val yesterday = today.minusDays(1)
    val todayStart = today.startMs(zone)
    val yesterdayRange = yesterday.startMs(zone) until todayStart
    val todayRange = todayStart until today.plusDays(1).startMs(zone)
    val todayPlays = mutableListOf<UnifiedPlayEvent>()
    val yesterdayPlays = mutableListOf<UnifiedPlayEvent>()
    for (play in plays) {
        if (play.isProvisional) continue
        when (play.playedAtMs) {
            in todayRange -> todayPlays.add(play)
            in yesterdayRange -> yesterdayPlays.add(play)
        }
    }
    return listOf(summarizeReplayDay(today, todayPlays), summarizeReplayDay(yesterday, yesterdayPlays))
}

private fun summarizeReplayDay(date: LocalDate, plays: List<UnifiedPlayEvent>): DailyReplaySummary {
    val songs = summarizeSongs(plays)
    val artists = songs
        .filter { it.latest.artist.isNotBlank() && !it.latest.artist.trim().equals("Unknown Artist", ignoreCase = true) }
        .groupBy { it.latest.artist.trim().lowercase(Locale.ROOT) }
        .map { (_, artistSongs) ->
            ArtistListeningStats(
                artistName = artistSongs.maxBy { it.latest.playedAtMs }.latest.artist.trim(),
                playCount = artistSongs.sumOf { it.plays },
                listeningMs = artistSongs.sumOf { it.listeningMs },
                uniqueTrackCount = artistSongs.size
            )
        }
        .sortedWith(compareByDescending<ArtistListeningStats> { it.playCount }
            .thenByDescending { it.listeningMs }
            .thenBy { it.artistName.lowercase(Locale.ROOT) })
        .take(DAILY_REPLAY_LIMIT)
    return DailyReplaySummary(
        date = date,
        plays = plays.size,
        listeningMs = songs.sumOf { it.listeningMs },
        topSongs = songs.sortedWith(compareByDescending<HistorySongSummary> { it.plays }
            .thenByDescending { it.listeningMs }
            .thenByDescending { it.latest.playedAtMs }
            .thenBy { it.key })
            .take(DAILY_REPLAY_LIMIT),
        topArtists = artists
    )
}

private fun summarizeSongs(events: List<UnifiedPlayEvent>): List<HistorySongSummary> =
    events.groupBy { play ->
        val recording = TrackIdentityResolver.buildVersionAwareMatchKey(play.title, play.artist, play.album)
        if (recording.version == RecordingVersion.STUDIO || recording.version == RecordingVersion.UNKNOWN) {
            ListeningPlayDeduplicator.canonicalTrackKey(play.title, play.artist)
        } else recording.key
    }.map { (key, group) ->
        HistorySongSummary(
            key = key,
            latest = group.maxBy { it.playedAtMs },
            firstPlayedAtMs = group.minOf { it.playedAtMs },
            plays = group.size,
            listeningMs = group.sumOf { it.listenedMs.coerceAtLeast(0L) },
            isPlaying = group.any { it.isNowPlaying }
        )
    }

private fun LocalDate.startMs(zone: ZoneId): Long = atStartOfDay(zone).toInstant().toEpochMilli()

internal fun nextListeningMidnight(now: Instant, zone: ZoneId): Instant =
    now.atZone(zone).toLocalDate().plusDays(1).atStartOfDay(zone).toInstant()
