package com.tunemind.app.ui.screens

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
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.ChatBubbleOutline
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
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
import com.tunemind.app.ui.components.TuneMindAiIntelligenceLoop
import com.tunemind.app.ui.components.TuneMindSprings
import com.tunemind.app.ui.components.rememberResolvedTrackMedia
import com.tunemind.app.ui.components.tactilePressScale
import com.tunemind.app.ui.theme.LocalAdaptiveTheme
import com.tunemind.app.ui.theme.TuneMindTypography
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

enum class AgentModeTab {
    CHAT,
    VOICE
}

/**
 * Center Screen: Unified Music Intelligence Companion with seamless switching between:
 * - [AgentModeTab.CHAT]: Deep Music Chatbot, Global Song Detective, interactive cards & playlist builder
 * - [AgentModeTab.VOICE]: Living fluid orb voice companion for hands-free in-app & default-player DJ
 */
@Composable
fun PulseAgentScreen(
    agentState: AgentState,
    satietyPercentage: Int,
    currentTrackName: String?,
    artistName: String?,
    isMusicPlaying: Boolean = false,
    energy: Float,
    liveTranscript: String,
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
    realtimePhase: com.tunemind.app.domain.voice.RealtimePhase? = null,
    activeToolStatus: String = "",
    selectedModeTab: AgentModeTab = AgentModeTab.CHAT,
    onSelectModeTab: (AgentModeTab) -> Unit = {},
    chatMessages: List<com.tunemind.app.domain.voice.AgentChatMessage> = emptyList(),
    defaultPlayerName: String = "Your Music App",
    onSendChatMessage: (String) -> Unit = {},
    onClearChat: () -> Unit = {},
    onPlayChatTrack: (com.tunemind.app.domain.execution.PlaylistTrackInput) -> Unit = {}
) {
    val colors = LocalAdaptiveTheme.current
    val haptics = LocalHapticFeedback.current
    val scrollState = rememberScrollState()
    val hasPendingApproval = pendingProposedTrack != null

    val activeAccent by animateColorAsState(
        targetValue = when {
            hasPendingApproval -> Color(0xFF10B981)
            agentState == AgentState.LISTENING -> Color(0xFF00F0FF)
            agentState == AgentState.THINKING -> Color(0xFF8A2BE2)
            agentState == AgentState.SPEAKING -> Color(0xFFFFB000)
            agentState == AgentState.ERROR -> Color(0xFFF59E0B)
            else -> colors.primaryAccent
        },
        animationSpec = TuneMindSprings.snappy(),
        label = "agent_active_accent"
    )

    StudioAmbientBackground(
        accentOverride = activeAccent,
        isActivePulse = isMusicPlaying || agentState != AgentState.IDLE
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(top = 12.dp, bottom = if (hasExternalMiniVideoDock) 204.dp else 118.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // 1. Clean Top Header with Interactive Theme Cycle + Stats & Profile
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "TuneMind",
                        color = Color(0xFFFAFAFA),
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.4).sp
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(activeAccent)
                        )
                        Text(
                            text = colors.activePalette.name,
                            color = Color.White.copy(alpha = 0.68f),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    IconButton(onClick = onOpenNotifications) {
                        Box(contentAlignment = Alignment.TopEnd) {
                            Icon(
                                imageVector = Icons.Rounded.Notifications,
                                contentDescription = "Notifications & Share Cards",
                                tint = Color.White.copy(alpha = 0.88f),
                                modifier = Modifier.size(22.dp)
                            )
                            if (hasUnreadNotifications) {
                                Box(
                                    modifier = Modifier
                                        .size(8.dp)
                                        .clip(CircleShape)
                                        .background(activeAccent)
                                )
                            }
                        }
                    }
                    IconButton(onClick = onCycleAtmospherePalette) {
                        Icon(
                            imageVector = Icons.Rounded.Palette,
                            contentDescription = "Cycle Theme Atmosphere",
                            tint = activeAccent,
                            modifier = Modifier.size(21.dp)
                        )
                    }
                    IconButton(onClick = onOpenStats) {
                        Icon(
                            imageVector = Icons.Rounded.BarChart,
                            contentDescription = "Listening Stats",
                            tint = Color.White.copy(alpha = 0.82f),
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    IconButton(onClick = onOpenProfile) {
                        val cleanInitial = profileInitial.trim().take(1).uppercase()
                        if (profileAvatarUrl.isNotBlank() || cleanInitial.isNotEmpty()) {
                            SpotifyAvatarCircle(
                                imageUrl = profileAvatarUrl,
                                fallbackInitial = cleanInitial.ifBlank { "T" },
                                size = 32.dp,
                                accentColor = activeAccent,
                                borderWidth = 1.2.dp,
                                borderColor = activeAccent.copy(alpha = 0.65f)
                            )
                        } else {
                            Box(
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(CircleShape)
                                    .background(Color.White.copy(alpha = 0.08f))
                                    .border(1.dp, Color.White.copy(alpha = 0.24f), CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Person,
                                    contentDescription = "Profile",
                                    tint = Color(0xFFF8FAFC),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            // 1b. Seamless Chat | Voice Companion Tab Switcher
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color.White.copy(alpha = 0.06f))
                    .border(1.dp, Color.White.copy(alpha = 0.10f), RoundedCornerShape(16.dp))
                    .padding(4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                AgentModeSwitcherPill(
                    label = if (chatMessages.isNotEmpty()) "Chat (${chatMessages.size})" else "Chat",
                    icon = Icons.Rounded.ChatBubbleOutline,
                    selected = selectedModeTab == AgentModeTab.CHAT,
                    accentColor = activeAccent,
                    onClick = { onSelectModeTab(AgentModeTab.CHAT) },
                    modifier = Modifier.weight(1f)
                )
                AgentModeSwitcherPill(
                    label = when {
                        realtimePhase == com.tunemind.app.domain.voice.RealtimePhase.LISTENING ||
                            agentState == AgentState.LISTENING -> "Voice · Listening"
                        realtimePhase == com.tunemind.app.domain.voice.RealtimePhase.SPEAKING ||
                            agentState == AgentState.SPEAKING -> "Voice · Speaking"
                        else -> "Voice"
                    },
                    icon = Icons.Rounded.GraphicEq,
                    selected = selectedModeTab == AgentModeTab.VOICE,
                    accentColor = activeAccent,
                    onClick = { onSelectModeTab(AgentModeTab.VOICE) },
                    modifier = Modifier.weight(1f)
                )
            }

            Spacer(modifier = Modifier.height(8.dp))

            if (selectedModeTab == AgentModeTab.CHAT) {
                AgentChatTabContent(
                    messages = chatMessages,
                    agentState = agentState,
                    activeAccent = activeAccent,
                    currentTrackName = currentTrackName,
                    artistName = artistName,
                    isMusicPlaying = isMusicPlaying,
                    defaultPlayerName = defaultPlayerName,
                    onSendMessage = onSendChatMessage,
                    onClearChat = onClearChat,
                    onSwitchToVoice = {
                        onSelectModeTab(AgentModeTab.VOICE)
                        onOrbTapped()
                    },
                    onPlayTrack = onPlayChatTrack,
                    onOpenPlaylists = onOpenPlaylists,
                    modifier = Modifier.weight(1f)
                )
            } else {
            // 2. Unboxed Suggested Mix Strip (Voice Tab)
            if (dopamineCapsule != null && dopamineCapsule.tracks.isNotEmpty()) {
                SuggestedMixCard(
                    capsule = dopamineCapsule,
                    accentColor = activeAccent,
                    onClick = onLaunchDopamineCapsule
                )
            }

            // 3. Hero Center Stage: Living Orb + Voice Prompt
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
                        .fillMaxWidth()
                        .height(268.dp)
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
                    TuneMindLivingOrb(
                        agentState = agentState,
                        isMusicPlaying = isMusicPlaying,
                        hasPendingApproval = hasPendingApproval,
                        energy = energy,
                        primaryAccent = activeAccent,
                        secondaryAccent = colors.secondaryAccent,
                        isActive = isOrbActive,
                        modifier = Modifier.size(258.dp)
                    )
                }

                // 4. Up Next Approval Card
                AnimatedVisibility(
                    visible = pendingProposedTrack != null,
                    enter = fadeIn(tween(240)),
                    exit = fadeOut(tween(180))
                ) {
                    pendingProposedTrack?.let { proposed ->
                        Column {
                            ProposedTrackApprovalCard(
                                proposedTrack = proposed,
                                isListeningForVoiceApproval = agentState == AgentState.LISTENING,
                                onApprove = onApproveProposedTrack,
                                onReject = onRejectProposedTrack
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                        }
                    }
                }

                // 5. Voice Prompt & Live Response
                val stateLabel = when {
                    hasPendingApproval && agentState == AgentState.LISTENING -> "Say \"Yes\" or \"Skip\""
                    hasPendingApproval -> "Waiting for approval"
                    realtimePhase == com.tunemind.app.domain.voice.RealtimePhase.CONNECTING -> "Connecting…"
                    realtimePhase == com.tunemind.app.domain.voice.RealtimePhase.LISTENING -> "Listening…"
                    realtimePhase == com.tunemind.app.domain.voice.RealtimePhase.THINKING_CALLING_TOOLS ->
                        if (activeToolStatus.isNotBlank()) "Thinking · $activeToolStatus" else "Thinking / Calling Tools…"
                    realtimePhase == com.tunemind.app.domain.voice.RealtimePhase.SPEAKING -> "Speaking"
                    realtimePhase == com.tunemind.app.domain.voice.RealtimePhase.ERROR -> "Tap to retry"
                    agentState == AgentState.IDLE -> "Ready"
                    agentState == AgentState.LISTENING -> "Listening…"
                    agentState == AgentState.THINKING -> "Thinking…"
                    agentState == AgentState.SPEAKING -> "Speaking"
                    agentState == AgentState.ERROR -> "Tap to retry"
                    else -> "Ready"
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .animateContentSize(TuneMindSprings.snappy())
                        .clip(RoundedCornerShape(16.dp))
                        .clickable {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            onOrbTapped()
                        }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(activeAccent.copy(alpha = 0.12f))
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(activeAccent)
                        )
                        Text(
                            text = stateLabel,
                            color = activeAccent,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    val cleanPromptLine = when {
                        hasPendingApproval && agentState == AgentState.LISTENING -> "Say \"Yes\" to play or \"Skip\""
                        hasPendingApproval -> "Waiting for your approval"
                        realtimePhase == com.tunemind.app.domain.voice.RealtimePhase.CONNECTING -> "Connecting to TuneMind…"
                        realtimePhase == com.tunemind.app.domain.voice.RealtimePhase.LISTENING -> "I'm listening…"
                        realtimePhase == com.tunemind.app.domain.voice.RealtimePhase.THINKING_CALLING_TOOLS ->
                            if (activeToolStatus.isNotBlank()) activeToolStatus else "Checking your music…"
                        realtimePhase == com.tunemind.app.domain.voice.RealtimePhase.SPEAKING -> "TuneMind is speaking"
                        realtimePhase == com.tunemind.app.domain.voice.RealtimePhase.ERROR -> "Tap the orb to try again"
                        agentState == AgentState.LISTENING -> "I'm listening…"
                        agentState == AgentState.THINKING -> "Checking your music…"
                        agentState == AgentState.SPEAKING -> "TuneMind is speaking"
                        agentState == AgentState.ERROR -> "Tap the orb to try again"
                        else -> "Tap orb or say \"Hi TuneMind\""
                    }

                    Text(
                        text = cleanPromptLine,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(0xFFFAFAFA),
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        lineHeight = 23.sp
                    )

                    Text(
                        text = "Ask for a song, shift the mood, or start your mix",
                        fontSize = 13.sp,
                        color = Color(0xFFB8B2CC),
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(20.dp))
                                .clickable { onOpenAgentGuide() }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.HelpOutline,
                                contentDescription = null,
                                tint = activeAccent.copy(alpha = 0.90f),
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = "App & Voice guide",
                                color = Color(0xFFD6D1E6),
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }

                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = if (tuneMindPlaylistCount > 0) activeAccent.copy(alpha = 0.16f) else Color(0xFF120A24),
                            modifier = Modifier
                                .clip(RoundedCornerShape(20.dp))
                                .clickable { onOpenPlaylists() }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.QueueMusic,
                                    contentDescription = "TuneMind Playlists",
                                    tint = if (tuneMindPlaylistCount > 0) activeAccent else Color(0xFFD6D1E6),
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = if (tuneMindPlaylistCount > 0) "Playlists ($tuneMindPlaylistCount)" else "Playlists",
                                    color = if (tuneMindPlaylistCount > 0) Color(0xFFF5F3FF) else Color(0xFFD6D1E6),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }

                        if (kidsModeEnabled) {
                            Surface(
                                shape = RoundedCornerShape(20.dp),
                                color = Color(0xFF10B981).copy(alpha = 0.16f)
                            ) {
                                Text(
                                    text = "Kids Safe",
                                    color = Color(0xFFE2FCEB),
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }
            }

            // 6. Anchored Now-Playing Strip (Open-Canvas Hairline Bar — hidden when Mini Video Dock is shown)
            if (!hasExternalMiniVideoDock) {
                NowPlayingCard(
                    trackTitle = currentTrackName,
                    artistName = artistName,
                    spotifyUri = currentTrackSpotifyUri,
                    isMusicPlaying = isMusicPlaying,
                    playCount = currentTrackPlayCount,
                    accentColor = activeAccent,
                    onClick = onOpenNowPlaying
                )
            }
            }
        }
    }
}

@Composable
private fun AgentModeSwitcherPill(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    accentColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = if (selected) accentColor.copy(alpha = 0.22f) else Color.Transparent,
        border = if (selected) BorderStroke(1.dp, accentColor.copy(alpha = 0.45f)) else null,
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable { onClick() }
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = if (selected) accentColor else Color.White.copy(alpha = 0.64f),
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = label,
                color = if (selected) Color(0xFFF8FAFC) else Color.White.copy(alpha = 0.66f),
                fontSize = 13.sp,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun SuggestedMixCard(
    capsule: DopamineCapsuleState,
    accentColor: Color,
    onClick: () -> Unit
) {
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
                    color = Color(0xFFFAFAFA).copy(alpha = 0.84f),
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
                    color = Color(0xFFFAFAFA),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(0.5.dp)
                .background(Color.White.copy(alpha = 0.08f))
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
    if (isActive) {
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
    val coreColors = remember(primaryAccent, secondaryAccent) {
        val coreTop = lerp(luminousWhite, primaryAccent, 0.42f)
        val coreDeep = lerp(secondaryAccent, Color(0xFF0A0D18), 0.55f)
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
    val approvalAccent = Color(0xFF10B981)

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
                    color = Color(0xFFF8FAFC),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val cleanArtist = proposedTrack.artist.takeIf {
                    it.isNotBlank() && !it.equals("Unknown Artist", ignoreCase = true)
                } ?: "Picked for right now"
                Text(
                    text = cleanArtist,
                    fontSize = 13.sp,
                    color = Color.White.copy(alpha = 0.62f),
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
                        color = Color.White.copy(alpha = 0.85f),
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
                        containerColor = Color(0xFFF8FAFC),
                        contentColor = Color(0xFF0D0D0D)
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
    val activeAccent = if (isMusicPlaying) Color(0xFF10B981) else accentColor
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
                .background(Color.White.copy(alpha = 0.08f))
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
                        if (isMusicPlaying) Color(0xFF10B981).copy(alpha = 0.18f)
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
                    color = Color(0xFFF8FAFC),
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
                    color = Color.White.copy(alpha = 0.62f),
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = "Open Now Playing",
                tint = Color.White.copy(alpha = 0.45f),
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
