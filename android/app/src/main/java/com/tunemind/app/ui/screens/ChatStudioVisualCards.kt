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
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Newspaper
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.NotificationsNone
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Verified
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
import com.tunemind.app.domain.model.TrackIdentityResolver
import com.tunemind.app.domain.network.BackendEndpointManager
import com.tunemind.app.domain.voice.ArtistRadarStore
import com.tunemind.app.domain.voice.ChatIdolPulseCard
import com.tunemind.app.domain.voice.ChatListeningLifeCard
import com.tunemind.app.domain.voice.ChatNewsWireCard
import com.tunemind.app.domain.voice.ChatVerifiedSource
import com.tunemind.app.provider.RecordingLinks
import com.tunemind.app.ui.theme.LocalAdaptiveTheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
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

private enum class NewsDeskTab(val label: String) {
    WIRE("Breaking Wire"),
    IDOLS("My Idols"),
    CHARTS("Live Charts")
}

private fun newsCategoryAccent(category: String, primary: Color, secondary: Color): Color = when (category.uppercase()) {
    "NEW DROP", "NEW SINGLE", "NEW ALBUM" -> primary
    "TOUR ALERT", "ON TOUR" -> Color(0xFF38BDF8)
    "CHART MOVER", "TRENDING" -> Color(0xFF34D399)
    "COLLAB" -> Color(0xFFC084FC)
    else -> secondary
}

