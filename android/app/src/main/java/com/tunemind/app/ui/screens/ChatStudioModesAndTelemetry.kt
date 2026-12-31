package com.tunemind.app.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Newspaper
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.tunemind.app.domain.execution.PlaylistTrackInput
import com.tunemind.app.domain.voice.AgentReasoningStep
import com.tunemind.app.ui.components.SpotifyAttributionBadge
import com.tunemind.app.ui.components.rememberResolvedTrackMedia
import com.tunemind.app.ui.theme.LocalAdaptiveTheme
import com.tunemind.app.ui.theme.rememberReducedMotion
import kotlin.math.abs
import kotlin.math.sin

internal enum class ChatStudioMode(
    val key: String,
    val label: String,
    val shortLabel: String,
    val placeholder: String,
    val subtitle: String,
    val icon: ImageVector
) {
    AUTO(
        key = "auto",
        label = "Auto",
        shortLabel = "Auto",
        placeholder = "Ask about any song, lyric, artist, or your music…",
        subtitle = "TuneMind chooses the right tools automatically",
        icon = Icons.Rounded.AutoAwesome
    ),
    DISCOVERY(
        key = "discover",
        label = "Discovery",
        shortLabel = "Discovery",
        placeholder = "Hidden gems, artist origins, release radar, mixes…",
        subtitle = "Deep cuts, origins, release radar & custom mixes",
        icon = Icons.Rounded.Explore
    ),
    LYRICS(
        key = "lyrics",
        label = "Lyrics",
        shortLabel = "Lyrics",
        placeholder = "Sing, speak, or type the words you remember…",
        subtitle = "Sing, speak, or describe clues to hunt a song",
        icon = Icons.Rounded.GraphicEq
    ),
    NEWS(
        key = "news",
        label = "News & Charts",
        shortLabel = "News",
        placeholder = "Music news, dated charts, eras, or verify a claim…",
        subtitle = "Live music briefings, historical charts & fact checks",
        icon = Icons.Rounded.Newspaper
    ),
    MY_MUSIC(
        key = "my_music",
        label = "My Music",
        shortLabel = "My Music",
        placeholder = "Phone files, Song Cards, Vault, or listening history…",
        subtitle = "Local phone audio, Vault, Fresh pool & your timeline",
        icon = Icons.Rounded.LibraryMusic
    );

    companion object {
        val primaryModes: List<ChatStudioMode> = listOf(DISCOVERY, LYRICS, NEWS, MY_MUSIC)

        fun fromKey(raw: String?): ChatStudioMode = when (raw?.trim()?.lowercase()) {
            "discover", "discovery", "explore" -> DISCOVERY
            "lyrics", "find" -> LYRICS
            "news", "time" -> NEWS
            "my_music", "personal" -> MY_MUSIC
            else -> AUTO
        }
    }
}

internal data class ChatModeSubAction(
    val mode: ChatStudioMode,
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val promptDraft: String? = null,
    val instantSend: Boolean = false,
    val startVoiceLyrics: Boolean = false
)

