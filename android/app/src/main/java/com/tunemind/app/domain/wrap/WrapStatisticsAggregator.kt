package com.tunemind.app.domain.wrap

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.roundToInt

data class WrapPlayRecord(
    val playId: String,
    val canonicalSongKey: String,
    val title: String,
    val artist: String,
    val album: String,
    val genre: String,
    val sourcePackage: String,
    val sourceAppName: String,
    val playedAtMs: Long,
    val listenedMs: Long,
    val measuredPlaybackMs: Long?,
    val trackDurationMs: Long,
    val completionRatio: Float,
    val wasSkipped: Boolean,
)

data class WrapVaultStateRecord(
    val recordingId: String,
    val canonicalSongKey: String,
    val title: String,
    val artist: String,
    val currentState: String, // "FRESH" or "RESTING"
    val freshnessScore: Int,
    val exposureLoad: Double,
    val recoveryProgress: Double,
    val enteredCurrentStateAtMs: Long,
    val lastPlayedAtMs: Long,
)

data class WrapVaultTransitionRecord(
    val recordingId: String,
    val canonicalSongKey: String,
    val title: String,
    val artist: String,
    val fromState: String,
    val toState: String,
    val transitionedAtMs: Long,
    val freshnessAtTransition: Int,
    val reasonCode: String,
)

data class RankedEntityStat(
    val key: String,
    val title: String,
    val subtitle: String,
    val plays: Int,
    val listenedMs: Long,
    val completedPlays: Int = 0,
    val skippedPlays: Int = 0,
    val replayCount: Int = 0,
    val distinctDays: Int = 0,
    val prevPlays: Int = 0,
    val platforms: Set<String> = emptySet(),
    val firstSeenInHistoryMs: Long = 0L,
) {
    val deltaPlays: Int get() = plays - prevPlays
    val minutes: Int get() = (listenedMs / 60_000L).toInt()
}

data class ComebackStat(
    val canonicalSongKey: String,
    val title: String,
    val artist: String,
    val absenceDays: Int,
    val playsInPeriod: Int,
    val returnedAtMs: Long,
)

data class PlatformStat(
    val packageName: String,
    val displayName: String,
    val plays: Int,
    val listenedMs: Long,
    val prevPlays: Int,
    val morningPlays: Int,
    val nightPlays: Int,
) {
    val minutes: Int get() = (listenedMs / 60_000L).toInt()
}

