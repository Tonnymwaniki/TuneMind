package com.tunemind.app.domain.execution

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

data class PlaylistTrackInput(
    val title: String,
    val artist: String = "",
    val album: String? = null,
    val album_art_url: String? = null,
    val genre: String? = null,
    val reason: String? = null,
    val spotify_uri: String? = null,
    val track_id: String? = null,
    val ytm_video_id: String? = null,
    val source_player: String? = null,
    val duration_ms: Long? = null,
    val preview_url: String? = null,
    val play_url: String? = null,
    val provenance_label: String? = null,
    val is_ai_inferred: Boolean = false,
    val providerLinks: List<String> = emptyList()
)

data class AgentToolCallPayload(
    val action: String = "ADVISE_ONLY",
    val track_title: String? = null,
    val track_artist: String? = null,
    val track_id: String? = null,
    val spotify_uri: String? = null,
    val context_uri: String? = null,
    val shuffle_enabled: Boolean? = null,
    val repeat_mode: String? = null,
    val seek_position_ms: Long? = null,
    val seek_delta_ms: Long? = null,
    val device_id: String? = null,
    val device_name: String? = null,
    val ytm_video_id: String? = null,
    val preview_url: String? = null,
    val audius_stream_url: String? = null,
    val deezer_url: String? = null,
    val target_player: String? = null,
    val remember_default_player: Boolean? = null,
    val volume_percent: Int? = null,
    val palette_id: String? = null,
    val custom_accent_hex: String? = null,
    val theme_behavior: String? = null,
    val autonomous_dj_enabled: Boolean? = null,
    val stay_in_tunemind_enabled: Boolean? = null,
    val strict_no_app_switch_enabled: Boolean? = null,
    val never_open_external_app: Boolean? = null,
    val target_screen: String? = null,
    val expect_follow_up: Boolean = false,
    val playlist_name: String? = null,
    val new_playlist_name: String? = null,
    val playlist_description: String? = null,
    val mood_or_audience: String? = null,
    val playlist_tracks: List<PlaylistTrackInput> = emptyList(),
    val queue_tracks: List<PlaylistTrackInput> = emptyList(),
    val candidate_tracks: List<PlaylistTrackInput> = emptyList(),
    val open_playlist_screen: Boolean? = null,
    val sleep_timer_minutes: Int? = null,
    val kids_mode_enabled: Boolean? = null,
    val extra_actions: List<AgentToolCallPayload> = emptyList()
)

data class OsExecutionCommand(
    val intent: String, // "OS_MEDIA_NEXT_AND_DEEP_LINK", "OS_SPOTIFY_CONTEXT", "OS_MEDIA_SEEK", "OS_MEDIA_PAUSE", "OS_MEDIA_RESUME", "OS_MEDIA_NEXT", "OS_MEDIA_PREV", "NONE"
    val target_player: String, // e.g., "com.spotify.music"
    val search_query: String,
    val suggested_bpm_target: Int? = null,
    val track_title: String? = null,
    val track_artist: String? = null,
    val track_id: String? = null,
    val spotify_uri: String? = null,
    val context_uri: String? = null,
    val shuffle_enabled: Boolean? = null,
    val seek_position_ms: Long? = null,
    val seek_delta_ms: Long? = null,
    val ytm_video_id: String? = null,
    val preview_url: String? = null,
    val audius_stream_url: String? = null,
    val deezer_url: String? = null,
    val never_open_external_app: Boolean = false
)

data class ReasoningResponse(
    val calculated_satiety_percentage: Int,
    val flow_state_analysis: String,
    val voice_agent_tts: String,
    val os_execution_command: OsExecutionCommand,
    val reasoning_mode: String = "SONIC_CURATOR",
    val agent_tool_call: AgentToolCallPayload? = null,
    val database_tags: List<String> = emptyList(),
    val voice_agent_audio_base64: String? = null
)

