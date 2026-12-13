package com.tunemind.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.tunemind.app.data.local.CrossAppTrackEntity
import com.tunemind.app.domain.memory.ArtistListeningStats
import com.tunemind.app.domain.memory.HistorySongSummary
import com.tunemind.app.domain.memory.OverallListeningStats
import com.tunemind.app.domain.memory.UnifiedPlayEvent
import com.tunemind.app.domain.memory.summarizeDailyReplay
import com.tunemind.app.domain.memory.summarizeRecentHistory
import com.tunemind.app.domain.model.MemoryEvidenceQuality
import com.tunemind.app.domain.model.TrackIdentityBasis
import com.tunemind.app.domain.model.TrackIdentityResolver
import com.tunemind.app.domain.model.TrackMemoryEntry
import com.tunemind.app.ui.theme.LocalAdaptiveTheme
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private const val HISTORY_PAGE_SIZE = 8
internal const val HISTORY_DAILY_REPLAY = 3

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
internal fun FlowListeningHistory(
    mode: Int,
    onModeChange: (Int) -> Unit,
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
    val theme = LocalAdaptiveTheme.current
    val zone = ZoneId.systemDefault()
    val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            if (mode == HISTORY_DAILY_REPLAY) {
                Spacer(Modifier.weight(1f))
            } else {
                Text("All time · ${playsLabel(stats.totalVerifiedPlays)}", Modifier.weight(1f),
                    style = MaterialTheme.typography.bodySmall, color = theme.secondaryText)
            }
            TextButton(onClick = onOpenArchive) { Text("Full history") }
            IconButton(onClick = onRefresh) { Icon(Icons.Rounded.Refresh, "Refresh history", tint = theme.secondaryText) }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf(HISTORY_DAILY_REPLAY to "Daily Replay", 0 to "Recent", 1 to "Most played", 2 to "All-time artists")
                .forEach { (index, label) ->
                    FilterChip(selected = mode == index, onClick = { onModeChange(index) }, label = { Text(label) })
                }
        }
        if (mode == HISTORY_DAILY_REPLAY) {
            DailyReplay(plays, today, zone, onOpenSong, onPlay, Modifier.weight(1f))
            return@Column
        }

        val slice = remember(plays, today, zone, mode) {
            if (mode == 0) summarizeRecentHistory(plays, today, zone) else null
        }
        val artists = remember(stats.topArtists, library) {
            stats.topArtists.ifEmpty {
                library.filter { it.playCount > 0 && it.artist.isNotBlank() && !it.artist.equals("Unknown Artist", true) }
                    .groupBy { it.artist.trim() }.map { (name, tracks) ->
                        ArtistListeningStats(name, tracks.sumOf { it.playCount }, tracks.sumOf { it.totalListenedMs }, tracks.size)
                    }.sortedByDescending { it.playCount }
            }
        }
        val count = when (mode) {
            1 -> stats.topTracks.size
            2 -> artists.size
            else -> slice?.songs?.size ?: 0
        }
        var requestedPage by rememberSaveable(mode, today.toString()) { mutableIntStateOf(0) }
        val lastPage = (count - 1).coerceAtLeast(0) / HISTORY_PAGE_SIZE
        val page = requestedPage.coerceIn(0, lastPage)
        val start = page * HISTORY_PAGE_SIZE
        val end = minOf(start + HISTORY_PAGE_SIZE, count)
        val listState = rememberLazyListState()
        LaunchedEffect(mode, page, today) {
            requestedPage = page
            listState.scrollToItem(0)
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f).padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                val heading = when (mode) {
                    0 -> "Last 7 days"
                    1 -> "Most played songs"
                    else -> "Top artists"
                }
                Text(heading, style = MaterialTheme.typography.titleMedium, color = theme.primaryText)
                if (slice != null) {
                    val duration = formatHistoryListenTime(slice.listeningMs).takeIf { slice.listeningMs > 0 }
                    Text(listOfNotNull(playsLabel(slice.plays), "${slice.songs.size} ${if (slice.songs.size == 1) "song" else "songs"}", duration).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall, color = theme.secondaryText)
                }
            }
        }
        if (lastPage > 0) HistoryPageNavigation(
            label = "${start + 1}–$end of $count",
            canGoBack = page > 0, canGoForward = page < lastPage,
            onBack = { requestedPage = page - 1 }, onForward = { requestedPage = page + 1 }
        )
        HorizontalDivider(color = theme.border)
        LazyColumn(Modifier.fillMaxWidth().weight(1f), state = listState, contentPadding = PaddingValues(bottom = 110.dp)) {
            if (count == 0) item("history-empty") {
                val message = when (mode) {
                    0 -> "No plays in the last 7 days. Open Full history for older plays."
                    else -> "Your rankings will appear as you listen."
                }
                Text(message, Modifier.padding(vertical = 20.dp), color = theme.secondaryText)
            }
            when (mode) {
                1 -> items(stats.topTracks.subList(start, end), key = { "rank:${it.trackKey}" }) { track ->
                    val uri = TrackIdentityResolver.normalizeSpotifyUri(track.spotifyUri)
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
                    HistorySongRow(track.title, track.artist, track.albumArtUrl, playsLabel(track.verifiedPlayCount),
                        isPlaying(track.title, track.artist, uri), onOpen = { onOpenSong(detail) },
                        onPlay = { onPlay(track.title, track.artist, uri, track.primarySourcePackage) })
                }
                2 -> items(end - start, key = { "artist:${artists[start + it].artistName}:${start + it}" }) { index ->
                    val artist = artists[start + index]
                    HistoryTopArtistRow(start + index + 1, artist, onClick = { onOpenArtist(artist) })
                    HorizontalDivider(color = theme.border)
                }
                else -> items(slice?.songs.orEmpty().subList(start, end), key = { "history:${it.key}" }) { song ->
                    val track = song.latest
                    val uri = TrackIdentityResolver.normalizeSpotifyUri(track.spotifyUri)
                    val lastPlayed = if (song.isPlaying) "Playing now" else formatRelativeAgoLive(track.playedAtMs, nowMs)
                    HistorySongRow(track.title, track.artist, track.albumArtUrl, "${playsLabel(song.plays)} · $lastPlayed", song.isPlaying,
                        onOpen = { onOpenSong(song.toMemoryEntry(uri)) },
                        onPlay = { onPlay(track.title, track.artist, uri, track.sourcePackage) })
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DailyReplay(
    plays: List<UnifiedPlayEvent>,
    today: LocalDate,
    zone: ZoneId,
    onOpenSong: (TrackMemoryEntry) -> Unit,
    onPlay: (String, String, String?, String) -> Unit,
    modifier: Modifier = Modifier
) {
    val theme = LocalAdaptiveTheme.current
    val days = remember(plays, today, zone) { summarizeDailyReplay(plays, today, zone) }
    var selectedDate by rememberSaveable { mutableStateOf<String?>(null) }
    var showArtists by rememberSaveable { mutableStateOf(false) }
    val day = days.firstOrNull { it.date.toString() == selectedDate } ?: days.first()

    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            days.forEachIndexed { index, item ->
                SegmentedButton(
                    selected = day.date == item.date,
                    onClick = { selectedDate = if (index == 0) null else item.date.toString() },
                    shape = SegmentedButtonDefaults.itemShape(index, days.size),
                    label = { Text(if (index == 0) "Today" else "Yesterday") }
                )
            }
        }
        val dateLabel = day.date.format(DateTimeFormatter.ofPattern("EEE, MMM d"))
        val duration = formatHistoryListenTime(day.listeningMs).takeIf { day.listeningMs > 0 }
        Text(listOfNotNull(dateLabel, playsLabel(day.plays), duration).joinToString(" · "),
            color = theme.secondaryText, style = MaterialTheme.typography.bodySmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = !showArtists, onClick = { showArtists = false }, label = { Text("Top songs") })
            FilterChip(selected = showArtists, onClick = { showArtists = true }, label = { Text("Top artists") })
        }
        HorizontalDivider(color = theme.border)
        key(day.date, showArtists) {
            LazyColumn(Modifier.fillMaxWidth().weight(1f), contentPadding = PaddingValues(bottom = 110.dp)) {
                if (day.plays == 0 || showArtists && day.topArtists.isEmpty()) {
                    item {
                        val message = when {
                            day.plays > 0 -> "No artist names recorded for this day."
                            day.date == today -> "No plays recorded today yet."
                            else -> "No plays recorded yesterday."
                        }
                        Text(message, Modifier.padding(vertical = 20.dp), color = theme.secondaryText)
                    }
                } else if (showArtists) {
                    itemsIndexed(day.topArtists, key = { _, artist -> artist.artistName }) { index, artist ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            HistoryRank(index + 1)
                            Text(artist.artistName, Modifier.weight(1f), color = theme.primaryText,
                                style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(playsLabel(artist.playCount), color = theme.secondaryText, style = MaterialTheme.typography.bodySmall)
                        }
                        HorizontalDivider(color = theme.border)
                    }
                } else {
                    itemsIndexed(day.topSongs, key = { _, song -> song.key }) { index, song ->
                        val track = song.latest
                        val uri = TrackIdentityResolver.normalizeSpotifyUri(track.spotifyUri)
                        val playing = day.date == today && song.isPlaying
                        val summary = if (playing) "${playsLabel(song.plays)} · Playing now" else playsLabel(song.plays)
                        HistorySongRow(track.title, track.artist, track.albumArtUrl, summary, playing,
                            onOpen = { onOpenSong(song.toMemoryEntry(uri)) },
                            onPlay = { onPlay(track.title, track.artist, uri, track.sourcePackage) },
                            rank = index + 1)
                    }
                }
            }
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

@Composable
private fun HistoryRank(rank: Int) {
    val theme = LocalAdaptiveTheme.current
    Text(rank.toString(), Modifier.width(24.dp), style = MaterialTheme.typography.labelMedium,
        color = if (rank <= 3) theme.primaryAccent else theme.secondaryText)
}

@Composable
private fun HistorySongRow(
    title: String,
    artist: String,
    artwork: String?,
    summary: String,
    playing: Boolean,
    onOpen: () -> Unit,
    onPlay: () -> Unit,
    rank: Int? = null
) {
    val theme = LocalAdaptiveTheme.current
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (rank != null) HistoryRank(rank)
        Box(Modifier.size(44.dp).clip(RoundedCornerShape(8.dp)).background(theme.cardSurface), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.MusicNote, null, Modifier.size(20.dp), tint = theme.secondaryText)
            if (!artwork.isNullOrBlank()) AsyncImage(artwork, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, color = theme.primaryText, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(artist, style = MaterialTheme.typography.bodySmall, color = theme.secondaryText, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(summary, style = MaterialTheme.typography.bodySmall, color = if (playing) theme.primaryAccent else theme.secondaryText)
        }
        IconButton(onClick = onPlay) { Icon(Icons.Rounded.PlayArrow, "Play $title", tint = theme.primaryAccent) }
    }
    HorizontalDivider(color = theme.border)
}

@Composable
internal fun HistoryPageNavigation(label: String, canGoBack: Boolean, canGoForward: Boolean, onBack: () -> Unit, onForward: () -> Unit) {
    val theme = LocalAdaptiveTheme.current
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
        TextButton(onClick = onBack, enabled = canGoBack) { Text("Previous") }
        Text(label, style = MaterialTheme.typography.bodySmall, color = theme.secondaryText)
        TextButton(onClick = onForward, enabled = canGoForward) { Text("Next") }
    }
}
