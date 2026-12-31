package com.tunemind.app.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.tunemind.app.domain.execution.PlaylistTrackInput
import com.tunemind.app.domain.network.BackendEndpointManager
import com.tunemind.app.domain.voice.ArtistRadarStore
import com.tunemind.app.domain.voice.ChatListeningLifeCard
import com.tunemind.app.ui.theme.LocalAdaptiveTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

private val chartCountries = listOf(
    "global" to "Global",
    "ke" to "Kenya",
    "ng" to "Nigeria",
    "za" to "South Africa",
    "gb" to "UK",
    "us" to "US"
)

private val chartGenres = listOf(
    "" to "All",
    "Afrobeats" to "Afrobeats",
    "Hip-Hop" to "Hip-Hop",
    "Pop" to "Pop",
    "R&B" to "R&B",
    "Gospel" to "Gospel"
)

private data class LiveChartTrackItem(
    val rank: Int,
    val title: String,
    val artist: String,
    val album: String?,
    val albumArtUrl: String?,
    val genre: String?,
    val url: String?
)

private val liveChartHttpClient: OkHttpClient by lazy {
    OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .build()
}

@Composable
internal fun ListeningLifeVisualCard(
    card: ChatListeningLifeCard,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val colors = LocalAdaptiveTheme.current

    fun shareSnapshot() {
        val topLine = card.topArtists.take(3).joinToString(", ") { "${it.name} (${it.plays})" }
        val shareBody = buildString {
            append("${card.periodLabel} · TuneMind\n")
            if (card.totalHours > 0.0) append("Listening time: ${"%.1f".format(card.totalHours)} hrs\n")
            append("Plays: ${card.totalPlays}")
            if (card.streakDays > 0) append(" · Streak: ${card.streakDays}d")
            append("\n")
            if (topLine.isNotBlank()) append("Top artists: $topLine\n")
            append("Peak vibe: ${card.peakDaypart} · Vault freshness: ${card.freshnessPercent}%\n")
            append("Tracked across my music apps with TuneMind — https://tunemind.co")
        }
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, shareBody)
        }
        runCatching { context.startActivity(Intent.createChooser(intent, "Share Listening Life")) }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(colors.cardSurface.copy(alpha = 0.92f))
            .border(1.dp, colors.primaryAccent.copy(alpha = 0.42f), RoundedCornerShape(20.dp))
            .padding(15.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "MY MUSIC INTELLIGENCE",
                    color = colors.primaryAccent,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 0.9.sp
                )
                Text(
                    text = card.periodLabel,
                    color = colors.primaryText,
                    fontSize = 16.5.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(colors.primaryAccent.copy(alpha = 0.16f))
                    .clickable(onClick = ::shareSnapshot),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.Share, "Share Listening Life", tint = colors.primaryAccent, modifier = Modifier.size(17.dp))
            }
        }

        // 3-column telemetry row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            TelemetryStatBox(
                value = if (card.totalHours > 0.0) "${"%.1f".format(card.totalHours)}h" else "${card.localTracksCount}",
                label = if (card.totalHours > 0.0) "HOURS" else "PHONE FILES",
                modifier = Modifier.weight(1f)
            )
            TelemetryStatBox(
                value = "${card.totalPlays}",
                label = "PLAYS",
                modifier = Modifier.weight(1f)
            )
            TelemetryStatBox(
                value = if (card.streakDays > 0) "${card.streakDays}d" else "${card.freshnessPercent}%",
                label = if (card.streakDays > 0) "STREAK" else "FRESH",
                modifier = Modifier.weight(1f)
            )
        }

        // Top 3 Artists with share bars
        if (card.topArtists.isNotEmpty()) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "TOP ARTISTS",
                    color = colors.textMuted,
                    fontSize = 10.sp,
                    fontFamily = FontFamily.Monospace,
                    letterSpacing = 0.8.sp
                )
                card.topArtists.take(3).forEachIndexed { idx, artist ->
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${idx + 1}. ${artist.name}",
                                color = colors.primaryText,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = "${artist.plays} plays",
                                color = colors.secondaryText,
                                fontSize = 11.5.sp,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(5.dp)
                                .clip(CircleShape)
                                .background(colors.elevatedSurface)
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth((artist.sharePercent / 100f).coerceIn(0.08f, 1f))
                                    .height(5.dp)
                                    .clip(CircleShape)
                                    .background(if (idx == 0) colors.primaryAccent else colors.secondaryAccent)
                            )
                        }
                    }
                }
            }
        }

        // Musical DNA + Sources + Dopamine Vault row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(13.dp))
                    .background(colors.elevatedSurface.copy(alpha = 0.85f))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = "PEAK & APPS",
                    color = colors.textMuted,
                    fontSize = 9.5.sp,
                    fontFamily = FontFamily.Monospace
                )
                Text(
                    text = card.peakDaypart,
                    color = colors.primaryText,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1
                )
                val srcSummary = card.sources.take(2).joinToString(" · ") { "${it.name} ${it.percent}%" }
                if (srcSummary.isNotBlank()) {
                    Text(
                        text = srcSummary,
                        color = colors.secondaryText,
                        fontSize = 10.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(13.dp))
                    .background(colors.elevatedSurface.copy(alpha = 0.85f))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = "DOPAMINE VAULT",
                    color = colors.textMuted,
                    fontSize = 9.5.sp,
                    fontFamily = FontFamily.Monospace
                )
                Text(
                    text = "${card.freshnessPercent}% Fresh",
                    color = colors.success,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "${card.restingCount} resting track${if (card.restingCount == 1) "" else "s"}",
                    color = colors.secondaryText,
                    fontSize = 10.5.sp,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
private fun TelemetryStatBox(value: String, label: String, modifier: Modifier = Modifier) {
    val colors = LocalAdaptiveTheme.current
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(13.dp))
            .background(colors.elevatedSurface.copy(alpha = 0.86f))
            .border(0.75.dp, colors.border.copy(alpha = 0.35f), RoundedCornerShape(13.dp))
            .padding(vertical = 10.dp, horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Text(
            text = value,
            color = colors.primaryText,
            fontSize = 17.sp,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
        Text(
            text = label,
            color = colors.textMuted,
            fontSize = 9.5.sp,
            fontFamily = FontFamily.Monospace,
            letterSpacing = 0.7.sp
        )
    }
}

@Composable
internal fun NewsChartsRadarPanel(
    onOpenArtistRadar: () -> Unit,
    onRunIdolsBriefing: (List<String>) -> Unit,
    onPlayTrack: (PlaylistTrackInput) -> Unit,
    onAskChartAnalysis: (String, String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val colors = LocalAdaptiveTheme.current
    val radarState by ArtistRadarStore.state.collectAsState()

    var selectedCountry by remember { mutableStateOf("ke") }
    var selectedGenre by remember { mutableStateOf("") }
    var chartTitle by remember { mutableStateOf("Live Top Charts") }
    var entries by remember { mutableStateOf<List<LiveChartTrackItem>>(emptyList()) }
    var loadingCharts by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        ArtistRadarStore.load(context)
    }

    LaunchedEffect(selectedCountry, selectedGenre) {
        loadingCharts = true
        val fetched = withContext(Dispatchers.IO) {
            runCatching {
                val baseUrl = BackendEndpointManager.getActiveHttpBaseUrl(context).trimEnd('/')
                val gParam = if (selectedGenre.isNotBlank()) "&genre=${URLEncoder.encode(selectedGenre, "UTF-8")}" else ""
                val req = Request.Builder()
                    .url("$baseUrl/api/v1/music/charts?country=$selectedCountry$gParam&limit=5")
                    .get()
                    .build()
                liveChartHttpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@runCatching null
                    val root = JSONObject(resp.body?.string().orEmpty())
                    val arr = root.optJSONArray("entries") ?: return@runCatching (root.optString("chartName") to emptyList())
                    val list = buildList {
                        for (i in 0 until arr.length()) {
                            val e = arr.optJSONObject(i) ?: continue
                            add(
                                LiveChartTrackItem(
                                    rank = e.optInt("rank", i + 1),
                                    title = e.optString("title"),
                                    artist = e.optString("artist"),
                                    album = e.optString("album").takeIf { it.isNotBlank() },
                                    albumArtUrl = e.optString("albumArtUrl").takeIf { it.isNotBlank() && it != "null" },
                                    genre = e.optString("genre").takeIf { it.isNotBlank() },
                                    url = e.optString("url").takeIf { it.isNotBlank() && it != "null" }
                                )
                            )
                        }
                    }
                    root.optString("chartName", "Live Top Charts") to list
                }
            }.getOrNull()
        }
        loadingCharts = false
        if (fetched != null) {
            chartTitle = fetched.first.ifBlank { "Live Top Charts" }
            entries = fetched.second
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .animateContentSize(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Artist Radar Strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(colors.cardSurface.copy(alpha = 0.85f))
                .border(0.85.dp, colors.border.copy(alpha = 0.42f), RoundedCornerShape(16.dp))
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(CircleShape)
                    .background(colors.primaryAccent.copy(alpha = 0.16f))
                    .clickable(onClick = onOpenArtistRadar),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (radarState.alertsEnabled) Icons.Rounded.NotificationsActive else Icons.Rounded.NotificationsNone,
                    contentDescription = "Artist Radar",
                    tint = colors.primaryAccent,
                    modifier = Modifier.size(18.dp)
                )
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = if (radarState.followedArtists.isEmpty()) "Artist Radar · Follow Music Idols"
                    else "Artist Radar · ${radarState.followedArtists.take(3).joinToString(" · ")}",
                    color = colors.primaryText,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = if (radarState.followedArtists.isEmpty()) "Get news, tours & new release alerts for your favourite artists"
                    else if (radarState.alertsEnabled) "Alerts on · Tap Briefing for latest dated news & drops"
                    else "Tap Follow to turn on release alerts",
                    color = colors.secondaryText,
                    fontSize = 11.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (radarState.followedArtists.isNotEmpty()) {
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(colors.primaryAccent)
                        .clickable { onRunIdolsBriefing(radarState.followedArtists) }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = "Briefing",
                        color = adaptiveOnAccentColor(colors.primaryAccent),
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            } else {
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(colors.primaryAccent.copy(alpha = 0.16f))
                        .clickable(onClick = onOpenArtistRadar)
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Text("+ Follow", color = colors.primaryAccent, fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }

        // Real-Time Country + Genre Filter Pills
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            chartCountries.forEach { (code, label) ->
                val selected = selectedCountry == code
                val bg by animateColorAsState(
                    targetValue = if (selected) colors.primaryAccent.copy(alpha = 0.20f) else colors.cardSurface.copy(alpha = 0.72f),
                    animationSpec = tween(120),
                    label = "CountryPill"
                )
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(bg)
                        .border(1.dp, if (selected) colors.primaryAccent.copy(alpha = 0.65f) else colors.border.copy(alpha = 0.35f), CircleShape)
                        .clickable { selectedCountry = code }
                        .padding(horizontal = 11.dp, vertical = 6.dp)
                ) {
                    Text(
                        text = label,
                        color = if (selected) colors.primaryText else colors.secondaryText,
                        fontSize = 11.5.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            chartGenres.forEach { (key, label) ->
                val selected = selectedGenre == key
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(if (selected) colors.secondaryAccent.copy(alpha = 0.20f) else colors.elevatedSurface.copy(alpha = 0.55f))
                        .border(0.75.dp, if (selected) colors.secondaryAccent.copy(alpha = 0.60f) else colors.border.copy(alpha = 0.28f), CircleShape)
                        .clickable { selectedGenre = key }
                        .padding(horizontal = 10.dp, vertical = 5.dp)
                ) {
                    Text(
                        text = label,
                        color = if (selected) colors.primaryText else colors.textMuted,
                        fontSize = 11.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                    )
                }
            }
        }

        // Live Ranked Chart Board Card
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(colors.cardSurface.copy(alpha = 0.88f))
                .border(0.85.dp, colors.border.copy(alpha = 0.42f), RoundedCornerShape(18.dp))
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Rounded.Public, null, tint = colors.primaryAccent, modifier = Modifier.size(15.dp))
                    Text(
                        text = chartTitle,
                        color = colors.primaryText,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                val countryLabel = chartCountries.firstOrNull { it.first == selectedCountry }?.second ?: "Global"
                Text(
                    text = "Analyze",
                    color = colors.primaryAccent,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable { onAskChartAnalysis(countryLabel, selectedGenre) }
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }

            if (loadingCharts) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), color = colors.primaryAccent, strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text("Loading live rankings…", color = colors.secondaryText, fontSize = 12.sp)
                }
            } else if (entries.isEmpty()) {
                Text(
                    text = "No live ${selectedGenre.ifBlank { "chart" }} entries returned for this filter. Try All genres or ask Chat for a dated chart breakdown.",
                    color = colors.secondaryText,
                    fontSize = 12.sp,
                    lineHeight = 17.sp
                )
            } else {
                entries.forEach { item ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(colors.elevatedSurface.copy(alpha = 0.65f))
                            .clickable {
                                onPlayTrack(
                                    PlaylistTrackInput(
                                        title = item.title,
                                        artist = item.artist,
                                        album = item.album,
                                        album_art_url = item.albumArtUrl,
                                        genre = item.genre,
                                        providerLinks = listOfNotNull(item.url)
                                    )
                                )
                            }
                            .padding(horizontal = 9.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(9.dp)
                    ) {
                        Text(
                            text = "#${item.rank}",
                            color = if (item.rank <= 3) colors.primaryAccent else colors.textMuted,
                            fontSize = 12.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.width(24.dp)
                        )
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(colors.cardSurface),
                            contentAlignment = Alignment.Center
                        ) {
                            if (item.albumArtUrl.isNullOrBlank()) {
                                Icon(Icons.Rounded.MusicNote, null, tint = colors.primaryAccent, modifier = Modifier.size(18.dp))
                            } else {
                                AsyncImage(
                                    model = ImageRequest.Builder(context).data(item.albumArtUrl).size(114).build(),
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                            Text(
                                text = item.title,
                                color = colors.primaryText,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = item.artist,
                                color = colors.secondaryText,
                                fontSize = 11.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(32.dp)
                                .clip(CircleShape)
                                .background(colors.primaryAccent),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = "Play ${item.title}",
                                tint = adaptiveOnAccentColor(colors.primaryAccent),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun ArtistRadarModalSheet(
    suggestedArtists: List<String>,
    onDismiss: () -> Unit,
    onRunIdolsBriefing: (List<String>) -> Unit
) {
    val context = LocalContext.current
    val colors = LocalAdaptiveTheme.current
    val scope = rememberCoroutineScope()
    val radarState by ArtistRadarStore.state.collectAsState()
    var artistDraft by remember { mutableStateOf("") }
    var loadingUpdates by remember { mutableStateOf(false) }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        ArtistRadarStore.setAlertsEnabled(context, granted)
    }

    LaunchedEffect(Unit) {
        val loaded = ArtistRadarStore.load(context)
        if (loaded.followedArtists.isNotEmpty()) {
            loadingUpdates = true
            ArtistRadarStore.fetchUpdates(context, loaded.followedArtists)
            loadingUpdates = false
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = colors.elevatedSurface,
        contentColor = colors.primaryText,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text("Artist Radar", color = colors.primaryText, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                Text(
                    text = "Follow your music idols for dated news, new drops, and opt-in release notifications.",
                    color = colors.secondaryText,
                    fontSize = 12.5.sp
                )
            }

            // Add artist row
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = artistDraft,
                    onValueChange = { artistDraft = it.take(60) },
                    placeholder = { Text("Add an artist (e.g. Burna Boy, Sauti Sol…)", color = colors.secondaryText, fontSize = 13.sp) },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = colors.primaryText,
                        unfocusedTextColor = colors.primaryText,
                        focusedBorderColor = colors.primaryAccent,
                        unfocusedBorderColor = colors.border
                    )
                )
                Button(
                    onClick = {
                        val clean = artistDraft.trim()
                        if (clean.length >= 2) {
                            ArtistRadarStore.followArtist(context, clean)
                            artistDraft = ""
                            scope.launch {
                                loadingUpdates = true
                                ArtistRadarStore.fetchUpdates(context, ArtistRadarStore.state.value.followedArtists)
                                loadingUpdates = false
                            }
                        }
                    },
                    enabled = artistDraft.trim().length >= 2,
                    shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.primaryAccent,
                        contentColor = adaptiveOnAccentColor(colors.primaryAccent)
                    )
                ) {
                    Icon(Icons.Rounded.Add, null, modifier = Modifier.size(18.dp))
                }
            }

            // Opt-in notification toggle
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(colors.cardSurface.copy(alpha = 0.80f))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Release & drop notifications", color = colors.primaryText, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                    Text("Notify me when a followed artist drops new music", color = colors.secondaryText, fontSize = 11.5.sp)
                }
                Switch(
                    checked = radarState.alertsEnabled,
                    onCheckedChange = { wantOn ->
                        if (wantOn && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                            val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                                PackageManager.PERMISSION_GRANTED
                            if (granted) ArtistRadarStore.setAlertsEnabled(context, true)
                            else notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            ArtistRadarStore.setAlertsEnabled(context, wantOn)
                        }
                    },
                    colors = SwitchDefaults.colors(checkedTrackColor = colors.primaryAccent)
                )
            }

            // Followed artists chips
            if (radarState.followedArtists.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("FOLLOWING (${radarState.followedArtists.size})", color = colors.textMuted, fontSize = 10.5.sp, fontFamily = FontFamily.Monospace)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        radarState.followedArtists.forEach { artist ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(colors.primaryAccent.copy(alpha = 0.16f))
                                    .border(1.dp, colors.primaryAccent.copy(alpha = 0.45f), CircleShape)
                                    .clickable { ArtistRadarStore.unfollowArtist(context, artist) }
                                    .padding(horizontal = 11.dp, vertical = 6.dp)
                            ) {
                                Text(artist, color = colors.primaryText, fontSize = 12.5.sp, fontWeight = FontWeight.Medium)
                                Icon(Icons.Rounded.Close, "Unfollow $artist", tint = colors.secondaryText, modifier = Modifier.size(14.dp))
                            }
                        }
                    }
                }
            }

            // Suggested from your TuneMind listening
            val unfollowedSuggestions = suggestedArtists
                .filter { s -> s.isNotBlank() && radarState.followedArtists.none { it.equals(s, ignoreCase = true) } }
                .take(6)
            if (unfollowedSuggestions.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("FROM YOUR LISTENING", color = colors.textMuted, fontSize = 10.5.sp, fontFamily = FontFamily.Monospace)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                        verticalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        unfollowedSuggestions.forEach { artist ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(colors.cardSurface)
                                    .border(0.75.dp, colors.border.copy(alpha = 0.45f), CircleShape)
                                    .clickable {
                                        ArtistRadarStore.followArtist(context, artist)
                                        scope.launch {
                                            loadingUpdates = true
                                            ArtistRadarStore.fetchUpdates(context, ArtistRadarStore.state.value.followedArtists)
                                            loadingUpdates = false
                                        }
                                    }
                                    .padding(horizontal = 11.dp, vertical = 6.dp)
                            ) {
                                Icon(Icons.Rounded.Add, null, tint = colors.primaryAccent, modifier = Modifier.size(14.dp))
                                Text(artist, color = colors.primaryText, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }

            // Latest Verified Releases from followed artists
            if (loadingUpdates) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    CircularProgressIndicator(modifier = Modifier.size(15.dp), color = colors.primaryAccent, strokeWidth = 2.dp)
                    Text("Checking latest releases…", color = colors.secondaryText, fontSize = 12.sp)
                }
            } else if (radarState.updates.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("LATEST CATALOG RELEASES", color = colors.textMuted, fontSize = 10.5.sp, fontFamily = FontFamily.Monospace)
                    radarState.updates.forEach { upd ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(colors.cardSurface.copy(alpha = 0.80f))
                                .padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(40.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(colors.elevatedSurface),
                                contentAlignment = Alignment.Center
                            ) {
                                if (upd.coverUrl.isNullOrBlank()) {
                                    Icon(Icons.Rounded.MusicNote, null, tint = colors.primaryAccent, modifier = Modifier.size(18.dp))
                                } else {
                                    AsyncImage(
                                        model = upd.coverUrl,
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(upd.latestTitle, color = colors.primaryText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text("${upd.artist} · ${upd.releaseDate}", color = colors.secondaryText, fontSize = 11.5.sp)
                            }
                            if (upd.isRecentDrop) {
                                Text("NEW", color = colors.success, fontSize = 10.sp, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }

            if (radarState.followedArtists.isNotEmpty()) {
                Button(
                    onClick = {
                        onDismiss()
                        onRunIdolsBriefing(radarState.followedArtists)
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.primaryAccent,
                        contentColor = adaptiveOnAccentColor(colors.primaryAccent)
                    )
                ) {
                    Icon(Icons.Rounded.AutoAwesome, null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Run Full Idols News & Drops Briefing", fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}
