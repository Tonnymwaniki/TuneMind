package com.tunemind.app.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.graphicsLayer
import com.tunemind.app.ui.theme.TuneMindMotion
import com.tunemind.app.ui.theme.rememberReducedMotion

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AcUnit
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tunemind.app.domain.memory.SongMemoryProfileRepository
import com.tunemind.app.domain.memory.SongRecommendationContext
import com.tunemind.app.domain.memory.UniversalSongMemoryProfile
import com.tunemind.app.domain.model.IdentityStatus
import com.tunemind.app.domain.model.TrackIdentityResolver
import com.tunemind.app.ui.TrackVaultUiStatus
import com.tunemind.app.ui.TuneMindViewModel
import com.tunemind.app.ui.theme.LocalAdaptiveTheme
import java.text.DateFormat
import java.util.Date
import java.util.Locale

data class SongMemorySheetTarget(
    val title: String,
    val artist: String,
    val album: String? = null,
    val recordingId: String? = null,
    val trackId: String? = null,
    val spotifyUri: String? = null,
    val sourcePackage: String? = null,
    val albumArtUrl: String? = null,
    val playCountHint: Int = 0,
    val vaultStatusHint: TrackVaultUiStatus? = null,
    val recommendationHint: SongRecommendationContext? = null,
    val isRecommendationSaved: Boolean = false
)

