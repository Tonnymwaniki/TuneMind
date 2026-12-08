package com.tunemind.app.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tunemind.app.domain.execution.PlaylistTrackInput
import com.tunemind.app.domain.voice.AgentChatMessage
import com.tunemind.app.domain.voice.AgentState
import com.tunemind.app.provider.MusicPlayerAutoLauncher
import com.tunemind.app.provider.MusicProviderRegistry
import com.tunemind.app.ui.components.LayeredSongArtistBadge
import com.tunemind.app.ui.components.MusicPlayerChooserSheet
import com.tunemind.app.ui.components.MusicPlayerUiHelper
import com.tunemind.app.ui.components.SpotifyAttributionBadge
import com.tunemind.app.ui.components.rememberResolvedTrackMedia
import com.tunemind.app.ui.theme.LocalAdaptiveTheme

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AgentChatTabContent(
    messages: List<AgentChatMessage>,
    agentState: AgentState,
    activeAccent: Color,
    currentTrackName: String?,
    artistName: String?,
    isMusicPlaying: Boolean,
    defaultPlayerName: String,
    onSendMessage: (String) -> Unit,
    onClearChat: () -> Unit,
    onSwitchToVoice: () -> Unit,
    onPlayTrack: (PlaylistTrackInput) -> Unit,
    onOpenPlaylists: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val theme = LocalAdaptiveTheme.current
    val listState = rememberLazyListState()
    var composerText by remember { mutableStateOf("") }
    var chooserTrack by remember { mutableStateOf<PlaylistTrackInput?>(null) }

    val registry = remember(context) { MusicProviderRegistry.getInstance(context) }
    val installedProviders = remember(context) { registry.getInstalledProviders() }

    val isThinking = agentState == AgentState.THINKING

    LaunchedEffect(messages.size, isThinking) {
        val total = messages.size + (if (isThinking) 1 else 0)
        if (total > 0) {
            listState.animateScrollToItem((total - 1).coerceAtLeast(0))
        }
    }

    val sendCurrentDraft = {
        val clean = composerText.trim()
        if (clean.isNotBlank() && !isThinking) {
            composerText = ""
            onSendMessage(clean)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .imePadding()
    ) {
        // Optional Live Now-Playing Context Banner so user can ask about current song in 1 tap
        if (!currentTrackName.isNullOrBlank()) {
            val cleanArtist = artistName?.takeIf { it.isNotBlank() && !it.equals("Unknown Artist", ignoreCase = true) }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Color.White.copy(alpha = 0.05f))
                    .border(1.dp, activeAccent.copy(alpha = 0.24f), RoundedCornerShape(14.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f).padding(end = 8.dp)
                ) {
                    Icon(
                        imageVector = if (isMusicPlaying) Icons.Rounded.GraphicEq else Icons.Rounded.MusicNote,
                        contentDescription = null,
                        tint = if (isMusicPlaying) Color(0xFF10B981) else activeAccent,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = if (cleanArtist != null) "$currentTrackName · $cleanArtist" else currentTrackName,
                        color = Color(0xFFF8FAFC),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = activeAccent.copy(alpha = 0.16f),
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .clickable(enabled = !isThinking) {
                                val about = if (cleanArtist != null) "$currentTrackName by $cleanArtist" else currentTrackName
                                onSendMessage("Break down \"$about\" for me and suggest 3 similar fresh tracks.")
                            }
                    ) {
                        Text(
                            text = "Ask about this",
                            color = activeAccent,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                    if (messages.isNotEmpty()) {
                        IconButton(
                            onClick = onClearChat,
                            modifier = Modifier.size(26.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DeleteOutline,
                                contentDescription = "Clear Chat",
                                tint = Color.White.copy(alpha = 0.50f),
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
        } else if (messages.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                Text(
                    text = "Clear chat",
                    color = Color.White.copy(alpha = 0.48f),
                    fontSize = 11.5.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onClearChat() }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }

        // Scrollable Message History OR Empty Music Companion Hero
        if (messages.isEmpty() && !isThinking) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(54.dp)
                            .clip(CircleShape)
                            .background(activeAccent.copy(alpha = 0.16f))
                            .border(1.dp, activeAccent.copy(alpha = 0.42f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = activeAccent,
                            modifier = Modifier.size(26.dp)
                        )
                    }

                    Text(
                        text = "Music Companion & Song Detective",
                        color = Color(0xFFF8FAFC),
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )

                    Text(
                        text = "Find any song from a few words or lyrics, explore your Dopamine Vault fatigue, or craft BPM playlists.",
                        color = Color.White.copy(alpha = 0.66f),
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                        modifier = Modifier.padding(horizontal = 12.dp),
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )

                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        val starterPrompts = listOf(
                            "Find song from words..." to {
                                composerText = "Find the song that goes: "
                            },
                            "Why am I bored of my rotation?" to {
                                onSendMessage("Why am I feeling bored of my current rotation, and what fresh tracks should I play instead?")
                            },
                            "Build 30-min focus BPM arc" to {
                                onSendMessage("Build a 5-song late-night focus playlist ramp and list the tracks.")
                            },
                            "What did I play recently?" to {
                                onSendMessage("What songs have I been listening to most recently across my apps?")
                            },
                            "Check Resting Vault recovery" to {
                                onSendMessage("Which songs are in my Resting Vault right now and are any ready to come back fresh?")
                            },
                            "Calm low-fatigue queue" to {
                                onSendMessage("My ears are tired — suggest 3 gentle, low-fatigue songs with great groove.")
                            }
                        )
                        starterPrompts.forEach { (label, onTap) ->
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = Color.White.copy(alpha = 0.06f),
                                border = BorderStroke(1.dp, activeAccent.copy(alpha = 0.28f)),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(999.dp))
                                    .clickable { onTap() }
                            ) {
                                Text(
                                    text = label,
                                    color = Color(0xFFE2E8F0),
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                                )
                            }
                        }
                    }

                    Text(
                        text = "Phone Audio plays inside TuneMind · Other apps open cleanly in $defaultPlayerName",
                        color = Color.White.copy(alpha = 0.44f),
                        fontSize = 11.sp,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center
                    )
                }
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth(),
                contentPadding = PaddingValues(vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(messages, key = { it.id }) { msg ->
                    if (msg.isUser) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End
                        ) {
                            Surface(
                                shape = RoundedCornerShape(
                                    topStart = 18.dp,
                                    topEnd = 18.dp,
                                    bottomStart = 18.dp,
                                    bottomEnd = 4.dp
                                ),
                                color = activeAccent.copy(alpha = 0.20f),
                                border = BorderStroke(1.dp, activeAccent.copy(alpha = 0.40f)),
                                modifier = Modifier.widthIn(max = 290.dp)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    if (msg.isFromVoice) {
                                        Icon(
                                            imageVector = Icons.Rounded.Mic,
                                            contentDescription = "Voice",
                                            tint = activeAccent,
                                            modifier = Modifier.size(13.dp)
                                        )
                                    }
                                    Text(
                                        text = msg.text,
                                        color = Color(0xFFF8FAFC),
                                        fontSize = 14.sp,
                                        lineHeight = 19.sp
                                    )
                                }
                            }
                        }
                    } else {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(
                                    topStart = 18.dp,
                                    topEnd = 18.dp,
                                    bottomStart = 4.dp,
                                    bottomEnd = 18.dp
                                ),
                                color = theme.cardSurface.copy(alpha = 0.88f),
                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.10f)),
                                modifier = Modifier.widthIn(max = 336.dp)
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    if (!msg.flowNote.isNullOrBlank()) {
                                        Text(
                                            text = msg.flowNote,
                                            color = activeAccent,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    if (msg.text.isNotBlank()) {
                                        Text(
                                            text = msg.text,
                                            color = Color(0xFFF1F5F9),
                                            fontSize = 14.sp,
                                            lineHeight = 20.sp
                                        )
                                    }
                                }
                            }

                            // Interactive Playable Universal Track Cards returned by Song Detective / Discovery
                            if (msg.tracks.isNotEmpty()) {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    msg.tracks.forEach { track ->
                                        ChatTrackCardRow(
                                            track = track,
                                            accentColor = activeAccent,
                                            defaultPlayerName = defaultPlayerName,
                                            onPlay = { onPlayTrack(track) },
                                            onChoosePlayer = { chooserTrack = track },
                                            onAskDeeper = {
                                                val by = if (track.artist.isNotBlank()) " by ${track.artist}" else ""
                                                onSendMessage("Tell me more about \"${track.title}\"$by — sonic mood, similar tracks, and why it fits.")
                                            }
                                        )
                                    }
                                }
                            }

                            // Interactive Draft Playlist Card if created/proposed
                            if (msg.playlistTracks.isNotEmpty()) {
                                ChatPlaylistDraftCard(
                                    playlistName = msg.playlistName?.takeIf { it.isNotBlank() } ?: "TuneMind Mix",
                                    tracks = msg.playlistTracks,
                                    accentColor = activeAccent,
                                    onPlayFirst = { onPlayTrack(msg.playlistTracks.first()) },
                                    onOpenPlaylists = onOpenPlaylists
                                )
                            }
                        }
                    }
                }

                if (isThinking) {
                    item(key = "thinking_row") {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = theme.cardSurface.copy(alpha = 0.72f),
                            border = BorderStroke(1.dp, activeAccent.copy(alpha = 0.25f))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AutoAwesome,
                                    contentDescription = null,
                                    tint = activeAccent,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = "Searching global catalog, lyrics & your Vault…",
                                    color = Color(0xFFD6D1E6),
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }
                }
            }
        }

        // Quick horizontal chips right above the composer when a conversation is active
        if (messages.isNotEmpty() && !isThinking) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(bottom = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(
                    "Find a song from words" to { composerText = "Find the song that goes: " },
                    "Swap for darker vibe" to { onSendMessage("Give me 3 darker or deeper alternatives instead.") },
                    "Save as playlist" to { onSendMessage("Save those picks into a new TuneMind playlist for me.") }
                ).forEach { (chipLabel, action) ->
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = Color.White.copy(alpha = 0.06f),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.12f)),
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .clickable { action() }
                    ) {
                        Text(
                            text = chipLabel,
                            color = Color(0xFFD6D1E6),
                            fontSize = 11.5.sp,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                }
            }
        }

        // Keyboard-aware Music Composer Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp),
            verticalAlignment = Alignment.Bottom,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = composerText,
                onValueChange = { composerText = it },
                placeholder = {
                    Text(
                        text = "Lyrics, blurry song clue, vibe, or ask…",
                        color = Color.White.copy(alpha = 0.42f),
                        fontSize = 13.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                maxLines = 4,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { sendCurrentDraft() }),
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(22.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color(0xFFF8FAFC),
                    unfocusedTextColor = Color(0xFFF8FAFC),
                    focusedBorderColor = activeAccent.copy(alpha = 0.72f),
                    unfocusedBorderColor = Color.White.copy(alpha = 0.18f),
                    focusedContainerColor = Color.White.copy(alpha = 0.05f),
                    unfocusedContainerColor = Color.White.copy(alpha = 0.04f),
                    cursorColor = activeAccent
                )
            )

            Surface(
                shape = CircleShape,
                color = Color.White.copy(alpha = 0.08f),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
                modifier = Modifier
                    .size(46.dp)
                    .clip(CircleShape)
                    .clickable { onSwitchToVoice() }
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.Mic,
                        contentDescription = "Switch to Voice Mode",
                        tint = activeAccent,
                        modifier = Modifier.size(21.dp)
                    )
                }
            }

            val canSend = composerText.isNotBlank() && !isThinking
            Surface(
                shape = CircleShape,
                color = if (canSend) activeAccent else Color.White.copy(alpha = 0.10f),
                modifier = Modifier
                    .size(46.dp)
                    .clip(CircleShape)
                    .clickable(enabled = canSend) { sendCurrentDraft() }
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.Send,
                        contentDescription = "Send",
                        tint = if (canSend) Color(0xFF061018) else Color.White.copy(alpha = 0.36f),
                        modifier = Modifier.size(20.dp)
                    )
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
                if (providerId == com.tunemind.app.provider.LocalFilesAudioProvider.PROVIDER_ID) {
                    if (!com.tunemind.app.provider.TuneMindInAppPlayer.playLocalMatch(context, target.title, target.artist)) {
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
private fun ChatTrackCardRow(
    track: PlaylistTrackInput,
    accentColor: Color,
    defaultPlayerName: String,
    onPlay: () -> Unit,
    onChoosePlayer: () -> Unit,
    onAskDeeper: () -> Unit
) {
    val resolvedMedia = rememberResolvedTrackMedia(
        title = track.title,
        artist = track.artist,
        spotifyUri = track.spotify_uri,
        fallbackAlbumArtUrl = track.album_art_url
    )
    val effectiveArt = track.album_art_url?.takeIf { it.isNotBlank() } ?: resolvedMedia.albumArtUrl

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = Color(0xFF0D1424).copy(alpha = 0.90f),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.12f)),
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onAskDeeper() }
    ) {
        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                LayeredSongArtistBadge(
                    albumArtUrl = effectiveArt,
                    artistImageUrl = resolvedMedia.artistImageUrl,
                    title = track.title,
                    artist = track.artist,
                    accentColor = accentColor,
                    size = 44.dp
                )

                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = track.title,
                            color = Color(0xFFF8FAFC),
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (!track.spotify_uri.isNullOrBlank() || defaultPlayerName.contains("Spotify", ignoreCase = true)) {
                            SpotifyAttributionBadge()
                        }
                    }
                    Text(
                        text = listOfNotNull(
                            track.artist.takeIf { it.isNotBlank() },
                            track.genre?.takeIf { it.isNotBlank() }
                        ).joinToString(" · ").ifBlank { "Verified Track" },
                        color = Color.White.copy(alpha = 0.62f),
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    track.reason?.takeIf { it.isNotBlank() }?.let { snippet ->
                        Text(
                            text = snippet,
                            color = accentColor.copy(alpha = 0.88f),
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = accentColor,
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(999.dp))
                        .clickable { onPlay() }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            tint = Color(0xFF061018),
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = "Play · $defaultPlayerName",
                            color = Color(0xFF061018),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = Color.White.copy(alpha = 0.08f),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .clickable { onChoosePlayer() }
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                            contentDescription = "Choose Player",
                            tint = Color(0xFFE2E8F0),
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = "Switch App",
                            color = Color(0xFFE2E8F0),
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ChatPlaylistDraftCard(
    playlistName: String,
    tracks: List<PlaylistTrackInput>,
    accentColor: Color,
    onPlayFirst: () -> Unit,
    onOpenPlaylists: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = Color(0xFF111827).copy(alpha = 0.90f),
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.34f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "$playlistName · ${tracks.size} tracks",
                        color = Color(0xFFF8FAFC),
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = "Open Playlists",
                    color = accentColor,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { onOpenPlaylists() }
                        .padding(horizontal = 6.dp, vertical = 3.dp)
                )
            }

            tracks.take(6).forEachIndexed { idx, tr ->
                Text(
                    text = "${idx + 1}. ${tr.title}${if (tr.artist.isNotBlank()) " — ${tr.artist}" else ""}",
                    color = Color(0xFFD6D1E6),
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Surface(
                shape = RoundedCornerShape(999.dp),
                color = accentColor.copy(alpha = 0.16f),
                border = BorderStroke(1.dp, accentColor.copy(alpha = 0.36f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(999.dp))
                    .clickable { onPlayFirst() }
            ) {
                Row(
                    modifier = Modifier.padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = "Start Playlist",
                        color = Color(0xFFF8FAFC),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}
