package com.tunemind.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.tunemind.app.data.local.CrossAppTrackEntity
import com.tunemind.app.domain.memory.ArtistListeningStats
import com.tunemind.app.domain.memory.OverallListeningStats
import com.tunemind.app.domain.memory.UnifiedPlayEvent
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

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
internal fun FlowListeningHistory(
    mode: Int,
    onModeChange: (Int) -> Unit,
    plays: List<UnifiedPlayEvent>,
    stats: OverallListeningStats,
    library: List<CrossAppTrackEntity>,
    nowMs: Long,
    onOpenArchive: (LocalDate?) -> Unit,
    onRefresh: () -> Unit,
    onPlay: (String, String, String?, String) -> Unit,
    isPlaying: (String?, String?, String?) -> Boolean,
    onOpenSong: (TrackMemoryEntry) -> Unit,
    onOpenArtist: (ArtistListeningStats) -> Unit
) {
    val theme = LocalAdaptiveTheme.current
    val context = LocalContext.current
    val zone = ZoneId.systemDefault()
    val today = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate()
    val history = remember(plays, today, zone) { summarizeRecentHistory(plays, today, zone) }
    var yesterdaySelected by rememberSaveable { mutableStateOf(false) }
    val replayDate = if (yesterdaySelected) today.minusDays(1) else today
    val slice = when {
        mode == 0 -> history.recent
        yesterdaySelected -> history.yesterday
        else -> history.today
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
        else -> slice.songs.size
    }
    var requestedPage by rememberSaveable(mode, today.toString(), yesterdaySelected) { mutableIntStateOf(0) }
    val lastPage = (count - 1).coerceAtLeast(0) / HISTORY_PAGE_SIZE
    val page = requestedPage.coerceIn(0, lastPage)
    val start = page * HISTORY_PAGE_SIZE
    val end = minOf(start + HISTORY_PAGE_SIZE, count)
    val listState = rememberLazyListState()
    LaunchedEffect(mode, page, today, yesterdaySelected) {
        requestedPage = page
        listState.scrollToItem(0)
    }
    val timeFormat = remember(context) { android.text.format.DateFormat.getTimeFormat(context) }

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("All time · ${playsLabel(stats.totalVerifiedPlays)}", Modifier.weight(1f),
                style = MaterialTheme.typography.bodySmall, color = theme.secondaryText)
            TextButton(onClick = { onOpenArchive(null) }) { Text("Full history") }
            IconButton(onClick = onRefresh) { Icon(Icons.Rounded.Refresh, "Refresh history", tint = theme.secondaryText) }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("Recent", "Most played", "Top artists", "Daily Replay").forEachIndexed { index, label ->
                FilterChip(selected = mode == index, onClick = { onModeChange(index) }, label = { Text(label) })
            }
        }
        if (mode == 3) {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                listOf("Today", "Yesterday").forEachIndexed { index, label ->
                    SegmentedButton(
                        selected = yesterdaySelected == (index == 1),
                        onClick = { yesterdaySelected = index == 1 },
                        shape = SegmentedButtonDefaults.itemShape(index, 2),
                        label = { Text(label) }
                    )
                }
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f).padding(vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                val heading = when (mode) {
                    0 -> "Last 7 days"
                    1 -> "Most played songs"
                    2 -> "Top artists"
                    else -> replayDate.format(DateTimeFormatter.ofPattern("EEE, MMM d"))
                }
                Text(heading, style = MaterialTheme.typography.titleMedium, color = theme.primaryText)
                if (mode == 0 || mode == 3) {
                    val duration = formatHistoryListenTime(slice.listeningMs).takeIf { slice.listeningMs > 0 }
                    Text(listOfNotNull(playsLabel(slice.plays), "${slice.songs.size} ${if (slice.songs.size == 1) "song" else "songs"}", duration).joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall, color = theme.secondaryText)
                }
            }
            if (mode == 3 && count > 0) TextButton(onClick = { onOpenArchive(replayDate) }) { Text("Play times") }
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
                    1, 2 -> "Your rankings will appear as you listen."
                    else -> if (yesterdaySelected) "No plays recorded yesterday." else "No plays recorded today yet."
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
                else -> items(slice.songs.subList(start, end), key = { "history:${it.key}" }) { song ->
                    val track = song.latest
                    val uri = TrackIdentityResolver.normalizeSpotifyUri(track.spotifyUri)
                    val playingNow = song.isPlaying && (mode == 0 || !yesterdaySelected)
                    val lastPlayed = if (mode == 3) timeFormat.format(java.util.Date(track.playedAtMs))
                        else formatRelativeAgoLive(track.playedAtMs, nowMs)
                    val countAndTime = if (playingNow) "${playsLabel(song.plays)} · Playing now"
                        else "${playsLabel(song.plays)} · $lastPlayed"
                    val detail = TrackMemoryEntry(
                        entryId = track.playId, sourcePackage = track.sourcePackage, providerTrackId = uri,
                        title = track.title, artist = track.artist, album = track.album,
                        distinctAppearanceCount = song.plays,
                        firstObservedAppearanceAtMs = song.firstPlayedAtMs, lastObservedAppearanceAtMs = track.playedAtMs,
                        supportingObservationIds = emptyList(), identityBasis = TrackIdentityBasis.METADATA_FINGERPRINT,
                        evidenceQuality = MemoryEvidenceQuality.SUPPORTED_IDENTITY, historyMayBeIncomplete = false,
                        appearances = emptyList(), trackId = track.trackId.ifBlank {
                            TrackIdentityResolver.resolveCanonicalTrackId(spotifyUri = uri, title = track.title, artist = track.artist)
                        }
                    )
                    HistorySongRow(track.title, track.artist, track.albumArtUrl, countAndTime, playingNow,
                        onOpen = { onOpenSong(detail) }, onPlay = { onPlay(track.title, track.artist, uri, track.sourcePackage) })
                }
            }
        }
    }
}

private fun playsLabel(count: Int): String = "$count ${if (count == 1) "play" else "plays"}"

@Composable
private fun HistorySongRow(
    title: String,
    artist: String,
    artwork: String?,
    summary: String,
    playing: Boolean,
    onOpen: () -> Unit,
    onPlay: () -> Unit
) {
    val theme = LocalAdaptiveTheme.current
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onOpen).padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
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
