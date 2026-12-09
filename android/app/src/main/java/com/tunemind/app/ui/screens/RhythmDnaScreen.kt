package com.tunemind.app.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.tunemind.app.data.local.CrossAppPlayRecorder
import com.tunemind.app.data.local.CrossAppTasteShiftSummary
import com.tunemind.app.data.local.CrossAppTrackEntity
import com.tunemind.app.data.local.DetectedPlayerTab
import com.tunemind.app.data.local.TuneMindPlaylistWithTracks
import com.tunemind.app.domain.audio.AudioDeviceObserver
import com.tunemind.app.domain.memory.ArtistListeningStats
import com.tunemind.app.domain.memory.ListeningPlayDeduplicator
import com.tunemind.app.domain.memory.OverallListeningStats
import com.tunemind.app.domain.memory.UnifiedPlayEvent
import com.tunemind.app.domain.model.TrackIdentityResolver
import com.tunemind.app.domain.retention.RetentionFeatureFlags
import com.tunemind.app.domain.wrap.WrapPeriodType
import com.tunemind.app.ui.retention.ArtistJourneyDialog
import com.tunemind.app.ui.retention.ConnectionHubDialog
import com.tunemind.app.ui.retention.DailyIntelligenceOverviewCard
import com.tunemind.app.ui.retention.MusicTimeMachineDialog
import com.tunemind.app.ui.wrap.WrapStoryDialog
import com.tunemind.app.domain.model.TrackMemoryEntry
import com.tunemind.app.ui.HearingInsightsState
import com.tunemind.app.ui.TrackVaultUiStatus
import com.tunemind.app.ui.components.MagicalSegmentedTabs
import com.tunemind.app.ui.components.MagicalTabItem
import com.tunemind.app.ui.components.SoftGlassCard
import com.tunemind.app.ui.components.SongMemorySheetTarget
import com.tunemind.app.ui.components.SpotifyAvatarCircle
import com.tunemind.app.ui.components.StudioAmbientBackground
import com.tunemind.app.ui.components.StudioHairlineDivider
import com.tunemind.app.ui.components.StudioSectionHeader
import com.tunemind.app.ui.components.TuneMindTrackCard
import com.tunemind.app.ui.components.UniversalSongMemoryProfileSheet
import com.tunemind.app.ui.components.rememberResolvedArtistPhoto
import com.tunemind.app.ui.theme.LocalAdaptiveTheme
import com.tunemind.app.ui.theme.ThemeBehavior
import com.tunemind.app.ui.theme.ThemePreferences
import java.util.Calendar

