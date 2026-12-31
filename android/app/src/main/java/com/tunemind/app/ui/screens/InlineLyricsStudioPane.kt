package com.tunemind.app.ui.screens

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.os.Build
import android.util.Base64
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.tunemind.app.domain.execution.PlaylistTrackInput
import com.tunemind.app.domain.model.TrackIdentityResolver
import com.tunemind.app.domain.voice.AgentVoiceManager
import com.tunemind.app.domain.voice.DetectiveAnswer
import com.tunemind.app.domain.voice.DetectiveError
import com.tunemind.app.ui.theme.LocalAdaptiveTheme
import com.tunemind.app.ui.theme.rememberReducedMotion
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.sin

private const val MAX_SING_SECONDS = 15
private const val MAX_CLUE_SECONDS = 10

private enum class MicCaptureMode {
    NONE,
    SINGING,
    VOICE_CLUE
}

private val inlineLyricsClueLabels = mapOf(
    "artist" to "Artist",
    "year" to "Era",
    "language" to "Language",
    "genre" to "Genre",
    "vocals" to "Vocals",
    "country" to "Region",
    "story" to "Vibe",
    "video" to "Video",
    "version" to "Version"
)

private fun classifyQuickChip(chip: String): Pair<String, String> {
    val lower = chip.lowercase()
    return when {
        listOf("male", "female", "duet", "group", "choir", "rap").any { it in lower } -> "vocals" to chip
        listOf("202", "201", "2000", "90s", "80s", "classic", "older", "brand new").any { it in lower } -> "year" to chip
        listOf("kenya", "tanzania", "nigeria", "south africa", "usa", "uk", "jamaica", "congo").any { it in lower } -> "country" to chip
        listOf("swahili", "english", "sheng", "pidgin", "french", "spanish", "luganda", "yoruba").any { it in lower } -> "language" to chip
        listOf("tiktok", "wedding", "club", "movie", "radio").any { it in lower } -> "story" to chip
        else -> "genre" to chip
    }
}

/**
 * Ephemeral Studio Audio Recorder for both Multilingual Singing and Spoken Narrowing Clues.
 * Records raw 16kHz mono AAC/M4A into an ephemeral cache file and deletes it immediately after encoding.
 */
private class StudioSingingRecorder(private val context: Context) {
    private var recorder: MediaRecorder? = null
    private var tempFile: File? = null
    private var startedAtMs: Long = 0L

    fun start(maxSeconds: Int = MAX_SING_SECONDS): Boolean {
        cancel()
        val file = File(context.cacheDir, "tm_sing_${System.currentTimeMillis()}.m4a")
        val mr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(context)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }
        return try {
            mr.setAudioSource(MediaRecorder.AudioSource.MIC)
            mr.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            mr.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            mr.setAudioChannels(1)
            mr.setAudioSamplingRate(16_000)
            mr.setAudioEncodingBitRate(32_000)
            mr.setMaxDuration(maxSeconds * 1000)
            mr.setOutputFile(file.absolutePath)
            mr.prepare()
            mr.start()
            recorder = mr
            tempFile = file
            startedAtMs = System.currentTimeMillis()
            true
        } catch (_: Exception) {
            runCatching { mr.release() }
            runCatching { file.delete() }
            false
        }
    }

    fun readNormalizedAmplitude(): Float {
        val raw = runCatching { recorder?.maxAmplitude ?: 0 }.getOrDefault(0)
        if (raw <= 0) return 0.14f
        val logScaled = (ln(raw.toDouble() + 1.0) / ln(32768.0)).toFloat()
        return ((logScaled - 0.35f) / 0.65f).coerceIn(0.16f, 1.0f)
    }

    fun elapsedMs(): Long = if (startedAtMs > 0L) System.currentTimeMillis() - startedAtMs else 0L

    fun stopAndEncodeBase64(): String? {
        val mr = recorder
        val file = tempFile
        recorder = null
        tempFile = null
        startedAtMs = 0L
        if (mr == null || file == null) return null
        return try {
            runCatching { mr.stop() }
            runCatching { mr.reset() }
            runCatching { mr.release() }
            if (!file.exists() || file.length() < 600L || file.length() > 300_000L) {
                null
            } else {
                val bytes = file.readBytes()
                Base64.encodeToString(bytes, Base64.NO_WRAP)
            }
        } catch (_: Exception) {
            null
        } finally {
            runCatching { file.delete() }
        }
    }

    fun cancel() {
        val mr = recorder
        val file = tempFile
        recorder = null
        tempFile = null
        startedAtMs = 0L
        if (mr != null) {
            runCatching { mr.stop() }
            runCatching { mr.reset() }
            runCatching { mr.release() }
        }
        if (file != null) {
            runCatching { file.delete() }
        }
    }
}

