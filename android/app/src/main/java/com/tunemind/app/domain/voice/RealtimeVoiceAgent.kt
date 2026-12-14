package com.tunemind.app.domain.voice

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.media.audiofx.AcousticEchoCanceler
import android.os.Build
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import androidx.core.app.ActivityCompat
import com.tunemind.app.BuildConfig
import com.tunemind.app.R
import com.tunemind.app.data.auth.TuneMindAuthSessionManager
import com.tunemind.app.provider.TuneMindInAppPlayer
import com.tunemind.app.provider.SpotifyMusicProvider
import com.tunemind.app.util.PermissionUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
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
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okio.ByteString
import okio.ByteString.Companion.toByteString
import org.json.JSONObject
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

enum class RealtimePhase {
    IDLE,
    CONNECTING,
    LISTENING,
    THINKING_CALLING_TOOLS,
    SPEAKING,
    ERROR
}

data class RealtimeVoiceUiState(
    val phase: RealtimePhase = RealtimePhase.IDLE,
    val isSessionActive: Boolean = false,
    val isMicCapturing: Boolean = false,
    val liveTranscript: String = "Tap the orb to talk with TuneMind",
    val activeToolName: String = "",
    val activeToolStatus: String = "",
    val lastToolSummary: String = "",
    val micEnergy: Float = 0f,
    val errorMessage: String? = null
) {
    fun toLegacyAgentState(): AgentState = when (phase) {
        RealtimePhase.IDLE -> AgentState.IDLE
        RealtimePhase.CONNECTING, RealtimePhase.THINKING_CALLING_TOOLS -> AgentState.THINKING
        RealtimePhase.LISTENING -> AgentState.LISTENING
        RealtimePhase.SPEAKING -> AgentState.SPEAKING
        RealtimePhase.ERROR -> AgentState.ERROR
    }
}

class RealtimeVoiceAgent(context: Context) {
    companion object {
        private const val TAG = "RealtimeVoiceAgent"
        private const val SAMPLE_RATE_HZ = 24_000
        private const val FRAME_BYTES = 1920 // 40ms @ 24kHz 16-bit mono
        private const val STARTUP_MIC_FRAMES = 200 // At most 8 seconds in memory while connecting.
    }

    private val appContext = context.applicationContext
    private val deviceTools = TuneMindDeviceVoiceTools(appContext)
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private val audioManager = appContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager

