package com.tunemind.app.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.tunemind.app.data.local.CrossAppPlayRecorder
import com.tunemind.app.domain.memory.ListeningPlayDeduplicator
import com.tunemind.app.domain.model.TrackIdentityResolver
import com.tunemind.app.domain.vault.DopamineVaultEngine
import com.tunemind.app.provider.LocalAudioMatch
import com.tunemind.app.provider.TuneMindInAppPlayer
import com.tunemind.app.ui.TrackVaultUiStatus
import com.tunemind.app.ui.TuneMindViewModel
import com.tunemind.app.ui.components.MagicalSegmentedTabs
import com.tunemind.app.ui.components.MagicalTabItem
import com.tunemind.app.ui.components.SoftGlassCard
import com.tunemind.app.ui.components.SongMemorySheetTarget
import com.tunemind.app.ui.components.StudioAmbientBackground
import com.tunemind.app.ui.components.TuneMindTrackCard
import com.tunemind.app.ui.components.UniversalSongMemoryProfileSheet
import com.tunemind.app.ui.theme.LocalAdaptiveTheme
import com.tunemind.app.util.PermissionUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private enum class SearchTimeFilter(val label: String, val maxAgeMs: Long) {
    ANY("Any Time", Long.MAX_VALUE),
    TODAY("Today", 86_400_000L),
    WEEK("7 Days", 7L * 86_400_000L),
    MONTH("30 Days", 30L * 86_400_000L)
}

private enum class SearchDurationFilter(val label: String) {
    ANY("Any Length"),
    SHORT("< 2 min"),
    STANDARD("2–4 min"),
    LONG("4+ min")
}

private enum class SearchSortOrder(val label: String) {
    RECENT("Recent"),
    MOST_PLAYED("Most Played"),
    LONGEST("Duration"),
    TITLE_AZ("A–Z")
}

private data class IndexedSearchItem(
    val id: String,
    val canonicalKey: String,
    val trackId: String,
    val title: String,
    val artist: String,
    val subtitle: String,
    val sourcePkg: String,
    val sourceLabel: String,
    val albumArtUrl: String? = null,
    val playCount: Int = 0,
    val lastActivityMs: Long = 0L,
    val durationMs: Long = 0L,
    val isPlayed: Boolean = false,
    val isSaved: Boolean = false,
    val isInVault: Boolean = false,
    val isLocal: Boolean = false,
    val vaultId: String? = null,
    val vaultStatus: TrackVaultUiStatus = TrackVaultUiStatus(),
    val localMatch: LocalAudioMatch? = null,
    val titleLower: String = title.lowercase(),
    val artistLower: String = artist.lowercase(),
    val extraLower: String = subtitle.lowercase()
)

