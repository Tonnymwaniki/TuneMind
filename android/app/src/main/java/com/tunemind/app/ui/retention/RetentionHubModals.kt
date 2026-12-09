package com.tunemind.app.ui.retention

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Casino
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Group
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.tunemind.app.data.auth.TuneMindAuthSessionManager
import com.tunemind.app.data.local.TuneMindDatabase
import com.tunemind.app.domain.retention.ArtistJourneyEngine
import com.tunemind.app.domain.retention.ArtistJourneyProfile
import com.tunemind.app.domain.retention.DailyInsight
import com.tunemind.app.domain.retention.DailyInsightEngine
import com.tunemind.app.domain.retention.DailyInsightHistoryEntity
import com.tunemind.app.domain.retention.FollowedArtistEntity
import com.tunemind.app.domain.retention.MusicTimeMachineEngine
import com.tunemind.app.domain.retention.MusicTimeMachineReport
import com.tunemind.app.domain.retention.RetentionAnalyticsClient
import com.tunemind.app.domain.retention.RetentionFeatureFlags
import com.tunemind.app.domain.retention.TimeMachineSongItem
import com.tunemind.app.domain.wrap.WrapPeriodResolver
import com.tunemind.app.domain.wrap.WrapPlayRecord
import com.tunemind.app.domain.wrap.WrapShareExporter
import com.tunemind.app.domain.wrap.WrapSharePrivacyConfig
import com.tunemind.app.domain.wrap.WrapVaultTransitionRecord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.util.UUID

private suspend fun loadAllPlayRecords(context: android.content.Context): List<WrapPlayRecord> =
    withContext(Dispatchers.IO) {
        val db = TuneMindDatabase.getInstance(context)
        val logs = db.crossAppLibraryDao().getPlayLogsOnce(limit = 20_000)
        val genres = db.crossAppLibraryDao().getAllLibraryTracksOnce().associate { it.canonicalTrackKey to it.genre.orEmpty() }
        logs.map { log ->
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
                wasSkipped = log.wasSkipped,
            )
        }
    }

private fun currentUserId(context: android.content.Context): String =
    runCatching { TuneMindAuthSessionManager.getInstance(context).sessionFlow.value.userId }
        .getOrNull()?.takeIf { it.isNotBlank() } ?: "local_device_user"

/**
 * Compact Daily Music Intelligence strip + Time Machine / Compatibility quick launchers
 * designed to sit naturally inside Flow → Overview without adding bottom navigation tabs.
 */
