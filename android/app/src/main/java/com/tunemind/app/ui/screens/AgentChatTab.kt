package com.tunemind.app.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.media.MediaPlayer
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Psychology
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.tunemind.app.data.local.ChatThreadRecord
import com.tunemind.app.domain.execution.PlaylistTrackInput
import com.tunemind.app.domain.model.TrackIdentityResolver
import com.tunemind.app.domain.voice.AgentChatMessage
import com.tunemind.app.domain.voice.AgentReasoningStep
import com.tunemind.app.domain.voice.AgentState
import com.tunemind.app.domain.voice.AgentVoiceManager
import com.tunemind.app.domain.voice.ChatChartEntry
import com.tunemind.app.domain.voice.ChatConnections
import com.tunemind.app.domain.voice.ChatEraSnapshot
import com.tunemind.app.domain.voice.ChatMusicMoment
import com.tunemind.app.domain.voice.ChatSongStory
import com.tunemind.app.domain.voice.ChatUniversalSongCard
import com.tunemind.app.provider.LocalFilesAudioProvider
import com.tunemind.app.provider.MusicPlayerAutoLauncher
import com.tunemind.app.provider.MusicProviderRegistry
import com.tunemind.app.provider.TuneMindInAppPlayer
import com.tunemind.app.ui.components.MusicPlayerChooserSheet
import com.tunemind.app.ui.components.MusicPlayerUiHelper
import com.tunemind.app.ui.components.SoftGlassCard
import com.tunemind.app.ui.components.SpotifyAttributionBadge
import com.tunemind.app.ui.components.StudioFeaturePage
import com.tunemind.app.ui.components.rememberResolvedTrackMedia
import com.tunemind.app.ui.theme.LocalAdaptiveTheme
import kotlinx.coroutines.launch