internal fun chatSubActionsForMode(mode: ChatStudioMode, artistSeed: String): List<ChatModeSubAction> {
    val cleanArtist = artistSeed.takeUnless { it.isBlank() || it.equals("Unknown Artist", ignoreCase = true) }
    val artistPhrase = cleanArtist ?: "an artist"
    return when (mode) {
        ChatStudioMode.DISCOVERY -> listOf(
            ChatModeSubAction(
                mode = ChatStudioMode.DISCOVERY,
                title = "Hidden gems & deep cuts",
                subtitle = "Overlooked album tracks beyond the biggest hits",
                icon = Icons.Rounded.AutoAwesome,
                promptDraft = if (cleanArtist != null) {
                    "Find five overlooked songs and deep cuts by $cleanArtist and explain why each is worth hearing."
                } else {
                    "Find five overlooked deep cuts by "
                },
                instantSend = cleanArtist != null
            ),
            ChatModeSubAction(
                mode = ChatStudioMode.DISCOVERY,
                title = "Artist origins & roots",
                subtitle = "Earliest documented recordings, debuts, and era shifts",
                icon = Icons.Rounded.History,
                promptDraft = if (cleanArtist != null) {
                    "Take me back to $cleanArtist's earliest documented releases and breakthrough timeline."
                } else {
                    "What was the earliest documented release by "
                },
                instantSend = cleanArtist != null
            ),
            ChatModeSubAction(
                mode = ChatStudioMode.DISCOVERY,
                title = "Personal release radar",
                subtitle = "New drops from your most played artists this week",
                icon = Icons.Rounded.MusicNote,
                promptDraft = "Which of my most played artists released new music in the last 7 days?",
                instantSend = true
            ),
            ChatModeSubAction(
                mode = ChatStudioMode.DISCOVERY,
                title = "Time-Machine Era Explorer",
                subtitle = "See what was trending in any month, year, or city (e.g. Nov 2006)",
                icon = Icons.Rounded.Public,
                promptDraft = "Which songs were trending in November 2006? Give playable picks and context."
            ),
            ChatModeSubAction(
                mode = ChatStudioMode.DISCOVERY,
                title = "Musical Bridge Journey",
                subtitle = "Step smoothly from one artist or genre to another in 5 songs",
                icon = Icons.AutoMirrored.Rounded.QueueMusic,
                promptDraft = "Build a 5-song musical bridge journey from Fadhili William to Burna Boy explaining each step.",
                instantSend = true
            ),
            ChatModeSubAction(
                mode = ChatStudioMode.DISCOVERY,
                title = "Build a curated mix",
                subtitle = "Sequence playable tracks around a mood or target length",
                icon = Icons.AutoMirrored.Rounded.QueueMusic,
                promptDraft = "Build a 5-song late-night focus mix from fresh tracks I haven't burned out.",
                instantSend = true
            )
        )

        ChatStudioMode.LYRICS -> listOf(
            ChatModeSubAction(
                mode = ChatStudioMode.LYRICS,
                title = "Sing or speak lyrics",
                subtitle = "Tap the mic and sing or say the words stuck in your head",
                icon = Icons.Rounded.Mic,
                startVoiceLyrics = true
            ),
            ChatModeSubAction(
                mode = ChatStudioMode.LYRICS,
                title = "Type remembered words",
                subtitle = "Spell lines phonetically in any language — TuneMind hunts it down",
                icon = Icons.Rounded.GraphicEq
            ),
            ChatModeSubAction(
                mode = ChatStudioMode.LYRICS,
                title = "Clue detective",
                subtitle = "No lyrics? Pair year, artist vibe, story, or music video clues",
                icon = Icons.Rounded.Explore
            )
        )

        ChatStudioMode.NEWS -> listOf(
            ChatModeSubAction(
                mode = ChatStudioMode.NEWS,
                title = "Today's music briefing",
                subtitle = "Verified music news with dates and primary sources",
                icon = Icons.Rounded.Newspaper,
                promptDraft = "What is happening in music today? Give a concise dated briefing with sources.",
                instantSend = true
            ),
            ChatModeSubAction(
                mode = ChatStudioMode.NEWS,
                title = "Historical charts & eras",
                subtitle = "What was trending in any month, year, or country",
                icon = Icons.Rounded.Public,
                promptDraft = "Which songs were trending in "
            ),
            ChatModeSubAction(
                mode = ChatStudioMode.NEWS,
                title = "Verify a music claim",
                subtitle = "Fact-check viral rumours, release dates, or chart stories",
                icon = Icons.Rounded.Verified,
                promptDraft = "Fact-check this music claim and cite primary sources: "
            ),
            ChatModeSubAction(
                mode = ChatStudioMode.NEWS,
                title = "Upcoming drops & shows",
                subtitle = "Confirmed releases and concert dates for $artistPhrase",
                icon = Icons.Rounded.History,
                promptDraft = if (cleanArtist != null) {
                    "Find confirmed upcoming releases and concerts for $cleanArtist."
                } else {
                    "Find confirmed upcoming releases and concerts for "
                },
                instantSend = cleanArtist != null
            )
        )

        ChatStudioMode.MY_MUSIC -> listOf(
            ChatModeSubAction(
                mode = ChatStudioMode.MY_MUSIC,
                title = "How is my listening life?",
                subtitle = "Visual Listening Life card: hours, top artists, apps & Vault freshness",
                icon = Icons.Rounded.AutoAwesome,
                promptDraft = "How is my listening life looking across all my music apps? Summarize my top artists, listening habits, and Vault freshness.",
                instantSend = true
            ),
            ChatModeSubAction(
                mode = ChatStudioMode.MY_MUSIC,
                title = "Dopamine Vault & Fresh pool",
                subtitle = "Check resting tracks and fresh songs ready to play",
                icon = Icons.Rounded.Bedtime,
                promptDraft = "Why am I getting tired of my rotation, what is resting in my Vault, and what fresh tracks should I play?",
                instantSend = true
            ),
            ChatModeSubAction(
                mode = ChatStudioMode.MY_MUSIC,
                title = "Local phone audio library",
                subtitle = "Search songs downloaded directly on your device",
                icon = Icons.Rounded.LibraryMusic,
                promptDraft = "Search my local phone audio files and show what I have saved offline.",
                instantSend = true
            ),
            ChatModeSubAction(
                mode = ChatStudioMode.MY_MUSIC,
                title = "Universal Song Cards & history",
                subtitle = "Inspect play counts, late-night repeats, and listening habits",
                icon = Icons.Rounded.History,
                promptDraft = "What songs have I repeated most across all my music apps lately?",
                instantSend = true
            ),
            ChatModeSubAction(
                mode = ChatStudioMode.MY_MUSIC,
                title = "My saved music timeline",
                subtitle = "Recall personal music moments you've saved",
                icon = Icons.Rounded.MusicNote,
                promptDraft = "Show my saved music timeline and moments.",
                instantSend = true
            )
        )

        ChatStudioMode.AUTO -> listOf(
            chatSubActionsForMode(ChatStudioMode.DISCOVERY, artistSeed).first(),
            chatSubActionsForMode(ChatStudioMode.LYRICS, artistSeed).first(),
            chatSubActionsForMode(ChatStudioMode.NEWS, artistSeed).first(),
            chatSubActionsForMode(ChatStudioMode.MY_MUSIC, artistSeed).first()
        )
    }
}

