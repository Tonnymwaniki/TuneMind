package com.tunemind.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tunemind.app.data.local.CrossAppPlayLogEntity
import com.tunemind.app.data.local.CrossAppPlayRecorder
import com.tunemind.app.domain.model.TrackIdentityResolver
import com.tunemind.app.domain.vault.DopamineVaultEngine
import com.tunemind.app.domain.vault.VaultSongStateEntity
import com.tunemind.app.domain.vault.VaultStateTransitionEntity
import com.tunemind.app.ui.theme.LocalAdaptiveTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VaultSongDetailSheet(
    title: String,
    artist: String,
    spotifyUri: String?,
    albumArtUrl: String?,
    recordingId: String,
    isResting: Boolean,
    scorePercent: Int,
    progressFraction: Float,
    statusLabel: String,
    enteredAtMs: Long,
    explanation: String,
    totalListeningMs: Long,
    recentSessionCount: Int,
    sessionsSinceTransition: Int,
    evidenceQualityLabel: String,
    playLogs: List<CrossAppPlayLogEntity>,
    transitions: List<VaultStateTransitionEntity>,
    vaultStateEntity: VaultSongStateEntity? = null,
    onDismiss: () -> Unit,
    onPlayNow: () -> Unit,
    onToggleState: () -> Unit,
    onAddToQueue: (() -> Unit)? = null,
    onAskCompanion: () -> Unit
) {
    val theme = LocalAdaptiveTheme.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val canonicalUri = remember(spotifyUri) { TrackIdentityResolver.normalizeSpotifyUri(spotifyUri) }
    val resolvedMedia = rememberResolvedTrackMedia(
        title = title,
        artist = artist,
        spotifyUri = canonicalUri,
        fallbackAlbumArtUrl = albumArtUrl
    )
    val accent = if (isResting) Color(0xFFFFB000) else theme.primaryAccent
    val dateFmt = remember { SimpleDateFormat("MMM d, h:mm a", Locale.getDefault()) }
    val shortDateFmt = remember { SimpleDateFormat("MMM d", Locale.getDefault()) }

    val enteredLabel = remember(enteredAtMs) {
        if (enteredAtMs > 0L) shortDateFmt.format(Date(enteredAtMs)) else "Recently"
    }
    val listeningTimeLabel = remember(totalListeningMs) {
        val mins = (totalListeningMs / 60_000L).coerceAtLeast(0L)
        when {
            mins <= 0L -> "Unavailable"
            mins < 60L -> "${mins}m"
            else -> "${mins / 60L}h ${mins % 60L}m"
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = Color(0xFF0E1420),
        contentColor = Color(0xFFFAFAFA),
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.84f)
                .navigationBarsPadding(),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    LayeredSongArtistBadge(
                        albumArtUrl = albumArtUrl ?: resolvedMedia.albumArtUrl,
                        artistImageUrl = resolvedMedia.artistImageUrl,
                        title = title,
                        artist = artist,
                        accentColor = accent,
                        size = 64.dp
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = title,
                            color = Color(0xFFF8FAFC),
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = artist,
                            color = Color.White.copy(alpha = 0.68f),
                            fontSize = 14.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(accent.copy(alpha = 0.16f))
                                    .border(1.dp, accent.copy(alpha = 0.45f), RoundedCornerShape(999.dp))
                                    .padding(horizontal = 10.dp, vertical = 3.dp)
                            ) {
                                Text(
                                    text = statusLabel,
                                    color = accent,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            Text(
                                text = "${if (isResting) "Entered Resting" else "In Fresh since"} $enteredLabel",
                                color = Color.White.copy(alpha = 0.56f),
                                fontSize = 11.5.sp
                            )
                        }
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Close",
                            tint = Color.White.copy(alpha = 0.72f)
                        )
                    }
                }
            }

            // Recovery / Freshness Subtle Progress Bar Card
            item {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color.White.copy(alpha = 0.04f))
                        .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(16.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (isResting) "Recovery progress" else "Remaining freshness",
                            color = Color.White.copy(alpha = 0.78f),
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Medium
                        )
                        Text(
                            text = if (isResting) {
                                "${(progressFraction.coerceIn(0f, 1f) * 100).toInt()}% recovered"
                            } else {
                                "${scorePercent.coerceIn(0, 100)}% fresh"
                            },
                            color = accent,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                    LinearProgressIndicator(
                        progress = { progressFraction.coerceIn(0.02f, 1f) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(RoundedCornerShape(999.dp)),
                        color = accent,
                        trackColor = Color.White.copy(alpha = 0.10f)
                    )
                    Text(
                        text = explanation,
                        color = Color.White.copy(alpha = 0.80f),
                        fontSize = 13.sp,
                        lineHeight = 18.sp
                    )
                }
            }

            // Exposure & Evidence Summary Metrics
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    DetailMetricPill(
                        label = "Recent (7d)",
                        value = "$recentSessionCount ${if (recentSessionCount == 1) "listen" else "listens"}",
                        modifier = Modifier.weight(1f)
                    )
                    DetailMetricPill(
                        label = if (isResting) "During Rest" else "Since Recovery",
                        value = "$sessionsSinceTransition ${if (sessionsSinceTransition == 1) "listen" else "listens"}",
                        modifier = Modifier.weight(1f)
                    )
                    DetailMetricPill(
                        label = "Total Time",
                        value = listeningTimeLabel,
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            if (evidenceQualityLabel == DopamineVaultEngine.EvidenceQuality.UNAVAILABLE.name) {
                item {
                    Text(
                        text = "Playback duration for some sessions wasn't reported by the player, so estimates stay conservative.",
                        color = Color.White.copy(alpha = 0.56f),
                        fontSize = 11.5.sp
                    )
                }
            }

            // Quick Actions
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    DetailActionButton(
                        icon = Icons.Rounded.PlayArrow,
                        label = "Play",
                        tint = accent,
                        onClick = {
                            onPlayNow()
                            onDismiss()
                        },
                        modifier = Modifier.weight(1f)
                    )
                    DetailActionButton(
                        icon = if (isResting) Icons.Rounded.AutoAwesome else Icons.Rounded.Schedule,
                        label = if (isResting) "Move to Fresh" else "Rest Song",
                        tint = if (isResting) Color(0xFF10B981) else Color(0xFFFFB000),
                        onClick = {
                            onToggleState()
                            onDismiss()
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (onAddToQueue != null) {
                        DetailActionButton(
                            icon = Icons.AutoMirrored.Rounded.PlaylistAdd,
                            label = "Queue",
                            tint = Color.White.copy(alpha = 0.84f),
                            onClick = {
                                onAddToQueue()
                                onDismiss()
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    DetailActionButton(
                        icon = Icons.Rounded.GraphicEq,
                        label = "Ask TuneMind",
                        tint = theme.secondaryAccent,
                        onClick = {
                            onAskCompanion()
                            onDismiss()
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // Recent Listening Sessions
            item {
                Text(
                    text = "Recent listening sessions",
                    color = Color(0xFFF8FAFC),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
            if (playLogs.isEmpty()) {
                item {
                    Text(
                        text = "No individual playback sessions logged locally yet for this track.",
                        color = Color.White.copy(alpha = 0.52f),
                        fontSize = 12.5.sp
                    )
                }
            } else {
                items(playLogs.take(8), key = { it.playLogId }) { log ->
                    val player = CrossAppPlayRecorder.resolveFriendlyPlayerName(log.sourcePackage)
                    val sec = (log.listenedMs / 1000L).coerceAtLeast(0L)
                    val durLabel = when {
                        sec <= 0L -> "Observed"
                        sec < 60L -> "${sec}s"
                        else -> "${sec / 60L}m ${sec % 60L}s"
                    }
                    val skipNote = if (log.wasSkipped) " · Short skip" else ""
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color.White.copy(alpha = 0.03f))
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "$player · $durLabel$skipNote",
                                color = Color.White.copy(alpha = 0.88f),
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = dateFmt.format(Date(log.playedAtMs)),
                                color = Color.White.copy(alpha = 0.50f),
                                fontSize = 11.sp
                            )
                        }
                    }
                }
            }

            // Auditable Transition History
            item {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "State transition history",
                    color = Color(0xFFF8FAFC),
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
            if (transitions.isEmpty()) {
                item {
                    Text(
                        text = if (vaultStateEntity != null) {
                            "Tracked under model ${vaultStateEntity.modelVersion}; no state transitions recorded yet."
                        } else {
                            "No state changes recorded yet."
                        },
                        color = Color.White.copy(alpha = 0.52f),
                        fontSize = 12.5.sp
                    )
                }
            } else {
                items(transitions.take(10), key = { it.transitionId }) { tr ->
                    val prevTxt = tr.previousState?.lowercase(Locale.ROOT)?.replaceFirstChar { it.uppercase() } ?: "Start"
                    val nextTxt = tr.newState.lowercase(Locale.ROOT).replaceFirstChar { it.uppercase() }
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color.White.copy(alpha = 0.03f))
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "$prevTxt → $nextTxt",
                                color = if (tr.newState == "FRESH") Color(0xFF10B981) else Color(0xFFFFB000),
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = dateFmt.format(Date(tr.transitionedAtMs)),
                                color = Color.White.copy(alpha = 0.48f),
                                fontSize = 11.sp
                            )
                        }
                        Text(
                            text = tr.triggeringEvidence,
                            color = Color.White.copy(alpha = 0.70f),
                            fontSize = 12.sp
                        )
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(16.dp)) }
        }
    }
}

@Composable
private fun DetailMetricPill(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Color.White.copy(alpha = 0.04f))
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = label,
            color = Color.White.copy(alpha = 0.50f),
            fontSize = 10.5.sp,
            maxLines = 1
        )
        Text(
            text = value,
            color = Color(0xFFF8FAFC),
            fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun DetailActionButton(
    icon: ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(tint.copy(alpha = 0.14f))
            .border(1.dp, tint.copy(alpha = 0.35f), RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = tint,
            modifier = Modifier.size(16.dp)
        )
        Spacer(modifier = Modifier.width(6.dp))
        Text(
            text = label,
            color = tint,
            fontSize = 12.5.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}