@Composable
private fun LiveLyricsWave(
    active: Boolean,
    voiceEnergy: Float,
    modifier: Modifier = Modifier
) {
    val theme = LocalAdaptiveTheme.current
    val reducedMotion = rememberReducedMotion()
    val phase = if (active && !reducedMotion) {
        rememberInfiniteTransition(label = "LyricsWave").animateFloat(
            initialValue = 0f,
            targetValue = 6.283185f,
            animationSpec = infiniteRepeatable(tween(1150, easing = LinearEasing)),
            label = "WavePhase"
        ).value
    } else {
        0f
    }
    val smoothEnergy by animateFloatAsState(
        targetValue = voiceEnergy.coerceIn(0f, 1f),
        animationSpec = tween(85),
        label = "VoiceEnergy"
    )

    Canvas(modifier = modifier.fillMaxWidth().height(64.dp)) {
        val bars = 45
        val step = size.width / bars.toFloat()
        val ampScale = if (active) (0.34f + 0.66f * smoothEnergy).coerceIn(0.32f, 1.0f) else 0.22f
        repeat(bars) { i ->
            val a = i / (bars - 1f)
            val envelope = sin(a * 3.14159f)
            val kinetic = 0.16f + 0.84f * abs(sin(i * 0.52f + phase) * sin(i * 0.21f + phase * 0.45f))
            val halfH = 2.5.dp.toPx() + envelope * size.height * 0.44f * kinetic * ampScale
            val x = step * (i + 0.5f)
            drawLine(
                color = lerp(theme.primaryAccent, theme.secondaryAccent, a),
                start = Offset(x, center.y - halfH),
                end = Offset(x, center.y + halfH),
                strokeWidth = step * 0.46f,
                cap = StrokeCap.Round
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun InlineLyricsStudioPane(
    manager: AgentVoiceManager,
    owner: String,
    defaultPlayerName: String,
    savedTrackKeys: Set<String>,
    autoStartVoice: Boolean,
    onConsumeAutoStartVoice: () -> Unit,
    onPlayTrack: (PlaylistTrackInput) -> Unit,
    onChoosePlayer: (PlaylistTrackInput) -> Unit,
    onSaveTrack: ((PlaylistTrackInput) -> Unit)?,
    onAskAboutTrack: (PlaylistTrackInput) -> Unit,
    onExitLyricsMode: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val colors = LocalAdaptiveTheme.current
    val scope = rememberCoroutineScope()
    val recorder = remember(context) { StudioSingingRecorder(context) }

    var fragment by remember { mutableStateOf("") }
    var editingHeardWords by remember { mutableStateOf(false) }
    var followupDraft by remember { mutableStateOf("") }
    val clues = remember { mutableStateMapOf<String, String>() }
    var includeHistory by remember { mutableStateOf(true) }
    val rejected = remember { mutableStateListOf<PlaylistTrackInput>() }
    val detectiveNotes = remember { mutableStateListOf<String>() }

    var answer by remember { mutableStateOf<DetectiveAnswer?>(null) }
    var confirmed by remember { mutableStateOf<PlaylistTrackInput?>(null) }
    var pendingJob by remember { mutableStateOf<Job?>(null) }
    var progressLabel by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    // Mic capture state (either Singing OR Voice Clue)
    var captureMode by remember { mutableStateOf(MicCaptureMode.NONE) }
    var pendingMicAction by remember { mutableStateOf(MicCaptureMode.NONE) }
    var voiceEnergy by remember { mutableFloatStateOf(0f) }
    var elapsedSec by remember { mutableIntStateOf(0) }
    var meterJob by remember { mutableStateOf<Job?>(null) }

    // Inline 30-second audio preview player state
    var previewPlayer by remember { mutableStateOf<MediaPlayer?>(null) }
    var playingPreviewKey by remember { mutableStateOf<String?>(null) }
    var loadingPreviewKey by remember { mutableStateOf<String?>(null) }
    var previewProgress by remember { mutableFloatStateOf(0f) }
    var previewTimerJob by remember { mutableStateOf<Job?>(null) }

    val isHunting = pendingJob != null
    val activeAnswer = answer
    val isRecordingSinging = captureMode == MicCaptureMode.SINGING
    val isRecordingClue = captureMode == MicCaptureMode.VOICE_CLUE

    fun stopPreview() {
        previewTimerJob?.cancel()
        previewTimerJob = null
        playingPreviewKey = null
        loadingPreviewKey = null
        previewProgress = 0f
        previewPlayer?.let { mp ->
            runCatching { if (mp.isPlaying) mp.stop() }
            runCatching { mp.release() }
        }
        previewPlayer = null
    }

    fun toggleTrackPreview(track: PlaylistTrackInput) {
        val url = track.preview_url?.takeIf { it.startsWith("https://", ignoreCase = true) } ?: return
        val key = TrackIdentityResolver.buildNormalizedMatchKey(track.title, track.artist)
        if (playingPreviewKey == key || loadingPreviewKey == key) {
            stopPreview()
            return
        }
        stopPreview()
        loadingPreviewKey = key
        val mp = MediaPlayer().apply {
            setAudioAttributes(
                AudioAttributes.Builder()
                    .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .build()
            )
            setOnPreparedListener { ready ->
                loadingPreviewKey = null
                playingPreviewKey = key
                ready.start()
                previewTimerJob = scope.launch {
                    while (playingPreviewKey == key) {
                        val dur = runCatching { ready.duration }.getOrDefault(30_000).coerceAtLeast(1)
                        val pos = runCatching { ready.currentPosition }.getOrDefault(0).coerceAtLeast(0)
                        previewProgress = (pos.toFloat() / dur.toFloat()).coerceIn(0f, 1f)
                        delay(120L)
                    }
                }
            }
            setOnCompletionListener { stopPreview() }
            setOnErrorListener { _, _, _ ->
                stopPreview()
                true
            }
        }
        previewPlayer = mp
        runCatching {
            mp.setDataSource(url)
            mp.prepareAsync()
        }.onFailure {
            stopPreview()
        }
    }

    fun cancelRecording() {
        meterJob?.cancel()
        meterJob = null
        captureMode = MicCaptureMode.NONE
        voiceEnergy = 0f
        elapsedSec = 0
        recorder.cancel()
    }

    fun launchHunt(
        overrideFragment: String? = null,
        audioBase64: String? = null,
        clueAudioBase64: String? = null,
        followupMessage: String? = null
    ) {
        val searchFragment = (overrideFragment ?: fragment).trim()
        val hasAnyClue = clues.values.any { it.isNotBlank() }
        if (audioBase64.isNullOrBlank() && clueAudioBase64.isNullOrBlank() && followupMessage.isNullOrBlank() && searchFragment.isBlank() && !hasAnyClue) {
            return
        }
        if (rejected.size >= 30) return
        stopPreview()
        focus.clearFocus()
        errorMsg = null
        editingHeardWords = false
        progressLabel = when {
            !audioBase64.isNullOrBlank() -> "Listening to your singing across languages…"
            !clueAudioBase64.isNullOrBlank() -> "Listening to your voice clue…"
            else -> "Searching Genius, LRCLIB & global lyrics…"
        }
        val payload = JSONObject()
            .put("fragment", searchFragment)
            .put("clues", JSONObject(clues.toMap()))
            .put("use_history", includeHistory)
            .put("web", false)
            .put("rejected", JSONArray().apply {
                rejected.forEach { put(JSONObject().put("title", it.title).put("artist", it.artist)) }
            })
        if (!audioBase64.isNullOrBlank()) {
            payload.put("audio_base64", audioBase64)
            payload.put("audio_mime", "audio/mp4")
        }
        if (!clueAudioBase64.isNullOrBlank()) {
            payload.put("clue_audio_base64", clueAudioBase64)
            payload.put("clue_audio_mime", "audio/mp4")
        }
        if (!followupMessage.isNullOrBlank()) {
            payload.put("followup_message", followupMessage.trim())
        }
        pendingJob?.cancel()
        pendingJob = scope.launch {
            try {
                val res = manager.findRecording(owner, payload) { stepLabel ->
                    progressLabel = stepLabel
                }
                if (!res.heardLyrics.isNullOrBlank() && (!audioBase64.isNullOrBlank() || fragment.isBlank())) {
                    fragment = res.heardLyrics.take(200)
                }
                if (!res.detectedLanguage.isNullOrBlank() && clues["language"].isNullOrBlank()) {
                    clues["language"] = res.detectedLanguage
                }
                if (res.extractedClues.isNotEmpty()) {
                    res.extractedClues.forEach { (k, v) -> if (v.isNotBlank()) clues[k] = v }
                }
                if (!res.heardClueText.isNullOrBlank()) {
                    detectiveNotes.add("🎙️ \"${res.heardClueText}\"")
                } else if (!followupMessage.isNullOrBlank()) {
                    detectiveNotes.add("💬 \"$followupMessage\"")
                }
                answer = res
            } catch (e: CancellationException) {
                throw e
            } catch (e: DetectiveError) {
                errorMsg = e.explanation
            } catch (_: Exception) {
                errorMsg = "Couldn't finish the song hunt. Check your connection and try again."
            } finally {
                pendingJob = null
            }
        }
    }

    fun finishCaptureAndHunt(mode: MicCaptureMode) {
        meterJob?.cancel()
        meterJob = null
        val durationMs = recorder.elapsedMs()
        captureMode = MicCaptureMode.NONE
        voiceEnergy = 0f
        elapsedSec = 0
        scope.launch {
            val encoded = withContext(Dispatchers.IO) { recorder.stopAndEncodeBase64() }
            if (durationMs < 700L || encoded.isNullOrBlank()) {
                errorMsg = if (mode == MicCaptureMode.SINGING) {
                    "Sing for at least 2 seconds so TuneMind can hear the line clearly."
                } else {
                    "Speak a short clue (e.g. artist, genre, or year) for at least 1 second."
                }
            } else if (mode == MicCaptureMode.SINGING) {
                launchHunt(audioBase64 = encoded)
            } else {
                launchHunt(clueAudioBase64 = encoded)
            }
        }
    }

    fun startCapture(mode: MicCaptureMode) {
        stopPreview()
        cancelRecording()
        errorMsg = null
        val maxSec = if (mode == MicCaptureMode.SINGING) MAX_SING_SECONDS else MAX_CLUE_SECONDS
        if (!recorder.start(maxSec)) {
            errorMsg = "Could not open the microphone. Check if another app is using it."
            return
        }
        captureMode = mode
        elapsedSec = 0
        voiceEnergy = 0.22f
        meterJob = scope.launch {
            while (captureMode == mode) {
                voiceEnergy = recorder.readNormalizedAmplitude()
                val secs = (recorder.elapsedMs() / 1000L).toInt().coerceAtMost(maxSec)
                elapsedSec = secs
                if (recorder.elapsedMs() >= maxSec * 1000L) {
                    finishCaptureAndHunt(mode)
                    break
                }
                delay(55L)
            }
        }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        val requested = pendingMicAction
        pendingMicAction = MicCaptureMode.NONE
        if (granted && requested != MicCaptureMode.NONE) {
            startCapture(requested)
        } else if (!granted) {
            errorMsg = "Allow microphone permission to sing or speak clues live."
        }
    }

    fun triggerMic(mode: MicCaptureMode) {
        if (captureMode == mode) {
            finishCaptureAndHunt(mode)
            return
        }
        val hasMic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (hasMic) {
            startCapture(mode)
        } else {
            pendingMicAction = mode
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    fun resetSession() {
        stopPreview()
        cancelRecording()
        pendingJob?.cancel()
        pendingJob = null
        fragment = ""
        followupDraft = ""
        editingHeardWords = false
        clues.clear()
        rejected.clear()
        detectiveNotes.clear()
        answer = null
        confirmed = null
        errorMsg = null
    }

    DisposableEffect(Unit) {
        onDispose {
            stopPreview()
            cancelRecording()
            pendingJob?.cancel()
        }
    }

    LaunchedEffect(autoStartVoice) {
        if (autoStartVoice) {
            onConsumeAutoStartVoice()
            triggerMic(MicCaptureMode.SINGING)
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .animateContentSize()
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // =========================================================================
        // STATE A: LIVE SINGING STUDIO (Stitch Screen 11 — Initial or Re-Singing)
        // =========================================================================
        if (activeAnswer == null || isRecordingSinging) {
            val heroBorder by animateColorAsState(
                targetValue = if (isRecordingSinging) colors.primaryAccent.copy(alpha = 0.78f)
                else colors.border.copy(alpha = 0.45f),
                animationSpec = tween(220),
                label = "SingCardBorder"
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(24.dp))
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                colors.cardSurface.copy(alpha = 0.94f),
                                colors.elevatedSurface.copy(alpha = 0.72f)
                            )
                        )
                    )
                    .border(1.dp, heroBorder, RoundedCornerShape(24.dp))
                    .padding(horizontal = 18.dp, vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // Multilingual pill
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(colors.primaryAccent.copy(alpha = 0.14f))
                        .padding(horizontal = 11.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = if (isRecordingSinging) "LISTENING · 0:${elapsedSec.toString().padStart(2, '0')} / 0:$MAX_SING_SECONDS"
                        else "ANY LANGUAGE · SWAHILI, ENGLISH, SHENG & MORE",
                        color = colors.primaryAccent,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 0.6.sp
                    )
                }

                // Glowing Ember Singing Mic Orb
                Box(
                    modifier = Modifier
                        .size(86.dp)
                        .clip(CircleShape)
                        .background(
                            if (isRecordingSinging) colors.primaryAccent
                            else colors.primaryAccent.copy(alpha = 0.16f)
                        )
                        .border(
                            width = if (isRecordingSinging) 2.5.dp else 1.25.dp,
                            color = colors.primaryAccent.copy(alpha = if (isRecordingSinging) 0.95f else 0.55f),
                            shape = CircleShape
                        )
                        .clickable(enabled = !isHunting) { triggerMic(MicCaptureMode.SINGING) },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isRecordingSinging) Icons.Rounded.Stop else Icons.Rounded.Mic,
                        contentDescription = if (isRecordingSinging) "Stop and hunt song" else "Sing lyrics",
                        tint = if (isRecordingSinging) adaptiveOnAccentColor(colors.primaryAccent) else colors.primaryAccent,
                        modifier = Modifier.size(38.dp)
                    )
                }

                LiveLyricsWave(
                    active = isRecordingSinging || isHunting,
                    voiceEnergy = if (isHunting) 0.52f else voiceEnergy
                )

                Text(
                    text = when {
                        isRecordingSinging -> "Sing any part you remember — pauses are fine"
                        isHunting -> progressLabel.ifBlank { "Searching Genius, LRCLIB & global lyrics…" }
                        else -> "Tap the mic and sing a line you remember"
                    },
                    color = colors.primaryText,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                )

                if (isRecordingSinging) {
                    Button(
                        onClick = { finishCaptureAndHunt(MicCaptureMode.SINGING) },
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.primaryAccent,
                            contentColor = adaptiveOnAccentColor(colors.primaryAccent)
                        )
                    ) {
                        Icon(Icons.Rounded.Search, null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Stop & Hunt", fontWeight = FontWeight.Bold)
                    }
                } else {
                    // Quiet Global Engine Status Row
                    Text(
                        text = "Genius 25M+ · LRCLIB · Open Web · Your History",
                        color = colors.textMuted,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.Center
                    )
                }
            }

            // Secondary typing option + history toggle (when not mid-recording)
            if (!isRecordingSinging) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = fragment,
                        onValueChange = { fragment = it.take(200) },
                        placeholder = { Text("Or type words you remember…", color = colors.textMuted, fontSize = 13.5.sp) },
                        modifier = Modifier.weight(1f),
                        maxLines = 2,
                        shape = RoundedCornerShape(16.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedTextColor = colors.primaryText,
                            unfocusedTextColor = colors.primaryText,
                            focusedBorderColor = colors.primaryAccent.copy(alpha = 0.7f),
                            unfocusedBorderColor = colors.border.copy(alpha = 0.45f),
                            focusedContainerColor = colors.cardSurface.copy(alpha = 0.75f),
                            unfocusedContainerColor = colors.cardSurface.copy(alpha = 0.65f)
                        )
                    )
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(RoundedCornerShape(15.dp))
                            .background(
                                if (fragment.isNotBlank() && !isHunting) colors.primaryAccent
                                else colors.elevatedSurface
                            )
                            .clickable(enabled = fragment.isNotBlank() && !isHunting) { launchHunt() },
                        contentAlignment = Alignment.Center
                    ) {
                        if (isHunting) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                color = colors.primaryAccent,
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Search,
                                contentDescription = "Hunt lyrics",
                                tint = if (fragment.isNotBlank()) adaptiveOnAccentColor(colors.primaryAccent) else colors.textMuted,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }

                // Quiet history toggle pill
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(if (includeHistory) colors.primaryAccent.copy(alpha = 0.14f) else colors.cardSurface.copy(alpha = 0.72f))
                        .border(0.8.dp, if (includeHistory) colors.primaryAccent.copy(alpha = 0.5f) else colors.border.copy(alpha = 0.35f), CircleShape)
                        .clickable { includeHistory = !includeHistory }
                        .padding(horizontal = 11.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(Icons.Rounded.History, null, tint = if (includeHistory) colors.primaryAccent else colors.textMuted, modifier = Modifier.size(14.dp))
                    Text(
                        text = if (includeHistory) "Checking my listening history ✓" else "Include my listening history",
                        color = if (includeHistory) colors.primaryText else colors.secondaryText,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }

        // Error banner (clean & recoverable)
        errorMsg?.let { msg ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(colors.error.copy(alpha = 0.11f))
                    .border(0.85.dp, colors.error.copy(alpha = 0.30f), RoundedCornerShape(14.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(msg, color = colors.primaryText, fontSize = 12.5.sp, modifier = Modifier.weight(1f))
                Text(
                    text = "Dismiss",
                    color = colors.primaryAccent,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.clickable { errorMsg = null }
                )
            }
        }

        // =========================================================================
        // STATE B & C: RESULTS (Screen 13) + GUIDED CHAT & VOICE NARROWING (Screen 12)
        // =========================================================================
        if (activeAnswer != null && !isRecordingSinging) {
            // 1. Editable "What I Heard" Pill Card + Re-Sing + New Hunt
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(colors.cardSurface.copy(alpha = 0.90f))
                    .border(0.85.dp, colors.border.copy(alpha = 0.45f), RoundedCornerShape(18.dp))
                    .padding(13.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(Icons.Rounded.GraphicEq, null, tint = colors.primaryAccent, modifier = Modifier.size(15.dp))
                        Text(
                            text = activeAnswer.detectedLanguage?.let { "Heard · $it" } ?: "What I Heard",
                            color = colors.primaryAccent,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(colors.elevatedSurface)
                                .clickable(enabled = !isHunting) { editingHeardWords = !editingHeardWords }
                                .padding(horizontal = 9.dp, vertical = 4.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Icon(Icons.Rounded.Edit, null, tint = colors.secondaryText, modifier = Modifier.size(12.dp))
                                Text("Edit", color = colors.secondaryText, fontSize = 11.sp, fontWeight = FontWeight.Medium)
                            }
                        }
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(colors.primaryAccent.copy(alpha = 0.16f))
                                .clickable(enabled = !isHunting) { triggerMic(MicCaptureMode.SINGING) }
                                .padding(horizontal = 9.dp, vertical = 4.dp)
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Icon(Icons.Rounded.Mic, null, tint = colors.primaryAccent, modifier = Modifier.size(12.dp))
                                Text("Re-sing", color = colors.primaryAccent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(colors.primaryAccent)
                                .clickable(enabled = !isHunting) {
                                    resetSession()
                                    triggerMic(MicCaptureMode.SINGING)
                                }
                                .padding(horizontal = 9.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = "New",
                                color = adaptiveOnAccentColor(colors.primaryAccent),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                if (editingHeardWords) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedTextField(
                            value = fragment,
                            onValueChange = { fragment = it.take(200) },
                            placeholder = { Text("Fix any misheard words…", color = colors.textMuted, fontSize = 13.sp) },
                            modifier = Modifier.weight(1f),
                            maxLines = 2,
                            shape = RoundedCornerShape(12.dp)
                        )
                        Button(
                            enabled = !isHunting && fragment.isNotBlank(),
                            onClick = { launchHunt(overrideFragment = fragment) },
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colors.primaryAccent,
                                contentColor = adaptiveOnAccentColor(colors.primaryAccent)
                            )
                        ) {
                            Text("Re-hunt", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                } else {
                    val displayWords = fragment.ifBlank { activeAnswer.heardLyrics.orEmpty() }
                    Text(
                        text = if (displayWords.isNotBlank()) "“$displayWords”" else "No words captured yet — tap Edit or Re-sing",
                        color = colors.primaryText,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        lineHeight = 20.sp
                    )
                }

                // Subtle verified engines badge
                if (activeAnswer.matchedEngines.isNotEmpty()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(Icons.Rounded.Verified, null, tint = colors.secondaryText, modifier = Modifier.size(13.dp))
                        Text(
                            text = "Searched ${activeAnswer.matchedEngines.joinToString(" · ")}",
                            color = colors.textMuted,
                            fontSize = 11.sp
                        )
                    }
                }
            }

            // Live hunting progress indicator on follow-up turns
            AnimatedVisibility(visible = isHunting) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(14.dp))
                        .background(colors.primaryAccent.copy(alpha = 0.12f))
                        .padding(horizontal = 13.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), color = colors.primaryAccent, strokeWidth = 2.dp)
                    Text(
                        text = progressLabel.ifBlank { "Narrowing down across global lyrics…" },
                        color = colors.primaryText,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }

            // 2. SCREEN 13: HERO TOP MATCH + INLINE 30s AUDIO PREVIEW + SECONDARY CANDIDATES
            val visibleTracks = confirmed?.let { listOf(it) } ?: activeAnswer.tracks
            if (visibleTracks.isNotEmpty()) {
                val hero = visibleTracks.first()
                val heroKey = TrackIdentityResolver.buildNormalizedMatchKey(hero.title, hero.artist)
                val heroIsPlaying = playingPreviewKey == heroKey
                val heroIsLoading = loadingPreviewKey == heroKey
                val isStrong = confirmed != null || hero.provenance_label == "Strong match"

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(colors.cardSurface.copy(alpha = 0.94f))
                        .border(
                            width = if (isStrong) 1.2.dp else 0.85.dp,
                            color = if (isStrong) colors.primaryAccent.copy(alpha = 0.65f) else colors.border.copy(alpha = 0.45f),
                            shape = RoundedCornerShape(20.dp)
                        )
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Badge row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(
                                    if (isStrong) colors.primaryAccent.copy(alpha = 0.18f)
                                    else colors.secondaryAccent.copy(alpha = 0.16f)
                                )
                                .padding(horizontal = 9.dp, vertical = 3.dp)
                        ) {
                            Text(
                                text = when {
                                    confirmed != null -> "CONFIRMED MATCH ✓"
                                    isStrong -> "STRONG MATCH"
                                    else -> "CLOSEST LEAD"
                                },
                                color = if (isStrong) colors.primaryAccent else colors.secondaryAccent,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.5.sp
                            )
                        }
                        if (!hero.genre.isNullOrBlank()) {
                            Text(hero.genre, color = colors.textMuted, fontSize = 11.sp)
                        }
                    }

                    // Cover art + Title/Artist
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(62.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(colors.elevatedSurface),
                            contentAlignment = Alignment.Center
                        ) {
                            if (hero.album_art_url.isNullOrBlank()) {
                                Icon(Icons.Rounded.MusicNote, null, tint = colors.primaryAccent, modifier = Modifier.size(28.dp))
                            } else {
                                AsyncImage(
                                    model = ImageRequest.Builder(context).data(hero.album_art_url).size(186).build(),
                                    contentDescription = hero.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(
                                text = hero.title,
                                color = colors.primaryText,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = hero.artist,
                                color = colors.secondaryText,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            hero.reason?.takeIf { it.isNotBlank() }?.let { reason ->
                                Text(
                                    text = reason,
                                    color = colors.textMuted,
                                    fontSize = 11.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    // Interactive 30-Second Audio Preview Bar (when preview_url is available)
                    if (!hero.preview_url.isNullOrBlank()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(13.dp))
                                .background(colors.elevatedSurface.copy(alpha = 0.85f))
                                .clickable { toggleTrackPreview(hero) }
                                .padding(horizontal = 11.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .clip(CircleShape)
                                    .background(colors.primaryAccent),
                                contentAlignment = Alignment.Center
                            ) {
                                if (heroIsLoading) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(14.dp),
                                        color = adaptiveOnAccentColor(colors.primaryAccent),
                                        strokeWidth = 2.dp
                                    )
                                } else {
                                    Icon(
                                        imageVector = if (heroIsPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                        contentDescription = "Preview 30 seconds",
                                        tint = adaptiveOnAccentColor(colors.primaryAccent),
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = if (heroIsPlaying) "Playing 30s preview — is this it?" else "Hear 30s audio preview",
                                    color = colors.primaryText,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                LinearProgressIndicator(
                                    progress = { if (heroIsPlaying) previewProgress else 0f },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(4.dp)
                                        .clip(CircleShape),
                                    color = colors.primaryAccent,
                                    trackColor = colors.border.copy(alpha = 0.4f)
                                )
                            }
                        }
                    }

                    // Primary Play + Reject/Narrow actions
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = {
                                stopPreview()
                                confirmed = hero
                                onPlayTrack(hero)
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(13.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colors.primaryAccent,
                                contentColor = adaptiveOnAccentColor(colors.primaryAccent)
                            )
                        ) {
                            Icon(Icons.Rounded.PlayArrow, null, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = if (confirmed != null) "Play on $defaultPlayerName" else "Yes, Play Song",
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (confirmed == null) {
                            Button(
                                enabled = !isHunting,
                                onClick = {
                                    stopPreview()
                                    rejected.add(hero)
                                    launchHunt(followupMessage = "Not ${hero.title} by ${hero.artist}")
                                },
                                shape = RoundedCornerShape(13.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = colors.elevatedSurface,
                                    contentColor = colors.primaryText
                                )
                            ) {
                                Text("Not this one", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }

                // Secondary "Could also be" candidates with 1-tap 30s previews
                val others = visibleTracks.drop(1)
                if (others.isNotEmpty() && confirmed == null) {
                    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        Text(
                            text = "Could also be",
                            color = colors.textMuted,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        others.forEach { track ->
                            val tKey = TrackIdentityResolver.buildNormalizedMatchKey(track.title, track.artist)
                            val tPlaying = playingPreviewKey == tKey
                            val tLoading = loadingPreviewKey == tKey
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(colors.cardSurface.copy(alpha = 0.84f))
                                    .border(0.75.dp, colors.border.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
                                    .clickable {
                                        stopPreview()
                                        confirmed = track
                                        onPlayTrack(track)
                                    }
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(42.dp)
                                        .clip(RoundedCornerShape(9.dp))
                                        .background(colors.elevatedSurface),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (track.album_art_url.isNullOrBlank()) {
                                        Icon(Icons.Rounded.MusicNote, null, tint = colors.primaryAccent, modifier = Modifier.size(18.dp))
                                    } else {
                                        AsyncImage(
                                            model = ImageRequest.Builder(context).data(track.album_art_url).size(126).build(),
                                            contentDescription = null,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    }
                                }
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                    Text(
                                        text = track.title,
                                        color = colors.primaryText,
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = track.artist,
                                        color = colors.secondaryText,
                                        fontSize = 11.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (!track.preview_url.isNullOrBlank()) {
                                    Box(
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(if (tPlaying) colors.primaryAccent else colors.elevatedSurface)
                                            .clickable { toggleTrackPreview(track) }
                                            .padding(horizontal = 9.dp, vertical = 6.dp)
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                            if (tLoading) {
                                                CircularProgressIndicator(modifier = Modifier.size(12.dp), strokeWidth = 1.8.dp, color = colors.primaryAccent)
                                            } else {
                                                Icon(
                                                    imageVector = if (tPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                                    contentDescription = "Preview",
                                                    tint = if (tPlaying) adaptiveOnAccentColor(colors.primaryAccent) else colors.primaryAccent,
                                                    modifier = Modifier.size(14.dp)
                                                )
                                            }
                                            Text(
                                                text = if (tPlaying) "Stop" else "30s",
                                                color = if (tPlaying) adaptiveOnAccentColor(colors.primaryAccent) else colors.primaryText,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 3. SCREEN 12: CONVERSATIONAL GUIDED NARROWING (Chat + Voice + Smart Chips)
            // Always available when not yet confirmed so users NEVER hit a dead end!
            if (confirmed == null) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(colors.cardSurface.copy(alpha = 0.88f))
                        .border(0.85.dp, colors.primaryAccent.copy(alpha = 0.34f), RoundedCornerShape(20.dp))
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // TuneMind Detective Conversational Question
                    Row(
                        verticalAlignment = Alignment.Top,
                        horizontalArrangement = Arrangement.spacedBy(9.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(colors.primaryAccent.copy(alpha = 0.16f)),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.AutoAwesome, null, tint = colors.primaryAccent, modifier = Modifier.size(15.dp))
                        }
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text(
                                text = "TuneMind Detective",
                                color = colors.primaryAccent,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = activeAnswer.followupQuestion
                                    ?: activeAnswer.message.ifBlank { "Share one more clue — artist vibe, genre, era, or where you heard it." },
                                color = colors.primaryText,
                                fontSize = 13.5.sp,
                                lineHeight = 19.sp
                            )
                        }
                    }

                    // Active Removable Clue Pills
                    if (clues.isNotEmpty()) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            clues.entries.toList().forEach { (key, value) ->
                                Row(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(colors.primaryAccent.copy(alpha = 0.16f))
                                        .border(0.75.dp, colors.primaryAccent.copy(alpha = 0.5f), CircleShape)
                                        .clickable(enabled = !isHunting) {
                                            clues.remove(key)
                                            launchHunt()
                                        }
                                        .padding(horizontal = 9.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Text(
                                        text = "${inlineLyricsClueLabels[key] ?: key}: $value",
                                        color = colors.primaryText,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Icon(Icons.Rounded.Close, "Remove clue", tint = colors.primaryAccent, modifier = Modifier.size(12.dp))
                                }
                            }
                        }
                    }

                    // Recent conversational notes log (last 2 spoken/typed clues)
                    if (detectiveNotes.isNotEmpty()) {
                        detectiveNotes.takeLast(2).forEach { note ->
                            Text(
                                text = note,
                                color = colors.secondaryText,
                                fontSize = 11.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    // One-Tap Smart Narrowing Chips
                    val chips = activeAnswer.smartChips.ifEmpty {
                        listOf("Male solo", "Female solo", "Duet / Group", "Bongo Flava", "Afrobeats", "Kenyan", "Gospel", "2020–2026")
                    }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        chips.forEach { chip ->
                            val (fieldKey, fieldVal) = classifyQuickChip(chip)
                            val alreadySelected = clues[fieldKey].equals(fieldVal, ignoreCase = true)
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(if (alreadySelected) colors.primaryAccent else colors.elevatedSurface.copy(alpha = 0.85f))
                                    .border(0.75.dp, if (alreadySelected) colors.primaryAccent else colors.border.copy(alpha = 0.4f), CircleShape)
                                    .clickable(enabled = !isHunting) {
                                        clues[fieldKey] = fieldVal
                                        launchHunt(followupMessage = chip)
                                    }
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = chip,
                                    color = if (alreadySelected) adaptiveOnAccentColor(colors.primaryAccent) else colors.primaryText,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }

                    // Voice Clue Live Waveform (while speaking a clue)
                    AnimatedVisibility(visible = isRecordingClue) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(colors.primaryAccent.copy(alpha = 0.12f))
                                .padding(10.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = "Listening to your clue… 0:${elapsedSec.toString().padStart(2, '0')} / 0:$MAX_CLUE_SECONDS",
                                color = colors.primaryAccent,
                                fontSize = 11.5.sp,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold
                            )
                            LiveLyricsWave(active = true, voiceEnergy = voiceEnergy)
                            Button(
                                onClick = { finishCaptureAndHunt(MicCaptureMode.VOICE_CLUE) },
                                shape = CircleShape,
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = colors.primaryAccent,
                                    contentColor = adaptiveOnAccentColor(colors.primaryAccent)
                                )
                            ) {
                                Text("Send Voice Clue", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }

                    // Dual Voice + Chat Narrowing Bar
                    if (!isRecordingClue) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            // Prominent Ember Voice Clue Mic Button
                            Box(
                                modifier = Modifier
                                    .size(46.dp)
                                    .clip(CircleShape)
                                    .background(colors.primaryAccent)
                                    .clickable(enabled = !isHunting) { triggerMic(MicCaptureMode.VOICE_CLUE) },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Mic,
                                    contentDescription = "Speak a narrowing clue",
                                    tint = adaptiveOnAccentColor(colors.primaryAccent),
                                    modifier = Modifier.size(21.dp)
                                )
                            }

                            // Conversational Clue Chat Input
                            OutlinedTextField(
                                value = followupDraft,
                                onValueChange = { followupDraft = it.take(180) },
                                placeholder = {
                                    Text(
                                        text = "Speak or type a clue: artist, TikTok, mood…",
                                        color = colors.textMuted,
                                        fontSize = 12.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                modifier = Modifier.weight(1f),
                                singleLine = true,
                                shape = RoundedCornerShape(22.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedTextColor = colors.primaryText,
                                    unfocusedTextColor = colors.primaryText,
                                    focusedBorderColor = colors.primaryAccent.copy(alpha = 0.7f),
                                    unfocusedBorderColor = colors.border.copy(alpha = 0.45f),
                                    focusedContainerColor = colors.elevatedSurface.copy(alpha = 0.75f),
                                    unfocusedContainerColor = colors.elevatedSurface.copy(alpha = 0.65f)
                                )
                            )

                            if (followupDraft.isNotBlank()) {
                                Box(
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clip(CircleShape)
                                        .background(colors.primaryAccent)
                                        .clickable(enabled = !isHunting) {
                                            val msg = followupDraft.trim()
                                            followupDraft = ""
                                            launchHunt(followupMessage = msg)
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.Send,
                                        contentDescription = "Send clue",
                                        tint = adaptiveOnAccentColor(colors.primaryAccent),
                                        modifier = Modifier.size(19.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                // Confirmed match footer: Ask AI about this song
                Button(
                    onClick = {
                        val chosen = confirmed ?: return@Button
                        onExitLyricsMode()
                        onAskAboutTrack(chosen)
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(13.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.cardSurface,
                        contentColor = colors.primaryText
                    )
                ) {
                    Text("Ask TuneMind about this song", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                }
            }

            // Always-ready "New Recording" / "Start Fresh" action bar so the user can hunt a new song anytime in 1 tap
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    enabled = !isHunting,
                    onClick = {
                        resetSession()
                        triggerMic(MicCaptureMode.SINGING)
                    },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(15.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.primaryAccent.copy(alpha = 0.16f),
                        contentColor = colors.primaryAccent
                    )
                ) {
                    Icon(Icons.Rounded.Mic, null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("New Recording", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
                Button(
                    enabled = !isHunting,
                    onClick = { resetSession() },
                    shape = RoundedCornerShape(15.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.elevatedSurface,
                        contentColor = colors.secondaryText
                    )
                ) {
                    Icon(Icons.Rounded.Refresh, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Reset", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}
