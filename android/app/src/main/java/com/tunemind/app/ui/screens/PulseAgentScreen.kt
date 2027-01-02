package com.tunemind.app.ui.screens

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.*
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MicOff
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.ui.layout.ContentScale
import coil.compose.AsyncImage
import coil.request.ImageRequest
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tunemind.app.domain.model.TrackMemoryEntry
import com.tunemind.app.domain.voice.AgentState
import com.tunemind.app.domain.voice.PendingProposedTrack
import com.tunemind.app.ui.DopamineCapsuleState
import com.tunemind.app.ui.components.LayeredSongArtistBadge
import com.tunemind.app.ui.components.SoftGlassCard
import com.tunemind.app.ui.components.SpotifyAvatarCircle
import com.tunemind.app.ui.components.StudioAmbientBackground
import com.tunemind.app.ui.components.StudioFeaturePage
import com.tunemind.app.ui.components.TuneMindAiIntelligenceLoop
import com.tunemind.app.ui.components.TuneMindSprings
import com.tunemind.app.ui.components.rememberResolvedTrackMedia
import com.tunemind.app.ui.components.tactilePressScale
import com.tunemind.app.ui.theme.LocalAdaptiveTheme
import com.tunemind.app.ui.theme.TuneMindTypography
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.tunemind.app.ui.theme.rememberReducedMotion

enum class AgentModeTab {
    CHAT,
    VOICE
}

@Composable
private fun rememberAdaptiveAgentAccent(
    agentState: AgentState,
    hasPendingApproval: Boolean
): Color {
    val colors = LocalAdaptiveTheme.current
    return animateColorAsState(
        targetValue = when {
            hasPendingApproval -> colors.success
            agentState == AgentState.LISTENING -> colors.primaryAccent
            agentState == AgentState.THINKING -> colors.secondaryAccent
            agentState == AgentState.SPEAKING -> colors.accentLight
            agentState == AgentState.ERROR -> colors.error
            else -> colors.primaryAccent
        },
        animationSpec = TuneMindSprings.snappy(),
        label = "agent_active_accent"
    ).value
}

/**
 * Center Pager Tab (Page 1): TuneMind Companion Hub.
 *
 * Lives cleanly alongside Tabs 0 & 2 with [FloatingGlassDock] always visible at the bottom,
 * driven dynamically by [LocalAdaptiveTheme] via [StudioAmbientBackground].
 * Tapping the Living Orb or Voice trigger opens [AgentCompanionOverlay] in Voice mode;
 * tapping the Chat launch bar or prompt chips opens [AgentCompanionOverlay] in Full-Screen Chat mode.
 */