@Composable
fun DailyIntelligenceOverviewCard(
    onOpenTimeMachine: () -> Unit,
    onOpenConnectionHub: () -> Unit,
    onOpenWrapStory: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val dailyEnabled = remember(context) { RetentionFeatureFlags.isEnabled(context, RetentionFeatureFlags.KEY_DAILY_INTELLIGENCE) }
    val timeMachineEnabled = remember(context) { RetentionFeatureFlags.isEnabled(context, RetentionFeatureFlags.KEY_TIME_MACHINE) }
    val compatEnabled = remember(context) { RetentionFeatureFlags.isEnabled(context, RetentionFeatureFlags.KEY_MUSICAL_COMPATIBILITY) }
    if (!dailyEnabled && !timeMachineEnabled && !compatEnabled) return

    var insights by remember { mutableStateOf<List<DailyInsight>>(emptyList()) }
    var totalPlaysCount by remember { mutableIntStateOf(0) }

    LaunchedEffect(Unit) {
        val plays = loadAllPlayRecords(context)
        totalPlaysCount = plays.count { !it.wasSkipped }
        if (dailyEnabled && totalPlaysCount > 0) {
            val uid = currentUserId(context)
            val db = TuneMindDatabase.getInstance(context)
            val recentShown = withContext(Dispatchers.IO) {
                db.retentionDao().recentDailyInsights(uid, 12).map { it.templateId }.toSet()
            }
            val nowMs = System.currentTimeMillis()
            val transitions = withContext(Dispatchers.IO) {
                runCatching { db.dopamineVaultDao().getTransitionsInWindow(uid, nowMs - 86_400_000L, nowMs) }
                    .getOrDefault(emptyList())
                    .map {
                        WrapVaultTransitionRecord(
                            recordingId = it.recordingId,
                            canonicalSongKey = it.recordingId,
                            title = it.title,
                            artist = it.artist,
                            fromState = it.previousState.orEmpty(),
                            toState = it.newState,
                            transitionedAtMs = it.transitionedAtMs,
                            freshnessAtTransition = it.freshnessAtTransition,
                            reasonCode = it.reasonCode,
                        )
                    }
            }
            val computed = DailyInsightEngine.generateDailyInsights(
                allPlays = plays,
                recentVaultTransitions = transitions,
                recentlyShownTemplateIds = recentShown,
            )
            insights = computed
            if (computed.isNotEmpty()) {
                val dayKey = LocalDate.now().toString()
                withContext(Dispatchers.IO) {
                    computed.forEach { ins ->
                        runCatching {
                            db.retentionDao().recordDailyInsight(
                                DailyInsightHistoryEntity(
                                    insightId = "${uid}_${dayKey}_${ins.templateId}",
                                    userId = uid,
                                    dayKey = dayKey,
                                    templateId = ins.templateId,
                                    headline = ins.headline,
                                    body = ins.body,
                                    shownAtMs = nowMs,
                                )
                            )
                        }
                    }
                }
                RetentionAnalyticsClient.track(context, "daily_insight_viewed", "flow_overview")
            }
        }
    }

    val amber = Color(0xFFF59E0B)
    Surface(
        shape = RoundedCornerShape(22.dp),
        color = Color(0xFF17110B),
        border = BorderStroke(1.dp, amber.copy(alpha = 0.28f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = amber, modifier = Modifier.size(16.dp))
                    Text("DAILY MUSIC INTELLIGENCE", color = amber, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
                }
                Text("Free", color = Color.White.copy(alpha = 0.45f), fontSize = 11.sp)
            }

            if (insights.isEmpty()) {
                Text(
                    text = if (totalPlaysCount == 0) {
                        "Play your first track in any music app to unlock live Daily Insights, your First-Day Mini Wrap, and Time Machine."
                    } else {
                        "Listening normally — new daily insights appear whenever something meaningful shifts in your rotation."
                    },
                    color = Color.White.copy(alpha = 0.72f),
                    fontSize = 13.sp,
                )
            } else {
                insights.forEach { ins ->
                    val insColor = runCatching { Color(android.graphics.Color.parseColor(ins.accentHex)) }.getOrDefault(amber)
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = Color.White.copy(alpha = 0.05f),
                        modifier = Modifier.fillMaxWidth().clickable {
                            when (ins.actionTarget) {
                                "time_machine" -> onOpenTimeMachine()
                                "wrap" -> onOpenWrapStory()
                                else -> Unit
                            }
                        },
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(ins.eyebrow, color = insColor, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.sp)
                                Text(ins.headline, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(ins.body, color = Color.White.copy(alpha = 0.74f), fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                            Spacer(Modifier.width(8.dp))
                            Text(ins.metricValue, color = insColor, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold)
                        }
                    }
                }
            }

            // Quick launch strip for Time Machine & Compatibility/Circles
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (timeMachineEnabled) {
                    OutlinedButton(
                        onClick = {
                            scope.launch { RetentionAnalyticsClient.track(context, "time_machine_opened", "flow_overview") }
                            onOpenTimeMachine()
                        },
                        border = BorderStroke(1.dp, amber.copy(alpha = 0.4f)),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Rounded.History, contentDescription = null, tint = amber, modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("Time Machine", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }
                }
                if (compatEnabled) {
                    OutlinedButton(
                        onClick = onOpenConnectionHub,
                        border = BorderStroke(1.dp, Color(0xFF38BDF8).copy(alpha = 0.45f)),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Rounded.Group, contentDescription = null, tint = Color(0xFF38BDF8), modifier = Modifier.size(15.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("Compatibility", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }
                }
            }
        }
    }
}

/** Fullscreen Music Time Machine modal. */
@Composable
fun MusicTimeMachineDialog(
    onPlayTrack: (title: String, artist: String) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var plays by remember { mutableStateOf<List<WrapPlayRecord>>(emptyList()) }
    var report by remember { mutableStateOf<MusicTimeMachineReport?>(null) }
    var selectedTab by remember { mutableIntStateOf(0) }
    var randomSeed by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var selectedDate by remember { mutableStateOf<LocalDate?>(null) }

    LaunchedEffect(Unit) {
        val loaded = loadAllPlayRecords(context)
        plays = loaded
        val rep = MusicTimeMachineEngine.buildReport(loaded)
        report = rep
        selectedDate = rep.availableDates.firstOrNull()
    }

    val amber = Color(0xFFF59E0B)
    val tabs = listOf("On This Day", "1W / 1M Ago", "Forgotten", "Comebacks", "Random", "By Date")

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
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column {
                    Text("MUSIC TIME MACHINE", color = amber, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)
                    Text("Your Listening Archive", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold)
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close", tint = Color.White)
                }
            }

            report?.earliestObservedDateLabel?.let { earliest ->
                Text(
                    text = "Earliest TuneMind record: $earliest (${report?.historySpanDays ?: 0} days of observed history)",
                    color = Color.White.copy(alpha = 0.6f),
                    fontSize = 12.sp,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                tabs.forEachIndexed { idx, label ->
                    val active = selectedTab == idx
                    Surface(
                        shape = RoundedCornerShape(14.dp),
                        color = if (active) amber.copy(alpha = 0.22f) else Color.White.copy(alpha = 0.06f),
                        border = BorderStroke(1.dp, if (active) amber else Color.Transparent),
                        modifier = Modifier.clickable { selectedTab = idx },
                    ) {
                        Text(
                            text = label,
                            color = if (active) amber else Color.White.copy(alpha = 0.78f),
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        )
                    }
                }
            }

            Column(
                modifier = Modifier.weight(1f).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val rep = report
                when (selectedTab) {
                    0 -> TimeMachineSongList(
                        items = rep?.onThisDay.orEmpty(),
                        emptyMessage = "No earlier listening records match today's calendar date yet. As your archive grows across months and years, On This Day memories appear here.",
                        onPlayTrack = onPlayTrack,
                    )
                    1 -> {
                        Text("One Week Ago", color = amber, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        TimeMachineSongList(rep?.oneWeekAgo.orEmpty(), "No plays observed exactly 7 days ago.", onPlayTrack)
                        Spacer(Modifier.height(8.dp))
                        Text("One Month Ago", color = amber, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        TimeMachineSongList(rep?.oneMonthAgo.orEmpty(), "No plays observed 1 month ago yet.", onPlayTrack)
                    }
                    2 -> TimeMachineSongList(
                        items = rep?.forgottenFavourites.orEmpty(),
                        emptyMessage = "No forgotten favourites yet (requires songs with 4+ recorded plays not heard in 30+ days).",
                        onPlayTrack = onPlayTrack,
                    )
                    3 -> TimeMachineSongList(
                        items = rep?.musicalComebacks.orEmpty(),
                        emptyMessage = "No recent comebacks yet (songs returning after 30+ days away in your TuneMind history).",
                        onPlayTrack = onPlayTrack,
                    )
                    4 -> {
                        val mem = remember(plays, randomSeed) { MusicTimeMachineEngine.randomMemory(plays, randomSeed) }
                        Button(
                            onClick = { randomSeed = System.currentTimeMillis() },
                            colors = ButtonDefaults.buttonColors(containerColor = amber, contentColor = Color.Black),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(Icons.Rounded.Casino, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Pull Another Random Memory", fontWeight = FontWeight.Bold)
                        }
                        if (mem != null) {
                            TimeMachineSongList(listOf(mem), "", onPlayTrack)
                        } else {
                            Text("Play a few songs first to unlock Random Musical Memory.", color = Color.White.copy(alpha = 0.65f), fontSize = 13.sp)
                        }
                    }
                    5 -> {
                        val dates = rep?.availableDates.orEmpty().take(30)
                        if (dates.isEmpty()) {
                            Text("No historical dates recorded yet.", color = Color.White.copy(alpha = 0.65f), fontSize = 13.sp)
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                dates.forEach { d ->
                                    val chosen = d == selectedDate
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = if (chosen) amber.copy(alpha = 0.25f) else Color.White.copy(alpha = 0.06f),
                                        modifier = Modifier.clickable { selectedDate = d },
                                    ) {
                                        Text(
                                            text = d.toString(),
                                            color = if (chosen) amber else Color.White.copy(alpha = 0.78f),
                                            fontSize = 11.sp,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                        )
                                    }
                                }
                            }
                            selectedDate?.let { d ->
                                val snap = remember(plays, d) { MusicTimeMachineEngine.snapshotForDate(plays, d) }
                                Text(
                                    text = "${snap.dateLabel} · ${snap.totalPlays} plays · ${snap.totalMinutes} min",
                                    color = amber,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Bold,
                                )
                                TimeMachineSongList(snap.topSongs, "No plays recorded on this date.", onPlayTrack)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TimeMachineSongList(
    items: List<TimeMachineSongItem>,
    emptyMessage: String,
    onPlayTrack: (title: String, artist: String) -> Unit,
) {
    if (items.isEmpty()) {
        if (emptyMessage.isNotBlank()) {
            Text(text = emptyMessage, color = Color.White.copy(alpha = 0.65f), fontSize = 13.sp)
        }
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items.forEach { item ->
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = Color.White.copy(alpha = 0.06f),
                modifier = Modifier.fillMaxWidth().clickable { onPlayTrack(item.title, item.artist) },
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(item.title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(item.artist, color = Color.White.copy(alpha = 0.72f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(item.detailNote, color = Color(0xFFF59E0B), fontSize = 11.sp)
                    }
                    Icon(Icons.Rounded.PlayArrow, contentDescription = "Play", tint = Color(0xFFF59E0B))
                }
            }
        }
    }
}

/**
 * Personal Artist Journey & Milestone Dialog with Follow toggle and Wrap-rendered Milestone Share Card.
 */
@Composable
fun ArtistJourneyDialog(
    artistName: String,
    onPlayTrack: (title: String, artist: String) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var profile by remember { mutableStateOf<ArtistJourneyProfile?>(null) }
    var isFollowing by remember { mutableStateOf(false) }

    LaunchedEffect(artistName) {
        val plays = loadAllPlayRecords(context)
        val built = ArtistJourneyEngine.buildJourney(artistName, plays)
        profile = built
        if (built != null) {
            val uid = currentUserId(context)
            isFollowing = withContext(Dispatchers.IO) {
                TuneMindDatabase.getInstance(context).retentionDao().isFollowingArtist(uid, built.artistKey)
            }
            RetentionAnalyticsClient.track(context, "artist_journey_viewed", "artist_journey")
        }
    }

    val amber = Color(0xFFF59E0B)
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
                Column(modifier = Modifier.weight(1f)) {
                    Text("PERSONAL ARTIST JOURNEY", color = amber, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)
                    Text(artistName, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.ExtraBold)
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close", tint = Color.White)
                }
            }

            val p = profile
            if (p == null) {
                Text("No recorded plays found for $artistName yet.", color = Color.White.copy(alpha = 0.7f))
            } else {
                // Follow + Share Milestone actions
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                val uid = currentUserId(context)
                                val dao = TuneMindDatabase.getInstance(context).retentionDao()
                                withContext(Dispatchers.IO) {
                                    if (isFollowing) {
                                        dao.unfollowArtist(uid, p.artistKey)
                                    } else {
                                        dao.followArtist(FollowedArtistEntity(uid, p.artistKey, p.artistName, System.currentTimeMillis()))
                                    }
                                }
                                isFollowing = !isFollowing
                            }
                        },
                        border = BorderStroke(1.dp, if (isFollowing) amber else Color.White.copy(alpha = 0.25f)),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            if (isFollowing) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                            contentDescription = null,
                            tint = if (isFollowing) amber else Color.White,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(if (isFollowing) "Following" else "Follow Artist", color = Color.White, fontSize = 13.sp)
                    }

                    Button(
                        onClick = {
                            scope.launch {
                                val card = ArtistJourneyEngine.buildMilestoneWrapCard(p)
                                val period = WrapPeriodResolver.resolveCurrentWeekPreview()
                                val uri = WrapShareExporter.exportCardToCacheUri(context, card, period, null, WrapSharePrivacyConfig())
                                if (uri != null) {
                                    RetentionAnalyticsClient.track(context, "artist_milestone_exported", "artist_journey")
                                    WrapShareExporter.shareViaSystemSheet(context, uri, "${card.headline} — tracked on TuneMind https://tunemind.co")
                                } else {
                                    Toast.makeText(context, "Could not export milestone card", Toast.LENGTH_SHORT).show()
                                }
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = amber, contentColor = Color.Black),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Share Milestone", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                    }
                }

                // Key stats grid
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = Color.White.copy(alpha = 0.05f),
                    border = BorderStroke(1.dp, amber.copy(alpha = 0.28f)),
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("#${p.libraryRank} in your personal library", color = amber, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        Text("${p.totalPlays} observed plays · ${p.totalMinutes} min · ${p.uniqueSongs} unique songs", color = Color.White, fontSize = 14.sp)
                        Text("First observed: ${p.firstObservedDateLabel} · Last heard: ${p.lastObservedDateLabel}", color = Color.White.copy(alpha = 0.68f), fontSize = 12.sp)
                        Text("Longest listening streak: ${p.longestStreakDays} day${if (p.longestStreakDays == 1) "" else "s"}", color = Color.White.copy(alpha = 0.78f), fontSize = 12.sp)
                        if (p.reachedMilestone != null) {
                            Text("Milestone unlocked: ${p.reachedMilestone}+ observed plays", color = Color(0xFF34D399), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                        if (p.hasOneYearAnniversary) {
                            Text("1-Year Artist Relationship Anniversary reached!", color = Color(0xFFF472B6), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }

                Text("Top Recorded Songs", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                p.topSongs.forEach { (title, count) ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = Color.White.copy(alpha = 0.05f),
                        modifier = Modifier.fillMaxWidth().clickable { onPlayTrack(title, p.artistName) },
                    ) {
                        Row(
                            modifier = Modifier.padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(title, color = Color.White, fontSize = 14.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("$count plays", color = amber, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }
    }
}