internal fun adaptiveOnAccentColor(accent: Color): Color {
    val luminance = 0.299f * accent.red + 0.587f * accent.green + 0.114f * accent.blue
    return if (luminance > 0.58f) Color(0xFF0A0E17) else Color(0xFFFDFEFF)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AgentChatTabContent(
    messages: List<AgentChatMessage>,
    thinkingSteps: List<AgentReasoningStep>,
    agentState: AgentState,
    currentTrackName: String?,
    artistName: String?,
    currentTrackPlayerLabel: String?,
    defaultPlayerName: String,
    onSendMessage: (String) -> Unit,
    onSwitchToVoice: () -> Unit,
    onPlayTrack: (PlaylistTrackInput) -> Unit,
    onOpenPlaylists: () -> Unit,
    onInspectUniversalCard: (ChatUniversalSongCard) -> Unit = {},
    savedTrackKeys: Set<String> = emptySet(),
    onSaveTrack: ((PlaylistTrackInput) -> Unit)? = null,
    onSaveJourney: ((String, List<PlaylistTrackInput>, Boolean) -> Unit)? = null,
    chatManager: AgentVoiceManager? = null,
    activeThread: ChatThreadRecord? = null,
    threadKey: String = "",
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val colors = LocalAdaptiveTheme.current
    val primaryAccent = colors.primaryAccent
    val secondaryAccent = colors.secondaryAccent
    val accentLight = colors.accentLight
    val onPrimaryAccent = adaptiveOnAccentColor(primaryAccent)
    val glassFill = colors.cardSurface.copy(alpha = 0.72f)
    val glassBorder = colors.border.copy(alpha = 0.50f)
    val textPrimary = colors.primaryText
    val textSecondary = colors.secondaryText
    val outlineMuted = colors.textMuted

    val listState = rememberLazyListState()
    val scrollScope = rememberCoroutineScope()
    var composerText by remember(threadKey) { mutableStateOf("") }
    var editing by remember(threadKey) { mutableStateOf<AgentChatMessage?>(null) }
    var momentTitle by remember(threadKey) { mutableStateOf<String?>(null) }
    var communityTitle by remember(threadKey) { mutableStateOf<String?>(null) }
    var deletingMoment by remember(threadKey) { mutableStateOf<ChatMusicMoment?>(null) }
    var modeMenu by remember { mutableStateOf(false) }
    val mode = chatManager?.chatMode?.collectAsState()?.value ?: "auto"
    val showActivity = chatManager?.chatPreferences?.collectAsState()?.value?.showActivity ?: true
    val showSummary = chatManager?.chatPreferences?.collectAsState()?.value?.showSummary ?: false
    val responding = chatManager?.chatResponding?.collectAsState()?.value ?: false
    var previewQueue by remember(threadKey) { mutableStateOf(emptyList<Pair<String, String>>()) }
    var previewError by remember(threadKey) { mutableStateOf<String?>(null) }
    val preview = previewQueue.firstOrNull()
    val previewId = preview?.first
    fun advancePreview(finished: Pair<String, String>, failed: Boolean = false) {
        if (previewQueue.firstOrNull() != finished) return
        if (failed) previewError = finished.first
        previewQueue = previewQueue.drop(1)
    }
    DisposableEffect(threadKey, preview) {
        val player = preview?.let { MediaPlayer() }
        if (preview != null && player != null) {
            player.setOnCompletionListener { advancePreview(preview) }
            player.setOnErrorListener { _, _, _ ->
                advancePreview(preview, failed = true)
                true
            }
            runCatching {
                player.setDataSource(preview.second)
                player.setOnPreparedListener {
                    if (previewQueue.firstOrNull() == preview) {
                        runCatching { it.start() }.onFailure { advancePreview(preview, failed = true) }
                    }
                }
                player.prepareAsync()
            }.onFailure { advancePreview(preview, failed = true) }
        }
        onDispose { player?.release() }
    }
    LaunchedEffect(threadKey, preview) {
        if (preview != null) {
            kotlinx.coroutines.delay(30_000)
            advancePreview(preview)
        }
    }
    val pinned by remember { derivedStateOf {
        val info = listState.layoutInfo
        info.totalItemsCount == 0 ||
            (info.visibleItemsInfo.lastOrNull()?.index ?: 0) >= info.totalItemsCount - 2
    } }
    var chooserTrack by remember { mutableStateOf<PlaylistTrackInput?>(null) }

    val registry = remember(context) { MusicProviderRegistry.getInstance(context) }
    val installedProviders = remember(context) { registry.getInstalledProviders() }
    val isThinking = responding || agentState == AgentState.THINKING

    val activityVisible = isThinking && showActivity
    val totalItems = messages.size + if (activityVisible) 1 else 0
    LaunchedEffect(threadKey, totalItems, messages.lastOrNull()?.text?.length) {
        if (totalItems > 0 && pinned) {
            listState.scrollToItem(totalItems - 1)
        }
    }

    val sendCurrentDraft = {
        val clean = composerText.trim()
        if (clean.isNotBlank() && !isThinking) {
            composerText = ""
            onSendMessage(clean)
            scrollScope.launch {
                if (listState.layoutInfo.totalItemsCount > 0) {
                    listState.scrollToItem(listState.layoutInfo.totalItemsCount - 1)
                }
            }
        }
    }

    val copyText = { text: String ->
        context.getSystemService(ClipboardManager::class.java)
            ?.setPrimaryClip(ClipData.newPlainText("TuneMind Chat", text))
    }

    editing?.let { message ->
        var edited by remember(message.id) { mutableStateOf(message.text) }
        StudioFeaturePage("Edit message", onBack = { editing = null }) {
            OutlinedTextField(edited, { edited = it.take(1000) }, label = { Text("Message") },
                modifier = Modifier.fillMaxWidth(), minLines = 5, maxLines = 10)
            Button(enabled = edited.isNotBlank() && edited != message.text, onClick = {
                chatManager?.editChatMessage(message.id, edited)
                editing = null
            }) { Text("Save and resend") }
        }
    }

    momentTitle?.let { title ->
        if (chatManager != null) {
            SaveMusicMomentDialog(
                title = title,
                onClose = { momentTitle = null },
                onSave = chatManager::saveChatMoment
            )
        }
    }
    communityTitle?.let { title ->
        if (chatManager != null) {
            SaveMusicMomentDialog(
                title = title,
                community = true,
                onClose = { communityTitle = null },
                onSave = { moment, result ->
                    chatManager.shareCommunityMemory(moment) { submitted ->
                        if (submitted) android.widget.Toast.makeText(context, "Submitted for review.", android.widget.Toast.LENGTH_SHORT).show()
                        result(submitted)
                    }
                }
            )
        }
    }
    deletingMoment?.let { moment ->
        AlertDialog(
            onDismissRequest = { deletingMoment = null },
            title = { Text("Delete this music moment?") },
            text = { Text(moment.title) },
            confirmButton = { TextButton(onClick = {
                chatManager?.deleteChatMoment(moment.id)
                deletingMoment = null
            }) { Text("Delete") } },
            dismissButton = { TextButton(onClick = { deletingMoment = null }) { Text("Cancel") } }
        )
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .navigationBarsPadding()
            .imePadding()
    ) {
        if (messages.isEmpty() && !isThinking) {
            // ── SCREEN 1: AI COMPANION LANDING (EMPTY STATE) ──
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Spacer(modifier = Modifier.height(12.dp))

                // Luminous Audio Crest
                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .clip(CircleShape)
                        .background(glassFill)
                        .border(1.dp, glassBorder, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Canvas(modifier = Modifier.size(28.dp)) {
                        val barW = 2.5.dp.toPx()
                        val radius = CornerRadius(barW / 2f, barW / 2f)
                        val heights = listOf(0.24f, 0.56f, 0.78f, 0.48f, 0.18f)
                        val barColors = listOf(
                            primaryAccent,
                            secondaryAccent,
                            primaryAccent,
                            accentLight,
                            primaryAccent
                        )
                        val step = size.width / 5f
                        heights.forEachIndexed { idx, frac ->
                            val bh = size.height * frac
                            val x = idx * step + (step - barW) / 2f
                            val y = (size.height - bh) / 2f
                            drawRoundRect(
                                color = barColors[idx],
                                topLeft = Offset(x, y),
                                size = Size(barW, bh),
                                cornerRadius = radius
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(18.dp))

                Text(
                    text = "What are you hearing in your head?",
                    fontFamily = FontFamily.Serif,
                    fontSize = 28.sp,
                    fontWeight = FontWeight.SemiBold,
                    lineHeight = 34.sp,
                    letterSpacing = (-0.4).sp,
                    color = textPrimary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.widthIn(max = 310.dp)
                )

                Spacer(modifier = Modifier.height(10.dp))

                Text(
                    text = "Ask from a few lyrics, explore your listening memory, cure playlist fatigue, or talk live.",
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                    color = textSecondary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.widthIn(max = 300.dp)
                )

                // Live Subtle Now-Playing Awareness Pill
                if (!currentTrackName.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(16.dp))
                    val npMedia = rememberResolvedTrackMedia(
                        title = currentTrackName,
                        artist = artistName
                    )
                    val cleanArtist = artistName?.takeIf {
                        it.isNotBlank() && !it.equals("Unknown Artist", ignoreCase = true)
                    }
                    val sourcePrefix = currentTrackPlayerLabel?.takeIf { it.isNotBlank() }?.let {
                        "Listening on $it: "
                    } ?: "Listening: "
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(glassFill)
                            .border(1.dp, glassBorder, CircleShape)
                            .clickable(enabled = !isThinking) {
                                val about = if (cleanArtist != null) "$currentTrackName by $cleanArtist" else currentTrackName
                                onSendMessage("Tell me about \"$about\" and suggest 3 fresh tracks with a similar groove.")
                            }
                            .padding(horizontal = 12.dp, vertical = 7.dp)
                    ) {
                        if (!npMedia.albumArtUrl.isNullOrBlank()) {
                            AsyncImage(
                                model = ImageRequest.Builder(context)
                                    .data(npMedia.albumArtUrl)
                                    .size(72)
                                    .build(),
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(22.dp)
                                    .clip(CircleShape)
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.MusicNote,
                                contentDescription = null,
                                tint = primaryAccent,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                        Text(
                            text = "$sourcePrefix$currentTrackName · Tap to ask about this",
                            color = textPrimary,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Spacer(modifier = Modifier.height(26.dp))

                // 4 Frosted Starter Prompt Cards (Adaptive Glass Styling)
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val starterItems: List<Triple<ImageVector, Color, Pair<String, () -> Unit>>> = listOf(
                        Triple(
                            Icons.Rounded.MusicNote,
                            primaryAccent,
                            "Find a song from a few remembered words…" to {
                                composerText = "Find the song that goes: "
                            }
                        ),
                        Triple(
                            Icons.Rounded.Psychology,
                            secondaryAccent,
                            "Why am I getting bored of my rotation?" to {
                                onSendMessage("Why am I getting bored of my rotation, and what fresh tracks should I switch to?")
                            }
                        ),
                        Triple(
                            Icons.Rounded.Bedtime,
                            primaryAccent,
                            "Build a late-night focus arc from fresh songs" to {
                                onSendMessage("Build a 5-song late-night focus arc from fresh songs I haven't burned out.")
                            }
                        ),
                        Triple(
                            Icons.Rounded.History,
                            accentLight,
                            "What did I repeat past midnight last week?" to {
                                onSendMessage("What songs have I repeated most lately across my listening history?")
                            }
                        )
                    )
                    starterItems.forEach { (icon, tint, labelAndAction) ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(glassFill)
                                .border(1.dp, glassBorder, RoundedCornerShape(16.dp))
                                .clickable { labelAndAction.second() }
                                .padding(horizontal = 16.dp, vertical = 13.dp)
                        ) {
                            Icon(
                                imageVector = icon,
                                contentDescription = null,
                                tint = tint,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = labelAndAction.first,
                                color = textPrimary,
                                fontSize = 12.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))
            }
        } else {
            // ── SCREEN 2: ACTIVE MUSIC CHAT WITH LIVE RETRIEVAL & COMPACT SONG CARDS ──
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                items(messages, key = { it.id }) { msg ->
                    if (msg.isUser) {
                        Column(horizontalAlignment = Alignment.End, modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            Box(
                                modifier = Modifier
                                    .widthIn(max = 310.dp)
                                    .clip(
                                        RoundedCornerShape(
                                            topStart = 22.dp,
                                            topEnd = 22.dp,
                                            bottomStart = 22.dp,
                                            bottomEnd = 6.dp
                                        )
                                    )
                                    .background(primaryAccent.copy(alpha = 0.14f))
                                    .border(
                                        1.dp,
                                        primaryAccent.copy(alpha = 0.30f),
                                        RoundedCornerShape(
                                            topStart = 22.dp,
                                            topEnd = 22.dp,
                                            bottomStart = 22.dp,
                                            bottomEnd = 6.dp
                                        )
                                    )
                                    .padding(horizontal = 16.dp, vertical = 12.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    if (msg.isFromVoice) {
                                        Icon(
                                            imageVector = Icons.Rounded.Mic,
                                            contentDescription = "Spoken",
                                            tint = primaryAccent,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    }
                                    Text(
                                        text = msg.text,
                                        color = textPrimary,
                                        fontSize = 13.5.sp,
                                        lineHeight = 20.sp
                                    )
                                }
                            }
                        }
                        ChatBranchActions(
                            thread = activeThread, messageId = msg.id, enabled = !isThinking,
                            choose = { chatManager?.chooseChatBranch(it) }
                        )
                        Row {
                            TextButton(onClick = { copyText(msg.text) }) { Text("Copy") }
                            if (chatManager != null) {
                                TextButton(enabled = !isThinking, onClick = { editing = msg }) { Text("Edit") }
                            }
                        }
                        }
                    } else {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            // Subtle ChatGPT/Claude-grade assistant identity crest
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(20.dp)
                                        .clip(CircleShape)
                                        .background(primaryAccent.copy(alpha = 0.16f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.AutoAwesome,
                                        contentDescription = null,
                                        tint = primaryAccent,
                                        modifier = Modifier.size(12.dp)
                                    )
                                }
                                Text(
                                    text = if (msg.isConfirmedMatch) "TuneMind · Confirmed Match" else "TuneMind",
                                    color = if (msg.isConfirmedMatch) colors.success else colors.textMuted,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    letterSpacing = 0.3.sp
                                )
                            }

                            if (showSummary && !msg.approachSummary.isNullOrBlank()) {
                                var expanded by remember(msg.id) { mutableStateOf(false) }
                                TextButton(onClick = { expanded = !expanded }) {
                                    Text(if (expanded) "Hide approach summary" else "Approach summary")
                                }
                                if (expanded) {
                                    Text(msg.approachSummary, color = textSecondary)
                                    Text("A summary written by the model.", color = outlineMuted, fontSize = 11.sp)
                                }
                            }
                            // Collapsible completed tool activity
                            if (showActivity && msg.reasoningSteps.isNotEmpty()) {
                                CompletedReasoningTracePill(steps = msg.reasoningSteps)
                            }

                            // Clean formatted Markdown editorial assistant message
                            if (msg.text.isNotBlank()) {
                                MarkdownChatText(
                                    markdown = msg.text,
                                    primaryTextColor = textPrimary,
                                    secondaryTextColor = textSecondary,
                                    accentColor = primaryAccent
                                )
                            }

                            msg.songStory?.let {
                                ChatSongStoryCard(it)
                                if (chatManager != null && msg.id == messages.lastOrNull()?.id) {
                                    FlowRow {
                                        TextButton(onClick = { momentTitle = it.title }) { Text("Save as a moment") }
                                        TextButton(onClick = { communityTitle = it.title }) { Text("Share a community memory") }
                                    }
                                }
                            }
                            msg.connections?.let { ChatConnectionsCard(it) }
                            if (msg.journeyTracks.isNotEmpty()) {
                                val prefix = "${msg.id}:journey:"
                                val orderedPreviews = msg.journeyTracks.mapIndexedNotNull { index, track ->
                                    track.preview_url?.takeIf { it.startsWith("https://", ignoreCase = true) }
                                        ?.let { "$prefix$index" to it }
                                }
                                val playingJourney = previewId?.startsWith(prefix) == true
                                ChatJourneyCard(
                                    tracks = msg.journeyTracks,
                                    previewIndex = if (playingJourney) previewId?.removePrefix(prefix)?.toIntOrNull() else null,
                                    canPreview = orderedPreviews.isNotEmpty(),
                                    previewUnavailable = previewError?.startsWith(prefix) == true,
                                    onSave = onSaveJourney?.let { save -> { continueInVoice ->
                                        previewQueue = emptyList()
                                        save(msg.id, msg.journeyTracks, continueInVoice)
                                    } },
                                    onPlayTrack = { track ->
                                        previewQueue = emptyList()
                                        onPlayTrack(track)
                                    },
                                    onPreview = {
                                        previewError = null
                                        previewQueue = if (playingJourney) emptyList() else orderedPreviews
                                    }
                                )
                            }
                            msg.eras.forEach { era ->
                                ChatEraCard(era) { row ->
                                    if (!isThinking) onSendMessage("Tell me the story of \"${row.title}\" by ${row.artist}.")
                                }
                            }
                            if (msg.moments.isNotEmpty()) {
                                ChatTimelineCard(msg.moments, onDelete = { deletingMoment = it })
                            }

                            // Inline Universal Song Card (rendered selectively when inspecting a track's memory/life)
                            msg.universalCard?.let { uCard ->
                                val uTrackInput = PlaylistTrackInput(
                                    title = uCard.title,
                                    artist = uCard.artist,
                                    album = uCard.album,
                                    album_art_url = uCard.albumArtUrl,
                                    track_id = uCard.recordingId,
                                    source_player = if (uCard.isInLocalFiles) "local_files" else null
                                )
                                val uKey = TrackIdentityResolver.buildNormalizedMatchKey(uCard.title, uCard.artist)
                                ChatUniversalSongCardView(
                                    card = uCard,
                                    isSaved = uKey in savedTrackKeys,
                                    onSave = onSaveTrack?.let { cb -> { cb(uTrackInput) } },
                                    onPlay = { onPlayTrack(uTrackInput) },
                                    onInspect = { onInspectUniversalCard(uCard) }
                                )
                            }

                            // Ranked Top Charts Card (rendered selectively for chart queries)
                            if (msg.chartEntries.isNotEmpty()) {
                                ChatChartListCard(
                                    chartTitle = msg.chartTitle ?: "Top Charts",
                                    entries = msg.chartEntries,
                                    onPlayEntry = { entry ->
                                        onPlayTrack(
                                            PlaylistTrackInput(
                                                title = entry.title,
                                                artist = entry.artist,
                                                album = entry.album,
                                                album_art_url = entry.albumArtUrl,
                                                genre = entry.genre,
                                                track_id = entry.trackId
                                            )
                                        )
                                    },
                                    onChoosePlayer = { entry ->
                                        chooserTrack = PlaylistTrackInput(
                                            title = entry.title,
                                            artist = entry.artist,
                                            album = entry.album,
                                            album_art_url = entry.albumArtUrl,
                                            genre = entry.genre,
                                            track_id = entry.trackId
                                        )
                                    }
                                )
                            }

                            // Compact Interactive Song Cards (Stitch Screen 2 + Music Graph Detective up to 3 cards)
                            if (msg.tracks.isNotEmpty()) {
                                val isDetectiveTurn = !msg.graphQuestion.isNullOrBlank() || msg.graphOptions.isNotEmpty()
                                val cardsToRender = if (isDetectiveTurn) msg.tracks.take(3) else msg.tracks
                                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                    cardsToRender.forEach { track ->
                                        val tKey = TrackIdentityResolver.buildNormalizedMatchKey(track.title, track.artist)
                                        StitchCompactSongCard(
                                            track = track,
                                            defaultPlayerName = defaultPlayerName,
                                            isSaved = tKey in savedTrackKeys,
                                            onSave = onSaveTrack?.let { cb -> { cb(track) } },
                                            onConfirmMatch = if (isDetectiveTurn && !isThinking) {
                                                {
                                                    val by = if (track.artist.isNotBlank()) " by ${track.artist}" else ""
                                                    onSendMessage("That's it — \"${track.title}\"$by")
                                                }
                                            } else null,
                                            onPlay = { onPlayTrack(track) },
                                            onChoosePlayer = { chooserTrack = track },
                                            onCardTap = {
                                                val by = if (track.artist.isNotBlank()) " by ${track.artist}" else ""
                                                onSendMessage("Tell me why \"${track.title}\"$by fits and show 2 more like it.")
                                            }
                                        )
                                        val by = track.artist.takeIf { it.isNotBlank() }?.let { " by $it" }.orEmpty()
                                        val latest = msg.id == messages.lastOrNull()?.id
                                        val preview = track.preview_url?.takeIf { it.startsWith("https://", ignoreCase = true) }
                                        val id = "${msg.id}:$tKey"
                                        FlowRow(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                                            if (preview != null) {
                                                TextButton(onClick = {
                                                    previewError = null
                                                    previewQueue = if (previewId == id) emptyList() else listOf(id to preview)
                                                }) { Text(if (previewId == id) "Stop preview" else "Preview") }
                                            }
                                            if (latest) {
                                                TextButton(enabled = !isThinking, onClick = {
                                                    onSendMessage("Tell me the story of \"${track.title}\"$by.")
                                                }) { Text("Story") }
                                                TextButton(enabled = !isThinking, onClick = {
                                                    onSendMessage("Find more songs like \"${track.title}\"$by.")
                                                }) { Text("More like this") }
                                                if (isDetectiveTurn) {
                                                    TextButton(enabled = !isThinking, onClick = {
                                                        onSendMessage("Not \"${track.title}\"$by. Exclude it from the shortlist.")
                                                    }) { Text("Not it") }
                                                }
                                                if (msg.isConfirmedMatch && chatManager != null) {
                                                    TextButton(onClick = { momentTitle = track.title }) { Text("Save as a moment") }
                                                }
                                            }
                                        }
                                        if (previewError == id) Text("Preview unavailable", color = textSecondary)
                                    }
                                }
                            }

                            // Upgraded Playlist Card when AI creates/proposes a mix
                            if (msg.playlistTracks.isNotEmpty()) {
                                StitchPlaylistDraftCard(
                                    playlistName = msg.playlistName?.takeIf { it.isNotBlank() } ?: "TuneMind Mix",
                                    tracks = msg.playlistTracks,
                                    onPlayFirst = { onPlayTrack(msg.playlistTracks.first()) },
                                    onPlayTrack = onPlayTrack,
                                    onOpenPlaylists = onOpenPlaylists
                                )
                                if (msg.journeyTracks.isEmpty()) {
                                    onSaveJourney?.let { save ->
                                        ChatJourneyActions { continueInVoice ->
                                            previewQueue = emptyList()
                                            save(msg.id, msg.playlistTracks, continueInVoice)
                                        }
                                    }
                                }
                            }

                            // Discriminating question highlight during Detective turns
                            if (!msg.graphQuestion.isNullOrBlank()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(14.dp))
                                        .background(primaryAccent.copy(alpha = 0.10f))
                                        .border(0.8.dp, primaryAccent.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
                                        .padding(horizontal = 12.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.AutoAwesome,
                                        contentDescription = null,
                                        tint = primaryAccent,
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Text(
                                        text = msg.graphQuestion,
                                        color = textPrimary,
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                            }

                            // Context-Aware Dynamic Follow-Up & Detective Option Chips
                            val followUps = msg.graphOptions.ifEmpty {
                                msg.followUpSuggestions.ifEmpty {
                                    val leadTitle = msg.tracks.firstOrNull()?.title
                                    if (msg.tracks.isNotEmpty() && msg.playlistTracks.isEmpty()) {
                                        listOfNotNull(
                                            "Make a playlist from these",
                                            leadTitle?.let { "Check $it history" }
                                        )
                                    } else {
                                        emptyList()
                                    }
                                }
                            }
                            if (followUps.isNotEmpty() && msg.id == messages.lastOrNull()?.id && !isThinking) {
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    followUps.forEach { suggestion ->
                                        Box(
                                            modifier = Modifier
                                                .clip(CircleShape)
                                                .background(glassFill)
                                                .border(1.dp, glassBorder, CircleShape)
                                                .clickable(enabled = !isThinking) { onSendMessage(suggestion) }
                                                .padding(horizontal = 13.dp, vertical = 7.dp)
                                        ) {
                                            Text(
                                                text = suggestion,
                                                color = textPrimary,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Medium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                            if (msg.chatStatus == "stopped" || msg.chatStatus == "error") {
                                Text(msg.flowNote ?: "Stopped", color = textSecondary)
                                if (msg.chatStatus == "stopped" && msg.id == messages.lastOrNull()?.id) {
                                    TextButton(enabled = !isThinking, onClick = { onSendMessage("Please continue.") }) {
                                        Text("Continue")
                                    }
                                }
                            }
                            if (msg.chatStatus != "streaming" && chatManager != null) {
                                FlowRow(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                    if (msg.text.isNotBlank()) TextButton(onClick = { copyText(msg.text) }) { Text("Copy") }
                                    TextButton(enabled = !isThinking, onClick = { chatManager.regenerateChatMessage(msg.id) }) {
                                        Text(if (msg.chatStatus == "error") "Retry" else "Regenerate")
                                    }
                                    if (msg.chatStatus == "complete") {
                                        TextButton(enabled = !isThinking, onClick = { chatManager.reactToChatMessage(msg.id, 1) }) {
                                            Text(if (msg.feedback == 1) "Helpful ✓" else "Helpful")
                                        }
                                        TextButton(enabled = !isThinking, onClick = { chatManager.reactToChatMessage(msg.id, -1) }) {
                                            Text(if (msg.feedback == -1) "Not helpful ✓" else "Not helpful")
                                        }
                                    }
                                }
                                ChatBranchActions(
                                    thread = activeThread, messageId = msg.id, enabled = !isThinking,
                                    choose = chatManager::chooseChatBranch
                                )
                            }
                        }
                    }
                }

                // Sleek Real-Time Streamed Reasoning & Tool-Calling Timeline
                if (activityVisible) {
                    item(key = "live_retrieval_stream") {
                        LiveReasoningStream(steps = thinkingSteps)
                    }
                }
            }
        }

        if (!pinned && totalItems > 0) {
            TextButton(onClick = { scrollScope.launch { listState.scrollToItem(totalItems - 1) } }) { Text("Jump to latest") }
        }
        if (chatManager != null) {
            val modes = mapOf("auto" to "Auto", "find" to "Find", "explore" to "Explore", "time" to "Time", "personal" to "My life")
            Box(Modifier.padding(horizontal = 14.dp)) {
                TextButton(enabled = !isThinking, onClick = { modeMenu = true }) { Text(modes[mode] ?: "Auto") }
                DropdownMenu(expanded = modeMenu, onDismissRequest = { modeMenu = false }) {
                    modes.forEach { (key, label) ->
                        DropdownMenuItem(text = { Text(label) }, onClick = {
                            chatManager.selectChatMode(key)
                            modeMenu = false
                        })
                    }
                }
            }
        }

        // Bottom Anchored Floating Glass Composer Pill (`28.dp` radius)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(top = 6.dp, bottom = 14.dp)
        ) {
            val hasText = composerText.isNotBlank()
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(28.dp))
                    .background(glassFill)
                    .border(1.dp, glassBorder, RoundedCornerShape(28.dp))
                    .padding(start = 10.dp, end = 8.dp, top = 7.dp, bottom = 7.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .clickable {
                            composerText = if (composerText.isBlank()) "Find the song that goes: " else composerText
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = "Song Detective prompt",
                        tint = primaryAccent,
                        modifier = Modifier.size(18.dp)
                    )
                }

                Box(
                    modifier = Modifier.weight(1f),
                    contentAlignment = Alignment.CenterStart
                ) {
                    if (composerText.isEmpty()) {
                        Text(
                            text = if (messages.isEmpty()) "Describe a song, drop lyrics, or ask TuneMind…"
                            else "Ask a follow-up or refine the vibe…",
                            color = outlineMuted,
                            fontSize = 13.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    BasicTextField(
                        value = composerText,
                        onValueChange = { composerText = it.take(1000) },
                        textStyle = TextStyle(
                            color = textPrimary,
                            fontSize = 13.5.sp,
                            lineHeight = 20.sp
                        ),
                        cursorBrush = SolidColor(primaryAccent),
                        maxLines = 4,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                        keyboardActions = KeyboardActions(onSend = { sendCurrentDraft() }),
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                if (responding && chatManager != null) {
                    TextButton(onClick = chatManager::stopChatResponse) { Text("Stop") }
                } else if (hasText) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .clickable { onSwitchToVoice() },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Mic,
                            contentDescription = "Switch to Voice Mode",
                            tint = textSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }

                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(if (!isThinking) primaryAccent else primaryAccent.copy(alpha = 0.4f))
                            .clickable(enabled = !isThinking) { sendCurrentDraft() },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.ArrowUpward,
                            contentDescription = "Send",
                            tint = onPrimaryAccent,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                } else {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .shadow(
                                elevation = 12.dp,
                                shape = CircleShape,
                                ambientColor = primaryAccent,
                                spotColor = primaryAccent
                            )
                            .clip(CircleShape)
                            .background(primaryAccent)
                            .clickable { onSwitchToVoice() },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.GraphicEq,
                            contentDescription = "Start Voice Mode",
                            tint = onPrimaryAccent,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }

    chooserTrack?.let { target ->
        MusicPlayerChooserSheet(
            trackTitle = target.title,
            trackArtist = target.artist,
            installedProviders = installedProviders,
            onSelectPlayer = { providerId, rememberAsDefault ->
                if (rememberAsDefault) {
                    registry.setPreferredProviderId(providerId)
                }
                val provider = registry.getProvider(providerId)
                if (providerId == LocalFilesAudioProvider.PROVIDER_ID) {
                    if (!TuneMindInAppPlayer.playLocalMatch(context, target.title, target.artist)) {
                        onPlayTrack(target)
                    }
                } else {
                    MusicPlayerAutoLauncher.openFullTrackExternally(
                        context = context,
                        title = target.title,
                        artist = target.artist,
                        packageName = provider.packageName.ifBlank { providerId },
                        displayName = MusicPlayerUiHelper.shortDisplayName(provider),
                        explicitUrlOrDeepLink = target.spotify_uri
                    )
                }
                chooserTrack = null
            },
            onDismiss = { chooserTrack = null }
        )
    }
}

@Composable
private fun LiveReasoningStream(steps: List<AgentReasoningStep>) {
    val colors = LocalAdaptiveTheme.current
    val primaryAccent = colors.primaryAccent
    val secondaryAccent = colors.secondaryAccent

    val infiniteTransition = rememberInfiniteTransition(label = "live_reason_shimmer")
    val pulseAlpha by infiniteTransition.animateFloat(
        initialValue = 0.35f,
        targetValue = 1.0f,
        animationSpec = infiniteRepeatable(
            animation = tween(720, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "reason_pulse"
    )

    val safeSteps = if (steps.isNotEmpty()) {
        steps
    } else {
        listOf(AgentReasoningStep("Reasoning across TuneMind…", isCompleted = false))
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .animateContentSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(20.dp)
                    .clip(CircleShape)
                    .background(primaryAccent.copy(alpha = 0.14f + 0.12f * pulseAlpha)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.AutoAwesome,
                    contentDescription = null,
                    tint = primaryAccent,
                    modifier = Modifier.size(12.dp)
                )
            }
            Text(
                text = "TuneMind",
                color = colors.textMuted,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.SemiBold,
                letterSpacing = 0.3.sp
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            safeSteps.forEach { step ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(9.dp)
                ) {
                    if (step.isCompleted) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = primaryAccent.copy(alpha = 0.72f),
                            modifier = Modifier.size(13.dp)
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .size(13.dp)
                                .clip(CircleShape)
                                .background(secondaryAccent.copy(alpha = 0.18f * pulseAlpha)),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(primaryAccent.copy(alpha = pulseAlpha))
                            )
                        }
                    }
                    Text(
                        text = step.label,
                        color = if (step.isCompleted) {
                            colors.textMuted
                        } else {
                            colors.primaryText.copy(alpha = 0.65f + 0.35f * pulseAlpha)
                        },
                        fontSize = 12.5.sp,
                        fontWeight = if (step.isCompleted) FontWeight.Normal else FontWeight.Medium,
                        lineHeight = 18.sp
                    )
                }
            }
        }
    }
}

@Composable
private fun SaveMusicMomentDialog(
    title: String,
    community: Boolean = false,
    onClose: () -> Unit,
    onSave: (ChatMusicMoment, (Boolean) -> Unit) -> Unit
) {
    val theme = LocalAdaptiveTheme.current
    val id = remember(title) { java.util.UUID.randomUUID().toString() }
    var note by remember(title) { mutableStateOf("") }
    var dateText by remember(title) { mutableStateOf("") }
    var saving by remember(title) { mutableStateOf(false) }
    var error by remember(title) { mutableStateOf(false) }
    val parsedDate = dateText.takeIf { it.length == 10 }?.let {
        runCatching { java.time.LocalDate.parse(it) }.getOrNull()
    }
    StudioFeaturePage(if (community) "Share a memory" else "Save a music moment", onBack = { if (!saving) onClose() }) {
                Text(title, color = theme.primaryText, fontWeight = FontWeight.SemiBold)
                Text(if (community) "Approved submissions appear as unverified community memories. Leave out personal details and lyrics."
                    else "This note is private to your account. If you ask Chat to recall it, the note may be sent to the AI provider.",
                    color = theme.secondaryText)
                OutlinedTextField(note, { note = it.take(if (community) 500 else 1200) }, label = { Text("Your memory") },
                    modifier = Modifier.fillMaxWidth(), minLines = 5, maxLines = 10)
                if (!community) OutlinedTextField(dateText, { dateText = it.take(10) },
                    label = { Text("Date (YYYY-MM-DD, optional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                if (error) Text(if (community) "Could not submit the memory. Check your sign-in or daily limit."
                    else "Could not save the moment. Check your TuneMind sign-in and retry.", color = theme.error)
            Button(enabled = !saving && note.isNotBlank() && (dateText.isBlank() || parsedDate != null), onClick = {
                saving = true
                onSave(ChatMusicMoment(id, title.take(160), note.trim(), parsedDate?.toString())) { saved ->
                    saving = false
                    error = !saved
                    if (saved) onClose()
                }
            }) { Text(if (saving) "Saving…" else if (community) "Submit for review" else "Save moment") }
    }
}

@Composable
private fun ChatEraCard(era: ChatEraSnapshot, onStory: (ChatEraSnapshot.ChartRow) -> Unit) {
    val theme = LocalAdaptiveTheme.current
    val uriHandler = LocalUriHandler.current
    val groups = era.charts.groupBy { it.chart }
    var chart by remember(era.year, era.region) { mutableStateOf(groups.keys.firstOrNull()) }
    SoftGlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(14.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("${era.year} · ${if (era.region == "GLOBAL") "Worldwide" else era.region}",
                color = theme.primaryText, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Text(if (era.coverage == "sourced") "Sourced chart data" else if (era.coverage == "partial") "Partial coverage" else "No chart coverage",
                color = theme.secondaryText, fontSize = 12.sp)
            if (groups.isEmpty()) Text("TuneMind has no sourced chart for this year and region.", color = theme.secondaryText)
            if (groups.size > 1) {
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    groups.keys.forEach { key -> TextButton(onClick = { chart = key }) {
                        Text(key, fontWeight = if (key == chart) FontWeight.Bold else FontWeight.Normal)
                    } }
                }
            } else if (chart != null) Text(chart.orEmpty(), color = theme.secondaryText)
            val rows = groups[chart].orEmpty()
            rows.forEach { row ->
                TextButton(onClick = { onStory(row) }) {
                    Text("${row.rank}. ${row.title} · ${row.artist}", color = theme.primaryText)
                }
            }
            val sources = rows.map { it.source }.distinct().filter { android.net.Uri.parse(it).scheme == "https" }
            sources.forEachIndexed { index, url ->
                TextButton(onClick = { runCatching { uriHandler.openUri(url) } }) {
                    Text("Source ${index + 1} · ${android.net.Uri.parse(url).host.orEmpty()}")
                }
            }
        }
    }
}

@Composable
private fun ChatTimelineCard(moments: List<ChatMusicMoment>, onDelete: (ChatMusicMoment) -> Unit) {
    val theme = LocalAdaptiveTheme.current
    SoftGlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(14.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Your music timeline", color = theme.primaryText, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            moments.groupBy { it.date?.take(4) ?: "Undated" }.forEach { (year, entries) ->
                Text(year, color = theme.primaryAccent, fontWeight = FontWeight.SemiBold)
                entries.forEach { entry ->
                    Text(entry.title, color = theme.primaryText, fontWeight = FontWeight.SemiBold)
                    Text(entry.note, color = theme.secondaryText)
                    TextButton(onClick = { onDelete(entry) }) { Text("Delete moment") }
                }
            }
        }
    }
}

@Composable
private fun ChatBranchActions(
    thread: ChatThreadRecord?,
    messageId: String,
    enabled: Boolean,
    choose: (String) -> Unit
) {
    val all = thread?.messages ?: return
    val message = all.firstOrNull { it.id == messageId } ?: return
    val siblings = all.filter { it.parentId == message.parentId }
    if (siblings.size < 2) return
    val index = siblings.indexOfFirst { it.id == messageId }
    Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton(enabled = enabled && index > 0, onClick = { choose(siblings[index - 1].id) }) {
            Text("Previous")
        }
        Text("${index + 1} / ${siblings.size}", color = LocalAdaptiveTheme.current.secondaryText)
        TextButton(enabled = enabled && index < siblings.lastIndex, onClick = { choose(siblings[index + 1].id) }) {
            Text("Next")
        }
    }
}

@Composable
private fun ChatSongStoryCard(story: ChatSongStory) {
    val colors = LocalAdaptiveTheme.current
    SoftGlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(14.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(
                text = listOfNotNull(story.title, story.year?.toString()).joinToString(" · "),
                color = colors.primaryText,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold
            )
            if (story.relations.isEmpty()) {
                Text(
                    text = "The Music Graph has no indexed relationships for this song yet.",
                    color = colors.secondaryText,
                    fontSize = 13.sp
                )
            }
            val sections = story.relations.groupBy { edge ->
                when {
                    edge.kind == "sampled" && (edge.sourceId?.let { it == story.songId } ?: (edge.subject == story.title)) -> "Samples"
                    edge.kind == "sampled" -> "Sampled by"
                    edge.kind == "covered" -> "Covers"
                    edge.kind in setOf("performed_by", "featured", "produced_by") -> "Credits"
                    edge.kind in setOf("about_theme", "has_mood") -> "Themes and mood"
                    else -> "Connections"
                }
            }
            sections.forEach { (section, edges) ->
                Text(section, color = colors.primaryAccent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                edges.forEach { ChatRelationship(it) }
            }
        }
    }
}

@Composable
private fun ChatJourneyCard(
    tracks: List<PlaylistTrackInput>,
    previewIndex: Int?,
    canPreview: Boolean,
    previewUnavailable: Boolean,
    onSave: ((Boolean) -> Unit)?,
    onPlayTrack: (PlaylistTrackInput) -> Unit,
    onPreview: () -> Unit
) {
    val colors = LocalAdaptiveTheme.current
    SoftGlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(14.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Listening journey", color = colors.primaryText, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            if (onSave != null) ChatJourneyActions(onSave)
            if (canPreview) {
                TextButton(onClick = onPreview) {
                    Text(if (previewIndex != null) "Stop previews" else "Play previews in order")
                }
            }
            if (previewUnavailable) Text("A preview was unavailable", color = colors.secondaryText)
            tracks.forEachIndexed { index, track ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(9.dp)
                ) {
                    if (!track.album_art_url.isNullOrBlank()) {
                        AsyncImage(
                            model = track.album_art_url,
                            contentDescription = null,
                            modifier = Modifier.size(38.dp).clip(RoundedCornerShape(6.dp)),
                            contentScale = ContentScale.Crop
                        )
                    }
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("${index + 1}. ${track.title}", color = colors.primaryText, fontWeight = FontWeight.Medium)
                        if (track.artist.isNotBlank()) Text(track.artist, color = colors.secondaryText, fontSize = 12.sp)
                        track.reason?.let { Text(it, color = colors.secondaryText, fontSize = 12.sp) }
                        if (previewIndex == index) Text("Playing preview", color = colors.primaryText, fontSize = 12.sp)
                    }
                    TextButton(onClick = { onPlayTrack(track) }) { Text("Play") }
                }
            }
        }
    }
}

@Composable
private fun ChatJourneyActions(onSave: (Boolean) -> Unit) {
    val accent = LocalAdaptiveTheme.current.primaryAccent
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        TextButton(onClick = { onSave(false) }) { Text("Save journey", color = accent) }
        TextButton(onClick = { onSave(true) }) { Text("Continue in Voice", color = accent) }
    }
}

@Composable
private fun ChatConnectionsCard(connections: ChatConnections) {
    val colors = LocalAdaptiveTheme.current
    SoftGlassCard(modifier = Modifier.fillMaxWidth(), contentPadding = PaddingValues(14.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Music connections", color = colors.primaryText, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            if (connections.path.isNotEmpty()) {
                Text(connections.path.joinToString(" → "), color = colors.secondaryText)
            }
            connections.relations.forEach { ChatRelationship(it) }
        }
    }
}

