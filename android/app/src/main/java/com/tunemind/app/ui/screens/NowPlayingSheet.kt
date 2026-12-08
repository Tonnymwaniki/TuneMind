package com.tunemind.app.ui.screens

import android.content.Context
import android.content.Intent
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.provider.MediaStore
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.BluetoothAudio
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RemoveCircleOutline
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Speaker
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.tunemind.app.data.local.CrossAppPlayRecorder
import com.tunemind.app.domain.execution.PlaylistTrackInput
import com.tunemind.app.domain.memory.ListeningPlayDeduplicator
import com.tunemind.app.domain.model.TrackIdentityResolver
import com.tunemind.app.domain.voice.PendingProposedTrack
import com.tunemind.app.provider.MusicPlayerAutoLauncher
import com.tunemind.app.provider.TuneMindInAppPlayer
import com.tunemind.app.provider.TuneMindYouTubeEmbedController
import com.tunemind.app.service.NotificationAccess
import com.tunemind.app.ui.DopamineCapsuleState
import com.tunemind.app.ui.TrackVaultUiStatus
import com.tunemind.app.ui.TuneMindViewModel
import com.tunemind.app.ui.components.SongMemorySheetTarget
import com.tunemind.app.ui.components.StudioAmbientBackground
import com.tunemind.app.ui.components.TuneMindYouTubeExpandedViewport
import com.tunemind.app.ui.components.UniversalSongMemoryProfileSheet
import com.tunemind.app.ui.components.rememberResolvedTrackMedia
import com.tunemind.app.ui.theme.LocalAdaptiveTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NowPlayingSheet(
    vm: TuneMindViewModel,
    selectedTargetPlayer: String,
    dopamineCapsule: DopamineCapsuleState,
    pendingProposedTrack: PendingProposedTrack?,
    onBack: () -> Unit,
    onApproveProposedTrack: () -> Unit,
    onRejectProposedTrack: () -> Unit,
    onPlayTrack: (title: String, artist: String, spotifyUri: String?, sourcePkg: String) -> Unit,
    onAskAgentAboutCurrent: (title: String, artist: String) -> Unit,
    youTubeWebView: android.webkit.WebView? = null,
    onPlayInAppYouTube: ((title: String, artist: String) -> Unit)? = null
) {
    val theme = LocalAdaptiveTheme.current
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    val homeState by vm.homeState.collectAsState()
    val vaultState by vm.vaultState.collectAsState()
    val unifiedTracks by vm.unifiedTracks.collectAsState()
    val crossAppTracks by vm.crossAppLibraryTracks.collectAsState()
    val manualFreshTracks by vm.manualFreshTracks.collectAsState()
    val freshExcludedKeys by vm.freshExcludedKeys.collectAsState()
    val tuneMindPlaylists by vm.tuneMindPlaylists.collectAsState()
    val sleepTimerEndsAtMs by vm.sleepTimerEndsAtMs.collectAsState()
    val vmActionStatus by vm.nowPlayingActionStatus.collectAsState()

    val inAppHasTrack by TuneMindInAppPlayer.hasActiveTrackFlow.collectAsState()
    val inAppPlaying by TuneMindInAppPlayer.isPlayingFlow.collectAsState()
    val inAppTitle by TuneMindInAppPlayer.currentTitleFlow.collectAsState()
    val inAppArtist by TuneMindInAppPlayer.currentArtistFlow.collectAsState()
    val inAppPosMs by TuneMindInAppPlayer.positionMsFlow.collectAsState()
    val inAppDurMs by TuneMindInAppPlayer.durationMsFlow.collectAsState()
    val inAppIsPreview by TuneMindInAppPlayer.isPreviewFlow.collectAsState()
    val inAppFallbackPkg by TuneMindInAppPlayer.externalPlayerPackageFlow.collectAsState()
    val inAppFallbackName by TuneMindInAppPlayer.externalPlayerNameFlow.collectAsState()

    val ytHasVideo by TuneMindYouTubeEmbedController.hasActiveVideoFlow.collectAsState()
    val ytPlaying by TuneMindYouTubeEmbedController.isPlayingFlow.collectAsState()
    val ytTitle by TuneMindYouTubeEmbedController.currentTitleFlow.collectAsState()
    val ytArtist by TuneMindYouTubeEmbedController.currentArtistFlow.collectAsState()
    val ytPosMs by TuneMindYouTubeEmbedController.positionMsFlow.collectAsState()
    val ytDurMs by TuneMindYouTubeEmbedController.durationMsFlow.collectAsState()
    val ytVideoId by TuneMindYouTubeEmbedController.activeVideoIdFlow.collectAsState()
    val ytFallbackPkg by TuneMindYouTubeEmbedController.fallbackExternalPkgFlow.collectAsState()
    val ytFallbackName by TuneMindYouTubeEmbedController.fallbackExternalNameFlow.collectAsState()
    val ytNotice by TuneMindYouTubeEmbedController.statusNoticeFlow.collectAsState()

    var hasNotificationAccess by remember { mutableStateOf(NotificationAccess.isEnabled(context)) }
    var audioOutputRoute by remember { mutableStateOf(resolveActiveAudioRoute(context)) }
    val audioManager = remember(context) {
        context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    }
    val maxMediaVolume = remember(audioManager) {
        audioManager?.getStreamMaxVolume(AudioManager.STREAM_MUSIC)?.coerceAtLeast(1) ?: 15
    }
    var currentMediaVolume by remember {
        mutableIntStateOf(audioManager?.getStreamVolume(AudioManager.STREAM_MUSIC) ?: 8)
    }

    LaunchedEffect(Unit) {
        vm.syncLiveMediaObserverNow()
        while (true) {
            delay(1_500L)
            vm.syncLiveMediaObserverNow()
            hasNotificationAccess = NotificationAccess.isEnabled(context)
            audioOutputRoute = resolveActiveAudioRoute(context)
            audioManager?.let { currentMediaVolume = it.getStreamVolume(AudioManager.STREAM_MUSIC) }
        }
    }
    DisposableEffect(lifecycleOwner) {
        val obs = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasNotificationAccess = NotificationAccess.isEnabled(context)
                audioOutputRoute = resolveActiveAudioRoute(context)
                audioManager?.let { currentMediaVolume = it.getStreamVolume(AudioManager.STREAM_MUSIC) }
                vm.syncLiveMediaObserverNow()
            }
        }
        lifecycleOwner.lifecycle.addObserver(obs)
        onDispose { lifecycleOwner.lifecycle.removeObserver(obs) }
    }

    val nowPlaying = homeState.nowPlaying
    val isYtCurrent = remember(ytHasVideo, ytPlaying, nowPlaying?.sourcePackage, context.packageName) {
        ytPlaying || (ytHasVideo && (nowPlaying?.sourcePackage == null || nowPlaying.sourcePackage == context.packageName))
    }
    val isInAppCurrent = remember(inAppHasTrack, inAppPlaying, isYtCurrent, nowPlaying?.sourcePackage, context.packageName) {
        !isYtCurrent && (inAppPlaying || (inAppHasTrack && (nowPlaying?.sourcePackage == null || nowPlaying.sourcePackage == context.packageName)))
    }

    val effectiveTitle = (when {
        isYtCurrent -> ytTitle
        isInAppCurrent -> inAppTitle
        else -> nowPlaying?.title
    })?.takeIf { it.isNotBlank() } ?: "Nothing Playing"

    val effectiveArtist = (when {
        isYtCurrent -> ytArtist
        isInAppCurrent -> inAppArtist
        else -> nowPlaying?.artist
    })?.takeIf { it.isNotBlank() } ?: "Play a song in any music app"

    val effectiveAlbum = if (!isYtCurrent && !isInAppCurrent) nowPlaying?.album?.takeIf { it.isNotBlank() } else null
    val effectivePlaying = when {
        isYtCurrent -> ytPlaying
        isInAppCurrent -> inAppPlaying
        else -> nowPlaying?.isPlaying == true
    }

    val hasTrack = effectiveTitle != "Nothing Playing"

    // Multi-tier real duration resolution (live session -> CrossApp library -> MediaStore local audio)
    var localMediaDurationMs by remember(effectiveTitle, effectiveArtist) { mutableLongStateOf(0L) }
    val rawLiveDurationMs = when {
        isYtCurrent && ytDurMs > 0L -> ytDurMs
        isInAppCurrent && inAppDurMs > 0L -> inAppDurMs
        else -> (nowPlaying?.durationMs ?: 0L).coerceAtLeast(0L)
    }
    val libraryFallbackDurationMs = remember(hasTrack, rawLiveDurationMs, effectiveTitle, effectiveArtist, crossAppTracks) {
        if (!hasTrack || rawLiveDurationMs > 0L) {
            0L
        } else {
            crossAppTracks.firstOrNull { tr ->
                tr.durationMs > 0L && ListeningPlayDeduplicator.isSameTrack(
                    tr.title, tr.artist, null, effectiveTitle, effectiveArtist, null
                )
            }?.durationMs ?: 0L
        }
    }
    LaunchedEffect(hasTrack, rawLiveDurationMs, libraryFallbackDurationMs, effectiveTitle, effectiveArtist) {
        if (hasTrack && rawLiveDurationMs <= 0L && libraryFallbackDurationMs <= 0L) {
            localMediaDurationMs = lookupLocalMediaDurationMs(context, effectiveTitle, effectiveArtist)
        } else {
            localMediaDurationMs = 0L
        }
    }

    val effectiveDurationMs = when {
        rawLiveDurationMs > 0L -> rawLiveDurationMs
        libraryFallbackDurationMs > 0L -> libraryFallbackDurationMs
        localMediaDurationMs > 0L -> localMediaDurationMs
        else -> 0L
    }

    var externalTickMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(isYtCurrent, isInAppCurrent, effectivePlaying, nowPlaying?.positionMs, nowPlaying?.updatedAtMs) {
        externalTickMs = System.currentTimeMillis()
        while (!isYtCurrent && !isInAppCurrent && effectivePlaying) {
            delay(350L)
            externalTickMs = System.currentTimeMillis()
        }
    }

    val effectivePosMs = when {
        isYtCurrent -> ytPosMs
        isInAppCurrent -> inAppPosMs
        !hasTrack -> 0L
        else -> {
            val base = (nowPlaying?.positionMs ?: 0L).coerceAtLeast(0L)
            val updatedAt = nowPlaying?.updatedAtMs ?: 0L
            val spd = (nowPlaying?.speed ?: 1.0f).takeIf { it > 0f } ?: 1.0f
            if (effectivePlaying && updatedAt > 0L) {
                val delta = (externalTickMs - updatedAt).coerceIn(0L, 12 * 60 * 1000L)
                val extrapolated = base + (delta * spd).toLong()
                if (effectiveDurationMs > 0L) extrapolated.coerceIn(0L, effectiveDurationMs) else extrapolated
            } else {
                base
            }
        }
    }

    val sourcePackage = when {
        isYtCurrent -> ytFallbackPkg ?: context.packageName
        isInAppCurrent -> inAppFallbackPkg ?: context.packageName
        else -> nowPlaying?.sourcePackage
    }
    val sourceLabel = when {
        isYtCurrent -> "TuneMind YouTube"
        isInAppCurrent -> if (inAppIsPreview) "30s Preview" else "TuneMind Player"
        nowPlaying?.sourcePackage?.isNotBlank() == true ->
            CrossAppPlayRecorder.resolveFriendlyPlayerName(nowPlaying.sourcePackage)
        else -> "Media Observer"
    }

    var sliderOverride by remember { mutableStateOf<Float?>(null) }
    var actionStatus by remember { mutableStateOf<String?>(null) }
    var showPlaylistPickerSheet by remember { mutableStateOf(false) }
    var showUniversalSongSheet by remember { mutableStateOf(false) }
    var showOptionsSheet by remember { mutableStateOf(false) }
    val displayActionStatus = vmActionStatus ?: actionStatus ?: ytNotice

    LaunchedEffect(displayActionStatus) {
        if (!displayActionStatus.isNullOrBlank()) {
            delay(3_200L)
            actionStatus = null
        }
    }

    val primaryAccent = theme.primaryAccent
    val secondaryAccent = theme.secondaryAccent
    val successAccent = theme.success
    val warnAccent = Color(0xFFF59E0B)
    val glassFill = theme.cardSurface.copy(alpha = 0.72f)
    val glassBorder = theme.border.copy(alpha = 0.48f)

    val activeMedia = if (hasTrack) {
        rememberResolvedTrackMedia(
            title = effectiveTitle,
            artist = effectiveArtist
        )
    } else null

    val hasKnownDuration = effectiveDurationMs > 0L
    val durationSafe = effectiveDurationMs.coerceAtLeast(1L)
    val liveFraction = if (hasKnownDuration) {
        (effectivePosMs.toFloat() / durationSafe.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    val displayFraction = (sliderOverride ?: liveFraction).coerceIn(0f, 1f)
    val canSeek = hasTrack && hasKnownDuration

    val artworkScale by animateFloatAsState(
        targetValue = if (effectivePlaying) 1.0f else 0.93f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioNoBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "np_art_scale"
    )

    val currentVaultStatus = remember(
        effectiveTitle,
        effectiveArtist,
        nowPlaying?.trackId,
        vaultState,
        manualFreshTracks,
        freshExcludedKeys,
        hasTrack
    ) {
        if (hasTrack) {
            vm.resolveTrackVaultStatus(effectiveTitle, effectiveArtist, null, nowPlaying?.trackId)
        } else {
            TrackVaultUiStatus()
        }
    }
    val currentCanonicalTrackId = remember(nowPlaying?.trackId, effectiveTitle, effectiveArtist) {
        TrackIdentityResolver.resolveCanonicalTrackId(
            trackId = nowPlaying?.trackId,
            spotifyUri = null,
            title = effectiveTitle,
            artist = effectiveArtist
        )
    }
    val currentPlayCount = remember(effectiveTitle, effectiveArtist, currentCanonicalTrackId, unifiedTracks) {
        if (hasTrack) {
            vm.resolvePlayCount(
                title = effectiveTitle,
                artist = effectiveArtist,
                spotifyUri = null,
                trackId = currentCanonicalTrackId
            )
        } else 0
    }

    val externalPkg = sourcePackage?.takeIf { it != context.packageName && it != "tunemind_inapp" }

    StudioAmbientBackground(
        accentOverride = primaryAccent,
        isActivePulse = effectivePlaying
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // ── 1. MINIMAL FLAGSHIP TOP HEADER (NO AI SPARKLE BUTTON) ──
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.size(44.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.KeyboardArrowDown,
                        contentDescription = "Minimize player",
                        tint = theme.primaryText,
                        modifier = Modifier.size(30.dp)
                    )
                }

                Text(
                    text = sourceLabel.uppercase(),
                    color = theme.secondaryText,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.6.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                    textAlign = TextAlign.Center
                )

                IconButton(
                    onClick = { showOptionsSheet = true },
                    modifier = Modifier.size(44.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MoreHoriz,
                        contentDescription = "Playback options",
                        tint = theme.primaryText,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }

            if (!hasNotificationAccess) {
                Spacer(modifier = Modifier.height(6.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(warnAccent.copy(alpha = 0.12f))
                        .border(0.75.dp, warnAccent.copy(alpha = 0.36f), RoundedCornerShape(14.dp))
                        .clickable {
                            runCatching {
                                context.startActivity(
                                    Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                )
                            }
                        }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.NotificationsActive,
                        contentDescription = null,
                        tint = warnAccent,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Turn on Listener Access to mirror all players",
                        color = theme.primaryText,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                        modifier = Modifier.weight(1f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = null,
                        tint = warnAccent,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            // ── 2. HERO ALBUM ARTWORK / EMBEDDED YOUTUBE VIEWPORT ──
            if (isYtCurrent && youTubeWebView != null) {
                TuneMindYouTubeExpandedViewport(
                    webView = youTubeWebView,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(232.dp)
                )
            } else {
                val artworkShape = RoundedCornerShape(18.dp)
                val artUrl = activeMedia?.albumArtUrl
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 356.dp)
                        .aspectRatio(1f, matchHeightConstraintsFirst = false)
                        .graphicsLayer {
                            scaleX = artworkScale
                            scaleY = artworkScale
                        }
                        .shadow(
                            elevation = if (effectivePlaying) 28.dp else 10.dp,
                            shape = artworkShape,
                            ambientColor = primaryAccent.copy(alpha = 0.35f),
                            spotColor = Color.Black.copy(alpha = 0.55f)
                        )
                        .clip(artworkShape)
                        .background(
                            Brush.linearGradient(
                                colors = listOf(
                                    primaryAccent.copy(alpha = 0.24f),
                                    theme.cardSurface,
                                    secondaryAccent.copy(alpha = 0.18f)
                                )
                            )
                        )
                        .clickable(enabled = hasTrack) { showUniversalSongSheet = true },
                    contentAlignment = Alignment.Center
                ) {
                    if (hasTrack && !artUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = ImageRequest.Builder(context)
                                .data(artUrl)
                                .crossfade(true)
                                .build(),
                            contentDescription = "$effectiveTitle album artwork",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.MusicNote,
                            contentDescription = null,
                            tint = theme.secondaryText.copy(alpha = 0.45f),
                            modifier = Modifier.size(72.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(28.dp))

            // ── 3. EDITORIAL LEFT-ALIGNED TITLE, ARTIST & BARE INLINE ACTIONS ──
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clickable(enabled = hasTrack) { showUniversalSongSheet = true }
                ) {
                    Text(
                        text = effectiveTitle,
                        color = theme.primaryText,
                        fontSize = 22.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.3).sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = if (!effectiveAlbum.isNullOrBlank()) {
                            "$effectiveArtist · $effectiveAlbum"
                        } else {
                            effectiveArtist
                        },
                        color = theme.secondaryText,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (hasTrack) {
                        Spacer(modifier = Modifier.height(4.dp))
                        val metaLine = buildString {
                            append(if (currentPlayCount > 0) "$currentPlayCount play${if (currentPlayCount == 1) "" else "s"}" else "Now Listening")
                            if (currentVaultStatus.isInVault) {
                                append(" · Resting")
                            } else if (currentVaultStatus.isManualFresh) {
                                append(" · Fresh")
                            } else if (currentPlayCount > 0) {
                                append(" · ${currentVaultStatus.freshnessPercent}% Fresh")
                            }
                        }
                        Text(
                            text = metaLine,
                            color = theme.textMuted,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                IconButton(
                    enabled = hasTrack,
                    onClick = { showPlaylistPickerSheet = true },
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.PlaylistAdd,
                        contentDescription = "Add to playlist",
                        tint = if (hasTrack) theme.primaryText else theme.textMuted.copy(alpha = 0.35f),
                        modifier = Modifier.size(24.dp)
                    )
                }

                IconButton(
                    enabled = hasTrack,
                    onClick = {
                        if (currentVaultStatus.isInVault && !currentVaultStatus.vaultId.isNullOrBlank()) {
                            vm.restoreFromVault(currentVaultStatus.vaultId)
                            actionStatus = "Restored from Resting Vault"
                        } else {
                            vm.quarantineTrack(
                                title = effectiveTitle,
                                artist = effectiveArtist,
                                sourcePackage = nowPlaying?.sourcePackage,
                                spotifyUri = nowPlaying?.spotifyUri,
                                trackId = nowPlaying?.trackId
                            )
                            actionStatus = "Resting \"$effectiveTitle\" in Vault"
                        }
                    },
                    modifier = Modifier.size(40.dp)
                ) {
                    Icon(
                        imageVector = if (currentVaultStatus.isInVault) Icons.Rounded.LockOpen else Icons.Rounded.Bedtime,
                        contentDescription = if (currentVaultStatus.isInVault) "Restore from Vault" else "Rest in Vault",
                        tint = when {
                            !hasTrack -> theme.textMuted.copy(alpha = 0.35f)
                            currentVaultStatus.isInVault -> successAccent
                            else -> theme.secondaryText
                        },
                        modifier = Modifier.size(22.dp)
                    )
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            // ── 4. PROMINENT ALWAYS-VISIBLE SONG DURATION BAR & REAL-TIME TIMER ──
            FlagshipPlaybackScrubber(
                fraction = displayFraction,
                canSeek = canSeek,
                isPlaying = effectivePlaying,
                elapsedLabel = if (hasTrack) formatTrackTime(
                    if (hasKnownDuration) (displayFraction * durationSafe).toLong() else effectivePosMs
                ) else "0:00",
                totalLabel = when {
                    hasKnownDuration -> formatTrackTime(effectiveDurationMs)
                    hasTrack && effectivePosMs > 0L -> "LIVE"
                    else -> "--:--"
                },
                activeColor = if (hasTrack) theme.primaryText else theme.textMuted.copy(alpha = 0.35f),
                trackColor = theme.primaryText.copy(alpha = 0.16f),
                labelColor = theme.secondaryText,
                onScrubChange = { nextFraction ->
                    if (canSeek) {
                        sliderOverride = nextFraction
                    }
                },
                onScrubFinished = { finalFraction ->
                    if (canSeek) {
                        val targetMs = (finalFraction * durationSafe).toLong()
                        sliderOverride = null
                        vm.seekTo(targetMs)
                    } else {
                        sliderOverride = null
                    }
                }
            )

            Spacer(modifier = Modifier.height(22.dp))

            // ── 5. SCULPTED 3-BUTTON PLAYBACK CONTROLS ──
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = { vm.skipPrev() },
                    modifier = Modifier.size(56.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SkipPrevious,
                        contentDescription = "Previous track",
                        tint = theme.primaryText,
                        modifier = Modifier.size(38.dp)
                    )
                }

                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .shadow(
                            elevation = if (effectivePlaying) 14.dp else 6.dp,
                            shape = CircleShape,
                            spotColor = Color.Black.copy(alpha = 0.45f)
                        )
                        .clip(CircleShape)
                        .background(theme.primaryText)
                        .clickable { vm.togglePlayback() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (effectivePlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (effectivePlaying) "Pause" else "Play",
                        tint = theme.recessedBackground,
                        modifier = Modifier.size(36.dp)
                    )
                }

                IconButton(
                    onClick = { vm.skipNext(respectAutoQueue = false) },
                    modifier = Modifier.size(56.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.SkipNext,
                        contentDescription = "Next track",
                        tint = theme.primaryText,
                        modifier = Modifier.size(38.dp)
                    )
                }
            }

            AnimatedVisibility(
                visible = !displayActionStatus.isNullOrBlank(),
                enter = fadeIn(),
                exit = fadeOut()
            ) {
                Text(
                    text = displayActionStatus.orEmpty(),
                    color = primaryAccent,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(top = 12.dp)
                )
            }

            Spacer(modifier = Modifier.height(26.dp))

            // ── 6. QUIET UNBOXED UTILITY FOOTER ──
            val remainingSleepMin = sleepTimerEndsAtMs?.let { endMs ->
                ((endMs - System.currentTimeMillis()) / 60_000L).coerceAtLeast(1L)
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { showOptionsSheet = true }
                        .padding(vertical = 6.dp, horizontal = 4.dp)
                ) {
                    Icon(
                        imageVector = audioOutputRoute.icon,
                        contentDescription = null,
                        tint = if (effectivePlaying) primaryAccent else theme.secondaryText,
                        modifier = Modifier.size(17.dp)
                    )
                    Text(
                        text = buildString {
                            append(audioOutputRoute.label)
                            if (remainingSleepMin != null) {
                                append(" · ${remainingSleepMin}m")
                            }
                        },
                        color = theme.secondaryText,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                when {
                    isYtCurrent && hasTrack -> {
                        val targetAppName = ytFallbackName?.takeIf { it.isNotBlank() } ?: "YouTube Music"
                        val targetAppPkg = ytFallbackPkg ?: com.tunemind.app.provider.YouTubeMusicProvider.YTM_PACKAGE
                        val watchUrl = ytVideoId?.takeIf { it.isNotBlank() }?.let { "https://music.youtube.com/watch?v=$it" }
                        QuietFooterLink(
                            label = "Open in $targetAppName",
                            icon = Icons.AutoMirrored.Rounded.OpenInNew,
                            tint = primaryAccent,
                            onClick = {
                                MusicPlayerAutoLauncher.openFullTrackExternally(
                                    context = context,
                                    title = effectiveTitle,
                                    artist = effectiveArtist,
                                    packageName = targetAppPkg,
                                    displayName = targetAppName,
                                    explicitUrlOrDeepLink = watchUrl
                                )
                            }
                        )
                    }
                    isInAppCurrent && inAppIsPreview && hasTrack -> {
                        val ytmInstalled = remember(context) {
                            com.tunemind.app.provider.YouTubeMusicProvider().isInstalled(context)
                        }
                        val targetAppPkg = inAppFallbackPkg ?: selectedTargetPlayer.takeIf { it.isNotBlank() }
                        val targetAppName = inAppFallbackName?.takeIf { it.isNotBlank() } ?: "Player"
                        if (ytmInstalled && onPlayInAppYouTube != null && targetAppPkg?.contains("youtube.music", true) != true) {
                            QuietFooterLink(
                                label = "Full Song",
                                icon = Icons.Rounded.PlayArrow,
                                tint = primaryAccent,
                                onClick = { onPlayInAppYouTube(effectiveTitle, effectiveArtist) }
                            )
                        } else {
                            QuietFooterLink(
                                label = "Open in $targetAppName",
                                icon = Icons.AutoMirrored.Rounded.OpenInNew,
                                tint = primaryAccent,
                                onClick = {
                                    MusicPlayerAutoLauncher.openFullTrackExternally(
                                        context = context,
                                        title = effectiveTitle,
                                        artist = effectiveArtist,
                                        packageName = targetAppPkg,
                                        displayName = targetAppName,
                                        explicitUrlOrDeepLink = nowPlaying?.spotifyUri
                                    )
                                }
                            )
                        }
                    }
                    externalPkg != null && hasTrack -> {
                        QuietFooterLink(
                            label = sourceLabel,
                            icon = Icons.AutoMirrored.Rounded.OpenInNew,
                            tint = theme.secondaryText,
                            onClick = {
                                runCatching {
                                    context.packageManager.getLaunchIntentForPackage(externalPkg)
                                        ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        ?.let { context.startActivity(it) }
                                }
                            }
                        )
                    }
                    else -> {
                        QuietFooterLink(
                            label = if (hasTrack) "Song Details" else "Refresh",
                            icon = if (hasTrack) Icons.Rounded.MusicNote else Icons.Rounded.Refresh,
                            tint = theme.secondaryText,
                            onClick = {
                                if (hasTrack) {
                                    showUniversalSongSheet = true
                                } else {
                                    vm.syncLiveMediaObserverNow()
                                    actionStatus = "Synced active media sessions"
                                }
                            }
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))
        }
    }

    // ── OPTIONS BOTTOM SHEET (Sleep Timer, Sound Volume, Song Card, Vault/Fresh, Open Player) ──
    if (showOptionsSheet) {
        val optionsSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showOptionsSheet = false },
            sheetState = optionsSheetState,
            containerColor = theme.recessedBackground,
            contentColor = theme.primaryText
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                if (hasTrack) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = effectiveTitle,
                            color = theme.primaryText,
                            fontSize = 16.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "$effectiveArtist · $sourceLabel",
                            color = theme.secondaryText,
                            fontSize = 12.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    HorizontalDivider(color = glassBorder.copy(alpha = 0.4f))

                    OptionsRowItem(
                        icon = Icons.Rounded.MusicNote,
                        label = "Open Song Profile & Plays",
                        tint = primaryAccent,
                        onClick = {
                            showOptionsSheet = false
                            showUniversalSongSheet = true
                        }
                    )

                    OptionsRowItem(
                        icon = if (currentVaultStatus.isManualFresh) Icons.Rounded.RemoveCircleOutline else Icons.Rounded.Bolt,
                        label = if (currentVaultStatus.isManualFresh) "Remove from Fresh List" else "Pin to Fresh List",
                        tint = if (currentVaultStatus.isManualFresh) successAccent else secondaryAccent,
                        onClick = {
                            if (currentVaultStatus.isManualFresh) {
                                vm.removeFromFresh(
                                    title = effectiveTitle,
                                    artist = effectiveArtist,
                                    spotifyUri = nowPlaying?.spotifyUri,
                                    trackId = nowPlaying?.trackId
                                )
                                actionStatus = "Removed from Fresh"
                            } else {
                                vm.addToFresh(
                                    title = effectiveTitle,
                                    artist = effectiveArtist,
                                    sourcePackage = nowPlaying?.sourcePackage,
                                    spotifyUri = nowPlaying?.spotifyUri,
                                    trackId = nowPlaying?.trackId,
                                    albumArtUrl = activeMedia?.albumArtUrl
                                )
                                actionStatus = "Pinned to Fresh"
                            }
                            showOptionsSheet = false
                        }
                    )

                    val pkgToOpen = externalPkg ?: selectedTargetPlayer.takeIf { it.isNotBlank() }
                    if (pkgToOpen != null && pkgToOpen != "tunemind_inapp") {
                        OptionsRowItem(
                            icon = Icons.AutoMirrored.Rounded.OpenInNew,
                            label = "Open in ${CrossAppPlayRecorder.resolveFriendlyPlayerName(pkgToOpen)}",
                            tint = theme.primaryText,
                            onClick = {
                                showOptionsSheet = false
                                runCatching {
                                    context.packageManager.getLaunchIntentForPackage(pkgToOpen)
                                        ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                        ?.let { context.startActivity(it) }
                                }
                            }
                        )
                    }
                }

                // Hardware Media Volume inside Options Drawer (keeps hero screen clean)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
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
                                imageVector = Icons.AutoMirrored.Rounded.VolumeUp,
                                contentDescription = null,
                                tint = theme.secondaryText,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Media Volume",
                                color = theme.primaryText,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                        Text(
                            text = "${((currentMediaVolume.toFloat() / maxMediaVolume.toFloat()) * 100f).roundToInt()}%",
                            color = theme.secondaryText,
                            fontSize = 12.sp
                        )
                    }
                    Slider(
                        value = currentMediaVolume.toFloat(),
                        onValueChange = { nextVol ->
                            val rounded = nextVol.roundToInt().coerceIn(0, maxMediaVolume)
                            currentMediaVolume = rounded
                            audioManager?.setStreamVolume(AudioManager.STREAM_MUSIC, rounded, 0)
                        },
                        valueRange = 0f..maxMediaVolume.toFloat(),
                        colors = SliderDefaults.colors(
                            thumbColor = theme.primaryText,
                            activeTrackColor = primaryAccent,
                            inactiveTrackColor = theme.primaryText.copy(alpha = 0.16f)
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                // Sleep Timer inside Options Drawer
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Schedule,
                            contentDescription = null,
                            tint = theme.secondaryText,
                            modifier = Modifier.size(18.dp)
                        )
                        val remainingMins = sleepTimerEndsAtMs?.let { endMs ->
                            ((endMs - System.currentTimeMillis()) / 60_000L).coerceAtLeast(1L)
                        }
                        Text(
                            text = if (remainingMins != null) "Sleep Timer · ${remainingMins}m remaining" else "Sleep Timer",
                            color = theme.primaryText,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(0 to "Off", 15 to "15m", 30 to "30m", 60 to "60m").forEach { (mins, lbl) ->
                            val isSelected = if (mins == 0) {
                                sleepTimerEndsAtMs == null
                            } else {
                                val rem = sleepTimerEndsAtMs?.let { (it - System.currentTimeMillis()) / 60_000L }
                                rem != null && rem in (mins - 2)..(mins + 2)
                            }
                            Surface(
                                shape = CircleShape,
                                color = if (isSelected) primaryAccent.copy(alpha = 0.2f) else glassFill,
                                border = BorderStroke(
                                    0.75.dp,
                                    if (isSelected) primaryAccent else glassBorder
                                ),
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(CircleShape)
                                    .clickable {
                                        if (mins == 0) vm.cancelSleepTimer()
                                        else vm.startSleepTimerMinutes(mins)
                                    }
                            ) {
                                Text(
                                    text = lbl,
                                    color = if (isSelected) primaryAccent else theme.primaryText,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(vertical = 8.dp)
                                )
                            }
                        }
                    }
                }

                OptionsRowItem(
                    icon = Icons.Rounded.Refresh,
                    label = "Resync Live Player State",
                    tint = theme.secondaryText,
                    onClick = {
                        vm.syncLiveMediaObserverNow()
                        actionStatus = "Synced active player"
                        showOptionsSheet = false
                    }
                )

                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }

    // Add-To-Playlist Bottom Sheet
    if (showPlaylistPickerSheet && hasTrack) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        var newPlaylistName by remember { mutableStateOf("") }
        ModalBottomSheet(
            onDismissRequest = { showPlaylistPickerSheet = false },
            sheetState = sheetState,
            containerColor = theme.recessedBackground,
            contentColor = theme.primaryText
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = "Save \"$effectiveTitle\" to Playlist",
                    color = theme.primaryText,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

                val trackInput = PlaylistTrackInput(
                    title = effectiveTitle,
                    artist = effectiveArtist,
                    album = effectiveAlbum,
                    album_art_url = activeMedia?.albumArtUrl,
                    spotify_uri = nowPlaying?.spotifyUri,
                    track_id = currentCanonicalTrackId,
                    source_player = sourcePackage,
                    duration_ms = effectiveDurationMs.takeIf { it > 0L }
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = newPlaylistName,
                        onValueChange = { newPlaylistName = it },
                        placeholder = { Text("New playlist name…", fontSize = 13.sp) },
                        singleLine = true,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = primaryAccent,
                            unfocusedBorderColor = glassBorder,
                            focusedTextColor = theme.primaryText,
                            unfocusedTextColor = theme.primaryText
                        ),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.weight(1f)
                    )
                    Button(
                        enabled = newPlaylistName.isNotBlank(),
                        onClick = {
                            val name = newPlaylistName.trim()
                            vm.createOrAddToTuneMindPlaylistAsync(
                                name = name,
                                tracks = listOf(trackInput),
                                appendIfExists = true
                            )
                            actionStatus = "Saved to \"$name\""
                            showPlaylistPickerSheet = false
                        },
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = primaryAccent,
                            contentColor = adaptiveOnAccentColor(primaryAccent)
                        )
                    ) {
                        Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Create", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }

                if (tuneMindPlaylists.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        tuneMindPlaylists.take(10).forEach { pl ->
                            val alreadyIn = pl.tracks.any {
                                it.title.equals(effectiveTitle, ignoreCase = true)
                            }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(glassFill)
                                    .border(0.75.dp, glassBorder, RoundedCornerShape(14.dp))
                                    .clickable {
                                        vm.createOrAddToTuneMindPlaylistAsync(
                                            name = pl.playlist.name,
                                            tracks = listOf(trackInput),
                                            appendIfExists = true
                                        )
                                        actionStatus = "Added \"$effectiveTitle\" to \"${pl.playlist.name}\""
                                        showPlaylistPickerSheet = false
                                    }
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                                        contentDescription = null,
                                        tint = primaryAccent,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Column {
                                        Text(
                                            text = pl.playlist.name,
                                            color = theme.primaryText,
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${pl.tracks.size} track${if (pl.tracks.size == 1) "" else "s"}",
                                            color = theme.secondaryText,
                                            fontSize = 11.5.sp
                                        )
                                    }
                                }
                                if (alreadyIn) {
                                    Icon(
                                        imageVector = Icons.Rounded.CheckCircle,
                                        contentDescription = "Saved",
                                        tint = successAccent,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(14.dp))
            }
        }
    }

    // Universal Song Memory Profile Sheet for Currently Playing Song
    if (showUniversalSongSheet && hasTrack) {
        UniversalSongMemoryProfileSheet(
            target = SongMemorySheetTarget(
                title = effectiveTitle,
                artist = effectiveArtist,
                recordingId = currentCanonicalTrackId,
                trackId = currentCanonicalTrackId,
                album = effectiveAlbum,
                albumArtUrl = activeMedia?.albumArtUrl,
                playCountHint = currentPlayCount,
                vaultStatusHint = currentVaultStatus
            ),
            vm = vm,
            onDismiss = { showUniversalSongSheet = false },
            onPlayNow = {
                onPlayTrack(effectiveTitle, effectiveArtist, nowPlaying?.spotifyUri, selectedTargetPlayer)
            }
        )
    }
}

@Composable
private fun FlagshipPlaybackScrubber(
    fraction: Float,
    canSeek: Boolean,
    isPlaying: Boolean,
    elapsedLabel: String,
    totalLabel: String,
    activeColor: Color,
    trackColor: Color,
    labelColor: Color,
    onScrubChange: (Float) -> Unit,
    onScrubFinished: (Float) -> Unit
) {
    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(fraction) }
    val barHeight by animateDpAsState(
        targetValue = if (isDragging) 6.dp else 4.dp,
        label = "scrubber_height"
    )
    val thumbSize by animateDpAsState(
        targetValue = if (isDragging) 14.dp else if (canSeek || isPlaying) 10.dp else 8.dp,
        label = "scrubber_thumb"
    )
    val displayed = if (isDragging) dragFraction else fraction.coerceIn(0f, 1f)

    Column(modifier = Modifier.fillMaxWidth()) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(28.dp)
                .pointerInput(canSeek) {
                    detectTapGestures { offset ->
                        if (canSeek && size.width > 0) {
                            val next = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                            onScrubChange(next)
                            onScrubFinished(next)
                        }
                    }
                }
                .pointerInput(canSeek) {
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            if (canSeek && size.width > 0) {
                                isDragging = true
                                val next = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                                dragFraction = next
                                onScrubChange(next)
                            }
                        },
                        onHorizontalDrag = { change, _ ->
                            if (canSeek && size.width > 0) {
                                change.consume()
                                val next = (change.position.x / size.width.toFloat()).coerceIn(0f, 1f)
                                dragFraction = next
                                onScrubChange(next)
                            }
                        },
                        onDragEnd = {
                            if (isDragging) {
                                isDragging = false
                                onScrubFinished(dragFraction)
                            }
                        },
                        onDragCancel = {
                            isDragging = false
                        }
                    )
                },
            contentAlignment = Alignment.CenterStart
        ) {
            val density = LocalDensity.current
            val widthPx = with(density) { maxWidth.toPx() }
            val thumbPx = with(density) { thumbSize.toPx() }
            val usablePx = (widthPx - thumbPx).coerceAtLeast(1f)
            val thumbOffsetPx = (displayed * usablePx).roundToInt()

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(barHeight)
                    .clip(CircleShape)
                    .background(trackColor)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(displayed.coerceAtLeast(0.005f))
                        .height(barHeight)
                        .clip(CircleShape)
                        .background(activeColor)
                )
            }

            Box(
                modifier = Modifier
                    .offset { IntOffset(thumbOffsetPx, 0) }
                    .size(thumbSize)
                    .clip(CircleShape)
                    .background(activeColor)
            )
        }

        Spacer(modifier = Modifier.height(2.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = elapsedLabel,
                color = labelColor,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = totalLabel,
                color = labelColor,
                fontSize = 11.5.sp,
                fontWeight = FontWeight.Medium
            )
        }
    }
}