@Composable
fun PulseAgentScreen(
    listenerFeedback: @Composable () -> Unit,
    agentState: AgentState,
    satietyPercentage: Int,
    currentTrackName: String?,
    artistName: String?,
    isMusicPlaying: Boolean = false,
    energy: Float,
    flowAnalysis: String = "",
    recentTracks: List<TrackMemoryEntry> = emptyList(),
    dopamineCapsule: DopamineCapsuleState? = null,
    pendingProposedTrack: PendingProposedTrack? = null,
    onApproveProposedTrack: () -> Unit = {},
    onRejectProposedTrack: () -> Unit = {},
    onOrbTapped: () -> Unit,
    onLaunchDopamineCapsule: () -> Unit = {},
    onCycleAtmospherePalette: () -> Unit = {},
    onOpenProfile: () -> Unit = {},
    onOpenStats: () -> Unit = {},
    onOpenNotifications: () -> Unit = {},
    hasUnreadNotifications: Boolean = false,
    onOpenNowPlaying: () -> Unit = {},
    onOpenAgentGuide: () -> Unit = {},
    profileInitial: String = "",
    profileAvatarUrl: String = "",
    currentTrackSpotifyUri: String? = null,
    currentTrackPlayCount: Int = 0,
    autonomousDjEnabled: Boolean = false,
    tuneMindPlaylistCount: Int = 0,
    kidsModeEnabled: Boolean = false,
    hasExternalMiniVideoDock: Boolean = false,
    isOrbActive: Boolean = true,
    onOpenPlaylists: () -> Unit = {},
    onOpenPlaybackOutput: () -> Unit = {},
    realtimePhase: com.tunemind.app.domain.voice.RealtimePhase? = null,
    isRealtimeMicCapturing: Boolean = false,
    activeToolStatus: String = "",
    chatMessages: List<com.tunemind.app.domain.voice.AgentChatMessage> = emptyList(),
    onOpenChatCompanion: () -> Unit = {}
) {
    val colors = LocalAdaptiveTheme.current
    val haptics = LocalHapticFeedback.current
    val scrollState = rememberScrollState()
    val hasPendingApproval = pendingProposedTrack != null

    val activeAccent = rememberAdaptiveAgentAccent(
        agentState = agentState,
        hasPendingApproval = hasPendingApproval
    )
    val glassFill = colors.cardSurface.copy(alpha = 0.72f)
    val glassBorder = colors.border.copy(alpha = 0.50f)

    val canHearVoice = agentState == AgentState.LISTENING && (realtimePhase == null || isRealtimeMicCapturing)
    val hubStatusText = when {
        hasPendingApproval && canHearVoice -> "Say \"Yes\" to play or tap Skip"
        hasPendingApproval -> "Track queued for your approval"
        realtimePhase == com.tunemind.app.domain.voice.RealtimePhase.CONNECTING ->
            if (isRealtimeMicCapturing) "Mic on · Connecting to TuneMind…" else "Connecting to TuneMind…"
        realtimePhase == com.tunemind.app.domain.voice.RealtimePhase.WAKING -> "Starting TuneMind’s server…"
        realtimePhase == com.tunemind.app.domain.voice.RealtimePhase.RECONNECTING -> "Reconnecting…"
        realtimePhase == com.tunemind.app.domain.voice.RealtimePhase.MUSIC_FOLLOW_UP -> "Music playing · Tap to end Voice"
        realtimePhase == com.tunemind.app.domain.voice.RealtimePhase.LISTENING -> if (canHearVoice) "Listening…" else "Starting microphone…"
        realtimePhase == com.tunemind.app.domain.voice.RealtimePhase.THINKING_CALLING_TOOLS ->
            activeToolStatus.ifBlank { "Preparing a reply…" }
        realtimePhase == com.tunemind.app.domain.voice.RealtimePhase.SPEAKING -> "TuneMind speaking"
        agentState == AgentState.LISTENING -> "Listening…"
        agentState == AgentState.THINKING -> "Reasoning on your request…"
        agentState == AgentState.SPEAKING -> "TuneMind speaking"
        isMusicPlaying && !currentTrackName.isNullOrBlank() -> "Playing · $currentTrackName"
        else -> "Music Companion Ready"
    }

    StudioAmbientBackground(
        accentOverride = activeAccent,
        isActivePulse = agentState != AgentState.IDLE || isMusicPlaying
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(bottom = if (hasExternalMiniVideoDock) 190.dp else 102.dp)
        ) {
            // Consistent App Shell Top Bar matching Vault & Rhythm tabs
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable { onOpenProfile() }
                        .padding(end = 6.dp)
                ) {
                    if (profileAvatarUrl.isNotBlank()) {
                        SpotifyAvatarCircle(
                            imageUrl = profileAvatarUrl,
                            fallbackInitial = profileInitial.ifBlank { "T" },
                            size = 38.dp,
                            accentColor = colors.primaryAccent
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(glassFill)
                                .border(1.dp, glassBorder, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            if (profileInitial.isNotBlank()) {
                                Text(
                                    text = profileInitial.take(1).uppercase(),
                                    color = colors.primaryAccent,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.Person,
                                    contentDescription = "Profile",
                                    tint = colors.primaryText,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }

                    Column {
                        Text(
                            text = "TuneMind",
                            color = colors.primaryText,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = (-0.2).sp
                        )
                        Text(
                            text = colors.activePalette.name,
                            color = colors.textMuted,
                            fontSize = 11.5.sp
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    HubActionCircleButton(
                        icon = Icons.Rounded.BarChart,
                        contentDescription = "Listening Stats",
                        glassFill = glassFill,
                        glassBorder = glassBorder,
                        tint = colors.primaryText,
                        onClick = onOpenStats
                    )
                    Box {
                        HubActionCircleButton(
                            icon = Icons.Rounded.Notifications,
                            contentDescription = "Notifications",
                            glassFill = glassFill,
                            glassBorder = glassBorder,
                            tint = colors.primaryText,
                            onClick = onOpenNotifications
                        )
                        if (hasUnreadNotifications) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(4.dp)
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(colors.primaryAccent)
                            )
                        }
                    }
                    HubActionCircleButton(
                        icon = Icons.Rounded.Palette,
                        contentDescription = "Cycle atmosphere palette",
                        glassFill = glassFill,
                        glassBorder = glassBorder,
                        tint = colors.primaryAccent,
                        onClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onCycleAtmospherePalette()
                        }
                    )
                }
            }

            // Center Editorial Hub Stage (Ask Chat centered cleanly using TuneMind SoftGlassCard)
            BoxWithConstraints(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                // Equal space above and below the chat section, even when either slot is empty.
                // Short screens and large text get a single accessible scrolling column.
                val compact = maxHeight < 460.dp * androidx.compose.ui.platform.LocalDensity.current.fontScale
                Column(
                    modifier = Modifier.fillMaxSize()
                        .then(if (compact) Modifier.verticalScroll(scrollState) else Modifier)
                        .padding(horizontal = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                Column(
                    modifier = Modifier.fillMaxWidth().then(
                        if (compact) Modifier else Modifier.weight(1f).verticalScroll(rememberScrollState())
                    )
                ) {
                    com.tunemind.app.ui.onboarding.ListeningHealthPrompt()
                }

                // Centered Hero + Premium SoftGlass "Ask Chat" Portal
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(18.dp)
                ) {
                    // Subtle live status label
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(activeAccent)
                        )
                        Text(
                            text = hubStatusText,
                            color = colors.secondaryText,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    // Live Daily Editorial Headline — refreshes automatically every calendar day
                    val dailyGreeting = remember(isMusicPlaying, currentTrackName) {
                        val today = java.time.LocalDate.now()
                        val hour = java.time.LocalTime.now().hour
                        val dayIndex = (today.year * 366 + today.dayOfYear)
                        val dailyHeadlines = listOf(
                            "A fresh day, a fresh soundtrack" to "Explore your listening memory, catch half-remembered songs, or speak live.",
                            "What's the mood today?" to "Every play shapes your musical story. Ask TuneMind anything or tap the orb.",
                            "New day, new frequencies" to "Rediscover forgotten favorites, track your rotation, or find what fits right now.",
                            "Your sound, remembered" to "From late-night repeats to brand-new gems — your listening memory is live.",
                            "Let the music lead today" to "Ask about any song in your head, build a playlist, or start a live voice session.",
                            "Every day has a rhythm" to "TuneMind is quietly capturing your plays across every music app you love.",
                            "Ready for today's rotation?" to "Check what's Fresh, revisit Resting classics, or talk live with your companion.",
                            "Welcome back to your sound" to "Pick up where yesterday's soundtrack left off, or explore somewhere new.",
                            "Press play on today" to "Your listening timeline, vault, and AI music companion are all tuned in.",
                            "Discover what moves you" to "Describe a melody, a lyric, or a feeling — TuneMind helps you track it down.",
                            "Your daily musical pulse" to "See how your taste evolves each day and unlock deeper stories every Sunday.",
                            "Music hits different today" to "Tap the orb to talk music live, or dive into your personal listening memory.",
                            "Curated by your own ears" to "Every song you love leaves a trace. Ask TuneMind to surface the best ones.",
                            "Good to hear you today" to "Whether you want focus, nostalgia, or something brand new — just ask."
                        )
                        if (isMusicPlaying && !currentTrackName.isNullOrBlank()) {
                            val playingLines = listOf(
                                "Tuned into your vibe",
                                "Locked into this track",
                                "Feeling the frequency",
                                "Right in the groove"
                            )
                            playingLines[dayIndex % playingLines.size] to
                                "Now observing \"$currentTrackName\" — ask about this track or queue what's next."
                        } else {
                            val (headline, sub) = dailyHeadlines[dayIndex % dailyHeadlines.size]
                            val timePrefix = when (hour) {
                                in 5..11 -> "Good morning · "
                                in 12..16 -> "Good afternoon · "
                                in 17..21 -> "Good evening · "
                                else -> "Late night session · "
                            }
                            headline to "$timePrefix$sub"
                        }
                    }
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = dailyGreeting.first,
                            fontFamily = FontFamily.Default,
                            fontSize = 28.sp,
                            fontWeight = FontWeight.Bold,
                            lineHeight = 34.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            letterSpacing = (-0.15).sp,
                            color = colors.primaryText,
                            textAlign = TextAlign.Center
                        )
                        Text(
                            text = dailyGreeting.second,
                            minLines = 3,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis,
                            color = colors.secondaryText,
                            fontSize = 13.5.sp,
                            lineHeight = 20.sp,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.widthIn(max = 296.dp)
                        )
                    }

                    Spacer(modifier = Modifier.height(2.dp))

                    // Centered SoftGlass "Ask Chat" Card matching TuneMind's tonal glass language
                    val askChatInteraction = remember { MutableInteractionSource() }
                    val lastChatPreview = remember(chatMessages) {
                        chatMessages.lastOrNull()?.text?.trim().orEmpty()
                    }
                    SoftGlassCard(
                        accentTint = colors.primaryAccent,
                        cornerRadius = 24.dp,
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 15.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .tactilePressScale(askChatInteraction, pressedScale = 0.98f)
                            .clickable(
                                interactionSource = askChatInteraction,
                                indication = null
                            ) {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                onOpenChatCompanion()
                            }
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(44.dp)
                                    .clip(CircleShape)
                                    .background(colors.primaryAccent.copy(alpha = 0.13f))
                                    .border(
                                        width = 0.8.dp,
                                        color = colors.primaryAccent.copy(alpha = 0.30f),
                                        shape = CircleShape
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AutoAwesome,
                                    contentDescription = null,
                                    tint = colors.primaryAccent,
                                    modifier = Modifier.size(20.dp)
                                )
                            }

                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Text(
                                        text = if (chatMessages.isNotEmpty()) "Continue Chat" else "Ask Chat",
                                        color = colors.primaryText,
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        letterSpacing = (-0.1).sp
                                    )
                                    if (chatMessages.isNotEmpty()) {
                                        Box(
                                            modifier = Modifier
                                                .clip(CircleShape)
                                                .background(colors.primaryAccent.copy(alpha = 0.16f))
                                                .padding(horizontal = 7.dp, vertical = 2.dp)
                                        ) {
                                            Text(
                                                text = "${chatMessages.size}",
                                                color = colors.primaryAccent,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                    }
                                }
                                Text(
                                    text = if (lastChatPreview.isNotBlank()) {
                                        lastChatPreview
                                    } else {
                                        "Lyrics in your head, mixes, or vibe shifts"
                                    },
                                    color = colors.secondaryText,
                                    fontSize = 12.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(colors.surfaceHighlight)
                                    .border(0.6.dp, colors.border.copy(alpha = 0.45f), CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ChevronRight,
                                    contentDescription = "Open Chat",
                                    tint = colors.primaryText,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }

                Column(
                    modifier = Modifier.fillMaxWidth().then(
                        if (compact) Modifier else Modifier.weight(1f).verticalScroll(rememberScrollState())
                    ),
                    verticalArrangement = Arrangement.Bottom
                ) {
                listenerFeedback()

                // Bottom Editorial Context Strip (Suggested Mix + Now Playing above FloatingGlassDock)
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (pendingProposedTrack != null) {
                        ProposedTrackApprovalCard(
                            proposedTrack = pendingProposedTrack,
                            isListeningForVoiceApproval = agentState == AgentState.LISTENING,
                            onApprove = onApproveProposedTrack,
                            onReject = onRejectProposedTrack
                        )
                    }

                    if (dopamineCapsule != null && dopamineCapsule.tracks.isNotEmpty()) {
                        SuggestedMixCard(
                            capsule = dopamineCapsule,
                            accentColor = colors.primaryAccent,
                            onClick = onLaunchDopamineCapsule
                        )
                    }

                    NowPlayingCard(
                        trackTitle = currentTrackName,
                        artistName = artistName,
                        spotifyUri = currentTrackSpotifyUri,
                        isMusicPlaying = isMusicPlaying,
                        playCount = currentTrackPlayCount,
                        accentColor = colors.primaryAccent,
                        onClick = onOpenNowPlaying
                    )
                }
                }
                }
            }
        }
    }
}

@Composable
private fun HubActionCircleButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    glassFill: Color,
    glassBorder: Color,
    tint: Color,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(38.dp)
            .clip(CircleShape)
            .background(glassFill)
            .border(1.dp, glassBorder, CircleShape)
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = tint,
            modifier = Modifier.size(18.dp)
        )
    }
}

/**
 * Full-Screen Modal Overlay: Unified Chat & Voice Companion.
 *
 * Covers the bottom dock cleanly when opened from [PulseAgentScreen] or "Ask TuneMind" triggers,
 * featuring a crisp 1-row header, dynamic [StudioAmbientBackground] &
 * [LocalAdaptiveTheme], and seamless morphing between [AgentModeTab.CHAT] and [AgentModeTab.VOICE].
 */
