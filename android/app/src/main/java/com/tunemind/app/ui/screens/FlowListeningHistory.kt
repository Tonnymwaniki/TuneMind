package com.tunemind.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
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
                mode, plays, stats, library, today, zone, nowMs,
                onOpenArchive, onRefresh, onPlay, isPlaying, onOpenSong, onOpenArtist,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun HistoryModeBar(mode: HistoryMode, onModeChange: (HistoryMode) -> Unit) {
    val theme = LocalAdaptiveTheme.current
    Box(Modifier.fillMaxWidth()) {
        HorizontalDivider(Modifier.align(Alignment.BottomCenter), color = theme.border)
        Row(Modifier.fillMaxWidth().selectableGroup()) {
            HistoryMode.entries.forEach { item ->
                val selected = item == mode
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .selectable(selected, role = Role.Tab, onClick = { onModeChange(item) })
                        .semantics { contentDescription = item.title },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = item.label,
                        modifier = Modifier.padding(horizontal = 2.dp, vertical = 12.dp),
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        color = if (selected) theme.primaryText else theme.secondaryText,
                        textAlign = TextAlign.Center
                    )
                    if (selected) {
                        Box(Modifier.align(Alignment.BottomCenter).width(28.dp).height(2.dp)
                            .background(theme.primaryAccent, RoundedCornerShape(2.dp)))
                    }
                }
            }
        }
    }
}

