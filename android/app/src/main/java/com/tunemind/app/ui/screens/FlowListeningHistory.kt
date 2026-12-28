package com.tunemind.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.Canvas
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.tunemind.app.data.local.CrossAppTrackEntity
import com.tunemind.app.domain.memory.ArtistListeningStats
import com.tunemind.app.domain.memory.DailyReplaySummary
import com.tunemind.app.domain.memory.HistorySongSummary
import com.tunemind.app.domain.memory.OverallListeningStats
import com.tunemind.app.domain.memory.UnifiedPlayEvent
import com.tunemind.app.domain.memory.summarizeDailyReplay
import com.tunemind.app.domain.memory.summarizeRecentHistory
import com.tunemind.app.domain.model.MemoryEvidenceQuality
import com.tunemind.app.domain.model.TrackIdentityBasis
import com.tunemind.app.domain.model.TrackIdentityResolver
import com.tunemind.app.domain.model.TrackMemoryEntry
import com.tunemind.app.ui.components.rememberResolvedArtistPhoto
import com.tunemind.app.ui.theme.LocalAdaptiveTheme
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private const val HISTORY_PAGE_SIZE = 8
private val historyContentPadding = PaddingValues(top = 12.dp, bottom = 110.dp)
private val replayDateFormat = DateTimeFormatter.ofPattern("EEEE, MMM d")

internal enum class HistoryMode(val savedValue: Int, val label: String, val title: String) {
    REPLAY(3, "Replay", "Daily Replay"),
    RECENT(0, "Recent", "Last 7 days"),
    SONGS(1, "Songs", "Most played songs"),
    ARTISTS(2, "Artists", "Top artists")
}