data class WrapAggregatedStats(
    val period: WrapPeriod,
    val totalPlays: Int,
    val totalListenedMs: Long,
    val totalMeasuredMs: Long,
    val prevTotalPlays: Int,
    val prevTotalListenedMs: Long,
    val uniqueSongs: Int,
    val uniqueArtists: Int,
    val uniqueAlbums: Int,
    val uniqueGenres: Int,
    val totalDaysInPeriod: Int,
    val activeDaysCount: Int,
    val avgDailyMinutes: Double,
    val dailyMinutesSeries: List<Pair<String, Double>>, // label -> minutes
    val hourlyPlayCounts: IntArray, // size 24
    val peakDayLabel: String?,
    val peakDayMinutes: Int,
    val peakDayPlays: Int,
    val peakHour: Int?,
    val peakHourPlays: Int,
    val morningPlays: Int, // 05:00..11:59
    val eveningNightPlays: Int, // 18:00..04:59
    val weekdayPlays: Int,
    val weekendPlays: Int,
    val sessionCount: Int,
    val longestSessionMinutes: Int,
    val averageSessionMinutes: Double,
    val topSongs: List<RankedEntityStat>,
    val topSongsByDuration: List<RankedEntityStat>,
    val mostReplayedSong: RankedEntityStat?,
    val mostCompletedSong: RankedEntityStat?,
    val mostSkippedSong: RankedEntityStat?,
    val unforgettableSong: RankedEntityStat?,
    val biggestRisingSong: RankedEntityStat?,
    val biggestDroppingSong: RankedEntityStat?,
    val newestFavouriteSong: RankedEntityStat?,
    val firstSongObserved: WrapPlayRecord?,
    val lastSongObserved: WrapPlayRecord?,
    val topArtists: List<RankedEntityStat>,
    val topArtistsByDuration: List<RankedEntityStat>,
    val topArtistSharePct: Int,
    val topThreeArtistsSharePct: Int,
    val newestFavouriteArtist: RankedEntityStat?,
    val returningFavouriteArtist: RankedEntityStat?,
    val longestArtistStreakName: String?,
    val longestArtistStreakDays: Int,
    val biggestRisingArtist: RankedEntityStat?,
    val biggestDroppingArtist: RankedEntityStat?,
    val topGenres: List<RankedEntityStat>,
    val newSongsCount: Int,
    val newArtistsCount: Int,
    val newAlbumsCount: Int,
    val newGenresCount: Int,
    val familiarPlays: Int,
    val newMusicPlays: Int,
    val songDiversityScore: Int,
    val artistDiversityScore: Int,
    val genreDiversityScore: Int,
    val concentrationScore: Int,
    val comebacks: List<ComebackStat>,
    val vaultEnteredResting: List<WrapVaultTransitionRecord>,
    val vaultGraduatedFresh: List<WrapVaultTransitionRecord>,
    val vaultRecoveringNow: List<WrapVaultStateRecord>,
    val vaultMostExposed: List<WrapVaultStateRecord>,
    val vaultRestingRevisited: List<WrapVaultStateRecord>,
    val vaultFreshRediscovered: List<WrapVaultStateRecord>,
    val platforms: List<PlatformStat>,
    val multiPlatformSongs: List<RankedEntityStat>,
    val longestListeningStreakDays: Int,
    val allTimeTotalPlays: Int,
    val allTimeTotalMinutes: Int,
    val allTimeUniqueSongs: Int,
    val historySpanDays: Int,
    val isPersonalDailyRecord: Boolean,
    val personalDailyRecordMinutes: Int,
    val isPersonalWeeklyRecord: Boolean,
    val reachedPlayMilestone: Int?,
    val reachedDiscoveryMilestone: Int?,
    val anniversarySong: ComebackStat?,
    val monthlyEvolutionSeries: List<Pair<String, Double>>, // for Yearly wraps
    val dna: MusicalDnaProfile,
) {
    val totalMinutes: Int get() = (totalListenedMs / 60_000L).toInt()
    val prevTotalMinutes: Int get() = (prevTotalListenedMs / 60_000L).toInt()
    val deltaMinutesPct: Int?
        get() = if (prevTotalMinutes >= 10) {
            (((totalMinutes - prevTotalMinutes).toDouble() / prevTotalMinutes) * 100.0).roundToInt()
        } else null
    val deltaPlaysPct: Int?
        get() = if (prevTotalPlays >= 5) {
            (((totalPlays - prevTotalPlays).toDouble() / prevTotalPlays) * 100.0).roundToInt()
        } else null
}

object WrapStatisticsAggregator {
    private const val SESSION_GAP_MS = 20L * 60_000L // 20-minute estimated session boundary
    private const val REPLAY_WINDOW_MS = 30L * 60_000L
    private const val COMEBACK_MIN_DAYS = 30
    private val PLAY_MILESTONES = listOf(25, 50, 100, 250, 500, 1_000, 2_500, 5_000, 10_000, 25_000)
    private val DISCOVERY_MILESTONES = listOf(25, 50, 100, 250, 500, 1_000, 2_500)
    private val shortDayFmt = DateTimeFormatter.ofPattern("EEE d", Locale.ENGLISH)
    private val monthShortFmt = DateTimeFormatter.ofPattern("MMM", Locale.ENGLISH)

