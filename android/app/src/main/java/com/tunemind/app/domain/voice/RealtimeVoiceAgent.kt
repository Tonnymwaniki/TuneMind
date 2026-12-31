package com.tunemind.app.domain.voice

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.media.audiofx.NoiseSuppressor
import android.os.Build
import android.os.Looper
import android.os.Process
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.util.Log
import androidx.core.app.ActivityCompat
import com.tunemind.app.BuildConfig
import com.tunemind.app.R
import com.tunemind.app.data.auth.TuneMindAuthSessionManager
import com.tunemind.app.provider.TuneMindInAppPlayer
import com.tunemind.app.util.PermissionUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import org.json.JSONObject
import java.util.TimeZone
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

enum class RealtimePhase {
    IDLE,
    CONNECTING,
    WAKING,
    RECONNECTING,
    LISTENING,
    THINKING_CALLING_TOOLS,
    SPEAKING,
    MUSIC_FOLLOW_UP,
    ERROR
}

data class VoiceToolStep(
    val tool: String,
    val label: String,
    val isDone: Boolean = false
)

data class RealtimeVoiceUiState(
    val phase: RealtimePhase = RealtimePhase.IDLE,
    val isSessionActive: Boolean = false,
    val isMicCapturing: Boolean = false,
    val isStreamReady: Boolean = false,
    val liveTranscript: String = "Tap the orb to talk with TuneMind",
    val activeToolName: String = "",
    val activeToolStatus: String = "",
    val toolSteps: List<VoiceToolStep> = emptyList(),
    val lastToolSummary: String = "",
    val micEnergy: Float = 0f,
    val errorMessage: String? = null
) {
    fun toLegacyAgentState(): AgentState = when (phase) {
        RealtimePhase.IDLE, RealtimePhase.MUSIC_FOLLOW_UP -> AgentState.IDLE
        RealtimePhase.CONNECTING, RealtimePhase.WAKING, RealtimePhase.RECONNECTING,
        RealtimePhase.THINKING_CALLING_TOOLS -> AgentState.THINKING
        RealtimePhase.LISTENING -> AgentState.LISTENING
        RealtimePhase.SPEAKING -> AgentState.SPEAKING
        RealtimePhase.ERROR -> AgentState.ERROR
    }
}

class RealtimeVoiceAgent(context: Context) {
    companion object {
        private const val TAG = "RealtimeVoiceAgent"
        private const val INPUT_SAMPLE_RATE_HZ = 16_000
        private const val OUTPUT_SAMPLE_RATE_HZ = 24_000
        // 600 ms hardware ring buffer + 120 ms jitter pre-buffer at 24 kHz mono PCM16 (48 bytes/ms)
        private const val OUTPUT_BUFFER_BYTES_MIN = 24_000 * 2 * 600 / 1000 // 28,800 bytes
        private const val OUTPUT_PREBUFFER_BYTES = 24_000 * 2 * 120 / 1000 // 5,760 bytes (120 ms)
        private const val OUTPUT_PREBUFFER_MAX_WAIT_MS = 140L
        private const val OUTPUT_FADE_IN_SAMPLES = 96 // 4 ms soft fade-in at 24 kHz to prevent clicks
        private const val OUTPUT_QUEUE_CAPACITY = 256
        private const val MIC_FRAME_MS = 20L
        private const val MIC_FRAME_BYTES = 640 // 20 ms of 16 kHz mono PCM16 (official Android STT standard).
        private const val MIC_QUEUE_FRAMES = 75 // Brief scheduling delays; real-time paced capture starts on configured.
        private const val ZERO_MIC_FALLBACK_MS = 1_200L
        private const val RELAY_READY_CACHE_MS = 25_000L
        private const val RELAY_WAKE_TIMEOUT_MS = 75_000L
        private const val PROVIDER_READY_TIMEOUT_MS = 15_000L
        private const val SESSION_CLOSE_TIMEOUT_MS = 1_000L
    }

    private val appContext = context.applicationContext
    private val deviceTools = TuneMindDeviceVoiceTools(appContext)
    @Volatile
    private var provideChatContext: (() -> List<Pair<String, String>>)? = null
    @Volatile
    private var onChatTurnRecorded: ((
        isUser: Boolean,
        text: String,
        tracks: List<com.tunemind.app.domain.execution.PlaylistTrackInput>,
        playlistName: String?,
        reasoningSteps: List<String>,
        newsWireCards: List<ChatNewsWireCard>,
        idolPulseCards: List<ChatIdolPulseCard>
    ) -> Unit)? = null
    @Volatile
    private var onOpenStudioMode: ((mode: String, autoStartSinging: Boolean) -> Unit)? = null

    fun bindChatBridge(
        provideContext: () -> List<Pair<String, String>>,
        onTurnRecorded: (
            isUser: Boolean,
            text: String,
            tracks: List<com.tunemind.app.domain.execution.PlaylistTrackInput>,
            playlistName: String?,
            reasoningSteps: List<String>,
            newsWireCards: List<ChatNewsWireCard>,
            idolPulseCards: List<ChatIdolPulseCard>
        ) -> Unit,
        onStudioModeRequested: ((mode: String, autoStartSinging: Boolean) -> Unit)? = null
    ) {
        provideChatContext = provideContext
        onChatTurnRecorded = onTurnRecorded
        onOpenStudioMode = onStudioModeRequested
    }

