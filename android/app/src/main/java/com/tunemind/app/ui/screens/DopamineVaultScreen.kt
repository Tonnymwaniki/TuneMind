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
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tunemind.app.data.local.CrossAppPlayLogEntity
import com.tunemind.app.data.local.CrossAppPlayRecorder
import com.tunemind.app.data.local.CrossAppTrackEntity
import com.tunemind.app.data.local.TuneMindPlaylistWithTracks
import com.tunemind.app.domain.ai.ForYouLearningSummary
import com.tunemind.app.domain.memory.SongRecommendationContext
import com.tunemind.app.domain.model.TrackMemoryEntry
import com.tunemind.app.domain.recommendation.AiRecommendationEntity
import com.tunemind.app.domain.vault.DopamineVaultEngine
import com.tunemind.app.domain.vault.VaultSongStateEntity
import com.tunemind.app.domain.vault.VaultStateTransitionEntity
import com.tunemind.app.ui.GraduatedVaultSummary
import com.tunemind.app.ui.ManualFreshTrack
import com.tunemind.app.ui.TrackVaultUiStatus
import com.tunemind.app.ui.VaultTrack
import com.tunemind.app.ui.components.MagicalSegmentedTabs
import com.tunemind.app.ui.components.MagicalTabItem
import com.tunemind.app.ui.components.SoftGlassCard
import com.tunemind.app.ui.components.SongMemorySheetTarget
import com.tunemind.app.ui.components.StudioAmbientBackground
import com.tunemind.app.ui.components.TuneMindTrackCard
import com.tunemind.app.ui.components.UniversalSongMemoryProfileSheet
import com.tunemind.app.ui.theme.LocalAdaptiveTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

data class DopamineSongItem(
    val id: String,
    val title: String,
    val artist: String,
    val freshnessPercent: Int,
    val playCount: Int,
    val spotifyUri: String?,
    val sourcePackage: String,
    val isCoolingDown: Boolean,
    val isFromVault: Boolean = false,
    val trackId: String = "",
    val canonicalTrackKey: String = "",
    val vaultId: String? = null,
    val cooldownRemainingLabel: String? = null,
    val recoveryPercent: Int? = null,
    val entryReason: String? = null,
    val albumArtUrl: String? = null,
    val freshCategory: DopamineVaultEngine.FreshCategory = DopamineVaultEngine.FreshCategory.PEAK_FRESH,
    val freshReason: String? = null,
    val readinessScore: Int = freshnessPercent,
    val isManualFresh: Boolean = false,
    val statusLabel: String = "Fresh",
    val enteredAtMs: Long = 0L,
    val progressFraction: Float = 1f,
    val totalListeningMs: Long = 0L,
    val recentListeningCount: Int = 0,
    val sessionsSinceTransition: Int = 0,
    val evidenceQuality: String = DopamineVaultEngine.EvidenceQuality.OBSERVED_SESSION.name,
    val explanation: String = ""
)