@Composable
private fun HistoryHeader(
    title: String,
    subtitle: String?,
    onOpenArchive: () -> Unit,
    onRefresh: () -> Unit
) {
    val theme = LocalAdaptiveTheme.current
    Column(Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                title,
                modifier = Modifier.weight(1f).semantics { heading() },
                color = theme.primaryText,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold
            )
            TextButton(
                onClick = onOpenArchive,
                contentPadding = PaddingValues(horizontal = 7.dp),
                colors = ButtonDefaults.textButtonColors(contentColor = theme.primaryAccent)
            ) {
                Text("Full history", textAlign = TextAlign.End)
            }
            IconButton(onClick = onRefresh, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Rounded.Refresh, "Refresh history", Modifier.size(19.dp), tint = theme.secondaryText)
            }
        }
        if (subtitle != null) {
            Text(subtitle, color = theme.secondaryText, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun DailyReplay(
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
    LazyColumn(modifier.fillMaxWidth(), contentPadding = historyContentPadding) {
        item("replay-header") {
            HistoryHeader(HistoryMode.REPLAY.title, null, onOpenArchive, onRefresh)
        }
        item("replay-summary") {
            ReplaySummaryPanel(days, day, onSelectDay)
        }
        item("replay-ranking") {
            Column(
                Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    "Daily rankings",
                    modifier = Modifier.semantics { heading() },
                    color = LocalAdaptiveTheme.current.primaryText,
                    style = MaterialTheme.typography.titleMedium
                )
                HistoryChoiceRow(
                    first = "Top songs", second = "Top artists", secondSelected = showArtists,
                    onSelect = onShowArtists
                )
            }
        }
        if (day.plays == 0 || showArtists && day.topArtists.isEmpty()) {
            item("replay-empty") {
                if (day.plays > 0) {
                    HistoryEmptyState("No artist names recorded", "Top songs are still available for this day.")
                } else {
                    HistoryEmptyState(
                        if (day.date == days.first().date) "No plays today yet" else "No plays yesterday",
                        "Recorded plays appear here after you listen in a supported player."
                    )
                }
            }
        } else if (showArtists) {
            itemsIndexed(day.topArtists, key = { _, artist -> "replay-artist:${artist.artistName}" }) { index, artist ->
                HistoryArtistRow(index + 1, artist)
            }
        } else {
            itemsIndexed(day.topSongs, key = { _, song -> "replay-song:${song.key}" }) { index, song ->
                val track = song.latest
                val uri = TrackIdentityResolver.normalizeSpotifyUri(track.spotifyUri)
                HistorySongRow(
                    title = track.title, artist = track.artist, artwork = track.albumArtUrl, plays = song.plays,
                    playing = day.date == days.first().date && song.isPlaying,
                    onOpen = { onOpenSong(song.toMemoryEntry(uri)) },
                    onPlay = { onPlay(track.title, track.artist, uri, track.sourcePackage) },
                    rank = index + 1
                )
            }
        }
    }
}

@Composable
private fun ReplaySummaryPanel(
    days: List<DailyReplaySummary>,
    day: DailyReplaySummary,
    onSelectDay: (LocalDate) -> Unit
) {
    val theme = LocalAdaptiveTheme.current
    val dateLabel = remember(day.date) { day.date.format(replayDateFormat) }
    val shape = RoundedCornerShape(20.dp)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Brush.linearGradient(listOf(theme.elevatedSurface, theme.cardSurface)))
            .border(1.dp, theme.border, shape)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        HistoryChoiceRow(
            first = "Today", second = "Yesterday", secondSelected = day.date != days.first().date,
            onSelect = { yesterday -> onSelectDay(days[if (yesterday) 1 else 0].date) }
        )
        Text(dateLabel, style = MaterialTheme.typography.labelLarge, color = theme.secondaryText)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            ReplayMetric(day.plays.toString(), if (day.plays == 1) "Play" else "Plays", Modifier.weight(1f))
            ReplayMetric(
                if (day.listeningMs > 0) formatHistoryListenTime(day.listeningMs) else "0m",
                "Listening time",
                Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun ReplayMetric(value: String, label: String, modifier: Modifier = Modifier) {
    val theme = LocalAdaptiveTheme.current
    Column(modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(value, color = theme.primaryText, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
        Text(label, color = theme.secondaryText, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun HistoryChoiceRow(
    first: String,
    second: String,
    secondSelected: Boolean,
    onSelect: (Boolean) -> Unit
) {
    val theme = LocalAdaptiveTheme.current
    val shape = RoundedCornerShape(10.dp)
    Row(Modifier.fillMaxWidth().selectableGroup(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(first, second).forEachIndexed { index, label ->
            val selected = (index == 1) == secondSelected
            Box(
                Modifier
                    .weight(1f)
                    .heightIn(min = 48.dp)
                    .clip(shape)
                    .background(if (selected) theme.primaryAccent.copy(alpha = 0.14f) else theme.recessedBackground)
                    .border(1.dp, if (selected) theme.primaryAccent.copy(alpha = 0.45f) else theme.border, shape)
                    .selectable(selected, role = Role.Tab, onClick = { onSelect(index == 1) })
                    .padding(horizontal = 4.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(label, style = MaterialTheme.typography.labelLarge, textAlign = TextAlign.Center,
                    color = if (selected) theme.accentLight else theme.secondaryText)
            }
        }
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
    nowMs: Long,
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
            HistoryHeader(mode.title, subtitle, onOpenArchive, onRefresh)
        }
        if (count == 0) item("history-empty") {
            if (mode == HistoryMode.RECENT) {
                HistoryEmptyState("No plays in the last 7 days", "Open Full history to see older plays.")
            } else {
                HistoryEmptyState("No rankings yet", "Your rankings appear after you play music in a supported player.")
            }
        }
        when (mode) {
            HistoryMode.SONGS -> itemsIndexed(stats.topTracks.subList(start, end), key = { _, track -> "rank:${track.trackKey}" }) { index, track ->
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
            HistoryMode.ARTISTS -> itemsIndexed(artists.subList(start, end), key = { index, artist -> "artist:${start + index}:${artist.artistName}" }) { index, artist ->
                HistoryArtistRow(
                    rank = start + index + 1, artist = artist,
                    artwork = rememberResolvedArtistPhoto(artistName = artist.artistName),
                    onOpen = { onOpenArtist(artist) }
                )
            }
            HistoryMode.RECENT -> itemsIndexed(recent?.songs.orEmpty().subList(start, end), key = { _, song -> "history:${song.key}" }) { _, song ->
                val track = song.latest
                val uri = TrackIdentityResolver.normalizeSpotifyUri(track.spotifyUri)
                HistorySongRow(
                    title = track.title, artist = track.artist, artwork = track.albumArtUrl, plays = song.plays, playing = song.isPlaying,
                    lastPlayed = formatRelativeAgoLive(track.playedAtMs, nowMs),
                    onOpen = { onOpenSong(song.toMemoryEntry(uri)) },
                    onPlay = { onPlay(track.title, track.artist, uri, track.sourcePackage) }
                )
            }
            HistoryMode.REPLAY -> Unit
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
        rank.toString(),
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
            Box(Modifier.size(42.dp).clip(RoundedCornerShape(9.dp)).background(theme.elevatedSurface), contentAlignment = Alignment.Center) {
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
                    color = if (playing) theme.primaryAccent else theme.secondaryText)
            }
            Text(playsLabel(plays), style = MaterialTheme.typography.labelMedium,
                color = theme.secondaryText, textAlign = TextAlign.End)
        }
        IconButton(onClick = onPlay, modifier = Modifier.size(48.dp)) {
            Icon(Icons.Rounded.PlayArrow, "Play $title", Modifier.size(21.dp), tint = theme.primaryAccent)
        }
    }
    HorizontalDivider(color = theme.border)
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
        Box(Modifier.size(40.dp).clip(CircleShape).background(theme.elevatedSurface), contentAlignment = Alignment.Center) {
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
        Text(playsLabel(artist.playCount), color = theme.secondaryText, style = MaterialTheme.typography.labelMedium)
        if (onOpen != null) Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null,
            Modifier.size(18.dp), tint = theme.secondaryText)
    }
    HorizontalDivider(color = theme.border)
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
