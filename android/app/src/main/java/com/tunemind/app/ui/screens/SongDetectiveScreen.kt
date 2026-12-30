package com.tunemind.app.ui.screens

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.tunemind.app.domain.execution.PlaylistTrackInput
import com.tunemind.app.domain.voice.AgentVoiceManager
import com.tunemind.app.domain.voice.DetectiveAnswer
import com.tunemind.app.domain.voice.DetectiveError
import com.tunemind.app.provider.ListeningJourneyPlayback
import com.tunemind.app.provider.MusicProviderRegistry
import com.tunemind.app.ui.components.StudioFeaturePage
import com.tunemind.app.ui.theme.LocalAdaptiveTheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.sin

private val hints = linkedMapOf(
    "language" to ("Language" to "Which language did you hear?"),
    "year" to ("Year" to "When did you hear it?"),
    "artist" to ("Artist" to "Who might have sung it?"),
    "country" to ("Country" to "Where was it popular?"),
    "genre" to ("Genre" to "What style of music was it?"),
    "vocals" to ("Vocals" to "What did the voice sound like?"),
    "story" to ("Story" to "What was the song about?"),
    "video" to ("Video" to "What do you remember seeing?"),
    "version" to ("Version" to "Original, live, cover or remix?")
)

@Composable
private fun DetectiveWave(searching: Boolean) {
    val theme = LocalAdaptiveTheme.current
    val phase = if (searching) rememberInfiniteTransition(label = "Searching")
        .animateFloat(0f, 6.283185f, infiniteRepeatable(tween(1350, easing = LinearEasing)), label = "Wave") else null
    Canvas(Modifier.fillMaxWidth().height(76.dp)) {
        val step = size.width / 55f
        repeat(55) { i ->
            val a = i / 54f
            val y = 2.dp.toPx() + sin(a * 3.14159f) * size.height * 0.40f *
                (.16f + .84f * abs(sin(i * .54f + (phase?.value ?: 0f)) * sin(i * .19f)))
            val x = step * (i + .5f)
            drawLine(androidx.compose.ui.graphics.lerp(theme.primaryAccent, theme.secondaryAccent, a),
                Offset(x, center.y - y), Offset(x, center.y + y), step * .46f, StrokeCap.Round)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SongDetectiveScreen(manager: AgentVoiceManager, owner: String, onClose: () -> Unit) {
    val colors = LocalAdaptiveTheme.current
    val scope = rememberCoroutineScope()
    var fragment by remember { mutableStateOf("") }
    val clues = remember { mutableStateMapOf<String, String>() }
    var field by remember { mutableStateOf<String?>(null) }
    var history by remember { mutableStateOf(false) }
    var web by remember { mutableStateOf(false) }
    val rejected = remember { mutableStateListOf<PlaylistTrackInput>() }
    var answer by remember { mutableStateOf<DetectiveAnswer?>(null) }
    var confirmed by remember { mutableStateOf<PlaylistTrackInput?>(null) }
    var pending by remember { mutableStateOf<Job?>(null) }
    var progress by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val active = answer
    val busy = pending != null
    fun refine(ruleOut: Boolean) {
        if (ruleOut) rejected.addAll(active?.tracks.orEmpty())
        field = active?.nextClue?.takeIf { it in hints }
        answer = null
        error = null
    }
    fun reset() {
        refine(false)
        fragment = ""
        clues.clear()
        field = null
        rejected.clear()
        confirmed = null
        web = false
        history = false
    }
    StudioFeaturePage("Song Detective", onClose, actions = {
        if (!busy && (active != null || rejected.isNotEmpty())) {
            TextButton(onClick = ::reset) { Text("Start over", color = colors.primaryAccent) }
        }
    }, scroll = false) {
        val focus = LocalFocusManager.current
        if (busy) {
            Column(Modifier.weight(1f).fillMaxWidth(), verticalArrangement = Arrangement.Center) {
                DetectiveWave(true)
                Text(progress, Modifier.semantics { liveRegion = LiveRegionMode.Polite }.padding(vertical = 20.dp),
                    color = colors.primaryText, fontSize = 19.sp)
                TextButton(onClick = { pending?.cancel() }) { Text("Cancel search", color = colors.primaryAccent) }
            }
        } else if (active == null) {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                DetectiveWave(false)
                Text(if (rejected.isEmpty()) "What’s that song?" else "Let’s narrow it down",
                    color = colors.primaryText, fontSize = 30.sp, lineHeight = 35.sp, fontWeight = FontWeight.Bold)
                Text(if (rejected.isEmpty()) "A few words are enough to start. Spell them how they sound, or add a clue below."
                    else "I’ll skip those recordings. Change a word or add something you remember.",
                    color = colors.secondaryText, fontSize = 15.sp)
                DetectiveInput(fragment, "Words you remember", 200, 3) { fragment = it }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    hints.forEach { (name, label) ->
                        val selected = field == name || !clues[name].isNullOrBlank()
                        FilterChip(selected, { field = if (field == name) null else name }, {
                            Text(label.first + if (!clues[name].isNullOrBlank()) " ✓" else "")
                        }, colors = FilterChipDefaults.filterChipColors(
                            labelColor = colors.secondaryText, selectedLabelColor = colors.primaryText,
                            selectedContainerColor = colors.primaryAccent.copy(alpha = .18f)))
                    }
                }
                field?.let { name ->
                    DetectiveInput(clues[name].orEmpty(), hints.getValue(name).second,
                        if (name == "video" || name == "story") 180 else 55, 1) { clues[name] = it }
                }
                DetectiveOption("Check my recent listening", history) { history = it }
                val publicClues = clues.values.any { it.isNotBlank() }
                if (publicClues) {
                    DetectiveOption("Research clues with Google Search", web) { web = it }
                    if (web) Text("Only add public details to clues. The words box and listening history stay out of web search.",
                        color = colors.secondaryText, fontSize = 13.sp)
                }
                Text("Uses one Research Chat request. This search won’t be saved to chat history.",
                    color = colors.textMuted, fontSize = 13.sp)
            }
            error?.let { Text(it, color = colors.error, modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
            if (rejected.size >= 30) Text("Start over to search again with fresh clues.", color = colors.secondaryText)
            Button(onClick = {
                focus.clearFocus()
                error = null
                progress = "Starting your search…"
                val input = JSONObject().put("fragment", fragment.trim())
                    .put("clues", JSONObject(clues.toMap())).put("use_history", history)
                    .put("web", web && clues.values.any { it.isNotBlank() })
                    .put("rejected", JSONArray().apply {
                        rejected.forEach { put(JSONObject().put("title", it.title).put("artist", it.artist)) }
                    })
                pending = scope.launch {
                    try {
                        answer = manager.findRecording(owner, input) { progress = it }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: DetectiveError) {
                        error = e.explanation
                    } catch (_: Exception) {
                        error = "Search interrupted. Check your connection and try again."
                    } finally { pending = null }
                }
            }, enabled = (fragment.isNotBlank() || clues.values.any { it.isNotBlank() }) && rejected.size < 30,
                modifier = Modifier.fillMaxWidth().heightIn(min = 54.dp), shape = RoundedCornerShape(20.dp),
                colors = ButtonDefaults.buttonColors(containerColor = colors.primaryAccent,
                    contentColor = adaptiveOnAccentColor(colors.primaryAccent))) { Text("Find my song") }
        } else {
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(if (confirmed != null) "Found it" else active.message, color = colors.primaryText,
                    fontSize = 24.sp, lineHeight = 29.sp, fontWeight = FontWeight.Bold)
                if (active.limited && confirmed == null && active.tracks.isNotEmpty()) {
                    Text("Some sources couldn’t be checked.", color = colors.secondaryText)
                }
                val tracks = confirmed?.let { listOf(it) } ?: active.tracks
                tracks.forEachIndexed { index, track ->
                    key(track) {
                        DetectiveRecording(track, index == 0, confirmed == null) { confirmed = track }
                    }
                }
                if (confirmed == null) {
                    active.research?.let { ResearchAnswerView(it, colors.primaryText, colors.primaryAccent) }
                    if (active.tracks.firstOrNull()?.provenance_label != "Strong match") {
                        hints[active.nextClue]?.let { Text(it.second, color = colors.primaryText, fontSize = 17.sp) }
                    }
                    TextButton(onClick = { refine(active.tracks.isNotEmpty()) }) {
                        Text(if (active.tracks.isEmpty()) "Add a clue" else "None of these · Try again", color = colors.primaryAccent)
                    }
                    if (active.tracks.isNotEmpty()) TextButton(onClick = { refine(false) }) {
                        Text("Edit clues and keep these options", color = colors.secondaryText)
                    }
                } else {
                    TextButton(onClick = { confirmed = null }) { Text("See all matches", color = colors.primaryAccent) }
                }
            }
        }
    }
}

@Composable
private fun DetectiveInput(text: String, hint: String, limit: Int, lines: Int, update: (String) -> Unit) {
    val theme = LocalAdaptiveTheme.current
    OutlinedTextField(value = text, onValueChange = { update(it.take(limit)) },
        placeholder = { Text(hint, color = theme.secondaryText) }, minLines = lines, maxLines = 5,
        shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth(),
        colors = OutlinedTextFieldDefaults.colors(focusedTextColor = theme.primaryText,
            unfocusedTextColor = theme.primaryText, focusedBorderColor = theme.primaryAccent,
            unfocusedBorderColor = theme.border, cursorColor = theme.primaryAccent,
            focusedContainerColor = theme.cardSurface.copy(alpha = .55f),
            unfocusedContainerColor = theme.cardSurface.copy(alpha = .55f)))
}

@Composable
private fun DetectiveOption(label: String, enabled: Boolean, update: (Boolean) -> Unit) {
    val theme = LocalAdaptiveTheme.current
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).then(
        Modifier.toggleable(value = enabled, role = androidx.compose.ui.semantics.Role.Switch, onValueChange = update)
    ),
        verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), color = theme.primaryText)
        Switch(enabled, onCheckedChange = null, colors = SwitchDefaults.colors(checkedTrackColor = theme.primaryAccent))
    }
}