@Composable
internal fun AdaptiveChatBackdrop(
    activeMode: ChatStudioMode,
    isActivePulse: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val colors = LocalAdaptiveTheme.current
    val reducedMotion = rememberReducedMotion()
    val modeTintTarget = when (activeMode) {
        ChatStudioMode.LYRICS -> lerp(colors.primaryAccent, colors.secondaryAccent, 0.35f)
        ChatStudioMode.DISCOVERY -> colors.primaryAccent
        ChatStudioMode.NEWS -> lerp(colors.primaryAccent, colors.info, 0.40f)
        ChatStudioMode.MY_MUSIC -> lerp(colors.primaryAccent, colors.secondaryAccent, 0.55f)
        ChatStudioMode.AUTO -> colors.primaryAccent
    }
    val modeAccent by animateColorAsState(
        targetValue = modeTintTarget,
        animationSpec = tween(durationMillis = 420),
        label = "ChatModeAura"
    )
    val breath = if (!reducedMotion && isActivePulse) {
        rememberInfiniteTransition(label = "ChatAuraBreath").animateFloat(
            initialValue = 0.85f,
            targetValue = 1.18f,
            animationSpec = infiniteRepeatable(
                animation = tween(1900, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "AuraScale"
        ).value
    } else {
        1f
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(
                        colors.primaryBackground,
                        lerp(colors.primaryBackground, colors.secondaryBackground, 0.58f),
                        colors.primaryBackground
                    )
                )
            )
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val energyBoost = (0.08f + colors.gradientIntensity * 0.14f + colors.musicEnergy * 0.05f)
                .coerceIn(0.08f, 0.24f) * breath
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        modeAccent.copy(alpha = energyBoost),
                        modeAccent.copy(alpha = energyBoost * 0.25f),
                        Color.Transparent
                    ),
                    center = Offset(size.width * 0.5f, size.height * 0.09f),
                    radius = size.width * 0.85f
                ),
                radius = size.width * 0.85f,
                center = Offset(size.width * 0.5f, size.height * 0.09f)
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        colors.secondaryAccent.copy(alpha = energyBoost * 0.65f),
                        Color.Transparent
                    ),
                    center = Offset(size.width * 0.86f, size.height * 0.90f),
                    radius = size.width * 0.72f
                ),
                radius = size.width * 0.72f,
                center = Offset(size.width * 0.86f, size.height * 0.90f)
            )
        }
        content()
    }
}