@Composable
fun SearchScreen(
    vm: TuneMindViewModel,
    selectedTargetPlayer: String,
    onBack: () -> Unit,
    onPlayTrack: (title: String, artist: String, spotifyUri: String?, sourcePkg: String) -> Unit,
    onAskAgentAboutTrack: (title: String, artist: String, freshness: Int, spotifyUri: String?) -> Unit
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val theme = LocalAdaptiveTheme.current

    val historyState by vm.historyState.collectAsState()
    val homeState by vm.homeState.collectAsState()
    val vaultTracks by vm.vaultState.collectAsState()
    val libraryTracks by vm.crossAppLibraryTracks.collectAsState()
    val playlists by vm.tuneMindPlaylists.collectAsState()
    val nowPlaying = homeState.nowPlaying

    var query by remember { mutableStateOf("") }
    // 0=All, 1=Played, 2=Saved, 3=Phone Audio, 4=Vault
    var selectedTab by remember { mutableIntStateOf(0) }
    var showFiltersPanel by remember { mutableStateOf(false) }
    var timeFilter by remember { mutableStateOf(SearchTimeFilter.ANY) }
    var durationFilter by remember { mutableStateOf(SearchDurationFilter.ANY) }
    var sourceFilterPkg by remember { mutableStateOf("ALL") }
    var sortOrder by remember { mutableStateOf(SearchSortOrder.RECENT) }
    var resultLimit by remember { mutableIntStateOf(80) }

    var hasAudioPerm by remember { mutableStateOf(PermissionUtils.hasAudioStoragePermission(context)) }
    var localAudioTracks by remember { mutableStateOf<List<LocalAudioMatch>>(emptyList()) }
    var feedbackBanner by remember { mutableStateOf<String?>(null) }
    var inspectedSearchItem by remember { mutableStateOf<IndexedSearchItem?>(null) }

    val primaryAccent = theme.primaryAccent
    val libraryTeal = Color(0xFF38BDF8)
    val vaultAmber = Color(0xFFF59E0B)
    val localGreen = Color(0xFF10B981)

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasAudioPerm = PermissionUtils.hasAudioStoragePermission(context)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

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
            feedbackBanner = "Open Permissions → Music & Audio → Allow so TuneMind can scan your phone's songs."
        }
    }

    // Load local audio files ONCE when permission changes — never re-query MediaStore on keystroke
    LaunchedEffect(hasAudioPerm) {
        localAudioTracks = if (hasAudioPerm) {
            withContext(Dispatchers.IO) {
                TuneMindInAppPlayer.queryLocalAudioLibrary(context, limit = 200)
            }
        } else {
            emptyList()
        }
    }

    // Build light O(N) search index OFF the main thread so tapping search opens instantly with zero lag
    val indexedItems by produceState<List<IndexedSearchItem>>(
        initialValue = emptyList(),
        historyState.tracks,
        homeState.recentTracks,
        libraryTracks,
        playlists,
        vaultTracks,
        localAudioTracks,
        selectedTargetPlayer
    ) {
        value = withContext(Dispatchers.Default) {
            val map = LinkedHashMap<String, IndexedSearchItem>(256)
            val nowMs = System.currentTimeMillis()
            val cfg = DopamineVaultEngine.DEFAULT_CONFIG

            // 1. Permanent Cross-App Library (fastest canonical source + saved status + duration)
            for (lib in libraryTracks) {
                val key = TrackIdentityResolver.buildNormalizedMatchKey(lib.title, lib.artist)
                val pkg = lib.primarySourcePackage.ifBlank { selectedTargetPlayer }
                val label = CrossAppPlayRecorder.resolveFriendlyPlayerName(pkg)
                val sub = listOfNotNull(
                    label.takeIf { it.isNotBlank() },
                    lib.album.takeIf { it.isNotBlank() },
                    formatDurationSearchLabel(lib.durationMs)
                ).joinToString(" · ")
                map[key] = IndexedSearchItem(
                    id = "lib_${lib.canonicalTrackKey}",
                    canonicalKey = key,
                    trackId = lib.trackId,
                    title = lib.title,
                    artist = lib.artist,
                    subtitle = sub.ifBlank { "TuneMind Library" },
                    sourcePkg = pkg,
                    sourceLabel = label,
                    albumArtUrl = lib.albumArtUrl,
                    playCount = lib.playCount.coerceAtLeast(0),
                    lastActivityMs = lib.lastPlayedAtMs,
                    durationMs = lib.durationMs.coerceAtLeast(0L),
                    isPlayed = lib.playCount > 0,
                    isSaved = lib.isLiked,
                    vaultStatus = vm.resolveTrackVaultStatus(lib.title, lib.artist, null, lib.trackId)
                )
            }

            // 2. Recent observed history
            val recents = historyState.tracks.ifEmpty { homeState.recentTracks }
            for (entry in recents) {
                val t = entry.title?.trim().orEmpty()
                if (t.isBlank()) continue
                val a = entry.artist?.trim()?.ifBlank { "Unknown Artist" } ?: "Unknown Artist"
                val key = TrackIdentityResolver.buildNormalizedMatchKey(t, a)
                val pkg = entry.sourcePackage?.ifBlank { null } ?: selectedTargetPlayer
                val label = CrossAppPlayRecorder.resolveFriendlyPlayerName(pkg)
                val canonicalId = entry.canonicalTrackId()
                val seenMs = entry.lastObservedAppearanceAtMs ?: 0L
                val existing = map[key]
                if (existing != null) {
                    if (seenMs > existing.lastActivityMs || !existing.isPlayed) {
                        map[key] = existing.copy(
                            lastActivityMs = maxOf(existing.lastActivityMs, seenMs),
                            isPlayed = true,
                            playCount = maxOf(existing.playCount, entry.distinctAppearanceCount)
                        )
                    }
                } else {
                    map[key] = IndexedSearchItem(
                        id = "hist_${entry.entryId}",
                        canonicalKey = key,
                        trackId = canonicalId,
                        title = t,
                        artist = a,
                        subtitle = listOfNotNull(label, entry.album?.takeIf { it.isNotBlank() }).joinToString(" · "),
                        sourcePkg = pkg,
                        sourceLabel = label,
                        playCount = entry.distinctAppearanceCount.coerceAtLeast(1),
                        lastActivityMs = seenMs,
                        isPlayed = true,
                        vaultStatus = vm.resolveTrackVaultStatus(t, a, null, canonicalId)
                    )
                }
            }

            // 3. TuneMind Playlists tracks
            for (pl in playlists) {
                for (pt in pl.tracks) {
                    val key = TrackIdentityResolver.buildNormalizedMatchKey(pt.title, pt.artist)
                    val existing = map[key]
                    if (existing == null) {
                        val pkg = pt.sourcePlayer.ifBlank { selectedTargetPlayer }
                        val label = CrossAppPlayRecorder.resolveFriendlyPlayerName(pkg)
                        val cid = pt.trackId.ifBlank {
                            TrackIdentityResolver.buildDeterministicTrackId(pt.title, pt.artist)
                        }
                        map[key] = IndexedSearchItem(
                            id = "pl_${pl.playlist.playlistId}_${pt.entryId}",
                            canonicalKey = key,
                            trackId = cid,
                            title = pt.title,
                            artist = pt.artist,
                            subtitle = "Playlist · ${pl.playlist.name}",
                            sourcePkg = pkg,
                            sourceLabel = label,
                            lastActivityMs = maxOf(pl.playlist.updatedAtMs, pt.addedAtMs),
                            vaultStatus = vm.resolveTrackVaultStatus(pt.title, pt.artist, null, cid)
                        )
                    }
                }
            }

            // 4. Dopamine Vault tracks
            for (vt in vaultTracks) {
                val key = TrackIdentityResolver.buildNormalizedMatchKey(vt.title, vt.artist)
                val entryFresh = (100 - vt.satietyScore.coerceIn(40, 99)).coerceIn(1, cfg.enterRestingFreshnessThreshold)
                val entryExp = cfg.eMax * (1f - entryFresh / 100f)
                val eExit = kotlin.math.max(0.05f, cfg.eMax * (1f - cfg.graduateToFreshFreshnessThreshold / 100f))
                val safeTotal = vt.totalDays.coerceIn(0.5f, 14f)
                val lambda = (kotlin.math.ln(kotlin.math.max(eExit + 0.1f, entryExp) / eExit) / safeTotal).coerceIn(0.08f, 1.5f)
                val elapsedDays = kotlin.math.max(0L, nowMs - vt.quarantinedAtMs).toDouble() / DopamineVaultEngine.DAY_MS.toDouble()
                val expNow = (entryExp * kotlin.math.exp(-lambda.toDouble() * elapsedDays)).toFloat()
                val fresh = DopamineVaultEngine.computeFreshnessScore(expNow, cfg.eMax)
                val progress = DopamineVaultEngine.computeRecoveryProgress(
                    fresh,
                    DopamineVaultEngine.VaultSongState.RESTING,
                    entryFresh,
                    cfg
                )
                val cid = vt.resolvedCanonicalTrackId()
                val existing = map[key]
                val vStatus = vm.resolveTrackVaultStatus(vt.title, vt.artist, null, cid)
                if (existing != null) {
                    map[key] = existing.copy(
                        isInVault = true,
                        vaultId = vt.id,
                        vaultStatus = vStatus,
                        lastActivityMs = maxOf(existing.lastActivityMs, vt.quarantinedAtMs)
                    )
                } else {
                    val pkg = vt.sourcePackage.ifBlank { selectedTargetPlayer }
                    val label = CrossAppPlayRecorder.resolveFriendlyPlayerName(pkg)
                    map[key] = IndexedSearchItem(
                        id = "vault_${vt.id}",
                        canonicalKey = key,
                        trackId = cid,
                        title = vt.title,
                        artist = vt.artist,
                        subtitle = "$label · ${(progress * 100f).toInt().coerceIn(0, 100)}% recovered",
                        sourcePkg = pkg,
                        sourceLabel = label,
                        lastActivityMs = vt.quarantinedAtMs,
                        isInVault = true,
                        vaultId = vt.id,
                        vaultStatus = vStatus
                    )
                }
            }

            // 5. Phone Audio local files
            for (local in localAudioTracks) {
                val artist = local.artist.ifBlank { "Device Audio" }
                val key = TrackIdentityResolver.buildNormalizedMatchKey(local.title, artist)
                val existing = map[key]
                if (existing != null) {
                    map[key] = existing.copy(
                        isLocal = true,
                        localMatch = local,
                        durationMs = if (existing.durationMs > 0L) existing.durationMs else local.durationMs.coerceAtLeast(0L)
                    )
                } else {
                    val cid = TrackIdentityResolver.buildDeterministicTrackId(local.title, artist)
                    val durText = formatDurationSearchLabel(local.durationMs)
                    map[key] = IndexedSearchItem(
                        id = "loc_${local.contentUri}",
                        canonicalKey = key,
                        trackId = cid,
                        title = local.title,
                        artist = artist,
                        subtitle = listOfNotNull("Phone Audio", local.album.takeIf { it.isNotBlank() }, durText).joinToString(" · "),
                        sourcePkg = context.packageName,
                        sourceLabel = "Phone Audio",
                        durationMs = local.durationMs.coerceAtLeast(0L),
                        isLocal = true,
                        localMatch = local,
                        vaultStatus = vm.resolveTrackVaultStatus(local.title, artist, null, cid)
                    )
                }
            }

            map.values.toList()
        }
    }

    val availableSourceFilters = remember(indexedItems) {
        indexedItems
            .map { it.sourcePkg to it.sourceLabel }
            .distinctBy { it.first }
            .sortedBy { it.second }
    }

    val activeFacetCount = remember(timeFilter, durationFilter, sourceFilterPkg, sortOrder) {
        var c = 0
        if (timeFilter != SearchTimeFilter.ANY) c++
        if (durationFilter != SearchDurationFilter.ANY) c++
        if (sourceFilterPkg != "ALL") c++
        if (sortOrder != SearchSortOrder.RECENT) c++
        c
    }

    // Ultra-fast <1ms single-pass filter over already-prepared SearchIndexItems
    val filteredItems = remember(
        indexedItems,
        query,
        selectedTab,
        timeFilter,
        durationFilter,
        sourceFilterPkg,
        sortOrder
    ) {
        val cleanQuery = query.trim().lowercase()
        val nowMs = System.currentTimeMillis()
        val timeCutoff = if (timeFilter == SearchTimeFilter.ANY) 0L else nowMs - timeFilter.maxAgeMs

        val matched = indexedItems.filter { item ->
            val tabOk = when (selectedTab) {
                1 -> item.isPlayed
                2 -> item.isSaved
                3 -> item.isLocal
                4 -> item.isInVault
                else -> true
            }
            if (!tabOk) return@filter false

            if (sourceFilterPkg != "ALL" && !item.sourcePkg.equals(sourceFilterPkg, ignoreCase = true)) {
                return@filter false
            }

            if (timeFilter != SearchTimeFilter.ANY && item.lastActivityMs < timeCutoff) {
                return@filter false
            }

            if (durationFilter != SearchDurationFilter.ANY) {
                val d = item.durationMs
                val durOk = when (durationFilter) {
                    SearchDurationFilter.SHORT -> d in 1L..119_999L
                    SearchDurationFilter.STANDARD -> d in 120_000L..240_000L
                    SearchDurationFilter.LONG -> d > 240_000L
                    SearchDurationFilter.ANY -> true
                }
                if (!durOk) return@filter false
            }

            if (cleanQuery.isEmpty()) return@filter true
            item.titleLower.contains(cleanQuery) ||
                item.artistLower.contains(cleanQuery) ||
                item.extraLower.contains(cleanQuery) ||
                item.sourceLabel.lowercase().contains(cleanQuery)
        }

        when (sortOrder) {
            SearchSortOrder.RECENT -> matched.sortedWith(
                compareByDescending<IndexedSearchItem> { it.lastActivityMs }.thenByDescending { it.playCount }
            )
            SearchSortOrder.MOST_PLAYED -> matched.sortedWith(
                compareByDescending<IndexedSearchItem> { it.playCount }.thenByDescending { it.lastActivityMs }
            )
            SearchSortOrder.LONGEST -> matched.sortedWith(
                compareByDescending<IndexedSearchItem> { it.durationMs }.thenByDescending { it.lastActivityMs }
            )
            SearchSortOrder.TITLE_AZ -> matched.sortedBy { it.titleLower }
        }
    }

    val visibleSlice = remember(filteredItems, resultLimit) {
        if (filteredItems.size > resultLimit) filteredItems.take(resultLimit) else filteredItems
    }

    fun playSearchItem(item: IndexedSearchItem) {
        if (item.localMatch != null) {
            val played = TuneMindInAppPlayer.playLocalUri(
                context = context,
                uri = item.localMatch.contentUri,
                title = item.localMatch.title,
                artist = item.localMatch.artist,
                album = item.localMatch.album.ifBlank { null },
                expectedDurationMs = item.localMatch.durationMs
            )
            if (played) {
                vm.setAgentActiveTrack(
                    title = item.localMatch.title,
                    artist = item.localMatch.artist,
                    sourcePackage = context.packageName,
                    trackId = item.trackId
                )
                feedbackBanner = "Playing \"${item.title}\" in TuneMind"
                return
            }
        }
        onPlayTrack(item.title, item.artist, null, item.sourcePkg)
        feedbackBanner = "Starting \"${item.title}\"…"
    }

    StudioAmbientBackground {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 10.dp)
        ) {
            // Top bar with Lightweight Search Input + Filter Toggle
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                IconButton(onClick = onBack, modifier = Modifier.size(40.dp)) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back",
                        tint = theme.primaryText
                    )
                }

                OutlinedTextField(
                    value = query,
                    onValueChange = {
                        query = it
                        resultLimit = 80
                    },
                    placeholder = {
                        Text(
                            text = "Filter played & detected songs…",
                            color = theme.secondaryText.copy(alpha = 0.65f),
                            fontSize = 14.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = null,
                            tint = primaryAccent,
                            modifier = Modifier.size(20.dp)
                        )
                    },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { query = "" }) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Clear",
                                    tint = theme.secondaryText,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { focusManager.clearFocus() }),
                    shape = RoundedCornerShape(24.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = theme.primaryText,
                        unfocusedTextColor = theme.primaryText,
                        focusedContainerColor = theme.cardSurface.copy(alpha = 0.90f),
                        unfocusedContainerColor = theme.cardSurface.copy(alpha = 0.68f),
                        focusedBorderColor = primaryAccent.copy(alpha = 0.65f),
                        unfocusedBorderColor = theme.border.copy(alpha = 0.45f),
                        cursorColor = primaryAccent
                    ),
                    modifier = Modifier.weight(1f)
                )

                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape)
                        .background(
                            if (showFiltersPanel || activeFacetCount > 0) primaryAccent.copy(alpha = 0.18f)
                            else theme.cardSurface.copy(alpha = 0.72f)
                        )
                        .border(
                            1.dp,
                            if (showFiltersPanel || activeFacetCount > 0) primaryAccent.copy(alpha = 0.55f)
                            else theme.border.copy(alpha = 0.45f),
                            CircleShape
                        )
                        .clickable { showFiltersPanel = !showFiltersPanel },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Tune,
                        contentDescription = "Filters",
                        tint = if (showFiltersPanel || activeFacetCount > 0) primaryAccent else theme.primaryText,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            MagicalSegmentedTabs(
                tabs = listOf(
                    MagicalTabItem("All", primaryAccent),
                    MagicalTabItem("Played", libraryTeal),
                    MagicalTabItem("Saved", Color(0xFFFB7185)),
                    MagicalTabItem("Phone", localGreen),
                    MagicalTabItem("Vault", vaultAmber)
                ),
                selectedIndex = selectedTab,
                onSelectTab = {
                    selectedTab = it
                    resultLimit = 80
                },
                height = 40.dp
            )

            // Expandable Multi-Facet Filter Drawer (Time · Duration · Player · Sort)
            AnimatedVisibility(visible = showFiltersPanel) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 10.dp)
                        .clip(RoundedCornerShape(18.dp))
                        .background(theme.cardSurface.copy(alpha = 0.85f))
                        .border(0.8.dp, theme.border.copy(alpha = 0.45f), RoundedCornerShape(18.dp))
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (activeFacetCount > 0) "Filters ($activeFacetCount active)" else "Filter Songs",
                            color = theme.primaryText,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        if (activeFacetCount > 0) {
                            Text(
                                text = "Reset",
                                color = primaryAccent,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable {
                                        timeFilter = SearchTimeFilter.ANY
                                        durationFilter = SearchDurationFilter.ANY
                                        sourceFilterPkg = "ALL"
                                        sortOrder = SearchSortOrder.RECENT
                                    }
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }

                    // Time Filter Row
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        SearchTimeFilter.entries.forEach { tf ->
                            SearchFacetChip(
                                label = tf.label,
                                selected = timeFilter == tf,
                                accent = primaryAccent,
                                onClick = { timeFilter = tf }
                            )
                        }
                    }

                    // Duration Filter Row
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        SearchDurationFilter.entries.forEach { df ->
                            SearchFacetChip(
                                label = df.label,
                                selected = durationFilter == df,
                                accent = libraryTeal,
                                onClick = { durationFilter = df }
                            )
                        }
                    }

                    // Player Filter Row
                    if (availableSourceFilters.size > 1) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            SearchFacetChip(
                                label = "All Players",
                                selected = sourceFilterPkg == "ALL",
                                accent = localGreen,
                                onClick = { sourceFilterPkg = "ALL" }
                            )
                            availableSourceFilters.forEach { (pkg, label) ->
                                SearchFacetChip(
                                    label = label,
                                    selected = sourceFilterPkg.equals(pkg, ignoreCase = true),
                                    accent = localGreen,
                                    onClick = { sourceFilterPkg = pkg }
                                )
                            }
                        }
                    }

                    // Sort Row
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Sort:",
                            color = theme.textMuted,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(end = 2.dp)
                        )
                        SearchSortOrder.entries.forEach { so ->
                            SearchFacetChip(
                                label = so.label,
                                selected = sortOrder == so,
                                accent = vaultAmber,
                                onClick = { sortOrder = so }
                            )
                        }
                    }
                }
            }

            if (!feedbackBanner.isNullOrBlank()) {
                Spacer(modifier = Modifier.height(8.dp))
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = primaryAccent.copy(alpha = 0.14f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = feedbackBanner!!,
                        color = theme.primaryText,
                        fontSize = 12.5.sp,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            if (selectedTab == 3 && !hasAudioPerm) {
                SoftGlassCard(modifier = Modifier.fillMaxWidth(), accentTint = localGreen) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "Allow Phone Audio Access",
                            fontSize = 16.sp,
                            fontWeight = FontWeight.Bold,
                            color = theme.primaryText
                        )
                        Text(
                            text = "Grant audio library access so TuneMind can index and play songs stored on your device.",
                            fontSize = 13.sp,
                            color = theme.secondaryText,
                            lineHeight = 19.sp
                        )
                        Button(
                            onClick = {
                                runCatching {
                                    audioPermissionLauncher.launch(PermissionUtils.audioStoragePermissionName())
                                }.onFailure {
                                    PermissionUtils.openAppDetailsSettings(context)
                                }
                            },
                            shape = RoundedCornerShape(28.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = localGreen,
                                contentColor = Color(0xFF06100C)
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                        ) {
                            Text("Allow Audio Access", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        }
                    }
                }
            } else if (filteredItems.isEmpty()) {
                SoftGlassCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 18.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = null,
                            tint = theme.secondaryText.copy(alpha = 0.45f),
                            modifier = Modifier.size(34.dp)
                        )
                        Text(
                            text = if (query.isBlank() && activeFacetCount == 0) {
                                "No songs indexed in this tab yet"
                            } else {
                                "No matching songs found"
                            },
                            color = theme.primaryText,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        if (activeFacetCount > 0) {
                            OutlinedButton(
                                onClick = {
                                    timeFilter = SearchTimeFilter.ANY
                                    durationFilter = SearchDurationFilter.ANY
                                    sourceFilterPkg = "ALL"
                                    sortOrder = SearchSortOrder.RECENT
                                },
                                shape = RoundedCornerShape(24.dp),
                                border = BorderStroke(1.dp, primaryAccent.copy(alpha = 0.5f))
                            ) {
                                Text("Clear Filters", color = primaryAccent, fontSize = 12.5.sp)
                            }
                        } else if (query.isNotBlank()) {
                            OutlinedButton(
                                onClick = {
                                    onAskAgentAboutTrack(query.trim(), "", 90, null)
                                    onBack()
                                },
                                shape = RoundedCornerShape(24.dp),
                                border = BorderStroke(1.dp, primaryAccent.copy(alpha = 0.5f))
                            ) {
                                Text(
                                    text = "Ask TuneMind for \"${query.trim()}\"",
                                    color = primaryAccent,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${filteredItems.size} ${if (filteredItems.size == 1) "song" else "songs"}",
                        color = theme.secondaryText,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                    if (activeFacetCount > 0) {
                        val activeSummary = listOfNotNull(
                            timeFilter.takeIf { it != SearchTimeFilter.ANY }?.label,
                            durationFilter.takeIf { it != SearchDurationFilter.ANY }?.label,
                            availableSourceFilters.firstOrNull { it.first.equals(sourceFilterPkg, true) }?.second
                        ).joinToString(" · ")
                        if (activeSummary.isNotBlank()) {
                            Text(
                                text = activeSummary,
                                color = primaryAccent,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 28.dp)
                ) {
                    itemsIndexed(
                        items = visibleSlice,
                        key = { _, item -> item.id },
                        contentType = { _, _ -> "search_track" }
                    ) { _, item ->
                        val isPlayingNow = nowPlaying?.isPlaying == true &&
                            ListeningPlayDeduplicator.isSameTrack(
                                nowPlaying.title,
                                nowPlaying.artist,
                                nowPlaying.spotifyUri,
                                item.title,
                                item.artist,
                                null
                            )
                        val accent = when {
                            isPlayingNow -> localGreen
                            item.isInVault -> vaultAmber
                            item.isLocal -> localGreen
                            else -> primaryAccent
                        }
                        TuneMindTrackCard(
                            title = item.title,
                            artist = item.artist,
                            subtitle = item.subtitle,
                            appLabel = item.sourceLabel,
                            playCount = item.playCount,
                            showUnplayedLabel = true,
                            zeroPlayLabel = if (item.isLocal) "On device" else "Saved in TuneMind",
                            isCurrentlyPlaying = isPlayingNow,
                            freshnessPercent = item.vaultStatus.freshnessPercent.takeIf { item.playCount > 0 || item.isInVault },
                            isCoolingDown = item.isInVault || item.vaultStatus.isCoolingDown,
                            cooldownRemainingLabel = item.vaultStatus.cooldownRemainingLabel,
                            recoveryPercent = item.vaultStatus.recoveryPercent.takeIf { item.isInVault },
                            accentColor = accent,
                            albumArtUrl = item.albumArtUrl,
                            trackId = item.trackId,
                            trailingActions = {
                                IconButton(
                                    onClick = {
                                        vm.saveTrackToCrossAppLiked(
                                            title = item.title,
                                            artist = item.artist,
                                            sourcePkg = item.sourcePkg,
                                            trackId = item.trackId,
                                            albumArtUrl = item.albumArtUrl,
                                            durationMs = item.durationMs
                                        )
                                        feedbackBanner = if (item.isSaved) {
                                            "Removed \"${item.title}\" from Saved"
                                        } else {
                                            "Saved \"${item.title}\" to TuneMind Library"
                                        }
                                    },
                                    modifier = Modifier.size(32.dp)
                                ) {
                                    Icon(
                                        imageVector = if (item.isSaved) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                                        contentDescription = "Save to Library",
                                        tint = if (item.isSaved) Color(0xFFFB7185) else theme.secondaryText.copy(alpha = 0.6f),
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            },
                            onPlayClick = { playSearchItem(item) },
                            onCardClick = { inspectedSearchItem = item },
                            onMoreClick = { inspectedSearchItem = item }
                        )
                    }

                    if (filteredItems.size > visibleSlice.size) {
                        item(key = "load_more_search") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 10.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                OutlinedButton(
                                    onClick = { resultLimit += 80 },
                                    shape = RoundedCornerShape(20.dp),
                                    border = BorderStroke(1.dp, primaryAccent.copy(alpha = 0.45f))
                                ) {
                                    Text(
                                        text = "Show more (${filteredItems.size - visibleSlice.size} remaining)",
                                        color = primaryAccent,
                                        fontSize = 12.5.sp
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    inspectedSearchItem?.let { item ->
        val vStatus = vm.resolveTrackVaultStatus(item.title, item.artist, null, item.trackId)
        UniversalSongMemoryProfileSheet(
            target = SongMemorySheetTarget(
                title = item.title,
                artist = item.artist,
                trackId = item.trackId,
                sourcePackage = item.sourcePkg,
                albumArtUrl = item.albumArtUrl,
                playCountHint = item.playCount,
                vaultStatusHint = vStatus
            ),
            vm = vm,
            onDismiss = { inspectedSearchItem = null },
            onPlayNow = { playSearchItem(item) },
            onMoveToResting = if (!vStatus.isInVault) {
                {
                    vm.quarantineTrack(
                        title = item.title,
                        artist = item.artist,
                        sourcePackage = item.sourcePkg,
                        trackId = item.trackId
                    )
                    feedbackBanner = "Moved \"${item.title}\" to Resting Vault"
                }
            } else null,
            onMoveToFresh = if (vStatus.isInVault && !vStatus.vaultId.isNullOrBlank()) {
                {
                    vm.restoreFromVault(vStatus.vaultId)
                    feedbackBanner = "Restored \"${item.title}\" to Fresh"
                }
            } else null,
            onAskAgent = {
                onAskAgentAboutTrack(item.title, item.artist, vStatus.freshnessPercent, null)
                onBack()
            },
            onSyncAtmosphere = {
                vm.syncAtmosphereToTrack(item.title, item.artist)
                feedbackBanner = "Synced TuneMind atmosphere to \"${item.title}\""
            }
        )
    }
}

@Composable
private fun SearchFacetChip(
    label: String,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit
) {
    val theme = LocalAdaptiveTheme.current
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .background(if (selected) accent.copy(alpha = 0.20f) else theme.elevatedSurface.copy(alpha = 0.6f))
            .border(
                width = 0.8.dp,
                color = if (selected) accent else theme.border.copy(alpha = 0.4f),
                shape = RoundedCornerShape(16.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 6.dp)
    ) {
        Text(
            text = label,
            color = if (selected) theme.primaryText else theme.secondaryText,
            fontSize = 11.5.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            maxLines = 1
        )
    }
}

private fun formatDurationSearchLabel(ms: Long): String? {
    if (ms <= 0L) return null
    val sec = ms / 1000L
    return "%d:%02d".format(sec / 60L, sec % 60L)
}
