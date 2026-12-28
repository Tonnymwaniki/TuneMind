package com.tunemind.app.widget

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tunemind.app.data.auth.TuneMindAccountStorage
import com.tunemind.app.domain.retention.RetentionFeatureFlags
import com.tunemind.app.ui.components.StudioFeaturePage
import com.tunemind.app.ui.theme.LocalAdaptiveTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.ZonedDateTime

@Composable
fun PulseInvitation() {
    val context = LocalContext.current
    val prefs = remember { TuneMindAccountStorage.getUserPrefs(context, "pulse_intro") }
    var open by remember { mutableStateOf(!prefs.getBoolean("seen", false) && !MorningPulse.pinned(context)) }
    if (open) {
        LaunchedEffect(Unit) { prefs.edit().putBoolean("seen", true).apply() }
        PulsePreview { open = false }
    }
}

@Composable
fun PulsePreview(close: () -> Unit) {
    val context = LocalContext.current
    val theme = LocalAdaptiveTheme.current
    val flag = RetentionFeatureFlags.KEY_WIDGET_HIDE_SENSITIVE_SONGS
    var hide by remember { mutableStateOf(RetentionFeatureFlags.isEnabled(context, flag)) }
    var manual by remember { mutableStateOf(false) }
    val story by produceState<WidgetContent?>(null) {
        value = withContext(Dispatchers.IO) {
            runCatching { morningStory(context, ZonedDateTime.now(), false) }
                .getOrElse { WidgetContent("Pulse", "Morning recap", "Open TuneMind to refresh") }
        }
    }
    val art by produceState<android.graphics.Bitmap?>(null, story, hide) {
        value = if (hide) null else withContext(Dispatchers.IO) { loadWidgetArtwork(context, story?.artwork) }
    }
    StudioFeaturePage("TuneMind Pulse", onBack = close) {
        Text("Wake up to your music", fontWeight = FontWeight.Bold, fontSize = 30.sp, lineHeight = 36.sp, color = theme.primaryText)
        Text("One highlight from your listening history, refreshed around 6 AM local time. Tap it to explore the story.", color = theme.secondaryText)
        val data = story
        if (data != null) {
            val hidden = hide && (data.songKey != null || data.label == "Top artist")
            val cover = if (hidden) null else art
            val image = remember(data, cover, theme.primaryAccent, theme.primaryBackground) {
                WidgetColors(theme.primaryBackground.toArgb(), theme.primaryAccent.toArgb())
                    .withArt(cover).graphic(data, cover).asImageBitmap()
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 18.dp).clip(RoundedCornerShape(26.dp))
                .background(Brush.horizontalGradient(listOf(theme.cardSurface, theme.primaryAccent.copy(alpha = .24f))))
                .padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text("Pulse  /  ${data.label}", color = theme.secondaryText, fontSize = 12.sp)
                    Text(if (hidden) "Tap to reveal" else data.title, color = theme.primaryText,
                        fontWeight = FontWeight.Bold, fontSize = 23.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(data.detail, color = theme.secondaryText, fontSize = 13.sp)
                }
                Image(image, null, Modifier.size(76.dp))
            }
        } else LinearProgressIndicator(Modifier.fillMaxWidth())
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Hide song titles, artists and artwork on widgets", Modifier.weight(1f), color = theme.primaryText)
            Switch(checked = hide, onCheckedChange = {
                hide = it
                RetentionFeatureFlags.setEnabled(context, flag, it)
                MorningPulse.clear(context)
                MorningPulse.refresh(context)
            })
        }
        Text("Resize the widget on your home screen to switch between the wide and compact layouts.", color = theme.secondaryText)
        Button(onClick = { if (MorningPulse.pin(context)) close() else manual = true },
            modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
            colors = ButtonDefaults.buttonColors(containerColor = theme.primaryAccent, contentColor = theme.primaryBackground)) {
            Text("Add to home screen")
        }
        if (manual) Text("Long-press a blank spot on your home screen, open Widgets and drag TuneMind Pulse into place.", color = theme.primaryText)
        TextButton(onClick = close, modifier = Modifier.fillMaxWidth()) { Text("Later", color = theme.secondaryText) }
    }
}
