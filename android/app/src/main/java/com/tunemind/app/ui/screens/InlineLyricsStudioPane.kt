package com.tunemind.app.ui.screens

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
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
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.lerp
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

private val inlineLyricsClueDefs = linkedMapOf(
    "artist" to ("Artist" to "Who might have sung it?"),
    "year" to ("Year" to "Rough year or era?"),
    "language" to ("Language" to "Which language did you hear?"),
    "genre" to ("Style" to "Afrobeats, Pop, Hip-Hop, R&B, Benga…?"),
    "vocals" to ("Vocals" to "Male, female, duet, choir, raspy…?"),
    "story" to ("Story" to "What was the song about?"),
    "video" to ("Video" to "What do you remember seeing?")
)

/**
 * Ephemeral Studio Singing Recorder.
 * Records raw 16kHz mono AAC/M4A singing audio directly into a temporary cache file
 * (never speech-to-text, never English-locked, never cuts off on musical pauses),
 * streams live mic amplitude for the waveform, and deletes the file immediately after reading.
 */
private class StudioSingingRecorder(private val context: Context) {
    private var recorder: MediaRecorder? = null
    private var tempFile: File? = null
    private var startedAtMs: Long = 0L

    fun start(): Boolean {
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
            mr.setMaxDuration(MAX_SING_SECONDS * 1000)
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
        if (raw <= 0) return 0.12f
        val logScaled = (ln(raw.toDouble() + 1.0) / ln(32768.0)).toFloat()
        return ((logScaled - 0.35f) / 0.65f).coerceIn(0.14f, 1.0f)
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
        animationSpec = tween(90),
        label = "VoiceEnergy"
    )