@Composable
private fun ChatRelationship(edge: ChatSongStory.Relation) {
    val colors = LocalAdaptiveTheme.current
    val uriHandler = LocalUriHandler.current
    val relation = when (edge.kind) {
                    "sampled" -> "sampled"
                    "covered" -> "covered"
                    "performed_by" -> "was performed by"
                    "featured" -> "featured"
                    "produced_by" -> "was produced by"
                    "from_scene" -> "came from the scene"
                    "influenced_by" -> "was influenced by"
                    "has_genre" -> "is classified as"
                    "about_theme" -> "explores"
                    "has_mood" -> "has a mood of"
                    else -> edge.kind.replace('_', ' ')
    }
    val provenance = when (edge.provenance) {
                    "inferred" -> "AI-inferred"
                    "user_confirmed" -> "User-confirmed"
                    "fact" -> if (edge.sourceApi == "musicbrainz") "MusicBrainz" else "Indexed fact"
                    else -> "Source unverified"
    }
    val source = edge.sourceUrl?.takeIf { it.startsWith("https://musicbrainz.org/") }
    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
        Text(
            text = "${edge.subject} $relation ${edge.target}",
            color = colors.primaryText, fontSize = 13.sp, lineHeight = 18.sp
        )
        if (source != null) {
            TextButton(onClick = { runCatching { uriHandler.openUri(source) } }) { Text(provenance) }
        } else {
            Text(provenance, color = colors.secondaryText, fontSize = 11.sp)
        }
    }
}

