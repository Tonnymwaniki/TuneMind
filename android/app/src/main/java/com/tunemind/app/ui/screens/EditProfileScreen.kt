package com.tunemind.app.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.tunemind.app.data.local.UserProfileCustomData
import com.tunemind.app.domain.memory.OverallListeningStats
import com.tunemind.app.ui.components.StudioActionPage
import com.tunemind.app.ui.theme.LocalAdaptiveTheme
import java.io.File

internal fun profileArchetypeSuggestions(stats: OverallListeningStats): List<Pair<String, String>> = buildList {
    if (stats.totalVerifiedPlays >= 10) {
        if (stats.peakHourOfDay >= 22 || stats.peakHourOfDay <= 4) {
            add("Night Listener" to "Your busiest listening hour is after dark.")
        } else if (stats.peakHourOfDay in 5..10) {
            add("Morning Listener" to "Your busiest listening hour is in the morning.")
        }
        if (stats.uniqueTrackCount.toDouble() / stats.totalVerifiedPlays >= 0.65) {
            add("Track Explorer" to "Most of your recorded plays are different tracks.")
        } else {
            add("Repeat Listener" to "You return to familiar tracks across your listening history.")
        }
    }
    add("Mood Listener" to "For choosing music by how you feel.")
    add("Music Explorer" to "For following your curiosity across styles.")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FullScreenEditProfile(
    initialName: String,
    initialArchetype: String,
    initialCustom: UserProfileCustomData,
    fallbackAvatarUrl: String,
    suggestions: List<Pair<String, String>>,
    saving: Boolean,
    error: String?,
    onBack: () -> Unit,
    onSave: (UserProfileCustomData, Uri?) -> Unit
) {
    val theme = LocalAdaptiveTheme.current
    var name by rememberSaveable { mutableStateOf(initialName) }
    var bio by rememberSaveable { mutableStateOf(initialCustom.bio) }
    var archetype by rememberSaveable { mutableStateOf(initialArchetype) }
    var genres by rememberSaveable { mutableStateOf(ArrayList(initialCustom.favoriteGenres)) }
    var genreDraft by rememberSaveable { mutableStateOf("") }
    var photo by rememberSaveable { mutableStateOf<String?>(null) }
    val photoLauncher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) photo = uri.toString()
    }
    val genreOptions = (genres + listOf(
        "Afrobeats", "Amapiano", "Gospel", "Hip-Hop", "R&B", "Soul",
        "Jazz", "Pop", "Rock", "Electronic", "Reggae", "Indie"
    )).distinctBy { it.lowercase() }
    val stagedGenre = genreDraft.trim()

    StudioActionPage(
        onDismissRequest = onBack,
        title = { Text("Edit profile") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    val source = photo ?: initialCustom.avatarFilePath.ifBlank { fallbackAvatarUrl }
                    val model = if (source.startsWith("/")) File(source) else source
                    if (source.isNotBlank()) {
                        AsyncImage(model, "Profile photo", Modifier.size(72.dp).clip(CircleShape), contentScale = ContentScale.Crop)
                    } else {
                        Surface(Modifier.size(72.dp), shape = CircleShape, color = theme.cardSurface) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(name.trim().take(1).uppercase().ifBlank { "T" }, style = MaterialTheme.typography.headlineSmall)
                            }
                        }
                    }
                    TextButton(
                        onClick = { photoLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                        enabled = !saving
                    ) { Text("Change photo") }
                }
                OutlinedTextField(name, { name = it.take(48) }, label = { Text("Display name") },
                    modifier = Modifier.fillMaxWidth(), singleLine = true, enabled = !saving)
                OutlinedTextField(bio, { bio = it.take(280) }, label = { Text("Bio") },
                    placeholder = { Text("A little about your music taste") },
                    modifier = Modifier.fillMaxWidth(), minLines = 4, maxLines = 7, enabled = !saving,
                    supportingText = { Text(bio.length.toString() + " / 280") })

                HorizontalDivider(color = theme.border)
                Text("Favorite genres", style = MaterialTheme.typography.titleLarge, color = theme.primaryText)
                Text("Choose up to 12. These guide your TuneMind discovery picks.", color = theme.secondaryText)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    genreOptions.forEach { genre ->
                        val selected = genres.any { it.equals(genre, ignoreCase = true) }
                        FilterChip(
                            selected = selected, enabled = !saving && (selected || genres.size < 12),
                            onClick = {
                                genres = ArrayList(if (selected) genres.filterNot { it.equals(genre, true) } else genres + genre)
                            }, label = { Text(genre) }
                        )
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(genreDraft, { genreDraft = it.take(40) }, label = { Text("Add a genre") },
                        modifier = Modifier.weight(1f), singleLine = true, enabled = !saving)
                    TextButton(onClick = { genres = ArrayList(genres + stagedGenre); genreDraft = "" },
                        enabled = !saving && genres.size < 12 && stagedGenre.isNotBlank() &&
                            genres.none { it.equals(stagedGenre, ignoreCase = true) }) { Text("Add") }
                }

                HorizontalDivider(color = theme.border)
                Text("Listening archetype", style = MaterialTheme.typography.titleLarge, color = theme.primaryText)
                Text("Choose a label for your profile and share cards, or write your own.", color = theme.secondaryText)
                suggestions.forEach { (label, detail) ->
                    ListItem(
                        headlineContent = { Text(label) },
                        supportingContent = { Text(detail) },
                        leadingContent = { RadioButton(archetype.equals(label, true), onClick = null) },
                        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                        modifier = Modifier.fillMaxWidth().clickable(enabled = !saving) { archetype = label }
                    )
                }
                OutlinedTextField(archetype, { archetype = it.take(48) }, label = { Text("Your archetype") },
                    modifier = Modifier.fillMaxWidth(), singleLine = true, enabled = !saving)
            }
        },
        confirmButton = {
            Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                error?.let {
                    Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = theme.error)
                }
                Button(
                    enabled = !saving && name.isNotBlank(),
                    onClick = {
                        onSave(initialCustom.copy(
                            bio = bio.trim(), favoriteGenres = genres.toList(),
                            displayName = name.trim(), archetype = archetype.trim().ifBlank { "Adaptive Listener" }
                        ), photo?.let(Uri::parse))
                    }
                ) { Text(if (saving) "Saving…" else "Save profile") }
            }
        }
    )
}