private data class CircadianPhase(
    val id: Int,
    val paletteId: String,
    val label: String,
    val hoursLabel: String,
    val targetBpm: Int,
    val color: Color,
    val startAngle: Float,
    val sweepAngle: Float
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RhythmDnaScreen(
    recentTracks: List<TrackMemoryEntry>,
    hearingInsights: HearingInsightsState,
    selectedTargetPlayer: String,
    themePreferences: ThemePreferences,
    onUpdateThemePreferences: (ThemePreferences) -> Unit,
    onSelectTargetPlayer: (String) -> Unit,
    onPlayTrack: (title: String, artist: String, spotifyUri: String?, sourcePackage: String) -> Unit,
    onAskAgentAboutTrack: (title: String, artist: String, freshnessPercent: Int, spotifyUri: String?) -> Unit,
    onSyncAtmosphereToTrack: (title: String, artist: String) -> Unit,
    onQuarantineTrack: (title: String, artist: String) -> Unit,
    listeningStats: OverallListeningStats = OverallListeningStats(),
    cleanPlayHistory: List<UnifiedPlayEvent> = emptyList(),
    crossAppLibraryTracks: List<CrossAppTrackEntity> = emptyList(),
    detectedPlayerTabs: List<DetectedPlayerTab> = emptyList(),
    tuneMindPlaylists: List<TuneMindPlaylistWithTracks> = emptyList(),
    resolvePlayCount: (title: String?, artist: String?, uri: String?) -> Int = { _, _, _ -> 0 },
    isTrackCurrentlyPlaying: (title: String?, artist: String?, uri: String?) -> Boolean = { _, _, _ -> false },
    onToggleLibraryLike: (canonicalTrackKey: String, liked: Boolean) -> Unit = { _, _ -> },
    onOpenPlaylistsManager: () -> Unit = {},
    onOpenPlaylistByName: ((String) -> Unit)? = null,
    onOpenWeeklyReport: () -> Unit = {},
    onOpenHearingHealth: () -> Unit = {},
    onOpenMusicProfile: () -> Unit = {},
    onOpenStats: () -> Unit = {},
    onOpenSearch: () -> Unit = {},
    tasteShiftSummary: CrossAppTasteShiftSummary = CrossAppTasteShiftSummary(),
    onRefreshStats: () -> Unit = {},
    requestedSubDeck: Int? = null,
    onConsumeRequestedSubDeck: () -> Unit = {},
    resolveTrackVaultStatus: (title: String?, artist: String?, uri: String?, trackId: String?) -> TrackVaultUiStatus = { _, _, _, _ -> TrackVaultUiStatus() },
    onToggleTrackVault: ((title: String, artist: String, sourcePkg: String?, uri: String?, trackId: String?) -> Unit)? = null,
    onToggleTrackFresh: ((title: String, artist: String, sourcePkg: String?, uri: String?, trackId: String?) -> Unit)? = null,
    onSaveTrackToLibrary: ((title: String, artist: String, sourcePkg: String?, album: String?, durationMs: Long) -> Unit)? = null,
    onOpenGuide: () -> Unit = {}
) {
    val theme = LocalAdaptiveTheme.current
    val context = LocalContext.current
    var clockEpochMs by remember { mutableStateOf(System.currentTimeMillis()) }
    var openListeningHistory by remember { mutableStateOf(false) }
    if (openListeningHistory) ListeningStudio(
        ListeningStudioTab.HISTORY, onClose = { openListeningHistory = false }, onPlay = onPlayTrack
    )
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(30_000L)
            clockEpochMs = System.currentTimeMillis()
        }
    }
    val nowCalendar = remember(clockEpochMs) {
        Calendar.getInstance().apply { timeInMillis = clockEpochMs }
    }
    val currentHour = nowCalendar.get(Calendar.HOUR_OF_DAY)
    val currentMinute = nowCalendar.get(Calendar.MINUTE)
    val liveClockLabel = "%02d:%02d".format(currentHour, currentMinute)

    val phases = remember {
        listOf(
            CircadianPhase(0, "morning", "Morning", "06:00 – 12:00", 112, Color(0xFF00E5FF), -90f, 82f),
            CircadianPhase(1, "afternoon", "Midday", "12:00 – 17:00", 118, Color(0xFF10B981), 0f, 82f),
            CircadianPhase(2, "evening", "Evening", "17:00 – 22:00", 98, Color(0xFFFFB000), 90f, 82f),
            CircadianPhase(3, "night", "Night", "22:00 – 06:00", 86, Color(0xFFA855F7), 180f, 82f)
        )
    }

    val livePhaseIndex = when (currentHour) {
        in 6..11 -> 0
        in 12..16 -> 1
        in 17..21 -> 2
        else -> 3
    }

    var selectedPhaseIndex by remember { mutableStateOf(livePhaseIndex) }
    LaunchedEffect(livePhaseIndex) {
        selectedPhaseIndex = livePhaseIndex
    }
    val activePhase = phases[selectedPhaseIndex]

    val phaseActivityMap = remember(cleanPlayHistory) {
        val counts = IntArray(4)
        val durationsMs = LongArray(4)
        val cal = Calendar.getInstance()
        for (ev in cleanPlayHistory) {
            cal.timeInMillis = ev.playedAtMs
            val hr = cal.get(Calendar.HOUR_OF_DAY)
            val idx = when (hr) {
                in 6..11 -> 0
                in 12..16 -> 1
                in 17..21 -> 2
                else -> 3
            }
            counts[idx]++
            durationsMs[idx] += ev.listenedMs.coerceAtLeast(0L)
        }
        (0..3).associateWith { idx -> counts[idx] to durationsMs[idx] }
    }
    val (activePhasePlays, activePhaseMs) = phaseActivityMap[selectedPhaseIndex] ?: (0 to 0L)

    var activeSyncTrack by remember { mutableStateOf<TrackMemoryEntry?>(null) }

    val powerTracks = remember(recentTracks, selectedPhaseIndex) {
        val unique = mutableListOf<TrackMemoryEntry>()
        val seenKeys = HashSet<String>(minOf(32, recentTracks.size + 1))
        val seenTitles = HashSet<String>(minOf(32, recentTracks.size + 1))
        for (entry in recentTracks) {
            val t = entry.title
            if (t.isNullOrBlank()) continue
            val key = com.tunemind.app.domain.memory.ListeningPlayDeduplicator.canonicalTrackKey(t, entry.artist)
            val normTitle = key.substringBefore('|', "")
            val normArtist = key.substringAfter('|', "")
            val isDup = key in seenKeys || (normArtist.isBlank() && normTitle in seenTitles)
            if (!isDup) {
                seenKeys.add(key)
                if (normTitle.isNotBlank()) seenTitles.add(normTitle)
                unique.add(entry)
                if (unique.size >= 16) break
            }
        }
        if (unique.size <= 5) unique
        else {
            val offset = (selectedPhaseIndex * 2) % maxOf(1, unique.size)
            (unique.drop(offset) + unique.take(offset)).take(5)
        }
    }

    val topArtists = remember(listeningStats.topArtists, recentTracks) {
        if (listeningStats.topArtists.isNotEmpty()) {
            listeningStats.topArtists.take(3).map { it.artistName }
        } else {
            recentTracks
                .mapNotNull { it.artist?.trim()?.takeIf { a -> a.isNotBlank() && !a.equals("Unknown Artist", ignoreCase = true) } }
                .groupingBy { it }
                .eachCount()
                .entries
                .sortedByDescending { it.value }
                .map { it.key }
                .take(3)
        }
    }

    val dbValue = hearingInsights.estimatedAverageDb.toInt().coerceIn(40, 108)
    val (hearingStatus, hearingColor) = when {
        dbValue >= 92 -> "High Risk" to Color(0xFFFF4D6D)
        dbValue >= 85 -> "Loud" to Color(0xFFFFB000)
        dbValue >= 80 -> "Moderate" to theme.primaryAccent
        else -> "Safe" to Color(0xFF10B981)
    }
    // Strictly sanitize against phone model / OEM names & prefer live transducer snapshot
    val audioRouteLabel = AudioDeviceObserver.sanitizeOutputDeviceLabel(
        raw = hearingInsights.activeSnapshot?.productName ?: hearingInsights.activeAudioDevice?.deviceName,
        transducerCategory = hearingInsights.activeSnapshot?.transducerCategory
    )

    // 0 = Overview, 1 = Cross-App Library, 2 = History
    var activeRhythmSubDeck by rememberSaveable { mutableStateOf(requestedSubDeck?.takeIf { it in 0..2 } ?: 0) }
    if (requestedSubDeck != null && requestedSubDeck in 0..2 && activeRhythmSubDeck != requestedSubDeck) {
        activeRhythmSubDeck = requestedSubDeck
    }
    // 0 = Recently Played, 1 = Most Played, 2 = Top Artists, 3 = Daily Replay
    var historyFilterMode by rememberSaveable { mutableStateOf(0) }
    var selectedHistoryArtist by remember { mutableStateOf<ArtistListeningStats?>(null) }
    var showTimeMachine by remember { mutableStateOf(false) }
    var showConnectionHub by remember { mutableStateOf(false) }
    var showOverviewWrapStory by remember { mutableStateOf(false) }
    var artistJourneyTarget by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(requestedSubDeck) {
        if (requestedSubDeck != null && requestedSubDeck in 0..2) {
            activeRhythmSubDeck = requestedSubDeck
            onConsumeRequestedSubDeck()
        }
    }

    LaunchedEffect(activeRhythmSubDeck) {
        if (activeRhythmSubDeck == 0 || activeRhythmSubDeck == 2) {
            onRefreshStats()
        }
    }

    val screenTitle = when (activeRhythmSubDeck) {
        1 -> "Library"
        2 -> "History"
        else -> "Flow"
    }

    val activeSubDeckAccent = when (activeRhythmSubDeck) {
        1 -> Color(0xFF38BDF8)
        2 -> Color(0xFF00E5FF)
        else -> theme.primaryAccent
    }

    StudioAmbientBackground(accentOverride = activeSubDeckAccent) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(horizontal = 20.dp)
        ) {
            Spacer(modifier = Modifier.height(14.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = screenTitle,
                    color = Color(0xFFF8FAFC),
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.4).sp
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    IconButton(
                        onClick = onOpenGuide,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.06f))
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.HelpOutline,
                            contentDescription = "Library & Song Cards Guide",
                            tint = Color.White.copy(alpha = 0.78f),
                            modifier = Modifier.size(19.dp)
                        )
                    }
                    IconButton(
                        onClick = onOpenSearch,
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.08f))
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = "Search Music",
                            tint = Color(0xFFF8FAFC),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Spring-sliding capsule tabs (Overview | Library | History)
            MagicalSegmentedTabs(
                tabs = listOf(
                    MagicalTabItem("Overview", theme.primaryAccent),
                    MagicalTabItem("Library", Color(0xFF38BDF8)),
                    MagicalTabItem("History", Color(0xFF00E5FF))
                ),
                selectedIndex = activeRhythmSubDeck.coerceIn(0, 2),
                onSelectTab = { activeRhythmSubDeck = it }
            )

            Spacer(modifier = Modifier.height(12.dp))

            AnimatedContent(
                targetState = activeRhythmSubDeck.coerceIn(0, 2),
                transitionSpec = {
                    fadeIn(tween(220)) togetherWith fadeOut(tween(160))
                },
                modifier = Modifier.weight(1f),
                label = "flow_subdeck_transition"
            ) { subDeck ->
                when (subDeck) {
                    1 -> {
                        CrossAppLibrarySection(
                            libraryTracks = crossAppLibraryTracks,
                            detectedPlayerTabs = detectedPlayerTabs,
                            playlists = tuneMindPlaylists,
                            resolvePlayCount = resolvePlayCount,
                            isTrackCurrentlyPlaying = { t, a -> isTrackCurrentlyPlaying(t, a, null) },
                            resolveTrackVaultStatus = { t, a ->
                                val st = resolveTrackVaultStatus(t, a, null, null)
                                (st.isInVault || st.isCoolingDown) to st.freshnessPercent
                            },
                            onPlayTrack = { title, artist, preferredPkg ->
                                onPlayTrack(title, artist, null, preferredPkg ?: selectedTargetPlayer.ifBlank { "unknown_player" })
                            },
                            onToggleLike = onToggleLibraryLike,
                            onToggleTrackVault = { title, artist, sourcePkg ->
                                if (onToggleTrackVault != null) {
                                    onToggleTrackVault(title, artist, sourcePkg, null, null)
                                } else {
                                    onQuarantineTrack(title, artist)
                                }
                            },
                            onAskAgentAboutTrack = { title, artist ->
                                onAskAgentAboutTrack(title, artist, 100, null)
                            },
                            onOpenPlaylistsManager = onOpenPlaylistsManager,
                            onOpenPlaylistByName = onOpenPlaylistByName,
                            onSaveTrackToLibrary = onSaveTrackToLibrary
                        )
                    }

                    2 -> {
                        val effectiveTopArtists = remember(listeningStats.topArtists, crossAppLibraryTracks, cleanPlayHistory) {
                            if (listeningStats.topArtists.isNotEmpty()) {
                                listeningStats.topArtists
                            } else {
                                val byArtist = linkedMapOf<String, MutableList<CrossAppTrackEntity>>()
                                crossAppLibraryTracks.forEach { tr ->
                                    val name = tr.artist.trim().takeIf {
                                        it.isNotBlank() && !it.equals("Unknown Artist", ignoreCase = true)
                                    } ?: return@forEach
                                    byArtist.getOrPut(name) { mutableListOf() }.add(tr)
                                }
                                byArtist.entries.map { (name, tracks) ->
                                    ArtistListeningStats(
                                        artistName = name,
                                        playCount = tracks.sumOf { it.playCount.coerceAtLeast(1) },
                                        listeningMs = tracks.sumOf { it.totalListenedMs },
                                        uniqueTrackCount = tracks.size
                                    )
                                }.sortedByDescending { it.playCount }
                            }
                        }

                        val dayGroups = remember(cleanPlayHistory, clockEpochMs) {
                            val calNow = Calendar.getInstance().apply { timeInMillis = clockEpochMs }
                            val nowDay = calNow.get(Calendar.DAY_OF_YEAR)
                            val nowYear = calNow.get(Calendar.YEAR)
                            cleanPlayHistory.groupBy { ev ->
                                val c = Calendar.getInstance().apply { timeInMillis = ev.playedAtMs }
                                val dy = c.get(Calendar.DAY_OF_YEAR)
                                val yr = c.get(Calendar.YEAR)
                                when {
                                    yr == nowYear && dy == nowDay -> "Today"
                                    yr == nowYear && dy == nowDay - 1 -> "Yesterday"
                                    else -> android.text.format.DateFormat.format("EEE, MMM d", ev.playedAtMs).toString()
                                }
                            }.entries.toList()
                        }

                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(top = 4.dp, bottom = 110.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            item(key = "history_controls") {
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "${listeningStats.totalVerifiedPlays} plays · ${listeningStats.uniqueTrackCount} songs · ${effectiveTopArtists.size} artists",
                                            color = Color.White.copy(alpha = 0.76f),
                                            fontSize = 12.5.sp,
                                            fontWeight = FontWeight.Medium
                                        )
                                        Text(
                                            text = "Refresh",
                                            color = Color(0xFF00E5FF),
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(8.dp))
                                                .clickable { onRefreshStats() }
                                                .padding(horizontal = 8.dp, vertical = 4.dp)
                                        )
                                    }

                                    val historyChips = listOf(
                                        0 to ("Recently Played" to Color(0xFF00E5FF)),
                                        1 to ("Most Played" to theme.secondaryAccent),
                                        2 to ("Top Artists" to Color(0xFFF59E0B)),
                                        3 to ("Daily Replay" to Color(0xFF10B981))
                                    )
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .horizontalScroll(rememberScrollState()),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        historyChips.forEach { (idx, pair) ->
                                            val (label, accent) = pair
                                            val isSelected = historyFilterMode == idx
                                            Surface(
                                                shape = RoundedCornerShape(14.dp),
                                                color = if (isSelected) accent.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.04f),
                                                border = BorderStroke(
                                                    width = 1.dp,
                                                    color = if (isSelected) accent.copy(alpha = 0.72f) else Color.White.copy(alpha = 0.10f)
                                                ),
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(14.dp))
                                                    .clickable { historyFilterMode = idx }
                                            ) {
                                                Row(
                                                    modifier = Modifier.padding(vertical = 8.dp, horizontal = 13.dp),
                                                    horizontalArrangement = Arrangement.Center,
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    if (isSelected) {
                                                        Box(
                                                            modifier = Modifier
                                                                .size(5.dp)
                                                                .clip(CircleShape)
                                                                .background(accent)
                                                        )
                                                        Spacer(modifier = Modifier.width(6.dp))
                                                    }
                                                    Text(
                                                        text = label,
                                                        color = if (isSelected) Color(0xFFF8FAFC) else Color.White.copy(alpha = 0.68f),
                                                        fontSize = 12.sp,
                                                        fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium,
                                                        maxLines = 1
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            when (historyFilterMode) {
                                // 0: Recently Played with real-time played & graduating timers
                                0 -> {
                                    if (cleanPlayHistory.isEmpty()) {
                                        item(key = "history_timeline_empty") {
                                            SoftGlassCard(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(top = 10.dp)
                                            ) {
                                                Text(
                                                    text = "No plays recorded yet. Play a song in Spotify, YouTube Music, Boomplay, Audiomack, or Phone Audio to build your timeline.",
                                                    color = Color.White.copy(alpha = 0.68f),
                                                    fontSize = 13.5.sp,
                                                    lineHeight = 20.sp
                                                )
                                            }
                                        }
                                    } else {
                                        itemsIndexed(
                                            items = cleanPlayHistory,
                                            key = { _, ev -> ev.playId }
                                        ) { _, ev ->
                                            val isPlaying = ev.isNowPlaying || isTrackCurrentlyPlaying(ev.title, ev.artist, ev.spotifyUri)
                                            val plays = resolvePlayCount(ev.title, ev.artist, ev.spotifyUri).coerceAtLeast(0)
                                            val timeLabel = if (isPlaying) "Playing now" else formatRelativeAgoLive(ev.playedAtMs, clockEpochMs)
                                            val durText = formatMmSs(ev.durationMs)
                                            val cleanUri = TrackIdentityResolver.normalizeSpotifyUri(ev.spotifyUri)
                                            val canonicalId = ev.trackId.ifBlank {
                                                TrackIdentityResolver.resolveCanonicalTrackId(
                                                    spotifyUri = cleanUri,
                                                    title = ev.title,
                                                    artist = ev.artist
                                                )
                                            }
                                            val vStatus = resolveTrackVaultStatus(ev.title, ev.artist, cleanUri, canonicalId)
                                            val graduationTimer = when {
                                                vStatus.isInVault && !vStatus.cooldownRemainingLabel.isNullOrBlank() ->
                                                    "Graduating · ${vStatus.cooldownRemainingLabel}"
                                                vStatus.isInVault ->
                                                    "Graduating · ${vStatus.recoveryPercent}%"
                                                vStatus.isCoolingDown && !vStatus.cooldownRemainingLabel.isNullOrBlank() ->
                                                    vStatus.cooldownRemainingLabel
                                                else -> null
                                            }

                                            TuneMindTrackCard(
                                                title = ev.title,
                                                artist = ev.artist,
                                                subtitle = listOfNotNull(timeLabel, durText.takeIf { it.isNotBlank() }).joinToString(" · "),
                                                playCount = plays,
                                                showUnplayedLabel = true,
                                                isCurrentlyPlaying = isPlaying,
                                                appLabel = ev.appDisplayName,
                                                freshnessPercent = if (vStatus.isInVault || vStatus.satietyScore > 0 || plays > 0) vStatus.freshnessPercent else null,
                                                isCoolingDown = vStatus.isInVault || vStatus.isCoolingDown,
                                                cooldownRemainingLabel = graduationTimer,
                                                recoveryPercent = vStatus.recoveryPercent.takeIf { vStatus.isInVault },
                                                spotifyUri = cleanUri,
                                                trackId = canonicalId,
                                                onPlayClick = {
                                                    onPlayTrack(ev.title, ev.artist, cleanUri, ev.sourcePackage)
                                                },
                                                onCardClick = {
                                                    activeSyncTrack = TrackMemoryEntry(
                                                        entryId = ev.playId,
                                                        sourcePackage = ev.sourcePackage,
                                                        providerTrackId = cleanUri,
                                                        title = ev.title,
                                                        artist = ev.artist,
                                                        album = ev.album,
                                                        distinctAppearanceCount = plays,
                                                        firstObservedAppearanceAtMs = ev.playedAtMs,
                                                        lastObservedAppearanceAtMs = ev.playedAtMs,
                                                        supportingObservationIds = emptyList(),
                                                        identityBasis = com.tunemind.app.domain.model.TrackIdentityBasis.METADATA_FINGERPRINT,
                                                        evidenceQuality = com.tunemind.app.domain.model.MemoryEvidenceQuality.SUPPORTED_IDENTITY,
                                                        historyMayBeIncomplete = false,
                                                        appearances = emptyList(),
                                                        trackId = canonicalId
                                                    )
                                                },
                                                onMoreClick = {
                                                    activeSyncTrack = TrackMemoryEntry(
                                                        entryId = ev.playId,
                                                        sourcePackage = ev.sourcePackage,
                                                        providerTrackId = cleanUri,
                                                        title = ev.title,
                                                        artist = ev.artist,
                                                        album = ev.album,
                                                        distinctAppearanceCount = plays,
                                                        firstObservedAppearanceAtMs = ev.playedAtMs,
                                                        lastObservedAppearanceAtMs = ev.playedAtMs,
                                                        supportingObservationIds = emptyList(),
                                                        identityBasis = com.tunemind.app.domain.model.TrackIdentityBasis.METADATA_FINGERPRINT,
                                                        evidenceQuality = com.tunemind.app.domain.model.MemoryEvidenceQuality.SUPPORTED_IDENTITY,
                                                        historyMayBeIncomplete = false,
                                                        appearances = emptyList(),
                                                        trackId = canonicalId
                                                    )
                                                }
                                            )
                                        }
                                    }
                                }

                                // 1: Most Played Songs Ranked
                                1 -> {
                                    val topList = listeningStats.topTracks
                                    if (topList.isEmpty()) {
                                        item(key = "history_top_empty") {
                                            SoftGlassCard(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(top = 10.dp)
                                            ) {
                                                Text(
                                                    text = "Play songs across any music app to rank your most-played tracks.",
                                                    color = Color.White.copy(alpha = 0.66f),
                                                    fontSize = 13.5.sp
                                                )
                                            }
                                        }
                                    } else {
                                        itemsIndexed(
                                            items = topList,
                                            key = { _, t -> "hist_top_${t.trackKey}" }
                                        ) { idx, track ->
                                            val plays = resolvePlayCount(track.title, track.artist, track.spotifyUri)
                                                .takeIf { it > 0 } ?: track.verifiedPlayCount.coerceAtLeast(0)
                                            val isPlaying = isTrackCurrentlyPlaying(track.title, track.artist, track.spotifyUri)
                                            val canonicalId = track.trackId.ifBlank {
                                                TrackIdentityResolver.resolveCanonicalTrackId(
                                                    spotifyUri = track.spotifyUri,
                                                    title = track.title,
                                                    artist = track.artist
                                                )
                                            }
                                            val cleanUri = TrackIdentityResolver.normalizeSpotifyUri(track.spotifyUri)
                                            val vStatus = resolveTrackVaultStatus(track.title, track.artist, cleanUri, canonicalId)
                                            val subParts = listOfNotNull(
                                                track.album?.takeIf { it.isNotBlank() },
                                                formatHistoryListenTime(track.totalListeningMs).takeIf { track.totalListeningMs > 0L }
                                            ).joinToString(" · ")
                                            TuneMindTrackCard(
                                                title = track.title,
                                                artist = track.artist,
                                                subtitle = subParts.takeIf { it.isNotBlank() },
                                                playCount = plays,
                                                showUnplayedLabel = true,
                                                isCurrentlyPlaying = isPlaying,
                                                appLabel = track.primaryAppName,
                                                freshnessPercent = if (vStatus.isInVault || vStatus.satietyScore > 0) vStatus.freshnessPercent else track.freshnessPercent,
                                                isCoolingDown = vStatus.isInVault || vStatus.isCoolingDown || track.isCoolingDown,
                                                cooldownRemainingLabel = vStatus.cooldownRemainingLabel,
                                                recoveryPercent = vStatus.recoveryPercent.takeIf { vStatus.isInVault },
                                                leadingIndex = idx + 1,
                                                spotifyUri = cleanUri,
                                                trackId = canonicalId,
                                                onPlayClick = {
                                                    onPlayTrack(track.title, track.artist, cleanUri, track.primarySourcePackage)
                                                },
                                                onMoreClick = {
                                                    activeSyncTrack = TrackMemoryEntry(
                                                        entryId = track.entryId,
                                                        sourcePackage = track.primarySourcePackage,
                                                        providerTrackId = cleanUri,
                                                        title = track.title,
                                                        artist = track.artist,
                                                        album = track.album,
                                                        distinctAppearanceCount = plays,
                                                        firstObservedAppearanceAtMs = track.firstPlayedAtMs,
                                                        lastObservedAppearanceAtMs = track.lastPlayedAtMs,
                                                        supportingObservationIds = emptyList(),
                                                        identityBasis = com.tunemind.app.domain.model.TrackIdentityBasis.METADATA_FINGERPRINT,
                                                        evidenceQuality = com.tunemind.app.domain.model.MemoryEvidenceQuality.SUPPORTED_IDENTITY,
                                                        historyMayBeIncomplete = false,
                                                        appearances = emptyList(),
                                                        trackId = canonicalId
                                                    )
                                                },
                                                onCardClick = {
                                                    activeSyncTrack = TrackMemoryEntry(
                                                        entryId = track.entryId,
                                                        sourcePackage = track.primarySourcePackage,
                                                        providerTrackId = cleanUri,
                                                        title = track.title,
                                                        artist = track.artist,
                                                        album = track.album,
                                                        distinctAppearanceCount = plays,
                                                        firstObservedAppearanceAtMs = track.firstPlayedAtMs,
                                                        lastObservedAppearanceAtMs = track.lastPlayedAtMs,
                                                        supportingObservationIds = emptyList(),
                                                        identityBasis = com.tunemind.app.domain.model.TrackIdentityBasis.METADATA_FINGERPRINT,
                                                        evidenceQuality = com.tunemind.app.domain.model.MemoryEvidenceQuality.SUPPORTED_IDENTITY,
                                                        historyMayBeIncomplete = false,
                                                        appearances = emptyList(),
                                                        trackId = canonicalId
                                                    )
                                                }
                                            )
                                        }
                                    }
                                }

                                // 2: Top Artists (Click Opens Artist's Played Songs Sheet)
                                2 -> {
                                    if (effectiveTopArtists.isEmpty()) {
                                        item(key = "history_artists_empty") {
                                            SoftGlassCard(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(top = 10.dp)
                                            ) {
                                                Text(
                                                    text = "Listen to songs across any music player to rank your most-listened artists.",
                                                    color = Color.White.copy(alpha = 0.66f),
                                                    fontSize = 13.5.sp
                                                )
                                            }
                                        }
                                    } else {
                                        itemsIndexed(
                                            items = effectiveTopArtists,
                                            key = { idx, artist -> "hist_artist_${artist.artistName}_$idx" }
                                        ) { idx, artistStat ->
                                            HistoryTopArtistRow(
                                                rank = idx + 1,
                                                stat = artistStat,
                                                onClick = { selectedHistoryArtist = artistStat }
                                            )
                                        }
                                    }
                                }

                                // 3: Daily Replay & Cross-Player Session Breakdown
                                else -> {
                                    if (listeningStats.appBreakdown.isNotEmpty()) {
                                        item(key = "history_app_mix") {
                                            SoftGlassCard(
                                                modifier = Modifier.fillMaxWidth(),
                                                accentTint = Color(0xFF10B981)
                                            ) {
                                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                                    Text(
                                                        text = "Listening Across Players",
                                                        color = theme.primaryText,
                                                        fontSize = 14.sp,
                                                        fontWeight = FontWeight.SemiBold
                                                    )
                                                    listeningStats.appBreakdown.take(5).forEach { app ->
                                                        val pct = (app.shareFraction * 100f).toInt().coerceIn(1, 100)
                                                        Row(
                                                            modifier = Modifier.fillMaxWidth(),
                                                            horizontalArrangement = Arrangement.SpaceBetween,
                                                            verticalAlignment = Alignment.CenterVertically
                                                        ) {
                                                            Text(
                                                                text = "${app.displayName} · ${app.playCount} plays",
                                                                color = theme.primaryText,
                                                                fontSize = 12.5.sp,
                                                                fontWeight = FontWeight.Medium
                                                            )
                                                            Text(
                                                                text = "${formatHistoryListenTime(app.listeningMs)} ($pct%)",
                                                                color = theme.secondaryText,
                                                                fontSize = 12.sp
                                                            )
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                    }
                                    item(key = "explore_listening_history") {
                                        androidx.compose.material3.TextButton(onClick = { openListeningHistory = true }) {
                                            Text("Search and manage listening history")
                                        }
                                    }
                                    if (dayGroups.isEmpty()) {
                                        item(key = "history_days_empty") {
                                            SoftGlassCard(modifier = Modifier.fillMaxWidth()) {
                                                Text(
                                                    text = "Your daily listening sessions will appear grouped here automatically.",
                                                    color = theme.secondaryText,
                                                    fontSize = 13.5.sp
                                                )
                                            }
                                        }
                                    } else {
                                        dayGroups.forEach { (dayTitle, dayEvents) ->
                                            item(key = "day_hdr_$dayTitle") {
                                                val totalDayMs = dayEvents.sumOf { it.listenedMs.coerceAtLeast(0L) }
                                                Row(
                                                    modifier = Modifier
                                                        .fillMaxWidth()
                                                        .padding(top = 6.dp, bottom = 2.dp),
                                                    horizontalArrangement = Arrangement.SpaceBetween,
                                                    verticalAlignment = Alignment.CenterVertically
                                                ) {
                                                    Text(
                                                        text = dayTitle,
                                                        color = theme.primaryText,
                                                        fontSize = 14.5.sp,
                                                        fontWeight = FontWeight.Bold
                                                    )
                                                    Text(
                                                        text = "${dayEvents.size} plays · ${formatHistoryListenTime(totalDayMs)}",
                                                        color = Color(0xFF10B981),
                                                        fontSize = 12.sp,
                                                        fontWeight = FontWeight.SemiBold
                                                    )
                                                }
                                            }
                                            itemsIndexed(
                                                items = dayEvents.take(15),
                                                key = { _, ev -> "day_${dayTitle}_${ev.playId}" }
                                            ) { _, ev ->
                                                val plays = resolvePlayCount(ev.title, ev.artist, ev.spotifyUri).coerceAtLeast(1)
                                                val clockTime = android.text.format.DateFormat.format("HH:mm", ev.playedAtMs).toString()
                                                val cleanUri = TrackIdentityResolver.normalizeSpotifyUri(ev.spotifyUri)
                                                val canonicalId = ev.trackId.ifBlank {
                                                    TrackIdentityResolver.resolveCanonicalTrackId(
                                                        spotifyUri = cleanUri,
                                                        title = ev.title,
                                                        artist = ev.artist
                                                    )
                                                }
                                                val vStatus = resolveTrackVaultStatus(ev.title, ev.artist, cleanUri, canonicalId)
                                                TuneMindTrackCard(
                                                    title = ev.title,
                                                    artist = ev.artist,
                                                    subtitle = "$clockTime · ${ev.appDisplayName}",
                                                    playCount = plays,
                                                    showUnplayedLabel = true,
                                                    isCurrentlyPlaying = isTrackCurrentlyPlaying(ev.title, ev.artist, cleanUri),
                                                    appLabel = ev.appDisplayName,
                                                    freshnessPercent = vStatus.freshnessPercent,
                                                    isCoolingDown = vStatus.isInVault || vStatus.isCoolingDown,
                                                    cooldownRemainingLabel = vStatus.cooldownRemainingLabel,
                                                    spotifyUri = cleanUri,
                                                    trackId = canonicalId,
                                                    onPlayClick = { onPlayTrack(ev.title, ev.artist, cleanUri, ev.sourcePackage) },
                                                    onCardClick = {
                                                        activeSyncTrack = TrackMemoryEntry(
                                                            entryId = ev.playId,
                                                            sourcePackage = ev.sourcePackage,
                                                            providerTrackId = cleanUri,
                                                            title = ev.title,
                                                            artist = ev.artist,
                                                            album = ev.album,
                                                            distinctAppearanceCount = plays,
                                                            firstObservedAppearanceAtMs = ev.playedAtMs,
                                                            lastObservedAppearanceAtMs = ev.playedAtMs,
                                                            supportingObservationIds = emptyList(),
                                                            identityBasis = com.tunemind.app.domain.model.TrackIdentityBasis.METADATA_FINGERPRINT,
                                                            evidenceQuality = com.tunemind.app.domain.model.MemoryEvidenceQuality.SUPPORTED_IDENTITY,
                                                            historyMayBeIncomplete = false,
                                                            appearances = emptyList(),
                                                            trackId = canonicalId
                                                        )
                                                    },
                                                    onMoreClick = {
                                                        activeSyncTrack = TrackMemoryEntry(
                                                            entryId = ev.playId,
                                                            sourcePackage = ev.sourcePackage,
                                                            providerTrackId = cleanUri,
                                                            title = ev.title,
                                                            artist = ev.artist,
                                                            album = ev.album,
                                                            distinctAppearanceCount = plays,
                                                            firstObservedAppearanceAtMs = ev.playedAtMs,
                                                            lastObservedAppearanceAtMs = ev.playedAtMs,
                                                            supportingObservationIds = emptyList(),
                                                            identityBasis = com.tunemind.app.domain.model.TrackIdentityBasis.METADATA_FINGERPRINT,
                                                            evidenceQuality = com.tunemind.app.domain.model.MemoryEvidenceQuality.SUPPORTED_IDENTITY,
                                                            historyMayBeIncomplete = false,
                                                            appearances = emptyList(),
                                                            trackId = canonicalId
                                                        )
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // TAB 0: OVERVIEW — Thoughtful Dimensional Cards + Clean Spacing
                    else -> {
                        val dayGroups = remember(cleanPlayHistory, clockEpochMs) {
                            val calNow = Calendar.getInstance().apply { timeInMillis = clockEpochMs }
                            val nowDay = calNow.get(Calendar.DAY_OF_YEAR)
                            val nowYear = calNow.get(Calendar.YEAR)
                            cleanPlayHistory.groupBy { ev ->
                                val c = Calendar.getInstance().apply { timeInMillis = ev.playedAtMs }
                                val dy = c.get(Calendar.DAY_OF_YEAR)
                                val yr = c.get(Calendar.YEAR)
                                when {
                                    yr == nowYear && dy == nowDay -> "Today"
                                    yr == nowYear && dy == nowDay - 1 -> "Yesterday"
                                    else -> android.text.format.DateFormat.format("EEE, MMM d", ev.playedAtMs).toString()
                                }
                            }.entries.toList()
                        }

                        LazyColumn(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.spacedBy(16.dp),
                            contentPadding = PaddingValues(top = 6.dp, bottom = 124.dp)
                        ) {
                            // 0. Daily Music Intelligence + Time Machine & Compatibility launchers
                            item(key = "overview_daily_intelligence") {
                                DailyIntelligenceOverviewCard(
                                    onOpenTimeMachine = { showTimeMachine = true },
                                    onOpenConnectionHub = { showConnectionHub = true },
                                    onOpenWrapStory = { showOverviewWrapStory = true },
                                )
                            }

                            // 1. Primary Hero Card: Daily Rhythm Ring
                            item(key = "overview_rhythm_ring") {
                                SoftGlassCard(
                                    modifier = Modifier.fillMaxWidth(),
                                    accentTint = activePhase.color
                                ) {
                                    Column(
                                        horizontalAlignment = Alignment.CenterHorizontally,
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Box(
                                            contentAlignment = Alignment.Center,
                                            modifier = Modifier.size(154.dp)
                                        ) {
                                            Canvas(modifier = Modifier.fillMaxSize()) {
                                                phases.forEachIndexed { index, phase ->
                                                    val isSelected = index == selectedPhaseIndex
                                                    drawArc(
                                                        color = phase.color.copy(alpha = if (isSelected) 0.95f else 0.18f),
                                                        startAngle = phase.startAngle,
                                                        sweepAngle = phase.sweepAngle,
                                                        useCenter = false,
                                                        style = Stroke(
                                                            width = if (isSelected) 11.dp.toPx() else 6.dp.toPx(),
                                                            cap = StrokeCap.Round
                                                        )
                                                    )
                                                }
                                            }

                                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                                Text(
                                                    text = activePhase.label,
                                                    color = activePhase.color,
                                                    fontSize = 12.sp,
                                                    fontWeight = FontWeight.SemiBold
                                                )
                                                Spacer(modifier = Modifier.height(3.dp))
                                                Text(
                                                    text = if (activePhasePlays > 0) "$activePhasePlays plays" else "0 plays",
                                                    color = Color(0xFFF8FAFC),
                                                    fontSize = 21.sp,
                                                    fontWeight = FontWeight.Bold
                                                )
                                                Text(
                                                    text = if (activePhasePlays > 0) "${formatListeningDuration(activePhaseMs)} · $dbValue dB" else "${activePhase.hoursLabel} · $dbValue dB",
                                                    color = Color.White.copy(alpha = 0.62f),
                                                    fontSize = 12.sp
                                                )
                                            }
                                        }

                                        Spacer(modifier = Modifier.height(14.dp))

                                        MagicalSegmentedTabs(
                                            tabs = phases.map { MagicalTabItem(it.label, it.color) },
                                            selectedIndex = selectedPhaseIndex,
                                            onSelectTab = { index ->
                                                selectedPhaseIndex = index
                                            },
                                            height = 40.dp
                                        )

                                        if (topArtists.isNotEmpty()) {
                                            Spacer(modifier = Modifier.height(10.dp))
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                                            ) {
                                                Row(horizontalArrangement = Arrangement.spacedBy((-6).dp)) {
                                                    topArtists.take(3).forEach { artistName ->
                                                        val avatarUrl = rememberResolvedArtistPhoto(artistName)
                                                        SpotifyAvatarCircle(
                                                            imageUrl = avatarUrl,
                                                            fallbackInitial = artistName,
                                                            size = 24.dp,
                                                            accentColor = activePhase.color,
                                                            borderColor = Color(0xFF0A0F1A)
                                                        )
                                                    }
                                                }
                                                Text(
                                                    text = topArtists.joinToString(" · "),
                                                    color = Color.White.copy(alpha = 0.66f),
                                                    fontSize = 12.sp,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                    modifier = Modifier.weight(1f, fill = false)
                                                )
                                            }
                                        }
                                        if (tasteShiftSummary.topGenres.isNotEmpty()) {
                                            Spacer(modifier = Modifier.height(4.dp))
                                            Text(
                                                text = "Top genres · ${tasteShiftSummary.topGenres.take(3).joinToString(" · ") { it.genre.replaceFirstChar { c -> c.uppercase() } }}",
                                                color = activePhase.color.copy(alpha = 0.85f),
                                                fontSize = 11.5.sp,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }

                            // 2. Insights 2x2 Interactive Bento Cards
                            item(key = "overview_insights_hub") {
                                Column(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    StudioSectionHeader(title = "Insights")

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        FlowInsightCard(
                                            title = "Weekly Recap",
                                            value = "${formatListeningDuration(listeningStats.sevenDayListeningMs)} this week",
                                            icon = Icons.Rounded.Insights,
                                            accent = theme.primaryAccent,
                                            onClick = onOpenWeeklyReport,
                                            modifier = Modifier.weight(1f)
                                        )
                                        FlowInsightCard(
                                            title = "Hearing Health",
                                            value = "$dbValue dB · $hearingStatus",
                                            icon = Icons.Rounded.Headphones,
                                            accent = hearingColor,
                                            onClick = onOpenHearingHealth,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        FlowInsightCard(
                                            title = "Taste Profile",
                                            value = "${listeningStats.uniqueArtistCount} artists",
                                            icon = Icons.Rounded.PersonOutline,
                                            accent = Color(0xFFA855F7),
                                            onClick = onOpenMusicProfile,
                                            modifier = Modifier.weight(1f)
                                        )
                                        FlowInsightCard(
                                            title = "Listening Stats",
                                            value = "${listeningStats.totalVerifiedPlays} plays",
                                            icon = Icons.Rounded.BarChart,
                                            accent = Color(0xFF38BDF8),
                                            onClick = onOpenStats,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }
                            }

                            // 3. Top Rotation Track Rows
                            if (powerTracks.isNotEmpty()) {
                                item(key = "overview_top_rotation_header") {
                                    StudioSectionHeader(title = "Top Rotation · ${activePhase.label}")
                                }

                                itemsIndexed(
                                    items = powerTracks,
                                    key = { _, track -> "rot_${track.entryId}" }
                                ) { _, track ->
                                    val title = track.title?.trim() ?: "Unknown Track"
                                    val artist = track.artist?.trim() ?: "Unknown Artist"
                                    val uri = com.tunemind.app.domain.model.TrackIdentityResolver.normalizeSpotifyUri(track.providerTrackId)
                                    val canonicalId = track.canonicalTrackId()
                                    val pkg = selectedTargetPlayer.ifBlank {
                                        track.sourcePackage?.ifBlank { "unknown_player" } ?: "unknown_player"
                                    }
                                    val strictPlays = resolvePlayCount(title, artist, uri).coerceAtLeast(0)
                                    val isPlaying = isTrackCurrentlyPlaying(title, artist, uri)
                                    val vStatus = resolveTrackVaultStatus(title, artist, uri, canonicalId)

                                    TuneMindTrackCard(
                                        title = title,
                                        artist = artist,
                                        subtitle = track.album,
                                        playCount = strictPlays,
                                        showUnplayedLabel = true,
                                        isCurrentlyPlaying = isPlaying,
                                        appLabel = ListeningPlayDeduplicator.resolveAppDisplayName(track.sourcePackage),
                                        freshnessPercent = if (vStatus.isInVault || vStatus.satietyScore > 0) vStatus.freshnessPercent else null,
                                        isCoolingDown = vStatus.isInVault || vStatus.isCoolingDown,
                                        cooldownRemainingLabel = vStatus.cooldownRemainingLabel,
                                        recoveryPercent = vStatus.recoveryPercent.takeIf { vStatus.isInVault },
                                        accentColor = activePhase.color,
                                        secondaryAccent = theme.secondaryAccent,
                                        spotifyUri = uri,
                                        trackId = canonicalId,
                                        onPlayClick = { onPlayTrack(title, artist, uri, pkg) },
                                        onCardClick = { activeSyncTrack = track },
                                        onMoreClick = { activeSyncTrack = track }
                                    )
                                }
                            }

                            // 6. Playback Output (Compact 2-Column Music Player Selector)
                            item(key = "overview_playback_output") {
                                val registry = remember(context) {
                                    com.tunemind.app.provider.MusicProviderRegistry.getInstance(context)
                                }
                                val curatedProviders = remember(registry) {
                                    com.tunemind.app.ui.components.MusicPlayerUiHelper.filterMusicPlayers(
                                        context = context,
                                        rawProviders = registry.getInstalledProviders()
                                    )
                                }
                                var preferredProviderId by remember(registry) {
                                    mutableStateOf(registry.getPreferredProviderId())
                                }

                                SoftGlassCard(modifier = Modifier.fillMaxWidth()) {
                                    Column(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        StudioSectionHeader(
                                            title = "Playback Output",
                                            actionLabel = "$audioRouteLabel · $dbValue dB",
                                            onActionClick = onOpenHearingHealth
                                        )

                                        com.tunemind.app.ui.components.CompactMusicPlayerGrid(
                                            providers = curatedProviders,
                                            isProviderSelected = { provider ->
                                                preferredProviderId == provider.providerId ||
                                                    (provider.packageName != "*" && selectedTargetPlayer == provider.packageName)
                                            },
                                            onSelectProvider = { provider ->
                                                preferredProviderId = provider.providerId
                                                registry.setPreferredProviderId(provider.providerId)
                                                val pkg = provider.packageName.takeIf { it != "*" } ?: provider.providerId
                                                onSelectTargetPlayer(pkg)
                                            },
                                            context = context
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    activeSyncTrack?.let { selected ->
        val title = selected.title?.trim() ?: "Unknown Track"
        val artist = selected.artist?.trim() ?: "Unknown Artist"
        val uri = com.tunemind.app.domain.model.TrackIdentityResolver.normalizeSpotifyUri(selected.providerTrackId)
        val canonicalId = selected.canonicalTrackId()
        val plays = resolvePlayCount(title, artist, uri).coerceAtLeast(0)
        val vStatus = resolveTrackVaultStatus(title, artist, uri, canonicalId)
        val freshness = if (vStatus.isInVault || vStatus.satietyScore > 0) vStatus.freshnessPercent else (100 - minOf(94, plays * 19)).coerceIn(15, 98)
        val pkg = selectedTargetPlayer.ifBlank {
            selected.sourcePackage?.ifBlank { "unknown_player" } ?: "unknown_player"
        }

        UniversalSongMemoryProfileSheet(
            target = SongMemorySheetTarget(
                title = title,
                artist = artist,
                album = selected.album?.takeIf { it.isNotBlank() },
                recordingId = com.tunemind.app.domain.model.TrackIdentityResolver.resolveCanonicalRecordingId(
                    trackId = canonicalId,
                    spotifyUri = uri,
                    title = title,
                    artist = artist,
                    album = selected.album
                ),
                trackId = canonicalId,
                spotifyUri = uri,
                sourcePackage = pkg,
                playCountHint = plays,
                vaultStatusHint = vStatus
            ),
            onDismiss = { activeSyncTrack = null },
            onPlayNow = { onPlayTrack(title, artist, uri, pkg) },
            onMoveToResting = if (!vStatus.isInVault && !vStatus.isCoolingDown) {
                {
                    if (onToggleTrackVault != null) {
                        onToggleTrackVault(title, artist, pkg, uri, canonicalId)
                    } else {
                        onQuarantineTrack(title, artist)
                    }
                }
            } else null,
            onMoveToFresh = if (vStatus.isInVault || vStatus.isCoolingDown) {
                {
                    if (onToggleTrackFresh != null) {
                        onToggleTrackFresh(title, artist, pkg, uri, canonicalId)
                    } else if (onToggleTrackVault != null) {
                        onToggleTrackVault(title, artist, pkg, uri, canonicalId)
                    }
                }
            } else null,
            onAskAgent = { onAskAgentAboutTrack(title, artist, freshness, uri) },
            onSyncAtmosphere = { onSyncAtmosphereToTrack(title, artist) }
        )
    }

    selectedHistoryArtist?.let { artistStat ->
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val artistPhotoUrl = rememberResolvedArtistPhoto(artistName = artistStat.artistName)
        val artistTracks = remember(artistStat.artistName, crossAppLibraryTracks, cleanPlayHistory) {
            val targetName = artistStat.artistName.trim().lowercase()
            val merged = linkedMapOf<String, CrossAppTrackEntity>()
            crossAppLibraryTracks.forEach { tr ->
                val trArtist = tr.artist.trim().lowercase()
                if (trArtist == targetName || trArtist.contains(targetName) || targetName.contains(trArtist)) {
                    merged.putIfAbsent(tr.canonicalTrackKey, tr)
                }
            }
            cleanPlayHistory.forEach { ev ->
                val evArtist = ev.artist.trim().lowercase()
                if (evArtist == targetName || evArtist.contains(targetName) || targetName.contains(evArtist)) {
                    val key = TrackIdentityResolver.buildNormalizedMatchKey(ev.title, ev.artist)
                    if (key !in merged) {
                        merged[key] = CrossAppTrackEntity(
                            canonicalTrackKey = key,
                            trackId = ev.trackId,
                            title = ev.title,
                            artist = ev.artist,
                            album = ev.album.orEmpty(),
                            primarySourcePackage = ev.sourcePackage,
                            sourcePackagesCsv = ev.sourcePackage,
                            durationMs = ev.durationMs,
                            totalListenedMs = ev.listenedMs,
                            playCount = 1,
                            firstPlayedAtMs = ev.playedAtMs,
                            lastPlayedAtMs = ev.playedAtMs,
                            updatedAtMs = ev.playedAtMs
                        )
                    }
                }
            }
            merged.values.sortedByDescending { it.playCount }
        }

        ModalBottomSheet(
            onDismissRequest = { selectedHistoryArtist = null },
            sheetState = sheetState,
            containerColor = theme.recessedBackground,
            contentColor = theme.primaryText
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (!artistPhotoUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = ImageRequest.Builder(context).data(artistPhotoUrl).size(144).build(),
                            contentDescription = artistStat.artistName,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(54.dp)
                                .clip(CircleShape)
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .size(54.dp)
                                .clip(CircleShape)
                                .background(Color(0xFFF59E0B).copy(alpha = 0.2f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = artistStat.artistName.take(1).uppercase(),
                                color = Color(0xFFF59E0B),
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = artistStat.artistName,
                            color = theme.primaryText,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${artistStat.playCount} plays · ${artistTracks.size} song${if (artistTracks.size == 1) "" else "s"} · ${formatHistoryListenTime(artistStat.listeningMs)}",
                            color = theme.secondaryText,
                            fontSize = 12.5.sp
                        )
                    }

                    artistTracks.firstOrNull()?.let { topSong ->
                        Button(
                            onClick = {
                                onPlayTrack(topSong.title, topSong.artist, null, topSong.primarySourcePackage)
                            },
                            shape = RoundedCornerShape(20.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0xFFF59E0B),
                                contentColor = Color(0xFF0A0D12)
                            )
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Play", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }

                if (RetentionFeatureFlags.isEnabled(context, RetentionFeatureFlags.KEY_ARTIST_JOURNEY)) {
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = Color(0xFFF59E0B).copy(alpha = 0.14f),
                        border = BorderStroke(1.dp, Color(0xFFF59E0B).copy(alpha = 0.4f)),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                val target = artistStat.artistName
                                selectedHistoryArtist = null
                                artistJourneyTarget = target
                            }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = Color(0xFFF59E0B), modifier = Modifier.size(16.dp))
                                Text(
                                    text = "Artist Journey, Milestones & Follow",
                                    color = Color(0xFFF59E0B),
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = Color(0xFFF59E0B), modifier = Modifier.size(18.dp))
                        }
                    }
                }

                if (artistTracks.isEmpty()) {
                    Text(
                        text = "No individual track entries matched yet for ${artistStat.artistName}.",
                        color = theme.secondaryText,
                        fontSize = 13.sp,
                        modifier = Modifier.padding(vertical = 12.dp)
                    )
                } else {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 420.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        items(artistTracks, key = { it.canonicalTrackKey }) { tr ->
                            val plays = resolvePlayCount(tr.title, tr.artist, null).coerceAtLeast(tr.playCount)
                            val vStatus = resolveTrackVaultStatus(tr.title, tr.artist, null, tr.trackId)
                            TuneMindTrackCard(
                                title = tr.title,
                                artist = tr.artist,
                                subtitle = listOfNotNull(
                                    tr.album.takeIf { it.isNotBlank() },
                                    formatMmSs(tr.durationMs).takeIf { it.isNotBlank() }
                                ).joinToString(" · "),
                                playCount = plays,
                                showUnplayedLabel = true,
                                isCurrentlyPlaying = isTrackCurrentlyPlaying(tr.title, tr.artist, null),
                                appLabel = CrossAppPlayRecorder.resolveFriendlyPlayerName(tr.primarySourcePackage),
                                freshnessPercent = vStatus.freshnessPercent,
                                isCoolingDown = vStatus.isInVault || vStatus.isCoolingDown,
                                cooldownRemainingLabel = vStatus.cooldownRemainingLabel,
                                albumArtUrl = tr.albumArtUrl,
                                trackId = tr.trackId,
                                onPlayClick = { onPlayTrack(tr.title, tr.artist, null, tr.primarySourcePackage) },
                                onCardClick = {
                                    selectedHistoryArtist = null
                                    activeSyncTrack = TrackMemoryEntry(
                                        entryId = tr.trackId,
                                        sourcePackage = tr.primarySourcePackage,
                                        providerTrackId = null,
                                        title = tr.title,
                                        artist = tr.artist,
                                        album = tr.album,
                                        distinctAppearanceCount = plays,
                                        firstObservedAppearanceAtMs = tr.firstPlayedAtMs,
                                        lastObservedAppearanceAtMs = tr.lastPlayedAtMs,
                                        supportingObservationIds = emptyList(),
                                        identityBasis = com.tunemind.app.domain.model.TrackIdentityBasis.METADATA_FINGERPRINT,
                                        evidenceQuality = com.tunemind.app.domain.model.MemoryEvidenceQuality.SUPPORTED_IDENTITY,
                                        historyMayBeIncomplete = false,
                                        appearances = emptyList(),
                                        trackId = tr.trackId
                                    )
                                },
                                onMoreClick = {
                                    selectedHistoryArtist = null
                                    activeSyncTrack = TrackMemoryEntry(
                                        entryId = tr.trackId,
                                        sourcePackage = tr.primarySourcePackage,
                                        providerTrackId = null,
                                        title = tr.title,
                                        artist = tr.artist,
                                        album = tr.album,
                                        distinctAppearanceCount = plays,
                                        firstObservedAppearanceAtMs = tr.firstPlayedAtMs,
                                        lastObservedAppearanceAtMs = tr.lastPlayedAtMs,
                                        supportingObservationIds = emptyList(),
                                        identityBasis = com.tunemind.app.domain.model.TrackIdentityBasis.METADATA_FINGERPRINT,
                                        evidenceQuality = com.tunemind.app.domain.model.MemoryEvidenceQuality.SUPPORTED_IDENTITY,
                                        historyMayBeIncomplete = false,
                                        appearances = emptyList(),
                                        trackId = tr.trackId
                                    )
                                }
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
            }
        }
    }

    if (showTimeMachine) {
        MusicTimeMachineDialog(
            onPlayTrack = { title, artist -> onPlayTrack(title, artist, null, "") },
            onDismiss = { showTimeMachine = false },
        )
    }

    if (showConnectionHub) {
        ConnectionHubDialog(
            onDismiss = { showConnectionHub = false },
        )
    }

    artistJourneyTarget?.let { targetArtist ->
        ArtistJourneyDialog(
            artistName = targetArtist,
            onPlayTrack = { title, artist -> onPlayTrack(title, artist, null, "") },
            onDismiss = { artistJourneyTarget = null },
        )
    }

    if (showOverviewWrapStory) {
        WrapStoryDialog(
            initialPeriodType = WrapPeriodType.SUNDAY,
            onDismiss = { showOverviewWrapStory = false },
        )
    }
}

@Composable
private fun HistoryTopArtistRow(
    rank: Int,
    stat: ArtistListeningStats,
    onClick: () -> Unit
) {
    val theme = LocalAdaptiveTheme.current
    val context = LocalContext.current
    val photoUrl = rememberResolvedArtistPhoto(artistName = stat.artistName)
    val accent = Color(0xFFF59E0B)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(theme.cardSurface.copy(alpha = 0.78f))
            .border(0.8.dp, theme.border.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "#$rank",
            color = if (rank <= 3) accent else theme.secondaryText,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.width(28.dp)
        )

        if (!photoUrl.isNullOrBlank()) {
            AsyncImage(
                model = ImageRequest.Builder(context).data(photoUrl).size(120).build(),
                contentDescription = stat.artistName,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
            )
        } else {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(CircleShape)
                    .background(accent.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = stat.artistName.take(1).uppercase(),
                    color = accent,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = stat.artistName,
                color = theme.primaryText,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${stat.playCount} play${if (stat.playCount == 1) "" else "s"} · ${stat.uniqueTrackCount} song${if (stat.uniqueTrackCount == 1) "" else "s"} · ${formatHistoryListenTime(stat.listeningMs)}",
                color = theme.secondaryText,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = "View artist songs",
            tint = theme.secondaryText.copy(alpha = 0.65f),
            modifier = Modifier.size(20.dp)
        )
    }
}

private fun formatRelativeAgoLive(epochMs: Long, nowMs: Long): String {
    val minsAgo = ((nowMs - epochMs).coerceAtLeast(0L) / 60_000L)
    return when {
        minsAgo < 1L -> "Just now"
        minsAgo < 60L -> "${minsAgo}m ago"
        minsAgo < 1440L -> {
            val h = minsAgo / 60L
            val m = minsAgo % 60L
            if (m > 0L) "${h}h ${m}m ago" else "${h}h ago"
        }
        else -> "${minsAgo / 1440L}d ago"
    }
}

private fun formatHistoryListenTime(ms: Long): String {
    val mins = (ms / 60_000L).coerceAtLeast(0L)
    val hrs = mins / 60L
    val remMins = mins % 60L
    return when {
        hrs > 0L -> "${hrs}h ${remMins}m"
        mins > 0L -> "${mins}m"
        else -> "<1m"
    }
}

@Composable
private fun FlowInsightCard(
    title: String,
    value: String,
    icon: ImageVector,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val theme = LocalAdaptiveTheme.current
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(14.dp))
            .background(theme.cardSurface.copy(alpha = 0.72f))
            .border(0.8.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(14.dp))
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(accent.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(17.dp)
            )
        }
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                text = title,
                color = Color(0xFFFAFAFA),
                fontSize = 13.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = value,
                color = Color.White.copy(alpha = 0.58f),
                fontSize = 11.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

private fun formatRelativeAgo(epochMs: Long): String {
    val minsAgo = ((System.currentTimeMillis() - epochMs).coerceAtLeast(0L) / 60_000L)
    return when {
        minsAgo < 1L -> "Just now"
        minsAgo < 60L -> "${minsAgo}m ago"
        minsAgo < 1440L -> "${minsAgo / 60L}h ago"
        else -> "${minsAgo / 1440L}d ago"
    }
}

private fun formatMmSs(ms: Long): String {
    if (ms <= 0L) return ""
    val totalSec = ms / 1000L
    return String.format("%d:%02d", totalSec / 60L, totalSec % 60L)
}