@Composable
private fun QuietFooterLink(
    label: String,
    icon: ImageVector,
    tint: Color,
    onClick: () -> Unit
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 6.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(15.dp)
        )
        Text(
            text = label,
            color = tint,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun OptionsRowItem(
    icon: ImageVector,
    label: String,
    tint: Color,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = tint,
            modifier = Modifier.size(20.dp)
        )
        Text(
            text = label,
            color = tint,
            fontSize = 14.5.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.weight(1f)
        )
        Icon(
            imageVector = Icons.Rounded.ChevronRight,
            contentDescription = null,
            tint = tint.copy(alpha = 0.5f),
            modifier = Modifier.size(18.dp)
        )
    }
}

private suspend fun lookupLocalMediaDurationMs(
    context: Context,
    title: String,
    artist: String
): Long = withContext(Dispatchers.IO) {
    runCatching {
        val projection = arrayOf(
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.DURATION
        )
        context.contentResolver.query(
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
            projection,
            null,
            null,
            null
        )?.use { cursor ->
            val titleIdx = cursor.getColumnIndex(MediaStore.Audio.Media.TITLE)
            val artistIdx = cursor.getColumnIndex(MediaStore.Audio.Media.ARTIST)
            val durIdx = cursor.getColumnIndex(MediaStore.Audio.Media.DURATION)
            while (cursor.moveToNext()) {
                val cTitle = if (titleIdx >= 0) cursor.getString(titleIdx).orEmpty() else ""
                val cArtist = if (artistIdx >= 0) cursor.getString(artistIdx).orEmpty() else ""
                val cDur = if (durIdx >= 0) cursor.getLong(durIdx).coerceAtLeast(0L) else 0L
                if (cDur > 0L && ListeningPlayDeduplicator.isSameTrack(cTitle, cArtist, null, title, artist, null)) {
                    return@runCatching cDur
                }
            }
        }
        0L
    }.getOrDefault(0L)
}