@Composable
private fun MarkdownChatText(
    markdown: String,
    primaryTextColor: Color,
    secondaryTextColor: Color,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    val lines = remember(markdown) {
        markdown.replace("\r\n", "\n").lines()
    }
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        var idx = 0
        while (idx < lines.size) {
            val raw = lines[idx].trimEnd()
            val trimmed = raw.trim()
            if (trimmed.isBlank()) {
                idx++
                continue
            }
            when {
                trimmed.startsWith("### ") || trimmed.startsWith("## ") || trimmed.startsWith("# ") -> {
                    val levelPrefixLen = when {
                        trimmed.startsWith("### ") -> 4
                        trimmed.startsWith("## ") -> 3
                        else -> 2
                    }
                    val headingText = trimmed.drop(levelPrefixLen).trim()
                    Text(
                        text = parseInlineMarkdown(headingText, primaryTextColor, accentColor),
                        color = primaryTextColor,
                        fontSize = if (levelPrefixLen == 2) 17.sp else 15.5.sp,
                        fontWeight = FontWeight.Bold,
                        lineHeight = 23.sp,
                        modifier = Modifier.padding(top = 4.dp, bottom = 1.dp)
                    )
                    idx++
                }
                trimmed.startsWith("- ") || trimmed.startsWith("* ") || trimmed.startsWith("• ") -> {
                    val bulletBody = trimmed.drop(2).trim()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 4.dp),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = "•",
                            color = accentColor,
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Bold,
                            lineHeight = 23.sp
                        )
                        Text(
                            text = parseInlineMarkdown(bulletBody, primaryTextColor, accentColor),
                            color = primaryTextColor,
                            fontSize = 15.sp,
                            lineHeight = 23.sp,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    idx++
                }
                Regex("^\\d+\\.\\s+.+$").matches(trimmed) -> {
                    val dotPos = trimmed.indexOf('.')
                    val numPrefix = trimmed.substring(0, dotPos + 1)
                    val itemBody = trimmed.substring(dotPos + 1).trim()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 4.dp),
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        Text(
                            text = numPrefix,
                            color = secondaryTextColor,
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            lineHeight = 23.sp
                        )
                        Text(
                            text = parseInlineMarkdown(itemBody, primaryTextColor, accentColor),
                            color = primaryTextColor,
                            fontSize = 15.sp,
                            lineHeight = 23.sp,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    idx++
                }
                else -> {
                    val paragraphLines = mutableListOf(trimmed)
                    var nextIdx = idx + 1
                    while (nextIdx < lines.size) {
                        val nextTrim = lines[nextIdx].trim()
                        if (
                            nextTrim.isBlank() ||
                            nextTrim.startsWith("#") ||
                            nextTrim.startsWith("- ") ||
                            nextTrim.startsWith("* ") ||
                            nextTrim.startsWith("• ") ||
                            Regex("^\\d+\\.\\s+.+$").matches(nextTrim)
                        ) {
                            break
                        }
                        paragraphLines.add(nextTrim)
                        nextIdx++
                    }
                    Text(
                        text = parseInlineMarkdown(paragraphLines.joinToString(" "), primaryTextColor, accentColor),
                        color = primaryTextColor,
                        fontSize = 15.sp,
                        lineHeight = 23.sp
                    )
                    idx = nextIdx
                }
            }
        }
    }
}

