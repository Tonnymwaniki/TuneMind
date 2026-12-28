package com.tunemind.app.widget

import android.content.Context
import com.tunemind.app.data.auth.TuneMindAccountStorage
import com.tunemind.app.data.auth.TuneMindAuthSessionManager
import com.tunemind.app.data.local.TuneMindDatabase
import com.tunemind.app.domain.memory.ListeningRange
import com.tunemind.app.domain.memory.ListeningReviewRepository
import com.tunemind.app.ui.screens.studioDuration
import java.time.*
import java.time.format.DateTimeFormatter
import java.util.Locale

internal data class WidgetContent(
    val label: String,
    val title: String,
    val detail: String,
    val route: String = "activity",
    val bars: List<Int> = emptyList(),
    val artwork: String? = null,
    val fraction: Float? = null,
    val songKey: String? = null
)

internal fun pulseDay(now: ZonedDateTime): LocalDate =
    if (now.hour < 6) now.toLocalDate().minusDays(1) else now.toLocalDate()

internal fun nextPulse(now: ZonedDateTime): ZonedDateTime =
    pulseDay(now).plusDays(1).atTime(6, 0).atZone(now.zone)

internal fun selectPulse(options: List<WidgetContent>, recent: List<String>, songs: Set<String>): WidgetContent {
    val fresh = options.filter { it.songKey == null || it.songKey !in songs }.ifEmpty { options }
    return fresh.firstOrNull { it.label !in recent }
        ?: fresh.firstOrNull { it.label != recent.firstOrNull() } ?: fresh.first()
}