    private var pendingTurnTracks: List<com.tunemind.app.domain.execution.PlaylistTrackInput> = emptyList()
    private var pendingTurnPlaylistName: String? = null
    private var pendingTurnTools: List<String> = emptyList()
    private var pendingTurnNewsWireCards: List<ChatNewsWireCard> = emptyList()
    private var pendingTurnIdolPulseCards: List<ChatIdolPulseCard> = emptyList()
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val audioPlaybackDispatcher = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "TuneMind-VoiceAudio").apply { isDaemon = true }
    }.asCoroutineDispatcher()
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private val wsClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .pingInterval(20, TimeUnit.SECONDS)
            .build()
    }
    private val healthClient by lazy { wsClient.newBuilder().callTimeout(4, TimeUnit.SECONDS).build() }
    private val healthCheckLock = Mutex()
    private var lastHealthyAt: Long? = null
    private val useUsbBackend get() = BuildConfig.DEBUG && BuildConfig.TUNEMIND_USB_BACKEND

    private val _uiState = MutableStateFlow(RealtimeVoiceUiState())
    val uiState: StateFlow<RealtimeVoiceUiState> = _uiState.asStateFlow()

    @Volatile
    private var webSocket: WebSocket? = null
    @Volatile
    private var audioRecord: AudioRecord? = null
    @Volatile
    private var audioTrack: AudioTrack? = null
    private var echoCanceler: AcousticEchoCanceler? = null
    private var noiseSuppressor: NoiseSuppressor? = null
    private var audioFocusRequest: AudioFocusRequest? = null

    private var recordJob: Job? = null
    private var micSendJob: Job? = null
    private data class MicFrame(val bytes: ByteString, val capturedAt: Long)
    private class MicTiming(val startedAt: Long) {
        var microphoneReadyMs: Long? = null
        var providerReadyMs: Long? = null
        var firstSendMs: Long? = null
        var firstAcceptedMs: Long? = null
        var firstReplyMs: Long? = null
        var maxQueueAgeMs = 0L
        var sentFrames = 0
    }
    private var micFrames: Channel<MicFrame>? = null
    private var micTiming: MicTiming? = null
    private var playbackJob: Job? = null
    private data class VoiceAudio(val pcm: ByteArray, val epoch: Long)
    private var playbackChannel = Channel<VoiceAudio>(capacity = OUTPUT_QUEUE_CAPACITY)
    private val omniPlaybackLock = Any()
    private val omniPlaybackEpoch = AtomicLong(0L)
    private val playbackGen = AtomicLong(0L)
    private val totalFramesWritten = AtomicLong(0L)
    private val isConnectingOrActive = AtomicBoolean(false)
    private var sessionGeneration = 0L
    private var connectJob: Job? = null
    private var providerReadyJob: Job? = null
    private var providerConfigured = false
    private var startupRetries = 0
    private var sleepJob: Job? = null
    private var waitingForChoice = false
    private var requestCompleted = false
    private val lastSpeechAt = AtomicLong(0L)
    @Volatile private var isCapturingAudio = false
    @Volatile private var assistantReplyGenerating = false
    @Volatile private var lastAudioChunkReceivedAtMs = 0L
    @Volatile private var pendingPlayerLaunchArgs: JSONObject? = null
    @Volatile private var pendingStudioModeHandoff: Pair<String, Boolean>? = null
    private var deferredPlayerLaunchJob: Job? = null
    private var thinkingTimeoutJob: Job? = null
    private var settleOrDrainJob: Job? = null
    private var phoneAudioViaRelay = false
    private var phoneAudioStatus: String? = null
    private var restoreMusicVolume: (() -> Unit)? = null
    private var phoneAudioAnnouncementJob: Job? = null
    private var devicePlaybackJob: Job? = null

    suspend fun prepareConnection() {
        val auth = TuneMindAuthSessionManager.getInstance(appContext)
        scope.launch { runCatching { auth.ensureFreshAccessToken() } }
        if (!useUsbBackend) relayIsHealthy()
    }

    private fun pulseReadyHaptic() {
        runCatching {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (appContext.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                appContext.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
            } ?: return
            if (!vibrator.hasVibrator()) return
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                vibrator.vibrate(VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK))
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                vibrator.vibrate(VibrationEffect.createOneShot(20L, VibrationEffect.DEFAULT_AMPLITUDE))
            }
        }
    }

    private suspend fun relayIsHealthy(): Boolean = healthCheckLock.withLock {
        if (lastHealthyAt?.let { SystemClock.elapsedRealtime() - it < RELAY_READY_CACHE_MS } == true) {
            return@withLock true
        }
        val healthy = withContext(Dispatchers.IO) {
            val request = Request.Builder().url("https://tunemind.co/health").build()
            runCatching {
                healthClient.newCall(request).execute().use { response ->
                    response.isSuccessful && response.body?.contentType()?.subtype == "json" &&
                        JSONObject(response.body?.string().orEmpty()).optString("status") == "ok"
                }
            }.getOrDefault(false)
        }
        if (healthy) lastHealthyAt = SystemClock.elapsedRealtime()
        healthy
    }

    private suspend fun waitForRelay(generation: Long): Boolean {
        if (useUsbBackend || relayIsHealthy()) return true
        synchronized(this) {
            if (generation != sessionGeneration) return false
            _uiState.value = _uiState.value.copy(phase = RealtimePhase.WAKING)
        }
        val deadline = SystemClock.elapsedRealtime() + RELAY_WAKE_TIMEOUT_MS
        var retryDelay = 1_000L
        while (SystemClock.elapsedRealtime() < deadline) {
            delay(retryDelay)
            if (relayIsHealthy()) return true
            retryDelay = (retryDelay * 2).coerceAtMost(8_000L)
        }
        return false
    }

    @Synchronized
    fun startSession() {
        val auth = TuneMindAuthSessionManager.getInstance(appContext)
        val owner = auth.sessionFlow.value.takeIf { it.isSupabaseAuthenticated }?.userId.orEmpty()
        if (owner.isBlank()) return
        if (ActivityCompat.checkSelfPermission(appContext, Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            stopOmniWithError("Allow microphone access to talk with TuneMind.")
            return
        }
        if (!isConnectingOrActive.compareAndSet(false, true)) return
        startupRetries = 0
        ++sessionGeneration
        lastSpeechAt.set(0L)
        micTiming = MicTiming(SystemClock.elapsedRealtime())
        _uiState.value = RealtimeVoiceUiState(
            phase = RealtimePhase.CONNECTING, isSessionActive = true,
            liveTranscript = "Connecting…"
        )
        assistantReplyGenerating = false
        connectToRelay(owner)
    }

    private fun connectToRelay(owner: String) {
        val generation = sessionGeneration
        val auth = TuneMindAuthSessionManager.getInstance(appContext)
        connectJob?.cancel()
        connectJob = scope.launch {
            val accessToken = scope.async { auth.ensureFreshAccessToken().trim() }
            try {
                if (startupRetries > 0) {
                    delay(500L * startupRetries)
                    if (!waitForRelay(generation)) {
                        synchronized(this@RealtimeVoiceAgent) {
                            if (generation == sessionGeneration) {
                                stopOmniWithError("TuneMind’s server did not become ready. Tap the orb to try again.")
                            }
                        }
                        return@launch
                    }
                }
                synchronized(this@RealtimeVoiceAgent) {
                    if (generation != sessionGeneration) return@launch
                    if (auth.sessionFlow.value.userId != owner) {
                        stopOmniWithError("Sign in again to continue Voice.")
                        return@launch
                    }
                    _uiState.value = _uiState.value.copy(
                        phase = if (startupRetries == 0) RealtimePhase.CONNECTING else RealtimePhase.RECONNECTING
                    )
                }
                val jwt = accessToken.await()
                synchronized(this@RealtimeVoiceAgent) {
                    if (generation != sessionGeneration) return@launch
                    if (jwt.isBlank() || auth.sessionFlow.value.userId != owner) {
                        stopOmniWithError("Sign in again to continue Voice.")
                        return@launch
                    }
                    openOmniRelay(jwt, owner)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                synchronized(this@RealtimeVoiceAgent) {
                    if (generation == sessionGeneration) stopOmniWithError("TuneMind could not connect. Tap the orb to retry.")
                }
            } finally {
                accessToken.cancel()
            }
        }
    }

    fun stopSession() = stopSessionInternal(RealtimePhase.IDLE, "Tap the orb to talk with TuneMind", null)

    fun shutdown() {
        stopSession()
        scope.cancel()
    }

    private fun openOmniRelay(jwt: String, owner: String) {
        val preferredProvider = com.tunemind.app.provider.ListeningJourneyPlayback.preferredProvider(appContext)
        val preferredName = com.tunemind.app.ui.components.MusicPlayerUiHelper.shortDisplayName(preferredProvider)
        val installedNames = com.tunemind.app.ui.components.MusicPlayerUiHelper.filterMusicPlayers(
            appContext,
            com.tunemind.app.provider.MusicProviderRegistry.getInstance(appContext).getInstalledProviders()
        ).map { com.tunemind.app.ui.components.MusicPlayerUiHelper.shortDisplayName(it) }
            .distinct()
            .take(8)
            .joinToString(", ")
        val followedArtistsHeader = runCatching {
            ArtistRadarStore.load(appContext).followedArtists
                .take(10)
                .joinToString(",")
        }.getOrDefault("")
        val request = Request.Builder()
            .url(if (useUsbBackend) "ws://127.0.0.1:3000/ws/pyai-omni"
                else "wss://tunemind.co/ws/pyai-omni")
            .header("Authorization", "Bearer $jwt")
            .header("X-TuneMind-Time-Zone", TimeZone.getDefault().id)
            .header("X-TuneMind-Private-Session", AgentSettingsStore.isPrivateSessionEnabled(appContext).toString())
            .header("X-TuneMind-Phone-Audio", "3")
            .header("X-TuneMind-Voice-Lifecycle", "1")
            .header("X-TuneMind-Voice-UI", "1")
            .header("X-TuneMind-Audio-Rate", INPUT_SAMPLE_RATE_HZ.toString())
            .header("X-TuneMind-Preferred-Player", preferredName)
            .header("X-TuneMind-Installed-Players", installedNames)
            .apply {
                if (followedArtistsHeader.isNotBlank()) {
                    header("X-TuneMind-Followed-Artists", followedArtistsHeader)
                }
            }
            .build()
        webSocket = wsClient.newBuilder().followRedirects(false).build().newWebSocket(request, object : WebSocketListener() {
            override fun onMessage(sock: WebSocket, bytes: ByteString) {
                synchronized(this@RealtimeVoiceAgent) {
                    if (sock !== webSocket || bytes.size < 2) return
                    when (bytes[0].toInt()) {
                        1 -> {
                            if (phoneAudioStatus != null) return
                            requestCompleted = false
                            sleepJob?.cancel()
                            thinkingTimeoutJob?.cancel()
                            if (audioTrack == null) {
                                if (runCatching { startAudioOutputTrack() }.isFailure) {
                                    stopOmniWithError("TuneMind couldn’t start voice audio. Tap the orb to retry.")
                                    return
                                }
                            }
                            micTiming?.let { timing ->
                                if (timing.firstReplyMs == null) {
                                    timing.firstReplyMs = SystemClock.elapsedRealtime() - timing.startedAt
                                    Log.i(TAG, "Voice reply received after ${timing.firstReplyMs}ms")
                                }
                            }
                            if (_uiState.value.phase != RealtimePhase.SPEAKING) {
                                _uiState.value = _uiState.value.copy(phase = RealtimePhase.SPEAKING)
                            }
                            lastAudioChunkReceivedAtMs = SystemClock.elapsedRealtime()
                            val audio = VoiceAudio(bytes.substring(1).toByteArray(), omniPlaybackEpoch.get())
                            if (playbackChannel.trySend(audio).isFailure) {
                                stopOmniWithError("Voice audio fell behind. Tap the orb to retry.")
                                return
                            }
                            // Keep a single drain watcher per speaking turn (avoid cancelling/spawning 50 coroutines/sec)
                            if (settleOrDrainJob?.isActive != true) {
                                settleOrDrainJob = scope.launch {
                                    waitUntilAudioDrained()
                                    val studioHandoff = synchronized(this@RealtimeVoiceAgent) {
                                        if (sock !== webSocket) return@launch
                                        val h = pendingStudioModeHandoff
                                        if (h != null) {
                                            pendingStudioModeHandoff = null
                                            deferredPlayerLaunchJob?.cancel()
                                            deferredPlayerLaunchJob = null
                                        }
                                        h
                                    }
                                    if (studioHandoff != null) {
                                        delay(140L)
                                        synchronized(this@RealtimeVoiceAgent) {
                                            if (sock === webSocket) {
                                                stopSessionInternal(RealtimePhase.IDLE, "Switched to Chat Studio", null)
                                            }
                                        }
                                        android.os.Handler(android.os.Looper.getMainLooper()).post {
                                            onOpenStudioMode?.invoke(studioHandoff.first, studioHandoff.second)
                                        }
                                        return@launch
                                    }
                                    val playerLaunchArgs = synchronized(this@RealtimeVoiceAgent) {
                                        if (sock !== webSocket) return@launch
                                        val argsObj = pendingPlayerLaunchArgs
                                        if (argsObj != null) {
                                            pendingPlayerLaunchArgs = null
                                            deferredPlayerLaunchJob?.cancel()
                                            deferredPlayerLaunchJob = null
                                        }
                                        argsObj
                                    }
                                    if (playerLaunchArgs != null) {
                                        delay(150L)
                                        val res = runCatching {
                                            deviceTools.execute("open_music_player", playerLaunchArgs)
                                        }.getOrNull()
                                        val openedName = res?.facts?.optString("player_name")?.takeIf { it.isNotBlank() }
                                            ?: "your music player"
                                        Log.i(TAG, "Deferred player launch after speech player=$openedName query='${playerLaunchArgs.optString("query").take(40)}' status=${res?.status}")
                                        synchronized(this@RealtimeVoiceAgent) {
                                            if (sock === webSocket) {
                                                val doneMsg = if (openedName.equals("Phone Audio", ignoreCase = true)) {
                                                    "Playing in Phone Audio."
                                                } else {
                                                    "Opened $openedName. Tap Play there."
                                                }
                                                stopSessionInternal(RealtimePhase.IDLE, doneMsg, null)
                                            }
                                        }
                                        return@launch
                                    }
                                    synchronized(this@RealtimeVoiceAgent) {
                                        if (sock === webSocket && _uiState.value.phase == RealtimePhase.SPEAKING) {
                                            if (phoneAudioStatus == null) {
                                                _uiState.value = _uiState.value.copy(phase = RealtimePhase.LISTENING)
                                                requestCompleted = micTiming?.firstAcceptedMs != null && !waitingForChoice
                                                armSleep(if (requestCompleted) VoiceSessionPolicy.FOLLOW_UP_MS
                                                    else VoiceSessionPolicy.WAITING_FOR_USER_MS)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        2 -> if (_uiState.value.phase == RealtimePhase.LISTENING) {
                            requestCompleted = false
                            lastSpeechAt.set(SystemClock.elapsedRealtime())
                        }
                        3 -> {
                            val event = runCatching { JSONObject(bytes.substring(1).utf8()) }.getOrNull() ?: return
                            when (event.optString("event")) {
                                "configured" -> {
                                    if (providerConfigured) return
                                    providerConfigured = true
                                    com.tunemind.app.ProductAnalytics.track(appContext, com.tunemind.app.ProductAnalytics.Event.voice_started)
                                    providerReadyJob?.cancel()
                                    providerReadyJob = null
                                    phoneAudioViaRelay = event.optBoolean("phone_audio")
                                    micTiming?.let { timing ->
                                        if (timing.providerReadyMs == null) {
                                            timing.providerReadyMs = SystemClock.elapsedRealtime() - timing.startedAt
                                            val pauseMs = event.optInt("endpointing_ms", -1).takeIf { it >= 0 }
                                            Log.i(TAG, "Voice provider ready after ${timing.providerReadyMs}ms, pauseMs=$pauseMs")
                                        }
                                    }
                                    startLiveCapture(sock)
                                    // Send active Chat thread + live Artist Radar followed idols so Voice & Chat share one unified context
                                    runCatching {
                                        val prior = provideChatContext?.invoke().orEmpty()
                                        val followed = ArtistRadarStore.load(appContext).followedArtists.take(10)
                                        if (prior.isNotEmpty() || followed.isNotEmpty()) {
                                            val ctxMsg = JSONObject().put("type", "chat_context")
                                            if (prior.isNotEmpty()) {
                                                val arr = org.json.JSONArray()
                                                prior.takeLast(6).forEach { (role, text) ->
                                                    arr.put(JSONObject().put("role", role).put("text", text.take(280)))
                                                }
                                                ctxMsg.put("messages", arr)
                                            }
                                            if (followed.isNotEmpty()) {
                                                ctxMsg.put("followed_artists", org.json.JSONArray(followed))
                                            }
                                            sock.send(byteArrayOf(3).plus(ctxMsg.toString().encodeToByteArray()).toByteString())
                                        }
                                    }
                                }
                                "flush" -> {
                                    if (phoneAudioStatus != null) return
                                    requestCompleted = false
                                    assistantReplyGenerating = false
                                    settleOrDrainJob?.cancel()
                                    synchronized(omniPlaybackLock) {
                                        omniPlaybackEpoch.incrementAndGet()
                                        flushAudioOutputBuffer()
                                    }
                                    _uiState.value = _uiState.value.copy(phase = RealtimePhase.LISTENING)
                                    armSleep(VoiceSessionPolicy.WAITING_FOR_USER_MS)
                                }
                                "turn_begin" -> if (phoneAudioStatus == null) {
                                    assistantReplyGenerating = true
                                }
                                "reply_generation_done", "audio_segment_done" -> {
                                    assistantReplyGenerating = false
                                }
                                "deferred_device_action" -> if (phoneAudioViaRelay && phoneAudioStatus == null) {
                                    val actionName = event.optString("name")
                                    if (actionName == "open_chat_studio_mode") {
                                        val evArgs = event.optJSONObject("arguments") ?: JSONObject()
                                        val targetMode = evArgs.optString("mode", "auto").trim().lowercase().ifBlank { "auto" }
                                        val autoSing = targetMode == "lyrics" && evArgs.optBoolean("auto_start_singing", true)
                                        pendingStudioModeHandoff = targetMode to autoSing
                                        Log.i(TAG, "Queued deferred Chat Studio handoff mode=$targetMode autoSing=$autoSing")
                                        deferredPlayerLaunchJob?.cancel()
                                        deferredPlayerLaunchJob = scope.launch {
                                            delay(6_000L)
                                            val fallback = synchronized(this@RealtimeVoiceAgent) {
                                                if (sock !== webSocket) return@launch
                                                val h = pendingStudioModeHandoff
                                                pendingStudioModeHandoff = null
                                                h
                                            }
                                            if (fallback != null) {
                                                synchronized(this@RealtimeVoiceAgent) {
                                                    if (sock === webSocket) {
                                                        stopSessionInternal(RealtimePhase.IDLE, "Switched to Chat Studio", null)
                                                    }
                                                }
                                                android.os.Handler(android.os.Looper.getMainLooper()).post {
                                                    onOpenStudioMode?.invoke(fallback.first, fallback.second)
                                                }
                                            }
                                        }
                                    } else if (actionName == "open_music_player" || actionName == "open_spotify") {
                                        val evArgs = event.optJSONObject("arguments") ?: JSONObject()
                                        val q = evArgs.optString("query").trim().take(180)
                                        val p = evArgs.optString("player").trim().take(80)
                                            .ifBlank { if (actionName == "open_spotify") "Spotify" else "" }
                                        val launchPayload = JSONObject().put("query", q)
                                        if (p.isNotBlank()) launchPayload.put("player", p)
                                        pendingPlayerLaunchArgs = launchPayload
                                        Log.i(TAG, "Queued deferred player launch after speech player='${p.ifBlank { "default" }}' query='${q.take(40)}'")
                                        deferredPlayerLaunchJob?.cancel()
                                        deferredPlayerLaunchJob = scope.launch {
                                            // Safety fallback only if PyAI produces zero audio within 6s
                                            delay(6_000L)
                                            val fallbackArgs = synchronized(this@RealtimeVoiceAgent) {
                                                if (sock !== webSocket) return@launch
                                                val cur = pendingPlayerLaunchArgs
                                                pendingPlayerLaunchArgs = null
                                                cur
                                            }
                                            if (fallbackArgs != null) {
                                                val res = runCatching {
                                                    deviceTools.execute("open_music_player", fallbackArgs)
                                                }.getOrNull()
                                                val openedName = res?.facts?.optString("player_name")?.takeIf { it.isNotBlank() }
                                                    ?: "your music player"
                                                Log.i(TAG, "Deferred player fallback launch player=$openedName status=${res?.status}")
                                                synchronized(this@RealtimeVoiceAgent) {
                                                    if (sock === webSocket) {
                                                        val doneMsg = if (openedName.equals("Phone Audio", ignoreCase = true)) {
                                                            "Playing in Phone Audio."
                                                        } else {
                                                            "Opened $openedName. Tap Play there."
                                                        }
                                                        stopSessionInternal(RealtimePhase.IDLE, doneMsg, null)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                                "waiting_for_song_choice" -> {
                                    waitingForChoice = true
                                    requestCompleted = false
                                    if (_uiState.value.phase == RealtimePhase.LISTENING) {
                                        armSleep(VoiceSessionPolicy.WAITING_FOR_USER_MS)
                                    }
                                }
                                "tool_progress" -> {
                                    val toolKey = event.optString("tool").trim()
                                    val label = event.optString("label").trim()
                                    val state = event.optString("state").trim().lowercase()
                                    if (toolKey.isNotBlank() && label.isNotBlank()) {
                                        val isDone = state == "done"
                                        val current = _uiState.value.toolSteps.toMutableList()
                                        if (toolKey == "thinking") {
                                            if (isDone) {
                                                current.removeAll { it.tool == "thinking" }
                                            } else if (current.none { it.tool != "thinking" }) {
                                                val idx = current.indexOfFirst { it.tool == "thinking" }
                                                val step = VoiceToolStep(tool = toolKey, label = label, isDone = false)
                                                if (idx >= 0) current[idx] = step else current.add(step)
                                            }
                                        } else {
                                            current.removeAll { it.tool == "thinking" }
                                            val idx = current.indexOfFirst { it.tool == toolKey }
                                            val updatedStep = VoiceToolStep(tool = toolKey, label = label, isDone = isDone)
                                            if (idx >= 0) current[idx] = updatedStep else current.add(updatedStep)
                                        }
                                        val activeLabel = current.lastOrNull { !it.isDone }?.label ?: ""
                                        _uiState.value = _uiState.value.copy(
                                            activeToolName = if (activeLabel.isBlank()) "" else toolKey,
                                            activeToolStatus = activeLabel,
                                            toolSteps = current.takeLast(4)
                                        )
                                    }
                                }
                                "voice_turn_cards" -> {
                                    val arr = event.optJSONArray("tracks")
                                    val parsed = mutableListOf<com.tunemind.app.domain.execution.PlaylistTrackInput>()
                                    if (arr != null) {
                                        for (i in 0 until minOf(arr.length(), 8)) {
                                            val obj = arr.optJSONObject(i) ?: continue
                                            val t = obj.optString("title").trim()
                                            if (t.isNotBlank()) {
                                                parsed.add(
                                                    com.tunemind.app.domain.execution.PlaylistTrackInput(
                                                        title = t,
                                                        artist = obj.optString("artist").trim()
                                                    )
                                                )
                                            }
                                        }
                                    }
                                    pendingTurnTracks = parsed
                                    pendingTurnPlaylistName = event.optString("playlist_name").trim().takeIf { it.isNotBlank() }
                                    val toolsArr = event.optJSONArray("tools")
                                    val toolList = mutableListOf<String>()
                                    if (toolsArr != null) {
                                        for (i in 0 until minOf(toolsArr.length(), 5)) {
                                            val s = toolsArr.optString(i).trim()
                                            if (s.isNotBlank()) toolList.add(s)
                                        }
                                    }
                                    pendingTurnTools = toolList
                                    pendingTurnNewsWireCards = buildList {
                                        val wArr = event.optJSONArray("news_wire_cards")
                                        if (wArr != null) {
                                            for (i in 0 until minOf(wArr.length(), 4)) {
                                                val o = wArr.optJSONObject(i) ?: continue
                                                val hl = o.optString("headline", "").trim()
                                                if (hl.isBlank()) continue
                                                add(
                                                    ChatNewsWireCard(
                                                        id = o.optString("id", "v_wire_$i"),
                                                        category = o.optString("category", "INDUSTRY").ifBlank { "INDUSTRY" },
                                                        publishedDate = o.optString("published_date", "Recent").ifBlank { "Recent" },
                                                        headline = hl,
                                                        takeaway = o.optString("takeaway", "").trim(),
                                                        fullBrief = o.optString("full_brief", "").takeIf { it.isNotBlank() && it != "null" },
                                                        sourceName = o.optString("source_name", "Music Wire").ifBlank { "Music Wire" },
                                                        sourceUrl = o.optString("source_url", "").takeIf { it.isNotBlank() && it != "null" },
                                                        sourceCount = o.optInt("source_count", 1).coerceAtLeast(1)
                                                    )
                                                )
                                            }
                                        }
                                    }
                                    pendingTurnIdolPulseCards = buildList {
                                        val iArr = event.optJSONArray("idol_pulse_cards")
                                        if (iArr != null) {
                                            for (i in 0 until minOf(iArr.length(), 5)) {
                                                val o = iArr.optJSONObject(i) ?: continue
                                                val art = o.optString("artist", "").trim()
                                                if (art.isBlank()) continue
                                                add(
                                                    ChatIdolPulseCard(
                                                        artist = art,
                                                        artistImageUrl = o.optString("artist_image_url", "").takeIf { it.isNotBlank() && it != "null" },
                                                        statusBadge = o.optString("status_badge", "TRENDING").ifBlank { "TRENDING" },
                                                        headline = o.optString("headline", "").trim(),
                                                        headlineDate = o.optString("headline_date", "").takeIf { it.isNotBlank() && it != "null" },
                                                        latestDropTitle = o.optString("latest_drop_title", "").takeIf { it.isNotBlank() && it != "null" },
                                                        latestDropDate = o.optString("latest_drop_date", "").takeIf { it.isNotBlank() && it != "null" },
                                                        latestDropCoverUrl = o.optString("latest_drop_cover_url", "").takeIf { it.isNotBlank() && it != "null" },
                                                        latestDropLink = o.optString("latest_drop_link", "").takeIf { it.isNotBlank() && it != "null" },
                                                        latestDropPreviewUrl = o.optString("latest_drop_preview_url", "").takeIf { it.isNotBlank() && it != "null" },
                                                        sourceName = o.optString("source_name", "").takeIf { it.isNotBlank() && it != "null" },
                                                        sourceUrl = o.optString("source_url", "").takeIf { it.isNotBlank() && it != "null" }
                                                    )
                                                )
                                            }
                                        }
                                    }
                                }
                                "assistant_transcript" -> {
                                    val spoken = event.optString("text").trim().take(1200)
                                    if (spoken.isNotBlank()) {
                                        val tracks = pendingTurnTracks
                                        val plName = pendingTurnPlaylistName
                                        val tools = pendingTurnTools
                                        val wireCards = pendingTurnNewsWireCards
                                        val idolCards = pendingTurnIdolPulseCards
                                        pendingTurnTracks = emptyList()
                                        pendingTurnPlaylistName = null
                                        pendingTurnTools = emptyList()
                                        pendingTurnNewsWireCards = emptyList()
                                        pendingTurnIdolPulseCards = emptyList()
                                        scope.launch(Dispatchers.IO) {
                                            runCatching {
                                                onChatTurnRecorded?.invoke(false, spoken, tracks, plName, tools, wireCards, idolCards)
                                            }
                                        }
                                    }
                                }
                                "caller_transcript" -> {
                                    if (phoneAudioStatus != null) return
                                    val text = event.optString("text").take(4_000)
                                    if (text.isNotBlank()) {
                                        lastSpeechAt.set(SystemClock.elapsedRealtime())
                                    }
                                    if (text.isNotBlank() && event.optBoolean("final")) {
                                        requestCompleted = false
                                        sleepJob?.cancel()
                                        waitingForChoice = false
                                        if (VoiceSessionPolicy.isDismissal(text)) {
                                            stopSession()
                                            return
                                        }
                                        micTiming?.let { timing ->
                                            if (timing.firstAcceptedMs == null) {
                                                timing.firstAcceptedMs = SystemClock.elapsedRealtime() - timing.startedAt
                                                Log.i(TAG, "First speech accepted after ${timing.firstAcceptedMs}ms")
                                            }
                                        }
                                        pendingTurnTracks = emptyList()
                                        pendingTurnPlaylistName = null
                                        pendingTurnTools = emptyList()
                                        pendingTurnNewsWireCards = emptyList()
                                        pendingTurnIdolPulseCards = emptyList()
                                        scope.launch(Dispatchers.IO) {
                                            runCatching {
                                                onChatTurnRecorded?.invoke(true, text.trim(), emptyList(), null, emptyList(), emptyList(), emptyList())
                                            }
                                        }
                                        _uiState.value = _uiState.value.copy(
                                            liveTranscript = "",
                                            toolSteps = emptyList(),
                                            activeToolStatus = "",
                                            phase = RealtimePhase.THINKING_CALLING_TOOLS
                                        )
                                        // Guard against PyAI dropping a quiet turn: never leave UI stuck on "Preparing a reply".
                                        thinkingTimeoutJob?.cancel()
                                        thinkingTimeoutJob = scope.launch {
                                            delay(8_000L)
                                            synchronized(this@RealtimeVoiceAgent) {
                                                if (sock === webSocket &&
                                                    _uiState.value.phase == RealtimePhase.THINKING_CALLING_TOOLS &&
                                                    devicePlaybackJob?.isActive != true &&
                                                    phoneAudioStatus == null
                                                ) {
                                                    _uiState.value = _uiState.value.copy(phase = RealtimePhase.LISTENING)
                                                    armSleep(VoiceSessionPolicy.WAITING_FOR_USER_MS)
                                                }
                                            }
                                        }
                                    }
                                }
                                "phone_audio_request" -> if (phoneAudioViaRelay && phoneAudioStatus == null) {
                                    val id = event.optString("call_id")
                                    if (id.isBlank() || id.length > 160) return
                                    val query = event.optString("query").trim().take(180)
                                    val title = event.optString("title").trim().take(180)
                                    val artist = event.optString("artist").trim().take(120)
                                    val isSearch = event.optBoolean("search")
                                    Log.i(TAG, "Phone Audio request search=$isSearch query='${query.take(40)}' title='${title.take(40)}' artist='${artist.take(30)}'")
                                    _uiState.value = _uiState.value.copy(activeToolStatus = "Checking Phone Audio…")
                                    if (isSearch) searchPhoneAudio(sock, id, query, title, artist)
                                    else playPhoneAudio(sock, id, query, title, artist, event.optLong("deadline_ms", 5500L))
                                }
                                "device_tool_request" -> if (phoneAudioViaRelay && phoneAudioStatus == null) {
                                    runDeviceTool(sock, event)
                                }
                                "turn" -> if (phoneAudioStatus == null) {
                                    if (event.optString("role") == "assistant" && _uiState.value.phase != RealtimePhase.SPEAKING) {
                                        sleepJob?.cancel()
                                        _uiState.value = _uiState.value.copy(phase = RealtimePhase.THINKING_CALLING_TOOLS)
                                    } else if (event.optString("role") == "user") {
                                        requestCompleted = false
                                        lastSpeechAt.set(SystemClock.elapsedRealtime())
                                    }
                                }
                            }
                        }
                    }
                }
            }

            override fun onClosing(sock: WebSocket, code: Int, reason: String) {
                synchronized(this@RealtimeVoiceAgent) {
                    if (sock !== webSocket) return
                    if (phoneAudioStatus != null) {
                        sock.close(1000, null)
                        return
                    }
                    Log.i(TAG, "Voice socket closing code=$code reason=$reason configured=$providerConfigured")
                    if (code != 1000) {
                        if (requestCompleted) stopSession()
                        else handleConnectionFailure(sock, owner, closeReason = reason)
                    } else {
                        val status = when (reason) {
                            "session_limit" -> "Voice session ended. Tap the orb to continue."
                            "idle_timeout" -> "Tap the orb to talk with TuneMind."
                            else -> "Voice session ended. Tap the orb to talk again."
                        }
                        stopSessionInternal(RealtimePhase.IDLE, status, null)
                    }
                }
            }

            override fun onFailure(sock: WebSocket, t: Throwable, response: Response?) {
                synchronized(this@RealtimeVoiceAgent) {
                    if (sock !== webSocket || phoneAudioStatus != null) return
                    Log.i(TAG, "Voice socket failed http=${response?.code} type=${t.javaClass.simpleName} configured=$providerConfigured")
                    if (requestCompleted) {
                        stopSession()
                        return
                    }
                    handleConnectionFailure(sock, owner, httpStatus = response?.code,
                        busy = response?.header("X-TuneMind-Voice-Status") == "busy")
                }
            }
        })
        val openingSocket = webSocket
        providerReadyJob?.cancel()
        providerReadyJob = scope.launch {
            delay(PROVIDER_READY_TIMEOUT_MS)
            synchronized(this@RealtimeVoiceAgent) {
                if (openingSocket != null && openingSocket === webSocket && !providerConfigured) {
                    handleConnectionFailure(openingSocket, owner, closeReason = "setup_timeout")
                }
            }
        }
    }

    private fun handleConnectionFailure(
        sock: WebSocket, owner: String, httpStatus: Int? = null, closeReason: String? = null, busy: Boolean = false
    ) {
        if (VoiceSessionPolicy.canRetryStartup(providerConfigured, startupRetries, httpStatus, closeReason, busy)) {
            startupRetries++
            webSocket = null
            sock.cancel()
            providerReadyJob?.cancel()
            providerReadyJob = null
            _uiState.value = _uiState.value.copy(phase = RealtimePhase.RECONNECTING)
            connectToRelay(owner)
            return
        }
        val message = when {
            httpStatus == 401 -> "Sign in again to continue Voice."
            httpStatus == 402 -> "Voice is unavailable for this account right now."
            httpStatus == 403 -> "TuneMind Voice isn’t available for this account."
            httpStatus == 404 -> "TuneMind Voice isn’t enabled on the server."
            busy -> "TuneMind Voice is busy. Tap the orb to try again."
            httpStatus == 429 -> "Voice is temporarily limited. Try again later."
            closeReason == "setup_timeout" -> "PyAI took too long to connect. Tap the orb to try again."
            closeReason == "provider_error" || closeReason == "provider_closed" ->
                "The connection to PyAI ended. Tap the orb to start a new session."
            closeReason == "unsupported_audio" -> "PyAI returned an unsupported audio format."
            httpStatus != null && httpStatus >= 500 -> "TuneMind’s server is unavailable. Tap the orb to try again."
            else -> "Voice lost its connection. Tap the orb to start a new session."
        }
        stopOmniWithError(message)
    }

    private fun armSleep(waitMs: Long) {
        sleepJob?.cancel()
        val generation = sessionGeneration
        val readyAt = SystemClock.elapsedRealtime()
        val expectedPhase = _uiState.value.phase
        sleepJob = scope.launch {
            while (isActive) {
                val remaining = VoiceSessionPolicy.sleepAt(readyAt, lastSpeechAt.get(), waitMs) - SystemClock.elapsedRealtime()
                if (remaining > 0) delay(remaining)
                synchronized(this@RealtimeVoiceAgent) {
                    if (generation != sessionGeneration || _uiState.value.phase != expectedPhase) return@launch
                    if (SystemClock.elapsedRealtime() >= VoiceSessionPolicy.sleepAt(readyAt, lastSpeechAt.get(), waitMs)) {
                        stopSessionInternal(RealtimePhase.IDLE, "Tap the orb to talk with TuneMind", null)
                        return@launch
                    }
                }
            }
        }
    }

    private fun stopOmniWithError(message: String) {
        com.tunemind.app.ProductAnalytics.track(appContext, com.tunemind.app.ProductAnalytics.Event.voice_failed)
        stopSessionInternal(RealtimePhase.ERROR, message, message)
    }

    private fun runDeviceTool(sock: WebSocket, event: JSONObject) {
        val id = event.optString("call_id")
        if (id.isBlank() || id.length > 160 || devicePlaybackJob?.isActive == true) return
        val account = TuneMindAuthSessionManager.getInstance(appContext).sessionFlow
        val owner = account.value.userId
        if (owner.isBlank()) return
        val name = event.optString("name")
        val args = event.optJSONObject("arguments") ?: JSONObject()
        devicePlaybackJob = scope.launch {
            // Strict speech-then-execute order for Spotify: wait for PyAI's official reply_generation_done
            // AND full AudioTrack hardware drain before opening Spotify so speech never collides or cuts off.
            if (name == "open_music_player" || name == "open_spotify") {
                val startWait = SystemClock.elapsedRealtime()
                while (!assistantReplyGenerating &&
                    _uiState.value.phase == RealtimePhase.THINKING_CALLING_TOOLS &&
                    SystemClock.elapsedRealtime() - startWait < 900L
                ) {
                    delay(40L)
                }
                if (assistantReplyGenerating || _uiState.value.phase == RealtimePhase.SPEAKING) {
                    val genDeadline = SystemClock.elapsedRealtime() + 5_500L
                    while (assistantReplyGenerating && isConnectingOrActive.get() &&
                        SystemClock.elapsedRealtime() < genDeadline
                    ) {
                        delay(40L)
                    }
                    waitUntilAudioDrained(maxWaitMs = 3_500L)
                }
                synchronized(this@RealtimeVoiceAgent) {
                    if (sock === webSocket) {
                        phoneAudioStatus = "Opening your music player…"
                        stopMicrophoneStream()
                        settleOrDrainJob?.cancel()
                        stopAudioOutputTrack()
                    }
                }
            }
            if (name == "control_queue") {
                synchronized(this@RealtimeVoiceAgent) {
                    if (sock === webSocket) {
                        settleOrDrainJob?.cancel()
                        stopAudioOutputTrack()
                    }
                }
            }
            val result = try {
                kotlinx.coroutines.withTimeoutOrNull(9_000L) { deviceTools.execute(name, args) }
                    ?: TuneMindDeviceVoiceTools.Result("unavailable")
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                TuneMindDeviceVoiceTools.Result("unavailable")
            }
            Log.i(TAG, "Device tool name=$name status=${result.status}")
            synchronized(this@RealtimeVoiceAgent) {
                if (sock !== webSocket || account.value.userId != owner) return@synchronized
                devicePlaybackJob = null
                val reply = JSONObject().put("type", "device_tool_result").put("call_id", id)
                    .put("status", result.status).put("facts", result.facts)
                sock.send(byteArrayOf(3).plus(reply.toString().encodeToByteArray()).toByteString())
                if ((name == "open_music_player" || name == "open_spotify") && result.status == "applied") {
                    val openedName = result.facts.optString("player_name").takeIf { it.isNotBlank() }
                        ?: "your music player"
                    val doneMsg = if (openedName.equals("Phone Audio", ignoreCase = true)) {
                        "Playing in Phone Audio."
                    } else {
                        "Opened $openedName. Tap Play there."
                    }
                    stopSessionInternal(RealtimePhase.IDLE, doneMsg, null)
                } else if (name == "control_queue" && result.status == "applied") {
                    val title = result.facts.optString("title")
                    phoneAudioStatus = if (title.isNotBlank()) "Playing $title" else "Playing"
                    stopMicrophoneStream()
                    _uiState.value = _uiState.value.copy(
                        phase = RealtimePhase.MUSIC_FOLLOW_UP,
                        liveTranscript = phoneAudioStatus.orEmpty(),
                        activeToolStatus = ""
                    )
                    armSleep(VoiceSessionPolicy.FOLLOW_UP_MS)
                }
            }
        }
    }

    private fun searchPhoneAudio(sock: WebSocket, callId: String, query: String, title: String, artist: String) {
        if (devicePlaybackJob?.isActive == true) {
            sendPhoneAudioResult(sock, callId, "start_failed")
            return
        }
        devicePlaybackJob = scope.launch {
            val allowed = PermissionUtils.hasAudioStoragePermission(appContext)
            val result = if (allowed) TuneMindInAppPlayer.browseOrSearchPhoneAudio(
                appContext, query, title, artist, limit = 35, fallbackCatalogSample = true
            ) else TuneMindInAppPlayer.PhoneAudioLibraryQueryResult(0, emptyList())
            synchronized(this@RealtimeVoiceAgent) {
                if (sock !== webSocket) return@synchronized
                devicePlaybackJob = null
                val status = when {
                    !allowed -> "permission_required"
                    result.matches.isNotEmpty() -> "matches"
                    result.totalSongs == 0 -> "empty_library"
                    else -> "no_match"
                }
                Log.i(TAG, "Phone Audio search status=$status total=${result.totalSongs} matches=${result.matches.size}")
                _uiState.value = _uiState.value.copy(activeToolStatus = "")
                sendPhoneAudioResult(sock, callId, status, matches = result.matches, totalSongs = result.totalSongs)
            }
        }
    }

    private fun sendPhoneAudioResult(
        sock: WebSocket,
        callId: String,
        status: String,
        playing: com.tunemind.app.provider.LocalAudioMatch? = null,
        matches: List<TuneMindInAppPlayer.PhoneAudioCandidate> = emptyList(),
        totalSongs: Int? = null
    ) {
        val result = JSONObject().put("type", "phone_audio_result").put("call_id", callId).put("status", status)
        if (totalSongs != null) result.put("total_songs", totalSongs)
        if (playing != null) result.put("title", playing.title.take(180)).put("artist", playing.artist.take(120))
        if (matches.isNotEmpty()) {
            val choices = org.json.JSONArray()
            matches.forEach { candidate ->
                val entry = JSONObject()
                    .put("title", candidate.track.title.take(180))
                    .put("artist", candidate.track.artist.take(120))
                    .put("match", candidate.quality.name.lowercase())
                if (candidate.track.album.isNotBlank()) entry.put("album", candidate.track.album.take(120))
                choices.put(entry)
            }
            result.put("matches", choices)
        }
        sock.send(byteArrayOf(3).plus(result.toString().encodeToByteArray()).toByteString())
    }

    private fun playPhoneAudio(
        sock: WebSocket,
        callId: String,
        query: String,
        title: String,
        artist: String,
        startWindowMs: Long = 5500L
    ) {
        if (devicePlaybackJob?.isActive == true) {
            sendPhoneAudioResult(sock, callId, "start_failed")
            return
        }
        val pickAny = query.isBlank() && title.isBlank() && artist.isBlank()
        val expiresAt = SystemClock.elapsedRealtime() + startWindowMs.coerceIn(0L, 6000L)
        devicePlaybackJob = scope.launch {
            val canReadAudio = PermissionUtils.hasAudioStoragePermission(appContext)
            val libraryResult = if (canReadAudio && !pickAny) {
                TuneMindInAppPlayer.browseOrSearchPhoneAudio(appContext, query, title, artist, limit = 20)
            } else TuneMindInAppPlayer.PhoneAudioLibraryQueryResult(0, emptyList())
            val candidates = libraryResult.matches
            val strongest = candidates.firstOrNull()?.quality
            val confident = candidates.filter { it.quality == strongest &&
                it.quality != com.tunemind.app.provider.PhoneAudioMetadataMatch.Quality.SUGGESTION }
            val distinctConfident = confident.distinctBy {
                "${it.track.title.trim().lowercase()}::${it.track.artist.trim().lowercase()}"
            }
            val distinctCandidates = candidates.distinctBy {
                "${it.track.title.trim().lowercase()}::${it.track.artist.trim().lowercase()}"
            }
            val local = if (!canReadAudio) null else if (pickAny) {
                TuneMindInAppPlayer.queryLocalAudioLibrary(appContext, limit = 200).randomOrNull()
            } else if (title.isBlank()) {
                // Artist or category/keyword query (e.g. "SDA", "gospel", or artist name) — pick a matching song!
                distinctConfident.randomOrNull()?.track ?: distinctCandidates.firstOrNull()?.track
            } else {
                // If there is a unique confident match OR a single candidate on the phone, play it directly!
                distinctConfident.singleOrNull()?.track ?: distinctCandidates.singleOrNull()?.track
            }
            withContext(Dispatchers.Main.immediate) {
                synchronized(this@RealtimeVoiceAgent) {
                    if (sock !== webSocket) return@withContext
                    devicePlaybackJob = null
                    var outcome = "start_failed"
                    val status = when {
                        SystemClock.elapsedRealtime() >= expiresAt ->
                            "Phone Audio took too long to respond. Try again."
                        !canReadAudio -> {
                            outcome = "permission_required"
                            "Allow Local Audio Library in Settings, then try again."
                        }
                        local == null && pickAny -> {
                            outcome = "empty_library"
                            "No playable songs found in Phone Audio."
                        }
                        local == null && candidates.isNotEmpty() -> {
                            outcome = "ambiguous"
                            "Check the matching songs before playing."
                        }
                        local == null -> {
                            outcome = "no_match"
                            "No unique Phone Audio match. Try the title and artist."
                        }
                        else -> {
                            abandonVoiceAudioFocus()
                            val started = TuneMindInAppPlayer.playLocalUri(
                                appContext, local.contentUri, local.title, local.artist, local.album, local.durationMs
                            )
                            if (started && TuneMindInAppPlayer.isPlaying()) {
                                outcome = "playing"
                                val playing = appContext.getString(R.string.voice_phone_audio_started, local.title)
                                phoneAudioStatus = playing
                                stopMicrophoneStream()
                                settleOrDrainJob?.cancel()
                                stopAudioOutputTrack()
                                _uiState.value = _uiState.value.copy(
                                    phase = RealtimePhase.MUSIC_FOLLOW_UP,
                                    liveTranscript = playing,
                                    activeToolStatus = ""
                                )
                                armSleep(VoiceSessionPolicy.FOLLOW_UP_MS)
                                playing
                            } else {
                                requestVoiceAudioFocus()
                                "Couldn’t start that Phone Audio file. Try another song."
                            }
                        }
                    }
                    Log.i(TAG, "Phone Audio playback outcome=$outcome candidates=${candidates.size} matched=${local != null}")
                    _uiState.value = _uiState.value.copy(liveTranscript = status, activeToolStatus = "")
                    sendPhoneAudioResult(
                        sock, callId, outcome,
                        playing = local.takeIf { outcome == "playing" },
                        matches = candidates.takeIf { outcome == "ambiguous" }.orEmpty()
                    )
                }
            }
        }
    }

    // ─── Step 4: Bidirectional Hardware-AEC AudioRecord & AudioTrack ─────────

    private fun startLiveCapture(sock: WebSocket) {
        scope.launch {
            synchronized(this@RealtimeVoiceAgent) {
                if (sock !== webSocket || !providerConfigured) return@launch
                if (micFrames == null) {
                    micFrames = Channel(MIC_QUEUE_FRAMES, onBufferOverflow = BufferOverflow.DROP_OLDEST)
                    requestVoiceAudioFocus()
                    startAudioInputCapture()
                }
                if (sock === webSocket) startMicrophoneStream(sock)
            }
        }
    }

    private fun startMicrophoneStream(sock: WebSocket) {
        val frames = micFrames ?: return
        val timing = micTiming ?: return
        if (micSendJob?.isActive == true) return
        micSendJob = scope.launch {
            // The blocking hardware reads already pace this PCM stream.
            for (frame in frames) {
                synchronized(this@RealtimeVoiceAgent) {
                    if (sock !== webSocket || frames !== micFrames) return@launch
                    if (sock.queueSize() > 128 * 1024L || !sock.send(frame.bytes)) {
                        stopOmniWithError("Voice connection slowed down. Tap the orb to reconnect.")
                        return@launch
                    }
                    val sentAt = SystemClock.elapsedRealtime()
                    timing.sentFrames++
                    timing.maxQueueAgeMs = maxOf(timing.maxQueueAgeMs, sentAt - frame.capturedAt)
                    if (timing.firstSendMs == null) {
                        timing.firstSendMs = sentAt - timing.startedAt
                        Log.i(TAG, "First mic frame sent after ${timing.firstSendMs}ms, queuedMs=${sentAt - frame.capturedAt}")
                    }
                    if (!_uiState.value.isStreamReady) {
                        val opening = _uiState.value.phase == RealtimePhase.CONNECTING ||
                            _uiState.value.phase == RealtimePhase.RECONNECTING
                        _uiState.value = if (opening) _uiState.value.copy(
                            phase = RealtimePhase.LISTENING, isStreamReady = true,
                            liveTranscript = "", activeToolStatus = ""
                        ) else _uiState.value.copy(isStreamReady = true)
                        if (opening) {
                            pulseReadyHaptic()
                            armSleep(VoiceSessionPolicy.WAITING_FOR_USER_MS)
                        }
                    }
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun startAudioInputCapture(
        preferredSource: Int = MediaRecorder.AudioSource.VOICE_RECOGNITION,
        allowFallback: Boolean = true
    ) {
        stopAudioInputCapture()
        val inputFrames = micFrames ?: return
        val minBuf = AudioRecord.getMinBufferSize(
            INPUT_SAMPLE_RATE_HZ,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(MIC_FRAME_BYTES * 8)

        val candidateSources = if (preferredSource == MediaRecorder.AudioSource.VOICE_RECOGNITION) {
            listOf(
                MediaRecorder.AudioSource.VOICE_RECOGNITION to "VOICE_RECOGNITION",
                MediaRecorder.AudioSource.MIC to "MIC",
                MediaRecorder.AudioSource.VOICE_COMMUNICATION to "VOICE_COMMUNICATION"
            )
        } else {
            listOf(
                preferredSource to "FALLBACK_$preferredSource",
                MediaRecorder.AudioSource.MIC to "MIC"
            )
        }

        var rec: AudioRecord? = null
        var chosenLabel = "UNKNOWN"
        for ((src, label) in candidateSources) {
            val attempt = runCatching {
                AudioRecord(
                    src,
                    INPUT_SAMPLE_RATE_HZ,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    minBuf
                )
            }.getOrNull()
            if (attempt != null && attempt.state == AudioRecord.STATE_INITIALIZED) {
                rec = attempt
                chosenLabel = label
                break
            } else {
                runCatching { attempt?.release() }
            }
        }

        if (rec == null) {
            Log.e(TAG, "AudioRecord failed to initialize on all audio sources at ${INPUT_SAMPLE_RATE_HZ}Hz")
            stopSessionInternal(
                finalPhase = RealtimePhase.ERROR,
                transcript = "Microphone is busy or unavailable — tap the orb to retry.",
                error = "Microphone unavailable"
            )
            return
        }

        val sessionId = rec.audioSessionId
        if (AcousticEchoCanceler.isAvailable()) {
            echoCanceler = runCatching { AcousticEchoCanceler.create(sessionId)?.apply { enabled = true } }.getOrNull()
        }
        // Official Android CDD STT capture path: VOICE_RECOGNITION @ 16 kHz Mono PCM16 + AEC only
        // (flat frequency response, zero VoIP phase distortion, zero hard clipping).

        val startedOk = runCatching {
            rec.startRecording()
            rec.recordingState == AudioRecord.RECORDSTATE_RECORDING
        }.getOrDefault(false)
        if (!startedOk) {
            Log.e(TAG, "AudioRecord.startRecording() failed on $chosenLabel")
            runCatching { rec.release() }
            stopSessionInternal(
                finalPhase = RealtimePhase.ERROR,
                transcript = "Microphone couldn't start — tap the orb to retry.",
                error = "AudioRecord start failed"
            )
            return
        }
        audioRecord = rec
        isCapturingAudio = true
        _uiState.value = _uiState.value.copy(isMicCapturing = true)
        micTiming?.let { timing ->
            if (timing.microphoneReadyMs == null) timing.microphoneReadyMs = SystemClock.elapsedRealtime() - timing.startedAt
        }
        val micRoute = runCatching { rec.routedDevice?.type }.getOrNull()
        Log.i(TAG, "Mic capture started (source=$chosenLabel, route=$micRoute, rate=${INPUT_SAMPLE_RATE_HZ}Hz, frameMs=$MIC_FRAME_MS, aec=${echoCanceler?.enabled == true}, ns=${noiseSuppressor?.enabled == true})")

        recordJob = scope.launch {
            val frame = ByteArray(MIC_FRAME_BYTES)
            var filled = 0
            var zeroFrameStreak = 0
            var everHeardNonZero = false
            var updateMeter = true
            while (isActive && isCapturingAudio && audioRecord === rec) {
                val readBytes = runCatching {
                    rec.read(frame, filled, frame.size - filled, AudioRecord.READ_BLOCKING)
                }.getOrElse { -1 }
                if (audioRecord !== rec) break
                if (readBytes < 0) {
                    Log.w(TAG, "AudioRecord.read returned $readBytes — stopping mic loop cleanly")
                    break
                }
                if (readBytes > 0) {
                    filled += readBytes
                    if (filled < frame.size) continue
                    filled = 0
                    val capturedAt = SystemClock.elapsedRealtime()
                    val rms = computeNormalizedEnergy(frame, frame.size)
                    if (updateMeter) {
                        _uiState.update { state -> if (audioRecord === rec) state.copy(micEnergy = rms) else state }
                    }
                    updateMeter = !updateMeter

                    if (rms > 0.08f && _uiState.value.phase == RealtimePhase.LISTENING) {
                        lastSpeechAt.set(capturedAt)
                    }
                    if (rms > 0f) {
                        everHeardNonZero = true
                        zeroFrameStreak = 0
                    } else if (!everHeardNonZero) {
                        zeroFrameStreak++
                        if (allowFallback && zeroFrameStreak * MIC_FRAME_MS >= ZERO_MIC_FALLBACK_MS) {
                            Log.w(TAG, "Mic returned only zero samples at startup on $chosenLabel. Switching to AudioSource.MIC.")
                            synchronized(this@RealtimeVoiceAgent) {
                                if (isActive && audioRecord === rec && inputFrames === micFrames) {
                                    startAudioInputCapture(
                                        preferredSource = MediaRecorder.AudioSource.MIC,
                                        allowFallback = false
                                    )
                                }
                            }
                            return@launch
                        }
                    }

                    val tagged = ByteArray(frame.size + 1)
                    tagged[0] = 1
                    frame.copyInto(tagged, destinationOffset = 1)
                    if (inputFrames.trySend(MicFrame(tagged.toByteString(), capturedAt)).isFailure) {
                        synchronized(this@RealtimeVoiceAgent) {
                            if (audioRecord === rec && inputFrames === micFrames) {
                                stopOmniWithError("Voice couldn’t keep up with the microphone. Tap the orb to reconnect.")
                            }
                        }
                        return@launch
                    }
                }
            }
            synchronized(this@RealtimeVoiceAgent) {
                if (audioRecord === rec && isActive) {
                    stopSessionInternal(RealtimePhase.ERROR, "Microphone disconnected. Tap the orb to reconnect.", "Microphone disconnected")
                }
            }
        }
    }

    private fun stopMicrophoneStream() {
        stopAudioInputCapture()
        micSendJob?.cancel()
        micSendJob = null
        micFrames?.cancel()
        micFrames = null
    }

    private fun stopAudioInputCapture() {
        isCapturingAudio = false
        _uiState.value = _uiState.value.copy(isMicCapturing = false, isStreamReady = false, micEnergy = 0f)
        recordJob?.cancel()
        recordJob = null
        val oldAec = echoCanceler
        val oldNs = noiseSuppressor
        val oldRec = audioRecord
        echoCanceler = null
        noiseSuppressor = null
        audioRecord = null
        val releaseBlock = {
            runCatching { oldAec?.release() }
            runCatching { oldNs?.release() }
            runCatching { oldRec?.stop() }
            runCatching { oldRec?.release() }
            Unit
        }
        if (Looper.myLooper() == Looper.getMainLooper()) {
            scope.launch(Dispatchers.IO) { releaseBlock() }
        } else {
            releaseBlock()
        }
    }

    private fun applySoftFadeInPcm16(pcm: ByteArray, alignedLen: Int) {
        val sampleCount = minOf(OUTPUT_FADE_IN_SAMPLES, alignedLen / 2)
        if (sampleCount <= 1) return
        for (i in 0 until sampleCount) {
            val idx = i * 2
            val lo = pcm[idx].toInt() and 0xFF
            val hi = pcm[idx + 1].toInt()
            val sample = (hi shl 8) or lo
            val scaled = ((sample * i) / sampleCount).coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            pcm[idx] = (scaled and 0xFF).toByte()
            pcm[idx + 1] = ((scaled ushr 8) and 0xFF).toByte()
        }
    }

    private fun startAudioOutputTrack() {
        stopAudioOutputTrack()
        val sysMinBuf = AudioTrack.getMinBufferSize(
            OUTPUT_SAMPLE_RATE_HZ,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4_096)
        // 600 ms hardware buffer absorbs mobile/Wi-Fi jitter and avoids AudioFlinger underrun cracks
        val bufferBytes = maxOf(sysMinBuf * 3, OUTPUT_BUFFER_BYTES_MIN).let { it and 1.inv() }

        val builder = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(OUTPUT_SAMPLE_RATE_HZ)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(bufferBytes)
            .setTransferMode(AudioTrack.MODE_STREAM)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            builder.setPerformanceMode(AudioTrack.PERFORMANCE_MODE_NONE)
        }
        val track = builder.build()

        audioTrack = track
        totalFramesWritten.set(0L)
        val queue = Channel<VoiceAudio>(capacity = OUTPUT_QUEUE_CAPACITY)
        playbackChannel = queue
        val gen = playbackGen.incrementAndGet()

        // Dedicated THREAD_PRIORITY_AUDIO thread isolated from Compose UI & Dispatchers.IO GC jitter
        playbackJob = scope.launch(audioPlaybackDispatcher) {
            runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_AUDIO) }
            var prebufferedBytes = 0
            var activeEpoch = -1L
            var needsFadeIn = true
            var lastWriteCompletedAtMs = 0L

            fun startPlaybackIfReady() {
                if (prebufferedBytes <= 0) return
                synchronized(omniPlaybackLock) {
                    if (gen == playbackGen.get() && track.playState != AudioTrack.PLAYSTATE_PLAYING) {
                        runCatching {
                            track.setVolume(1f)
                            track.play()
                        }
                    }
                }
                prebufferedBytes = 0
            }

            while (isActive && gen == playbackGen.get()) {
                val received = if (prebufferedBytes > 0 && track.playState != AudioTrack.PLAYSTATE_PLAYING) {
                    // Flush short 1-word bursts promptly even if no further chunks arrive
                    val timed = withTimeoutOrNull(OUTPUT_PREBUFFER_MAX_WAIT_MS) { queue.receiveCatching() }
                    if (timed == null) {
                        startPlaybackIfReady()
                        continue
                    }
                    timed
                } else {
                    queue.receiveCatching()
                }
                val audio = received.getOrNull() ?: break
                if (!isActive || gen != playbackGen.get()) break
                if (audio.epoch != omniPlaybackEpoch.get()) {
                    prebufferedBytes = 0
                    needsFadeIn = true
                    continue
                }
                val nowElapsed = SystemClock.elapsedRealtime()
                val isNewBurstAfterIdle = lastWriteCompletedAtMs > 0L && (nowElapsed - lastWriteCompletedAtMs) >= 350L
                if (audio.epoch != activeEpoch || isNewBurstAfterIdle) {
                    activeEpoch = audio.epoch
                    prebufferedBytes = 0
                    needsFadeIn = true
                    if (isNewBurstAfterIdle && track.playState == AudioTrack.PLAYSTATE_PLAYING) {
                        synchronized(omniPlaybackLock) {
                            runCatching {
                                track.setVolume(0f)
                                track.pause()
                                track.flush()
                                val head = track.playbackHeadPosition.toLong() and 0xFFFFFFFFL
                                totalFramesWritten.set(head)
                            }
                        }
                    }
                }

                val chunk = audio.pcm
                // Strictly enforce 2-byte PCM16 frame alignment so odd packets can never cause static
                val alignedSize = chunk.size and 1.inv()
                if (alignedSize <= 0) continue

                if (needsFadeIn) {
                    applySoftFadeInPcm16(chunk, alignedSize)
                    needsFadeIn = false
                }

                var offset = 0
                while (isActive && offset < alignedSize) {
                    if (audio.epoch != omniPlaybackEpoch.get() || gen != playbackGen.get()) break
                    val toWrite = minOf(alignedSize - offset, 3_840) // <= 80 ms slices so interrupts stay instant
                    val written = runCatching {
                        track.write(chunk, offset, toWrite, AudioTrack.WRITE_BLOCKING)
                    }.getOrElse { -1 }
                    if (written <= 0) break
                    totalFramesWritten.addAndGet((written / 2).toLong())
                    offset += written
                    lastWriteCompletedAtMs = SystemClock.elapsedRealtime()
                    if (track.playState != AudioTrack.PLAYSTATE_PLAYING) {
                        prebufferedBytes += written
                        if (prebufferedBytes >= OUTPUT_PREBUFFER_BYTES || !assistantReplyGenerating) {
                            startPlaybackIfReady()
                        }
                    }
                }
            }
        }
    }

    private suspend fun waitUntilAudioDrained(maxWaitMs: Long = 18_000L) {
        val startMs = System.currentTimeMillis()
        // Wait for queued PCM chunks + AudioTrack hardware playback head to finish speaking every word
        delay(180L)
        while (isConnectingOrActive.get() && (System.currentTimeMillis() - startMs) < maxWaitMs) {
            val tr = audioTrack ?: break
            val headFrames = runCatching { tr.playbackHeadPosition.toLong() and 0xFFFFFFFFL }.getOrDefault(0L)
            val writtenFrames = totalFramesWritten.get()
            val remainingFrames = writtenFrames - headFrames
            val audioQuietMs = SystemClock.elapsedRealtime() - lastAudioChunkReceivedAtMs
            val generationFinished = !assistantReplyGenerating || (lastAudioChunkReceivedAtMs > 0L && audioQuietMs >= 850L)
            if (generationFinished && playbackChannel.isEmpty && remainingFrames <= 480L && audioQuietMs >= 260L) {
                break
            }
            delay(60L)
        }
        delay(180L)
    }

    private fun flushAudioOutputBuffer() {
        while (playbackChannel.tryReceive().isSuccess) {
            // drain queued PCM deltas
        }
        runCatching {
            audioTrack?.let { tr ->
                // Mute before pause/flush to eliminate DC-step speaker pops on barge-in interrupts
                tr.setVolume(0f)
                tr.pause()
                tr.flush()
                val head = tr.playbackHeadPosition.toLong() and 0xFFFFFFFFL
                totalFramesWritten.set(head)
            }
        }
    }

    private fun stopAudioOutputTrack() {
        playbackGen.incrementAndGet()
        totalFramesWritten.set(0L)
        runCatching { playbackChannel.close() }
        playbackJob?.cancel()
        playbackJob = null
        val oldTrack = audioTrack
        audioTrack = null
        if (oldTrack != null) {
            synchronized(omniPlaybackLock) {
                runCatching { oldTrack.setVolume(0f) }
            }
            val releaseBlock = {
                runCatching { oldTrack.pause() }
                runCatching { oldTrack.flush() }
                runCatching { oldTrack.stop() }
                runCatching { oldTrack.release() }
                Unit
            }
            if (Looper.myLooper() == Looper.getMainLooper()) {
                scope.launch(Dispatchers.IO) { releaseBlock() }
            } else {
                releaseBlock()
            }
        }
    }

    @Synchronized
    private fun stopSessionInternal(
        finalPhase: RealtimePhase,
        transcript: String,
        error: String?
    ) {
        sessionGeneration++
        isConnectingOrActive.set(false)
        connectJob?.cancel()
        connectJob = null
        providerReadyJob?.cancel()
        providerReadyJob = null
        providerConfigured = false
        sleepJob?.cancel()
        sleepJob = null
        waitingForChoice = false
        requestCompleted = false
        assistantReplyGenerating = false
        pendingPlayerLaunchArgs = null
        deferredPlayerLaunchJob?.cancel()
        deferredPlayerLaunchJob = null
        thinkingTimeoutJob?.cancel()
        thinkingTimeoutJob = null
        micTiming?.let { timing ->
            Log.i(TAG, "Voice capture timing phase=$finalPhase error=${error ?: "none"} micReadyMs=${timing.microphoneReadyMs}, providerReadyMs=${timing.providerReadyMs}, " +
                "firstSendMs=${timing.firstSendMs}, firstAcceptedMs=${timing.firstAcceptedMs}, firstReplyMs=${timing.firstReplyMs}, " +
                "maxQueueAgeMs=${timing.maxQueueAgeMs}, sentFrames=${timing.sentFrames}")
        }
        micTiming = null
        devicePlaybackJob?.cancel()
        devicePlaybackJob = null
        phoneAudioAnnouncementJob?.cancel()
        phoneAudioAnnouncementJob = null
        phoneAudioViaRelay = false
        phoneAudioStatus = null
        restoreMusicVolume?.invoke()
        restoreMusicVolume = null
        settleOrDrainJob?.cancel()
        settleOrDrainJob = null
        stopMicrophoneStream()
        stopAudioOutputTrack()
        val ws = webSocket
        webSocket = null
        if (ws != null) {
            val queuedClose = runCatching {
                ws.send(byteArrayOf(3).plus("{\"type\":\"session_ending\"}".encodeToByteArray()).toByteString()) &&
                    ws.close(1000, "Session ended")
            }.getOrDefault(false)
            if (queuedClose) {
                scope.launch {
                    delay(SESSION_CLOSE_TIMEOUT_MS)
                    ws.cancel()
                }
            } else {
                ws.cancel()
            }
        }
        abandonVoiceAudioFocus()

        pendingTurnTracks = emptyList()
        pendingTurnPlaylistName = null
        pendingTurnTools = emptyList()
        _uiState.value = RealtimeVoiceUiState(
            phase = finalPhase,
            isSessionActive = false,
            liveTranscript = transcript,
            activeToolName = "",
            activeToolStatus = "",
            toolSteps = emptyList(),
            lastToolSummary = _uiState.value.lastToolSummary,
            micEnergy = 0f,
            errorMessage = error
        )
    }

    private fun requestVoiceAudioFocus() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_EXCLUSIVE)
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                .build()
            audioFocusRequest = req
            runCatching { audioManager.requestAudioFocus(req) }
        }
    }

    private fun abandonVoiceAudioFocus() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            audioFocusRequest?.let { runCatching { audioManager.abandonAudioFocusRequest(it) } }
            audioFocusRequest = null
        }
    }

    private fun computeNormalizedEnergy(buf: ByteArray, len: Int): Float {
        if (len < 2) return 0f
        var sum = 0.0
        var count = 0
        var i = 0
        while (i + 1 < len) {
            val sample = ((buf[i + 1].toInt() shl 8) or (buf[i].toInt() and 0xFF)).toShort().toDouble()
            sum += sample * sample
            count++
            i += 2
        }
        val rms = if (count > 0) kotlin.math.sqrt(sum / count) else 0.0
        return (rms / 5500.0).toFloat().coerceIn(0f, 1f)
    }
}
