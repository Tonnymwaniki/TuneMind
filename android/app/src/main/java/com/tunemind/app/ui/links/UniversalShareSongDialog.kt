package com.tunemind.app.ui.links

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.tunemind.app.domain.links.UniversalMusicLinkClient
import com.tunemind.app.domain.links.UniversalMusicLinkResult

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

    val amber = Color(0xFFF59E0B)
    val green = Color(0xFF10B981)

    Dialog(onDismissRequest = onDismiss) {
        Surface(
            shape = RoundedCornerShape(24.dp),
            color = Color(0xFF17110B),
            border = BorderStroke(1.dp, amber.copy(alpha = 0.35f)),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .background(Brush.verticalGradient(listOf(Color(0xFF20140A), Color(0xFF120C08))))
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("UNIVERSAL MUSIC LINK", color = amber, fontSize = 10.5.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)
                        Text(title, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(artist, color = Color.White.copy(alpha = 0.72f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close", tint = Color.White)
                    }
                }

                when {
                    loading -> {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(vertical = 14.dp)) {
                            CircularProgressIndicator(color = amber, modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                            Text("Resolving platforms & creating universal link…", color = Color.White.copy(alpha = 0.78f), fontSize = 13.sp)
                        }
                    }

                    result != null -> {
                        val link = result!!
                        val verified = link.providers.filter { it.isDirectTrackLink }
                        val searchCount = link.providers.size - verified.size
                        val shareMessage = UniversalMusicLinkClient.formatShareMessage(link.title, link.artist, link.publicUrl)

                        if (link.fromOfflineCache) {
                            Text("Offline mode: reusing cached universal link.", color = amber, fontSize = 11.5.sp)
                        }

                        Surface(shape = RoundedCornerShape(14.dp), color = Color.White.copy(alpha = 0.05f), modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(link.publicUrl, color = amber, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                                Text(
                                    "${verified.size} verified direct link${if (verified.size == 1) "" else "s"} · $searchCount platform search option${if (searchCount == 1) "" else "s"}",
                                    color = green,
                                    fontSize = 11.5.sp,
                                )
                                Text(
                                    "Recipients pick their own app (Spotify, Apple Music, YouTube Music, Audiomack, Boomplay & more) — no TuneMind account required.",
                                    color = Color.White.copy(alpha = 0.65f),
                                    fontSize = 11.5.sp,
                                )
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(
                                onClick = {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cm.setPrimaryClip(ClipData.newPlainText("TuneMind Music Link", link.publicUrl))
                                    Toast.makeText(context, "Universal link copied", Toast.LENGTH_SHORT).show()
                                },
                                border = BorderStroke(1.dp, amber.copy(alpha = 0.5f)),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Rounded.ContentCopy, contentDescription = null, tint = amber, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(5.dp))
                                Text("Copy Link", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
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
                                colors = ButtonDefaults.buttonColors(containerColor = amber, contentColor = Color(0xFF0A0807)),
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
                            color = Color.White.copy(alpha = 0.78f),
                            fontSize = 12.5.sp,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(
                                onClick = { retryNonce++ },
                                border = BorderStroke(1.dp, amber.copy(alpha = 0.5f)),
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Rounded.Refresh, contentDescription = null, tint = amber, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Retry", color = Color.White, fontSize = 12.sp)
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
                                    colors = ButtonDefaults.buttonColors(containerColor = amber, contentColor = Color(0xFF0A0807)),
                                    modifier = Modifier.weight(1f),
                                ) { Text("Share Direct Link", fontSize = 11.5.sp, fontWeight = FontWeight.Bold) }
                            }
                        }
                    }
                }
            }
        }
    }
}