private fun parseInlineMarkdown(
    text: String,
    primaryTextColor: Color,
    accentColor: Color
) = buildAnnotatedString {
    var i = 0
    while (i < text.length) {
        when {
            text.startsWith("**", i) -> {
                val end = text.indexOf("**", i + 2)
                if (end > i + 2) {
                    withStyle(SpanStyle(fontWeight = FontWeight.SemiBold, color = primaryTextColor)) {
                        append(text.substring(i + 2, end))
                    }
                    i = end + 2
                } else {
                    append(text[i])
                    i++
                }
            }
            text[i] == '*' -> {
                val end = text.indexOf('*', i + 1)
                if (end > i + 1) {
                    withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
                        append(text.substring(i + 1, end))
                    }
                    i = end + 1
                } else {
                    append(text[i])
                    i++
                }
            }
            text[i] == '`' -> {
                val end = text.indexOf('`', i + 1)
                if (end > i + 1) {
                    withStyle(
                        SpanStyle(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 13.sp,
                            background = accentColor.copy(alpha = 0.14f),
                            color = primaryTextColor
                        )
                    ) {
                        append(" ${text.substring(i + 1, end)} ")
                    }
                    i = end + 1
                } else {
                    append(text[i])
                    i++
                }
            }
            else -> {
                append(text[i])
                i++
            }
        }
    }
}