    fun aggregate(
        period: WrapPeriod,
        allHistoryPlays: List<WrapPlayRecord>,
        vaultStates: List<WrapVaultStateRecord> = emptyList(),
        vaultTransitions: List<WrapVaultTransitionRecord> = emptyList(),
    ): WrapAggregatedStats {
        val zone = runCatching { ZoneId.of(period.timezoneId) }.getOrDefault(ZoneId.systemDefault())
        val dedupedAll = allHistoryPlays
            .distinctBy { it.playId }
            .sortedBy { it.playedAtMs }

        val periodAll = dedupedAll.filter { it.playedAtMs in period.startMs..period.endMs }
        val periodPlays = periodAll.filterNot { it.wasSkipped }
        val priorHistory = dedupedAll.filter { it.playedAtMs < period.startMs && !it.wasSkipped }
        val prevWindowPlays = if (period.previousStartMs != null && period.previousEndMs != null) {
            dedupedAll.filter { it.playedAtMs in period.previousStartMs..period.previousEndMs && !it.wasSkipped }
        } else emptyList()

        val startDate = Instant.ofEpochMilli(period.startMs).atZone(zone).toLocalDate()
        val endDate = Instant.ofEpochMilli(period.endMs).atZone(zone).toLocalDate()
        val totalDaysInPeriod = (ChronoUnit.DAYS.between(startDate, endDate).toInt() + 1).coerceAtLeast(1)

        val totalPlays = periodPlays.size
        val totalListenedMs = periodPlays.sumOf { it.listenedMs.coerceAtLeast(0L) }
        val totalMeasuredMs = periodPlays.sumOf { (it.measuredPlaybackMs ?: 0L).coerceAtLeast(0L) }
        val prevTotalPlays = prevWindowPlays.size
        val prevTotalListenedMs = prevWindowPlays.sumOf { it.listenedMs.coerceAtLeast(0L) }

        val hourly = IntArray(24)
        val dayMinutes = linkedMapOf<LocalDate, Double>()
        val dayPlays = linkedMapOf<LocalDate, Int>()
        var morningPlays = 0
        var eveningNightPlays = 0
        var nightPlaysOnly = 0
        var weekdayPlays = 0
        var weekendPlays = 0

        for (p in periodPlays) {
            val zdt = Instant.ofEpochMilli(p.playedAtMs).atZone(zone)
            val d = zdt.toLocalDate()
            val h = zdt.hour
            hourly[h]++
            dayMinutes[d] = (dayMinutes[d] ?: 0.0) + (p.listenedMs.coerceAtLeast(0L) / 60_000.0)
            dayPlays[d] = (dayPlays[d] ?: 0) + 1
            if (h in 5..11) morningPlays++
            if (h >= 18 || h <= 4) eveningNightPlays++
            if (h >= 22 || h <= 4) nightPlaysOnly++
            if (zdt.dayOfWeek == DayOfWeek.SATURDAY || zdt.dayOfWeek == DayOfWeek.SUNDAY) {
                weekendPlays++
            } else {
                weekdayPlays++
            }
        }

        val activeDaysCount = dayPlays.size
        val avgDailyMinutes = (totalListenedMs / 60_000.0) / totalDaysInPeriod.coerceAtLeast(1)

        val dailySeries = buildList {
            if (totalDaysInPeriod <= 14) {
                for (i in 0 until totalDaysInPeriod) {
                    val d = startDate.plusDays(i.toLong())
                    add(d.format(shortDayFmt) to (dayMinutes[d] ?: 0.0))
                }
            } else {
                dayMinutes.entries.sortedBy { it.key }.takeLast(14).forEach { (d, mins) ->
                    add(d.format(shortDayFmt) to mins)
                }
            }
        }

        val peakDayEntry = dayMinutes.maxByOrNull { it.value }
        val peakHourIdx = if (totalPlays > 0) hourly.indices.maxByOrNull { hourly[it] } else null
        val peakHourPlays = peakHourIdx?.let { hourly[it] } ?: 0

        // Estimated sessions via 20-minute gap clustering
        val sessionDurationsMs = mutableListOf<Long>()
        if (periodPlays.isNotEmpty()) {
            var sessStart = periodPlays.first().playedAtMs
            var sessEnd = sessStart + periodPlays.first().listenedMs.coerceAtLeast(0L)
            var sessListened = periodPlays.first().listenedMs.coerceAtLeast(0L)
            for (i in 1 until periodPlays.size) {
                val p = periodPlays[i]
                if (p.playedAtMs - sessEnd <= SESSION_GAP_MS) {
                    sessEnd = maxOf(sessEnd, p.playedAtMs + p.listenedMs.coerceAtLeast(0L))
                    sessListened += p.listenedMs.coerceAtLeast(0L)
                } else {
                    sessionDurationsMs.add(sessListened)
                    sessStart = p.playedAtMs
                    sessEnd = sessStart + p.listenedMs.coerceAtLeast(0L)
                    sessListened = p.listenedMs.coerceAtLeast(0L)
                }
            }
            sessionDurationsMs.add(sessListened)
        }
        val longestSessionMinutes = ((sessionDurationsMs.maxOrNull() ?: 0L) / 60_000L).toInt()
        val averageSessionMinutes = if (sessionDurationsMs.isNotEmpty()) {
            sessionDurationsMs.average() / 60_000.0
        } else 0.0

        // Historical first-seen & last-seen before period for discovery + rediscovery
        val priorSongLastSeen = HashMap<String, Long>()
        val priorSongFirstSeen = HashMap<String, Long>()
        val priorArtistSet = HashSet<String>()
        val priorAlbumSet = HashSet<String>()
        val priorGenreSet = HashSet<String>()
        for (p in priorHistory) {
            val prevLast = priorSongLastSeen[p.canonicalSongKey] ?: 0L
            if (p.playedAtMs > prevLast) priorSongLastSeen[p.canonicalSongKey] = p.playedAtMs
            priorSongFirstSeen.putIfAbsent(p.canonicalSongKey, p.playedAtMs)
            val normArtist = p.artist.trim().lowercase(Locale.ROOT)
            if (normArtist.isNotBlank() && normArtist != "unknown artist") priorArtistSet.add(normArtist)
            val normAlbum = p.album.trim().lowercase(Locale.ROOT)
            if (normAlbum.isNotBlank()) priorAlbumSet.add(normAlbum)
            val normGenre = p.genre.trim().lowercase(Locale.ROOT)
            if (normGenre.isNotBlank()) priorGenreSet.add(normGenre)
        }

        val prevSongCounts = prevWindowPlays.groupingBy { it.canonicalSongKey }.eachCount()
        val prevArtistCounts = prevWindowPlays
            .filter { it.artist.isNotBlank() && !it.artist.equals("Unknown Artist", ignoreCase = true) }
            .groupingBy { it.artist.trim().lowercase(Locale.ROOT) }
            .eachCount()

        // Song aggregation
        val skipsBySong = periodAll.filter { it.wasSkipped }.groupingBy { it.canonicalSongKey }.eachCount()
        val songGroups = periodPlays.groupBy { it.canonicalSongKey }
        val songStats = songGroups.map { (key, list) ->
            val sorted = list.sortedBy { it.playedAtMs }
            var replays = 0
            for (i in 1 until sorted.size) {
                if (sorted[i].playedAtMs - sorted[i - 1].playedAtMs <= REPLAY_WINDOW_MS) replays++
            }
            val rep = sorted.last()
            val distinctDays = sorted.map { Instant.ofEpochMilli(it.playedAtMs).atZone(zone).toLocalDate() }.toSet().size
            RankedEntityStat(
                key = key,
                title = rep.title,
                subtitle = rep.artist.ifBlank { "Unknown Artist" },
                plays = sorted.size,
                listenedMs = sorted.sumOf { it.listenedMs.coerceAtLeast(0L) },
                completedPlays = sorted.count { it.completionRatio >= 0.80f },
                skippedPlays = skipsBySong[key] ?: 0,
                replayCount = replays,
                distinctDays = distinctDays,
                prevPlays = prevSongCounts[key] ?: 0,
                platforms = sorted.map { it.sourceAppName.ifBlank { it.sourcePackage } }.filter { it.isNotBlank() }.toSet(),
                firstSeenInHistoryMs = priorSongFirstSeen[key] ?: sorted.first().playedAtMs,
            )
        }
        val topSongs = songStats.sortedWith(compareByDescending<RankedEntityStat> { it.plays }.thenByDescending { it.listenedMs })
        val topSongsByDuration = songStats.sortedByDescending { it.listenedMs }
        val mostReplayedSong = songStats.filter { it.replayCount >= 2 }.maxByOrNull { it.replayCount }
        val mostCompletedSong = songStats.filter { it.completedPlays >= 2 }.maxByOrNull { it.completedPlays }
        val mostSkippedSong = periodAll.filter { it.wasSkipped }
            .groupBy { it.canonicalSongKey }
            .map { (k, l) ->
                val rep = l.last()
                RankedEntityStat(k, rep.title, rep.artist, plays = songGroups[k]?.size ?: 0, listenedMs = 0L, skippedPlays = l.size)
            }
            .filter { it.skippedPlays >= 2 }
            .maxByOrNull { it.skippedPlays }
        val unforgettableSong = songStats.filter { it.distinctDays >= 3 }.maxWithOrNull(compareBy<RankedEntityStat> { it.distinctDays }.thenByDescending { it.plays })
        val biggestRisingSong = songStats.filter { it.prevPlays > 0 && it.deltaPlays >= 2 }.maxByOrNull { it.deltaPlays }
        val biggestDroppingSong = prevSongCounts.entries
            .mapNotNull { (k, prevCount) ->
                val curCount = songGroups[k]?.size ?: 0
                val drop = prevCount - curCount
                if (drop >= 3) {
                    val sample = prevWindowPlays.firstOrNull { it.canonicalSongKey == k } ?: return@mapNotNull null
                    RankedEntityStat(k, sample.title, sample.artist, plays = curCount, listenedMs = 0L, prevPlays = prevCount)
                } else null
            }
            .maxByOrNull { it.prevPlays - it.plays }
        val newestFavouriteSong = topSongs.firstOrNull { !priorSongLastSeen.containsKey(it.key) && it.plays >= 2 }

        // Artist aggregation
        val artistGroups = periodPlays
            .filter { it.artist.isNotBlank() && !it.artist.equals("Unknown Artist", ignoreCase = true) }
            .groupBy { it.artist.trim().lowercase(Locale.ROOT) }
        val artistStats = artistGroups.map { (normKey, list) ->
            val sorted = list.sortedBy { it.playedAtMs }
            val displayName = sorted.groupingBy { it.artist.trim() }.eachCount().maxByOrNull { it.value }?.key ?: sorted.last().artist
            val distinctDays = sorted.map { Instant.ofEpochMilli(it.playedAtMs).atZone(zone).toLocalDate() }.toSet().size
            RankedEntityStat(
                key = normKey,
                title = displayName,
                subtitle = "${sorted.map { it.canonicalSongKey }.toSet().size} songs",
                plays = sorted.size,
                listenedMs = sorted.sumOf { it.listenedMs.coerceAtLeast(0L) },
                distinctDays = distinctDays,
                prevPlays = prevArtistCounts[normKey] ?: 0,
            )
        }
        val topArtists = artistStats.sortedWith(compareByDescending<RankedEntityStat> { it.plays }.thenByDescending { it.listenedMs })
        val topArtistsByDuration = artistStats.sortedByDescending { it.listenedMs }
        val topArtistSharePct = if (totalPlays > 0 && topArtists.isNotEmpty()) {
            ((topArtists.first().plays.toDouble() / totalPlays) * 100.0).roundToInt()
        } else 0
        val topThreeArtistsSharePct = if (totalPlays > 0 && topArtists.isNotEmpty()) {
            ((topArtists.take(3).sumOf { it.plays }.toDouble() / totalPlays) * 100.0).roundToInt()
        } else 0
        val newestFavouriteArtist = topArtists.firstOrNull { !priorArtistSet.contains(it.key) && it.plays >= 2 }
        val returningFavouriteArtist = topArtists.firstOrNull { priorArtistSet.contains(it.key) && it.prevPlays == 0 && it.plays >= 3 }
        val biggestRisingArtist = artistStats.filter { it.prevPlays > 0 && it.deltaPlays >= 3 }.maxByOrNull { it.deltaPlays }
        val biggestDroppingArtist = prevArtistCounts.entries
            .mapNotNull { (k, prevCount) ->
                val curCount = artistGroups[k]?.size ?: 0
                if (prevCount - curCount >= 4) {
                    val name = prevWindowPlays.firstOrNull { it.artist.trim().lowercase(Locale.ROOT) == k }?.artist ?: k
                    RankedEntityStat(k, name, "", plays = curCount, listenedMs = 0L, prevPlays = prevCount)
                } else null
            }
            .maxByOrNull { it.prevPlays - it.plays }

        // Longest artist streak (consecutive local days)
        var bestArtistStreakName: String? = null
        var bestArtistStreakDays = 0
        for ((_, list) in artistGroups) {
            val dates = list.map { Instant.ofEpochMilli(it.playedAtMs).atZone(zone).toLocalDate() }.toSet().sorted()
            val streak = longestConsecutiveDays(dates)
            if (streak > bestArtistStreakDays) {
                bestArtistStreakDays = streak
                bestArtistStreakName = list.last().artist.trim()
            }
        }

        // Genres & Albums
        val genreGroups = periodPlays
            .filter { it.genre.isNotBlank() }
            .groupBy { it.genre.trim().lowercase(Locale.ROOT) }
        val topGenres = genreGroups.map { (k, list) ->
            RankedEntityStat(k, list.last().genre.trim(), "", plays = list.size, listenedMs = list.sumOf { it.listenedMs })
        }.sortedByDescending { it.plays }

        val periodAlbums = periodPlays.map { it.album.trim().lowercase(Locale.ROOT) }.filter { it.isNotBlank() }.toSet()
        val newSongsCount = songGroups.keys.count { !priorSongLastSeen.containsKey(it) }
        val newArtistsCount = artistGroups.keys.count { !priorArtistSet.contains(it) }
        val newAlbumsCount = periodAlbums.count { !priorAlbumSet.contains(it) }
        val newGenresCount = genreGroups.keys.count { !priorGenreSet.contains(it) }
        val newMusicPlays = periodPlays.count { !priorSongLastSeen.containsKey(it.canonicalSongKey) }
        val familiarPlays = (totalPlays - newMusicPlays).coerceAtLeast(0)

        // Diversity & Concentration
        val songDiversityScore = (MusicalDNAEngine.normalizedShannonEntropy(songStats.map { it.plays }) * 100.0).roundToInt()
        val artistDiversityScore = (MusicalDNAEngine.normalizedShannonEntropy(artistStats.map { it.plays }) * 100.0).roundToInt()
        val genreDiversityScore = (MusicalDNAEngine.normalizedShannonEntropy(topGenres.map { it.plays }) * 100.0).roundToInt()
        val concentrationScore = if (totalPlays > 0) {
            val hhi = artistStats.sumOf { val p = it.plays.toDouble() / totalPlays; p * p }
            (hhi * 100.0).roundToInt().coerceIn(0, 100)
        } else 0

        // Rediscovery / Comebacks (only using observed TuneMind history — never overclaiming lifetime absence)
        val comebacks = songGroups.mapNotNull { (key, list) ->
            val lastBefore = priorSongLastSeen[key] ?: return@mapNotNull null
            val firstInPeriod = list.minByOrNull { it.playedAtMs } ?: return@mapNotNull null
            val gapDays = ((firstInPeriod.playedAtMs - lastBefore) / 86_400_000L).toInt()
            if (gapDays >= COMEBACK_MIN_DAYS) {
                ComebackStat(
                    canonicalSongKey = key,
                    title = firstInPeriod.title,
                    artist = firstInPeriod.artist.ifBlank { "Unknown Artist" },
                    absenceDays = gapDays,
                    playsInPeriod = list.size,
                    returnedAtMs = firstInPeriod.playedAtMs,
                )
            } else null
        }.sortedByDescending { it.absenceDays }

        // First-listen anniversary (~365 +/- 7 days since first observed in TuneMind)
        val anniversarySong = songGroups.mapNotNull { (key, list) ->
            val firstEver = priorSongFirstSeen[key] ?: return@mapNotNull null
            val firstInPeriod = list.minByOrNull { it.playedAtMs } ?: return@mapNotNull null
            val daysSinceFirst = ((firstInPeriod.playedAtMs - firstEver) / 86_400_000L).toInt()
            if (daysSinceFirst in 358..372) {
                ComebackStat(key, firstInPeriod.title, firstInPeriod.artist, daysSinceFirst, list.size, firstInPeriod.playedAtMs)
            } else null
        }.firstOrNull()

        // Dopamine Vault integration (reuses existing VaultSongState & VaultStateTransition ledger)
        val periodTransitions = vaultTransitions.filter { it.transitionedAtMs in period.startMs..period.endMs }
        val vaultEnteredResting = periodTransitions.filter { it.toState.equals("RESTING", ignoreCase = true) }
        val vaultGraduatedFresh = periodTransitions.filter { it.toState.equals("FRESH", ignoreCase = true) }
        val vaultRecoveringNow = vaultStates.filter { it.currentState.equals("RESTING", ignoreCase = true) }
            .sortedByDescending { it.recoveryProgress }
        val vaultMostExposed = vaultStates.filter { it.exposureLoad > 0.5 }.sortedByDescending { it.exposureLoad }
        val playedKeysInPeriod = songGroups.keys
        val vaultRestingRevisited = vaultStates.filter {
            it.currentState.equals("RESTING", ignoreCase = true) && it.canonicalSongKey in playedKeysInPeriod
        }
        val vaultFreshRediscovered = vaultStates.filter {
            it.currentState.equals("FRESH", ignoreCase = true) &&
                it.freshnessScore >= 75 &&
                it.canonicalSongKey in playedKeysInPeriod &&
                priorSongLastSeen.containsKey(it.canonicalSongKey)
        }

        // Cross-Platform breakdown
        val prevPlatformCounts = prevWindowPlays.groupingBy { it.sourceAppName.ifBlank { it.sourcePackage } }.eachCount()
        val platforms = periodPlays
            .groupBy { it.sourceAppName.ifBlank { it.sourcePackage.ifBlank { "Unknown Player" } } }
            .map { (name, list) ->
                var mPlays = 0
                var nPlays = 0
                for (p in list) {
                    val h = Instant.ofEpochMilli(p.playedAtMs).atZone(zone).hour
                    if (h in 5..11) mPlays++
                    if (h >= 18 || h <= 4) nPlays++
                }
                PlatformStat(
                    packageName = list.first().sourcePackage,
                    displayName = name,
                    plays = list.size,
                    listenedMs = list.sumOf { it.listenedMs.coerceAtLeast(0L) },
                    prevPlays = prevPlatformCounts[name] ?: 0,
                    morningPlays = mPlays,
                    nightPlays = nPlays,
                )
            }
            .sortedByDescending { it.plays }
        val multiPlatformSongs = songStats.filter { it.platforms.size >= 2 }.sortedByDescending { it.plays }

        // Streaks, Personal Records & Milestones
        val allValidPlays = dedupedAll.filterNot { it.wasSkipped }
        val periodDates = dayPlays.keys.sorted()
        val longestListeningStreakDays = longestConsecutiveDays(periodDates)

        val priorDayMinutes = priorHistory
            .groupBy { Instant.ofEpochMilli(it.playedAtMs).atZone(zone).toLocalDate() }
            .mapValues { (_, l) -> (l.sumOf { it.listenedMs } / 60_000L).toInt() }
        val priorBestDayMins = priorDayMinutes.values.maxOrNull() ?: 0
        val peakDayMinsInt = peakDayEntry?.value?.roundToInt() ?: 0
        val isPersonalDailyRecord = peakDayMinsInt >= 20 && peakDayMinsInt > priorBestDayMins && priorHistory.isNotEmpty()

        val allTimeTotalPlays = allValidPlays.size
        val playsBeforePeriod = priorHistory.size
        val reachedPlayMilestone = PLAY_MILESTONES.lastOrNull { m -> playsBeforePeriod < m && allTimeTotalPlays >= m }
        val allTimeUniqueSongs = allValidPlays.map { it.canonicalSongKey }.toSet().size
        val priorUniqueSongs = priorSongLastSeen.size
        val reachedDiscoveryMilestone = DISCOVERY_MILESTONES.lastOrNull { m -> priorUniqueSongs < m && allTimeUniqueSongs >= m }

        val firstEverMs = allValidPlays.firstOrNull()?.playedAtMs ?: period.startMs
        val historySpanDays = ((period.endMs - firstEverMs).coerceAtLeast(0L) / 86_400_000L).toInt()

        // Monthly evolution series for Yearly Wraps
        val monthlyEvolution = if (period.type == WrapPeriodType.YEARLY) {
            val byMonth = periodPlays.groupBy { Instant.ofEpochMilli(it.playedAtMs).atZone(zone).monthValue }
            (1..12).map { m ->
                val label = LocalDate.of(startDate.year, m, 1).format(monthShortFmt)
                val mins = (byMonth[m]?.sumOf { it.listenedMs } ?: 0L) / 60_000.0
                label to mins
            }
        } else emptyList()

        // Musical DNA calculation
        val dna = MusicalDNAEngine.compute(
            MusicalDNAEngine.DnaInput(
                periodKey = period.periodKey,
                totalPlays = totalPlays,
                uniqueSongs = songStats.size,
                uniqueArtists = artistStats.size,
                newSongsCount = newSongsCount,
                newArtistsCount = newArtistsCount,
                replayCount = songStats.sumOf { it.replayCount },
                topArtistPlays = topArtists.firstOrNull()?.plays ?: 0,
                topThreeArtistsPlays = topArtists.take(3).sumOf { it.plays },
                artistPlayCounts = artistStats.map { it.plays },
                comebackPlaysCount = comebacks.sumOf { it.playsInPeriod },
                vaultFreshRecoveriesCount = vaultGraduatedFresh.size,
                activeDaysCount = activeDaysCount,
                totalDaysInPeriod = totalDaysInPeriod,
                dailyMinutes = dayMinutes.values.toList(),
                nightPlayShare = if (totalPlays > 0) nightPlaysOnly.toDouble() / totalPlays else 0.0,
                weekendPlayShare = if (totalPlays > 0) weekendPlays.toDouble() / totalPlays else 0.0,
                platformCount = platforms.size,
                averageSessionMinutes = averageSessionMinutes,
            )
        )

        return WrapAggregatedStats(
            period = period,
            totalPlays = totalPlays,
            totalListenedMs = totalListenedMs,
            totalMeasuredMs = totalMeasuredMs,
            prevTotalPlays = prevTotalPlays,
            prevTotalListenedMs = prevTotalListenedMs,
            uniqueSongs = songStats.size,
            uniqueArtists = artistStats.size,
            uniqueAlbums = periodAlbums.size,
            uniqueGenres = topGenres.size,
            totalDaysInPeriod = totalDaysInPeriod,
            activeDaysCount = activeDaysCount,
            avgDailyMinutes = avgDailyMinutes,
            dailyMinutesSeries = dailySeries,
            hourlyPlayCounts = hourly,
            peakDayLabel = peakDayEntry?.key?.format(shortDayFmt),
            peakDayMinutes = peakDayMinsInt,
            peakDayPlays = peakDayEntry?.key?.let { dayPlays[it] } ?: 0,
            peakHour = peakHourIdx,
            peakHourPlays = peakHourPlays,
            morningPlays = morningPlays,
            eveningNightPlays = eveningNightPlays,
            weekdayPlays = weekdayPlays,
            weekendPlays = weekendPlays,
            sessionCount = sessionDurationsMs.size,
            longestSessionMinutes = longestSessionMinutes,
            averageSessionMinutes = averageSessionMinutes,
            topSongs = topSongs,
            topSongsByDuration = topSongsByDuration,
            mostReplayedSong = mostReplayedSong,
            mostCompletedSong = mostCompletedSong,
            mostSkippedSong = mostSkippedSong,
            unforgettableSong = unforgettableSong,
            biggestRisingSong = biggestRisingSong,
            biggestDroppingSong = biggestDroppingSong,
            newestFavouriteSong = newestFavouriteSong,
            firstSongObserved = periodPlays.firstOrNull(),
            lastSongObserved = periodPlays.lastOrNull(),
            topArtists = topArtists,
            topArtistsByDuration = topArtistsByDuration,
            topArtistSharePct = topArtistSharePct,
            topThreeArtistsSharePct = topThreeArtistsSharePct,
            newestFavouriteArtist = newestFavouriteArtist,
            returningFavouriteArtist = returningFavouriteArtist,
            longestArtistStreakName = bestArtistStreakName,
            longestArtistStreakDays = bestArtistStreakDays,
            biggestRisingArtist = biggestRisingArtist,
            biggestDroppingArtist = biggestDroppingArtist,
            topGenres = topGenres,
            newSongsCount = newSongsCount,
            newArtistsCount = newArtistsCount,
            newAlbumsCount = newAlbumsCount,
            newGenresCount = newGenresCount,
            familiarPlays = familiarPlays,
            newMusicPlays = newMusicPlays,
            songDiversityScore = songDiversityScore,
            artistDiversityScore = artistDiversityScore,
            genreDiversityScore = genreDiversityScore,
            concentrationScore = concentrationScore,
            comebacks = comebacks,
            vaultEnteredResting = vaultEnteredResting,
            vaultGraduatedFresh = vaultGraduatedFresh,
            vaultRecoveringNow = vaultRecoveringNow,
            vaultMostExposed = vaultMostExposed,
            vaultRestingRevisited = vaultRestingRevisited,
            vaultFreshRediscovered = vaultFreshRediscovered,
            platforms = platforms,
            multiPlatformSongs = multiPlatformSongs,
            longestListeningStreakDays = longestListeningStreakDays,
            allTimeTotalPlays = allTimeTotalPlays,
            allTimeTotalMinutes = (allValidPlays.sumOf { it.listenedMs } / 60_000L).toInt(),
            allTimeUniqueSongs = allTimeUniqueSongs,
            historySpanDays = historySpanDays,
            isPersonalDailyRecord = isPersonalDailyRecord,
            personalDailyRecordMinutes = peakDayMinsInt,
            isPersonalWeeklyRecord = period.type == WrapPeriodType.SUNDAY && totalListenedMs > prevTotalListenedMs && prevTotalListenedMs > 0L && totalPlays >= 25,
            reachedPlayMilestone = reachedPlayMilestone,
            reachedDiscoveryMilestone = reachedDiscoveryMilestone,
            anniversarySong = anniversarySong,
            monthlyEvolutionSeries = monthlyEvolution,
            dna = dna,
        )
    }

    private fun longestConsecutiveDays(sortedDates: List<LocalDate>): Int {
        if (sortedDates.isEmpty()) return 0
        var best = 1
        var cur = 1
        for (i in 1 until sortedDates.size) {
            if (ChronoUnit.DAYS.between(sortedDates[i - 1], sortedDates[i]) == 1L) {
                cur++
                if (cur > best) best = cur
            } else {
                cur = 1
            }
        }
        return best
    }
}