@Composable
internal fun FlowListeningHistory(
    mode: HistoryMode,
    onModeChange: (HistoryMode) -> Unit,
    plays: List<UnifiedPlayEvent>,
    stats: OverallListeningStats,
    library: List<CrossAppTrackEntity>,
    nowMs: Long,
    onOpenArchive: () -> Unit,
    onRefresh: () -> Unit,
    onPlay: (String, String, String?, String) -> Unit,
    isPlaying: (String?, String?, String?) -> Boolean,
    onOpenSong: (TrackMemoryEntry) -> Unit,
    onOpenArtist: (ArtistListeningStats) -> Unit
) {
    val zone = ZoneId.systemDefault()
    val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
    var replayArtists by rememberSaveable { mutableStateOf(false) }
    var selectedReplayDate by rememberSaveable { mutableStateOf<String?>(null) }

    Column(Modifier.fillMaxSize()) {
        HistoryModeBar(mode, onModeChange)
        if (mode == HistoryMode.REPLAY) {
            val days = remember(plays, today, zone) { summarizeDailyReplay(plays, today, zone) }
            val day = days.firstOrNull { it.date.toString() == selectedReplayDate } ?: days.first()
            DailyReplay(
                hours = remember(plays, day.date, zone) { replayHours(plays, day.date, zone) },
                onOpenArtist = onOpenArtist,
                days = days,
                day = day,
                showArtists = replayArtists,
                onSelectDay = { selectedReplayDate = if (it == today) null else it.toString() },
                onShowArtists = { replayArtists = it },
                onOpenArchive = onOpenArchive,
                onRefresh = onRefresh,
                onOpenSong = onOpenSong,
                onPlay = onPlay,
                modifier = Modifier.weight(1f)
            )
        } else {
            HistoryEntries(
                mode, plays, stats, library, today, zone,
                onOpenArchive, onRefresh, onPlay, isPlaying, onOpenSong, onOpenArtist,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun HistoryModeBar(mode: HistoryMode, onModeChange: (HistoryMode) -> Unit) {
    val t = LocalAdaptiveTheme.current
    Row(Modifier.fillMaxWidth().selectableGroup(), verticalAlignment = Alignment.CenterVertically) {
        HistoryMode.entries.forEach { item ->
            val active = item == mode
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
                    .selectable(active, role = Role.Tab, onClick = { onModeChange(item) })
                    .semantics { contentDescription = item.title }
                    .heightIn(min = 48.dp).padding(vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Text(item.label, color = if (active) t.primaryText else t.secondaryText,
                    style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center,
                    fontWeight = if (active) FontWeight.Bold else FontWeight.Normal)
                Spacer(Modifier.height(5.dp))
                Box(Modifier.width(if (active) 18.dp else 0.dp).height(3.dp).background(t.primaryAccent, CircleShape))
            }
        }
    }
}

// One continuous pane per section. The edge catches the same adaptive light as the canvas.
@Composable
private fun HistoryGlass(hero: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    val t = LocalAdaptiveTheme.current
    val shape = RoundedCornerShape(if (hero) 26.dp else 22.dp)
    val wash = Brush.linearGradient(listOf(
        t.primaryAccent.copy(alpha = if (hero) .22f else .055f),
        t.elevatedSurface.copy(alpha = .54f), t.cardSurface.copy(alpha = .42f)
    ))
    val rim = Brush.linearGradient(listOf(t.primaryText.copy(alpha = .25f),
        t.border.copy(alpha = .13f), t.accentLight.copy(alpha = .19f)))
    Column(Modifier.fillMaxWidth().clip(shape).background(t.cardSurface.copy(alpha = .38f))
        .background(wash).border(1.dp, rim, shape)
        .padding(horizontal = if (hero) 18.dp else 12.dp, vertical = if (hero) 12.dp else 6.dp),
        content = content)
}

@Composable
private fun RecordSleeve(art: String?) {
    val t = LocalAdaptiveTheme.current
    Box(Modifier.size(78.dp).clip(CircleShape).background(Brush.linearGradient(
        listOf(t.accentLight.copy(alpha = .54f), t.primaryBackground, t.primaryAccent.copy(alpha = .64f))
    )), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val r = size.minDimension / 2f
            repeat(8) { i ->
                drawCircle(t.primaryText.copy(alpha = if (i == 0) .30f else .13f),
                    radius = r * (.985f - i * .055f), style = Stroke(width = 1.dp.toPx()))
            }
        }
        Box(Modifier.size(42.dp).clip(CircleShape).background(t.cardSurface), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.MusicNote, null, Modifier.size(19.dp), tint = t.primaryAccent)
            if (!art.isNullOrBlank()) AsyncImage(art, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
    }
}

@Composable
private fun HistoryActions(onOpenArchive: () -> Unit, onRefresh: () -> Unit) {
    val t = LocalAdaptiveTheme.current
    IconButton(onClick = onOpenArchive) {
        Icon(Icons.Rounded.CalendarMonth, "Full history", Modifier.size(21.dp), tint = t.primaryText)
    }
    IconButton(onClick = onRefresh) {
        Icon(Icons.Rounded.Refresh, "Refresh history", Modifier.size(20.dp), tint = t.secondaryText)
    }
}

@Composable
private fun HistoryHeader(
    title: String,
    subtitle: String,
    art: String?,
    onOpenArchive: () -> Unit,
    onRefresh: () -> Unit
) {
    val t = LocalAdaptiveTheme.current
    HistoryGlass(hero = true) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f).semantics { heading() }, color = t.primaryText,
                style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            HistoryActions(onOpenArchive, onRefresh)
        }
        Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 10.dp)) {
                Text(subtitle, color = t.secondaryText, style = MaterialTheme.typography.bodyMedium)
                Text(if (title == HistoryMode.RECENT.title) "Grouped by last play" else "Ranked by play count",
                    Modifier.padding(top = 6.dp), color = t.secondaryText, style = MaterialTheme.typography.bodySmall)
            }
            RecordSleeve(art)
        }
    }
    Spacer(Modifier.height(14.dp))
}

