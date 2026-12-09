package com.tunemind.app.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tunemind.app.data.local.CrossAppPlayRecorder
import com.tunemind.app.data.local.CrossAppTrackEntity
import com.tunemind.app.data.local.DetectedPlayerTab
import com.tunemind.app.data.local.TuneMindPlaylistWithTracks
import com.tunemind.app.domain.model.TrackIdentityResolver
import com.tunemind.app.provider.LocalAudioMatch
import com.tunemind.app.provider.TuneMindInAppPlayer
import com.tunemind.app.ui.TrackVaultUiStatus
import com.tunemind.app.ui.components.SongMemorySheetTarget
import com.tunemind.app.ui.components.TuneMindTrackCard
import com.tunemind.app.ui.components.UniversalSongMemoryProfileSheet
import com.tunemind.app.ui.theme.LocalAdaptiveTheme
import com.tunemind.app.util.PermissionUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

private fun playerAccentColor(packageName: String): Color {
    val pkg = packageName.lowercase(Locale.ROOT)
    return when {
        pkg.contains("youtube.music") -> Color(0xFFFF4B4B)
        pkg.contains("boomplay") -> Color(0xFF00E5FF)
        pkg.contains("spotify") -> Color(0xFF1DB954)
        pkg.contains("audiomack") -> Color(0xFFFFA200)
        pkg.contains("deezer") -> Color(0xFFA855F7)
        pkg.contains("soundcloud") -> Color(0xFFFF6B2B)
        pkg.contains("tunemind") -> Color(0xFF38BDF8)
        else -> Color(0xFF10B981)
    }
}

private fun formatDurationLabel(ms: Long): String {
    val totalMinutes = (ms / 60_000L).coerceAtLeast(0L)
    val hours = totalMinutes / 60L
    val mins = totalMinutes % 60L
    return when {
        hours > 0 -> "${hours}h ${mins}m"
        totalMinutes > 0 -> "${totalMinutes}m"
        ms >= 1000 -> "${ms / 1000}s"
        else -> "0m"
    }
}

private fun formatTrackDurationMmSs(ms: Long): String {
    if (ms <= 0L) return ""
    val totalSec = ms / 1000L
    return "%d:%02d".format(totalSec / 60L, totalSec % 60L)
}

/**
 * Player-Agnostic Cross-App Music Library inside Flow -> Library.
 *
 * Accommodates ALL music players equally without any Spotify-locked hub:
 * - "All Music": every song observed across all detected music players (+ per-player filter pills)
 * - "Saved": tracks bookmarked from Agents, For You, Search, or any screen inside TuneMind
 * - "Playlists": TuneMind universal playlists (AI Agent mixes + manual)
 * - "Phone Audio": local device audio upgraded to match Universal Song Card presentation
 */
