package com.tunemind.app.ui.links

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tunemind.app.domain.links.UniversalMusicLinkClient
import com.tunemind.app.domain.links.UniversalMusicLinkResult
import com.tunemind.app.ui.components.StudioFeaturePage
import com.tunemind.app.ui.theme.LocalAdaptiveTheme

/**
 * Universal Song Link Share Preview Dialog (100% Free).
 * Resolves verified platform links + search fallbacks, shows a clear preview,
 * and opens Android's native Sharesheet without exposing private listening stats.
 */
@Composable
fun UniversalShareSongDialog(
    title: String,
    artist: String,
    album: String = "",
    durationMs: Long = 0L,
    knownSpotifyUri: String? = null,
    knownYtmVideoId: String? = null,
    knownDeezerUrl: String? = null,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var loading by remember { mutableStateOf(true) }
    var result by remember { mutableStateOf<UniversalMusicLinkResult?>(null) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var retryNonce by remember { mutableIntStateOf(0) }

    LaunchedEffect(title, artist, retryNonce) {
        loading = true
        errorMsg = null
        val res = UniversalMusicLinkClient.resolveOrCreate(
            context = context,
            title = title,
            artist = artist,
            album = album,
            durationMs = durationMs,
            knownSpotifyUri = knownSpotifyUri,
            knownYtmVideoId = knownYtmVideoId,
            knownDeezerUrl = knownDeezerUrl,
        )
        res.onSuccess { result = it }
            .onFailure { errorMsg = it.message ?: "Offline — connect to generate a new universal link." }
        loading = false
    }

    val theme = LocalAdaptiveTheme.current
    val accent = theme.primaryAccent

    StudioFeaturePage("Share song", onDismiss) {
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, color = theme.primaryText, style = MaterialTheme.typography.headlineSmall, maxLines = 3, overflow = TextOverflow.Ellipsis)
            Text(artist, color = theme.secondaryText, style = MaterialTheme.typography.bodyLarge)
        }
        HorizontalDivider(color = theme.border)

        when {
            loading -> {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(vertical = 14.dp)) {
                    CircularProgressIndicator(color = accent, modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    Text("Finding music links…", color = theme.secondaryText, fontSize = 13.sp)
                }
            }

            result != null -> {
                val link = result!!
                val verified = link.providers.filter { it.isDirectTrackLink }
                val searchCount = link.providers.size - verified.size
                val shareMessage = UniversalMusicLinkClient.formatShareMessage(link.title, link.artist, link.publicUrl)

                if (link.fromOfflineCache) {
                    Text("Using your saved link while offline.", color = theme.secondaryText)
                }

                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(link.publicUrl, color = accent, style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "${verified.size} verified direct link${if (verified.size == 1) "" else "s"} · $searchCount platform search option${if (searchCount == 1) "" else "s"}",
                            color = theme.secondaryText,
                            fontSize = 11.5.sp,
                        )
                        Text(
                            "Anyone with the link can choose their music app.",
                            color = theme.secondaryText,
                            style = MaterialTheme.typography.bodyMedium,
                        )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("TuneMind Music Link", link.publicUrl))
                            Toast.makeText(context, "Universal link copied", Toast.LENGTH_SHORT).show()
                        },
                        border = BorderStroke(1.dp, theme.border),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("Copy link")
                    }
                    Button(
                        onClick = {
                            val intent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_SUBJECT, "${link.title} — ${link.artist}")
                                putExtra(Intent.EXTRA_TEXT, shareMessage)
                            }
                            context.startActivity(Intent.createChooser(intent, "Share Song"))
                        },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("Share Song", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            else -> {
                Text(
                    errorMsg ?: "You appear to be offline. Connect to create a new TuneMind Universal Link.",
                    color = theme.secondaryText,
                    fontSize = 12.5.sp,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = { retryNonce++ },
                        border = BorderStroke(1.dp, theme.border),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Retry")
                    }
                    if (!knownDeezerUrl.isNullOrBlank()) {
                        Button(
                            onClick = {
                                val intent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_TEXT, "$title — $artist\n$knownDeezerUrl")
                                }
                                context.startActivity(Intent.createChooser(intent, "Share Verified Link"))
                            },
                            modifier = Modifier.weight(1f),
                        ) { Text("Share Direct Link", fontSize = 11.5.sp, fontWeight = FontWeight.Bold) }
                    }
                }
            }
        }
    }
}