    private val wsClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(0, TimeUnit.MILLISECONDS)
            .pingInterval(20, TimeUnit.SECONDS)
            .build()
    }

    private val _uiState = MutableStateFlow(RealtimeVoiceUiState())
    val uiState: StateFlow<RealtimeVoiceUiState> = _uiState.asStateFlow()

    @Volatile
    private var webSocket: WebSocket? = null
    @Volatile
    private var audioRecord: AudioRecord? = null
    @Volatile
    private var audioTrack: AudioTrack? = null
    private var echoCanceler: AcousticEchoCanceler? = null
    private var audioFocusRequest: AudioFocusRequest? = null

    private var recordJob: Job? = null
    private var micSendJob: Job? = null
    private var micFrames: Channel<ByteString>? = null
    private var playbackJob: Job? = null
    private data class VoiceAudio(val pcm: ByteArray, val epoch: Long)
    private var playbackChannel = Channel<VoiceAudio>(capacity = 64)
    private val omniPlaybackLock = Any()
    private val omniPlaybackEpoch = AtomicLong(0L)
    private val playbackGen = AtomicLong(0L)
    private val totalFramesWritten = AtomicLong(0L)
    private val isConnectingOrActive = AtomicBoolean(false)
    private var sessionGeneration = 0L
    @Volatile private var isCapturingAudio = false
    private var settleOrDrainJob: Job? = null
    private var phoneAudioViaRelay = false
    private var phoneAudioStatus: String? = null
    private var restoreMusicVolume: (() -> Unit)? = null
    private var phoneAudioAnnouncementJob: Job? = null
    private var devicePlaybackJob: Job? = null

    fun toggleSession() {
        if (isConnectingOrActive.get()) stopSession() else startSession()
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
        val generation = ++sessionGeneration
        micFrames = Channel(STARTUP_MIC_FRAMES, onBufferOverflow = BufferOverflow.DROP_OLDEST)
        _uiState.value = RealtimeVoiceUiState(
            phase = RealtimePhase.CONNECTING, isSessionActive = true,
            liveTranscript = ""
        )
        scope.launch {
            try {
                synchronized(this@RealtimeVoiceAgent) {
                    if (generation != sessionGeneration) return@launch
                    if (auth.sessionFlow.value.userId != owner) {
                        stopOmniWithError("Sign in again to continue Voice.")
                        return@launch
                    }
                    requestVoiceAudioFocus()
                    startAudioInputCapture()
                    if (generation != sessionGeneration) return@launch
                }
                val jwt = auth.ensureFreshAccessToken().trim()
                synchronized(this@RealtimeVoiceAgent) {
                    if (generation != sessionGeneration) return@launch
                    if (jwt.isBlank() || auth.sessionFlow.value.userId != owner) {
                        stopOmniWithError("Sign in again to continue Voice.")
                        return@launch
                    }
                    startAudioOutputTrack()
                    openOmniRelay(jwt)
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                synchronized(this@RealtimeVoiceAgent) {
                    if (generation == sessionGeneration) stopOmniWithError("TuneMind could not connect. Tap the orb to retry.")
                }
            }
        }
    }

    fun stopSession() = stopSessionInternal(RealtimePhase.IDLE, "Tap the orb to talk with TuneMind", null)

    fun shutdown() {
        stopSession()
        scope.cancel()
    }

    private fun openOmniRelay(jwt: String) {
        val request = Request.Builder()
            .url(if (BuildConfig.DEBUG && BuildConfig.TUNEMIND_USB_BACKEND) "ws://127.0.0.1:3000/ws/pyai-omni"
                else "wss://tunemind.co/ws/pyai-omni")
            .header("Authorization", "Bearer $jwt")
            .header("X-TuneMind-Time-Zone", TimeZone.getDefault().id)
            .header("X-TuneMind-Private-Session", AgentSettingsStore.isPrivateSessionEnabled(appContext).toString())
            .header("X-TuneMind-Phone-Audio", "3")
            .build()
        webSocket = wsClient.newBuilder().followRedirects(false).build().newWebSocket(request, object : WebSocketListener() {
            override fun onMessage(sock: WebSocket, bytes: ByteString) {
                synchronized(this@RealtimeVoiceAgent) {
                    if (sock !== webSocket || bytes.size < 2) return
                    when (bytes[0].toInt()) {
                        1 -> {
                            if (phoneAudioStatus != null) return
                            _uiState.value = _uiState.value.copy(phase = RealtimePhase.SPEAKING)
                            val audio = VoiceAudio(bytes.substring(1).toByteArray(), omniPlaybackEpoch.get())
                            if (playbackChannel.trySend(audio).isFailure) {
                                stopOmniWithError("Voice audio fell behind. Tap the orb to retry.")
                                return
                            }
                            settleOrDrainJob?.cancel()
                            settleOrDrainJob = scope.launch {
                                waitUntilAudioDrained()
                                synchronized(this@RealtimeVoiceAgent) {
                                    if (sock === webSocket && _uiState.value.phase == RealtimePhase.SPEAKING) {
                                        if (phoneAudioStatus == null) {
                                            _uiState.value = _uiState.value.copy(phase = RealtimePhase.LISTENING)
                                        }
                                    }
                                }
                            }
                        }
                        3 -> {
                            val event = runCatching { JSONObject(bytes.substring(1).utf8()) }.getOrNull() ?: return
                            when (event.optString("event")) {
                                "configured" -> {
                                    phoneAudioViaRelay = event.optBoolean("phone_audio")
                                    _uiState.value = _uiState.value.copy(
                                        phase = RealtimePhase.LISTENING,
                                        liveTranscript = "Listening…",
                                        activeToolStatus = ""
                                    )
                                    startMicrophoneStream(sock)
                                }
                                "flush" -> {
                                    settleOrDrainJob?.cancel()
                                    synchronized(omniPlaybackLock) {
                                        omniPlaybackEpoch.incrementAndGet()
                                        flushAudioOutputBuffer()
                                    }
                                    _uiState.value = _uiState.value.copy(phase = RealtimePhase.LISTENING)
                                }
                                "caller_transcript" -> {
                                    val text = event.optString("text").take(4_000)
                                    if (text.isNotBlank() && event.optBoolean("final")) {
                                        _uiState.value = _uiState.value.copy(
                                            liveTranscript = "", phase = RealtimePhase.THINKING_CALLING_TOOLS
                                        )
                                        val command = TuneMindPlaybackCommand.parse(text)
                                        if (command != null && (!phoneAudioViaRelay || command is TuneMindPlaybackCommand.Spotify)) {
                                            handleSpokenPlayback(sock, command)
                                        }
                                    }
                                }
                                "phone_audio_request" -> if (phoneAudioViaRelay && phoneAudioStatus == null) {
                                    val id = event.optString("call_id")
                                    if (id.isBlank() || id.length > 160) return
                                    val title = event.optString("title").trim().take(180)
                                    val artist = event.optString("artist").trim().take(120)
                                    val command = if (title.isBlank() && artist.isBlank()) TuneMindPlaybackCommand.PickPhoneAudio
                                        else TuneMindPlaybackCommand.PhoneAudio(title, artist)
                                    _uiState.value = _uiState.value.copy(activeToolStatus = "Checking Phone Audio…")
                                    if (event.optBoolean("search")) searchPhoneAudio(sock, id, title, artist)
                                    else handleSpokenPlayback(sock, command, id, event.optLong("deadline_ms", 3000L))
                                }
                                "device_tool_request" -> if (phoneAudioViaRelay && phoneAudioStatus == null) {
                                    runDeviceTool(sock, event)
                                }
                                "turn" -> if (event.optString("role") == "assistant" && _uiState.value.phase != RealtimePhase.SPEAKING) {
                                    _uiState.value = _uiState.value.copy(phase = RealtimePhase.THINKING_CALLING_TOOLS)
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
                    if (code != 1000) {
                        stopOmniWithError("PyAI Voice disconnected. Tap the orb to retry.")
                    } else {
                        val status = when (reason) {
                            "session_limit" -> "The three-minute voice test ended."
                            "idle_timeout" -> "The voice test ended after inactivity."
                            else -> "Voice test ended. Tap the orb to talk again."
                        }
                        stopSessionInternal(RealtimePhase.IDLE, status, null)
                    }
                }
            }

            override fun onFailure(sock: WebSocket, t: Throwable, response: Response?) {
                synchronized(this@RealtimeVoiceAgent) {
                    if (sock !== webSocket || phoneAudioStatus != null) return
                    val message = when (response?.code) {
                        401 -> "Sign in again to continue Voice."
                        403 -> "TuneMind Voice isn’t enabled for this account yet."
                        429 -> "A voice test is already running."
                        else -> "TuneMind Voice is temporarily unavailable. Tap the orb to retry."
                    }
                    stopOmniWithError(message)
                }
            }
        })
    }

    private fun stopOmniWithError(message: String) {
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
            val result = try {
                kotlinx.coroutines.withTimeoutOrNull(3000L) { deviceTools.execute(name, args) }
                    ?: TuneMindDeviceVoiceTools.Result("unavailable")
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                TuneMindDeviceVoiceTools.Result("unavailable")
            }
            synchronized(this@RealtimeVoiceAgent) {
                if (sock !== webSocket || account.value.userId != owner) return@synchronized
                devicePlaybackJob = null
                val reply = JSONObject().put("type", "device_tool_result").put("call_id", id)
                    .put("status", result.status).put("facts", result.facts)
                sock.send(byteArrayOf(3).plus(reply.toString().encodeToByteArray()).toByteString())
            }
        }
    }

    private fun searchPhoneAudio(sock: WebSocket, callId: String, title: String, artist: String) {
        if (devicePlaybackJob?.isActive == true) {
            sendPhoneAudioResult(sock, callId, "start_failed")
            return
        }
        devicePlaybackJob = scope.launch {
            val allowed = PermissionUtils.hasAudioStoragePermission(appContext)
            val matches = if (allowed) TuneMindInAppPlayer.searchPhoneAudio(appContext, title, artist) else emptyList()
            synchronized(this@RealtimeVoiceAgent) {
                if (sock !== webSocket) return@synchronized
                devicePlaybackJob = null
                val status = when {
                    !allowed -> "permission_required"
                    matches.isNotEmpty() -> "matches"
                    title.isBlank() && artist.isBlank() -> "empty_library"
                    else -> "no_match"
                }
                _uiState.value = _uiState.value.copy(activeToolStatus = "")
                sendPhoneAudioResult(sock, callId, status, matches = matches)
            }
        }
    }

    private fun sendPhoneAudioResult(
        sock: WebSocket,
        callId: String,
        status: String,
        playing: com.tunemind.app.provider.LocalAudioMatch? = null,
        matches: List<TuneMindInAppPlayer.PhoneAudioCandidate> = emptyList()
    ) {
        val result = JSONObject().put("type", "phone_audio_result").put("call_id", callId).put("status", status)
        if (playing != null) result.put("title", playing.title.take(180)).put("artist", playing.artist.take(120))
        if (matches.isNotEmpty()) {
            val choices = org.json.JSONArray()
            matches.forEach { candidate ->
                choices.put(JSONObject().put("title", candidate.track.title.take(180))
                    .put("artist", candidate.track.artist.take(120)).put("match", candidate.quality.name.lowercase()))
            }
            result.put("matches", choices)
        }
        sock.send(byteArrayOf(3).plus(result.toString().encodeToByteArray()).toByteString())
    }

    private fun handleSpokenPlayback(
        sock: WebSocket,
        command: TuneMindPlaybackCommand,
        callId: String? = null,
        startWindowMs: Long = 3000L
    ) {
        if (devicePlaybackJob?.isActive == true) return
        val expiresAt = android.os.SystemClock.elapsedRealtime() + startWindowMs.coerceIn(0L, 3000L)
        devicePlaybackJob = scope.launch {
            val canReadAudio = PermissionUtils.hasAudioStoragePermission(appContext)
            val candidates = if (canReadAudio && callId != null && command is TuneMindPlaybackCommand.PhoneAudio) {
                TuneMindInAppPlayer.searchPhoneAudio(appContext, command.title, command.artist)
            } else emptyList()
            val strongest = candidates.firstOrNull()?.quality
            val confident = candidates.filter { it.quality == strongest &&
                it.quality != com.tunemind.app.provider.PhoneAudioMetadataMatch.Quality.SUGGESTION }
            val local = if (canReadAudio) when (command) {
                is TuneMindPlaybackCommand.PhoneAudio -> if (callId == null) {
                    TuneMindInAppPlayer.findMatchingLocalAudio(appContext, command.title, command.artist, exactOnly = true)
                } else if (command.title.isBlank()) confident.randomOrNull()?.track else confident.singleOrNull()?.track
                TuneMindPlaybackCommand.PickPhoneAudio ->
                    TuneMindInAppPlayer.queryLocalAudioLibrary(appContext, limit = 80).randomOrNull()
                else -> null
            } else null
            withContext(Dispatchers.Main.immediate) {
                synchronized(this@RealtimeVoiceAgent) {
                    if (sock !== webSocket) return@withContext
                    devicePlaybackJob = null
                    var outcome = "start_failed"
                    val status = when (command) {
                        is TuneMindPlaybackCommand.PhoneAudio, TuneMindPlaybackCommand.PickPhoneAudio -> when {
                            callId != null && android.os.SystemClock.elapsedRealtime() >= expiresAt ->
                                "Phone Audio took too long to respond. Try again."
                            !canReadAudio -> {
                                outcome = "permission_required"
                                "Allow Local Audio Library in Settings, then try again."
                            }
                            local == null && command == TuneMindPlaybackCommand.PickPhoneAudio -> {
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
                                    restoreMusicVolume = TuneMindInAppPlayer.lowerVolumeForVoiceReply()
                                    _uiState.value = _uiState.value.copy(phase = RealtimePhase.SPEAKING)
                                    phoneAudioAnnouncementJob = scope.launch {
                                        val spoken = try {
                                            speakPhoneAudioAnnouncement(appContext, playing)
                                        } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                            throw cancelled
                                        } catch (_: Exception) {
                                            false
                                        }
                                        synchronized(this@RealtimeVoiceAgent) {
                                            if (sock === webSocket) {
                                                Log.i(TAG, "Phone Audio announcement completed=$spoken")
                                                phoneAudioAnnouncementJob = null
                                                stopSessionInternal(RealtimePhase.IDLE, playing, null)
                                            }
                                        }
                                    }
                                    playing
                                } else {
                                    requestVoiceAudioFocus()
                                    "Couldn’t start that Phone Audio file. Try another song."
                                }
                            }
                        }
                        TuneMindPlaybackCommand.ClarifySource -> "Say Phone Audio or Spotify, or name a song on your phone."
                        is TuneMindPlaybackCommand.Spotify -> {
                            val pkg = SpotifyMusicProvider.SPOTIFY_PACKAGE
                            val intent = if (command.query.isNullOrBlank()) appContext.packageManager.getLaunchIntentForPackage(pkg)
                            else Intent(Intent.ACTION_VIEW, Uri.parse("spotify:search:${Uri.encode(command.query)}")).setPackage(pkg)
                            if (intent == null) "Spotify isn’t installed on this phone."
                            else {
                                val opened = runCatching {
                                    appContext.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                }.isSuccess
                                if (opened) {
                                    stopSession()
                                    "Opened Spotify. Tap Play there."
                                } else "Couldn’t open Spotify."
                            }
                        }
                    }
                    _uiState.value = _uiState.value.copy(liveTranscript = status, activeToolStatus = "")
                    if (callId != null) sendPhoneAudioResult(
                        sock, callId, outcome,
                        playing = local.takeIf { outcome == "playing" },
                        matches = candidates.takeIf { outcome == "ambiguous" }.orEmpty()
                    )
                }
            }
        }
    }

    // ─── Step 4: Bidirectional Hardware-AEC AudioRecord & AudioTrack ─────────

    private fun startMicrophoneStream(sock: WebSocket) {
        val frames = micFrames ?: return
        if (micSendJob?.isActive == true) return
        micSendJob = scope.launch {
            var nextSendAt = SystemClock.elapsedRealtime()
            for (frame in frames) {
                val now = SystemClock.elapsedRealtime()
                if (nextSendAt > now) delay(nextSendAt - now)
                synchronized(this@RealtimeVoiceAgent) {
                    if (sock !== webSocket || frames !== micFrames) return@launch
                    if (sock.queueSize() > 128 * 1024L || !sock.send(frame)) {
                        stopOmniWithError("Voice connection slowed down. Tap the orb to reconnect.")
                        return@launch
                    }
                }
                val durationMs = (frame.size - 1) * 1000L / (SAMPLE_RATE_HZ * 2)
                nextSendAt = maxOf(nextSendAt + durationMs, SystemClock.elapsedRealtime())
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun startAudioInputCapture(
        sampleRateHz: Int = SAMPLE_RATE_HZ,
        preferredSource: Int = MediaRecorder.AudioSource.VOICE_RECOGNITION,
        allowFallback: Boolean = true
    ) {
        stopAudioInputCapture()
        val inputFrames = micFrames ?: return
        val frameBytes = ((sampleRateHz * 2) / 25).coerceAtLeast(640) // 40ms @ 16kHz (1280B) or 24kHz (1920B)
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRateHz,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(frameBytes * 4)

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
                    sampleRateHz,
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
            Log.e(TAG, "AudioRecord failed to initialize on all audio sources at ${sampleRateHz}Hz")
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
        // Keep echo cancellation for barge-in. Avoid extra suppression and gain on the
        // recognition path so quiet syllables reach Omni without additional filtering.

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
        Log.i(TAG, "Mic capture started (source=$chosenLabel, rate=${sampleRateHz}Hz, aec=${echoCanceler?.enabled == true}, extraNs=false, extraAgc=false)")

        recordJob = scope.launch {
            val frame = ByteArray(frameBytes)
            var zeroFrameStreak = 0
            var everHeardNonZero = false
            while (isActive && isCapturingAudio && audioRecord === rec) {
                val readBytes = runCatching { rec.read(frame, 0, frame.size) }.getOrElse { -1 }
                if (audioRecord !== rec) break
                if (readBytes < 0) {
                    Log.w(TAG, "AudioRecord.read returned $readBytes — stopping mic loop cleanly")
                    break
                }
                if (readBytes > 0) {
                    val rms = computeNormalizedEnergy(frame, readBytes)
                    _uiState.update { state -> if (audioRecord === rec) state.copy(micEnergy = rms) else state }

                    if (rms > 0f) {
                        everHeardNonZero = true
                        zeroFrameStreak = 0
                    } else if (!everHeardNonZero) {
                        zeroFrameStreak++
                        if (allowFallback && zeroFrameStreak == 30) {
                            Log.w(TAG, "⚠️ Mic returned 30 all-zero hardware frames at startup on $chosenLabel — reopening on AudioSource.MIC")
                            delay(150L)
                            synchronized(this@RealtimeVoiceAgent) {
                                if (isActive && audioRecord === rec && inputFrames === micFrames) {
                                    startAudioInputCapture(
                                        sampleRateHz = sampleRateHz,
                                        preferredSource = MediaRecorder.AudioSource.MIC,
                                        allowFallback = false
                                    )
                                }
                            }
                            return@launch
                        }
                    }

                    val pcmBytes = readBytes and -2
                    if (pcmBytes == 0) continue
                    val tagged = ByteArray(pcmBytes + 1)
                    tagged[0] = 1
                    frame.copyInto(tagged, destinationOffset = 1, endIndex = pcmBytes)
                    if (inputFrames.trySend(tagged.toByteString()).isFailure) break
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
        _uiState.value = _uiState.value.copy(isMicCapturing = false, micEnergy = 0f)
        recordJob?.cancel()
        recordJob = null
        val oldAec = echoCanceler
        val oldRec = audioRecord
        echoCanceler = null
        audioRecord = null
        val releaseBlock = {
            runCatching { oldAec?.release() }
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

    private fun startAudioOutputTrack() {
        stopAudioOutputTrack()
        val minBuf = AudioTrack.getMinBufferSize(
            SAMPLE_RATE_HZ,
            AudioFormat.CHANNEL_OUT_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(FRAME_BYTES * 6)

        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(SAMPLE_RATE_HZ)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
            )
            .setBufferSizeInBytes(minBuf)
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()

        track.play()
        audioTrack = track
        totalFramesWritten.set(0L)
        val queue = Channel<VoiceAudio>(capacity = 64)
        playbackChannel = queue
        val gen = playbackGen.incrementAndGet()

        playbackJob = scope.launch {
            for (audio in queue) {
                if (!isActive || gen != playbackGen.get()) break
                val chunk = audio.pcm
                var offset = 0
                while (isActive && offset < chunk.size) {
                    val written = synchronized(omniPlaybackLock) {
                        if (audio.epoch != omniPlaybackEpoch.get() || gen != playbackGen.get()) -1
                        else track.write(chunk, offset, chunk.size - offset, AudioTrack.WRITE_NON_BLOCKING).also {
                            if (it > 0) totalFramesWritten.addAndGet((it / 2).toLong())
                        }
                    }
                    if (written < 0) break
                    if (written == 0) delay(8) else offset += written
                }
            }
        }
    }

    private suspend fun waitUntilAudioDrained(maxWaitMs: Long = 18_000L) {
        val startMs = System.currentTimeMillis()
        // Wait for queued PCM chunks + AudioTrack hardware playback head to finish speaking every word
        delay(120L)
        while (isConnectingOrActive.get() && (System.currentTimeMillis() - startMs) < maxWaitMs) {
            val tr = audioTrack ?: break
            val headFrames = runCatching { tr.playbackHeadPosition.toLong() and 0xFFFFFFFFL }.getOrDefault(0L)
            val writtenFrames = totalFramesWritten.get()
            val remainingFrames = writtenFrames - headFrames
            if (playbackChannel.isEmpty && remainingFrames <= 480L) {
                break
            }
            delay(60L)
        }
        delay(350L)
    }

    private fun flushAudioOutputBuffer() {
        while (playbackChannel.tryReceive().isSuccess) {
            // drain queued PCM deltas
        }
        runCatching {
            audioTrack?.let { tr ->
                tr.pause()
                tr.flush()
                tr.play()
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
        runCatching {
            ws?.send(byteArrayOf(3).plus("{\"type\":\"session_ending\"}".encodeToByteArray()).toByteString())
            ws?.close(1000, "Session ended")
        }
        abandonVoiceAudioFocus()

        _uiState.value = RealtimeVoiceUiState(
            phase = finalPhase,
            isSessionActive = false,
            liveTranscript = transcript,
            activeToolName = "",
            activeToolStatus = "",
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