@Composable
private fun CompletedReasoningTracePill(steps: List<String>) {
    val colors = LocalAdaptiveTheme.current
    val primaryAccent = colors.primaryAccent
    val glassFill = colors.cardSurface.copy(alpha = 0.72f)
    val glassBorder = colors.border.copy(alpha = 0.50f)
    var expanded by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .animateContentSize()
            .clip(RoundedCornerShape(16.dp))
            .background(glassFill)
            .border(1.dp, glassBorder, RoundedCornerShape(16.dp))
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
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = null,
                    tint = primaryAccent,
                    modifier = Modifier.size(14.dp)
                )
                Text(
                    text = "Searched & reasoned · ${steps.size} steps",
                    color = colors.accentLight,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium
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
                            tint = primaryAccent.copy(alpha = 0.85f),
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
private fun StitchCompactSongCard(
    track: PlaylistTrackInput,
    defaultPlayerName: String,
    isSaved: Boolean = false,
    onSave: (() -> Unit)? = null,
    onConfirmMatch: (() -> Unit)? = null,
    onPlay: () -> Unit,
    onChoosePlayer: () -> Unit,
    onCardTap: () -> Unit
) {
    val context = LocalContext.current
    val colors = LocalAdaptiveTheme.current
    val primaryAccent = colors.primaryAccent
    val onPrimaryAccent = adaptiveOnAccentColor(primaryAccent)
    val glassFill = colors.cardSurface.copy(alpha = 0.72f)
    val glassBorder = colors.border.copy(alpha = 0.50f)

    val resolvedMedia = rememberResolvedTrackMedia(
        title = track.title,
        artist = track.artist,
        spotifyUri = track.spotify_uri,
        fallbackAlbumArtUrl = track.album_art_url
    )
    val effectiveArt = track.album_art_url?.takeIf { it.isNotBlank() } ?: resolvedMedia.albumArtUrl

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(glassFill)
            .border(1.dp, glassBorder, RoundedCornerShape(20.dp))
            .clickable { onCardTap() }
            .padding(12.dp)
    ) {
        if (!effectiveArt.isNullOrBlank()) {
            AsyncImage(
                model = ImageRequest.Builder(context)
                    .data(effectiveArt)
                    .size(144)
                    .build(),
                contentDescription = "${track.title} artwork",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(12.dp))
            )
        } else {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.elevatedSurface)
                    .border(1.dp, glassBorder, RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.MusicNote,
                    contentDescription = null,
                    tint = primaryAccent,
                    modifier = Modifier.size(22.dp)
                )
            }
        }

        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = track.title,
                    color = colors.primaryText,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (track.is_ai_inferred || track.provenance_label.equals("AI-inferred", ignoreCase = true)) {
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(colors.warning.copy(alpha = 0.16f))
                            .padding(horizontal = 6.dp, vertical = 2.dp)
                    ) {
                        Text(
                            text = "AI-inferred",
                            color = colors.warning,
                            fontSize = 9.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                    }
                } else if (!track.spotify_uri.isNullOrBlank() || defaultPlayerName.contains("Spotify", ignoreCase = true)) {
                    SpotifyAttributionBadge()
                }
            }
            val subline = listOfNotNull(
                track.artist.takeIf { it.isNotBlank() },
                track.reason?.takeIf { it.isNotBlank() } ?: track.genre?.takeIf { it.isNotBlank() }
            ).joinToString(" · ").ifBlank { "Verified Track" }
            Text(
                text = subline,
                color = colors.secondaryText,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (onConfirmMatch != null) {
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(colors.success.copy(alpha = 0.16f))
                        .border(1.dp, colors.success.copy(alpha = 0.48f), CircleShape)
                        .clickable { onConfirmMatch() }
                        .padding(horizontal = 9.dp, vertical = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = "That's it",
                        color = colors.success,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                }
            }
            if (onSave != null) {
                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(if (isSaved) Color(0xFFFB7185).copy(alpha = 0.16f) else glassFill)
                        .border(1.dp, if (isSaved) Color(0xFFFB7185).copy(alpha = 0.45f) else glassBorder, CircleShape)
                        .clickable { onSave() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isSaved) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                        contentDescription = if (isSaved) "Saved" else "Save ${track.title}",
                        tint = if (isSaved) Color(0xFFFB7185) else colors.secondaryText,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(primaryAccent)
                    .clickable { onPlay() },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = "Play ${track.title}",
                    tint = onPrimaryAccent,
                    modifier = Modifier.size(20.dp)
                )
            }
            Box(
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(glassFill)
                    .border(1.dp, glassBorder, CircleShape)
                    .clickable { onChoosePlayer() },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.MoreHoriz,
                    contentDescription = "Switch player for ${track.title}",
                    tint = colors.secondaryText,
                    modifier = Modifier.size(16.dp)
                )
            }
        }
    }
}