@Composable
fun AgentCompanionOverlay(
    onOpenSongDetective: () -> Unit,
    agentState: AgentState,
    currentTrackName: String?,
    artistName: String?,
    isMusicPlaying: Boolean = false,
    energy: Float,
    voiceStatus: String,
    pendingProposedTrack: PendingProposedTrack? = null,
    onApproveProposedTrack: () -> Unit = {},
    onOrbTapped: () -> Unit,
    onStopVoice: () -> Unit,
    isOrbActive: Boolean = true,
    onOpenPlaylists: () -> Unit = {},
    onOpenPlaybackOutput: () -> Unit = {},
    realtimePhase: com.tunemind.app.domain.voice.RealtimePhase? = null,
    isRealtimeMicCapturing: Boolean = false,
    activeToolStatus: String = "",
    voiceToolSteps: List<com.tunemind.app.domain.voice.VoiceToolStep> = emptyList(),
    selectedModeTab: AgentModeTab = AgentModeTab.CHAT,
    onSelectModeTab: (AgentModeTab) -> Unit = {},
    chatMessages: List<com.tunemind.app.domain.voice.AgentChatMessage> = emptyList(),
    thinkingSteps: List<com.tunemind.app.domain.voice.AgentReasoningStep> = emptyList(),
    savedThreads: List<com.tunemind.app.data.local.ChatThreadRecord> = emptyList(),
    chatManager: com.tunemind.app.domain.voice.AgentVoiceManager? = null,
    chatAccountLabel: String? = null,
    activeThreadId: String = "",
    currentTrackPlayerLabel: String? = null,
    defaultPlayerName: String = "Your Music App",
    onSendChatMessage: (String) -> Unit = {},
    onClearChat: () -> Unit = {},
    onSelectThread: (String) -> Unit = {},
    onDeleteThread: (String) -> Unit = {},
    onPlayChatTrack: (com.tunemind.app.domain.execution.PlaylistTrackInput) -> Unit = {},
    onSaveJourney: ((String, List<com.tunemind.app.domain.execution.PlaylistTrackInput>, Boolean) -> Unit)? = null,
    journey: com.tunemind.app.data.local.ListeningJourney? = null,
    journeyPlaying: Boolean = false,
    journeyPlayLabel: String = "Play",
    onResumeJourney: () -> Unit = {},
    onAdvanceJourney: () -> Unit = {},
    onInspectUniversalCard: (com.tunemind.app.domain.voice.ChatUniversalSongCard) -> Unit = {},
    savedTrackKeys: Set<String> = emptySet(),
    onSaveChatTrack: ((com.tunemind.app.domain.execution.PlaylistTrackInput) -> Unit)? = null,
    onDismiss: () -> Unit = {}
) {
    val colors = LocalAdaptiveTheme.current
    val haptics = LocalHapticFeedback.current
    val hasPendingApproval = pendingProposedTrack != null
    val activeAccent = rememberAdaptiveAgentAccent(
        agentState = agentState,
        hasPendingApproval = hasPendingApproval
    )
    val glassFill = colors.cardSurface.copy(alpha = 0.72f)
    val glassBorder = colors.border.copy(alpha = 0.50f)
    val primaryAccent = colors.primaryAccent
    val secondaryAccent = colors.secondaryAccent
    val onPrimaryAccent = adaptiveOnAccentColor(primaryAccent)

    val drawerState = rememberDrawerState(initialValue = DrawerValue.Closed)
    val drawerScope = rememberCoroutineScope()
    val chatScreenState = rememberSaveableStateHolder()
    LaunchedEffect(drawerState.isOpen, chatManager) {
        if (drawerState.isOpen) chatManager?.refreshChatHistory()
    }

    var artistRadarOpen by remember { mutableStateOf(false) }
    val pendingOpenRadar = chatManager?.pendingOpenArtistRadar?.collectAsState()?.value ?: false
    LaunchedEffect(pendingOpenRadar) {
        if (pendingOpenRadar) {
            artistRadarOpen = true
            chatManager?.consumeOpenArtistRadar()
        }
    }
    val currentChatMode = chatManager?.chatMode?.collectAsState()?.value ?: "auto"
    val activeSubMode = remember(currentChatMode) { ChatStudioMode.fromKey(currentChatMode) }

    // Unified real-world back navigation:
    // Drawer -> Artist Radar -> Voice back to Chat -> Sub-mode (Lyrics/News/Discovery/My Music) back to Chat -> Home
    val handleBackNavigation: () -> Unit = {
        when {
            drawerState.isOpen -> drawerScope.launch { drawerState.close() }
            artistRadarOpen -> artistRadarOpen = false
            selectedModeTab == AgentModeTab.VOICE -> {
                onStopVoice()
                onSelectModeTab(AgentModeTab.CHAT)
            }
            activeSubMode != ChatStudioMode.AUTO -> {
                chatManager?.selectChatMode(ChatStudioMode.AUTO.key)
            }
            else -> onDismiss()
        }
    }

    BackHandler(
        enabled = drawerState.isOpen ||
            artistRadarOpen ||
            selectedModeTab == AgentModeTab.VOICE ||
            activeSubMode != ChatStudioMode.AUTO
    ) {
        handleBackNavigation()
    }

    ModalNavigationDrawer(
        drawerState = drawerState,
        gesturesEnabled = selectedModeTab == AgentModeTab.CHAT,
        drawerContent = {
            ChatStudioSidebarDrawer(
                savedThreads = savedThreads,
                chatManager = chatManager,
                accountLabel = chatAccountLabel,
                activeThreadId = activeThreadId,
                onStartNewChat = {
                    chatManager?.selectChatMode(ChatStudioMode.AUTO.key)
                    onClearChat()
                    drawerScope.launch { drawerState.close() }
                },
                onSelectThread = { id ->
                    chatManager?.selectChatMode(ChatStudioMode.AUTO.key)
                    onSelectThread(id)
                    drawerScope.launch { drawerState.close() }
                },
                onDeleteThread = { id ->
                    chatScreenState.removeState(id)
                    onDeleteThread(id)
                },
                onOpenArtistRadar = {
                    artistRadarOpen = true
                },
                onOpenPlaybackOutput = {
                    drawerScope.launch { drawerState.close() }
                    onOpenPlaybackOutput()
                },
                onOpenMusicTimeline = {
                    chatManager?.selectChatMode("my_music")
                    onSendChatMessage("Show my saved music timeline and moments.")
                },
                onClose = {
                    drawerScope.launch { drawerState.close() }
                }
            )
        }
    ) {
        StudioAmbientBackground(
            accentOverride = activeAccent,
            isActivePulse = selectedModeTab == AgentModeTab.VOICE
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .padding(top = if (selectedModeTab == AgentModeTab.CHAT) 4.dp else 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // Ultra-Clean 1-Row Top Header with Slide-Over History Drawer trigger
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(CircleShape)
                                .background(glassFill)
                                .border(1.dp, glassBorder, CircleShape)
                                .clickable { handleBackNavigation() },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ChevronLeft,
                                contentDescription = if (activeSubMode != ChatStudioMode.AUTO || selectedModeTab == AgentModeTab.VOICE) "Back to Chat" else "Back",
                                tint = colors.primaryText,
                                modifier = Modifier.size(22.dp)
                            )
                        }

                        if (selectedModeTab == AgentModeTab.CHAT) {
                            ChatActionIcon(Icons.Rounded.Menu, "Chat history", {
                                drawerScope.launch { drawerState.open() }
                            })
                        }
                    }

                if (selectedModeTab == AgentModeTab.CHAT) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = if (activeSubMode == ChatStudioMode.AUTO) "TuneMind AI" else activeSubMode.label,
                                color = colors.primaryText,
                                fontSize = 15.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = 0.2.sp
                            )
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(primaryAccent)
                            )
                        }
                        Text(
                            text = if (activeSubMode == ChatStudioMode.AUTO) "${colors.activePalette.name} · ${colors.musicMood.label}"
                            else "Tap ‹ to return to Chat",
                            color = colors.textMuted,
                            fontSize = 10.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                } else {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(activeAccent)
                        )
                        Text(
                            text = "Voice Mode",
                            color = colors.primaryText,
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                if (selectedModeTab == AgentModeTab.CHAT) {
                    ChatActionIcon(Icons.Rounded.Edit, "New chat", {
                        chatManager?.selectChatMode(ChatStudioMode.AUTO.key)
                        onClearChat()
                    })
                } else {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(glassFill)
                            .border(1.dp, glassBorder, CircleShape)
                            .clickable {
                                onStopVoice()
                                onSelectModeTab(AgentModeTab.CHAT)
                            }
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ChatBubbleOutline,
                            contentDescription = null,
                            tint = primaryAccent,
                            modifier = Modifier.size(15.dp)
                        )
                        Text(
                            text = "Chat",
                            color = colors.primaryText,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }

            journey?.let {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(it.title, color = colors.primaryText, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        val track = it.nextTrack
                        Text(
                            when {
                                track == null -> "Journey finished"
                                journeyPlaying -> "Playing · ${track.title}"
                                else -> "${it.position + 1} of ${it.tracks.size} · ${track.title}"
                            },
                            color = colors.secondaryText, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (it.nextTrack != null) {
                        if (!journeyPlaying) TextButton(onClick = onResumeJourney) { Text(journeyPlayLabel) }
                        TextButton(onClick = onAdvanceJourney) { Text("Next") }
                    }
                }
            }
            if (selectedModeTab == AgentModeTab.CHAT) {
                chatScreenState.SaveableStateProvider(activeThreadId) {
                    AgentChatTabContent(
                        onOpenSongDetective = onOpenSongDetective,
                        onOpenArtistRadar = { artistRadarOpen = true },
                        messages = chatMessages,
                        thinkingSteps = thinkingSteps,
                        agentState = agentState,
                        currentTrackName = currentTrackName,
                        artistName = artistName,
                        currentTrackPlayerLabel = currentTrackPlayerLabel,
                        defaultPlayerName = defaultPlayerName,
                        onSendMessage = onSendChatMessage,
                        onSwitchToVoice = {
                            if (activeSubMode == ChatStudioMode.LYRICS) {
                                chatManager?.selectChatMode(ChatStudioMode.AUTO.key)
                            }
                            onSelectModeTab(AgentModeTab.VOICE)
                        },
                        onPlayTrack = onPlayChatTrack,
                        onOpenPlaylists = onOpenPlaylists,
                        onInspectUniversalCard = onInspectUniversalCard,
                        savedTrackKeys = savedTrackKeys,
                        onSaveTrack = onSaveChatTrack,
                        onSaveJourney = onSaveJourney,
                        chatManager = chatManager,
                        activeThread = savedThreads.firstOrNull { it.id == activeThreadId },
                        threadKey = activeThreadId,
                        modifier = Modifier.weight(1f)
                    )
                }
            } else {
                // ── IMMERSIVE LIVE VOICE COMPANION (ADAPTIVE THEME) ──
                val context = LocalContext.current
                val canHearVoice = agentState == AgentState.LISTENING && (realtimePhase == null || isRealtimeMicCapturing)
                val stateLabel = when {
                    hasPendingApproval && canHearVoice -> "Say \"Yes\" or \"Skip\""
                    hasPendingApproval -> "Waiting for approval"
                    realtimePhase == com.tunemind.app.domain.voice.RealtimePhase.CONNECTING ->
                        if (isRealtimeMicCapturing) "Mic on · Connecting to TuneMind…" else "Connecting to TuneMind…"
                    realtimePhase == com.tunemind.app.domain.voice.RealtimePhase.WAKING -> "Starting TuneMind’s server…"
                    realtimePhase == com.tunemind.app.domain.voice.RealtimePhase.RECONNECTING -> "Reconnecting…"
                    realtimePhase == com.tunemind.app.domain.voice.RealtimePhase.MUSIC_FOLLOW_UP -> "Music playing · Tap to end Voice"
                    realtimePhase == com.tunemind.app.domain.voice.RealtimePhase.LISTENING -> if (canHearVoice) "Listening…" else "Starting microphone…"
                    realtimePhase == com.tunemind.app.domain.voice.RealtimePhase.THINKING_CALLING_TOOLS ->
                        activeToolStatus.ifBlank { "Preparing a reply…" }
                    realtimePhase == com.tunemind.app.domain.voice.RealtimePhase.SPEAKING -> "TuneMind speaking"
                    realtimePhase == com.tunemind.app.domain.voice.RealtimePhase.ERROR -> "Tap orb to retry"
                    agentState == AgentState.LISTENING -> "Listening…"
                    agentState == AgentState.THINKING -> "Preparing a reply…"
                    agentState == AgentState.SPEAKING -> "TuneMind speaking"
                    agentState == AgentState.ERROR -> "Tap orb to retry"
                    else -> "Tap orb to talk"
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Spacer(modifier = Modifier.height(6.dp))

                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        val orbInteraction = remember { MutableInteractionSource() }
                        Box(
                            modifier = Modifier
                                .size(236.dp)
                                .tactilePressScale(orbInteraction, pressedScale = 0.96f)
                                .clickable(
                                    interactionSource = orbInteraction,
                                    indication = null,
                                    onClick = {
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        onOrbTapped()
                                    }
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .clip(CircleShape)
                                    .border(1.dp, primaryAccent.copy(alpha = 0.22f), CircleShape)
                            )
                            Box(
                                modifier = Modifier
                                    .size(196.dp)
                                    .clip(CircleShape)
                                    .border(1.dp, secondaryAccent.copy(alpha = 0.30f), CircleShape)
                            )
                            TuneMindLivingOrb(
                                agentState = if (agentState == AgentState.LISTENING && !canHearVoice) AgentState.IDLE else agentState,
                                isMusicPlaying = isMusicPlaying,
                                hasPendingApproval = hasPendingApproval,
                                energy = energy,
                                primaryAccent = activeAccent,
                                secondaryAccent = secondaryAccent,
                                isActive = isOrbActive,
                                modifier = Modifier.size(176.dp)
                            )
                        }

                        Spacer(modifier = Modifier.height(18.dp))

                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                            modifier = Modifier
                                .semantics { liveRegion = LiveRegionMode.Polite }
                                .clip(CircleShape)
                                .background(glassFill)
                                .border(1.dp, glassBorder, CircleShape)
                                .padding(horizontal = 12.dp, vertical = 5.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(activeAccent)
                            )
                            Text(
                                text = stateLabel,
                                color = colors.accentLight,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }

                        Spacer(modifier = Modifier.height(14.dp))

                        // Live Tool Activity Indicator (shows tools working cleanly — NO raw spoken scripts!)
                        androidx.compose.animation.AnimatedVisibility(
                            visible = voiceToolSteps.isNotEmpty()
                        ) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier
                                    .widthIn(max = 310.dp)
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(glassFill)
                                    .border(1.dp, glassBorder, RoundedCornerShape(16.dp))
                                    .padding(horizontal = 14.dp, vertical = 10.dp)
                            ) {
                                voiceToolSteps.forEach { step ->
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        if (step.isDone) {
                                            Icon(
                                                imageVector = Icons.Rounded.CheckCircle,
                                                contentDescription = null,
                                                tint = primaryAccent,
                                                modifier = Modifier.size(14.dp)
                                            )
                                        } else {
                                            CircularProgressIndicator(
                                                color = primaryAccent,
                                                strokeWidth = 1.8.dp,
                                                modifier = Modifier.size(13.dp)
                                            )
                                        }
                                        Text(
                                            text = if (step.isDone) step.label.removeSuffix("…") else step.label,
                                            color = if (step.isDone) colors.secondaryText else colors.primaryText,
                                            fontSize = 12.5.sp,
                                            fontWeight = if (step.isDone) FontWeight.Normal else FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }

                        // Only show non-script status prompts when idle, error, or playback handoff — never raw conversation transcripts
                        val isVoiceError = realtimePhase == com.tunemind.app.domain.voice.RealtimePhase.ERROR ||
                            agentState == AgentState.ERROR
                        val showStatusPrompt = voiceToolSteps.isEmpty() &&
                            voiceStatus.isNotBlank() &&
                            voiceStatus != stateLabel &&
                            (realtimePhase == null ||
                                realtimePhase == com.tunemind.app.domain.voice.RealtimePhase.IDLE ||
                                realtimePhase == com.tunemind.app.domain.voice.RealtimePhase.ERROR ||
                                realtimePhase == com.tunemind.app.domain.voice.RealtimePhase.MUSIC_FOLLOW_UP)
                        if (showStatusPrompt) {
                            Spacer(modifier = Modifier.height(8.dp))
                            if (isVoiceError) {
                                val cleanVoiceError = remember(voiceStatus) {
                                    val lower = voiceStatus.lowercase()
                                    if (lower.contains("exception") || lower.contains("websocket") || lower.contains("http 5")) {
                                        "Voice session was interrupted. Tap the orb to reconnect."
                                    } else {
                                        voiceStatus
                                    }
                                }
                                Row(
                                    modifier = Modifier
                                        .widthIn(max = 320.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(colors.error.copy(alpha = 0.12f))
                                        .border(1.dp, colors.error.copy(alpha = 0.28f), RoundedCornerShape(14.dp))
                                        .padding(horizontal = 14.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.ErrorOutline,
                                        contentDescription = null,
                                        tint = colors.error,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = cleanVoiceError,
                                        color = colors.primaryText.copy(alpha = 0.92f),
                                        fontSize = 13.sp,
                                        lineHeight = 18.sp,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            } else {
                                Text(
                                    text = voiceStatus,
                                    color = colors.secondaryText,
                                    fontSize = 14.sp,
                                    lineHeight = 20.sp,
                                    textAlign = TextAlign.Center,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.widthIn(max = 310.dp)
                                )
                            }
                        }
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(bottom = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        val foundCardTrack = pendingProposedTrack?.let {
                            com.tunemind.app.domain.execution.PlaylistTrackInput(
                                title = it.title,
                                artist = it.artist,
                                spotify_uri = it.spotifyUri,
                                track_id = it.trackId
                            )
                        } ?: chatMessages.lastOrNull { !it.isUser && it.tracks.isNotEmpty() }?.tracks?.firstOrNull()

                        if (foundCardTrack != null) {
                            val foundMedia = rememberResolvedTrackMedia(
                                title = foundCardTrack.title,
                                artist = foundCardTrack.artist,
                                spotifyUri = foundCardTrack.spotify_uri,
                                fallbackAlbumArtUrl = foundCardTrack.album_art_url
                            )
                            val artUrl = foundCardTrack.album_art_url?.takeIf { it.isNotBlank() }
                                ?: foundMedia.albumArtUrl
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(20.dp))
                                    .background(glassFill)
                                    .border(1.dp, glassBorder, RoundedCornerShape(20.dp))
                                    .padding(horizontal = 12.dp, vertical = 10.dp)
                            ) {
                                if (!artUrl.isNullOrBlank()) {
                                    AsyncImage(
                                        model = ImageRequest.Builder(context)
                                            .data(artUrl)
                                            .size(120)
                                            .build(),
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .size(40.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                    )
                                } else {
                                    Box(
                                        modifier = Modifier
                                            .size(40.dp)
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(colors.elevatedSurface),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.MusicNote,
                                            contentDescription = null,
                                            tint = primaryAccent,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }

                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = if (pendingProposedTrack != null) "Ready to Play" else "Found Track",
                                        color = colors.accentLight,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                    Text(
                                        text = listOfNotNull(
                                            foundCardTrack.title,
                                            foundCardTrack.artist.takeIf { it.isNotBlank() }
                                        ).joinToString(" · "),
                                        color = colors.primaryText,
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                Box(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(primaryAccent)
                                        .clickable {
                                            if (pendingProposedTrack != null) {
                                                onApproveProposedTrack()
                                            } else {
                                                onPlayChatTrack(foundCardTrack)
                                            }
                                        }
                                        .padding(horizontal = 14.dp, vertical = 8.dp)
                                ) {
                                    Text(
                                        text = if (pendingProposedTrack != null) "Play" else "Open in App",
                                        color = onPrimaryAccent,
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }

                        // Minimalist 3-Button Voice Control Dock
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(22.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .background(colors.error.copy(alpha = 0.14f))
                                    .border(1.dp, colors.error.copy(alpha = 0.30f), CircleShape)
                                    .clickable {
                                        onStopVoice()
                                        onSelectModeTab(AgentModeTab.CHAT)
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "End voice and return to chat",
                                    tint = colors.error,
                                    modifier = Modifier.size(21.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
        }
    }

    if (artistRadarOpen) {
        val suggested = remember(artistName, chatMessages) {
            buildList {
                artistName?.takeIf { it.isNotBlank() && !it.equals("Unknown Artist", ignoreCase = true) }?.let { add(it) }
                chatMessages.asReversed().flatMap { it.tracks }.map { it.artist }
                    .filter { it.isNotBlank() && !it.equals("Unknown Artist", ignoreCase = true) }
                    .forEach { if (none { ex -> ex.equals(it, ignoreCase = true) }) add(it) }
                listOf("Burna Boy", "Sauti Sol", "Nyashinski", "Tyla", "Diamond Platnumz", "Drake")
                    .forEach { if (none { ex -> ex.equals(it, ignoreCase = true) }) add(it) }
            }.take(8)
        }
        ArtistRadarModalSheet(
            suggestedArtists = suggested,
            onDismiss = { artistRadarOpen = false },
            onRunIdolsBriefing = { artists ->
                chatManager?.selectChatMode("news")
                onSelectModeTab(AgentModeTab.CHAT)
                onSendChatMessage(
                    "Give me a dated Artist Radar briefing on ${artists.take(5).joinToString(", ")}: latest releases, breaking music news, tours, and trending songs with primary sources."
                )
            }
        )
    }
}

@Composable
private fun ChatHistoryDrawerSheet(
    savedThreads: List<com.tunemind.app.data.local.ChatThreadRecord>,
    chatManager: com.tunemind.app.domain.voice.AgentVoiceManager?,
    accountLabel: String?,
    activeThreadId: String,
    onStartNewChat: () -> Unit,
    onSelectThread: (String) -> Unit,
    onDeleteThread: (String) -> Unit,
    onClose: () -> Unit
) {
    val colors = LocalAdaptiveTheme.current
    val primaryAccent = colors.primaryAccent
    val glassBorder = colors.border.copy(alpha = 0.45f)
    val legacy = chatManager?.importableChats?.collectAsState()?.value.orEmpty()
    val status = chatManager?.chatSyncStatus?.collectAsState()?.value.orEmpty()
    val settings = chatManager?.chatPreferences?.collectAsState()?.value
    var search by remember { mutableStateOf("") }
    var importing by remember(accountLabel) { mutableStateOf(false) }
    var selected by remember(accountLabel) { mutableStateOf(emptySet<String>()) }
    var deleting by remember { mutableStateOf<com.tunemind.app.data.local.ChatThreadRecord?>(null) }
    var renaming by remember { mutableStateOf<com.tunemind.app.data.local.ChatThreadRecord?>(null) }
    var titleDraft by remember { mutableStateOf("") }
    var privacyOpen by remember(accountLabel) { mutableStateOf(false) }
    var deleteConfirmation by remember(accountLabel) { mutableStateOf<String?>(null) }
    var exportContent by remember(accountLabel) { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val actionScope = rememberCoroutineScope()
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val data = exportContent
        exportContent = null
        if (uri != null && data != null) actionScope.launch(Dispatchers.IO) {
            runCatching { context.contentResolver.openOutputStream(uri)?.use { it.write(data.toByteArray()) } }
                .onFailure {
                    withContext(Dispatchers.Main) {
                        android.widget.Toast.makeText(context, "Could not save the Chat export.", android.widget.Toast.LENGTH_SHORT).show()
                    }
                }
        }
    }
    val visibleThreads = savedThreads.filter { it.title.contains(search.trim(), ignoreCase = true) }

    if (privacyOpen && accountLabel != null && chatManager != null) {
        StudioFeaturePage("Chat data and privacy", onBack = { privacyOpen = false }) {
            Text("Your chats sync to $accountLabel. TuneMind sends conversation context to its AI provider to generate replies.", color = colors.secondaryText)
            Button(onClick = {
                chatManager.exportChatHistory {
                    exportContent = it
                    export.launch("tunemind-chat-history.json")
                }
            }) { Text("Export chats") }
            TextButton(onClick = { privacyOpen = false; deleteConfirmation = "" }) {
                Text("Delete chat history", color = colors.error)
            }
        }
    }
    deleteConfirmation?.let { typed ->
        com.tunemind.app.ui.components.StudioActionPage(
            onDismissRequest = { deleteConfirmation = null },
            title = { Text("Delete all Chat conversations?") },
            text = {
                Column {
                    Text("This permanently deletes the conversations saved in $accountLabel. Type DELETE to confirm.")
                    OutlinedTextField(typed, { deleteConfirmation = it }, singleLine = true)
                }
            },
            confirmButton = { TextButton(enabled = typed == "DELETE", onClick = {
                deleteConfirmation = null
                chatManager?.clearAccountChatHistory()
            }) { Text("Delete history") } },
            dismissButton = { TextButton(onClick = { deleteConfirmation = null }) { Text("Cancel") } }
        )
    }
    if (importing && accountLabel != null) {
        StudioFeaturePage("Import chats", onBack = { importing = false }) {
            Text("Select conversations to import into $accountLabel.", color = colors.secondaryText)
            Button(enabled = selected.isNotEmpty(), onClick = {
                chatManager?.importChatHistory(selected)
                importing = false
            }) { Text("Import selected (${selected.size})") }
            Column {
                legacy.forEach { thread ->
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(thread.id in selected, onCheckedChange = { checked ->
                            selected = if (checked) selected + thread.id else selected - thread.id
                        })
                        Text(thread.title, color = colors.primaryText)
                    }
                }
            }
        }
    }
    deleting?.let { thread ->
        com.tunemind.app.ui.components.StudioActionPage(
            onDismissRequest = { deleting = null },
            title = { Text("Delete conversation?") },
            text = { Text(thread.title) },
            confirmButton = { TextButton(onClick = { onDeleteThread(thread.id); deleting = null }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { deleting = null }) { Text("Cancel") } }
        )
    }
    renaming?.let { thread ->
        com.tunemind.app.ui.components.StudioActionPage(
            onDismissRequest = { renaming = null },
            title = { Text("Rename conversation") },
            text = { OutlinedTextField(titleDraft, { titleDraft = it.take(80) }, singleLine = true) },
            confirmButton = {
                TextButton(enabled = titleDraft.isNotBlank(), onClick = {
                    chatManager?.renameChatThread(thread.id, titleDraft)
                    renaming = null
                }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { renaming = null }) { Text("Cancel") } }
        )
    }

    ModalDrawerSheet(
        drawerContainerColor = colors.recessedBackground,
        drawerContentColor = colors.primaryText,
        modifier = Modifier
            .widthIn(max = 304.dp)
            .fillMaxHeight()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.History,
                        contentDescription = null,
                        tint = primaryAccent,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Conversations",
                        color = colors.primaryText,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                IconButton(onClick = onClose, modifier = Modifier.size(32.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close drawer",
                        tint = colors.secondaryText,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(primaryAccent.copy(alpha = 0.16f))
                    .border(1.dp, primaryAccent.copy(alpha = 0.34f), RoundedCornerShape(14.dp))
                    .clickable { onStartNewChat() }
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = null,
                    tint = primaryAccent,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = "New chat",
                    color = colors.primaryText,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }

            if (accountLabel != null) {
                OutlinedTextField(
                    value = search, onValueChange = { search = it }, singleLine = true,
                    label = { Text("Search conversations") }, modifier = Modifier.fillMaxWidth()
                )
                if (legacy.isNotEmpty()) {
                    TextButton(onClick = { selected = emptySet(); importing = true }) { Text("Import chats from this device") }
                }
                if (status.isNotBlank()) {
                    TextButton(onClick = { chatManager?.refreshChatHistory() }) { Text("Retry Chat sync") }
                    Text(status, fontSize = 12.sp)
                }
                if (settings != null) {
                    TextButton(onClick = { chatManager?.updateChatPreferences(settings.copy(showActivity = !settings.showActivity)) }) {
                        Text(if (settings.showActivity) "Hide tool activity" else "Show tool activity")
                    }
                    TextButton(onClick = { chatManager?.updateChatPreferences(settings.copy(showSummary = !settings.showSummary)) }) {
                        Text(if (settings.showSummary) "Hide approach summaries" else "Show approach summaries")
                    }
                }
                TextButton(onClick = { privacyOpen = true }) { Text("Chat privacy") }
            }

            if (visibleThreads.isEmpty()) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = when {
                            accountLabel == null -> "Sign in to TuneMind to keep your conversations across devices."
                            search.isNotBlank() -> "No matching conversations."
                            else -> "Your TuneMind conversations appear here."
                        },
                        color = colors.textMuted,
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                }
            } else {
                val now = System.currentTimeMillis()
                val dayMs = 24L * 60L * 60L * 1000L
                val startOfToday = now - (now % dayMs)
                val today = visibleThreads.filter { it.updatedAtMs >= startOfToday }
                val yesterday = visibleThreads.filter { it.updatedAtMs in (startOfToday - dayMs) until startOfToday }
                val earlier = visibleThreads.filter { it.updatedAtMs < startOfToday - dayMs }
                val sections = listOf(
                    "Today" to today,
                    "Yesterday" to yesterday,
                    "Earlier" to earlier
                ).filter { it.second.isNotEmpty() }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    sections.forEach { (sectionLabel, items) ->
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = sectionLabel,
                                color = colors.textMuted,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                letterSpacing = 0.4.sp,
                                modifier = Modifier.padding(horizontal = 6.dp)
                            )
                            items.forEach { thread ->
                                val isActive = thread.id == activeThreadId
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(
                                            if (isActive) primaryAccent.copy(alpha = 0.14f)
                                            else colors.cardSurface.copy(alpha = 0.45f)
                                        )
                                        .border(
                                            width = if (isActive) 1.dp else 0.75.dp,
                                            color = if (isActive) primaryAccent.copy(alpha = 0.42f) else glassBorder,
                                            shape = RoundedCornerShape(12.dp)
                                        )
                                        .clickable { onSelectThread(thread.id) }
                                        .padding(start = 12.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = thread.title,
                                            color = colors.primaryText,
                                            fontSize = 13.sp,
                                            fontWeight = if (isActive) FontWeight.SemiBold else FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${thread.messages.size} message${if (thread.messages.size == 1) "" else "s"}",
                                            color = colors.textMuted,
                                            fontSize = 11.sp
                                        )
                                    }
                                    if (chatManager != null) {
                                        TextButton(onClick = { titleDraft = thread.title; renaming = thread }) { Text("Rename") }
                                    }
                                    IconButton(
                                        onClick = { deleting = thread },
                                        modifier = Modifier.size(28.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.DeleteOutline,
                                            contentDescription = "Delete conversation",
                                            tint = colors.textMuted,
                                            modifier = Modifier.size(16.dp)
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
}

@Composable
private fun SuggestedMixCard(
    capsule: DopamineCapsuleState,
    accentColor: Color,
    onClick: () -> Unit
) {
    val colors = LocalAdaptiveTheme.current
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .clickable { onClick() }
                .padding(vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                val formattedSlot = capsule.slotLabel
                    .trim()
                    .lowercase()
                    .split(Regex("\\s+"))
                    .joinToString(" ") { word ->
                        word.replaceFirstChar { it.uppercase() }
                    }
                    .replace("Receptivity", "Mix", ignoreCase = true)
                    .let { if (it.endsWith("Mix", ignoreCase = true)) it else "$it Mix" }
                Text(
                    text = "$formattedSlot · ${capsule.tracks.size} tracks",
                    color = accentColor,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    text = capsule.tracks.take(3).joinToString(" · ") { it.title },
                    color = colors.primaryText.copy(alpha = 0.90f),
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.width(12.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(999.dp))
                    .background(accentColor.copy(alpha = 0.16f))
                    .padding(horizontal = 12.dp, vertical = 7.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = "Play",
                    color = colors.primaryText,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(0.5.dp)
                .background(colors.border.copy(alpha = 0.35f))
        )
    }
}

@Composable
private fun TuneMindLivingOrb(
    agentState: AgentState,
    isMusicPlaying: Boolean,
    hasPendingApproval: Boolean,
    energy: Float,
    primaryAccent: Color,
    secondaryAccent: Color,
    isActive: Boolean = true,
    modifier: Modifier = Modifier
) {
    val wavePhaseState: State<Float>
    val breathScaleState: State<Float>
    val rippleProgressState: State<Float>
    val swirlAngleState: State<Float>
    val reduceMotion = rememberReducedMotion()
    val animate = isActive && !reduceMotion && (isMusicPlaying || hasPendingApproval ||
        agentState == AgentState.LISTENING || agentState == AgentState.THINKING || agentState == AgentState.SPEAKING)
    if (animate) {
        val infiniteTransition = rememberInfiniteTransition(label = "living_orb")

        wavePhaseState = infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = (2f * PI).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(
                    durationMillis = when (agentState) {
                        AgentState.SPEAKING -> 1100
                        AgentState.LISTENING -> 1400
                        AgentState.THINKING -> 1700
                        else -> if (isMusicPlaying) 1900 else 3600
                    },
                    easing = LinearEasing
                ),
                repeatMode = RepeatMode.Restart
            ),
            label = "orb_wave_phase"
        )

        breathScaleState = infiniteTransition.animateFloat(
            initialValue = 0.95f,
            targetValue = when (agentState) {
                AgentState.SPEAKING -> 1.09f
                AgentState.LISTENING -> 1.07f
                AgentState.THINKING -> 1.03f
                else -> if (isMusicPlaying) 1.05f else 1.02f
            },
            animationSpec = infiniteRepeatable(
                animation = tween(
                    durationMillis = when (agentState) {
                        AgentState.SPEAKING -> 520
                        AgentState.LISTENING -> 780
                        AgentState.THINKING -> 1150
                        else -> if (isMusicPlaying) 880 else 2400
                    },
                    easing = FastOutSlowInEasing
                ),
                repeatMode = RepeatMode.Reverse
            ),
            label = "orb_breath"
        )

        rippleProgressState = infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = 1f,
            animationSpec = infiniteRepeatable(
                animation = tween(
                    durationMillis = if (agentState == AgentState.LISTENING) 1500 else 2200,
                    easing = FastOutSlowInEasing
                ),
                repeatMode = RepeatMode.Restart
            ),
            label = "orb_ripple"
        )

        swirlAngleState = infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(
                    durationMillis = if (agentState == AgentState.THINKING) 2800 else 12000,
                    easing = LinearEasing
                ),
                repeatMode = RepeatMode.Restart
            ),
            label = "orb_swirl"
        )
    } else {
        wavePhaseState = remember { mutableFloatStateOf(0f) }
        breathScaleState = remember { mutableFloatStateOf(1f) }
        rippleProgressState = remember { mutableFloatStateOf(0f) }
        swirlAngleState = remember { mutableFloatStateOf(0f) }
    }

    val tickCount = 36
    val tickCos = remember {
        FloatArray(tickCount) { t -> cos((t.toFloat() / tickCount) * (2f * PI).toFloat()) }
    }
    val tickSin = remember {
        FloatArray(tickCount) { t -> sin((t.toFloat() / tickCount) * (2f * PI).toFloat()) }
    }
    val sampleCount = 48
    val sampleThetas = remember {
        FloatArray(sampleCount + 1) { i -> (i.toFloat() / sampleCount) * (2f * PI).toFloat() }
    }
    val sampleCos1 = remember { FloatArray(sampleCount + 1) { i -> cos(sampleThetas[i]) } }
    val sampleSin1 = remember { FloatArray(sampleCount + 1) { i -> sin(sampleThetas[i]) } }
    val sampleCos2 = remember { FloatArray(sampleCount + 1) { i -> cos(sampleThetas[i] * 2f) } }
    val sampleSin2 = remember { FloatArray(sampleCount + 1) { i -> sin(sampleThetas[i] * 2f) } }
    val sampleCos3 = remember { FloatArray(sampleCount + 1) { i -> cos(sampleThetas[i] * 3f) } }
    val sampleSin3 = remember { FloatArray(sampleCount + 1) { i -> sin(sampleThetas[i] * 3f) } }
    val sampleCos4 = remember { FloatArray(sampleCount + 1) { i -> cos(sampleThetas[i] * 4f) } }
    val sampleSin4 = remember { FloatArray(sampleCount + 1) { i -> sin(sampleThetas[i] * 4f) } }
    val sampleCos5 = remember { FloatArray(sampleCount + 1) { i -> cos(sampleThetas[i] * 5f) } }
    val sampleSin5 = remember { FloatArray(sampleCount + 1) { i -> sin(sampleThetas[i] * 5f) } }

    val orbPath = remember { Path() }
    val innerVoicePath = remember { Path() }

    val luminousWhite = Color.White
    val haloAlpha = when {
        agentState == AgentState.SPEAKING -> 0.28f
        agentState == AgentState.LISTENING -> 0.24f
        agentState == AgentState.THINKING -> 0.22f
        isMusicPlaying -> 0.20f
        else -> 0.12f
    }
    val haloColors = remember(primaryAccent, secondaryAccent, haloAlpha) {
        listOf(
            primaryAccent.copy(alpha = haloAlpha),
            secondaryAccent.copy(alpha = haloAlpha * 0.45f),
            Color.Transparent
        )
    }
    val recessedBg = LocalAdaptiveTheme.current.recessedBackground
    val coreColors = remember(primaryAccent, secondaryAccent, recessedBg) {
        val coreTop = lerp(luminousWhite, primaryAccent, 0.42f)
        val coreDeep = lerp(secondaryAccent, recessedBg, 0.55f)
        listOf(
            coreTop.copy(alpha = 0.96f),
            primaryAccent.copy(alpha = 0.88f),
            coreDeep.copy(alpha = 0.94f)
        )
    }
    val cloudColors = remember(secondaryAccent, agentState) {
        listOf(
            luminousWhite.copy(alpha = if (agentState == AgentState.SPEAKING) 0.48f else 0.30f),
            secondaryAccent.copy(alpha = 0.24f),
            Color.Transparent
        )
    }
    val thinkingOuterColors = remember(primaryAccent) {
        listOf(
            Color.Transparent,
            luminousWhite.copy(alpha = 0.88f),
            primaryAccent.copy(alpha = 0.55f),
            Color.Transparent
        )
    }
    val thinkingInnerColors = remember(secondaryAccent) {
        listOf(
            Color.Transparent,
            secondaryAccent.copy(alpha = 0.82f),
            luminousWhite.copy(alpha = 0.45f),
            Color.Transparent
        )
    }
    val idleArcColors = remember(primaryAccent, secondaryAccent, isMusicPlaying) {
        listOf(
            Color.Transparent,
            primaryAccent.copy(alpha = if (isMusicPlaying) 0.65f else 0.35f),
            secondaryAccent.copy(alpha = if (isMusicPlaying) 0.45f else 0.22f),
            Color.Transparent
        )
    }
    val rimBrush = remember(primaryAccent) {
        Brush.linearGradient(
            colors = listOf(
                luminousWhite.copy(alpha = 0.55f),
                primaryAccent.copy(alpha = 0.35f),
                Color.Transparent
            )
        )
    }

    Spacer(
        modifier = modifier.drawWithCache {
            val center = Offset(size.width / 2f, size.height / 2f)
            val nominalRadius = (size.minDimension * 0.285f).coerceAtLeast(1f)
            val haloBrush = Brush.radialGradient(
                colors = haloColors,
                center = center,
                radius = nominalRadius * 2.25f
            )
            val coreBrush = Brush.radialGradient(
                colors = coreColors,
                center = Offset(center.x - nominalRadius * 0.24f, center.y - nominalRadius * 0.28f),
                radius = nominalRadius * 1.45f
            )
            val cloudBrush = Brush.radialGradient(
                colors = cloudColors,
                center = Offset.Zero,
                radius = nominalRadius * 0.78f
            )
            val thinkingOuterBrush = Brush.sweepGradient(
                colors = thinkingOuterColors,
                center = center
            )
            val thinkingInnerBrush = Brush.sweepGradient(
                colors = thinkingInnerColors,
                center = center
            )
            val idleArcBrush = Brush.sweepGradient(
                colors = idleArcColors,
                center = center
            )
            val dialRadiusInner = size.minDimension * 0.39f
            val majorTickLen = 7.dp.toPx()
            val minorTickLen = 3.5.dp.toPx()
            val majorStrokeWidth = 1.4.dp.toPx()
            val minorStrokeWidth = 1.dp.toPx()
            val tickStarts = Array(tickCount) { t ->
                Offset(center.x + dialRadiusInner * tickCos[t], center.y + dialRadiusInner * tickSin[t])
            }
            val tickEnds = Array(tickCount) { t ->
                val len = if (t % 3 == 0) majorTickLen else minorTickLen
                Offset(center.x + (dialRadiusInner + len) * tickCos[t], center.y + (dialRadiusInner + len) * tickSin[t])
            }
            val thinkOuterStroke = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round)
            val thinkInnerStroke = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round)
            val voiceStroke = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
            val listenStroke = Stroke(width = 2.dp.toPx())
            val rippleStroke = Stroke(width = 1.8.dp.toPx())
            val idleArcStroke = Stroke(width = if (isMusicPlaying) 2.dp.toPx() else 1.4.dp.toPx(), cap = StrokeCap.Round)
            val rimStroke = Stroke(width = 1.4.dp.toPx())

            onDrawBehind {
                val wavePhase = wavePhaseState.value
                val breathScale = breathScaleState.value
                val rippleProgress = rippleProgressState.value
                val swirlAngle = swirlAngleState.value
                val baseRadius = nominalRadius * breathScale

                drawCircle(
                    brush = haloBrush,
                    radius = baseRadius * 2.15f,
                    center = center
                )

                val cosWave = cos(wavePhase)
                val sinWave = sin(wavePhase)
                val cosWave2 = cos(wavePhase * 2f)
                val sinWave2 = sin(wavePhase * 2f)
                val sinWave3 = sin(wavePhase * 3f)
                val cosWave3 = cos(wavePhase * 3f)

                for (t in 0 until tickCount) {
                    val isMajor = t % 3 == 0
                    val c = tickCos[t]
                    val s = tickSin[t]
                    val tickAlpha = when {
                        agentState != AgentState.IDLE || isMusicPlaying -> {
                            val angleSin2 = 2f * s * c
                            val angleCos2 = c * c - s * s
                            val pulseWave = 0.5f + 0.5f * (angleSin2 * cosWave - angleCos2 * sinWave)
                            if (agentState != AgentState.IDLE) 0.18f + 0.32f * pulseWave else 0.14f + 0.22f * pulseWave
                        }
                        isMajor -> 0.22f
                        else -> 0.10f
                    }
                    drawLine(
                        color = (if (isMajor) primaryAccent else Color.White).copy(alpha = tickAlpha),
                        start = tickStarts[t],
                        end = tickEnds[t],
                        strokeWidth = if (isMajor) majorStrokeWidth else minorStrokeWidth,
                        cap = StrokeCap.Round
                    )
                }

                if (agentState == AgentState.LISTENING || isMusicPlaying || hasPendingApproval) {
                    for (ringIdx in 0..1) {
                        val p = (rippleProgress + ringIdx * 0.5f) % 1f
                        val r = baseRadius * (1.06f + p * 0.62f)
                        val alpha = (1f - p) * if (agentState == AgentState.LISTENING) 0.48f else 0.26f
                        drawCircle(
                            color = primaryAccent.copy(alpha = alpha),
                            radius = r,
                            center = center,
                            style = rippleStroke
                        )
                    }
                }

                val wobbleAmp = when (agentState) {
                    AgentState.SPEAKING -> baseRadius * 0.085f
                    AgentState.LISTENING -> baseRadius * 0.048f
                    AgentState.THINKING -> baseRadius * 0.032f
                    else -> if (isMusicPlaying) baseRadius * (0.034f * energy.coerceIn(0.6f, 1.1f)) else baseRadius * 0.012f
                }

                orbPath.rewind()
                for (i in 0..sampleCount) {
                    val c1 = sampleCos1[i]
                    val s1 = sampleSin1[i]
                    val c2 = sampleCos2[i]
                    val s2 = sampleSin2[i]
                    val c3 = sampleCos3[i]
                    val s3 = sampleSin3[i]
                    val harmonic = when (agentState) {
                        AgentState.SPEAKING -> {
                            val sin3p2 = s3 * cosWave2 + c3 * sinWave2
                            val cos5 = sampleCos5[i]
                            val sin5m3 = sampleSin5[i] * cosWave3 - cos5 * sinWave3
                            val cos2p1 = c2 * cosWave - s2 * sinWave
                            0.55f * sin3p2 + 0.35f * sin5m3 + 0.20f * cos2p1
                        }
                        AgentState.THINKING -> {
                            val sin2p1 = s2 * cosWave + c2 * sinWave
                            val sin4 = sampleSin4[i]
                            val cos4m2 = sampleCos4[i] * cosWave2 + sin4 * sinWave2
                            0.65f * sin2p1 + 0.35f * cos4m2
                        }
                        else -> {
                            val sin3p1 = s3 * cosWave + c3 * sinWave
                            val cos2m1 = c2 * cosWave + s2 * sinWave
                            0.70f * sin3p1 + 0.30f * cos2m1
                        }
                    }
                    val r = baseRadius + wobbleAmp * harmonic
                    val x = center.x + r * c1
                    val y = center.y + r * s1
                    if (i == 0) orbPath.moveTo(x, y) else orbPath.lineTo(x, y)
                }
                orbPath.close()

                drawPath(
                    path = orbPath,
                    brush = coreBrush
                )

                val cloudCenterX = center.x + sinWave * baseRadius * 0.16f
                val cloudCenterY = center.y + cos(wavePhase * 0.8f) * baseRadius * 0.14f
                translate(left = cloudCenterX, top = cloudCenterY) {
                    drawCircle(
                        brush = cloudBrush,
                        radius = baseRadius * 0.78f,
                        center = Offset.Zero
                    )
                }

                when (agentState) {
                    AgentState.THINKING -> {
                        rotate(degrees = swirlAngle, pivot = center) {
                            drawOval(
                                brush = thinkingOuterBrush,
                                topLeft = Offset(center.x - baseRadius * 0.78f, center.y - baseRadius * 0.36f),
                                size = Size(baseRadius * 1.56f, baseRadius * 0.72f),
                                style = thinkOuterStroke
                            )
                        }
                        rotate(degrees = -swirlAngle * 1.3f + 60f, pivot = center) {
                            drawOval(
                                brush = thinkingInnerBrush,
                                topLeft = Offset(center.x - baseRadius * 0.72f, center.y - baseRadius * 0.32f),
                                size = Size(baseRadius * 1.44f, baseRadius * 0.64f),
                                style = thinkInnerStroke
                            )
                        }
                    }
                    AgentState.SPEAKING -> {
                        innerVoicePath.rewind()
                        val widthSpan = baseRadius * 1.05f
                        val segments = 24
                        for (i in 0..segments) {
                            val t = i.toFloat() / segments
                            val x = center.x - widthSpan / 2f + widthSpan * t
                            val envelope = sin(t * PI).toFloat()
                            val y = center.y + sin(t * 4f * PI.toFloat() + wavePhase * 2f) * (baseRadius * 0.22f) * envelope
                            if (i == 0) innerVoicePath.moveTo(x, y) else innerVoicePath.lineTo(x, y)
                        }
                        drawPath(
                            path = innerVoicePath,
                            color = luminousWhite.copy(alpha = 0.90f),
                            style = voiceStroke
                        )
                    }
                    AgentState.LISTENING -> {
                        drawCircle(
                            color = luminousWhite.copy(alpha = 0.52f),
                            radius = baseRadius * (0.48f + 0.08f * sinWave),
                            center = center,
                            style = listenStroke
                        )
                    }
                    else -> {
                        rotate(degrees = swirlAngle * if (isMusicPlaying) 0.6f else 0.25f, pivot = center) {
                            drawArc(
                                brush = idleArcBrush,
                                startAngle = 0f,
                                sweepAngle = if (isMusicPlaying) 220f else 170f,
                                useCenter = false,
                                topLeft = Offset(center.x - baseRadius * 1.18f, center.y - baseRadius * 1.18f),
                                size = Size(baseRadius * 2.36f, baseRadius * 2.36f),
                                style = idleArcStroke
                            )
                        }
                    }
                }

                drawPath(
                    path = orbPath,
                    brush = rimBrush,
                    style = rimStroke
                )
            }
        }
    )
}

@Composable
private fun ProposedTrackApprovalCard(
    proposedTrack: PendingProposedTrack,
    isListeningForVoiceApproval: Boolean,
    onApprove: () -> Unit,
    onReject: () -> Unit
) {
    val colors = LocalAdaptiveTheme.current
    val approvalAccent = colors.success

    SoftGlassCard(
        modifier = Modifier.fillMaxWidth(),
        accentTint = approvalAccent
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = if (isListeningForVoiceApproval) "Up next · Say \"Yes\" to play" else "Up next",
                fontWeight = FontWeight.SemiBold,
                fontSize = 12.sp,
                color = approvalAccent
            )

            Column {
                Text(
                    text = proposedTrack.title,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.primaryText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val cleanArtist = proposedTrack.artist.takeIf {
                    it.isNotBlank() && !it.equals("Unknown Artist", ignoreCase = true)
                } ?: "Picked for right now"
                Text(
                    text = cleanArtist,
                    fontSize = 13.sp,
                    color = colors.secondaryText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            val skipInteraction = remember { MutableInteractionSource() }
            val playInteraction = remember { MutableInteractionSource() }
            val haptics = LocalHapticFeedback.current
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedButton(
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        onReject()
                    },
                    interactionSource = skipInteraction,
                    shape = RoundedCornerShape(28.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .tactilePressScale(skipInteraction)
                ) {
                    Text(
                        text = "Skip",
                        color = colors.primaryText.copy(alpha = 0.85f),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium
                    )
                }

                Button(
                    onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        onApprove()
                    },
                    interactionSource = playInteraction,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.primaryAccent,
                        contentColor = adaptiveOnAccentColor(colors.primaryAccent)
                    ),
                    shape = RoundedCornerShape(28.dp),
                    modifier = Modifier
                        .weight(1.4f)
                        .height(48.dp)
                        .tactilePressScale(playInteraction)
                ) {
                    Text(
                        text = "Play",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

@Composable
private fun NowPlayingCard(
    trackTitle: String?,
    artistName: String?,
    spotifyUri: String? = null,
    isMusicPlaying: Boolean,
    playCount: Int,
    accentColor: Color,
    onClick: () -> Unit = {}
) {
    val colors = LocalAdaptiveTheme.current
    val activeAccent = if (isMusicPlaying) colors.success else accentColor
    val media = if (!trackTitle.isNullOrBlank()) {
        rememberResolvedTrackMedia(
            title = trackTitle,
            artist = artistName,
            spotifyUri = spotifyUri
        )
    } else null

    Column(modifier = Modifier.fillMaxWidth()) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(0.5.dp)
                .background(colors.border.copy(alpha = 0.35f))
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .clickable { onClick() }
                .padding(vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(
                        if (isMusicPlaying) colors.success.copy(alpha = 0.18f)
                        else accentColor.copy(alpha = 0.14f)
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (isMusicPlaying) Icons.Rounded.GraphicEq else Icons.Rounded.MusicNote,
                    contentDescription = null,
                    tint = activeAccent,
                    modifier = Modifier.size(19.dp)
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = trackTitle ?: "Nothing playing",
                    color = colors.primaryText,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val meta = buildString {
                    append(artistName ?: "Start a song or ask TuneMind")
                    if (!trackTitle.isNullOrBlank()) {
                        append(" · ${com.tunemind.app.ui.components.formatPlaysLabel(playCount)}")
                    }
                    if (isMusicPlaying) append(" · Playing")
                }
                Text(
                    text = meta,
                    color = colors.secondaryText,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = "Open Now Playing",
                tint = colors.textMuted,
                modifier = Modifier.size(18.dp)
            )

            if (media != null && !trackTitle.isNullOrBlank()) {
                LayeredSongArtistBadge(
                    albumArtUrl = media.albumArtUrl,
                    artistImageUrl = media.artistImageUrl,
                    title = trackTitle,
                    artist = artistName ?: "",
                    accentColor = activeAccent,
                    size = 46.dp
                )
            }
        }
    }
}