internal suspend fun morningStory(context: Context, now: ZonedDateTime, save: Boolean): WidgetContent {
    val db = TuneMindDatabase.getInstance(context)
    check(db.openHelper.databaseName == TuneMindAccountStorage.resolveDatabaseName(context))
    val repo = ListeningReviewRepository(db.listeningHistoryDao(), now.zone)
    val date = pulseDay(now)
    val yesterday = date.minusDays(1)
    val prefs = TuneMindAccountStorage.getUserPrefs(context, "pulse_stories")
    fun range(first: LocalDate?, last: LocalDate = yesterday) =
        ListeningRange.of(first, last, now.zone, now.toInstant())
    val day = range(yesterday)
    val stats = repo.review(day, "")
    val hours = stats.hours.map { it.plays }
    val options = mutableListOf<WidgetContent>()
    val plays = stats.plays
    val count = if (plays == 1) "1 play" else "$plays plays"
    val artists = if (stats.artists == 1) "1 artist" else "${stats.artists} artists"
    val week = repo.review(range(date.minusDays(7)), "")
    val days = (7L downTo 1).map { week.days[date.minusDays(it)]?.plays ?: 0 }
    val song = repo.ranks(day, "", "songs", false, limit = 1).firstOrNull()
    if (plays >= 5 && days.dropLast(1).all { it < plays } && week.days.size >= 3) {
        options += WidgetContent("Weekly high", count, "Your busiest day in a week", "week", days)
    }
    if (song != null && song.plays >= 2) {
        options += WidgetContent("On repeat", song.title, "${song.plays} plays yesterday · See your ranking", "songs", songKey = song.itemKey)
    }
    val userId = TuneMindAuthSessionManager.getInstance(context).sessionFlow.value.userId
    if (!userId.isNullOrBlank()) {
        val fresh = db.dopamineVaultDao().getTransitionsInWindow(userId, day.startMs, day.endMs - 1)
            .filter { it.newState.equals("FRESH", true) && it.previousState.equals("RESTING", true) }
            .distinctBy { it.recordingId }.size
        if (fresh > 0) options += WidgetContent("Dopamine Vault", if (fresh == 1) "1 song turned Fresh" else "$fresh songs turned Fresh",
            "Yesterday · Explore your Vault", "vault")
    }
    val streak = days.takeLastWhile { it > 0 }.size
    if (streak >= 3) options += WidgetContent("In rhythm", "$streak days in a row", "Through yesterday · See your week", "week", days)
    if (stats.currentFirstArtists > 0) {
        val discoveries = stats.currentFirstArtists
        options += WidgetContent("First listens", if (discoveries == 1) "1 new artist" else "$discoveries new artists",
            "Yesterday · Explore your artists", "artists", hours)
    }
    val anniversary = yesterday.minusYears(1)
    val old = repo.ranks(range(anniversary, anniversary), "", "songs", false, limit = 1).firstOrNull()
    if (old != null) options += WidgetContent("Time Machine", old.title,
        "Played ${anniversary.format(DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.ENGLISH))}", "memory", songKey = old.itemKey)
    if (plays > 0) {
        val artistRanks = repo.ranks(day, "", "artists", false, limit = 2)
        val topArtist = artistRanks.firstOrNull()
        val runnerUp = artistRanks.getOrNull(1)
        if (runnerUp != null && topArtist != null && topArtist.plays - runnerUp.plays == 1L) {
            options += WidgetContent("Close call", "One play apart", "See yesterday’s top two artists", "artists", hours)
        }
        if (stats.currentFirstPlays >= 3) options += WidgetContent("New finds", "${stats.currentFirstPlays} new tracks",
            "First heard yesterday · See your list", "songs", hours)
        if (stats.genres.size >= 3) options += WidgetContent("Genre mix", "${stats.genres.size} genres",
            "Explore yesterday’s listening", "activity", hours)
        if (stats.albums >= 4) options += WidgetContent("Album trail", "${stats.albums} albums",
            "Yesterday · Explore your listening", "activity", hours)
        if (stats.replays >= 2) options += WidgetContent("Back for more", "${stats.replays} quick replays",
            "Yesterday · See your songs", "songs", hours)
        val lastWeek = yesterday.minusWeeks(1)
        val prior = repo.review(range(lastWeek, lastWeek), "")
        if (prior.plays > 0 && plays > prior.plays) options += WidgetContent("A busier day",
            "+${plays - prior.plays} plays", "Yesterday vs. the same day last week", "activity", hours)
        if (stats.knownDuration > 0 && stats.playbackMs >= 3600000L) options += WidgetContent("Time in music",
            studioDuration(stats.playbackMs), "Estimated listening yesterday", "activity", hours)
        if (stats.artists >= 5 && stats.artists == plays) options += WidgetContent("Artist shuffle",
            "$artists", "A different artist for every play yesterday", "artists", hours)
        if (song != null && plays >= 5 && song.plays * 2 >= plays) {
            val share = song.plays.toFloat() / plays
            options += WidgetContent("One favourite", "${(share * 100).toInt()}% of plays",
                "One song led yesterday · See which", "songs", fraction = share, songKey = song.itemKey)
        }
        val mornings = hours.subList(6, 12).sum()
        if (plays >= 5 && mornings * 2 >= plays) options += WidgetContent("Morning rhythm", "$mornings early plays",
            "Yesterday from 6 AM to noon", "activity", hours)
        val activeHours = hours.count { it > 0 }
        if (activeHours >= 6) options += WidgetContent("All day", "$activeHours active hours",
            "Yesterday · Find your peak hour", "activity", hours)
        if (topArtist != null) options += WidgetContent("Top artist", topArtist.title,
            "${topArtist.plays} of $count yesterday", "artists", hours)
        if (stats.sources.size > 1) options += WidgetContent("Across apps", "${stats.sources.size} players",
            "$count yesterday · See the mix", "activity", hours)
        val late = hours.takeLast(2).sum()
        if (plays >= 5 && late * 2 >= plays) options += WidgetContent("Night owl", "${100 * late / plays}% after 10 PM",
            "Of yesterday’s plays", "activity", fraction = late.toFloat() / plays)
        if (plays >= 4 && stats.songs == plays) options += WidgetContent("No repeats", "$plays different songs",
            "Yesterday · Revisit your mix", "songs", hours)
        val peak = stats.peakHour
        if (peak != null && hours[peak] >= 2) options += WidgetContent("Peak hour", LocalTime.of(peak, 0)
            .format(DateTimeFormatter.ofPattern("h a", Locale.ENGLISH)), "Yesterday · ${hours[peak]} plays in one hour", "activity", hours)
        options += WidgetContent("Yesterday", if (stats.knownDuration > 0) studioDuration(stats.playbackMs) else count,
            "$count · $artists", "activity", hours)
    } else {
        val last = db.listeningHistoryDao().lastCountedBefore(day.endMs)
        if (last != null) {
            val lastDay = Instant.ofEpochMilli(last.playedAtMs).atZone(now.zone).toLocalDate()
            val past = repo.ranks(range(lastDay, lastDay), "", "songs", false, limit = 1).firstOrNull()
            if (past != null) options += WidgetContent("Looking back", past.title,
                lastDay.format(DateTimeFormatter.ofPattern("MMM d, yyyy", Locale.ENGLISH)) + " · Revisit this day", "date:$lastDay", songKey = past.itemKey)
        }
        if (week.plays > 0) options += WidgetContent("Weekly rhythm", "${week.plays} plays", "Your last 7 days", "week", days)
    }
    if (options.isEmpty()) return WidgetContent("Morning Pulse", "Your first recap", "Play music today · Check back at 6 AM", "home")
    val recent = (1L..7L).map { date.minusDays(it) }
    val chosen = options.find { it.label == prefs.getString("type$date", null) }
        ?: selectPulse(options, recent.take(3).mapNotNull { prefs.getString("type$it", null) },
            recent.mapNotNull { prefs.getString("song$it", null) }.toSet())
    if (save) {
        val edit = prefs.edit().putString("type$date", chosen.label).putString("song$date", chosen.songKey)
        val keep = (recent + date).flatMap { listOf("type$it", "song$it") }.toSet()
        prefs.all.keys.filter { it !in keep }.forEach { edit.remove(it) }
        edit.apply()
    }
    if (chosen.label == "One favourite") return chosen
    val key = chosen.songKey ?: return chosen
    val library = db.crossAppLibraryDao()
    val art = (library.getTrackByKey(key) ?: library.getTrackByRecordingId(key))?.albumArtUrl
    return chosen.copy(artwork = art)
}