@Composable
fun DopamineVaultScreen(
    recentTracks: List<TrackMemoryEntry>,
    vaultTracks: List<VaultTrack>,
    nowPlayingTitle: String?,
    onPlayTrack: (title: String, artist: String, spotifyUri: String?, sourcePackage: String) -> Unit,
    onAskAgentAboutTrack: (title: String, artist: String, freshnessPercent: Int, spotifyUri: String?) -> Unit,
    onSyncAtmosphereToTrack: (title: String, artist: String) -> Unit,
    onQuarantineTrack: (title: String, artist: String) -> Unit,
    onRestoreVaultTrack: (id: String) -> Unit,
    onCycleAtmospherePalette: () -> Unit,
    forYouPicks: List<AiRecommendationEntity> = emptyList(),
    learningState: ForYouLearningSummary = ForYouLearningSummary(),
    isDiscovering: Boolean = false,
    isForYouAiEnabled: Boolean = false,
    onToggleForYouAi: (Boolean) -> Unit = {},
    resolvePlayCount: (title: String?, artist: String?, uri: String?) -> Int = { _, _, _ -> 0 },
    isTrackCurrentlyPlaying: (title: String?, artist: String?, uri: String?) -> Boolean = { t, _, _ ->
        !nowPlayingTitle.isNullOrBlank() && !t.isNullOrBlank() && t.equals(nowPlayingTitle.trim(), ignoreCase = true)
    },
    onRefreshForYou: () -> Unit = {},
    onSaveForYou: (AiRecommendationEntity, Boolean) -> Unit = { _, _ -> },
    onDismissForYou: (AiRecommendationEntity) -> Unit = {},
    onPlayForYouTrack: (AiRecommendationEntity) -> Unit = { rec ->
        onPlayTrack(rec.title, rec.artist, rec.spotifyUri, "unknown_player")
    },
    onPreviewForYouTrack: (AiRecommendationEntity) -> Unit = { rec ->
        onPlayTrack(rec.title, rec.artist, rec.spotifyUri, "tunemind_inapp")
    },
    onAddToQueue: (title: String, artist: String, spotifyUri: String?) -> Unit = { _, _, _ -> },
    onSaveToLiked: (title: String, artist: String, spotifyUri: String?) -> Unit = { _, _, _ -> },
    onExportForYouPlaylist: (List<AiRecommendationEntity>) -> Unit = {},
    requestedSubTab: Int? = null,
    onConsumeRequestedSubTab: () -> Unit = {},
    graduatedTracks: List<GraduatedVaultSummary> = emptyList(),
    onTickVaultLifecycle: () -> Unit = {},
    resolveTrackVaultStatus: (title: String?, artist: String?, uri: String?, trackId: String?) -> TrackVaultUiStatus = { _, _, _, _ -> TrackVaultUiStatus() },
    crossAppLibraryTracks: List<CrossAppTrackEntity> = emptyList(),
    tuneMindPlaylists: List<TuneMindPlaylistWithTracks> = emptyList(),
    savedRecommendations: List<AiRecommendationEntity> = emptyList(),
    restoredAtMap: Map<String, Long> = emptyMap(),
    manualFreshTracks: List<ManualFreshTrack> = emptyList(),
    freshExcludedKeys: Set<String> = emptySet(),
    onAddToFresh: (title: String, artist: String, sourcePackage: String?, spotifyUri: String?, trackId: String?, albumArtUrl: String?) -> Unit = { _, _, _, _, _, _ -> },
    onRemoveFromFresh: (title: String, artist: String, spotifyUri: String?, trackId: String?) -> Unit = { _, _, _, _ -> },
    hasProAccess: Boolean = true,
    onOpenProUpgrade: ((String?) -> Unit)? = null,
    vaultSongStates: List<VaultSongStateEntity> = emptyList(),
    vaultTransitions: List<VaultStateTransitionEntity> = emptyList(),
    vaultPlayLogs: List<CrossAppPlayLogEntity> = emptyList(),
    onMarkTransitionsSeen: () -> Unit = {},
    onEnsureForYouLoaded: () -> Unit = {},
    onOpenGuide: () -> Unit = {}
) {
    val theme = LocalAdaptiveTheme.current
    val vaultContext = androidx.compose.ui.platform.LocalContext.current
    val activeDiscoveryMode by com.tunemind.app.domain.retention.DiscoveryPreferenceStore.modeFlow.collectAsState()
    var discoveryFeedbackHistory by remember { mutableStateOf<List<com.tunemind.app.domain.retention.DiscoveryFeedbackEntity>>(emptyList()) }
    LaunchedEffect(Unit) {
        com.tunemind.app.domain.retention.DiscoveryPreferenceStore.getMode(vaultContext)
        val uid = runCatching { com.tunemind.app.data.auth.TuneMindAuthSessionManager.getInstance(vaultContext).sessionFlow.value.userId }
            .getOrNull()?.takeIf { it.isNotBlank() } ?: "local_device_user"
        discoveryFeedbackHistory = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            runCatching { com.tunemind.app.data.local.TuneMindDatabase.getInstance(vaultContext).retentionDao().listDiscoveryFeedback(uid) }
                .getOrDefault(emptyList())
        }
    }
    val repetitionSensitivity by com.tunemind.app.domain.voice.AgentSettingsStore.repetitionSensitivity.collectAsState()
    var selectedTab by remember { mutableStateOf(requestedSubTab?.takeIf { it in 0..2 } ?: 0) } // 0 = Fresh, 1 = Resting, 2 = For You
    var freshFilter by remember { mutableStateOf(0) } // 0 = All, 1 = Rediscover, 2 = Untouched, 3 = Active
    var activeSyncSong by remember { mutableStateOf<DopamineSongItem?>(null) }
    var activeForYouInspectRec by remember { mutableStateOf<AiRecommendationEntity?>(null) }
    var showManualPickerSheet by remember { mutableStateOf(false) }

    LaunchedEffect(selectedTab) {
        onTickVaultLifecycle()
        if (selectedTab == 0 || selectedTab == 1) {
            onMarkTransitionsSeen()
        } else if (selectedTab == 2) {
            onEnsureForYouLoaded()
        }
    }

    LaunchedEffect(requestedSubTab) {
        if (requestedSubTab != null && requestedSubTab in 0..2) {
            selectedTab = requestedSubTab
            onConsumeRequestedSubTab()
        }
    }

    val allSongs by produceState<List<DopamineSongItem>>(
        initialValue = emptyList(),
        recentTracks,
        vaultTracks,
        graduatedTracks,
        crossAppLibraryTracks,
        tuneMindPlaylists,
        savedRecommendations,
        restoredAtMap,
        manualFreshTracks,
        freshExcludedKeys,
        vaultSongStates,
        repetitionSensitivity
    ) {
        value = withContext(Dispatchers.Default) {
        val list = mutableListOf<DopamineSongItem>()
        val seenKeys = mutableSetOf<String>()
        val seenTitlesWithKnownArtist = mutableSetOf<String>()
        val seenIds = mutableSetOf<String>()
        val nowMs = System.currentTimeMillis()
        val sevenDaysMs = 7L * DopamineVaultEngine.DAY_MS

        val roomStateById = vaultSongStates.associateBy { it.recordingId }
        val roomStateByKey = vaultSongStates.associateBy { it.canonicalTrackKey }

        fun findRoomState(title: String, artist: String, canonicalId: String): VaultSongStateEntity? {
            return roomStateById[canonicalId]
                ?: roomStateByKey[DopamineVaultEngine.normalizeTrackKey(title, artist)]
        }

        fun claimTrackSlot(title: String, artist: String): Boolean {
            val cKey = com.tunemind.app.domain.memory.ListeningPlayDeduplicator.canonicalTrackKey(title, artist)
            if (cKey.isBlank() || cKey == "|") return false
            val normTitle = cKey.substringBefore('|', "")
            val normArtist = cKey.substringAfter('|', "")
            if (normArtist.isBlank()) {
                if (normTitle in seenTitlesWithKnownArtist) return false
            } else {
                if ("$normTitle|" in seenKeys) {
                    return false
                }
                seenTitlesWithKnownArtist.add(normTitle)
            }
            return seenKeys.add(cKey)
        }

        fun isFreshExcluded(title: String, artist: String, canonicalId: String?): Boolean {
            if (freshExcludedKeys.isEmpty()) return false
            val nKey = DopamineVaultEngine.normalizeTrackKey(title, artist)
            return freshExcludedKeys.contains(nKey) ||
                (!canonicalId.isNullOrBlank() && freshExcludedKeys.contains(canonicalId))
        }

        // 0. User Manual Fresh Additions
        for (mf in manualFreshTracks) {
            val title = mf.title.trim().takeIf { it.isNotEmpty() } ?: continue
            val artist = mf.artist.trim().ifBlank { "Music" }
            if (!claimTrackSlot(title, artist)) continue
            val cleanUri = com.tunemind.app.domain.model.TrackIdentityResolver.normalizeSpotifyUri(mf.spotifyUri)
            val canonicalId = com.tunemind.app.domain.model.TrackIdentityResolver.resolveCanonicalTrackId(
                trackId = mf.trackId,
                spotifyUri = cleanUri,
                title = title,
                artist = artist
            )
            val vaultStatus = resolveTrackVaultStatus(title, artist, cleanUri, canonicalId)
            if (vaultStatus.isInVault || isFreshExcluded(title, artist, canonicalId)) continue
            val roomSt = findRoomState(title, artist, canonicalId)
            val freshScore = roomSt?.freshnessScore ?: 99
            val plays = resolvePlayCount(title, artist, cleanUri).coerceAtLeast(0)
            val statusLbl = roomSt?.statusLabel ?: DopamineVaultEngine.computeStatusLabel(
                DopamineVaultEngine.VaultSongState.FRESH, freshScore, 1f
            )
            val safeId = "mf_${canonicalId}".let { if (seenIds.add(it)) it else "mf_${list.size}" }
            list.add(
                DopamineSongItem(
                    id = safeId,
                    title = title,
                    artist = artist,
                    freshnessPercent = freshScore,
                    playCount = plays,
                    spotifyUri = cleanUri,
                    sourcePackage = mf.sourcePackage ?: "unknown_player",
                    isCoolingDown = false,
                    isFromVault = false,
                    trackId = canonicalId,
                    canonicalTrackKey = DopamineVaultEngine.normalizeTrackKey(title, artist),
                    albumArtUrl = mf.albumArtUrl ?: roomSt?.albumArtUrl,
                    freshCategory = DopamineVaultEngine.FreshCategory.UNPLAYED_GEM,
                    freshReason = roomSt?.let { "${it.listeningSinceTransitionCount} listens since recovery" } ?: "Added to Fresh",
                    readinessScore = freshScore,
                    isManualFresh = true,
                    statusLabel = statusLbl,
                    enteredAtMs = roomSt?.enteredCurrentStateAtMs ?: mf.addedAtMs,
                    progressFraction = (freshScore / 100f).coerceIn(0f, 1f),
                    totalListeningMs = roomSt?.totalListeningMs ?: 0L,
                    recentListeningCount = roomSt?.recentListeningCount ?: plays,
                    sessionsSinceTransition = roomSt?.listeningSinceTransitionCount ?: 0,
                    evidenceQuality = roomSt?.lastEvidenceQuality ?: DopamineVaultEngine.EvidenceQuality.OBSERVED_SESSION.name,
                    explanation = roomSt?.explanationSummary ?: "Pinned in Fresh and ready to listen anytime."
                )
            )
        }

        // 1. Authoritative RESTING states (from Room VaultSongStateEntity + active Vault entries)
        for (st in vaultSongStates.filter { it.currentState == DopamineVaultEngine.VaultSongState.RESTING.name }) {
            if (!claimTrackSlot(st.title, st.artist)) continue
            val cleanUri = com.tunemind.app.domain.model.TrackIdentityResolver.normalizeSpotifyUri(st.spotifyUri)
            val plays = resolvePlayCount(st.title, st.artist, cleanUri).coerceAtLeast(st.recentListeningCount)
            val pct = (st.recoveryProgress * 100f).roundToInt().coerceIn(0, 100)
            val matchingLegacy = vaultTracks.firstOrNull {
                it.resolvedCanonicalTrackId() == st.recordingId ||
                    DopamineVaultEngine.normalizeTrackKey(it.title, it.artist) == st.canonicalTrackKey
            }
            val safeId = "room_rest_${st.recordingId}".let { if (seenIds.add(it)) it else "room_rest_${list.size}" }
            list.add(
                DopamineSongItem(
                    id = safeId,
                    title = st.title,
                    artist = st.artist,
                    freshnessPercent = st.freshnessScore,
                    playCount = plays,
                    spotifyUri = cleanUri,
                    sourcePackage = st.sourcePackage,
                    isCoolingDown = true,
                    isFromVault = true,
                    trackId = st.recordingId,
                    canonicalTrackKey = st.canonicalTrackKey,
                    vaultId = matchingLegacy?.id ?: st.recordingId,
                    cooldownRemainingLabel = st.statusLabel,
                    recoveryPercent = pct,
                    entryReason = "${st.recentListeningCount} recent sessions",
                    albumArtUrl = st.albumArtUrl,
                    readinessScore = st.freshnessScore,
                    statusLabel = st.statusLabel,
                    enteredAtMs = st.enteredCurrentStateAtMs,
                    progressFraction = st.recoveryProgress.coerceIn(0f, 1f),
                    totalListeningMs = st.totalListeningMs,
                    recentListeningCount = st.recentListeningCount,
                    sessionsSinceTransition = st.listeningSinceTransitionCount,
                    evidenceQuality = st.lastEvidenceQuality,
                    explanation = st.explanationSummary
                )
            )
        }

        for (v in vaultTracks) {
            if (!claimTrackSlot(v.title, v.artist)) continue
            val canonicalId = v.resolvedCanonicalTrackId()
            val cfg = DopamineVaultEngine.DEFAULT_CONFIG
            val entryFresh = (100 - v.satietyScore.coerceIn(40, 99)).coerceIn(1, cfg.enterRestingFreshnessThreshold)
            val entryExp = cfg.eMax * (1f - entryFresh / 100f)
            val eExit = kotlin.math.max(0.05f, cfg.eMax * (1f - cfg.graduateToFreshFreshnessThreshold / 100f))
            val safeTotal = v.totalDays.coerceIn(0.5f, 14f)
            val lambda = (kotlin.math.ln(kotlin.math.max(eExit + 0.1f, entryExp) / eExit) / safeTotal).coerceIn(0.08f, 1.5f)
            val elapsedDays = (nowMs - v.quarantinedAtMs).coerceAtLeast(0L).toDouble() / DopamineVaultEngine.DAY_MS.toDouble()
            val curExp = (entryExp * kotlin.math.exp(-lambda.toDouble() * elapsedDays)).toFloat()
            val freshness = DopamineVaultEngine.computeFreshnessScore(curExp, cfg.eMax)
            val progress = DopamineVaultEngine.computeRecoveryProgress(
                freshness, DopamineVaultEngine.VaultSongState.RESTING, entryFresh, cfg
            )
            if (freshness >= cfg.graduateToFreshFreshnessThreshold && (nowMs - v.quarantinedAtMs) >= cfg.minTransitionIntervalMs) continue
            val statusLbl = DopamineVaultEngine.computeStatusLabel(DopamineVaultEngine.VaultSongState.RESTING, freshness, progress)
            val cleanUri = com.tunemind.app.domain.model.TrackIdentityResolver.normalizeSpotifyUri(v.spotifyUri)
            val resolvedPlays = resolvePlayCount(v.title, v.artist, cleanUri).coerceAtLeast(0)
            val safeId = v.id.takeIf { it.isNotBlank() && seenIds.add(it) } ?: "vault_${list.size}"
            seenIds.add(safeId)
            list.add(
                DopamineSongItem(
                    id = safeId,
                    title = v.title,
                    artist = v.artist,
                    freshnessPercent = freshness,
                    playCount = resolvedPlays,
                    spotifyUri = cleanUri,
                    sourcePackage = v.sourcePackage.ifBlank { "unknown_player" },
                    isCoolingDown = true,
                    isFromVault = true,
                    trackId = canonicalId,
                    canonicalTrackKey = DopamineVaultEngine.normalizeTrackKey(v.title, v.artist),
                    vaultId = v.id,
                    cooldownRemainingLabel = statusLbl,
                    recoveryPercent = (progress * 100f).toInt().coerceIn(0, 100),
                    entryReason = v.entryReason.take(64),
                    readinessScore = freshness,
                    statusLabel = statusLbl,
                    enteredAtMs = v.quarantinedAtMs,
                    progressFraction = progress,
                    recentListeningCount = resolvedPlays,
                    explanation = v.entryReason
                )
            )
        }

        // 2. Graduated Vault Comebacks
        for (grad in graduatedTracks) {
            if (isFreshExcluded(grad.title, grad.artist, grad.trackId)) continue
            if (!claimTrackSlot(grad.title, grad.artist)) continue
            val roomSt = findRoomState(grad.title, grad.artist, grad.trackId)
            if (roomSt?.currentState == DopamineVaultEngine.VaultSongState.RESTING.name) continue
            val cleanUri = com.tunemind.app.domain.model.TrackIdentityResolver.normalizeSpotifyUri(grad.spotifyUri)
            val resolvedPlays = resolvePlayCount(grad.title, grad.artist, cleanUri).coerceAtLeast(0)
            val freshScore = roomSt?.freshnessScore ?: 94
            val readiness = DopamineVaultEngine.computeFreshReadiness(
                freshnessScore = freshScore,
                playCount = resolvedPlays,
                wasRecentlyRecovered = true,
                nowMs = nowMs
            )
            val statusLbl = roomSt?.statusLabel ?: readiness.statusLabel
            val safeId = "comeback_${grad.id}".let { if (seenIds.add(it)) it else "comeback_${list.size}" }
            list.add(
                DopamineSongItem(
                    id = safeId,
                    title = grad.title,
                    artist = grad.artist,
                    freshnessPercent = freshScore,
                    playCount = resolvedPlays,
                    spotifyUri = cleanUri,
                    sourcePackage = roomSt?.sourcePackage ?: "unknown_player",
                    isCoolingDown = false,
                    isFromVault = false,
                    trackId = grad.trackId,
                    canonicalTrackKey = DopamineVaultEngine.normalizeTrackKey(grad.title, grad.artist),
                    albumArtUrl = roomSt?.albumArtUrl,
                    freshCategory = DopamineVaultEngine.FreshCategory.COMEBACK,
                    freshReason = roomSt?.let { "${it.listeningSinceTransitionCount} listens since recovery" } ?: "Recovered & ready",
                    readinessScore = readiness.readinessScore,
                    statusLabel = statusLbl,
                    enteredAtMs = roomSt?.enteredCurrentStateAtMs ?: grad.graduatedAtMs,
                    progressFraction = (freshScore / 100f).coerceIn(0f, 1f),
                    totalListeningMs = roomSt?.totalListeningMs ?: 0L,
                    recentListeningCount = roomSt?.recentListeningCount ?: resolvedPlays,
                    sessionsSinceTransition = roomSt?.listeningSinceTransitionCount ?: 0,
                    evidenceQuality = roomSt?.lastEvidenceQuality ?: DopamineVaultEngine.EvidenceQuality.OBSERVED_SESSION.name,
                    explanation = roomSt?.explanationSummary ?: grad.entryReason
                )
            )
        }

        // 3. Recent Played Rotation (Room authoritative state when available)
        for (t in recentTracks) {
            val title = t.title?.trim()?.takeIf { it.isNotEmpty() } ?: continue
            val artist = t.artist?.trim()?.takeIf { it.isNotEmpty() } ?: "Unknown Artist"
            if (!claimTrackSlot(title, artist)) continue
            val key = com.tunemind.app.domain.memory.ListeningPlayDeduplicator.canonicalTrackKey(title, artist)
            val safeId = t.entryId.takeIf { it.isNotBlank() && seenIds.add(it) }
                ?: "track_${key.hashCode()}_${list.size}".also { seenIds.add(it) }
            val uri = com.tunemind.app.domain.model.TrackIdentityResolver.normalizeSpotifyUri(t.providerTrackId)
            val canonicalId = t.canonicalTrackId()
            val normKey = DopamineVaultEngine.normalizeTrackKey(title, artist)
            val roomSt = findRoomState(title, artist, canonicalId)
            val plays = resolvePlayCount(title, artist, uri).coerceAtLeast(0)
            val vaultStatus = resolveTrackVaultStatus(title, artist, uri, canonicalId)
            val isResting = roomSt?.currentState == DopamineVaultEngine.VaultSongState.RESTING.name || vaultStatus.isInVault
            if (!isResting && isFreshExcluded(title, artist, canonicalId)) continue

            val lastPlayedMs = t.lastObservedAppearanceAtMs ?: 0L
            val restoredAt = maxOf(restoredAtMap[canonicalId] ?: 0L, restoredAtMap[normKey] ?: 0L)
            val recentComeback = restoredAt > 0L && (nowMs - restoredAt) <= sevenDaysMs
            val freshScore = roomSt?.freshnessScore ?: vaultStatus.freshnessPercent
            val recProgress = roomSt?.recoveryProgress ?: ((vaultStatus.recoveryPercent / 100f).coerceIn(0f, 1f))
            val statusLbl = roomSt?.statusLabel ?: DopamineVaultEngine.computeStatusLabel(
                if (isResting) DopamineVaultEngine.VaultSongState.RESTING else DopamineVaultEngine.VaultSongState.FRESH,
                freshScore,
                recProgress
            )
            val readiness = DopamineVaultEngine.computeFreshReadiness(
                freshnessScore = freshScore,
                playCount = plays,
                lastPlayedAtMs = lastPlayedMs,
                wasRecentlyRecovered = !isResting && recentComeback,
                nowMs = nowMs
            )
            val sinceCnt = roomSt?.listeningSinceTransitionCount ?: plays

            list.add(
                DopamineSongItem(
                    id = safeId,
                    title = title,
                    artist = artist,
                    freshnessPercent = freshScore,
                    playCount = plays,
                    spotifyUri = uri,
                    sourcePackage = t.sourcePackage?.ifBlank { "unknown_player" } ?: "unknown_player",
                    isCoolingDown = isResting,
                    isFromVault = vaultStatus.isInVault || roomSt?.currentState == DopamineVaultEngine.VaultSongState.RESTING.name,
                    trackId = canonicalId,
                    canonicalTrackKey = normKey,
                    albumArtUrl = roomSt?.albumArtUrl,
                    vaultId = vaultStatus.vaultId,
                    cooldownRemainingLabel = if (isResting) statusLbl else null,
                    recoveryPercent = if (isResting) (recProgress * 100f).toInt().coerceIn(0, 100) else null,
                    entryReason = if (isResting) "${roomSt?.recentListeningCount ?: plays} recent sessions" else null,
                    freshCategory = readiness.category,
                    freshReason = if (recentComeback) "$sinceCnt listens since recovery" else readiness.freshReason,
                    readinessScore = if (isResting) freshScore else readiness.readinessScore,
                    statusLabel = statusLbl,
                    enteredAtMs = roomSt?.enteredCurrentStateAtMs ?: restoredAt.takeIf { it > 0L } ?: lastPlayedMs,
                    progressFraction = if (isResting) recProgress else (freshScore / 100f).coerceIn(0f, 1f),
                    totalListeningMs = roomSt?.totalListeningMs ?: 0L,
                    recentListeningCount = roomSt?.recentListeningCount ?: plays,
                    sessionsSinceTransition = sinceCnt,
                    evidenceQuality = roomSt?.lastEvidenceQuality ?: DopamineVaultEngine.EvidenceQuality.OBSERVED_SESSION.name,
                    explanation = roomSt?.explanationSummary ?: DopamineVaultEngine.buildPlainExplanation(
                        if (isResting) DopamineVaultEngine.VaultSongState.RESTING else DopamineVaultEngine.VaultSongState.FRESH,
                        statusLbl,
                        plays,
                        sinceCnt,
                        freshScore,
                        recProgress,
                        DopamineVaultEngine.EvidenceQuality.OBSERVED_SESSION
                    )
                )
            )
        }

        // 4. Saved For You Discoveries (bookmarked by user & ready to spin)
        for (rec in savedRecommendations.filter { !it.isDismissed }) {
            val title = rec.title.trim().takeIf { it.isNotEmpty() } ?: continue
            val artist = rec.artist.trim().ifBlank { "Discovery" }
            if (!claimTrackSlot(title, artist)) continue
            val cleanUri = com.tunemind.app.domain.model.TrackIdentityResolver.normalizeSpotifyUri(rec.spotifyUri)
            val canonicalId = rec.resolvedCanonicalTrackId()
            val roomSt = findRoomState(title, artist, canonicalId)
            val vaultStatus = resolveTrackVaultStatus(title, artist, cleanUri, canonicalId)
            if (vaultStatus.isInVault || roomSt?.currentState == DopamineVaultEngine.VaultSongState.RESTING.name || isFreshExcluded(title, artist, canonicalId)) continue
            val plays = resolvePlayCount(title, artist, cleanUri).coerceAtLeast(0)
            val freshScore = roomSt?.freshnessScore ?: if (plays == 0) 99 else vaultStatus.freshnessPercent
            val readiness = DopamineVaultEngine.computeFreshReadiness(
                freshnessScore = freshScore,
                playCount = plays,
                isLikedOrSaved = true,
                sourceLabel = "Saved Pick",
                nowMs = nowMs
            )
            val statusLbl = roomSt?.statusLabel ?: readiness.statusLabel
            val safeId = "saved_${rec.id}".let { if (seenIds.add(it)) it else "saved_${list.size}" }
            list.add(
                DopamineSongItem(
                    id = safeId,
                    title = title,
                    artist = artist,
                    freshnessPercent = freshScore,
                    playCount = plays,
                    spotifyUri = cleanUri,
                    sourcePackage = "unknown_player",
                    isCoolingDown = false,
                    trackId = canonicalId,
                    canonicalTrackKey = DopamineVaultEngine.normalizeTrackKey(title, artist),
                    freshCategory = readiness.category,
                    freshReason = readiness.freshReason,
                    readinessScore = readiness.readinessScore,
                    statusLabel = statusLbl,
                    enteredAtMs = roomSt?.enteredCurrentStateAtMs ?: rec.recommendedAtMs,
                    progressFraction = (freshScore / 100f).coerceIn(0f, 1f),
                    explanation = roomSt?.explanationSummary ?: "Saved from your discoveries and fresh in your library."
                )
            )
        }

        // 5. Liked & Cross-App Library Songs
        for (lib in crossAppLibraryTracks.take(100)) {
            val title = lib.title.trim().takeIf { it.isNotEmpty() } ?: continue
            val artist = lib.artist.trim().ifBlank { "Music" }
            if (!claimTrackSlot(title, artist)) continue
            val canonicalId = lib.trackId.ifBlank {
                com.tunemind.app.domain.model.TrackIdentityResolver.buildDeterministicTrackId(title, artist)
            }
            val roomSt = findRoomState(title, artist, canonicalId)
            val vaultStatus = resolveTrackVaultStatus(title, artist, null, canonicalId)
            if (vaultStatus.isInVault || roomSt?.currentState == DopamineVaultEngine.VaultSongState.RESTING.name || isFreshExcluded(title, artist, canonicalId)) continue
            val plays = resolvePlayCount(title, artist, null).coerceAtLeast(0)
            val freshScore = roomSt?.freshnessScore ?: if (plays == 0) 99 else vaultStatus.freshnessPercent
            val appName = CrossAppPlayRecorder.resolveFriendlyPlayerName(lib.primarySourcePackage)
            val readiness = DopamineVaultEngine.computeFreshReadiness(
                freshnessScore = freshScore,
                playCount = plays,
                isLikedOrSaved = lib.isLiked,
                sourceLabel = if (lib.isLiked) "Liked in $appName" else "$appName Library",
                nowMs = nowMs
            )
            val statusLbl = roomSt?.statusLabel ?: readiness.statusLabel
            val safeId = "lib_${canonicalId}".let { if (seenIds.add(it)) it else "lib_${list.size}" }
            list.add(
                DopamineSongItem(
                    id = safeId,
                    title = title,
                    artist = artist,
                    freshnessPercent = freshScore,
                    playCount = plays,
                    spotifyUri = null,
                    sourcePackage = lib.primarySourcePackage.ifBlank { "unknown_player" },
                    isCoolingDown = false,
                    trackId = canonicalId,
                    canonicalTrackKey = lib.canonicalTrackKey.ifBlank { DopamineVaultEngine.normalizeTrackKey(title, artist) },
                    albumArtUrl = lib.albumArtUrl ?: roomSt?.albumArtUrl,
                    freshCategory = readiness.category,
                    freshReason = readiness.freshReason,
                    readinessScore = readiness.readinessScore,
                    statusLabel = statusLbl,
                    enteredAtMs = roomSt?.enteredCurrentStateAtMs ?: lib.lastPlayedAtMs,
                    progressFraction = (freshScore / 100f).coerceIn(0f, 1f),
                    totalListeningMs = roomSt?.totalListeningMs ?: lib.totalListenedMs,
                    recentListeningCount = roomSt?.recentListeningCount ?: plays,
                    sessionsSinceTransition = roomSt?.listeningSinceTransitionCount ?: 0,
                    explanation = roomSt?.explanationSummary ?: DopamineVaultEngine.buildPlainExplanation(
                        DopamineVaultEngine.VaultSongState.FRESH, statusLbl, plays, 0, freshScore, 1f, DopamineVaultEngine.EvidenceQuality.OBSERVED_SESSION
                    )
                )
            )
        }

        // 6. TuneMind Playlist Tracks
        var playlistGemsAdded = 0
        for (pl in tuneMindPlaylists.take(8)) {
            if (playlistGemsAdded >= 60) break
            for (tr in pl.tracks) {
                if (playlistGemsAdded >= 60) break
                val title = tr.title.trim().takeIf { it.isNotEmpty() } ?: continue
                val artist = tr.artist.trim().ifBlank { "Playlist" }
                if (!claimTrackSlot(title, artist)) continue
                val canonicalId = tr.trackId.ifBlank {
                    com.tunemind.app.domain.model.TrackIdentityResolver.buildDeterministicTrackId(title, artist)
                }
                val roomSt = findRoomState(title, artist, canonicalId)
                val vaultStatus = resolveTrackVaultStatus(title, artist, null, canonicalId)
                if (vaultStatus.isInVault || roomSt?.currentState == DopamineVaultEngine.VaultSongState.RESTING.name) continue
                val plays = resolvePlayCount(title, artist, null).coerceAtLeast(0)
                val freshScore = roomSt?.freshnessScore ?: if (plays == 0) 98 else vaultStatus.freshnessPercent
                val readiness = DopamineVaultEngine.computeFreshReadiness(
                    freshnessScore = freshScore,
                    playCount = plays,
                    isLikedOrSaved = true,
                    sourceLabel = pl.playlist.name.take(18).ifBlank { "Playlist" },
                    nowMs = nowMs
                )
                val statusLbl = roomSt?.statusLabel ?: readiness.statusLabel
                val safeId = "pl_${canonicalId}".let { if (seenIds.add(it)) it else "pl_${list.size}" }
                list.add(
                    DopamineSongItem(
                        id = safeId,
                        title = title,
                        artist = artist,
                        freshnessPercent = freshScore,
                        playCount = plays,
                        spotifyUri = null,
                        sourcePackage = tr.sourcePlayer.ifBlank { "unknown_player" },
                        isCoolingDown = false,
                        trackId = canonicalId,
                        canonicalTrackKey = DopamineVaultEngine.normalizeTrackKey(title, artist),
                        freshCategory = readiness.category,
                        freshReason = readiness.freshReason,
                        readinessScore = readiness.readinessScore,
                        statusLabel = statusLbl,
                        enteredAtMs = roomSt?.enteredCurrentStateAtMs ?: 0L,
                        progressFraction = (freshScore / 100f).coerceIn(0f, 1f),
                        explanation = roomSt?.explanationSummary ?: "From your library playlist with high freshness."
                    )
                )
                playlistGemsAdded++
            }
        }

            list
        }
    }

    val peakFreshSongs = remember(allSongs) {
        allSongs
            .filter { !it.isCoolingDown }
            .sortedWith(
                compareByDescending<DopamineSongItem> {
                    when {
                        it.isManualFresh -> 2
                        it.freshCategory == DopamineVaultEngine.FreshCategory.COMEBACK -> 1
                        else -> 0
                    }
                }
                    .thenByDescending { it.readinessScore }
                    .thenBy { it.playCount }
            )
    }

    val filteredFreshSongs = remember(peakFreshSongs, freshFilter) {
        when (freshFilter) {
            1 -> peakFreshSongs.filter { it.freshCategory == DopamineVaultEngine.FreshCategory.COMEBACK || it.statusLabel == "Ready to rediscover" }
            2 -> peakFreshSongs.filter { it.freshCategory == DopamineVaultEngine.FreshCategory.UNPLAYED_GEM || it.playCount == 0 }
            3 -> peakFreshSongs.filter { it.playCount > 0 }
            else -> peakFreshSongs
        }
    }

    val freshComebackCount = remember(peakFreshSongs) {
        peakFreshSongs.count { it.freshCategory == DopamineVaultEngine.FreshCategory.COMEBACK }
    }
    val freshGemCount = remember(peakFreshSongs) {
        peakFreshSongs.count { it.freshCategory == DopamineVaultEngine.FreshCategory.UNPLAYED_GEM || it.playCount == 0 }
    }

    val coolingDownSongs = remember(allSongs) {
        allSongs.filter { it.isCoolingDown }.sortedByDescending { it.progressFraction }
    }

    val displayedSongs = if (selectedTab == 0) filteredFreshSongs else coolingDownSongs
    val activeTabAccent = when (selectedTab) {
        1 -> Color(0xFFFFB000)
        2 -> Color(0xFF38BDF8)
        else -> theme.primaryAccent
    }
    val shortDateFmt = remember { SimpleDateFormat("MMM d", Locale.getDefault()) }

    StudioAmbientBackground(accentOverride = activeTabAccent) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(horizontal = 20.dp)
        ) {
            Spacer(modifier = Modifier.height(14.dp))

            val hasFreshDrop = remember(forYouPicks) {
                forYouPicks.any { !it.isDismissed && !it.wasPlayed }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (selectedTab == 2) {
                        AiNeuralCoreEmblem(
                            accentPrimary = theme.primaryAccent,
                            accentSecondary = theme.secondaryAccent,
                            isThinking = isDiscovering,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                    Text(
                        text = when (selectedTab) {
                            1 -> "Resting"
                            2 -> "For You"
                            else -> "Fresh"
                        },
                        color = Color(0xFFF8FAFC),
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.4).sp
                    )
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = if (selectedTab == 2) {
                            "Taste Match ${learningState.intelligenceScorePercent}%"
                        } else {
                            "${peakFreshSongs.size} fresh · ${coolingDownSongs.size} resting"
                        },
                        color = if (selectedTab == 2) theme.primaryAccent else Color.White.copy(alpha = 0.56f),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    IconButton(
                        onClick = onOpenGuide,
                        modifier = Modifier.size(30.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.HelpOutline,
                            contentDescription = "Fresh & Vault Guide",
                            tint = Color.White.copy(alpha = 0.70f),
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Spring-sliding capsule tabs (Fresh | Resting | For You) — permanently anchored at top
            MagicalSegmentedTabs(
                tabs = listOf(
                    MagicalTabItem("Fresh (${peakFreshSongs.size})", theme.primaryAccent),
                    MagicalTabItem("Resting (${coolingDownSongs.size})", Color(0xFFFFB000)),
                    MagicalTabItem(
                        label = "For You",
                        accent = Color(0xFF38BDF8),
                        isAiHighlighted = true,
                        hasFreshDrop = hasFreshDrop
                    )
                ),
                selectedIndex = selectedTab,
                onSelectTab = { selectedTab = it }
            )

            Spacer(modifier = Modifier.height(12.dp))

            // Smooth crossfading list viewport
            AnimatedContent(
                targetState = selectedTab,
                transitionSpec = {
                    fadeIn(tween(220)) togetherWith fadeOut(tween(160))
                },
                modifier = Modifier.weight(1f),
                label = "fresh_tab_content"
            ) { currentTab ->
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(top = 2.dp, bottom = 124.dp)
                ) {
                    if (currentTab != 2) {
                        item(key = "library_context_header") {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = if (currentTab == 1) {
                                                if (coolingDownSongs.isEmpty()) "Everything has room to breathe" else "${coolingDownSongs.size} songs taking a break"
                                            } else {
                                                if (peakFreshSongs.isEmpty()) "Your Fresh library" else "${peakFreshSongs.size} songs ready to spin"
                                            },
                                            color = Color(0xFFFAFAFA),
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Spacer(modifier = Modifier.height(2.dp))
                                        Text(
                                            text = if (currentTab == 1) {
                                                "Heavily played tracks rest here while recent exposure fades naturally toward rediscovery."
                                            } else {
                                                "Songs with high remaining freshness or completed recovery, adapting to your listening pace."
                                            },
                                            color = Color.White.copy(alpha = 0.62f),
                                            fontSize = 12.5.sp,
                                            lineHeight = 17.sp
                                        )
                                    }

                                    Box(
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(100.dp))
                                            .background(activeTabAccent.copy(alpha = 0.16f))
                                            .border(
                                                width = 1.dp,
                                                color = activeTabAccent.copy(alpha = 0.48f),
                                                shape = RoundedCornerShape(100.dp)
                                            )
                                            .clickable { showManualPickerSheet = true }
                                            .padding(horizontal = 12.dp, vertical = 7.dp)
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Add,
                                                contentDescription = if (currentTab == 1) "Add to Resting" else "Add to Fresh",
                                                tint = activeTabAccent,
                                                modifier = Modifier.size(14.dp)
                                            )
                                            Text(
                                                text = if (currentTab == 1) "Rest" else "Fresh",
                                                color = Color(0xFFFAFAFA),
                                                fontSize = 11.5.sp,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                    }
                                }
                                com.tunemind.app.ui.components.StudioHairlineDivider()
                                if (currentTab == 0 && peakFreshSongs.isNotEmpty()) {
                                    val filterLabels = listOf(
                                        "All (${peakFreshSongs.size})",
                                        "Rediscover ($freshComebackCount)",
                                        "Untouched ($freshGemCount)",
                                        "Active (${peakFreshSongs.count { it.playCount > 0 }})"
                                    )
                                    Spacer(modifier = Modifier.height(10.dp))
                                    LazyRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        itemsIndexed(filterLabels) { idx, label ->
                                            val isSelected = freshFilter == idx
                                            Box(
                                                modifier = Modifier
                                                    .clip(RoundedCornerShape(100.dp))
                                                    .background(
                                                        if (isSelected) theme.primaryAccent.copy(alpha = 0.22f)
                                                        else Color.White.copy(alpha = 0.05f)
                                                    )
                                                    .border(
                                                        width = 1.dp,
                                                        color = if (isSelected) theme.primaryAccent.copy(alpha = 0.72f)
                                                        else Color.White.copy(alpha = 0.09f),
                                                        shape = RoundedCornerShape(100.dp)
                                                    )
                                                    .clickable { freshFilter = idx }
                                                    .padding(horizontal = 12.dp, vertical = 6.dp)
                                            ) {
                                                Text(
                                                    text = label,
                                                    color = if (isSelected) Color(0xFFF8FAFC) else Color.White.copy(alpha = 0.68f),
                                                    fontSize = 11.5.sp,
                                                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                                                )
                                            }
                                        }
                                    }
                                }
                                Spacer(modifier = Modifier.height(10.dp))
                            }
                        }
                    }

                    if (currentTab == 2) {
                        val todayKey = com.tunemind.app.domain.ai.NoonDropSchedule.getNoonCycleKey()
                        val rawActiveRecs = forYouPicks.filter {
                            !it.isDismissed && it.dropDateKey == todayKey
                        }
                        val activeRecs = com.tunemind.app.domain.retention.DiscoveryPreferenceStore.rerankRecommendations(
                            items = rawActiveRecs,
                            mode = activeDiscoveryMode,
                            feedbackHistory = discoveryFeedbackHistory
                        )
                        val allWildcardsInCycle = forYouPicks.filter {
                            (it.isWildcard || it.subTier.equals("GLOBAL_WILDCARD", ignoreCase = true)) &&
                                it.dropDateKey == todayKey
                        }
                        forYouDiscoveryItems(
                            activeRecs = activeRecs,
                            learningState = learningState,
                            isDiscovering = isDiscovering,
                            isForYouAiEnabled = isForYouAiEnabled,
                            onToggleForYouAi = onToggleForYouAi,
                            totalWildcardsInCycle = allWildcardsInCycle.size,
                            lockedWildcardsCount = allWildcardsInCycle.count { it.isSaved && !it.isDismissed },
                            resolvePlayCount = resolvePlayCount,
                            isTrackCurrentlyPlaying = isTrackCurrentlyPlaying,
                            onRefreshForYou = onRefreshForYou,
                            onPlayTrack = onPlayForYouTrack,
                            onPreviewTrack = onPreviewForYouTrack,
                            onSaveTrack = onSaveForYou,
                            onDismissTrack = onDismissForYou,
                            onInspectTrack = { rec ->
                                activeForYouInspectRec = rec
                            },
                            onExportPlaylist = onExportForYouPlaylist,
                            hasProAccess = hasProAccess,
                            onOpenProUpgrade = onOpenProUpgrade
                        )
                    } else if (displayedSongs.isEmpty()) {
                        item(key = "vault_empty") {
                            SoftGlassCard(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 8.dp)
                            ) {
                                Text(
                                    text = if (currentTab == 0) {
                                        "Play a song in Spotify or your music player to build your Fresh list."
                                    } else {
                                        "Nothing resting right now. Everything in your rotation sounds fresh."
                                    },
                                    color = Color.White.copy(alpha = 0.68f),
                                    fontSize = 14.sp,
                                    textAlign = TextAlign.Center,
                                    lineHeight = 20.sp,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    } else {
                        itemsIndexed(
                            items = displayedSongs,
                            key = { _, song -> "fresh_${currentTab}_${song.id}" },
                            contentType = { _, _ -> "track_row" }
                        ) { _, song ->
                            val isCurrentlyPlaying = isTrackCurrentlyPlaying(song.title, song.artist, song.spotifyUri)
                            val accurateCount = resolvePlayCount(song.title, song.artist, song.spotifyUri)
                            val enteredLabel = remember(song.enteredAtMs, song.isCoolingDown) {
                                if (song.enteredAtMs > 0L) {
                                    val d = shortDateFmt.format(Date(song.enteredAtMs))
                                    if (song.isCoolingDown) "Rested $d" else "Fresh since $d"
                                } else null
                            }
                            val subInfo = if (currentTab == 1) {
                                song.entryReason
                            } else {
                                song.freshReason
                            }
                            val progressTxt = if (currentTab == 1) {
                                val pct = (song.progressFraction.coerceIn(0f, 1f) * 100f).toInt()
                                "${song.statusLabel} · $pct%"
                            } else {
                                "${song.statusLabel} · ${song.freshnessPercent}%"
                            }

                            TuneMindTrackCard(
                                title = song.title,
                                artist = song.artist,
                                subtitle = subInfo,
                                playCount = accurateCount,
                                showUnplayedLabel = true,
                                isCurrentlyPlaying = isCurrentlyPlaying,
                                appLabel = CrossAppPlayRecorder.resolveFriendlyPlayerName(song.sourcePackage),
                                freshnessPercent = song.freshnessPercent,
                                isCoolingDown = song.isCoolingDown,
                                cooldownRemainingLabel = song.statusLabel,
                                recoveryPercent = song.recoveryPercent,
                                progressFraction = song.progressFraction,
                                progressLabel = progressTxt,
                                enteredDateLabel = enteredLabel,
                                accentColor = theme.primaryAccent,
                                secondaryAccent = theme.secondaryAccent,
                                spotifyUri = song.spotifyUri,
                                albumArtUrl = song.albumArtUrl,
                                trackId = song.trackId,
                                onPlayClick = {
                                    onPlayTrack(song.title, song.artist, song.spotifyUri, song.sourcePackage)
                                },
                                onCardClick = {
                                    activeSyncSong = song.copy(playCount = accurateCount)
                                },
                                onMoreClick = {
                                    activeSyncSong = song.copy(playCount = accurateCount)
                                }
                            )
                        }
                    }
                }
            }
        }
    }

    activeSyncSong?.let { selectedSong ->
        val matchingRoomState = vaultSongStates.firstOrNull {
            it.recordingId == selectedSong.trackId ||
                it.canonicalTrackKey == selectedSong.canonicalTrackKey.ifBlank {
                    DopamineVaultEngine.normalizeTrackKey(selectedSong.title, selectedSong.artist)
                }
        }
        val statusHint = TrackVaultUiStatus(
            freshnessPercent = selectedSong.freshnessPercent,
            recoveryPercent = selectedSong.recoveryPercent ?: 0,
            isCoolingDown = selectedSong.isCoolingDown,
            isInVault = selectedSong.isFromVault || selectedSong.isCoolingDown,
            isInFresh = !selectedSong.isCoolingDown,
            cooldownRemainingLabel = selectedSong.statusLabel,
            entryReason = (matchingRoomState?.explanationSummary ?: selectedSong.explanation).takeIf { it.isNotBlank() }
        )
        UniversalSongMemoryProfileSheet(
            target = SongMemorySheetTarget(
                title = selectedSong.title,
                artist = selectedSong.artist,
                recordingId = com.tunemind.app.domain.model.TrackIdentityResolver.resolveCanonicalRecordingId(
                    trackId = selectedSong.trackId,
                    spotifyUri = selectedSong.spotifyUri,
                    title = selectedSong.title,
                    artist = selectedSong.artist
                ),
                trackId = selectedSong.trackId,
                spotifyUri = selectedSong.spotifyUri,
                sourcePackage = selectedSong.sourcePackage,
                albumArtUrl = selectedSong.albumArtUrl,
                playCountHint = selectedSong.playCount,
                vaultStatusHint = statusHint
            ),
            onDismiss = { activeSyncSong = null },
            onPlayNow = {
                onPlayTrack(selectedSong.title, selectedSong.artist, selectedSong.spotifyUri, selectedSong.sourcePackage)
            },
            onMoveToResting = if (!selectedSong.isCoolingDown) {
                {
                    onQuarantineTrack(selectedSong.title, selectedSong.artist)
                    selectedTab = 1
                }
            } else null,
            onMoveToFresh = if (selectedSong.isCoolingDown || selectedSong.isFromVault || selectedSong.vaultId != null) {
                { onRestoreVaultTrack(selectedSong.vaultId ?: selectedSong.trackId) }
            } else null,
            onResetVault = if (selectedSong.isFromVault || selectedSong.vaultId != null) {
                { onRestoreVaultTrack(selectedSong.vaultId ?: selectedSong.trackId) }
            } else null,
            onAskAgent = {
                onAskAgentAboutTrack(
                    selectedSong.title,
                    selectedSong.artist,
                    selectedSong.freshnessPercent,
                    selectedSong.spotifyUri
                )
            }
        )
    }

    activeForYouInspectRec?.let { rec ->
        val cleanUri = com.tunemind.app.domain.model.TrackIdentityResolver.normalizeSpotifyUri(rec.spotifyUri)
        val plays = resolvePlayCount(rec.title, rec.artist, cleanUri).coerceAtLeast(0)
        val canonicalRecId = com.tunemind.app.domain.model.TrackIdentityResolver.resolveCanonicalRecordingId(
            trackId = rec.resolvedCanonicalTrackId(),
            spotifyUri = cleanUri,
            title = rec.title,
            artist = rec.artist
        )
        UniversalSongMemoryProfileSheet(
            target = SongMemorySheetTarget(
                title = rec.title,
                artist = rec.artist,
                recordingId = canonicalRecId,
                trackId = rec.resolvedCanonicalTrackId(),
                spotifyUri = cleanUri,
                playCountHint = plays,
                recommendationHint = SongRecommendationContext(
                    genre = rec.genreTag.ifBlank { "For You" },
                    matchScorePercent = rec.matchScorePercent,
                    reason = rec.reason,
                    outcomeStatus = if (rec.isSaved) "SAVED" else if (rec.wasPlayed) "PLAYED" else "PENDING",
                    dropDate = rec.dropDateKey
                ),
                isRecommendationSaved = rec.isSaved
            ),
            onDismiss = { activeForYouInspectRec = null },
            onPlayNow = { onPlayForYouTrack(rec) },
            onMoveToResting = { onQuarantineTrack(rec.title, rec.artist) },
            onAskAgent = {
                onAskAgentAboutTrack(rec.title, rec.artist, rec.matchScorePercent, cleanUri)
            },
            onToggleSaveRecommendation = {
                onSaveForYou(rec, !rec.isSaved)
                activeForYouInspectRec = rec.copy(isSaved = !rec.isSaved)
            },
            onDismissRecommendation = {
                onDismissForYou(rec)
                activeForYouInspectRec = null
            }
        )
    }

    if (showManualPickerSheet) {
        ManualVaultFreshPickerSheet(
            isRestingMode = selectedTab == 1,
            recentTracks = recentTracks,
            crossAppLibraryTracks = crossAppLibraryTracks,
            tuneMindPlaylists = tuneMindPlaylists,
            resolvePlayCount = resolvePlayCount,
            resolveTrackVaultStatus = resolveTrackVaultStatus,
            onAddToFresh = { title, artist, pkg, uri, tid, art ->
                onAddToFresh(title, artist, pkg, uri, tid, art)
            },
            onRemoveFromFresh = { title, artist, uri, tid ->
                onRemoveFromFresh(title, artist, uri, tid)
            },
            onQuarantineTrack = { title, artist ->
                onQuarantineTrack(title, artist)
            },
            onRestoreVaultTrack = { vaultId ->
                onRestoreVaultTrack(vaultId)
            },
            onDismiss = { showManualPickerSheet = false }
        )
    }
}