private data class AudioRouteUi(val label: String, val icon: ImageVector)

private fun resolveActiveAudioRoute(context: Context): AudioRouteUi {
    val am = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        ?: return AudioRouteUi("Phone Speaker", Icons.Rounded.Speaker)
    val devices = runCatching { am.getDevices(AudioManager.GET_DEVICES_OUTPUTS) }.getOrNull()
        ?: return AudioRouteUi("Phone Speaker", Icons.Rounded.Speaker)
    val bt = devices.firstOrNull {
        it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
            it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
            it.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
            it.type == AudioDeviceInfo.TYPE_BLE_SPEAKER
    }
    if (bt != null) {
        val name = bt.productName?.toString()?.trim()?.takeIf { it.isNotBlank() } ?: "Bluetooth Audio"
        return AudioRouteUi(name, Icons.Rounded.BluetoothAudio)
    }
    val wired = devices.firstOrNull {
        it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
            it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
            it.type == AudioDeviceInfo.TYPE_USB_HEADSET
    }
    if (wired != null) {
        return AudioRouteUi("Wired Headphones", Icons.Rounded.Headphones)
    }
    return AudioRouteUi("Phone Speaker", Icons.Rounded.Speaker)
}

private fun formatTrackTime(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val min = totalSec / 60L
    val sec = totalSec % 60L
    return "%d:%02d".format(min, sec)
}