@Composable
internal fun ChatModeRail(
    activeMode: ChatStudioMode,
    enabled: Boolean,
    onSelectMode: (ChatStudioMode) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = LocalAdaptiveTheme.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ChatStudioMode.primaryModes.forEach { mode ->
            val selected = activeMode == mode
            val bg by animateColorAsState(
                targetValue = if (selected) colors.primaryAccent.copy(alpha = 0.18f) else colors.cardSurface.copy(alpha = 0.78f),
                animationSpec = tween(140),
                label = "ModePillBg"
            )
            val borderColor by animateColorAsState(
                targetValue = if (selected) colors.primaryAccent.copy(alpha = 0.68f) else colors.border.copy(alpha = 0.42f),
                animationSpec = tween(140),
                label = "ModePillBorder"
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier
                    .clip(CircleShape)
                    .background(bg)
                    .border(1.dp, borderColor, CircleShape)
                    .clickable(enabled = enabled) {
                        onSelectMode(if (selected) ChatStudioMode.AUTO else mode)
                    }
                    .padding(horizontal = 12.dp, vertical = 7.dp)
            ) {
                Icon(
                    imageVector = mode.icon,
                    contentDescription = null,
                    tint = if (selected) colors.primaryAccent else colors.secondaryText,
                    modifier = Modifier.size(15.dp)
                )
                Text(
                    text = mode.shortLabel,
                    color = if (selected) colors.primaryText else colors.secondaryText,
                    fontSize = 12.5.sp,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChatModeDrawerSheet(
    activeMode: ChatStudioMode,
    artistSeed: String,
    onDismiss: () -> Unit,
    onSelectMode: (ChatStudioMode) -> Unit,
    onSelectSubAction: (ChatModeSubAction) -> Unit,
    onOpenVoiceCompanion: () -> Unit
) {
    val colors = LocalAdaptiveTheme.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.elevatedSurface,
        contentColor = colors.primaryText,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp)
                .padding(bottom = 22.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "TuneMind Modes",
                        color = colors.primaryText,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Switch intelligence modes or jump straight into a tool",
                        color = colors.secondaryText,
                        fontSize = 12.5.sp
                    )
                }
                if (activeMode != ChatStudioMode.AUTO) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(colors.primaryAccent.copy(alpha = 0.14f))
                            .clickable {
                                onSelectMode(ChatStudioMode.AUTO)
                                onDismiss()
                            }
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    ) {
                        Icon(Icons.Rounded.Close, null, tint = colors.primaryAccent, modifier = Modifier.size(14.dp))
                        Text("Auto", color = colors.primaryAccent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            ChatStudioMode.primaryModes.forEach { mode ->
                val isSelected = activeMode == mode
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(
                            if (isSelected) colors.primaryAccent.copy(alpha = 0.10f)
                            else colors.cardSurface.copy(alpha = 0.78f)
                        )
                        .border(
                            1.dp,
                            if (isSelected) colors.primaryAccent.copy(alpha = 0.45f)
                            else colors.border.copy(alpha = 0.35f),
                            RoundedCornerShape(18.dp)
                        )
                        .padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onSelectMode(mode)
                                onDismiss()
                            },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.weight(1f)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(colors.primaryAccent.copy(alpha = if (isSelected) 0.22f else 0.12f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(mode.icon, null, tint = colors.primaryAccent, modifier = Modifier.size(18.dp))
                            }
                            Column {
                                Text(
                                    text = mode.label,
                                    color = colors.primaryText,
                                    fontSize = 14.5.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = mode.subtitle,
                                    color = colors.secondaryText,
                                    fontSize = 11.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        if (isSelected) {
                            Text(
                                text = "Active",
                                color = colors.primaryAccent,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }

                    val subActions = remember(mode, artistSeed) { chatSubActionsForMode(mode, artistSeed) }
                    subActions.forEach { sub ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(colors.primaryBackground.copy(alpha = 0.42f))
                                .clickable {
                                    onSelectSubAction(sub)
                                    onDismiss()
                                }
                                .padding(horizontal = 11.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(sub.icon, null, tint = colors.secondaryAccent, modifier = Modifier.size(16.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = sub.title,
                                    color = colors.primaryText,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = sub.subtitle,
                                    color = colors.textMuted,
                                    fontSize = 11.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .background(colors.primaryAccent.copy(alpha = 0.14f))
                    .border(1.dp, colors.primaryAccent.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
                    .clickable {
                        onDismiss()
                        onOpenVoiceCompanion()
                    }
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(colors.primaryAccent),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.GraphicEq,
                        contentDescription = null,
                        tint = adaptiveOnAccentColor(colors.primaryAccent),
                        modifier = Modifier.size(19.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Switch to Live Voice Companion",
                        color = colors.primaryText,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Hands-free spoken conversation with TuneMind AI",
                        color = colors.secondaryText,
                        fontSize = 11.5.sp
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun KineticToolTelemetryCard(
    steps: List<AgentReasoningStep>,
    modifier: Modifier = Modifier
) {
    val colors = LocalAdaptiveTheme.current
    val reducedMotion = rememberReducedMotion()
    val phase = if (!reducedMotion) {
        rememberInfiniteTransition(label = "TelemetryEq").animateFloat(
            initialValue = 0f,
            targetValue = 6.283185f,
            animationSpec = infiniteRepeatable(tween(1050, easing = LinearEasing)),
            label = "EqPhase"
        ).value
    } else {
        1.2f
    }

    val activeStep = steps.lastOrNull { !it.isCompleted }
    val headline = activeStep?.label ?: if (steps.isEmpty()) "Connecting to TuneMind AI…" else "Synthesizing grounded answer…"
    val completedSteps = steps.filter { it.isCompleted }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .animateContentSize()
            .clip(RoundedCornerShape(18.dp))
            .background(colors.cardSurface.copy(alpha = 0.88f))
            .border(1.dp, colors.primaryAccent.copy(alpha = 0.34f), RoundedCornerShape(18.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(colors.primaryAccent.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.size(width = 20.dp, height = 16.dp)) {
                    val barCount = 5
                    val barW = 2.4.dp.toPx()
                    val gap = (size.width - barCount * barW) / (barCount - 1)
                    repeat(barCount) { idx ->
                        val frac = (0.28f + 0.72f * abs(sin(phase + idx * 0.92f))).coerceIn(0.22f, 1f)
                        val h = size.height * frac
                        val x = idx * (barW + gap)
                        val y = (size.height - h) / 2f
                        drawRoundRect(
                            color = lerp(colors.primaryAccent, colors.secondaryAccent, idx / 4f),
                            topLeft = Offset(x, y),
                            size = Size(barW, h),
                            cornerRadius = CornerRadius(barW / 2f, barW / 2f)
                        )
                    }
                }
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "LIVE STUDIO ENGINE",
                    color = colors.primaryAccent,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.9.sp
                )
                Text(
                    text = headline,
                    color = colors.primaryText,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        if (completedSteps.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                completedSteps.takeLast(4).forEach { step ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(colors.elevatedSurface.copy(alpha = 0.92f))
                            .border(0.75.dp, colors.border.copy(alpha = 0.45f), CircleShape)
                            .padding(horizontal = 9.dp, vertical = 4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = colors.success,
                            modifier = Modifier.size(12.dp)
                        )
                        Text(
                            text = step.label,
                            color = colors.secondaryText,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun StudioCompletedTelemetryPill(steps: List<String>) {
    val colors = LocalAdaptiveTheme.current
    var expanded by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize()
            .clip(RoundedCornerShape(14.dp))
            .background(colors.cardSurface.copy(alpha = 0.72f))
            .border(1.dp, colors.border.copy(alpha = 0.42f), RoundedCornerShape(14.dp))
            .clickable { expanded = !expanded }
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(7.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Verified,
                    contentDescription = null,
                    tint = colors.primaryAccent,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = "Verified · ${steps.size} source step${if (steps.size == 1) "" else "s"}",
                    color = colors.accentLight,
                    fontSize = 11.5.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(
                imageVector = if (expanded) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                contentDescription = if (expanded) "Collapse" else "Expand",
                tint = colors.textMuted,
                modifier = Modifier.size(16.dp)
            )
        }

        AnimatedVisibility(visible = expanded) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                steps.forEach { label ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = colors.success.copy(alpha = 0.90f),
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = label,
                            color = colors.secondaryText,
                            fontSize = 11.5.sp,
                            lineHeight = 16.sp
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun UpgradedPlayableSongCard(
    track: PlaylistTrackInput,
    defaultPlayerName: String,
    isSaved: Boolean,
    onSave: (() -> Unit)?,
    onPlay: () -> Unit,
    onChoosePlayer: () -> Unit,
    onAsk: (() -> Unit)?,
    onConfirmMatch: (() -> Unit)?,
    onPreview: (() -> Unit)?,
    previewPlaying: Boolean,
    additionalActions: @Composable ColumnScope.(() -> Unit) -> Unit
) {
    val colors = LocalAdaptiveTheme.current
    val context = LocalContext.current
    var menuOpen by remember { mutableStateOf(false) }
    val close = { menuOpen = false }
    val media = rememberResolvedTrackMedia(
        title = track.title,
        artist = track.artist,
        spotifyUri = track.spotify_uri,
        fallbackAlbumArtUrl = track.album_art_url
    )
    val artwork = track.album_art_url?.takeIf { it.isNotBlank() } ?: media.albumArtUrl
    val inferred = track.is_ai_inferred || track.provenance_label.equals("AI-inferred", ignoreCase = true)
    val isLocal = track.source_player == "local_files"
    val badgeText = when {
        track.provenance_label.equals("Strong match", ignoreCase = true) -> "Strong match"
        inferred -> "Possible match"
        isLocal -> "On phone"
        else -> null
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(colors.cardSurface.copy(alpha = 0.88f))
            .border(
                1.dp,
                if (badgeText == "Strong match") colors.primaryAccent.copy(alpha = 0.55f)
                else colors.border.copy(alpha = 0.45f),
                RoundedCornerShape(16.dp)
            )
            .clickable(onClick = onPlay)
            .padding(horizontal = 11.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(11.dp)
    ) {
        Box(
            modifier = Modifier
                .size(54.dp)
                .clip(RoundedCornerShape(11.dp))
                .background(colors.elevatedSurface)
                .border(0.75.dp, colors.border.copy(alpha = 0.40f), RoundedCornerShape(11.dp)),
            contentAlignment = Alignment.Center
        ) {
            if (artwork.isNullOrBlank()) {
                Icon(
                    imageVector = Icons.Rounded.MusicNote,
                    contentDescription = null,
                    tint = colors.primaryAccent,
                    modifier = Modifier.size(24.dp)
                )
            } else {
                AsyncImage(
                    model = ImageRequest.Builder(context).data(artwork).size(162).build(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            }
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            if (badgeText != null) {
                val badgeColor = when (badgeText) {
                    "Strong match" -> colors.success
                    "On phone" -> colors.primaryAccent
                    else -> colors.warning
                }
                Text(
                    text = badgeText.uppercase(),
                    color = badgeColor,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.6.sp
                )
            }
            Text(
                text = track.title,
                color = colors.primaryText,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val meta = listOfNotNull(
                track.artist.takeIf { it.isNotBlank() },
                track.reason?.takeIf { it.isNotBlank() } ?: track.genre?.takeIf { it.isNotBlank() }
            ).joinToString(" · ")
            if (meta.isNotBlank()) {
                Text(
                    text = meta,
                    color = colors.secondaryText,
                    fontSize = 12.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    lineHeight = 16.sp
                )
            }
            if (!inferred && !isLocal && (!track.spotify_uri.isNullOrBlank() || defaultPlayerName.contains("Spotify", ignoreCase = true))) {
                SpotifyAttributionBadge()
            }
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(colors.primaryAccent)
                    .clickable(onClick = onPlay),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = "Play ${track.title}",
                    tint = adaptiveOnAccentColor(colors.primaryAccent),
                    modifier = Modifier.size(22.dp)
                )
            }
            Box {
                ChatActionIcon(
                    icon = Icons.Rounded.MoreHoriz,
                    label = "Options for ${track.title}",
                    onClick = { menuOpen = true },
                    modifier = Modifier.size(38.dp)
                )
                ChatActionsMenu(menuOpen, close) {
                    onConfirmMatch?.let { confirm ->
                        ChatMenuItem("That's it") { close(); confirm() }
                    }
                    onPreview?.let { preview ->
                        ChatMenuItem(if (previewPlaying) "Stop preview" else "30s Preview") { close(); preview() }
                    }
                    onSave?.let { save ->
                        ChatMenuItem(if (isSaved) "Saved" else "Save song", enabled = !isSaved) { close(); save() }
                    }
                    ChatMenuItem("Choose player") { close(); onChoosePlayer() }
                    onAsk?.let { ask ->
                        ChatMenuItem("Ask about this song") { close(); ask() }
                    }
                    additionalActions(close)
                }
            }
        }
    }
}