    Canvas(modifier = modifier.fillMaxWidth().height(76.dp)) {
        val bars = 49
        val step = size.width / bars.toFloat()
        val ampScale = if (active) (0.34f + 0.66f * smoothEnergy).coerceIn(0.32f, 1.0f) else 0.24f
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
    val clues = remember { mutableStateMapOf<String, String>() }
    var clueDrawerOpen by remember { mutableStateOf(false) }
    var activeClueField by remember { mutableStateOf<String?>(null) }
    var includeHistory by remember { mutableStateOf(false) }
    var checkWeb by remember { mutableStateOf(true) }
    val rejected = remember { mutableStateListOf<PlaylistTrackInput>() }

    var answer by remember { mutableStateOf<DetectiveAnswer?>(null) }
    var confirmed by remember { mutableStateOf<PlaylistTrackInput?>(null) }
    var pendingJob by remember { mutableStateOf<Job?>(null) }
    var progressLabel by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    // Raw studio singing recorder state
    var isRecordingSinging by remember { mutableStateOf(false) }
    var voiceEnergy by remember { mutableFloatStateOf(0f) }
    var elapsedSec by remember { mutableIntStateOf(0) }
    var meterJob by remember { mutableStateOf<Job?>(null) }

    val isHunting = pendingJob != null
    val activeAnswer = answer
    val hasFilledClues = clues.values.any { it.isNotBlank() }

    fun cancelRecording() {
        meterJob?.cancel()
        meterJob = null
        isRecordingSinging = false
        voiceEnergy = 0f
        elapsedSec = 0
        recorder.cancel()
    }

    fun launchHunt(
        overrideFragment: String? = null,
        audioBase64: String? = null
    ) {
        val searchFragment = (overrideFragment ?: fragment).trim()
        val hasAnyClue = clues.values.any { it.isNotBlank() }
        if (audioBase64.isNullOrBlank() && searchFragment.isBlank() && !hasAnyClue) return
        if (rejected.size >= 30) return
        focus.clearFocus()
        errorMsg = null
        progressLabel = if (!audioBase64.isNullOrBlank()) {
            "Listening to your singing across languages…"
        } else {
            "Hunting lyrics index & catalog…"
        }
        val payload = JSONObject()
            .put("fragment", searchFragment)
            .put("clues", JSONObject(clues.toMap()))
            .put("use_history", includeHistory)
            .put("web", checkWeb && hasAnyClue)
            .put("rejected", JSONArray().apply {
                rejected.forEach { put(JSONObject().put("title", it.title).put("artist", it.artist)) }
            })
        if (!audioBase64.isNullOrBlank()) {
            payload.put("audio_base64", audioBase64)
            payload.put("audio_mime", "audio/mp4")
        }
        pendingJob?.cancel()
        pendingJob = scope.launch {
            try {
                val res = manager.findRecording(owner, payload) { stepLabel ->
                    progressLabel = stepLabel
                }
                if (fragment.isBlank() && !res.heardLyrics.isNullOrBlank()) {
                    fragment = res.heardLyrics.take(200)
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

    fun finishSingingAndHunt() {
        meterJob?.cancel()
        meterJob = null
        val durationMs = recorder.elapsedMs()
        isRecordingSinging = false
        voiceEnergy = 0f
        elapsedSec = 0
        scope.launch {
            val encoded = withContext(Dispatchers.IO) { recorder.stopAndEncodeBase64() }
            if (durationMs < 800L || encoded.isNullOrBlank()) {
                errorMsg = "Sing for at least 2 seconds so TuneMind can hear the line clearly."
            } else {
                launchHunt(audioBase64 = encoded)
            }
        }
    }

    fun startStudioSingingCapture() {
        cancelRecording()
        errorMsg = null
        if (!recorder.start()) {
            errorMsg = "Could not open the microphone. Check if another app is using it."
            return
        }
        isRecordingSinging = true
        elapsedSec = 0
        voiceEnergy = 0.2f
        meterJob = scope.launch {
            while (isRecordingSinging) {
                voiceEnergy = recorder.readNormalizedAmplitude()
                val secs = (recorder.elapsedMs() / 1000L).toInt().coerceAtMost(MAX_SING_SECONDS)
                elapsedSec = secs
                if (recorder.elapsedMs() >= MAX_SING_SECONDS * 1000L) {
                    finishSingingAndHunt()
                    break
                }
                delay(55L)
            }
        }
    }

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            startStudioSingingCapture()
        } else {
            errorMsg = "Allow microphone permission to sing lyrics live."
        }
    }

    fun onSingButtonTap() {
        if (isRecordingSinging) {
            finishSingingAndHunt()
            return
        }
        val hasMic = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (hasMic) {
            startStudioSingingCapture()
        } else {
            micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            cancelRecording()
            pendingJob?.cancel()
        }
    }

    LaunchedEffect(autoStartVoice) {
        if (autoStartVoice) {
            onConsumeAutoStartVoice()
            onSingButtonTap()
        }
    }

    fun refine(ruleOutCurrent: Boolean) {
        if (ruleOutCurrent) rejected.addAll(activeAnswer?.tracks.orEmpty())
        if (fragment.isBlank() && !activeAnswer?.heardLyrics.isNullOrBlank()) {
            fragment = activeAnswer?.heardLyrics.orEmpty().take(200)
        }
        val suggestedClue = activeAnswer?.nextClue?.takeIf { it in inlineLyricsClueDefs }
        if (suggestedClue != null) {
            clueDrawerOpen = true
            activeClueField = suggestedClue
        }
        answer = null
        errorMsg = null
    }

    fun resetAll() {
        cancelRecording()
        pendingJob?.cancel()
        pendingJob = null
        fragment = ""
        clues.clear()
        clueDrawerOpen = false
        activeClueField = null
        rejected.clear()
        answer = null
        confirmed = null
        errorMsg = null
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .widthIn(max = 720.dp)
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Minimal inline mode header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(colors.primaryAccent.copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.GraphicEq, null, tint = colors.primaryAccent, modifier = Modifier.size(16.dp))
                }
                Column {
                    Text(
                        text = "Lyrics · Sing-to-Find",
                        color = colors.primaryText,
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Sing in English, Swahili, Sheng, or any language",
                        color = colors.textMuted,
                        fontSize = 11.sp
                    )
                }
            }
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                if (!isHunting && !isRecordingSinging && (activeAnswer != null || rejected.isNotEmpty() || fragment.isNotBlank())) {
                    TextButton(onClick = ::resetAll) {
                        Icon(Icons.Rounded.Refresh, null, tint = colors.primaryAccent, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.size(4.dp))
                        Text("Reset", color = colors.primaryAccent, fontSize = 12.sp)
                    }
                }
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(colors.cardSurface.copy(alpha = 0.85f))
                        .border(1.dp, colors.border.copy(alpha = 0.40f), CircleShape)
                        .clickable {
                            cancelRecording()
                            onExitLyricsMode()
                        }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Text("Chat", color = colors.secondaryText, fontSize = 11.5.sp, fontWeight = FontWeight.Medium)
                }
            }
        }

        if (isHunting) {
            // Signature animated up-and-down hunting stage
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .padding(vertical = 20.dp),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                LiveLyricsWave(active = true, voiceEnergy = 0.88f)
                Spacer(Modifier.height(18.dp))
                Text(
                    text = "MULTILINGUAL SINGING EAR · HUNTING",
                    color = colors.primaryAccent,
                    fontSize = 10.5.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.sp
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = progressLabel.ifBlank { "Listening to your singing across languages…" },
                    color = colors.primaryText,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .semantics { liveRegion = LiveRegionMode.Polite }
                        .padding(horizontal = 16.dp)
                )
                if (fragment.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "“${fragment.trim()}”",
                        color = colors.secondaryText,
                        fontSize = 13.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center
                    )
                }
                Spacer(Modifier.height(20.dp))
                TextButton(onClick = { pendingJob?.cancel() }) {
                    Text("Cancel hunt", color = colors.secondaryText, fontSize = 13.sp)
                }
            }
        } else if (activeAnswer == null) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                // Hero Studio Singing Capture Card
                val orbColor by animateColorAsState(
                    targetValue = if (isRecordingSinging) colors.error else colors.primaryAccent,
                    animationSpec = tween(180),
                    label = "LyricsOrbColor"
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(22.dp))
                        .background(colors.cardSurface.copy(alpha = 0.88f))
                        .border(
                            1.dp,
                            if (isRecordingSinging) orbColor.copy(alpha = 0.72f) else colors.border.copy(alpha = 0.45f),
                            RoundedCornerShape(22.dp)
                        )
                        .padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    if (isRecordingSinging) {
                        Text(
                            text = "RECORDING SINGING · 0:${"%02d".format(elapsedSec)} / 0:${"%02d".format(MAX_SING_SECONDS)}",
                            color = orbColor,
                            fontSize = 11.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 0.8.sp
                        )
                    }

                    LiveLyricsWave(
                        active = isRecordingSinging,
                        voiceEnergy = if (isRecordingSinging) voiceEnergy else 0.14f
                    )

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(orbColor)
                                .clickable(onClick = ::onSingButtonTap)
                                .padding(horizontal = 22.dp, vertical = 12.dp)
                        ) {
                            Icon(
                                imageVector = if (isRecordingSinging) Icons.Rounded.Stop else Icons.Rounded.Mic,
                                contentDescription = null,
                                tint = adaptiveOnAccentColor(orbColor),
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = if (isRecordingSinging) "Done · Hunt Song" else "Sing a Part You Remember",
                                color = adaptiveOnAccentColor(orbColor),
                                fontSize = 14.5.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        if (isRecordingSinging) {
                            TextButton(onClick = ::cancelRecording) {
                                Text("Cancel", color = colors.secondaryText, fontSize = 13.sp)
                            }
                        }
                    }

                    Text(
                        text = when {
                            isRecordingSinging -> "Sing naturally — pause for beats if needed. Tap Done when finished."
                            rejected.isNotEmpty() -> "Skipping ruled-out songs. Sing again, tweak the words below, or add a clue."
                            else -> "Captures real singing audio across all languages · Analyzed live and never stored."
                        },
                        color = if (isRecordingSinging) colors.primaryText else colors.secondaryText,
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        textAlign = TextAlign.Center
                    )
                }

                // Clean editable words box
                OutlinedTextField(
                    value = fragment,
                    onValueChange = { fragment = it.take(200) },
                    enabled = !isRecordingSinging,
                    placeholder = { Text("Or type the words you remember in any language…", color = colors.secondaryText) },
                    minLines = 2,
                    maxLines = 4,
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = colors.primaryText,
                        unfocusedTextColor = colors.primaryText,
                        focusedBorderColor = colors.primaryAccent,
                        unfocusedBorderColor = colors.border.copy(alpha = 0.55f),
                        cursorColor = colors.primaryAccent,
                        focusedContainerColor = colors.cardSurface.copy(alpha = 0.70f),
                        unfocusedContainerColor = colors.cardSurface.copy(alpha = 0.70f)
                    )
                )

                // Restrained 3-pill paired control bar
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    PairedLyricsTogglePill(
                        label = "My history",
                        icon = Icons.Rounded.History,
                        selected = includeHistory,
                        onClick = { includeHistory = !includeHistory }
                    )
                    PairedLyricsTogglePill(
                        label = "Web clues",
                        icon = Icons.Rounded.Public,
                        selected = checkWeb,
                        onClick = { checkWeb = !checkWeb }
                    )
                    val clueCount = clues.values.count { it.isNotBlank() }
                    PairedLyricsTogglePill(
                        label = if (clueCount > 0) "Clues ($clueCount)" else "+ Add clue",
                        icon = if (clueCount > 0) Icons.Rounded.Check else Icons.Rounded.Add,
                        selected = clueDrawerOpen || clueCount > 0,
                        onClick = { clueDrawerOpen = !clueDrawerOpen }
                    )
                }

                AnimatedVisibility(visible = clueDrawerOpen) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .animateContentSize()
                            .clip(RoundedCornerShape(16.dp))
                            .background(colors.cardSurface.copy(alpha = 0.65f))
                            .border(1.dp, colors.border.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(7.dp),
                            verticalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            inlineLyricsClueDefs.forEach { (key, pair) ->
                                val filled = !clues[key].isNullOrBlank()
                                val focused = activeClueField == key
                                Box(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(
                                            when {
                                                focused -> colors.primaryAccent.copy(alpha = 0.22f)
                                                filled -> colors.primaryAccent.copy(alpha = 0.12f)
                                                else -> colors.elevatedSurface
                                            }
                                        )
                                        .border(
                                            1.dp,
                                            if (focused || filled) colors.primaryAccent.copy(alpha = 0.55f)
                                            else colors.border.copy(alpha = 0.35f),
                                            CircleShape
                                        )
                                        .clickable { activeClueField = if (focused) null else key }
                                        .padding(horizontal = 11.dp, vertical = 6.dp)
                                ) {
                                    Text(
                                        text = pair.first + if (filled) " ✓" else "",
                                        color = if (focused || filled) colors.primaryText else colors.secondaryText,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                            }
                        }

                        activeClueField?.let { key ->
                            val meta = inlineLyricsClueDefs.getValue(key)
                            OutlinedTextField(
                                value = clues[key].orEmpty(),
                                onValueChange = { value ->
                                    val limit = if (key == "story" || key == "video") 160 else 55
                                    clues[key] = value.take(limit)
                                },
                                placeholder = { Text(meta.second, color = colors.secondaryText) },
                                singleLine = key != "story" && key != "video",
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth(),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedTextColor = colors.primaryText,
                                    unfocusedTextColor = colors.primaryText,
                                    focusedBorderColor = colors.primaryAccent,
                                    unfocusedBorderColor = colors.border.copy(alpha = 0.45f),
                                    cursorColor = colors.primaryAccent
                                )
                            )
                        }
                    }
                }

                errorMsg?.let { msg ->
                    Text(
                        text = msg,
                        color = colors.error,
                        fontSize = 13.sp,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
                    )
                }

                Button(
                    onClick = { launchHunt() },
                    enabled = !isRecordingSinging && (fragment.isNotBlank() || hasFilledClues) && rejected.size < 30,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 50.dp),
                    shape = RoundedCornerShape(18.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.primaryAccent,
                        contentColor = adaptiveOnAccentColor(colors.primaryAccent)
                    )
                ) {
                    Icon(Icons.Rounded.Search, null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.size(8.dp))
                    Text("Hunt for this song", fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        } else {
            // Ranked playable match results inside Chat + what TuneMind heard
            Column(
                modifier = Modifier
                    .weight(1f)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = if (confirmed != null) "Locked in your match" else activeAnswer.message,
                    color = colors.primaryText,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold
                )

                if (!activeAnswer.heardLyrics.isNullOrBlank()) {
                    val langTag = activeAnswer.detectedLanguage?.takeIf { it.isNotBlank() }?.let { " ($it)" }.orEmpty()
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(colors.cardSurface.copy(alpha = 0.78f))
                            .border(0.85.dp, colors.border.copy(alpha = 0.42f), RoundedCornerShape(14.dp))
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = "HEARD$langTag".uppercase(),
                            color = colors.primaryAccent,
                            fontSize = 10.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.SemiBold,
                            letterSpacing = 0.7.sp
                        )
                        Text(
                            text = "“${activeAnswer.heardLyrics}”",
                            color = colors.primaryText,
                            fontSize = 13.sp,
                            lineHeight = 18.sp
                        )
                    }
                }

                if (activeAnswer.limited && confirmed == null && activeAnswer.tracks.isNotEmpty()) {
                    Text(
                        text = "Some lyric sources were unavailable — showing best verified recordings.",
                        color = colors.secondaryText,
                        fontSize = 12.5.sp
                    )
                }
                val tracksToShow = confirmed?.let { listOf(it) } ?: activeAnswer.tracks
                tracksToShow.forEach { track ->
                    val trackKey = TrackIdentityResolver.buildNormalizedMatchKey(track.title, track.artist)
                    UpgradedPlayableSongCard(
                        track = track,
                        defaultPlayerName = defaultPlayerName,
                        isSaved = trackKey in savedTrackKeys,
                        onSave = onSaveTrack?.let { save -> { save(track) } },
                        onPlay = { onPlayTrack(track) },
                        onChoosePlayer = { onChoosePlayer(track) },
                        onAsk = {
                            onExitLyricsMode()
                            onAskAboutTrack(track)
                        },
                        onConfirmMatch = if (confirmed == null) { { confirmed = track } } else null,
                        onPreview = null,
                        previewPlaying = false
                    ) { _ -> }
                }

                if (confirmed == null) {
                    activeAnswer.research?.text?.takeIf { it.isNotBlank() }?.let { researchNote ->
                        Text(
                            text = researchNote,
                            color = colors.secondaryText,
                            fontSize = 13.5.sp,
                            lineHeight = 20.sp
                        )
                    }
                    if (activeAnswer.tracks.firstOrNull()?.provenance_label != "Strong match") {
                        inlineLyricsClueDefs[activeAnswer.nextClue]?.let { promptPair ->
                            Text(
                                text = "Tip: ${promptPair.second}",
                                color = colors.accentLight,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            onClick = { refine(activeAnswer.tracks.isNotEmpty()) },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colors.elevatedSurface,
                                contentColor = colors.primaryText
                            )
                        ) {
                            Icon(Icons.Rounded.Close, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.size(6.dp))
                            Text(
                                text = if (activeAnswer.tracks.isEmpty()) "Edit / Add clue" else "Not these · Edit",
                                fontSize = 13.sp
                            )
                        }
                        Button(
                            onClick = {
                                answer = null
                                onSingButtonTap()
                            },
                            modifier = Modifier.weight(1f),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colors.primaryAccent,
                                contentColor = adaptiveOnAccentColor(colors.primaryAccent)
                            )
                        ) {
                            Icon(Icons.Rounded.Mic, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.size(6.dp))
                            Text("Sing again", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        TextButton(onClick = { confirmed = null }) {
                            Text("See all matches", color = colors.primaryAccent)
                        }
                        TextButton(onClick = {
                            val chosen = confirmed!!
                            onExitLyricsMode()
                            onAskAboutTrack(chosen)
                        }) {
                            Text("Explore this song in Chat", color = colors.secondaryText)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PairedLyricsTogglePill(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    selected: Boolean,
    onClick: () -> Unit
) {
    val colors = LocalAdaptiveTheme.current
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        modifier = Modifier
            .clip(CircleShape)
            .background(if (selected) colors.primaryAccent.copy(alpha = 0.16f) else colors.cardSurface.copy(alpha = 0.78f))
            .border(
                1.dp,
                if (selected) colors.primaryAccent.copy(alpha = 0.60f) else colors.border.copy(alpha = 0.40f),
                CircleShape
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (selected) colors.primaryAccent else colors.secondaryText,
            modifier = Modifier.size(14.dp)
        )
        Text(
            text = label,
            color = if (selected) colors.primaryText else colors.secondaryText,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
        )
    }
}