@Composable
private fun DetectiveRecording(track: PlaylistTrackInput, lead: Boolean, deciding: Boolean, confirm: () -> Unit) {
    val context = LocalContext.current
    val theme = LocalAdaptiveTheme.current
    val scope = rememberCoroutineScope()
    val registry = remember { MusicProviderRegistry.getInstance(context) }
    val preferred = remember { ListeningJourneyPlayback.preferredProvider(context) }
    val ask = registry.isAlwaysAskEnabled() || !registry.hasExplicitDefault()
    var choose by remember { mutableStateOf(false) }
    var opening by remember { mutableStateOf(false) }
    fun open(provider: com.tunemind.app.provider.MusicProvider) {
        if (opening) return
        opening = true
        scope.launch {
            try {
                val result = ListeningJourneyPlayback.playUserSelected(context, track, provider, allowExternalFallback = false)
                android.widget.Toast.makeText(context, result.message, android.widget.Toast.LENGTH_SHORT).show()
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                choose = true
            } finally { opening = false }
        }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        Box(Modifier.size(if (lead) 108.dp else 72.dp).clip(RoundedCornerShape(18.dp))
            .background(theme.primaryAccent.copy(alpha = .12f)), contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.GraphicEq, null, tint = theme.primaryAccent)
            track.album_art_url?.let { AsyncImage(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        }
        Column(Modifier.weight(1f)) {
            Text(track.provenance_label.orEmpty(), color = theme.primaryAccent, fontSize = 13.sp)
            Text(track.title, fontWeight = FontWeight.Bold, fontSize = if (lead) 21.sp else 17.sp, color = theme.primaryText)
            Text(track.artist, color = theme.secondaryText)
            track.reason?.let { Text(it, color = theme.textMuted, fontSize = 13.sp) }
        }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Button(onClick = { if (ask) choose = !choose else open(preferred) }, enabled = !opening,
            modifier = Modifier.weight(1f), colors = ButtonDefaults.buttonColors(containerColor = theme.primaryAccent,
                contentColor = adaptiveOnAccentColor(theme.primaryAccent))) {
            Text(if (ask) "Choose player" else "Open in " + preferred.displayName)
        }
        if (deciding) TextButton(onClick = confirm) { Text("That’s it", color = theme.primaryAccent) }
    }
    if (!ask) TextButton(onClick = { choose = !choose }) { Text("Other players", color = theme.secondaryText) }
    if (choose) {
        val providers = remember { registry.getInstalledProviders() }
        providers.forEach { provider ->
            TextButton(onClick = { open(provider) }, enabled = !opening) { Text(provider.displayName, color = theme.primaryAccent) }
        }
    }
}