@Composable
fun CrossAppLibrarySection(
    libraryTracks: List<CrossAppTrackEntity>,
    detectedPlayerTabs: List<DetectedPlayerTab>,
    playlists: List<TuneMindPlaylistWithTracks>,
    resolvePlayCount: (title: String?, artist: String?, uri: String?) -> Int = { _, _, _ -> 0 },
    isTrackCurrentlyPlaying: (title: String, artist: String) -> Boolean,
    resolveTrackVaultStatus: (title: String, artist: String) -> Pair<Boolean, Int>,
    onPlayTrack: (title: String, artist: String, preferredPackage: String?) -> Unit,
    onToggleLike: (canonicalTrackKey: String, liked: Boolean) -> Unit,
    onToggleTrackVault: (title: String, artist: String, sourcePackage: String) -> Unit,
    onAskAgentAboutTrack: (title: String, artist: String) -> Unit,
    onOpenPlaylistsManager: () -> Unit,
    onOpenPlaylistByName: ((String) -> Unit)? = null,
    onSaveTrackToLibrary: ((title: String, artist: String, sourcePkg: String?, album: String?, durationMs: Long) -> Unit)? = null
) {
    val theme = LocalAdaptiveTheme.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var hasAudioPerm by remember { mutableStateOf(PermissionUtils.hasAudioStoragePermission(context)) }
    var inspectedLibraryTrack by remember { mutableStateOf<CrossAppTrackEntity?>(null) }
    var inspectedLocalTrack by remember { mutableStateOf<LocalAudioMatch?>(null) }
    var localPhoneTracks by remember { mutableStateOf<List<LocalAudioMatch>>(emptyList()) }
    var localPermBanner by remember { mutableStateOf<String?>(null) }
    val audioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasAudioPerm = granted || PermissionUtils.hasAudioStoragePermission(context)
        if (!hasAudioPerm &&
            PermissionUtils.isRuntimePermissionPermanentlyDeniedAfterResult(
                context = context,
                permission = PermissionUtils.audioStoragePermissionName(),
                granted = false
            )
        ) {
            PermissionUtils.openAppDetailsSettings(context)
            localPermBanner = "Open Permissions → Music & Audio → Allow to access your downloaded songs."
        }
    }

    LaunchedEffect(hasAudioPerm) {
        if (hasAudioPerm) {
            localPhoneTracks = withContext(Dispatchers.IO) {
                TuneMindInAppPlayer.queryLocalAudioLibrary(context, limit = 180)
            }
        } else {
            localPhoneTracks = emptyList()
        }
    }

    // Primary tabs: "ALL", "SAVED", "TUNEMIND_PLAYLISTS", "LOCAL_FILES"
    var selectedTabKey by rememberSaveable { mutableStateOf("ALL") }
    // Optional player scope filter inside "ALL": "ALL_PLAYERS" or specific packageName
    var selectedPlayerFilter by rememberSaveable { mutableStateOf("ALL_PLAYERS") }

    val savedTracks = remember(libraryTracks) { libraryTracks.filter { it.isLiked } }
    val savedTrackKeys = remember(savedTracks) {
        savedTracks.map { TrackIdentityResolver.buildNormalizedMatchKey(it.title, it.artist) }.toSet()
    }
    val tuneMindPlaylists = remember(playlists) {
        playlists.filter { !it.playlist.playlistId.startsWith("spotify_playlist_") }
    }

    val activePlayerTabs = remember(detectedPlayerTabs, libraryTracks) {
        if (detectedPlayerTabs.isNotEmpty()) {
            detectedPlayerTabs
        } else {
            libraryTracks
                .mapNotNull { tr -> tr.primarySourcePackage.takeIf { it.isNotBlank() && it != "unknown_player" } }
                .distinct()
                .map { pkg ->
                    DetectedPlayerTab(
                        packageName = pkg,
                        displayName = CrossAppPlayRecorder.resolveFriendlyPlayerName(pkg),
                        trackCount = libraryTracks.count { it.primarySourcePackage.equals(pkg, true) },
                        totalPlays = 0,
                        totalListenedMs = 0L,
                        lastPlayedAtMs = libraryTracks
                            .filter { it.primarySourcePackage.equals(pkg, true) }
                            .maxOfOrNull { it.lastPlayedAtMs } ?: 0L
                    )
                }
        }
    }

    val visibleTracks = remember(libraryTracks, savedTracks, selectedTabKey, selectedPlayerFilter) {
        val raw = when (selectedTabKey) {
            "ALL" -> {
                if (selectedPlayerFilter == "ALL_PLAYERS") {
                    libraryTracks
                } else {
                    libraryTracks.filter { track ->
                        track.primarySourcePackage.equals(selectedPlayerFilter, ignoreCase = true) ||
                            track.sourcePackagesCsv.split(",").any {
                                it.trim().equals(selectedPlayerFilter, ignoreCase = true)
                            }
                    }
                }
            }
            "SAVED" -> savedTracks
            else -> emptyList()
        }
        raw.distinctBy {
            TrackIdentityResolver.buildNormalizedMatchKey(it.title, it.artist)
        }
    }

    val activeTabMeta = remember(
        activePlayerTabs,
        selectedTabKey,
        selectedPlayerFilter,
        libraryTracks,
        savedTracks,
        tuneMindPlaylists,
        localPhoneTracks,
        hasAudioPerm
    ) {
        when (selectedTabKey) {
            "ALL" -> {
                val filterName = activePlayerTabs.firstOrNull {
                    it.packageName.equals(selectedPlayerFilter, ignoreCase = true)
                }?.displayName
                val title = if (filterName != null) "$filterName Songs" else "All Music Library"
                val subtitle = if (filterName != null) {
                    "${visibleTracks.size} observed track${if (visibleTracks.size == 1) "" else "s"} from $filterName"
                } else {
                    "${libraryTracks.size} song${if (libraryTracks.size == 1) "" else "s"} across ${activePlayerTabs.size.coerceAtLeast(1)} music player${if (activePlayerTabs.size == 1) "" else "s"}"
                }
                val accent = if (filterName != null) playerAccentColor(selectedPlayerFilter) else theme.primaryAccent
                Triple(title, subtitle, accent)
            }
            "SAVED" -> Triple(
                "Saved in TuneMind",
                "${savedTracks.size} bookmarked song${if (savedTracks.size == 1) "" else "s"} from Agents & Discovery",
                Color(0xFFFB7185)
            )
            "TUNEMIND_PLAYLISTS" -> Triple(
                "TuneMind Playlists",
                "${tuneMindPlaylists.size} universal mix${if (tuneMindPlaylists.size == 1) "" else "es"} (AI Agent + Manual)",
                Color(0xFF38BDF8)
            )
            else -> Triple(
                "Phone Audio",
                if (hasAudioPerm) "${localPhoneTracks.size} downloaded audio file${if (localPhoneTracks.size == 1) "" else "s"}" else "Allow storage access to scan local audio",
                Color(0xFF10B981)
            )
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // 1. Clean Agnostic Library Tabs (All Music | Saved | Playlists | Phone Audio)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(bottom = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            PlayerFilterPill(
                label = "All Music (${libraryTracks.size})",
                accent = theme.primaryAccent,
                selected = selectedTabKey == "ALL",
                onClick = { selectedTabKey = "ALL" }
            )
            PlayerFilterPill(
                label = "Saved (${savedTracks.size})",
                accent = Color(0xFFFB7185),
                selected = selectedTabKey == "SAVED",
                onClick = { selectedTabKey = "SAVED" }
            )
            PlayerFilterPill(
                label = "Playlists (${tuneMindPlaylists.size})",
                accent = Color(0xFF38BDF8),
                selected = selectedTabKey == "TUNEMIND_PLAYLISTS",
                onClick = { selectedTabKey = "TUNEMIND_PLAYLISTS" }
            )
            PlayerFilterPill(
                label = if (hasAudioPerm) "Phone Audio (${localPhoneTracks.size})" else "Phone Audio",
                accent = Color(0xFF10B981),
                selected = selectedTabKey == "LOCAL_FILES",
                onClick = {
                    hasAudioPerm = PermissionUtils.hasAudioStoragePermission(context)
                    selectedTabKey = "LOCAL_FILES"
                }
            )
        }

        // 2. Active Library Context Card
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(
                    Brush.horizontalGradient(
                        listOf(
                            activeTabMeta.third.copy(alpha = 0.16f),
                            theme.cardSurface.copy(alpha = 0.85f)
                        )
                    )
                )
                .border(1.dp, activeTabMeta.third.copy(alpha = 0.28f), RoundedCornerShape(16.dp))
                .padding(horizontal = 14.dp, vertical = 11.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(activeTabMeta.third.copy(alpha = 0.2f))
                    ) {
                        Icon(
                            imageVector = when (selectedTabKey) {
                                "SAVED" -> Icons.Rounded.Bookmark
                                "TUNEMIND_PLAYLISTS" -> Icons.Rounded.QueueMusic
                                "LOCAL_FILES" -> Icons.Rounded.PhoneAndroid
                                else -> Icons.Rounded.LibraryMusic
                            },
                            contentDescription = null,
                            tint = activeTabMeta.third,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = activeTabMeta.first,
                            color = theme.primaryText,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = activeTabMeta.second,
                            color = theme.secondaryText,
                            fontSize = 11.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                if (selectedTabKey == "TUNEMIND_PLAYLISTS") {
                    Text(
                        text = "Manage",
                        color = activeTabMeta.third,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(RoundedCornerShape(10.dp))
                            .background(activeTabMeta.third.copy(alpha = 0.14f))
                            .clickable { onOpenPlaylistsManager() }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }
        }

        // 3. Multi-Player Filter Bar inside All Music (when multiple players detected)
        if (selectedTabKey == "ALL" && activePlayerTabs.size > 1) {
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                PlayerFilterPill(
                    label = "All Players",
                    accent = theme.primaryAccent,
                    selected = selectedPlayerFilter == "ALL_PLAYERS",
                    onClick = { selectedPlayerFilter = "ALL_PLAYERS" }
                )
                activePlayerTabs.forEach { tab ->
                    PlayerFilterPill(
                        label = "${tab.displayName} (${tab.trackCount})",
                        accent = playerAccentColor(tab.packageName),
                        selected = selectedPlayerFilter.equals(tab.packageName, ignoreCase = true),
                        onClick = { selectedPlayerFilter = tab.packageName }
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        // 4. Scoped Content Body
        when {
            selectedTabKey == "LOCAL_FILES" -> {
                if (!hasAudioPerm) {
                    LibraryEmptyCard(
                        title = "Allow Phone Audio Access",
                        body = localPermBanner ?: "Grant Music & Audio permission so TuneMind can scan and play songs stored on your phone.",
                        ctaLabel = "Allow Audio Access",
                        onCtaClick = {
                            runCatching {
                                audioPermissionLauncher.launch(PermissionUtils.audioStoragePermissionName())
                            }.onFailure {
                                PermissionUtils.openAppDetailsSettings(context)
                            }
                        }
                    )
                } else if (localPhoneTracks.isEmpty()) {
                    LibraryEmptyCard(
                        title = "No Downloaded Audio Found",
                        body = "Downloaded MP3/M4A/AAC songs on your device will appear here cleanly once Android indexes your storage.",
                        ctaLabel = "Rescan Phone Storage",
                        onCtaClick = {
                            scope.launch {
                                localPhoneTracks = withContext(Dispatchers.IO) {
                                    TuneMindInAppPlayer.queryLocalAudioLibrary(context, limit = 180)
                                }
                            }
                        }
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = 110.dp)
                    ) {
                        items(
                            items = localPhoneTracks,
                            key = { it.contentUri.toString() },
                            contentType = { "local_universal_track" }
                        ) { localTrack ->
                            val cleanArtist = localTrack.artist.ifBlank { "Device Audio" }
                            val isPlaying = isTrackCurrentlyPlaying(localTrack.title, cleanArtist)
                            val (inVault, freshness) = resolveTrackVaultStatus(localTrack.title, cleanArtist)
                            val plays = resolvePlayCount(localTrack.title, cleanArtist, null)
                            val localKey = TrackIdentityResolver.buildNormalizedMatchKey(localTrack.title, cleanArtist)
                            val isSaved = localKey in savedTrackKeys
                            val durLabel = formatTrackDurationMmSs(localTrack.durationMs)
                            val subline = listOfNotNull(
                                localTrack.album.takeIf { it.isNotBlank() },
                                durLabel.takeIf { it.isNotBlank() }
                            ).joinToString(" · ").ifBlank { "Downloaded Audio" }

                            TuneMindTrackCard(
                                title = localTrack.title,
                                artist = cleanArtist,
                                subtitle = subline,
                                appLabel = "Phone Audio",
                                playCount = plays,
                                showUnplayedLabel = true,
                                zeroPlayLabel = "On your phone",
                                isCurrentlyPlaying = isPlaying,
                                freshnessPercent = if (inVault || plays > 0) freshness else null,
                                isCoolingDown = inVault,
                                accentColor = if (isPlaying) Color(0xFF10B981) else Color(0xFF10B981),
                                trailingActions = {
                                    IconButton(
                                        onClick = {
                                            if (onSaveTrackToLibrary != null) {
                                                onSaveTrackToLibrary(
                                                    localTrack.title,
                                                    cleanArtist,
                                                    context.packageName,
                                                    localTrack.album.ifBlank { null },
                                                    localTrack.durationMs
                                                )
                                            } else {
                                                onToggleLike(localKey, !isSaved)
                                            }
                                        },
                                        modifier = Modifier.size(32.dp)
                                    ) {
                                        Icon(
                                            imageVector = if (isSaved) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                                            contentDescription = "Save to Library",
                                            tint = if (isSaved) Color(0xFFFB7185) else Color.White.copy(alpha = 0.48f),
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                },
                                onPlayClick = {
                                    TuneMindInAppPlayer.playLocalUri(
                                        context = context,
                                        uri = localTrack.contentUri,
                                        title = localTrack.title,
                                        artist = cleanArtist,
                                        album = localTrack.album.ifBlank { null },
                                        expectedDurationMs = localTrack.durationMs
                                    )
                                },
                                onCardClick = { inspectedLocalTrack = localTrack },
                                onMoreClick = { inspectedLocalTrack = localTrack }
                            )
                        }
                    }
                }
            }

            selectedTabKey == "TUNEMIND_PLAYLISTS" -> {
                if (tuneMindPlaylists.isEmpty()) {
                    LibraryEmptyCard(
                        title = "No TuneMind Playlists Yet",
                        body = "Ask TuneMind's agent to build a mix or create a custom playlist manually—songs from any player live together cleanly here.",
                        ctaLabel = "Create TuneMind Playlist",
                        onCtaClick = onOpenPlaylistsManager
                    )
                } else {
                    val durationByKey = remember(libraryTracks) {
                        libraryTracks.associate {
                            TrackIdentityResolver.buildNormalizedMatchKey(it.title, it.artist) to it.durationMs
                        }
                    }
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(bottom = 110.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(tuneMindPlaylists, key = { it.playlist.playlistId }) { pl ->
                            val totalPlaylistMs = pl.tracks.sumOf { pt ->
                                durationByKey[TrackIdentityResolver.buildNormalizedMatchKey(pt.title, pt.artist)] ?: 0L
                            }
                            val metaParts = listOfNotNull(
                                "${pl.tracks.size} song${if (pl.tracks.size == 1) "" else "s"}",
                                totalPlaylistMs.takeIf { it > 0L }?.let { formatDurationLabel(it) },
                                pl.playlist.moodOrAudience.takeIf { it.isNotBlank() }
                            ).joinToString(" · ")
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(theme.cardSurface.copy(alpha = 0.78f))
                                    .border(1.dp, theme.border.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
                                    .clickable {
                                        onOpenPlaylistByName?.invoke(pl.playlist.name)
                                            ?: onOpenPlaylistsManager()
                                    }
                                    .padding(14.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                        Box(
                                            contentAlignment = Alignment.Center,
                                            modifier = Modifier
                                                .size(42.dp)
                                                .clip(RoundedCornerShape(12.dp))
                                                .background(Color(0xFF38BDF8).copy(alpha = 0.16f))
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.QueueMusic,
                                                contentDescription = null,
                                                tint = Color(0xFF38BDF8),
                                                modifier = Modifier.size(21.dp)
                                            )
                                        }
                                        Spacer(modifier = Modifier.width(12.dp))
                                        Column {
                                            Text(
                                                text = pl.playlist.name,
                                                color = theme.primaryText,
                                                fontSize = 14.5.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            Text(
                                                text = metaParts,
                                                color = theme.secondaryText,
                                                fontSize = 12.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        pl.tracks.firstOrNull()?.let { firstTrack ->
                                            IconButton(
                                                onClick = {
                                                    onPlayTrack(
                                                        firstTrack.title,
                                                        firstTrack.artist,
                                                        firstTrack.sourcePlayer.takeIf { it != "unknown_player" }
                                                    )
                                                }
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Rounded.PlayArrow,
                                                    contentDescription = "Play playlist",
                                                    tint = Color(0xFF38BDF8)
                                                )
                                            }
                                        }
                                        Icon(
                                            imageVector = Icons.Rounded.ChevronRight,
                                            contentDescription = "Open playlist",
                                            tint = theme.secondaryText.copy(alpha = 0.6f),
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            visibleTracks.isEmpty() -> {
                LibraryEmptyCard(
                    title = if (selectedTabKey == "SAVED") "No Saved Songs Yet" else "Listening Across All Players",
                    body = if (selectedTabKey == "SAVED") {
                        "Tap the Bookmark icon on any song recommended by the Agent, in For You, or anywhere in TuneMind to keep it saved here."
                    } else {
                        "Play a song in any music app on your phone or inside TuneMind — every player is detected and cataloged here automatically."
                    },
                    ctaLabel = null,
                    onCtaClick = {}
                )
            }

            else -> {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 110.dp)
                ) {
                    items(
                        items = visibleTracks,
                        key = { it.canonicalTrackKey },
                        contentType = { "track_row" }
                    ) { track ->
                        val isPlaying = isTrackCurrentlyPlaying(track.title, track.artist)
                        val (inVault, freshness) = resolveTrackVaultStatus(track.title, track.artist)
                        val playerPkg = if (selectedTabKey == "ALL" && selectedPlayerFilter != "ALL_PLAYERS") {
                            selectedPlayerFilter
                        } else {
                            track.primarySourcePackage
                        }
                        val playerLabel = CrossAppPlayRecorder.resolveFriendlyPlayerName(playerPkg)
                        val accent = if (isPlaying) Color(0xFF10B981) else playerAccentColor(playerPkg)
                        val truePlayCount = resolvePlayCount(track.title, track.artist, null)
                        val durLabel = formatTrackDurationMmSs(track.durationMs)
                        val subtitleText = listOfNotNull(
                            track.genre.takeIf { it.isNotBlank() && it != "Music" },
                            durLabel.takeIf { it.isNotBlank() }
                        ).joinToString(" · ")

                        TuneMindTrackCard(
                            title = track.title,
                            artist = track.artist,
                            subtitle = subtitleText.takeIf { it.isNotBlank() },
                            appLabel = playerLabel,
                            recordingVersion = track.recordingVersion,
                            playCount = truePlayCount,
                            showUnplayedLabel = true,
                            zeroPlayLabel = if (track.isLiked) "Saved in TuneMind" else "0 observed plays",
                            isCurrentlyPlaying = isPlaying,
                            freshnessPercent = if (inVault || truePlayCount > 0) freshness else null,
                            isCoolingDown = inVault,
                            accentColor = accent,
                            albumArtUrl = track.albumArtUrl,
                            trackId = track.trackId,
                            trailingActions = {
                                IconButton(
                                    onClick = { onToggleLike(track.canonicalTrackKey, !track.isLiked) },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(
                                        imageVector = if (track.isLiked) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                                        contentDescription = "Save to TuneMind Library",
                                        tint = if (track.isLiked) Color(0xFFFB7185) else theme.secondaryText.copy(alpha = 0.55f),
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            },
                            onPlayClick = {
                                onPlayTrack(
                                    track.title,
                                    track.artist,
                                    playerPkg.takeIf { it != "unknown_player" }
                                )
                            },
                            onCardClick = { inspectedLibraryTrack = track },
                            onMoreClick = { inspectedLibraryTrack = track }
                        )
                    }
                }
            }
        }
    }

    inspectedLibraryTrack?.let { tr ->
        val (inVault, freshness) = resolveTrackVaultStatus(tr.title, tr.artist)
        val truePlayCount = resolvePlayCount(tr.title, tr.artist, null)
        val pkg = if (selectedTabKey == "ALL" && selectedPlayerFilter != "ALL_PLAYERS") {
            selectedPlayerFilter
        } else {
            tr.primarySourcePackage
        }
        UniversalSongMemoryProfileSheet(
            target = SongMemorySheetTarget(
                title = tr.title,
                artist = tr.artist,
                album = tr.album.takeIf { it.isNotBlank() },
                recordingId = tr.recordingId.takeIf { it.isNotBlank() },
                trackId = tr.trackId,
                sourcePackage = pkg,
                albumArtUrl = tr.albumArtUrl,
                playCountHint = truePlayCount,
                vaultStatusHint = TrackVaultUiStatus(
                    freshnessPercent = freshness,
                    isCoolingDown = inVault,
                    isInVault = inVault,
                    isInFresh = !inVault && freshness >= 70
                )
            ),
            onDismiss = { inspectedLibraryTrack = null },
            onPlayNow = {
                onPlayTrack(tr.title, tr.artist, pkg.takeIf { it != "unknown_player" })
            },
            onMoveToResting = if (!inVault) {
                { onToggleTrackVault(tr.title, tr.artist, pkg) }
            } else null,
            onMoveToFresh = if (inVault) {
                { onToggleTrackVault(tr.title, tr.artist, pkg) }
            } else null,
            onAskAgent = {
                onAskAgentAboutTrack(tr.title, tr.artist)
            }
        )
    }

    inspectedLocalTrack?.let { local ->
        val cleanArtist = local.artist.ifBlank { "Device Audio" }
        val (inVault, freshness) = resolveTrackVaultStatus(local.title, cleanArtist)
        val plays = resolvePlayCount(local.title, cleanArtist, null)
        val cid = TrackIdentityResolver.buildDeterministicTrackId(local.title, cleanArtist)
        UniversalSongMemoryProfileSheet(
            target = SongMemorySheetTarget(
                title = local.title,
                artist = cleanArtist,
                album = local.album.ifBlank { "Phone Audio" },
                trackId = cid,
                sourcePackage = context.packageName,
                playCountHint = plays,
                vaultStatusHint = TrackVaultUiStatus(
                    freshnessPercent = freshness,
                    isCoolingDown = inVault,
                    isInVault = inVault,
                    isInFresh = !inVault && freshness >= 70
                )
            ),
            onDismiss = { inspectedLocalTrack = null },
            onPlayNow = {
                TuneMindInAppPlayer.playLocalUri(
                    context = context,
                    uri = local.contentUri,
                    title = local.title,
                    artist = cleanArtist,
                    album = local.album.ifBlank { null },
                    expectedDurationMs = local.durationMs
                )
            },
            onMoveToResting = if (!inVault) {
                { onToggleTrackVault(local.title, cleanArtist, context.packageName) }
            } else null,
            onMoveToFresh = if (inVault) {
                { onToggleTrackVault(local.title, cleanArtist, context.packageName) }
            } else null,
            onAskAgent = {
                onAskAgentAboutTrack(local.title, cleanArtist)
            }
        )
    }
}

@Composable
private fun PlayerFilterPill(
    label: String,
    accent: Color,
    selected: Boolean,
    onClick: () -> Unit
) {
    val theme = LocalAdaptiveTheme.current
    val bgColor by animateColorAsState(
        targetValue = if (selected) accent.copy(alpha = 0.22f) else theme.cardSurface.copy(alpha = 0.72f),
        label = "player_pill_bg"
    )
    val borderColor by animateColorAsState(
        targetValue = if (selected) accent else theme.border.copy(alpha = 0.45f),
        label = "player_pill_border"
    )
    val textColor by animateColorAsState(
        targetValue = if (selected) theme.primaryText else theme.secondaryText,
        label = "player_pill_text"
    )

    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(20.dp))
            .background(bgColor)
            .border(1.dp, borderColor, RoundedCornerShape(20.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 7.dp)
    ) {
        Text(
            text = label,
            color = textColor,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1
        )
    }
}

@Composable
private fun LibraryEmptyCard(
    title: String,
    body: String,
    ctaLabel: String?,
    onCtaClick: () -> Unit
) {
    val theme = LocalAdaptiveTheme.current
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 18.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(theme.cardSurface.copy(alpha = 0.80f))
            .border(1.dp, theme.border.copy(alpha = 0.45f), RoundedCornerShape(20.dp))
            .padding(22.dp)
    ) {
        Icon(
            imageVector = Icons.Rounded.Headphones,
            contentDescription = null,
            tint = theme.primaryAccent,
            modifier = Modifier.size(34.dp)
        )
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = title,
            color = theme.primaryText,
            fontSize = 15.5.sp,
            fontWeight = FontWeight.Bold
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = body,
            color = theme.secondaryText,
            fontSize = 12.5.sp,
            lineHeight = 18.sp
        )
        if (!ctaLabel.isNullOrBlank()) {
            Spacer(modifier = Modifier.height(14.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(20.dp))
                    .background(theme.primaryAccent)
                    .clickable(onClick = onCtaClick)
                    .padding(horizontal = 18.dp, vertical = 9.dp)
            ) {
                Text(
                    text = ctaLabel,
                    color = Color(0xFF06080E),
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}
