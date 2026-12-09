package com.tunemind.app.ui.retention

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.tunemind.app.data.auth.TuneMindAuthSessionManager
import com.tunemind.app.data.local.TuneMindDatabase
import com.tunemind.app.domain.network.BackendEndpointManager
import com.tunemind.app.domain.retention.RetentionAnalyticsClient
import com.tunemind.app.domain.retention.RetentionFeatureFlags
import com.tunemind.app.domain.wrap.WrapCard
import com.tunemind.app.domain.wrap.WrapCardCategory
import com.tunemind.app.domain.wrap.WrapCardItem
import com.tunemind.app.domain.wrap.WrapMetricFamily
import com.tunemind.app.domain.wrap.WrapPeriodResolver
import com.tunemind.app.domain.wrap.WrapPlayRecord
import com.tunemind.app.domain.wrap.WrapShareExporter
import com.tunemind.app.domain.wrap.WrapSharePrivacyConfig
import com.tunemind.app.domain.wrap.WrapStatisticsAggregator
import com.tunemind.app.domain.wrap.WrapVisualType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

private suspend fun buildDerivedCompatibilitySummary(context: Context): JSONObject = withContext(Dispatchers.IO) {
    val db = TuneMindDatabase.getInstance(context)
    val cutoff = System.currentTimeMillis() - 30L * 86_400_000L
    val logs = db.crossAppLibraryDao().getPlayLogsOnce(5_000).filter { !it.wasSkipped && it.playedAtMs >= cutoff }
    val genres = db.crossAppLibraryDao().getAllLibraryTracksOnce().associate { it.canonicalTrackKey to it.genre.orEmpty() }
    val plays = logs.map { log ->
        WrapPlayRecord(
            playId = log.playLogId,
            canonicalSongKey = log.recordingId.ifBlank { log.canonicalTrackKey },
            title = log.title,
            artist = log.artist,
            album = log.album,
            genre = genres[log.canonicalTrackKey].orEmpty(),
            sourcePackage = log.sourcePackage,
            sourceAppName = log.sourceAppName,
            playedAtMs = log.playedAtMs,
            listenedMs = log.listenedMs,
            measuredPlaybackMs = log.measuredPlaybackMs,
            trackDurationMs = log.trackDurationMs,
            completionRatio = log.completionRatio,
            wasSkipped = false,
        )
    }
    val period = WrapPeriodResolver.resolveCurrentWeekPreview()
    val stats = WrapStatisticsAggregator.aggregate(
        period = period.copy(startMs = cutoff, endMs = System.currentTimeMillis()),
        allHistoryPlays = plays,
    )
    JSONObject().apply {
        put("totalPlays", stats.totalPlays)
        put("totalMinutes", stats.totalMinutes)
        put("topArtists", JSONArray().apply {
            stats.topArtists.take(40).forEach { a ->
                put(JSONObject().apply {
                    put("key", a.key)
                    put("label", a.title.take(80))
                    put("weight", a.plays)
                })
            }
        })
        put("topSongs", JSONArray().apply {
            stats.topSongs.take(40).forEach { s ->
                put(JSONObject().apply {
                    put("key", s.key)
                    put("label", "${s.title} – ${s.subtitle}".take(95))
                    put("weight", s.plays)
                })
            }
        })
        put("topGenres", JSONArray().apply {
            stats.topGenres.take(20).forEach { g ->
                put(JSONObject().apply {
                    put("key", g.key)
                    put("label", g.title.take(60))
                    put("weight", g.plays)
                })
            }
        })
        if (stats.dna.sufficientEvidence) {
            put("dna", JSONObject().apply {
                put("exploration", stats.dna.exploration)
                put("repetition", stats.dna.repetition)
                put("artistLoyalty", stats.dna.artistLoyalty)
                put("diversity", stats.dna.diversity)
                put("rediscovery", stats.dna.rediscovery)
                put("consistency", stats.dna.consistency)
            })
        }
    }
}

private suspend fun callConnectionApi(
    context: Context,
    method: String,
    path: String,
    body: JSONObject? = null,
): Pair<Int, JSONObject?> = withContext(Dispatchers.IO) {
    val baseUrl = BackendEndpointManager.getActiveHttpBaseUrl(context).trimEnd('/')
    val sessionMgr = TuneMindAuthSessionManager.getInstance(context)
    val token = runCatching { sessionMgr.ensureFreshAccessToken() }.getOrNull().orEmpty()
    val uid = sessionMgr.sessionFlow.value.userId
    val conn = (URL("$baseUrl$path").openConnection() as HttpURLConnection).apply {
        requestMethod = method
        connectTimeout = 10_000
        readTimeout = 12_000
        setRequestProperty("Content-Type", "application/json")
        if (token.isNotBlank()) setRequestProperty("Authorization", "Bearer $token")
        if (uid.isNotBlank()) setRequestProperty("X-Dev-User-Id", uid)
        if (body != null) doOutput = true
    }
    try {
        if (body != null) {
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(body.toString()) }
        }
        val code = conn.responseCode
        val raw = (if (code in 200..299) conn.inputStream else conn.errorStream)
            ?.bufferedReader()?.readText().orEmpty()
        val parsed = runCatching { JSONObject(raw) }.getOrNull()
        code to parsed
    } finally {
        conn.disconnect()
    }
}