@Composable
internal fun NewsChartsRadarPanel(
    onOpenArtistRadar: () -> Unit,
    onRunIdolsBriefing: (List<String>) -> Unit,
    onRunSixtySecondBrief: () -> Unit = {},
    onPlayTrack: (PlaylistTrackInput) -> Unit,
    onAskChartAnalysis: (String, String) -> Unit,
    onAskAboutHeadline: (String) -> Unit = {},
    observedTrackKeys: Set<String> = emptySet(),
    artistPlayCounts: Map<String, Int> = emptyMap(),
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val colors = LocalAdaptiveTheme.current
    val radarState by ArtistRadarStore.state.collectAsState()

    var activeTab by remember { mutableStateOf(NewsDeskTab.WIRE) }
    var selectedCountry by remember { mutableStateOf("ke") }
    var selectedGenre by remember { mutableStateOf("") }
    var chartTitle by remember { mutableStateOf("Live Top Charts") }
    var entries by remember { mutableStateOf<List<LiveChartTrackItem>>(emptyList()) }
    var loadingCharts by remember { mutableStateOf(false) }

    var wireCards by remember { mutableStateOf<List<ChatNewsWireCard>>(emptyList()) }
    var loadingWire by remember { mutableStateOf(false) }

    var idolCards by remember { mutableStateOf<List<ChatIdolPulseCard>>(emptyList()) }
    var loadingIdols by remember { mutableStateOf(false) }

    var activeSourcesSheet by remember { mutableStateOf<List<ChatVerifiedSource>?>(null) }

    val todayLabel = remember {
        SimpleDateFormat("MMM d", Locale.US).format(Date())
    }

    LaunchedEffect(Unit) {
        ArtistRadarStore.load(context)
    }

    // Load Breaking Wire cards when Breaking Wire tab is active
    LaunchedEffect(activeTab, selectedCountry, radarState.followedArtists) {
        if (activeTab != NewsDeskTab.WIRE) return@LaunchedEffect
        loadingWire = true
        val fetched = withContext(Dispatchers.IO) {
            runCatching {
                val baseUrl = BackendEndpointManager.getActiveHttpBaseUrl(context).trimEnd('/')
                val artistsParam = if (radarState.followedArtists.isNotEmpty()) {
                    "&artists=${URLEncoder.encode(radarState.followedArtists.take(5).joinToString(","), "UTF-8")}"
                } else ""
                val req = Request.Builder()
                    .url("$baseUrl/api/v1/music/news-wire?region=$selectedCountry$artistsParam&limit=3")
                    .get()
                    .build()
                liveChartHttpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@runCatching emptyList<ChatNewsWireCard>()
                    val root = JSONObject(resp.body?.string().orEmpty())
                    val arr = root.optJSONArray("cards") ?: return@runCatching emptyList<ChatNewsWireCard>()
                    buildList {
                        for (i in 0 until arr.length()) {
                            val o = arr.optJSONObject(i) ?: continue
                            val headline = o.optString("headline", "").trim()
                            if (headline.isBlank()) continue
                            val srcs = buildList {
                                val sArr = o.optJSONArray("sources")
                                if (sArr != null) {
                                    for (j in 0 until sArr.length()) {
                                        val so = sArr.optJSONObject(j) ?: continue
                                        val u = so.optString("url", "").trim()
                                        if (u.isBlank()) continue
                                        val d = so.optString("domain", "").ifBlank { RecordingLinks.safeHost(u) ?: "source" }
                                        add(ChatVerifiedSource(so.optString("title", "").ifBlank { d }, d, u))
                                    }
                                }
                            }
                            add(
                                ChatNewsWireCard(
                                    id = o.optString("id", "live_wire_$i"),
                                    category = o.optString("category", "INDUSTRY").ifBlank { "INDUSTRY" },
                                    publishedDate = o.optString("published_date", todayLabel).ifBlank { todayLabel },
                                    headline = headline,
                                    takeaway = o.optString("takeaway", "").trim(),
                                    fullBrief = o.optString("full_brief", "").takeIf { it.isNotBlank() && it != "null" },
                                    sourceName = o.optString("source_name", "Music Wire"),
                                    sourceUrl = o.optString("source_url", "").takeIf { it.isNotBlank() && it != "null" },
                                    sourceCount = o.optInt("source_count", srcs.size.coerceAtLeast(1)),
                                    sources = srcs
                                )
                            )
                        }
                    }
                }
            }.getOrDefault(emptyList())
        }
        loadingWire = false
        if (fetched.isNotEmpty()) wireCards = fetched
    }

    // Load Idol Pulse preview cards when My Idols tab is active
    LaunchedEffect(activeTab, radarState.followedArtists) {
        if (activeTab != NewsDeskTab.IDOLS) return@LaunchedEffect
        val targets = radarState.followedArtists.ifEmpty {
            artistPlayCounts.entries.sortedByDescending { it.value }.take(3).map { e ->
                e.key.split(" ").joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }
            }
        }
        if (targets.isEmpty()) {
            idolCards = emptyList()
            return@LaunchedEffect
        }
        loadingIdols = true
        val fetched = withContext(Dispatchers.IO) {
            runCatching {
                val baseUrl = BackendEndpointManager.getActiveHttpBaseUrl(context).trimEnd('/')
                val q = URLEncoder.encode(targets.take(4).joinToString(","), "UTF-8")
                val req = Request.Builder()
                    .url("$baseUrl/api/v1/music/idol-pulse?artists=$q")
                    .get()
                    .build()
                liveChartHttpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@runCatching emptyList<ChatIdolPulseCard>()
                    val root = JSONObject(resp.body?.string().orEmpty())
                    val arr = root.optJSONArray("cards") ?: return@runCatching emptyList<ChatIdolPulseCard>()
                    buildList {
                        for (i in 0 until arr.length()) {
                            val o = arr.optJSONObject(i) ?: continue
                            val artist = o.optString("artist", "").trim()
                            if (artist.isBlank()) continue
                            val localPlays = artistPlayCounts[artist.lowercase()] ?: 0
                            val personalHook = if (localPlays > 0) "You played $artist ${localPlays}× in TuneMind" else null
                            add(
                                ChatIdolPulseCard(
                                    artist = artist,
                                    artistImageUrl = o.optString("artist_image_url", "").takeIf { it.isNotBlank() && it != "null" },
                                    statusBadge = o.optString("status_badge", "TRENDING").ifBlank { "TRENDING" },
                                    headline = o.optString("headline", "").trim(),
                                    headlineDate = o.optString("headline_date", "").takeIf { it.isNotBlank() && it != "null" },
                                    latestDropTitle = o.optString("latest_drop_title", "").takeIf { it.isNotBlank() && it != "null" },
                                    latestDropDate = o.optString("latest_drop_date", "").takeIf { it.isNotBlank() && it != "null" },
                                    latestDropCoverUrl = o.optString("latest_drop_cover_url", "").takeIf { it.isNotBlank() && it != "null" },
                                    latestDropLink = o.optString("latest_drop_link", "").takeIf { it.isNotBlank() && it != "null" },
                                    latestDropPreviewUrl = o.optString("latest_drop_preview_url", "").takeIf { it.isNotBlank() && it != "null" },
                                    personalPlays = localPlays,
                                    personalHook = personalHook,
                                    sourceName = o.optString("source_name", "").takeIf { it.isNotBlank() && it != "null" },
                                    sourceUrl = o.optString("source_url", "").takeIf { it.isNotBlank() && it != "null" }
                                )
                            )
                        }
                    }
                }
            }.getOrDefault(emptyList())
        }
        loadingIdols = false
        idolCards = fetched
    }

    // Load Live Charts when Live Charts tab is active
    LaunchedEffect(activeTab, selectedCountry, selectedGenre) {
        if (activeTab != NewsDeskTab.CHARTS) return@LaunchedEffect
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
        // Stitch 3-Pill News Desk Switcher: Breaking Wire · My Idols · Live Charts
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(CircleShape)
                .background(colors.cardSurface.copy(alpha = 0.88f))
                .border(0.85.dp, colors.border.copy(alpha = 0.42f), CircleShape)
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            NewsDeskTab.entries.forEach { tab ->
                val selected = activeTab == tab
                val bg by animateColorAsState(
                    targetValue = if (selected) colors.primaryAccent else Color.Transparent,
                    animationSpec = tween(140),
                    label = "NewsDeskTabBg"
                )
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(CircleShape)
                        .background(bg)
                        .clickable { activeTab = tab }
                        .padding(vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = tab.label,
                        color = if (selected) adaptiveOnAccentColor(colors.primaryAccent) else colors.secondaryText,
                        fontSize = 12.sp,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        when (activeTab) {
            NewsDeskTab.WIRE -> {
                // Stitch Screen 8: One-tap Today's 60s Music Brief Banner
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(colors.primaryAccent.copy(alpha = 0.13f))
                        .border(1.dp, colors.primaryAccent.copy(alpha = 0.48f), RoundedCornerShape(18.dp))
                        .clickable(onClick = onRunSixtySecondBrief)
                        .padding(horizontal = 13.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(colors.primaryAccent),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Bolt,
                            contentDescription = null,
                            tint = adaptiveOnAccentColor(colors.primaryAccent),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Today’s 60s Music Brief",
                            color = colors.primaryText,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Top headline · Biggest mover · Your idols",
                            color = colors.secondaryText,
                            fontSize = 11.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(colors.primaryAccent)
                            .padding(horizontal = 11.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = "Run",
                            color = adaptiveOnAccentColor(colors.primaryAccent),
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                // Live Breaking Wire Preview Cards
                if (loadingWire && wireCards.isEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 14.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), color = colors.primaryAccent, strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text("Tuning into live music wire…", color = colors.secondaryText, fontSize = 12.sp)
                    }
                } else if (wireCards.isNotEmpty()) {
                    ChatBreakingWireCardStack(
                        cards = wireCards,
                        onPlayTrack = onPlayTrack,
                        onOpenSources = { activeSourcesSheet = it },
                        onAskFollowUp = onAskAboutHeadline
                    )
                }
            }

            NewsDeskTab.IDOLS -> {
                // Stitch Screen 9: Compact Artist Radar Avatar Strip
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(colors.cardSurface.copy(alpha = 0.88f))
                        .border(0.85.dp, colors.border.copy(alpha = 0.42f), RoundedCornerShape(16.dp))
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(9.dp)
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
                            contentDescription = "Artist Radar Alerts",
                            tint = colors.primaryAccent,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = if (radarState.followedArtists.isEmpty()) "Follow Your Music Idols"
                            else radarState.followedArtists.take(3).joinToString(" · "),
                            color = colors.primaryText,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (radarState.alertsEnabled) "Alerts ON · Drops, tours & wire buzz"
                            else "Tap + Follow to track releases & alerts",
                            color = colors.secondaryText,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(colors.elevatedSurface)
                            .border(0.8.dp, colors.border.copy(alpha = 0.45f), CircleShape)
                            .clickable(onClick = onOpenArtistRadar)
                            .padding(horizontal = 9.dp, vertical = 6.dp)
                    ) {
                        Text("+ Follow", color = colors.primaryText, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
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
                                text = "Pulse",
                                color = adaptiveOnAccentColor(colors.primaryAccent),
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                if (loadingIdols && idolCards.isEmpty()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 14.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), color = colors.primaryAccent, strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text("Checking idol drops & headlines…", color = colors.secondaryText, fontSize = 12.sp)
                    }
                } else if (idolCards.isNotEmpty()) {
                    ChatIdolPulseCardStack(
                        cards = idolCards,
                        onPlayTrack = onPlayTrack,
                        onOpenSources = { activeSourcesSheet = it }
                    )
                } else {
                    Text(
                        text = "Follow your favourite artists above to unlock live Idol Pulse cards with drops, headlines, and your personal play counts.",
                        color = colors.secondaryText,
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                }
            }

            NewsDeskTab.CHARTS -> {
                // Stitch Screen 10: Country × Genre Filter Bar + Live Charts & Vault Match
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
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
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
                            Text(
                                text = "Deezer & Apple Music Charts · Updated $todayLabel",
                                color = colors.textMuted,
                                fontSize = 10.5.sp,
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
                            val trackKey = TrackIdentityResolver.buildNormalizedMatchKey(item.title, item.artist)
                            val inVault = trackKey in observedTrackKeys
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
                                    fontSize = if (item.rank <= 3) 13.sp else 12.sp,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.width(26.dp)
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
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Text(
                                            text = item.title,
                                            color = colors.primaryText,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f, fill = false)
                                        )
                                        if (inVault) {
                                            Box(
                                                modifier = Modifier
                                                    .clip(CircleShape)
                                                    .background(colors.primaryAccent.copy(alpha = 0.16f))
                                                    .padding(horizontal = 6.dp, vertical = 1.dp)
                                            ) {
                                                Text(
                                                    text = "In Your Vault",
                                                    color = colors.primaryAccent,
                                                    fontSize = 9.5.sp,
                                                    fontWeight = FontWeight.Bold
                                                )
                                            }
                                        }
                                    }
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
    }

    activeSourcesSheet?.let { sources ->
        VerifiedSourcesModalSheet(
            sources = sources,
            onDismiss = { activeSourcesSheet = null }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ChatBreakingWireCardStack(
    cards: List<ChatNewsWireCard>,
    onPlayTrack: (PlaylistTrackInput) -> Unit,
    onOpenSources: (List<ChatVerifiedSource>) -> Unit,
    onAskFollowUp: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val colors = LocalAdaptiveTheme.current
    var readingCard by remember { mutableStateOf<ChatNewsWireCard?>(null) }

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        cards.forEach { card ->
            val catColor = newsCategoryAccent(card.category, colors.primaryAccent, colors.secondaryAccent)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(colors.cardSurface.copy(alpha = 0.90f))
                    .border(0.85.dp, colors.border.copy(alpha = 0.45f), RoundedCornerShape(18.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Top Row: Category Pill + Date + Outlet
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(catColor.copy(alpha = 0.16f))
                                .padding(horizontal = 8.dp, vertical = 3.dp)
                        ) {
                            Text(
                                text = card.category,
                                color = catColor,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 0.6.sp
                            )
                        }
                        Text(
                            text = card.publishedDate,
                            color = colors.textMuted,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    Text(
                        text = card.sourceName,
                        color = colors.textMuted,
                        fontSize = 10.5.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // Punchy Headline
                Text(
                    text = card.headline,
                    color = colors.primaryText,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    lineHeight = 20.sp,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )

                // Crisp 1-line Takeaway
                if (card.takeaway.isNotBlank()) {
                    Text(
                        text = card.takeaway,
                        color = colors.secondaryText,
                        fontSize = 12.5.sp,
                        lineHeight = 18.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // Personal TuneMind Hook (if artist is in user's listening life)
                card.personalHook?.takeIf { it.isNotBlank() }?.let { hook ->
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(colors.primaryAccent.copy(alpha = 0.13f))
                            .padding(horizontal = 9.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(Icons.Rounded.AutoAwesome, null, tint = colors.primaryAccent, modifier = Modifier.size(12.dp))
                        Text(text = hook, color = colors.primaryAccent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                    }
                }

                // Optional Inline Playable Track Pill
                card.relatedTrack?.let { track ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(colors.elevatedSurface.copy(alpha = 0.78f))
                            .clickable { onPlayTrack(track) }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(9.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(colors.cardSurface),
                            contentAlignment = Alignment.Center
                        ) {
                            if (track.album_art_url.isNullOrBlank()) {
                                Icon(Icons.Rounded.MusicNote, null, tint = colors.primaryAccent, modifier = Modifier.size(16.dp))
                            } else {
                                AsyncImage(
                                    model = ImageRequest.Builder(context).data(track.album_art_url).size(96).build(),
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = track.title,
                                color = colors.primaryText,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = track.artist,
                                color = colors.secondaryText,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(colors.primaryAccent),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = "Play ${track.title}",
                                tint = adaptiveOnAccentColor(colors.primaryAccent),
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }

                // Quiet Footer: Read full brief + discreet Sources pill
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Read full brief",
                        color = colors.primaryAccent,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable { readingCard = card }
                            .padding(vertical = 3.dp, horizontal = 2.dp)
                    )

                    val cardSources = card.sources.ifEmpty {
                        card.sourceUrl?.let { url ->
                            listOf(ChatVerifiedSource(card.sourceName, RecordingLinks.safeHost(url) ?: card.sourceName, url))
                        }.orEmpty()
                    }
                    if (cardSources.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(colors.elevatedSurface.copy(alpha = 0.72f))
                                .border(0.75.dp, colors.border.copy(alpha = 0.35f), CircleShape)
                                .clickable { onOpenSources(cardSources) }
                                .padding(horizontal = 9.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = "${cardSources.size} ${if (cardSources.size == 1) "source" else "sources"}",
                                color = colors.secondaryText,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            }
        }
    }

    readingCard?.let { card ->
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val uriHandler = LocalUriHandler.current
        ModalBottomSheet(
            onDismissRequest = { readingCard = null },
            sheetState = sheetState,
            containerColor = colors.elevatedSurface,
            contentColor = colors.primaryText
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 18.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    val catColor = newsCategoryAccent(card.category, colors.primaryAccent, colors.secondaryAccent)
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(catColor.copy(alpha = 0.16f))
                            .padding(horizontal = 8.dp, vertical = 3.dp)
                    ) {
                        Text(card.category, color = catColor, fontSize = 10.5.sp, fontWeight = FontWeight.Bold)
                    }
                    Text("${card.publishedDate} · ${card.sourceName}", color = colors.textMuted, fontSize = 12.sp)
                }
                Text(
                    text = card.headline,
                    color = colors.primaryText,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    lineHeight = 24.sp
                )
                Text(
                    text = card.fullBrief?.takeIf { it.isNotBlank() } ?: card.takeaway,
                    color = colors.secondaryText,
                    fontSize = 14.sp,
                    lineHeight = 21.sp
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Button(
                        onClick = {
                            val prompt = "Give me the deeper music context behind: \"${card.headline}\""
                            readingCard = null
                            onAskFollowUp(prompt)
                        },
                        modifier = Modifier.weight(1f),
                        shape = RoundedCornerShape(12.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.primaryAccent,
                            contentColor = adaptiveOnAccentColor(colors.primaryAccent)
                        )
                    ) {
                        Text("Ask TuneMind AI", fontWeight = FontWeight.SemiBold)
                    }
                    card.sourceUrl?.takeIf { RecordingLinks.safeHost(it) != null }?.let { url ->
                        Button(
                            onClick = { runCatching { uriHandler.openUri(url) } },
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = colors.cardSurface,
                                contentColor = colors.primaryText
                            )
                        ) {
                            Icon(Icons.Rounded.OpenInNew, null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(5.dp))
                            Text("Read", fontWeight = FontWeight.Medium)
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
            }
        }
    }
}

@Composable
internal fun ChatIdolPulseCardStack(
    cards: List<ChatIdolPulseCard>,
    onPlayTrack: (PlaylistTrackInput) -> Unit,
    onOpenSources: (List<ChatVerifiedSource>) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val colors = LocalAdaptiveTheme.current

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        cards.forEach { idol ->
            val badgeColor = newsCategoryAccent(idol.statusBadge, colors.primaryAccent, colors.secondaryAccent)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(18.dp))
                    .background(colors.cardSurface.copy(alpha = 0.90f))
                    .border(0.85.dp, colors.border.copy(alpha = 0.45f), RoundedCornerShape(18.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                // Header: Avatar + Artist Name + Status Pill
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(colors.elevatedSurface),
                        contentAlignment = Alignment.Center
                    ) {
                        if (idol.artistImageUrl.isNullOrBlank()) {
                            Icon(Icons.Rounded.Person, null, tint = colors.primaryAccent, modifier = Modifier.size(20.dp))
                        } else {
                            AsyncImage(
                                model = ImageRequest.Builder(context).data(idol.artistImageUrl).size(120).build(),
                                contentDescription = idol.artist,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = idol.artist,
                            color = colors.primaryText,
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        idol.headlineDate?.let { date ->
                            Text(text = date, color = colors.textMuted, fontSize = 11.sp)
                        }
                    }
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(badgeColor.copy(alpha = 0.16f))
                            .padding(horizontal = 9.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = idol.statusBadge,
                            color = badgeColor,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.5.sp
                        )
                    }
                }

                // 1-Line Dated Headline
                if (idol.headline.isNotBlank()) {
                    Text(
                        text = idol.headline,
                        color = colors.primaryText.copy(alpha = 0.94f),
                        fontSize = 13.sp,
                        lineHeight = 18.5.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // Latest Drop Mini-Row with Album Art + Play
                if (!idol.latestDropTitle.isNullOrBlank()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(colors.elevatedSurface.copy(alpha = 0.78f))
                            .clickable {
                                onPlayTrack(
                                    PlaylistTrackInput(
                                        title = idol.latestDropTitle,
                                        artist = idol.artist,
                                        album_art_url = idol.latestDropCoverUrl,
                                        preview_url = idol.latestDropPreviewUrl,
                                        providerLinks = listOfNotNull(idol.latestDropLink)
                                    )
                                )
                            }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(9.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(colors.cardSurface),
                            contentAlignment = Alignment.Center
                        ) {
                            if (idol.latestDropCoverUrl.isNullOrBlank()) {
                                Icon(Icons.Rounded.MusicNote, null, tint = colors.primaryAccent, modifier = Modifier.size(17.dp))
                            } else {
                                AsyncImage(
                                    model = ImageRequest.Builder(context).data(idol.latestDropCoverUrl).size(108).build(),
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = idol.latestDropTitle,
                                color = colors.primaryText,
                                fontSize = 12.5.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "Latest release · ${idol.latestDropDate ?: "Catalog"}",
                                color = colors.secondaryText,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                                .background(colors.primaryAccent),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = "Play ${idol.latestDropTitle}",
                                tint = adaptiveOnAccentColor(colors.primaryAccent),
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }

                // Bottom Row: Personal TuneMind Listening Hook + Discreet Source
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (!idol.personalHook.isNullOrBlank()) {
                        Row(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(colors.primaryAccent.copy(alpha = 0.14f))
                                .padding(horizontal = 9.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(Icons.Rounded.AutoAwesome, null, tint = colors.primaryAccent, modifier = Modifier.size(12.dp))
                            Text(
                                text = idol.personalHook,
                                color = colors.primaryAccent,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    } else {
                        Spacer(Modifier.width(1.dp))
                    }

                    idol.sourceUrl?.takeIf { RecordingLinks.safeHost(it) != null }?.let { url ->
                        val domain = RecordingLinks.safeHost(url) ?: idol.sourceName ?: "Source"
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(colors.elevatedSurface.copy(alpha = 0.72f))
                                .border(0.75.dp, colors.border.copy(alpha = 0.35f), CircleShape)
                                .clickable {
                                    onOpenSources(
                                        listOf(ChatVerifiedSource("${idol.artist} · ${idol.sourceName ?: domain}", domain, url))
                                    )
                                }
                                .padding(horizontal = 9.dp, vertical = 4.dp)
                        ) {
                            Text(
                                text = idol.sourceName ?: "1 source",
                                color = colors.secondaryText,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun VerifiedSourcesModalSheet(
    sources: List<ChatVerifiedSource>,
    onDismiss: () -> Unit
) {
    val colors = LocalAdaptiveTheme.current
    val uriHandler = LocalUriHandler.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.elevatedSurface,
        contentColor = colors.primaryText
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 18.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(Icons.Rounded.Verified, null, tint = colors.primaryAccent, modifier = Modifier.size(18.dp))
                Text(
                    text = "Verified Sources (${sources.size})",
                    color = colors.primaryText,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            sources.forEach { src ->
                val safeHost = RecordingLinks.safeHost(src.url) ?: src.domain
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.cardSurface)
                        .border(0.8.dp, colors.border.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
                        .clickable {
                            if (RecordingLinks.safeHost(src.url) != null) {
                                runCatching { uriHandler.openUri(src.url) }
                            }
                        }
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(Icons.Rounded.Newspaper, null, tint = colors.primaryAccent, modifier = Modifier.size(16.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = src.title,
                            color = colors.primaryText,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = safeHost,
                            color = colors.textMuted,
                            fontSize = 11.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Icon(Icons.Rounded.OpenInNew, null, tint = colors.secondaryText, modifier = Modifier.size(16.dp))
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

private data class LiveArtistSearchHit(
    val id: String,
    val name: String,
    val imageUrl: String?,
    val albumsCount: Int
)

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
    var searchingArtists by remember { mutableStateOf(false) }
    var searchHits by remember { mutableStateOf<List<LiveArtistSearchHit>>(emptyList()) }
    var idolProfiles by remember { mutableStateOf<List<ChatIdolPulseCard>>(emptyList()) }
    var loadingProfiles by remember { mutableStateOf(false) }

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        ArtistRadarStore.setAlertsEnabled(context, granted)
    }

    suspend fun refreshIdolProfiles(artists: List<String>) {
        if (artists.isEmpty()) {
            idolProfiles = emptyList()
            return
        }
        loadingProfiles = true
        val fetched = withContext(Dispatchers.IO) {
            runCatching {
                val baseUrl = BackendEndpointManager.getActiveHttpBaseUrl(context).trimEnd('/')
                val q = URLEncoder.encode(artists.take(5).joinToString(","), "UTF-8")
                val req = Request.Builder()
                    .url("$baseUrl/api/v1/music/idol-pulse?artists=$q")
                    .get()
                    .build()
                liveChartHttpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@runCatching emptyList<ChatIdolPulseCard>()
                    val root = JSONObject(resp.body?.string().orEmpty())
                    val arr = root.optJSONArray("cards") ?: return@runCatching emptyList<ChatIdolPulseCard>()
                    buildList {
                        for (i in 0 until arr.length()) {
                            val o = arr.optJSONObject(i) ?: continue
                            val name = o.optString("artist", "").trim()
                            if (name.isBlank()) continue
                            add(
                                ChatIdolPulseCard(
                                    artist = name,
                                    artistImageUrl = o.optString("artist_image_url", "").takeIf { it.isNotBlank() && it != "null" },
                                    statusBadge = o.optString("status_badge", "TRENDING").ifBlank { "TRENDING" },
                                    headline = o.optString("headline", "").trim(),
                                    headlineDate = o.optString("headline_date", "").takeIf { it.isNotBlank() && it != "null" },
                                    latestDropTitle = o.optString("latest_drop_title", "").takeIf { it.isNotBlank() && it != "null" },
                                    latestDropDate = o.optString("latest_drop_date", "").takeIf { it.isNotBlank() && it != "null" },
                                    latestDropCoverUrl = o.optString("latest_drop_cover_url", "").takeIf { it.isNotBlank() && it != "null" },
                                    latestDropLink = o.optString("latest_drop_link", "").takeIf { it.isNotBlank() && it != "null" },
                                    sourceName = o.optString("source_name", "").takeIf { it.isNotBlank() && it != "null" }
                                )
                            )
                        }
                    }
                }
            }.getOrDefault(emptyList())
        }
        loadingProfiles = false
        idolProfiles = fetched
    }

    LaunchedEffect(Unit) {
        val loaded = ArtistRadarStore.load(context)
        if (loaded.followedArtists.isNotEmpty()) {
            refreshIdolProfiles(loaded.followedArtists)
            ArtistRadarStore.fetchUpdates(context, loaded.followedArtists)
        }
    }

    // Live 280ms debounced typeahead artist search
    LaunchedEffect(artistDraft) {
        val q = artistDraft.trim()
        if (q.length < 2) {
            searchHits = emptyList()
            searchingArtists = false
            return@LaunchedEffect
        }
        searchingArtists = true
        delay(280L)
        val hits = withContext(Dispatchers.IO) {
            runCatching {
                val baseUrl = BackendEndpointManager.getActiveHttpBaseUrl(context).trimEnd('/')
                val req = Request.Builder()
                    .url("$baseUrl/api/v1/music/artist-search?q=${URLEncoder.encode(q, "UTF-8")}")
                    .get()
                    .build()
                liveChartHttpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@runCatching emptyList<LiveArtistSearchHit>()
                    val root = JSONObject(resp.body?.string().orEmpty())
                    val arr = root.optJSONArray("artists") ?: return@runCatching emptyList<LiveArtistSearchHit>()
                    buildList {
                        for (i in 0 until arr.length()) {
                            val o = arr.optJSONObject(i) ?: continue
                            val name = o.optString("name", "").trim()
                            if (name.isBlank()) continue
                            add(
                                LiveArtistSearchHit(
                                    id = o.optString("id", name),
                                    name = name,
                                    imageUrl = o.optString("imageUrl", "").takeIf { it.isNotBlank() && it != "null" },
                                    albumsCount = o.optInt("albumsCount", 0)
                                )
                            )
                        }
                    }
                }
            }.getOrDefault(emptyList())
        }
        searchingArtists = false
        searchHits = hits
    }

    fun followAndRefresh(name: String) {
        val clean = name.trim()
        if (clean.length < 2) return
        ArtistRadarStore.followArtist(context, clean)
        artistDraft = ""
        searchHits = emptyList()
        scope.launch {
            val updatedList = ArtistRadarStore.state.value.followedArtists
            refreshIdolProfiles(updatedList)
            ArtistRadarStore.fetchUpdates(context, updatedList)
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
            // Compact Music-Profile Header with inline Alerts toggle pill
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text("Artist Radar", color = colors.primaryText, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(
                            if (radarState.alertsEnabled) colors.primaryAccent.copy(alpha = 0.16f)
                            else colors.cardSurface
                        )
                        .border(
                            0.8.dp,
                            if (radarState.alertsEnabled) colors.primaryAccent.copy(alpha = 0.55f)
                            else colors.border.copy(alpha = 0.4f),
                            CircleShape
                        )
                        .clickable {
                            val wantOn = !radarState.alertsEnabled
                            if (wantOn && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                                    PackageManager.PERMISSION_GRANTED
                                if (granted) ArtistRadarStore.setAlertsEnabled(context, true)
                                else notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                ArtistRadarStore.setAlertsEnabled(context, wantOn)
                            }
                        }
                        .padding(horizontal = 11.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = if (radarState.alertsEnabled) Icons.Rounded.NotificationsActive else Icons.Rounded.NotificationsNone,
                        contentDescription = "Alerts",
                        tint = if (radarState.alertsEnabled) colors.primaryAccent else colors.secondaryText,
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = if (radarState.alertsEnabled) "Alerts ON" else "Alerts",
                        color = if (radarState.alertsEnabled) colors.primaryAccent else colors.secondaryText,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            // Live Typeahead Search Input
            OutlinedTextField(
                value = artistDraft,
                onValueChange = { artistDraft = it.take(60) },
                placeholder = { Text("Search artists to follow (e.g. Bien, Burna Boy…)", color = colors.textMuted, fontSize = 13.sp) },
                leadingIcon = {
                    if (searchingArtists) {
                        CircularProgressIndicator(modifier = Modifier.size(16.dp), color = colors.primaryAccent, strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Rounded.Search, null, tint = colors.secondaryText, modifier = Modifier.size(18.dp))
                    }
                },
                trailingIcon = {
                    if (artistDraft.isNotBlank()) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Clear",
                            tint = colors.textMuted,
                            modifier = Modifier
                                .size(18.dp)
                                .clickable { artistDraft = "" }
                        )
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier.fillMaxWidth(),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = colors.primaryText,
                    unfocusedTextColor = colors.primaryText,
                    focusedBorderColor = colors.primaryAccent,
                    unfocusedBorderColor = colors.border.copy(alpha = 0.5f),
                    focusedContainerColor = colors.cardSurface.copy(alpha = 0.85f),
                    unfocusedContainerColor = colors.cardSurface.copy(alpha = 0.72f)
                )
            )

            // Instant Live Artist Search Results (with portraits + album count + 1-tap Follow)
            if (artistDraft.trim().length >= 2) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(colors.cardSurface.copy(alpha = 0.92f))
                        .border(0.8.dp, colors.border.copy(alpha = 0.42f), RoundedCornerShape(18.dp))
                        .padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (searchingArtists && searchHits.isEmpty()) {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), color = colors.primaryAccent, strokeWidth = 2.dp)
                            Text("Finding artists…", color = colors.secondaryText, fontSize = 12.sp)
                        }
                    } else if (searchHits.isEmpty()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable { followAndRefresh(artistDraft) }
                                .padding(horizontal = 10.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text("Follow “${artistDraft.trim()}”", color = colors.primaryText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                            Icon(Icons.Rounded.Add, null, tint = colors.primaryAccent, modifier = Modifier.size(18.dp))
                        }
                    } else {
                        searchHits.forEach { hit ->
                            val isFollowed = radarState.followedArtists.any { it.equals(hit.name, ignoreCase = true) }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(colors.elevatedSurface.copy(alpha = 0.65f))
                                    .clickable {
                                        if (isFollowed) {
                                            ArtistRadarStore.unfollowArtist(context, hit.name)
                                            scope.launch { refreshIdolProfiles(ArtistRadarStore.state.value.followedArtists) }
                                        } else {
                                            followAndRefresh(hit.name)
                                        }
                                    }
                                    .padding(horizontal = 10.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(CircleShape)
                                        .background(colors.cardSurface),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (hit.imageUrl.isNullOrBlank()) {
                                        Icon(Icons.Rounded.Person, null, tint = colors.primaryAccent, modifier = Modifier.size(20.dp))
                                    } else {
                                        AsyncImage(
                                            model = ImageRequest.Builder(context).data(hit.imageUrl).size(120).build(),
                                            contentDescription = hit.name,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    }
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(hit.name, color = colors.primaryText, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        text = if (hit.albumsCount > 0) "${hit.albumsCount} releases · Drops & wire news" else "Drops & wire news",
                                        color = colors.textMuted,
                                        fontSize = 11.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(if (isFollowed) colors.cardSurface else colors.primaryAccent)
                                        .border(0.75.dp, if (isFollowed) colors.border else colors.primaryAccent, CircleShape)
                                        .padding(horizontal = 11.dp, vertical = 5.dp)
                                ) {
                                    Text(
                                        text = if (isFollowed) "Following" else "+ Follow",
                                        color = if (isFollowed) colors.secondaryText else adaptiveOnAccentColor(colors.primaryAccent),
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Music-Profile Cards for Followed Idols (visual portraits + latest drop/news, zero word walls!)
            if (radarState.followedArtists.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "YOUR IDOLS (${radarState.followedArtists.size})",
                            color = colors.textMuted,
                            fontSize = 10.5.sp,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold
                        )
                        if (loadingProfiles) {
                            CircularProgressIndicator(modifier = Modifier.size(13.dp), color = colors.primaryAccent, strokeWidth = 1.8.dp)
                        }
                    }

                    val profilesByName = idolProfiles.associateBy { it.artist.lowercase() }
                    radarState.followedArtists.forEach { artistName ->
                        val profile = profilesByName[artistName.lowercase()]
                        val badgeColor = newsCategoryAccent(profile?.statusBadge ?: "ACTIVE", colors.primaryAccent, colors.secondaryAccent)
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(18.dp))
                                .background(colors.cardSurface.copy(alpha = 0.90f))
                                .border(0.85.dp, colors.border.copy(alpha = 0.42f), RoundedCornerShape(18.dp))
                                .padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(46.dp)
                                        .clip(CircleShape)
                                        .background(colors.elevatedSurface)
                                        .border(1.2.dp, badgeColor.copy(alpha = 0.55f), CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (profile?.artistImageUrl.isNullOrBlank()) {
                                        Icon(Icons.Rounded.Person, null, tint = colors.primaryAccent, modifier = Modifier.size(22.dp))
                                    } else {
                                        AsyncImage(
                                            model = ImageRequest.Builder(context).data(profile!!.artistImageUrl).size(138).build(),
                                            contentDescription = artistName,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    }
                                }
                                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = profile?.artist ?: artistName,
                                        color = colors.primaryText,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .clip(CircleShape)
                                                .background(badgeColor.copy(alpha = 0.16f))
                                                .padding(horizontal = 7.dp, vertical = 2.dp)
                                        ) {
                                            Text(
                                                text = profile?.statusBadge ?: "TRACKING",
                                                color = badgeColor,
                                                fontSize = 9.5.sp,
                                                fontWeight = FontWeight.Bold
                                            )
                                        }
                                        profile?.latestDropDate?.let { d ->
                                            Text(d, color = colors.textMuted, fontSize = 10.5.sp)
                                        }
                                    }
                                }
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Unfollow $artistName",
                                    tint = colors.textMuted,
                                    modifier = Modifier
                                        .size(18.dp)
                                        .clickable {
                                            ArtistRadarStore.unfollowArtist(context, artistName)
                                            scope.launch { refreshIdolProfiles(ArtistRadarStore.state.value.followedArtists) }
                                        }
                                )
                            }

                            // Compact visual Latest Drop / News Preview strip
                            if (!profile?.latestDropTitle.isNullOrBlank() || !profile?.headline.isNullOrBlank()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(colors.elevatedSurface.copy(alpha = 0.72f))
                                        .padding(horizontal = 9.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(9.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(34.dp)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(colors.cardSurface),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (profile?.latestDropCoverUrl.isNullOrBlank()) {
                                            Icon(Icons.Rounded.MusicNote, null, tint = colors.primaryAccent, modifier = Modifier.size(16.dp))
                                        } else {
                                            AsyncImage(
                                                model = ImageRequest.Builder(context).data(profile!!.latestDropCoverUrl).size(102).build(),
                                                contentDescription = null,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                        }
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = profile?.latestDropTitle ?: profile?.headline.orEmpty(),
                                            color = colors.primaryText,
                                            fontSize = 12.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        val sub = profile?.headline?.takeIf { it != profile.latestDropTitle }
                                            ?: profile?.sourceName
                                            ?: "Release & news radar active"
                                        Text(
                                            text = sub,
                                            color = colors.secondaryText,
                                            fontSize = 11.sp,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Quick suggestions from listening history (compact pills)
            val unfollowedSuggestions = suggestedArtists
                .filter { s -> s.isNotBlank() && radarState.followedArtists.none { it.equals(s, ignoreCase = true) } }
                .take(5)
            if (unfollowedSuggestions.isNotEmpty() && artistDraft.isBlank()) {
                Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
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
                                    .clickable { followAndRefresh(artist) }
                                    .padding(horizontal = 11.dp, vertical = 6.dp)
                            ) {
                                Icon(Icons.Rounded.Add, null, tint = colors.primaryAccent, modifier = Modifier.size(14.dp))
                                Text(artist, color = colors.primaryText, fontSize = 12.sp)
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
                    Text("Open Idol Pulse Briefing", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