internal fun replayHours(plays: List<UnifiedPlayEvent>, date: LocalDate, zone: ZoneId): List<Int> {
    val start = date.atStartOfDay(zone).toInstant().toEpochMilli()
    val end = date.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
    val counts = IntArray(24)
    for (play in plays) {
        if (play.isProvisional || play.playedAtMs !in start until end) continue
        counts[Instant.ofEpochMilli(play.playedAtMs).atZone(zone).hour]++
    }
    return counts.toList()
}

@Composable
private fun HourlyPlays(hours: List<Int>) {
    val t = LocalAdaptiveTheme.current
    val peak = hours.maxOrNull() ?: 0
    if (peak == 0) return
    val peakHour = hours.indexOf(peak)
    val caption = if (hours.count { it == peak } == 1) {
        "Busiest hour  ·  %02d:00  ·  %s".format(peakHour, playsLabel(peak))
    } else "Plays by hour"
    val description = remember(hours) {
        hours.mapIndexedNotNull { h, n -> if (n > 0) "%02d:00, %s".format(h, playsLabel(n)) else null }
            .joinToString(". ")
    }
    Spacer(Modifier.height(16.dp))
    Canvas(Modifier.fillMaxWidth().height(46.dp).semantics { contentDescription = description }) {
        val slot = size.width / 24
        hours.forEachIndexed { index, count ->
            val x = (index + .5f) * slot
            val width = minOf(slot * .56f, size.height * .2f)
            val base = size.height - width / 2
            val length = (size.height - width) * count / peak
            val ink = when (count) {
                0 -> t.secondaryText.copy(alpha = .22f)
                peak -> t.accentLight
                else -> t.primaryAccent.copy(alpha = .72f)
            }
            if (count == 0) drawCircle(ink, width * .35f, Offset(x, base))
            else drawLine(ink, Offset(x, base), Offset(x, base - length), width, StrokeCap.Round)
        }
    }
    Row(Modifier.fillMaxWidth().padding(top = 6.dp)) {
        listOf("00", "06", "12", "18").forEach {
            Text(it, Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = t.secondaryText)
        }
    }
    Text(caption, Modifier.padding(top = 10.dp, bottom = 3.dp), color = t.primaryText,
        style = MaterialTheme.typography.labelMedium)
}

@Composable
private fun DailyReplay(
    hours: List<Int>,
    onOpenArtist: (ArtistListeningStats) -> Unit,
    days: List<DailyReplaySummary>,
    day: DailyReplaySummary,
    showArtists: Boolean,
    onSelectDay: (LocalDate) -> Unit,
    onShowArtists: (Boolean) -> Unit,
    onOpenArchive: () -> Unit,
    onRefresh: () -> Unit,
    onOpenSong: (TrackMemoryEntry) -> Unit,
    onPlay: (String, String, String?, String) -> Unit,
    modifier: Modifier = Modifier
) {
    val t = LocalAdaptiveTheme.current
    val today = day.date == days.first().date
    val scroll = rememberLazyListState()
    LaunchedEffect(day.date) { scroll.scrollToItem(0) }
    LazyColumn(modifier.fillMaxWidth(), state = scroll, contentPadding = historyContentPadding) {
        item("day") {
            HistoryGlass(hero = true) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Choice("Today", today, Modifier.weight(1f)) { onSelectDay(days.first().date) }
                    Choice("Yesterday", !today, Modifier.weight(1.25f)) { onSelectDay(days.last().date) }
                    HistoryActions(onOpenArchive, onRefresh)
                }
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f).padding(end = 8.dp)) {
                        Text(day.date.format(replayDateFormat), color = t.secondaryText,
                            style = MaterialTheme.typography.bodySmall)
                        Text(if (day.listeningMs > 0) formatHistoryListenTime(day.listeningMs) else "0m",
                            Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineLarge,
                            fontWeight = FontWeight.Bold, color = t.primaryText)
                        Text("Listening time  ·  " + playsLabel(day.plays), color = t.secondaryText,
                            style = MaterialTheme.typography.bodySmall)
                    }
                    RecordSleeve(day.topSongs.firstOrNull()?.latest?.albumArtUrl)
                }
                HourlyPlays(hours)
            }
        }
        item("ranking") {
            Spacer(Modifier.height(14.dp))
            HistoryGlass {
                Row(Modifier.fillMaxWidth().selectableGroup(), verticalAlignment = Alignment.CenterVertically) {
                    Choice("Top songs", !showArtists, Modifier.weight(1f)) { onShowArtists(false) }
                    Choice("Top artists", showArtists, Modifier.weight(1f)) { onShowArtists(true) }
                }
                HorizontalDivider(color = t.border.copy(alpha = .32f))
                when {
                    day.plays == 0 -> HistoryEmptyState(
                        if (today) "No plays today yet" else "No plays yesterday",
                        if (today) "Listen in a supported player to start your replay." else "Try another date in Full history."
                    )
                    showArtists && day.topArtists.isEmpty() ->
                        HistoryEmptyState("No artist names recorded", "Top songs are still available for this day.")
                    showArtists -> day.topArtists.forEachIndexed { index, artist ->
                        key(artist.artistName) {
                            HistoryArtistRow(index + 1, artist,
                                artwork = rememberResolvedArtistPhoto(artistName = artist.artistName),
                                onOpen = { onOpenArtist(artist) })
                        }
                    }
                    else -> day.topSongs.forEachIndexed { index, song ->
                        val track = song.latest
                        val uri = TrackIdentityResolver.normalizeSpotifyUri(track.spotifyUri)
                        key(song.key) {
                            HistorySongRow(
                                title = track.title, artist = track.artist, artwork = track.albumArtUrl, plays = song.plays,
                                playing = today && song.isPlaying,
                                onOpen = { onOpenSong(song.toMemoryEntry(uri)) },
                                onPlay = { onPlay(track.title, track.artist, uri, track.sourcePackage) },
                                rank = index + 1
                            )
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center) {
                TextButton(onClick = onOpenArchive) {
                    Text("Full history", color = t.accentLight)
                    Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = t.accentLight)
                }
            }
        }
    }
}