private fun formatTrackDurationLabel(durationMs: Long?): String? {
    val ms = durationMs ?: return null
    if (ms <= 0L) return null
    val totalSec = ms / 1000L
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return "%d:%02d".format(mins, secs)
}

private fun formatPlaylistTotalDuration(totalMs: Long): String? {
    if (totalMs <= 0L) return null
    val totalSec = totalMs / 1000L
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return if (mins >= 60L) {
        val hrs = mins / 60L
        val remMins = mins % 60L
        "${hrs}h ${remMins}m"
    } else if (mins > 0L) {
        "${mins}m ${secs}s"
    } else {
        "${secs}s"
    }
}

@Composable
private fun StitchPlaylistDraftCard(
    playlistName: String,
    tracks: List<PlaylistTrackInput>,
    onPlayFirst: () -> Unit,
    onPlayTrack: (PlaylistTrackInput) -> Unit,
    onOpenPlaylists: () -> Unit
) {
    val context = LocalContext.current
    val colors = LocalAdaptiveTheme.current
    val primaryAccent = colors.primaryAccent
    val glassFill = colors.cardSurface.copy(alpha = 0.72f)
    val glassBorder = colors.border.copy(alpha = 0.45f)
    val totalDurationMs = remember(tracks) {
        tracks.sumOf { (it.duration_ms ?: 0L).coerceAtLeast(0L) }
    }
    val totalDurationText = formatPlaylistTotalDuration(totalDurationMs)
    val subtitleCount = "${tracks.size} song${if (tracks.size == 1) "" else "s"}" +
        if (totalDurationText != null) " · $totalDurationText" else ""

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(glassFill)
            .border(1.dp, primaryAccent.copy(alpha = 0.30f), RoundedCornerShape(20.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(primaryAccent.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                        contentDescription = null,
                        tint = primaryAccent,
                        modifier = Modifier.size(19.dp)
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = playlistName,
                        color = colors.primaryText,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = subtitleCount,
                        color = colors.secondaryText,
                        fontSize = 11.5.sp,
                        maxLines = 1
                    )
                }
            }
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(colors.success.copy(alpha = 0.14f))
                    .border(1.dp, colors.success.copy(alpha = 0.32f), CircleShape)
                    .padding(horizontal = 9.dp, vertical = 4.dp)
            ) {
                Text(
                    text = "Saved",
                    color = colors.success,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            tracks.take(8).forEachIndexed { idx, tr ->
                val resolvedMedia = rememberResolvedTrackMedia(
                    title = tr.title,
                    artist = tr.artist,
                    spotifyUri = tr.spotify_uri,
                    fallbackAlbumArtUrl = tr.album_art_url
                )
                val artUrl = tr.album_art_url?.takeIf { it.isNotBlank() } ?: resolvedMedia.albumArtUrl
                val durLabel = formatTrackDurationLabel(tr.duration_ms)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.elevatedSurface.copy(alpha = 0.42f))
                        .border(0.75.dp, glassBorder, RoundedCornerShape(12.dp))
                        .clickable { onPlayTrack(tr) }
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "${idx + 1}",
                        color = colors.textMuted,
                        fontSize = 11.5.sp,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier.width(16.dp),
                        textAlign = TextAlign.Center
                    )
                    if (!artUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = ImageRequest.Builder(context).data(artUrl).size(96).build(),
                            contentDescription = tr.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(34.dp)
                                .clip(RoundedCornerShape(8.dp))
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(primaryAccent.copy(alpha = 0.14f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.MusicNote,
                                contentDescription = null,
                                tint = primaryAccent,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = tr.title,
                            color = colors.primaryText,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (tr.artist.isNotBlank()) {
                            Text(
                                text = tr.artist,
                                color = colors.secondaryText,
                                fontSize = 11.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    if (durLabel != null) {
                        Text(
                            text = durLabel,
                            color = colors.textMuted,
                            fontSize = 11.5.sp,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = "Play ${tr.title}",
                        tint = primaryAccent,
                        modifier = Modifier.size(17.dp)
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = primaryAccent.copy(alpha = 0.18f),
                border = BorderStroke(1.dp, primaryAccent.copy(alpha = 0.36f)),
                modifier = Modifier
                    .weight(1.3f)
                    .clip(CircleShape)
                    .clickable { onPlayFirst() }
            ) {
                Row(
                    modifier = Modifier.padding(vertical = 9.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = primaryAccent,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = "Play Mix",
                        color = colors.primaryText,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
            Surface(
                shape = CircleShape,
                color = colors.elevatedSurface.copy(alpha = 0.55f),
                border = BorderStroke(1.dp, glassBorder),
                modifier = Modifier
                    .weight(1f)
                    .clip(CircleShape)
                    .clickable { onOpenPlaylists() }
            ) {
                Row(
                    modifier = Modifier.padding(vertical = 9.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Open Library",
                        color = colors.secondaryText,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }
    }
}

private fun formatCompactCardDate(iso: String?): String? {
    val clean = iso?.trim()?.takeIf { it.isNotBlank() && it != "null" } ?: return null
    return runCatching {
        val instant = java.time.Instant.parse(clean)
        val formatter = java.time.format.DateTimeFormatter.ofPattern("MMM d, yyyy")
            .withZone(java.time.ZoneId.systemDefault())
        formatter.format(instant)
    }.getOrNull() ?: clean.take(10)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChatUniversalSongCardView(
    card: ChatUniversalSongCard,
    isSaved: Boolean = false,
    onSave: (() -> Unit)? = null,
    onPlay: () -> Unit,
    onInspect: () -> Unit
) {
    val context = LocalContext.current
    val colors = LocalAdaptiveTheme.current
    val primaryAccent = colors.primaryAccent
    val onPrimaryAccent = adaptiveOnAccentColor(primaryAccent)
    val resolvedMedia = rememberResolvedTrackMedia(
        title = card.title,
        artist = card.artist,
        fallbackAlbumArtUrl = card.albumArtUrl
    )
    val effectiveArt = card.albumArtUrl?.takeIf { it.isNotBlank() } ?: resolvedMedia.albumArtUrl

    val stateLabel = when (card.listeningState.uppercase()) {
        "RESTING" -> card.recoveryProgressPercent?.let { "Resting · $it% recovered" } ?: "Resting Vault"
        "FRESH" -> card.freshnessScore?.let { "Fresh · $it%" } ?: "Fresh"
        "ACTIVE_ROTATION" -> "Active Rotation"
        else -> "Not Observed Yet"
    }
    val stateTint = when (card.listeningState.uppercase()) {
        "RESTING" -> colors.warning
        "FRESH" -> colors.success
        "ACTIVE_ROTATION" -> primaryAccent
        else -> colors.textMuted
    }

    SoftGlassCard(
        accentTint = primaryAccent,
        cornerRadius = 22.dp,
        contentPadding = PaddingValues(16.dp),
        modifier = Modifier
            .fillMaxWidth()
            .border(0.8.dp, colors.border.copy(alpha = 0.55f), RoundedCornerShape(22.dp))
            .clickable { onInspect() }
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (!effectiveArt.isNullOrBlank()) {
                    AsyncImage(
                        model = ImageRequest.Builder(context)
                            .data(effectiveArt)
                            .size(160)
                            .build(),
                        contentDescription = "${card.title} artwork",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(54.dp)
                            .clip(RoundedCornerShape(14.dp))
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(54.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(colors.elevatedSurface)
                            .border(0.8.dp, colors.border.copy(alpha = 0.5f), RoundedCornerShape(14.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MusicNote,
                            contentDescription = null,
                            tint = primaryAccent,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text(
                        text = card.title,
                        color = colors.primaryText,
                        fontSize = 15.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = card.artist,
                        color = colors.secondaryText,
                        fontSize = 12.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (onSave != null) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(if (isSaved) Color(0xFFFB7185).copy(alpha = 0.16f) else colors.elevatedSurface)
                            .border(
                                0.8.dp,
                                if (isSaved) Color(0xFFFB7185).copy(alpha = 0.48f) else colors.border.copy(alpha = 0.5f),
                                CircleShape
                            )
                            .clickable { onSave() },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isSaved) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                            contentDescription = if (isSaved) "Saved" else "Save ${card.title}",
                            tint = if (isSaved) Color(0xFFFB7185) else colors.secondaryText,
                            modifier = Modifier.size(17.dp)
                        )
                    }
                }
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(primaryAccent)
                        .clickable { onPlay() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = "Play ${card.title}",
                        tint = onPrimaryAccent,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(primaryAccent.copy(alpha = 0.14f))
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = if (card.observedPlayCount > 0) "${card.observedPlayCount} plays" else "0 plays in TuneMind",
                        color = primaryAccent,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(stateTint.copy(alpha = 0.14f))
                        .padding(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = stateLabel,
                        color = stateTint,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium
                    )
                }

                if (card.isInLocalFiles) {
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(colors.success.copy(alpha = 0.14f))
                            .padding(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = "On Phone Audio",
                            color = colors.success,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }

            val firstStr = formatCompactCardDate(card.firstPlayedAt)
            val lastStr = formatCompactCardDate(card.lastPlayedAt)
            if (firstStr != null || lastStr != null || card.perPlatformCounts.isNotEmpty()) {
                val metaParts = buildList {
                    if (firstStr != null) add("First $firstStr")
                    if (lastStr != null) add("Last $lastStr")
                    if (card.perPlatformCounts.isNotEmpty()) {
                        add(card.perPlatformCounts.joinToString(" · ") { "${it.platform}: ${it.playCount}" })
                    }
                }
                Text(
                    text = metaParts.joinToString("  •  "),
                    color = colors.secondaryText,
                    fontSize = 11.5.sp,
                    lineHeight = 16.sp
                )
            }

            card.insight?.takeIf { it.isNotBlank() }?.let { note ->
                Text(
                    text = note,
                    color = colors.accentLight,
                    fontSize = 12.sp,
                    lineHeight = 17.sp
                )
            }

            Text(
                text = "Tap card to open full Universal Song Profile & timeline",
                color = colors.textMuted,
                fontSize = 11.sp
            )
        }
    }
}

@Composable
private fun ChatChartListCard(
    chartTitle: String,
    entries: List<ChatChartEntry>,
    onPlayEntry: (ChatChartEntry) -> Unit,
    onChoosePlayer: (ChatChartEntry) -> Unit
) {
    val context = LocalContext.current
    val colors = LocalAdaptiveTheme.current
    val primaryAccent = colors.primaryAccent
    val onPrimaryAccent = adaptiveOnAccentColor(primaryAccent)
    val glassFill = colors.cardSurface.copy(alpha = 0.72f)
    val glassBorder = colors.border.copy(alpha = 0.50f)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(22.dp))
            .background(glassFill)
            .border(1.dp, glassBorder, RoundedCornerShape(22.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = Icons.Rounded.GraphicEq,
                    contentDescription = null,
                    tint = primaryAccent,
                    modifier = Modifier.size(17.dp)
                )
                Text(
                    text = chartTitle,
                    color = colors.primaryText,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = "Live Chart",
                color = colors.accentLight,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium
            )
        }

        entries.take(10).forEach { entry ->
            val media = rememberResolvedTrackMedia(
                title = entry.title,
                artist = entry.artist,
                fallbackAlbumArtUrl = entry.albumArtUrl
            )
            val art = entry.albumArtUrl?.takeIf { it.isNotBlank() } ?: media.albumArtUrl

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(colors.elevatedSurface.copy(alpha = 0.52f))
                    .clickable { onPlayEntry(entry) }
                    .padding(horizontal = 10.dp, vertical = 8.dp)
            ) {
                Text(
                    text = "#${entry.rank}",
                    color = if (entry.rank <= 3) primaryAccent else colors.textMuted,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.widthIn(min = 26.dp)
                )

                if (!art.isNullOrBlank()) {
                    AsyncImage(
                        model = ImageRequest.Builder(context)
                            .data(art)
                            .size(110)
                            .build(),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(9.dp))
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(RoundedCornerShape(9.dp))
                            .background(colors.cardSurface),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MusicNote,
                            contentDescription = null,
                            tint = primaryAccent,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Text(
                        text = entry.title,
                        color = colors.primaryText,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = listOfNotNull(
                            entry.artist.takeIf { it.isNotBlank() },
                            entry.genre?.takeIf { it.isNotBlank() }
                        ).joinToString(" · "),
                        color = colors.secondaryText,
                        fontSize = 11.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Box(
                    modifier = Modifier
                        .size(32.dp)
                        .clip(CircleShape)
                        .background(primaryAccent)
                        .clickable { onPlayEntry(entry) },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = "Play ${entry.title}",
                        tint = onPrimaryAccent,
                        modifier = Modifier.size(16.dp)
                    )
                }

                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(colors.cardSurface)
                        .border(0.6.dp, glassBorder, CircleShape)
                        .clickable { onChoosePlayer(entry) },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MoreHoriz,
                        contentDescription = "Choose player",
                        tint = colors.secondaryText,
                        modifier = Modifier.size(14.dp)
                    )
                }
            }
        }
    }
}