/**
 * Consent-based Musical Compatibility & (feature-flagged) Private Music Circles dialog.
 */
@Composable
fun ConnectionHubDialog(onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val circlesEnabled = remember(context) {
        RetentionFeatureFlags.isEnabled(context, RetentionFeatureFlags.KEY_PRIVATE_MUSIC_CIRCLES)
    }

    var inviteCodeCreated by remember { mutableStateOf<String?>(null) }
    var inputCode by remember { mutableStateOf("") }
    var comparisonId by remember { mutableStateOf<String?>(null) }
    var comparisonJson by remember { mutableStateOf<JSONObject?>(null) }
    var statusMsg by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }

    val amber = Color(0xFFF59E0B)
    val cyan = Color(0xFF38BDF8)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(Color(0xFF1A120A), Color(0xFF070504))))
                .statusBarsPadding()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text("MUSICAL COMPATIBILITY", color = cyan, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)
                    Text("Compare Musical DNA", color = Color.White, fontSize = 23.sp, fontWeight = FontWeight.ExtraBold)
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close", tint = Color.White)
                }
            }

            Text(
                text = "Consent-based comparison using only derived top-artist, song, genre, and Musical DNA summaries from the last 30 days. Raw listening logs are never shared, and you can withdraw consent anytime.",
                color = Color.White.copy(alpha = 0.72f),
                fontSize = 12.sp,
            )

            // 1. Create Compatibility Invite
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = Color.White.copy(alpha = 0.05f),
                border = BorderStroke(1.dp, amber.copy(alpha = 0.3f)),
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Invite a Friend to Compare", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Button(
                        enabled = !busy,
                        onClick = {
                            scope.launch {
                                busy = true
                                statusMsg = null
                                val summary = buildDerivedCompatibilitySummary(context)
                                val displayName = TuneMindAuthSessionManager.getInstance(context).sessionFlow.value.displayName
                                val payload = JSONObject().apply {
                                    if (displayName.isNotBlank()) put("displayName", displayName.take(36))
                                    put("periodLabel", "Last 30 Days")
                                    put("expiresInDays", 7)
                                    put("explicitConsent", true)
                                    put("summary", summary)
                                }
                                val (code, resp) = callConnectionApi(context, "POST", "/api/v1/compatibility/invites", payload)
                                busy = false
                                if (code in 200..299 && resp != null) {
                                    inviteCodeCreated = resp.optString("code")
                                    RetentionAnalyticsClient.track(context, "compatibility_invite_created", "connection_hub")
                                    statusMsg = "Invite code created (expires in 7 days)."
                                } else {
                                    statusMsg = resp?.optString("message")?.ifBlank { null } ?: "Sign in to create a compatibility invite."
                                }
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = amber, contentColor = Color.Black),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(if (busy) "Creating Invite…" else "Generate 7-Day Invite Code", fontWeight = FontWeight.Bold)
                    }

                    inviteCodeCreated?.let { code ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("Code: $code", color = amber, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                            OutlinedButton(onClick = {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText("TuneMind Compatibility Code", code))
                                Toast.makeText(context, "Invite code copied", Toast.LENGTH_SHORT).show()
                            }) {
                                Icon(Icons.Rounded.ContentCopy, contentDescription = null, tint = Color.White, modifier = Modifier.size(14.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Copy", color = Color.White, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }

            // 2. Accept an Invite Code
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = Color.White.copy(alpha = 0.05f),
                border = BorderStroke(1.dp, cyan.copy(alpha = 0.3f)),
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Accept a Friend's Invite Code", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    OutlinedTextField(
                        value = inputCode,
                        onValueChange = { inputCode = it.trim() },
                        label = { Text("Enter invite code") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Button(
                        enabled = !busy && inputCode.length >= 6,
                        onClick = {
                            scope.launch {
                                busy = true
                                statusMsg = null
                                val summary = buildDerivedCompatibilitySummary(context)
                                val displayName = TuneMindAuthSessionManager.getInstance(context).sessionFlow.value.displayName
                                val payload = JSONObject().apply {
                                    if (displayName.isNotBlank()) put("displayName", displayName.take(36))
                                    put("explicitConsent", true)
                                    put("summary", summary)
                                }
                                val (code, resp) = callConnectionApi(context, "POST", "/api/v1/compatibility/invites/$inputCode/accept", payload)
                                busy = false
                                if (code in 200..299 && resp != null) {
                                    comparisonId = resp.optString("comparisonId")
                                    comparisonJson = resp.optJSONObject("result")
                                    RetentionAnalyticsClient.track(context, "compatibility_completed", "connection_hub")
                                    statusMsg = "Compatibility calculated!"
                                } else {
                                    statusMsg = resp?.optString("error") ?: "Could not accept invite."
                                }
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = cyan, contentColor = Color.Black),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Consent & Compare Music", fontWeight = FontWeight.Bold)
                    }
                }
            }

            // 3. Comparison Result + Shareable Card + Consent Withdrawal
            comparisonJson?.let { res ->
                val sufficient = res.optBoolean("sufficientData", false)
                val score = if (res.isNull("score")) null else res.optInt("score")
                val sharedArtistsArr = res.optJSONArray("sharedArtists") ?: JSONArray()
                val sharedSongsArr = res.optJSONArray("sharedSongs") ?: JSONArray()
                val sharedArtists = (0 until sharedArtistsArr.length()).map { sharedArtistsArr.optString(it) }
                val sharedSongs = (0 until sharedSongsArr.length()).map { sharedSongsArr.optString(it) }

                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = Color(0xFF1F160C),
                    border = BorderStroke(1.dp, amber.copy(alpha = 0.5f)),
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("OBSERVED MUSICAL SIMILARITY", color = amber, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                        Text(
                            text = if (sufficient && score != null) "$score% Musical Match" else "Insufficient Listening Data",
                            color = Color.White,
                            fontSize = 26.sp,
                            fontWeight = FontWeight.Black,
                        )
                        Text(res.optString("note"), color = Color.White.copy(alpha = 0.72f), fontSize = 12.sp)
                        if (sharedArtists.isNotEmpty()) {
                            Text("Shared Artists (${sharedArtists.size}): ${sharedArtists.take(5).joinToString(", ")}", color = Color.White, fontSize = 13.sp)
                        }
                        if (sharedSongs.isNotEmpty()) {
                            Text("Shared Songs (${sharedSongs.size}): ${sharedSongs.take(4).joinToString(", ")}", color = Color.White.copy(alpha = 0.85f), fontSize = 13.sp)
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            if (sufficient && score != null) {
                                Button(
                                    onClick = {
                                        scope.launch {
                                            val card = WrapCard(
                                                templateId = "compat_share_card",
                                                category = WrapCardCategory.MUSICAL_DNA,
                                                metricFamily = WrapMetricFamily.DNA,
                                                visualType = WrapVisualType.HERO_STAT,
                                                eyebrow = "MUSICAL COMPATIBILITY",
                                                headline = "Observed Musical Similarity",
                                                heroValue = "$score%",
                                                heroUnit = "musical overlap",
                                                narrative = "${sharedArtists.size} shared artists & ${sharedSongs.size} shared songs over the last 30 days.",
                                                items = sharedArtists.take(3).map { WrapCardItem(it, "Shared artist", "") },
                                            )
                                            val uri = WrapShareExporter.exportCardToCacheUri(
                                                context,
                                                card,
                                                WrapPeriodResolver.resolveCurrentWeekPreview(),
                                                null,
                                                WrapSharePrivacyConfig(),
                                            )
                                            if (uri != null) {
                                                RetentionAnalyticsClient.track(context, "compatibility_card_exported", "connection_hub")
                                                WrapShareExporter.shareViaSystemSheet(context, uri, "We scored $score% musical similarity on TuneMind! https://tunemind.co")
                                            }
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = amber, contentColor = Color.Black),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Share Card", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                }
                            }
                            comparisonId?.let { cid ->
                                OutlinedButton(
                                    onClick = {
                                        scope.launch {
                                            val (code, _) = callConnectionApi(context, "DELETE", "/api/v1/compatibility/$cid")
                                            if (code in 200..299) {
                                                comparisonId = null
                                                comparisonJson = null
                                                statusMsg = "Consent withdrawn & comparison deleted."
                                            }
                                        }
                                    },
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Icon(Icons.Rounded.Delete, contentDescription = null, tint = Color(0xFFF87171), modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Withdraw", color = Color(0xFFF87171), fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            }

            if (circlesEnabled) {
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = Color.White.copy(alpha = 0.05f),
                ) {
                    Column(modifier = Modifier.padding(14.dp)) {
                        Text("Private Music Circles (Beta Enabled)", color = amber, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        Text(
                            text = "Private circles (up to 20 members, minimum 3 contributors for privacy-safe aggregates) are active via /api/v1/circles.",
                            color = Color.White.copy(alpha = 0.7f),
                            fontSize = 12.sp,
                        )
                    }
                }
            }

            statusMsg?.let { Text(it, color = amber, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
            Spacer(Modifier.height(16.dp))
        }
    }
}