@Composable
private fun Choice(label: String, selected: Boolean, modifier: Modifier, onSelect: () -> Unit) {
    val t = LocalAdaptiveTheme.current
    Box(modifier.heightIn(min = 48.dp).clip(RoundedCornerShape(14.dp))
        .selectable(selected, role = Role.Tab, onClick = onSelect), contentAlignment = Alignment.Center) {
        Text(label, Modifier.clip(CircleShape)
            .background(t.primaryAccent.copy(alpha = if (selected) .16f else 0f))
            .padding(horizontal = 8.dp, vertical = 7.dp),
            style = MaterialTheme.typography.labelLarge,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            color = if (selected) t.primaryText else t.secondaryText, textAlign = TextAlign.Center)
    }
}

@Composable
private fun HistoryEntries(
    mode: HistoryMode,
    plays: List<UnifiedPlayEvent>,
    stats: OverallListeningStats,
    library: List<CrossAppTrackEntity>,
    today: LocalDate,
    zone: ZoneId,
    onOpenArchive: () -> Unit,
    onRefresh: () -> Unit,
    onPlay: (String, String, String?, String) -> Unit,
    isPlaying: (String?, String?, String?) -> Boolean,
    onOpenSong: (TrackMemoryEntry) -> Unit,
    onOpenArtist: (ArtistListeningStats) -> Unit,
    modifier: Modifier = Modifier
) {
    val recent = if (mode == HistoryMode.RECENT) {
        remember(plays, today, zone) { summarizeRecentHistory(plays, today, zone) }
    } else null
    val artists = if (mode == HistoryMode.ARTISTS) {
        remember(stats.topArtists, library) {
            stats.topArtists.ifEmpty {
                library.filter { it.playCount > 0 && it.artist.isNotBlank() && !it.artist.equals("Unknown Artist", true) }
                    .groupBy { it.artist.trim() }.map { (name, tracks) ->
                        ArtistListeningStats(name, tracks.sumOf { it.playCount }, tracks.sumOf { it.totalListenedMs }, tracks.size)
                    }.sortedByDescending { it.playCount }
            }
        }
    } else emptyList()

    val count = when (mode) {
        HistoryMode.SONGS -> stats.topTracks.size
        HistoryMode.ARTISTS -> artists.size
        else -> recent?.songs?.size ?: 0
    }
    var requestedPage by rememberSaveable(mode.savedValue, today.toString()) { mutableIntStateOf(0) }
    val lastPage = (count - 1).coerceAtLeast(0) / HISTORY_PAGE_SIZE
    val page = requestedPage.coerceIn(0, lastPage)
    val start = page * HISTORY_PAGE_SIZE
    val end = minOf(start + HISTORY_PAGE_SIZE, count)
    val listState = rememberLazyListState()
    LaunchedEffect(mode, page, today) {
        requestedPage = page
        listState.scrollToItem(0)
    }

    LazyColumn(modifier.fillMaxWidth(), state = listState, contentPadding = historyContentPadding) {
        item("history-heading") {
            val subtitle = if (recent != null) {
                listOfNotNull(
                    playsLabel(recent.plays),
                    songsLabel(recent.songs.size),
                    formatHistoryListenTime(recent.listeningMs).takeIf { recent.listeningMs > 0 }
                ).joinToString(" · ")
            } else "All time · ${playsLabel(stats.totalVerifiedPlays)}"
            val cover = if (recent != null) recent.songs.firstOrNull()?.latest?.albumArtUrl
                else stats.topTracks.firstOrNull()?.albumArtUrl
            HistoryHeader(mode.title, subtitle, cover, onOpenArchive, onRefresh)
        }
        if (count == 0) item("history-empty") {
            if (mode == HistoryMode.RECENT) {
                HistoryEmptyState("No plays in the last 7 days", "Open Full history to see older plays.")
            } else {
                HistoryEmptyState("No rankings yet", "Your rankings appear after you play music in a supported player.")
            }
        }
        if (count > 0) item("history-page") {
            when (mode) {
                HistoryMode.SONGS -> HistoryGlass {
                    stats.topTracks.subList(start, end).forEachIndexed { index, track ->
                        key(track.trackKey) {
                            val uri = TrackIdentityResolver.normalizeSpotifyUri(track.spotifyUri)
                            HistorySongRow(
                                title = track.title, artist = track.artist, artwork = track.albumArtUrl, plays = track.verifiedPlayCount,
                                playing = isPlaying(track.title, track.artist, uri),
                                onOpen = {
                                    val detail = TrackMemoryEntry(
                                        entryId = track.entryId, sourcePackage = track.primarySourcePackage, providerTrackId = uri,
                                        title = track.title, artist = track.artist, album = track.album,
                                        distinctAppearanceCount = track.verifiedPlayCount,
                                        firstObservedAppearanceAtMs = track.firstPlayedAtMs, lastObservedAppearanceAtMs = track.lastPlayedAtMs,
                                        supportingObservationIds = emptyList(), identityBasis = TrackIdentityBasis.METADATA_FINGERPRINT,
                                        evidenceQuality = MemoryEvidenceQuality.SUPPORTED_IDENTITY, historyMayBeIncomplete = false,
                                        appearances = emptyList(), trackId = track.trackId.ifBlank {
                                            TrackIdentityResolver.resolveCanonicalTrackId(spotifyUri = uri, title = track.title, artist = track.artist)
                                        }
                                    )
                                    onOpenSong(detail)
                                },
                                onPlay = { onPlay(track.title, track.artist, uri, track.primarySourcePackage) },
                                rank = start + index + 1
                            )
                        }
                    }
                }
                HistoryMode.ARTISTS -> HistoryGlass {
                    artists.subList(start, end).forEachIndexed { index, artist ->
                        key(artist.artistName, index) {
                            HistoryArtistRow(
                                rank = start + index + 1, artist = artist,
                                artwork = rememberResolvedArtistPhoto(artistName = artist.artistName),
                                onOpen = { onOpenArtist(artist) }
                            )
                        }
                    }
                }
                HistoryMode.RECENT -> {
                    val groups = recent?.songs.orEmpty().subList(start, end).groupBy {
                        Instant.ofEpochMilli(it.latest.playedAtMs).atZone(zone).toLocalDate()
                    }
                    val t = LocalAdaptiveTheme.current
                    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                        groups.forEach { (date, songs) ->
                            HistoryGlass {
                                val label = when (date) {
                                    today -> "Today"
                                    today.minusDays(1) -> "Yesterday"
                                    else -> date.format(replayDateFormat)
                                }
                                Text(label, Modifier.padding(start = 4.dp, top = 9.dp, bottom = 6.dp)
                                    .semantics { heading() }, color = t.accentLight,
                                    fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleSmall)
                                songs.forEach { song ->
                                    val track = song.latest
                                    val uri = TrackIdentityResolver.normalizeSpotifyUri(track.spotifyUri)
                                    val clock = Instant.ofEpochMilli(track.playedAtMs).atZone(zone)
                                        .format(DateTimeFormatter.ofPattern("HH:mm"))
                                    key(song.key) {
                                        HistorySongRow(
                                            title = track.title, artist = track.artist, artwork = track.albumArtUrl,
                                            plays = song.plays, playing = song.isPlaying,
                                            lastPlayed = listOf(clock, track.appDisplayName).filter { it.isNotBlank() }.joinToString("  ·  "),
                                            onOpen = { onOpenSong(song.toMemoryEntry(uri)) },
                                            onPlay = { onPlay(track.title, track.artist, uri, track.sourcePackage) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                HistoryMode.REPLAY -> Unit
            }
        }
        if (lastPage > 0) item("history-pagination") {
            HistoryPageNavigation(
                label = "${start + 1}–$end of $count", canGoBack = page > 0, canGoForward = page < lastPage,
                onBack = { requestedPage = page - 1 }, onForward = { requestedPage = page + 1 }
            )
        }
    }
}

private fun HistorySongSummary.toMemoryEntry(uri: String?): TrackMemoryEntry =
    TrackMemoryEntry(
        entryId = latest.playId, sourcePackage = latest.sourcePackage, providerTrackId = uri,
        title = latest.title, artist = latest.artist, album = latest.album,
        distinctAppearanceCount = plays,
        firstObservedAppearanceAtMs = firstPlayedAtMs, lastObservedAppearanceAtMs = latest.playedAtMs,
        supportingObservationIds = emptyList(), identityBasis = TrackIdentityBasis.METADATA_FINGERPRINT,
        evidenceQuality = MemoryEvidenceQuality.SUPPORTED_IDENTITY, historyMayBeIncomplete = false,
        appearances = emptyList(), trackId = latest.trackId.ifBlank {
            TrackIdentityResolver.resolveCanonicalTrackId(spotifyUri = uri, title = latest.title, artist = latest.artist)
        }
    )

private fun playsLabel(count: Int): String = "$count ${if (count == 1) "play" else "plays"}"
private fun songsLabel(count: Int): String = "$count ${if (count == 1) "song" else "songs"}"

@Composable
private fun HistoryRank(rank: Int) {
    val theme = LocalAdaptiveTheme.current
    Text(
        rank.toString().padStart(2, '0'),
        Modifier.widthIn(min = 22.dp).semantics { contentDescription = "Rank $rank" },
        textAlign = TextAlign.Center,
        style = MaterialTheme.typography.labelMedium,
        color = if (rank <= 3) theme.primaryAccent else theme.secondaryText
    )
}

@Composable
private fun HistorySongRow(
    title: String,
    artist: String,
    artwork: String?,
    plays: Int,
    playing: Boolean,
    onOpen: () -> Unit,
    onPlay: () -> Unit,
    rank: Int? = null,
    lastPlayed: String? = null
) {
    val theme = LocalAdaptiveTheme.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.weight(1f).clickable(role = Role.Button, onClickLabel = "Open Song Card", onClick = onOpen)
                .heightIn(min = 62.dp).padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            if (rank != null) HistoryRank(rank)
            Box(Modifier.size(46.dp).clip(RoundedCornerShape(12.dp)).background(theme.elevatedSurface), contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.MusicNote, null, Modifier.size(18.dp), tint = theme.secondaryText)
                if (!artwork.isNullOrBlank()) AsyncImage(artwork, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                    color = theme.primaryText, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (artist.isNotBlank()) Text(artist, style = MaterialTheme.typography.bodySmall,
                    color = theme.secondaryText, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val status = if (playing) "Playing now" else lastPlayed
                if (status != null) Text(status, style = MaterialTheme.typography.bodySmall,
                    color = if (playing) theme.primaryAccent else theme.secondaryText, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text("×$plays", Modifier.semantics { contentDescription = playsLabel(plays) },
                style = MaterialTheme.typography.labelLarge, color = theme.secondaryText)
        }
        IconButton(onClick = onPlay, modifier = Modifier.size(48.dp)) {
            Icon(Icons.Rounded.PlayArrow, "Play $title", Modifier.size(33.dp).clip(CircleShape).background(theme.primaryAccent.copy(alpha = .12f)).padding(6.dp), tint = theme.primaryAccent)
        }
    }
    HorizontalDivider(Modifier.padding(start = 58.dp, end = 8.dp), color = theme.border.copy(alpha = .32f))
}

@Composable
private fun HistoryArtistRow(
    rank: Int,
    artist: ArtistListeningStats,
    artwork: String? = null,
    onOpen: (() -> Unit)? = null
) {
    val theme = LocalAdaptiveTheme.current
    val action = if (onOpen != null) Modifier.clickable(role = Role.Button, onClick = onOpen) else Modifier
    Row(
        Modifier.fillMaxWidth().then(action).heightIn(min = 62.dp).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(9.dp)
    ) {
        HistoryRank(rank)
        Box(Modifier.size(46.dp).clip(CircleShape).background(theme.elevatedSurface), contentAlignment = Alignment.Center) {
            Text(artist.artistName.take(1).uppercase(), color = theme.primaryAccent, style = MaterialTheme.typography.titleSmall)
            if (!artwork.isNullOrBlank()) AsyncImage(artwork, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(artist.artistName, color = theme.primaryText, style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val detail = if (onOpen != null) {
                "${songsLabel(artist.uniqueTrackCount)} · ${formatHistoryListenTime(artist.listeningMs)}"
            } else songsLabel(artist.uniqueTrackCount)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = theme.secondaryText)
        }
        Text("×${artist.playCount}", Modifier.semantics { contentDescription = playsLabel(artist.playCount) }, color = theme.secondaryText, style = MaterialTheme.typography.labelLarge)
        if (onOpen != null) Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null,
            Modifier.size(18.dp), tint = theme.secondaryText)
    }
    HorizontalDivider(Modifier.padding(start = 58.dp, end = 8.dp), color = theme.border.copy(alpha = .32f))
}

@Composable
private fun HistoryEmptyState(title: String, detail: String) {
    val theme = LocalAdaptiveTheme.current
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(Icons.Rounded.MusicNote, null, Modifier.size(24.dp), tint = theme.primaryAccent)
        Text(title, color = theme.primaryText, style = MaterialTheme.typography.titleSmall, textAlign = TextAlign.Center)
        Text(detail, color = theme.secondaryText, style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
    }
}

@Composable
internal fun HistoryPageNavigation(label: String, canGoBack: Boolean, canGoForward: Boolean, onBack: () -> Unit, onForward: () -> Unit) {
    val theme = LocalAdaptiveTheme.current
    val colors = ButtonDefaults.textButtonColors(contentColor = theme.primaryAccent, disabledContentColor = theme.textDisabled)
    Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = onBack, enabled = canGoBack, colors = colors) { Text("Previous") }
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center, color = theme.secondaryText)
        TextButton(onClick = onForward, enabled = canGoForward, colors = colors) { Text("Next") }
    }
}