/**
 * Unified Song Memory Profile bottom sheet attached to every Universal Song Card in TuneMind.
 *
 * Strictly zero-fabrication: shows real observed plays, real platform distinctions
 * (last played vs most often played), real chronological observations, real Dopamine Vault state,
 * and real MPE perception metrics (or explicit "Not analyzed yet" when unavailable).
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun UniversalSongMemoryProfileSheet(
    target: SongMemorySheetTarget,
    vm: TuneMindViewModel? = null,
    onDismiss: () -> Unit,
    onPlayNow: () -> Unit,
    onMoveToResting: (() -> Unit)? = null,
    onMoveToFresh: (() -> Unit)? = null,
    onResetVault: (() -> Unit)? = null,
    onAskAgent: ((UniversalSongMemoryProfile) -> Unit)? = null,
    onSyncAtmosphere: (() -> Unit)? = null,
    onToggleSaveRecommendation: (() -> Unit)? = null,
    onDismissRecommendation: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val theme = LocalAdaptiveTheme.current
    val reducedMotion = rememberReducedMotion()
    val entryAccent = remember(target.recordingId, target.title, target.artist) { Animatable(if (reducedMotion) 1f else 0f) }
    LaunchedEffect(target) { com.tunemind.app.ProductAnalytics.track(context, com.tunemind.app.ProductAnalytics.Event.song_card_opened) }
    LaunchedEffect(entryAccent, reducedMotion) {
        if (reducedMotion) entryAccent.snapTo(1f)
        else entryAccent.animateTo(1f, tween(TuneMindMotion.durationMediumMs))
    }

    var showListeningDetails by remember(target.recordingId, target.title) { mutableStateOf(false) }
    var showUniversalShare by remember(target.recordingId, target.title) { mutableStateOf(false) }
    if (showUniversalShare) {
        com.tunemind.app.ui.links.UniversalShareSongDialog(
            title = target.title,
            artist = target.artist,
            album = target.album.orEmpty(),
            knownSpotifyUri = target.spotifyUri,
            onDismiss = { showUniversalShare = false },
        )
    }
    if (showListeningDetails) {
        val key = target.recordingId.orEmpty().ifBlank { TrackIdentityResolver.buildNormalizedMatchKey(target.title, target.artist) }
        com.tunemind.app.ui.screens.ListeningStudio(
            initialTab = com.tunemind.app.ui.screens.ListeningStudioTab.ACTIVITY,
            onClose = { showListeningDetails = false },
            vm = vm,
            recording = key,
            recordingLabel = target.title
        )
    }

    var profile by remember(target.recordingId, target.title, target.artist, target.spotifyUri) {
        mutableStateOf<UniversalSongMemoryProfile?>(null)
    }
    var isLoading by remember(target.recordingId, target.title, target.artist, target.spotifyUri) {
        mutableStateOf(true)
    }

    LaunchedEffect(
        target.recordingId,
        target.title,
        target.artist,
        target.spotifyUri,
        target.playCountHint,
        target.vaultStatusHint?.isInVault,
        target.vaultStatusHint?.freshnessPercent
    ) {
        isLoading = true
        profile = SongMemoryProfileRepository.loadProfile(
            context = context,
            title = target.title,
            artist = target.artist,
            album = target.album,
            recordingIdHint = target.recordingId,
            trackIdHint = target.trackId,
            spotifyUriHint = target.spotifyUri,
            sourcePackageHint = target.sourcePackage,
            albumArtUrlHint = target.albumArtUrl,
            fallbackPlayCount = target.playCountHint,
            vaultStatusHint = target.vaultStatusHint ?: vm?.resolveTrackVaultStatus(
                target.title,
                target.artist,
                target.spotifyUri,
                target.trackId
            ),
            recommendationHint = target.recommendationHint
        )
        isLoading = false
    }

    val resolvedMedia = rememberResolvedTrackMedia(
        title = target.title,
        artist = target.artist,
        spotifyUri = TrackIdentityResolver.normalizeSpotifyUri(target.spotifyUri),
        fallbackAlbumArtUrl = target.albumArtUrl
    )

    com.tunemind.app.ui.components.StudioFeaturePage(title = "Song profile", onBack = onDismiss, scroll = false) {
        val loaded = profile
        val versionLabel = remember(target.title, loaded?.recordingVersion) {
            (loaded?.recordingVersion ?: TrackIdentityResolver.extractRecordingVersionInfo(target.title, target.album).version).badgeLabel
        }
        val effectiveVault = loaded?.vaultSummary
        val isResting = effectiveVault?.currentState == "RESTING"
        val isFresh = effectiveVault?.currentState == "FRESH"
        val statusColor = when {
            isResting -> Color(0xFFFFB000)
            isFresh -> Color(0xFF10B981)
            else -> theme.primaryAccent
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // ── 1. Canonical Song Header + Preserved Play Trigger ─────────────────────
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Box(Modifier.graphicsLayer {
                    val reveal = entryAccent.value
                    alpha = 0.78f + 0.22f * reveal
                    scaleX = 0.96f + 0.04f * reveal
                    scaleY = scaleX
                }) {
                    LayeredSongArtistBadge(
                        albumArtUrl = target.albumArtUrl ?: loaded?.albumArtUrl ?: resolvedMedia.albumArtUrl,
                        artistImageUrl = resolvedMedia.artistImageUrl,
                        title = target.title,
                        artist = target.artist,
                        accentColor = statusColor,
                        size = 60.dp
                    )
                }

                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = target.title,
                            color = Color(0xFFF8FAFC),
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (!versionLabel.isNullOrBlank()) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(statusColor.copy(alpha = 0.16f))
                                    .padding(horizontal = 6.dp, vertical = 2.dp)
                            ) {
                                Text(
                                    text = versionLabel,
                                    color = statusColor,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }

                    Text(
                        text = listOfNotNull(
                            target.artist.ifBlank { "Unknown Artist" },
                            (loaded?.album ?: target.album)?.takeIf { it.isNotBlank() }
                        ).joinToString(" · "),
                        color = Color.White.copy(alpha = 0.72f),
                        fontSize = 13.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    if (loaded != null) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Fingerprint,
                                contentDescription = null,
                                tint = theme.secondaryAccent,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = "${loaded.recordingId.take(22)}… · ${
                                    when (loaded.identityStatus) {
                                        IdentityStatus.VERIFIED -> "Verified"
                                        IdentityStatus.PROVISIONAL -> "Provisional"
                                        IdentityStatus.AMBIGUOUS -> "Needs metadata"
                                    }
                                }",
                                color = Color.White.copy(alpha = 0.56f),
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                if (vm != null) {
                    val librarySnapshot by vm.crossAppLibraryTracks.collectAsState()
                    val targetKey = remember(target.title, target.artist) {
                        com.tunemind.app.domain.model.TrackIdentityResolver.buildNormalizedMatchKey(
                            target.title,
                            target.artist
                        )
                    }
                    val isSavedInLib = remember(librarySnapshot, targetKey) {
                        librarySnapshot.any { it.isLiked && it.canonicalTrackKey == targetKey }
                    }
                    IconButton(
                        onClick = {
                            vm.saveTrackToCrossAppLiked(
                                title = target.title,
                                artist = target.artist,
                                sourcePkg = target.sourcePackage,
                                trackId = target.trackId,
                                album = target.album,
                                albumArtUrl = target.albumArtUrl
                            )
                        },
                        modifier = Modifier.size(40.dp)
                    ) {
                        Icon(
                            imageVector = if (isSavedInLib) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                            contentDescription = if (isSavedInLib) "Saved in Library" else "Save to TuneMind Library",
                            tint = if (isSavedInLib) Color(0xFFFB7185) else Color.White.copy(alpha = 0.72f),
                            modifier = Modifier.size(22.dp)
                        )
                    }
                }

                if (com.tunemind.app.domain.retention.RetentionFeatureFlags.isEnabled(
                        context,
                        com.tunemind.app.domain.retention.RetentionFeatureFlags.KEY_UNIVERSAL_LINKS
                    )
                ) {
                    IconButton(
                        onClick = { showUniversalShare = true },
                        modifier = Modifier.size(40.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Share,
                            contentDescription = "Share Universal Song Link",
                            tint = theme.primaryAccent,
                            modifier = Modifier.size(21.dp)
                        )
                    }
                }

                // Play button strictly triggers existing Play handler
                FilledIconButton(
                    onClick = onPlayNow,
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = theme.primaryAccent,
                        contentColor = Color(0xFF041016)
                    ),
                    modifier = Modifier.size(46.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = "Play ${target.title}",
                        modifier = Modifier.size(26.dp)
                    )
                }
            }

            if (isLoading && loaded == null) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .clip(RoundedCornerShape(999.dp)),
                    color = theme.primaryAccent,
                    trackColor = Color.White.copy(alpha = 0.1f)
                )
            }

            if (loaded != null) {
                // ── 2. Personal Listening Memory ───────────────────────────────────────
                SectionContainer(
                    title = "Personal Listening Memory",
                    icon = Icons.Rounded.History,
                    accent = theme.primaryAccent
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        MetricTile(
                            label = "Observed Plays",
                            value = loaded.observedPlayCount.toString(),
                            modifier = Modifier.weight(1f)
                        )
                        MetricTile(
                            label = "Listened Time",
                            value = formatProfileDuration(loaded.totalListenedMs),
                            modifier = Modifier.weight(1f)
                        )
                        MetricTile(
                            label = "Active Days",
                            value = if (loaded.observedDaysCount > 0) loaded.observedDaysCount.toString() else "—",
                            modifier = Modifier.weight(1f)
                        )
                    }

                    // Explicit distinction: Last played platform vs Most often played platform
                    val hasPlatformFacts = loaded.lastPlayedPlatform != null || loaded.mostOftenPlayedPlatform != null
                    if (hasPlatformFacts) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            MetricTile(
                                label = "Last Played App",
                                value = loaded.lastPlayedPlatform ?: "Not recorded",
                                modifier = Modifier.weight(1f)
                            )
                            MetricTile(
                                label = "Most Often Played",
                                value = loaded.mostOftenPlayedPlatform ?: "Not recorded",
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    if (loaded.firstObservedAtMs != null || loaded.lastPlayedAtMs != null) {
                        Spacer(modifier = Modifier.height(8.dp))
                        val fmt = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
                        Text(
                            text = buildString {
                                loaded.firstObservedAtMs?.let { append("First observed: ${fmt.format(Date(it))}") }
                                if (loaded.firstObservedAtMs != null && loaded.lastPlayedAtMs != null) append("\n")
                                loaded.lastPlayedAtMs?.let { append("Last played: ${fmt.format(Date(it))}") }
                            },
                            color = Color.White.copy(alpha = 0.65f),
                            fontSize = 11.5.sp,
                            lineHeight = 16.sp
                        )
                    }

                    if (loaded.perPlatformCounts.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = "Observed Breakdown by Platform",
                            color = Color.White.copy(alpha = 0.72f),
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        loaded.perPlatformCounts.forEach { plat ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 3.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = plat.displayName,
                                    color = Color(0xFFF8FAFC),
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = "${plat.playCount} ${if (plat.playCount == 1) "play" else "plays"} · ${formatProfileDuration(plat.listenedMs)}",
                                    color = Color.White.copy(alpha = 0.65f),
                                    fontSize = 12.sp
                                )
                            }
                        }
                    }

                    androidx.compose.material3.TextButton(onClick = { showListeningDetails = true }) {
                        Text("Explore song stats and history")
                    }

                    if (loaded.timeline.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(10.dp))
                        HorizontalDivider(color = Color.White.copy(alpha = 0.08f))
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Recent Observed Events",
                            color = Color.White.copy(alpha = 0.72f),
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        val shortFmt = DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
                        loaded.timeline.take(6).forEach { ev ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Box(
                                    modifier = Modifier
                                        .padding(top = 5.dp)
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (ev.kind == "VAULT_TRANSITION") Color(0xFFFFB000) else theme.primaryAccent
                                        )
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text(
                                            text = ev.title,
                                            color = Color(0xFFF8FAFC),
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = shortFmt.format(Date(ev.occurredAtMs)),
                                            color = Color.White.copy(alpha = 0.50f),
                                            fontSize = 10.5.sp
                                        )
                                    }
                                    if (ev.detail.isNotBlank()) {
                                        Text(
                                            text = ev.detail,
                                            color = Color.White.copy(alpha = 0.64f),
                                            fontSize = 11.sp
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // ── 3. Platform Relationships ──────────────────────────────────────────
                SectionContainer(
                    title = "Platform Relationships",
                    icon = Icons.Rounded.Link,
                    accent = theme.secondaryAccent
                ) {
                    if (loaded.platformLinks.isEmpty()) {
                        Text(
                            text = "No verified platform links recorded for this song yet.",
                            color = Color.White.copy(alpha = 0.60f),
                            fontSize = 12.sp
                        )
                    } else {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            loaded.platformLinks.forEach { link ->
                                val confPct = (link.matchingConfidence * 100).toInt().coerceIn(0, 100)
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = Color.White.copy(alpha = 0.06f),
                                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.12f))
                                ) {
                                    Column(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                                    ) {
                                        Text(
                                            text = link.displayName,
                                            color = Color(0xFFF8FAFC),
                                            fontSize = 12.5.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = "${link.matchingMethod.replace('_', ' ')} · $confPct%",
                                            color = Color.White.copy(alpha = 0.58f),
                                            fontSize = 10.5.sp
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // ── 4. Dopamine Vault Status & Controls ────────────────────────────────
                SectionContainer(
                    title = "Dopamine Vault Status",
                    icon = Icons.Rounded.AcUnit,
                    accent = statusColor
                ) {
                    val v = loaded.vaultSummary
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = when (v.currentState) {
                                "RESTING" -> "Resting (Recovering Exposure)"
                                "FRESH" -> "Fresh (Ready to Rediscover)"
                                "ACTIVE_ROTATION" -> "Active Rotation"
                                else -> "Not in Vault yet"
                            },
                            color = statusColor,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        v.freshnessScore?.let { fresh ->
                            Text(
                                text = "$fresh% fresh",
                                color = Color(0xFFF8FAFC),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    if (isResting && v.recoveryProgressPercent != null) {
                        Spacer(modifier = Modifier.height(8.dp))
                        LinearProgressIndicator(
                            progress = { (v.recoveryProgressPercent / 100f).coerceIn(0.02f, 1f) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(6.dp)
                                .clip(RoundedCornerShape(999.dp)),
                            color = statusColor,
                            trackColor = Color.White.copy(alpha = 0.1f)
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Recovery progress: ${v.recoveryProgressPercent}%${v.cooldownRemainingLabel?.let { " · $it" } ?: ""}",
                            color = Color.White.copy(alpha = 0.68f),
                            fontSize = 11.5.sp
                        )
                    }

                    v.reason?.let { r ->
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = r,
                            color = Color.White.copy(alpha = 0.72f),
                            fontSize = 12.sp,
                            lineHeight = 17.sp
                        )
                    }

                    if (onMoveToResting != null || onMoveToFresh != null || onResetVault != null) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (isResting && onMoveToFresh != null) {
                                OutlinedButton(
                                    onClick = {
                                        onMoveToFresh()
                                        onDismiss()
                                    },
                                    modifier = Modifier.weight(1f),
                                    border = BorderStroke(1.dp, Color(0xFF10B981).copy(alpha = 0.55f)),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFF10B981))
                                ) {
                                    Icon(Icons.Rounded.Restore, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Move to Fresh", fontSize = 12.sp, maxLines = 1)
                                }
                            } else if (!isResting && onMoveToResting != null) {
                                OutlinedButton(
                                    onClick = {
                                        onMoveToResting()
                                        onDismiss()
                                    },
                                    modifier = Modifier.weight(1f),
                                    border = BorderStroke(1.dp, Color(0xFFFFB000).copy(alpha = 0.55f)),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color(0xFFFFB000))
                                ) {
                                    Icon(Icons.Rounded.AcUnit, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Move to Resting", fontSize = 12.sp, maxLines = 1)
                                }
                            }
                            if (onResetVault != null && v.isInVault) {
                                OutlinedButton(
                                    onClick = {
                                        onResetVault()
                                        onDismiss()
                                    },
                                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.2f)),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White.copy(alpha = 0.85f))
                                ) {
                                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Reset", fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }

                // ── 5. Musical Perception (MPE / TTMR) ─────────────────────────────────
                SectionContainer(
                    title = "Musical Perception (MPE)",
                    icon = Icons.Rounded.GraphicEq,
                    accent = Color(0xFFA78BFA)
                ) {
                    val mpe = loaded.mpeSummary
                    if (mpe == null) {
                        Text(
                            text = "Not analyzed yet. Acoustic tempo, key, and timbre traits appear automatically once an audio sample or preview is processed by MPE.",
                            color = Color.White.copy(alpha = 0.62f),
                            fontSize = 12.sp,
                            lineHeight = 17.sp
                        )
                    } else {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            MetricTile(
                                label = "Tempo",
                                value = mpe.primaryBpm?.let { "${it.toInt()} BPM" } ?: "—",
                                modifier = Modifier.weight(1f)
                            )
                            MetricTile(
                                label = "Key",
                                value = listOfNotNull(mpe.estimatedKey, mpe.estimatedScale).joinToString(" ").ifBlank { "—" },
                                modifier = Modifier.weight(1f)
                            )
                            MetricTile(
                                label = "Vocals",
                                value = mpe.vocalPresenceRatio?.let { "${(it * 100).toInt()}%" } ?: "—",
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                // ── 6. Recommendation Context (For You) ────────────────────────────────
                val recCtx = loaded.recommendationContext ?: target.recommendationHint
                if (recCtx != null) {
                    SectionContainer(
                        title = "Why TuneMind Surfaced This",
                        icon = Icons.Rounded.AutoAwesome,
                        accent = theme.secondaryAccent
                    ) {
                        Text(
                            text = recCtx.reason.ifBlank { "Matched your listening momentum in ${recCtx.genre}." },
                            color = Color(0xFFF8FAFC),
                            fontSize = 12.5.sp,
                            lineHeight = 18.sp
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = recCtx.matchScorePercent?.let { recCtx.genre + " · " + it + "% match" } ?: recCtx.genre,
                            color = theme.secondaryAccent,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        if (onToggleSaveRecommendation != null || onDismissRecommendation != null) {
                            Spacer(modifier = Modifier.height(10.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (onToggleSaveRecommendation != null) {
                                    OutlinedButton(
                                        onClick = onToggleSaveRecommendation,
                                        modifier = Modifier.weight(1f),
                                        border = BorderStroke(1.dp, theme.secondaryAccent.copy(alpha = 0.5f)),
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = theme.secondaryAccent)
                                    ) {
                                        Icon(
                                            imageVector = if (target.isRecommendationSaved) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(if (target.isRecommendationSaved) "Saved" else "Save", fontSize = 12.sp)
                                    }
                                }
                                if (onDismissRecommendation != null) {
                                    OutlinedButton(
                                        onClick = {
                                            onDismissRecommendation()
                                            onDismiss()
                                        },
                                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f)),
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White.copy(alpha = 0.78f))
                                    ) {
                                        Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Dismiss", fontSize = 12.sp)
                                    }
                                }
                            }
                        }
                    }
                }

                // ── Agent / Atmosphere Secondary Triggers ──────────────────────────────
                if (onAskAgent != null || onSyncAtmosphere != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        if (onAskAgent != null) {
                            OutlinedButton(
                                onClick = {
                                    onAskAgent(loaded)
                                    onDismiss()
                                },
                                modifier = Modifier.weight(1f),
                                border = BorderStroke(1.dp, theme.primaryAccent.copy(alpha = 0.45f)),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = theme.primaryAccent)
                            ) {
                                Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Ask Agent", fontSize = 12.sp)
                            }
                        }
                        if (onSyncAtmosphere != null) {
                            OutlinedButton(
                                onClick = {
                                    onSyncAtmosphere()
                                    onDismiss()
                                },
                                modifier = Modifier.weight(1f),
                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f)),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White.copy(alpha = 0.85f))
                            ) {
                                Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Sync Atmosphere", fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionContainer(
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    accent: Color,
    content: @Composable ColumnScope.() -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(Color.White.copy(alpha = 0.04f))
            .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(16.dp))
            .padding(14.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(17.dp)
            )
            Text(
                text = title,
                color = Color(0xFFF8FAFC),
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Bold
            )
        }
        Spacer(modifier = Modifier.height(10.dp))
        content()
    }
}

@Composable
private fun MetricTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Color.White.copy(alpha = 0.05f))
            .padding(horizontal = 10.dp, vertical = 8.dp)
    ) {
        Text(
            text = label,
            color = Color.White.copy(alpha = 0.56f),
            fontSize = 10.5.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = value,
            color = Color(0xFFF8FAFC),
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

private fun formatProfileDuration(ms: Long): String {
    if (ms <= 0L) return "0m"
    val totalMinutes = ms / 60_000L
    val hours = totalMinutes / 60L
    val mins = totalMinutes % 60L
    return when {
        hours > 0 -> "${hours}h ${mins}m"
        totalMinutes > 0 -> "${totalMinutes}m"
        else -> "${(ms / 1000L).coerceAtLeast(1L)}s"
    }
}
