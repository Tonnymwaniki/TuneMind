package com.tunemind.app.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.ui.graphics.graphicsLayer
import com.tunemind.app.ui.theme.TuneMindMotion
import com.tunemind.app.ui.theme.rememberReducedMotion

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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

    var showListeningDetails by remember(target.recordingId, target.title, target.artist) { mutableStateOf(false) }
    var showUniversalShare by remember(target.recordingId, target.title, target.artist) { mutableStateOf(false) }
    var profile by remember(target.recordingId, target.title, target.artist, target.spotifyUri) {
        mutableStateOf<UniversalSongMemoryProfile?>(null)
    }
    var isLoading by remember(target.recordingId, target.title, target.artist, target.spotifyUri) {
        mutableStateOf(true)
    }

    var retry by remember { mutableIntStateOf(0) }
    LaunchedEffect(
        retry,
        target.recordingId,
        target.title,
        target.artist,
        target.spotifyUri,
        target.playCountHint,
        target.vaultStatusHint?.isInVault,
        target.vaultStatusHint?.freshnessPercent
    ) {
        isLoading = true
        try {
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
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            profile = null
        }
        isLoading = false
    }

    val resolvedMedia = rememberResolvedTrackMedia(
        title = target.title,
        artist = target.artist,
        spotifyUri = TrackIdentityResolver.normalizeSpotifyUri(target.spotifyUri),
        fallbackAlbumArtUrl = target.albumArtUrl
    )

    StudioFeaturePage(
        title = "Song profile",
        onBack = onDismiss,
        actions = {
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
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = if (isSavedInLib) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                        contentDescription = if (isSavedInLib) "Saved in Library" else "Save to TuneMind Library",
                        tint = if (isSavedInLib) theme.primaryAccent else theme.secondaryText,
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
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Share,
                        contentDescription = "Share Universal Song Link",
                        tint = theme.primaryAccent,
                        modifier = Modifier.size(21.dp)
                    )
                }
            }
        }
    ) {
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

        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(24.dp)) {
            SoftGlassCard(
                modifier = Modifier.fillMaxWidth(),
                accentTint = statusColor,
                cornerRadius = 26.dp,
                contentPadding = PaddingValues(16.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        val stacked = maxWidth < 264.dp || androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.25f
                        val artSize = if (stacked) 112.dp else (maxWidth * 0.33f).coerceIn(88.dp, 148.dp)
                        val artwork: @Composable () -> Unit = {
                            LayeredSongArtistBadge(
                                albumArtUrl = target.albumArtUrl ?: loaded?.albumArtUrl ?: resolvedMedia.albumArtUrl,
                                artistImageUrl = resolvedMedia.artistImageUrl,
                                title = target.title,
                                artist = target.artist,
                                accentColor = statusColor,
                                size = artSize,
                                modifier = Modifier.graphicsLayer {
                                    alpha = 0.78f + 0.22f * entryAccent.value
                                    scaleX = 0.96f + 0.04f * entryAccent.value
                                    scaleY = scaleX
                                }
                            )
                        }
                        val details: @Composable () -> Unit = {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                if (!versionLabel.isNullOrBlank()) {
                                    Text(versionLabel, color = statusColor, style = MaterialTheme.typography.labelMedium)
                                }
                                Text(target.title, color = theme.primaryText, fontWeight = FontWeight.Bold,
                                    style = MaterialTheme.typography.headlineSmall)
                                Text(target.artist.ifBlank { "Unknown artist" }, color = theme.secondaryText,
                                    style = MaterialTheme.typography.bodyLarge)
                                (loaded?.album ?: target.album)?.takeIf { it.isNotBlank() }?.let {
                                    Text(it, color = theme.secondaryText, style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                        }
                        if (stacked) {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                artwork()
                                details()
                            }
                        } else {
                            Row(verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                artwork()
                                Box(Modifier.weight(1f)) { details() }
                            }
                        }
                    }
                    Button(
                        onClick = onPlayNow,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = theme.primaryAccent,
                            contentColor = theme.primaryBackground)
                    ) {
                        Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Play", fontWeight = FontWeight.Bold)
                    }
                }
            }

            if (!isLoading && loaded == null) {
                Text("Couldn’t load this song’s listening history.", color = theme.secondaryText)
                OutlinedButton(onClick = { retry++ }) { Text("Try again") }
            }
            if (isLoading && loaded == null) {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .clip(RoundedCornerShape(999.dp)),
                    color = theme.primaryAccent,
                    trackColor = theme.primaryText.copy(alpha = 0.1f)
                )
            }

            if (loaded != null) {
                // ── 2. Your listening ───────────────────────────────────────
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
                            label = "Plays",
                            value = loaded.observedPlayCount.toString(),
                            modifier = Modifier.weight(1f)
                        )
                        MetricTile(
                            label = "Time played",
                            value = formatProfileDuration(loaded.totalListenedMs),
                            modifier = Modifier.weight(1f)
                        )
                        MetricTile(
                            label = "Active days",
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
                                label = "Last played on",
                                value = loaded.lastPlayedPlatform ?: "Not recorded",
                                modifier = Modifier.weight(1f)
                            )
                            MetricTile(
                                label = "Most used app",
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
                            color = theme.secondaryText,
                            fontSize = 13.sp,
                            lineHeight = 16.sp
                        )
                    }

                    if (loaded.perPlatformCounts.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = "By music app",
                            color = theme.secondaryText,
                            fontSize = 13.sp,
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
                                    modifier = Modifier.weight(1f),
                                    color = theme.primaryText,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = "${plat.playCount} ${if (plat.playCount == 1) "play" else "plays"} · ${formatProfileDuration(plat.listenedMs)}",
                                    color = theme.secondaryText,
                                    fontSize = 13.sp
                                )
                            }
                        }
                    }

                    androidx.compose.material3.TextButton(onClick = { showListeningDetails = true }) {
                        Text("See full listening history")
                    }

                    if (loaded.timeline.isNotEmpty()) {
                        Spacer(modifier = Modifier.height(10.dp))
                        HorizontalDivider(color = theme.primaryText.copy(alpha = 0.08f))
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = "Recent activity",
                            color = theme.secondaryText,
                            fontSize = 13.sp,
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
                                            modifier = Modifier.weight(1f),
                                            color = theme.primaryText,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = shortFmt.format(Date(ev.occurredAtMs)),
                                            color = theme.secondaryText,
                                            fontSize = 13.sp
                                        )
                                    }
                                    if (ev.detail.isNotBlank()) {
                                        Text(
                                            text = ev.detail,
                                            color = theme.secondaryText,
                                            fontSize = 13.sp
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // ── 3. Linked music apps ──────────────────────────────────────────
                SectionContainer(
                    title = "Platform Relationships",
                    icon = Icons.Rounded.Link,
                    accent = theme.secondaryAccent
                ) {
                    if (loaded.platformLinks.isEmpty()) {
                        Text(
                            text = "No verified platform links recorded for this song yet.",
                            color = theme.secondaryText,
                            fontSize = 13.sp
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
                                    color = theme.primaryText.copy(alpha = 0.06f),
                                    border = BorderStroke(1.dp, theme.primaryText.copy(alpha = 0.12f))
                                ) {
                                    Column(
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                                    ) {
                                        Text(
                                            text = link.displayName,
                                            color = theme.primaryText,
                                            fontSize = 12.5.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = "${link.matchingMethod.replace('_', ' ')} · $confPct%",
                                            color = theme.secondaryText,
                                            fontSize = 13.sp
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // ── 4. Dopamine Vault & Controls ────────────────────────────────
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
                                color = theme.primaryText,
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
                            trackColor = theme.primaryText.copy(alpha = 0.1f)
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Recovery progress: ${v.recoveryProgressPercent}%${v.cooldownRemainingLabel?.let { " · $it" } ?: ""}",
                            color = theme.secondaryText,
                            fontSize = 13.sp
                        )
                    }

                    v.reason?.let { r ->
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = r,
                            color = theme.secondaryText,
                            fontSize = 13.sp,
                            lineHeight = 17.sp
                        )
                    }

                    if (onMoveToResting != null || onMoveToFresh != null || onResetVault != null) {
                        Spacer(modifier = Modifier.height(10.dp))
                        FlowRow(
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
                                    Text("Move to Fresh", fontSize = 13.sp)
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
                                    Text("Move to Resting", fontSize = 13.sp)
                                }
                            }
                            if (onResetVault != null && v.isInVault) {
                                OutlinedButton(
                                    onClick = {
                                        onResetVault()
                                        onDismiss()
                                    },
                                    border = BorderStroke(1.dp, theme.primaryText.copy(alpha = 0.2f)),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = theme.secondaryText)
                                ) {
                                    Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Reset", fontSize = 13.sp)
                                }
                            }
                        }
                    }
                }

                // ── 5. Musical Perception (MPE / TTMR) ─────────────────────────────────
                SectionContainer(
                    title = "Sound profile",
                    icon = Icons.Rounded.GraphicEq,
                    accent = theme.secondaryAccent
                ) {
                    val mpe = loaded.mpeSummary
                    if (mpe == null) {
                        Text(
                            text = "Audio analysis isn’t available for this song yet.",
                            color = theme.secondaryText,
                            fontSize = 13.sp,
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
                        title = "Why this song",
                        icon = Icons.Rounded.AutoAwesome,
                        accent = theme.secondaryAccent
                    ) {
                        Text(
                            text = recCtx.reason.ifBlank { "Matched your listening momentum in ${recCtx.genre}." },
                            color = theme.primaryText,
                            fontSize = 12.5.sp,
                            lineHeight = 18.sp
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Text(
                            text = recCtx.matchScorePercent?.let { recCtx.genre + " · " + it + "% match" } ?: recCtx.genre,
                            color = theme.secondaryAccent,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        if (onToggleSaveRecommendation != null || onDismissRecommendation != null) {
                            Spacer(modifier = Modifier.height(10.dp))
                            FlowRow(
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
                                        Text(if (target.isRecommendationSaved) "Saved" else "Save", fontSize = 13.sp)
                                    }
                                }
                                if (onDismissRecommendation != null) {
                                    OutlinedButton(
                                        onClick = {
                                            onDismissRecommendation()
                                            onDismiss()
                                        },
                                        border = BorderStroke(1.dp, theme.primaryText.copy(alpha = 0.22f)),
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = theme.secondaryText)
                                    ) {
                                        Icon(Icons.Rounded.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(4.dp))
                                        Text("Dismiss", fontSize = 13.sp)
                                    }
                                }
                            }
                        }
                    }
                }

                // ── Agent / Atmosphere Secondary Triggers ──────────────────────────────
                if (onAskAgent != null || onSyncAtmosphere != null) {
                    FlowRow(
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
                                Text("Ask Agent", fontSize = 13.sp)
                            }
                        }
                        if (onSyncAtmosphere != null) {
                            OutlinedButton(
                                onClick = {
                                    onSyncAtmosphere()
                                    onDismiss()
                                },
                                modifier = Modifier.weight(1f),
                                border = BorderStroke(1.dp, theme.primaryText.copy(alpha = 0.22f)),
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = theme.secondaryText)
                            ) {
                                Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Sync Atmosphere", fontSize = 13.sp)
                            }
                        }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.Fingerprint, null, tint = theme.secondaryText)
                    val status = when (loaded.identityStatus) {
                        IdentityStatus.VERIFIED -> "Verified"
                        IdentityStatus.PROVISIONAL -> "Provisional"
                        IdentityStatus.AMBIGUOUS -> "Needs metadata"
                    }
                    Text("$status · ${loaded.recordingId.take(22)}", color = theme.secondaryText,
                        style = MaterialTheme.typography.labelMedium)
                }
            }
        }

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
    }
}

@Composable
private fun SectionContainer(
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    accent: Color,
    content: @Composable ColumnScope.() -> Unit
) {
    val theme = LocalAdaptiveTheme.current
    Column(Modifier.fillMaxWidth()) {
        HorizontalDivider(color = theme.border)
        Spacer(Modifier.height(18.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.size(21.dp))
            Text(title, color = theme.primaryText, style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(14.dp))
        content()
    }
}

@Composable
private fun MetricTile(label: String, value: String, modifier: Modifier = Modifier) {
    val theme = LocalAdaptiveTheme.current
    Column(modifier.padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(value, color = theme.primaryText, style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold)
        Text(label, color = theme.secondaryText, style = MaterialTheme.typography.bodyMedium)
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