private data class ManualPickerCandidate(
    val title: String,
    val artist: String,
    val sourcePackage: String,
    val spotifyUri: String?,
    val trackId: String,
    val albumArtUrl: String?
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ManualVaultFreshPickerSheet(
    isRestingMode: Boolean,
    recentTracks: List<TrackMemoryEntry>,
    crossAppLibraryTracks: List<CrossAppTrackEntity>,
    tuneMindPlaylists: List<TuneMindPlaylistWithTracks>,
    resolvePlayCount: (title: String?, artist: String?, uri: String?) -> Int,
    resolveTrackVaultStatus: (title: String?, artist: String?, uri: String?, trackId: String?) -> TrackVaultUiStatus,
    onAddToFresh: (String, String, String?, String?, String?, String?) -> Unit,
    onRemoveFromFresh: (String, String, String?, String?) -> Unit,
    onQuarantineTrack: (String, String) -> Unit,
    onRestoreVaultTrack: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val theme = LocalAdaptiveTheme.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var query by remember { mutableStateOf("") }
    val accent = if (isRestingMode) Color(0xFFFFB000) else theme.primaryAccent

    val candidates by produceState<List<ManualPickerCandidate>>(
        initialValue = emptyList(),
        recentTracks,
        crossAppLibraryTracks,
        tuneMindPlaylists
    ) {
        value = withContext(Dispatchers.Default) {
            val seen = mutableListOf<Pair<String, String>>()
            val items = mutableListOf<ManualPickerCandidate>()
            fun claimPickerTrack(t: String, a: String): Boolean {
                val dup = seen.any { (prevT, prevA) ->
                    com.tunemind.app.domain.memory.ListeningPlayDeduplicator.isSameTrack(prevT, prevA, null, t, a, null)
                }
                if (dup) return false
                seen.add(t to a)
                return true
            }
        for (t in recentTracks) {
            val title = t.title?.trim()?.takeIf { it.isNotEmpty() } ?: continue
            val artist = t.artist?.trim()?.ifBlank { "Music" } ?: "Music"
            if (claimPickerTrack(title, artist)) {
                items.add(
                    ManualPickerCandidate(
                        title = title,
                        artist = artist,
                        sourcePackage = t.sourcePackage?.ifBlank { "unknown_player" } ?: "unknown_player",
                        spotifyUri = null,
                        trackId = t.canonicalTrackId(),
                        albumArtUrl = null
                    )
                )
            }
        }
        for (lib in crossAppLibraryTracks.take(100)) {
            val title = lib.title.trim().takeIf { it.isNotEmpty() } ?: continue
            val artist = lib.artist.trim().ifBlank { "Library" }
            if (claimPickerTrack(title, artist)) {
                val tid = lib.trackId.ifBlank {
                    com.tunemind.app.domain.model.TrackIdentityResolver.buildDeterministicTrackId(title, artist)
                }
                items.add(
                    ManualPickerCandidate(
                        title = title,
                        artist = artist,
                        sourcePackage = lib.primarySourcePackage.ifBlank { "unknown_player" },
                        spotifyUri = null,
                        trackId = tid,
                        albumArtUrl = lib.albumArtUrl
                    )
                )
            }
        }
        for (pl in tuneMindPlaylists.take(8)) {
            for (tr in pl.tracks.take(30)) {
                val title = tr.title.trim().takeIf { it.isNotEmpty() } ?: continue
                val artist = tr.artist.trim().ifBlank { "Playlist" }
                if (claimPickerTrack(title, artist)) {
                    val tid = tr.trackId.ifBlank {
                        com.tunemind.app.domain.model.TrackIdentityResolver.buildDeterministicTrackId(title, artist)
                    }
                    items.add(
                        ManualPickerCandidate(
                            title = title,
                            artist = artist,
                            sourcePackage = tr.sourcePlayer.ifBlank { "unknown_player" },
                            spotifyUri = null,
                            trackId = tid,
                            albumArtUrl = null
                        )
                    )
                }
            }
        }
            items
        }
    }

    val filtered = remember(candidates, query) {
        val q = query.trim().lowercase()
        if (q.isEmpty()) candidates.take(60)
        else candidates.filter {
            it.title.lowercase().contains(q) || it.artist.lowercase().contains(q)
        }.take(60)
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color(0xFF0E1420),
        contentColor = Color(0xFFFAFAFA)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.76f)
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = if (isRestingMode) "Add Songs to Resting Vault" else "Add Songs to Fresh",
                        color = Color(0xFFFAFAFA),
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = if (isRestingMode) "Rest overplayed tracks to restore their spark" else "Pin songs from your library or recent plays into Fresh",
                        color = Color.White.copy(alpha = 0.6f),
                        fontSize = 12.sp
                    )
                }
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(Color.White.copy(alpha = 0.08f))
                        .clickable(onClick = onDismiss),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close",
                        tint = Color.White,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Search recent plays or cross-app library...", color = Color.White.copy(alpha = 0.42f), fontSize = 13.sp) },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(18.dp)
                    )
                },
                singleLine = true,
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = Color.White.copy(alpha = 0.05f),
                    unfocusedContainerColor = Color.White.copy(alpha = 0.04f),
                    focusedBorderColor = accent.copy(alpha = 0.65f),
                    unfocusedBorderColor = Color.White.copy(alpha = 0.1f),
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White
                ),
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(modifier = Modifier.height(12.dp))

            LazyColumn(
                modifier = Modifier.fillMaxSize()
            ) {
                items(filtered, key = { "${it.title}|${it.artist}|${it.trackId}" }) { item ->
                    val status = resolveTrackVaultStatus(item.title, item.artist, item.spotifyUri, item.trackId)
                    val plays = resolvePlayCount(item.title, item.artist, item.spotifyUri)
                    val activeInTarget = if (isRestingMode) status.isInVault || status.isCoolingDown else status.isInFresh && !status.isCoolingDown
                    val toggleTarget = {
                        if (isRestingMode) {
                            if (status.isInVault && status.vaultId != null) {
                                onRestoreVaultTrack(status.vaultId)
                            } else {
                                onQuarantineTrack(item.title, item.artist)
                            }
                        } else {
                            if (activeInTarget) {
                                onRemoveFromFresh(item.title, item.artist, item.spotifyUri, item.trackId)
                            } else {
                                onAddToFresh(item.title, item.artist, item.sourcePackage, item.spotifyUri, item.trackId, item.albumArtUrl)
                            }
                        }
                    }
                    TuneMindTrackCard(
                        title = item.title,
                        artist = item.artist,
                        playCount = plays,
                        showUnplayedLabel = true,
                        isCurrentlyPlaying = false,
                        freshnessPercent = status.freshnessPercent,
                        isCoolingDown = status.isCoolingDown,
                        cooldownRemainingLabel = status.cooldownRemainingLabel,
                        recoveryPercent = status.recoveryPercent.takeIf { status.isInVault },
                        accentColor = accent,
                        spotifyUri = item.spotifyUri,
                        albumArtUrl = item.albumArtUrl,
                        trackId = item.trackId,
                        trailingActions = {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(100.dp))
                                    .background(
                                        if (activeInTarget) Color(0xFF10B981).copy(alpha = 0.16f)
                                        else accent.copy(alpha = 0.18f)
                                    )
                                    .border(
                                        width = 1.dp,
                                        color = if (activeInTarget) Color(0xFF10B981).copy(alpha = 0.55f) else accent.copy(alpha = 0.55f),
                                        shape = RoundedCornerShape(100.dp)
                                    )
                                    .clickable { toggleTarget() }
                                    .padding(horizontal = 10.dp, vertical = 5.dp)
                            ) {
                                Text(
                                    text = if (isRestingMode) {
                                        if (activeInTarget) "In Vault · Remove" else "+ Rest"
                                    } else {
                                        if (activeInTarget) "In Fresh · Remove" else "+ Fresh"
                                    },
                                    color = if (activeInTarget) Color(0xFF34D399) else accent,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        },
                        onPlayClick = toggleTarget,
                        onCardClick = toggleTarget
                    )
                }
            }
        }
    }
}