class TuneMindExecutionEngine(private val context: Context) {
    private val TAG = "TuneMindExecution"
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as android.media.AudioManager
    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())
    private val engineScope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    fun executeBackendCommand(
        response: ReasoningResponse,
        onBeforeLaunch: (() -> Unit)? = null,
        onFinished: (() -> Unit)? = null,
        onLaunchResult: ((com.tunemind.app.provider.PlaybackLaunchResult) -> Unit)? = null
    ) {
        Log.d(TAG, "Executing AI Command: ${response.os_execution_command.intent} | Tool: ${response.agent_tool_call?.action} | Query: ${response.os_execution_command.search_query}")


        // If the tool call is SET_VOLUME_PERCENT, adjust system volume right away
        response.agent_tool_call?.volume_percent?.let { targetVol ->
            setSystemMediaVolume(targetVol)
        }

        onBeforeLaunch?.invoke()

        when (response.os_execution_command.intent) {
            "OS_MEDIA_NEXT_AND_DEEP_LINK" -> {
                launchTargetPlayer(
                    targetPackage = response.os_execution_command.target_player,
                    searchQuery = response.os_execution_command.search_query,
                    trackTitle = response.os_execution_command.track_title,
                    trackArtist = response.os_execution_command.track_artist,
                    trackId = response.os_execution_command.track_id ?: response.agent_tool_call?.track_id,
                    spotifyUri = response.os_execution_command.spotify_uri ?: response.agent_tool_call?.spotify_uri,
                    ytmVideoId = response.os_execution_command.ytm_video_id ?: response.agent_tool_call?.ytm_video_id,
                    deezerUrl = response.os_execution_command.deezer_url ?: response.agent_tool_call?.deezer_url,
                    neverOpenExternalApp = response.os_execution_command.never_open_external_app,
                    onLaunchResult = onLaunchResult
                )
                onFinished?.invoke()
            }
            "OS_SPOTIFY_CONTEXT" -> {
                val ctxUri = response.os_execution_command.context_uri
                    ?: response.agent_tool_call?.context_uri
                    ?: response.os_execution_command.spotify_uri
                    ?: ""
                val shuffleFlag = response.os_execution_command.shuffle_enabled
                    ?: response.agent_tool_call?.shuffle_enabled
                val label = response.agent_tool_call?.playlist_name
                    ?: response.os_execution_command.track_title
                    ?: "Spotify Mix"
                launchSpotifyContextSilently(
                    contextUri = ctxUri,
                    shuffleEnabled = shuffleFlag,
                    label = label,
                    onLaunchResult = onLaunchResult
                )
                onFinished?.invoke()
            }
            "OS_MEDIA_SEEK" -> {
                val posMs = response.os_execution_command.seek_position_ms
                    ?: response.agent_tool_call?.seek_position_ms
                val deltaMs = response.os_execution_command.seek_delta_ms
                    ?: response.agent_tool_call?.seek_delta_ms
                seekCurrentMedia(posMs, deltaMs)
                onFinished?.invoke()
            }
            "OS_MEDIA_PAUSE" -> {
                pauseCurrentMedia()
                onFinished?.invoke()
            }
            "OS_MEDIA_RESUME" -> {
                resumeCurrentMedia()
                onFinished?.invoke()
            }
            "OS_MEDIA_NEXT" -> {
                skipToNextMedia()
                onFinished?.invoke()
            }
            "OS_MEDIA_PREV" -> {
                skipToPreviousMedia()
                onFinished?.invoke()
            }
            else -> {
                onFinished?.invoke()
            }
        }
    }

    fun pauseCurrentMedia() {
        try {
            com.tunemind.app.provider.TuneMindInAppPlayer.pause()
            com.tunemind.app.provider.TuneMindYouTubeEmbedController.pause()
        } catch (_: Throwable) {}
        var handledBySession = false
        try {
            handledBySession = com.tunemind.app.service.TuneMindListenerService.instance?.pause() == true
        } catch (e: Exception) {
            Log.w(TAG, "MediaController pause notice: ${e.message}")
        }
        try {
            val downEvent = android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_MEDIA_PAUSE)
            val upEvent = android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, android.view.KeyEvent.KEYCODE_MEDIA_PAUSE)
            audioManager.dispatchMediaKeyEvent(downEvent)
            audioManager.dispatchMediaKeyEvent(upEvent)
        } catch (e: Exception) {
            Log.w(TAG, "AudioManager pause dispatch notice: ${e.message}")
        }
        Log.d(TAG, "Executed OS Media Pause (handledBySession=$handledBySession)")
    }

    fun resumeCurrentMedia() {
        val ytResumed = runCatching {
            if (com.tunemind.app.provider.TuneMindYouTubeEmbedController.hasActiveVideo()) {
                com.tunemind.app.provider.TuneMindYouTubeEmbedController.resume()
            } else false
        }.getOrDefault(false)
        if (ytResumed) {
            Log.d(TAG, "Resumed TuneMind In-App YouTube Player")
            return
        }
        val inAppResumed = runCatching {
            if (com.tunemind.app.provider.TuneMindInAppPlayer.hasActiveTrack()) {
                com.tunemind.app.provider.TuneMindInAppPlayer.resume()
            } else false
        }.getOrDefault(false)
        if (inAppResumed) {
            Log.d(TAG, "Resumed native TuneMind In-App Player")
            return
        }
        var handledBySession = false
        try {
            handledBySession = com.tunemind.app.service.TuneMindListenerService.instance?.play() == true
        } catch (e: Exception) {
            Log.w(TAG, "MediaController play notice: ${e.message}")
        }
        try {
            val downEvent = android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_MEDIA_PLAY)
            val upEvent = android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, android.view.KeyEvent.KEYCODE_MEDIA_PLAY)
            audioManager.dispatchMediaKeyEvent(downEvent)
            audioManager.dispatchMediaKeyEvent(upEvent)
        } catch (e: Exception) {
            Log.w(TAG, "AudioManager play dispatch notice: ${e.message}")
        }
        Log.d(TAG, "Executed OS Media Resume (handledBySession=$handledBySession)")
    }

    fun skipToNextMedia() {
        try {
            com.tunemind.app.service.TuneMindListenerService.instance?.skipNext()
        } catch (e: Exception) {
            Log.w(TAG, "MediaController skipNext notice: ${e.message}")
        }
        try {
            val downEvent = android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_MEDIA_NEXT)
            val upEvent = android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, android.view.KeyEvent.KEYCODE_MEDIA_NEXT)
            audioManager.dispatchMediaKeyEvent(downEvent)
            audioManager.dispatchMediaKeyEvent(upEvent)
        } catch (e: Exception) {
            Log.w(TAG, "AudioManager next dispatch notice: ${e.message}")
        }
    }

    fun skipToPreviousMedia() {
        try {
            com.tunemind.app.service.TuneMindListenerService.instance?.skipPrev()
        } catch (e: Exception) {
            Log.w(TAG, "MediaController skipPrev notice: ${e.message}")
        }
        try {
            val downEvent = android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN, android.view.KeyEvent.KEYCODE_MEDIA_PREVIOUS)
            val upEvent = android.view.KeyEvent(android.view.KeyEvent.ACTION_UP, android.view.KeyEvent.KEYCODE_MEDIA_PREVIOUS)
            audioManager.dispatchMediaKeyEvent(downEvent)
            audioManager.dispatchMediaKeyEvent(upEvent)
        } catch (e: Exception) {
            Log.w(TAG, "AudioManager prev dispatch notice: ${e.message}")
        }
    }

    fun seekCurrentMedia(positionMs: Long?, deltaMs: Long?) {
        val targetDelta = deltaMs
        val absPos = positionMs
        val ytActive = runCatching { com.tunemind.app.provider.TuneMindYouTubeEmbedController.hasActiveVideo() }.getOrDefault(false)
        if (ytActive) {
            val cur = com.tunemind.app.provider.TuneMindYouTubeEmbedController.positionMsFlow.value
            val dest = (absPos ?: (cur + (targetDelta ?: 0L))).coerceAtLeast(0L)
            com.tunemind.app.provider.TuneMindYouTubeEmbedController.seekTo(dest)
            return
        }
        val inAppActive = runCatching { com.tunemind.app.provider.TuneMindInAppPlayer.hasActiveTrack() }.getOrDefault(false)
        if (inAppActive) {
            val cur = com.tunemind.app.provider.TuneMindInAppPlayer.positionMsFlow.value
            val dest = (absPos ?: (cur + (targetDelta ?: 0L))).coerceAtLeast(0L)
            com.tunemind.app.provider.TuneMindInAppPlayer.seekTo(dest)
            return
        }
        val snapPos = com.tunemind.app.service.TuneMindListenerService.instance
            ?.getActivePlaybackSnapshot()?.positionMs ?: 0L
        val dest = (absPos ?: (snapPos + (targetDelta ?: 0L))).coerceAtLeast(0L)
        runCatching { com.tunemind.app.service.TuneMindListenerService.instance?.seekTo(positionMs = dest) }
    }

    @Suppress("UNUSED_PARAMETER")
    fun launchSpotifyContextSilently(
        contextUri: String,
        shuffleEnabled: Boolean? = null,
        label: String = "Spotify Mix",
        onLaunchResult: ((com.tunemind.app.provider.PlaybackLaunchResult) -> Unit)? = null
    ) {
        if (contextUri.isBlank()) return
        val opened = runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(contextUri)).apply {
                setPackage("com.spotify.music")
                putExtra(Intent.EXTRA_REFERRER, Uri.parse("android-app://${context.packageName}"))
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }.isSuccess
        val mapped = if (opened) {
            com.tunemind.app.provider.PlaybackLaunchResult.DirectPlaybackLaunched(
                providerId = "spotify",
                providerDisplayName = "Spotify",
                trackTitle = label,
                destinationUri = contextUri,
                message = "Opened $label directly in Spotify."
            )
        } else {
            com.tunemind.app.provider.PlaybackLaunchResult.LaunchFailed(
                providerId = "spotify",
                reason = "Could not open Spotify for $label."
            )
        }
        mainHandler.post { onLaunchResult?.invoke(mapped) }
    }

    fun setSystemMediaVolume(percent: Int) {
        try {
            val clamped = percent.coerceIn(10, 100)
            val maxVol = audioManager.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC)
            val targetIndex = ((maxVol * clamped) / 100f).toInt().coerceIn(1, maxVol)
            audioManager.setStreamVolume(
                android.media.AudioManager.STREAM_MUSIC,
                targetIndex,
                android.media.AudioManager.FLAG_SHOW_UI
            )
            Log.d(TAG, "Set system STREAM_MUSIC volume to $clamped% ($targetIndex/$maxVol)")
        } catch (e: Exception) {
            Log.w(TAG, "Failed to adjust system volume: ${e.message}")
        }
    }

    private fun launchTargetPlayer(
        targetPackage: String,
        searchQuery: String,
        trackTitle: String? = null,
        trackArtist: String? = null,
        trackId: String? = null,
        spotifyUri: String? = null,
        ytmVideoId: String? = null,
        deezerUrl: String? = null,
        neverOpenExternalApp: Boolean = false,
        onLaunchResult: ((com.tunemind.app.provider.PlaybackLaunchResult) -> Unit)? = null
    ) {
        kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
            try {
                Log.d(TAG, "Auto-playing synced track in $targetPackage with query: '$searchQuery' title: '$trackTitle' artist: '$trackArtist' id: '$trackId' uri: '$spotifyUri' ytm: '$ytmVideoId' neverOpenExternalApp=$neverOpenExternalApp")

                val cleanQuery = searchQuery.trim()
                val byParts = Regex("\\s+by\\s+", RegexOption.IGNORE_CASE).split(cleanQuery, 2)
                val resolvedTitle = trackTitle?.trim()?.ifBlank { null } ?: run {
                    if (cleanQuery.contains(" - ")) cleanQuery.substringBefore(" - ").trim()
                    else if (byParts.size == 2) byParts[0].trim()
                    else cleanQuery
                }
                val resolvedArtist = trackArtist?.trim()?.ifBlank { null } ?: run {
                    if (cleanQuery.contains(" - ")) cleanQuery.substringAfter(" - ").trim()
                    else if (byParts.size == 2) byParts[1].trim()
                    else ""
                }

                // Resolve exact music provider matching package name, providerId, or display name
                val registry = com.tunemind.app.provider.MusicProviderRegistry.getInstance(context)
                val targetTrim = targetPackage.trim()
                val resolvedProvider = registry.getInstalledProviders().firstOrNull { p ->
                    p.packageName.equals(targetTrim, ignoreCase = true) ||
                        p.providerId.equals(targetTrim, ignoreCase = true) ||
                        p.displayName.equals(targetTrim, ignoreCase = true) ||
                        p.displayName.contains(targetTrim, ignoreCase = true)
                }
                val finalProviderId = resolvedProvider?.providerId ?: when {
                    targetTrim.contains("spotify", ignoreCase = true) -> "spotify"
                    targetTrim.contains("boomplay", ignoreCase = true) -> "boomplay"
                    targetTrim.contains("youtube", ignoreCase = true) -> "youtube_music"
                    targetTrim.contains("audiomack", ignoreCase = true) -> "audiomack"
                    targetTrim.contains("tunemind", ignoreCase = true) -> "tunemind_inapp"
                    else -> targetTrim
                }
                val finalPackageName = resolvedProvider?.packageName ?: when (finalProviderId) {
                    "tunemind_inapp" -> "com.tunemind.app"
                    "boomplay" -> "com.afmobi.boomplaymusic"
                    "youtube_music" -> "com.google.android.apps.youtube.music"
                    "audiomack" -> "com.audiomack"
                    else -> targetTrim
                }
                val finalDisplayName = resolvedProvider?.displayName ?: when (finalProviderId) {
                    "spotify" -> "Spotify"
                    "boomplay" -> "Boomplay"
                    "youtube_music" -> "YouTube Music"
                    "audiomack" -> "Audiomack"
                    "tunemind_inapp" -> "TuneMind In-App Player"
                    else -> "Target Player"
                }

                val isSpotifyTarget = finalPackageName.contains("spotify", ignoreCase = true)
                val isYouTubeTarget = finalPackageName.contains("youtube", ignoreCase = true)
                val isAudiomackTarget = finalPackageName.contains("audiomack", ignoreCase = true)
                val directBackendSpotifyUri = com.tunemind.app.provider.MusicPlayerAutoLauncher.extractSpotifyTrackUri(spotifyUri)

                // v1.0 compliance: skip remote Spotify Connect API probing; use clean Open Catalog + chosen player handoff
                val spotifyPremiumDirectReady = false
                val needsInAppFullStreamId = neverOpenExternalApp && ytmVideoId.isNullOrBlank()
                val openResolved = if (
                    spotifyPremiumDirectReady ||
                    (
                        !needsInAppFullStreamId &&
                        (
                            (isSpotifyTarget && !directBackendSpotifyUri.isNullOrBlank()) ||
                            (isYouTubeTarget && !ytmVideoId.isNullOrBlank())
                        )
                    )
                ) {
                    null
                } else {
                    com.tunemind.app.provider.UniversalTrackResolver.resolveTrackBlocking(
                        context = context,
                        cleanTitle = resolvedTitle,
                        cleanArtist = resolvedArtist,
                        fullQuery = cleanQuery.ifBlank { "$resolvedTitle $resolvedArtist".trim() }
                    )
                }

                val effectiveYtmId = ytmVideoId?.takeIf { it.isNotBlank() } ?: openResolved?.ytmVideoId
                val canonicalIdentity = com.tunemind.app.domain.model.TrackIdentityResolver.resolveCanonicalIdentity(
                    trackId = trackId ?: openResolved?.trackId,
                    spotifyUri = null,
                    title = resolvedTitle,
                    artist = resolvedArtist
                )
                val explicitDeepLink = when {
                    isYouTubeTarget && !effectiveYtmId.isNullOrBlank() ->
                        "https://music.youtube.com/watch?v=$effectiveYtmId"
                    isSpotifyTarget && !directBackendSpotifyUri.isNullOrBlank() -> directBackendSpotifyUri
                    isSpotifyTarget && !openResolved?.spotifyUri.isNullOrBlank() -> openResolved!!.spotifyUri
                    isSpotifyTarget && !spotifyUri.isNullOrBlank() && spotifyUri.contains("spotify", ignoreCase = true) ->
                        spotifyUri.trim()
                    isSpotifyTarget && !openResolved?.spotifyUrl.isNullOrBlank() -> openResolved!!.spotifyUrl
                    isAudiomackTarget && !openResolved?.audiomackUrl.isNullOrBlank() -> openResolved!!.audiomackUrl
                    !isSpotifyTarget && !(deezerUrl ?: openResolved?.deezerUrl).isNullOrBlank() ->
                        (deezerUrl ?: openResolved?.deezerUrl)!!.trim()
                    !spotifyUri.isNullOrBlank() && spotifyUri.startsWith("http", ignoreCase = true) -> spotifyUri.trim()
                    else -> null
                }

                val effectiveSpotifyUri = directBackendSpotifyUri ?: openResolved?.spotifyUri ?: spotifyUri
                val targetTrack = com.tunemind.app.domain.recommendation.RecommendedTrack(
                    id = canonicalIdentity.trackId,
                    title = resolvedTitle,
                    artist = resolvedArtist,
                    reason = "Autonomous neuro-acoustic flow match",
                    confidence = 0.98f,
                    trackId = canonicalIdentity.trackId,
                    providerTrackId = effectiveYtmId,
                    spotifyUri = effectiveSpotifyUri
                )

                val useInAppNow = finalProviderId == "local_files" ||
                    finalProviderId == "tunemind_inapp" ||
                    finalPackageName.equals("com.tunemind.app", ignoreCase = true)

                val launchRes = if (useInAppNow) {
                    registry.launchRecommendation(targetTrack, "tunemind_inapp")
                } else {
                    com.tunemind.app.provider.MusicPlayerAutoLauncher.launchWithAutoPlay(
                        context = context,
                        providerId = finalProviderId,
                        displayName = finalDisplayName,
                        packageName = finalPackageName,
                        track = targetTrack,
                        query = cleanQuery.ifBlank { "$resolvedTitle $resolvedArtist".trim() },
                        deepLinkUri = explicitDeepLink,
                        neverOpenExternalApp = neverOpenExternalApp
                    )
                }
                mainHandler.post {
                    onLaunchResult?.invoke(launchRes)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to launch player", e)
            }
        }
    }

    fun shutdown() {
        engineScope.cancel()
        mainHandler.removeCallbacksAndMessages(null)
    }
}
