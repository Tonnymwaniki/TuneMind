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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Casino
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import com.tunemind.app.domain.retention.TimeMachineSongItem
import com.tunemind.app.domain.wrap.WrapPeriodResolver
import com.tunemind.app.domain.wrap.WrapPlayRecord
import com.tunemind.app.domain.wrap.WrapShareExporter
import com.tunemind.app.domain.wrap.WrapSharePrivacyConfig
import com.tunemind.app.domain.wrap.WrapVaultTransitionRecord
import com.tunemind.app.ui.components.SoftGlassCard
import com.tunemind.app.ui.components.StudioFeatureHeader
import com.tunemind.app.ui.components.StudioFeaturePage
import com.tunemind.app.ui.components.StudioAmbientBackground
import com.tunemind.app.ui.components.StudioSectionHeader
import com.tunemind.app.ui.theme.LocalAdaptiveTheme
import java.time.LocalDate
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private suspend fun loadAllPlayRecords(db: TuneMindDatabase): List<WrapPlayRecord> =
    withContext(Dispatchers.IO) {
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

@Composable
fun DailyIntelligenceOverviewCard(
    today: LocalDate,
    onOpenTimeMachine: (() -> Unit)?,
    onOpenWrapStory: () -> Unit
) {
    val context = LocalContext.current
    val auth = remember(context) { TuneMindAuthSessionManager.getInstance(context) }
    val owner by auth.activePartitionKeyFlow.collectAsState()
    var insights by remember(owner) { mutableStateOf<List<DailyInsight>>(emptyList()) }
    var selectedTemplate by remember(owner) { mutableStateOf<String?>(null) }
    var emptyMessage by remember(owner) { mutableStateOf("Reading your listening history…") }

    LaunchedEffect(owner, today) {
        val expectedOwner = owner
        val db = TuneMindDatabase.getInstance(context)
        val uid = currentUserId(context)
        val dayKey = today.toString()
        try {
            val recentShown = withContext(Dispatchers.IO) {
                db.retentionDao().recentDailyInsights(uid, 12)
                    .filter { it.dayKey != dayKey }.map { it.templateId }.toSet()
            }
            var trackedView = false
            db.listeningHistoryDao().observeChanges().conflate().collect {
                val nowMs = System.currentTimeMillis()
                val plays = loadAllPlayRecords(db)
                val transitions = withContext(Dispatchers.IO) {
                    db.dopamineVaultDao().getTransitionsInWindow(uid, nowMs - 86_400_000L, nowMs).map {
                        WrapVaultTransitionRecord(
                            recordingId = it.recordingId,
                            canonicalSongKey = it.recordingId,
                            title = it.title,
                            artist = it.artist,
                            fromState = it.previousState.orEmpty(),
                            toState = it.newState,
                            transitionedAtMs = it.transitionedAtMs,
                            freshnessAtTransition = it.freshnessAtTransition,
                            reasonCode = it.reasonCode
                        )
                    }
                }
                val updated = withContext(Dispatchers.Default) {
                    DailyInsightEngine.generateDailyInsights(plays, transitions, recentShown, nowMs = nowMs)
                }
                if (expectedOwner != auth.activePartitionKeyFlow.value) return@collect
                emptyMessage = if (plays.none { !it.wasSkipped }) {
                    "Insights appear after TuneMind records a play."
                } else {
                    "New insights appear as your listening changes."
                }

                if (updated != insights) {
                    insights = updated
                    withContext(Dispatchers.IO) {
                        updated.forEach { insight ->
                            db.retentionDao().recordDailyInsight(
                                DailyInsightHistoryEntity(
                                    insightId = "${uid}_${dayKey}_${insight.templateId}",
                                    userId = uid,
                                    dayKey = dayKey,
                                    templateId = insight.templateId,
                                    headline = insight.headline,
                                    body = insight.body,
                                    shownAtMs = nowMs
                                )
                            )
                        }
                    }
                }
                if (!trackedView && updated.isNotEmpty()) {
                    trackedView = true
                    RetentionAnalyticsClient.track(context, "daily_insight_viewed", "flow_overview")
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            emptyMessage = "Listening insights are temporarily unavailable."
        }
    }

    val theme = LocalAdaptiveTheme.current
    val index = insights.indexOfFirst { it.templateId == selectedTemplate }.coerceAtLeast(0)
    val insight = insights.getOrNull(index)
    val openInsight = when (insight?.actionTarget) {
        "time_machine" -> onOpenTimeMachine
        "wrap" -> onOpenWrapStory
        else -> null
    }

    SoftGlassCard(modifier = Modifier.fillMaxWidth(), accentTint = theme.primaryAccent) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Rounded.Insights, contentDescription = null, tint = theme.primaryAccent, modifier = Modifier.size(20.dp))
                Text(
                    "Daily insights", Modifier.weight(1f), color = theme.primaryText,
                    style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                if (insights.size > 1) {
                    Text("${index + 1} / ${insights.size}", color = theme.secondaryText, style = MaterialTheme.typography.labelMedium)
                    IconButton(enabled = index > 0, onClick = { selectedTemplate = insights.getOrNull(index - 1)?.templateId }) {
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, contentDescription = "Previous insight")
                    }
                    IconButton(enabled = index < insights.lastIndex, onClick = { selectedTemplate = insights.getOrNull(index + 1)?.templateId }) {
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = "Next insight")
                    }
                }
            }
            Column(
                modifier = Modifier.fillMaxWidth().then(if (openInsight != null) Modifier.clickable(onClick = openInsight) else Modifier),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        insight?.headline ?: "Your listening story",
                        Modifier.weight(1f), color = theme.primaryText, style = MaterialTheme.typography.titleLarge,
                        minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis
                    )
                    if (!insight?.metricValue.isNullOrBlank()) Text(
                        insight?.metricValue.orEmpty(), Modifier.widthIn(max = 108.dp),
                        color = theme.primaryAccent, style = MaterialTheme.typography.titleMedium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    insight?.body ?: emptyMessage, color = theme.secondaryText, style = MaterialTheme.typography.bodyMedium,
                    minLines = 2, maxLines = 2, overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
fun MusicTimeMachineScreen(
    onPlayTrack: (title: String, artist: String) -> Unit,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    var plays by remember { mutableStateOf<List<WrapPlayRecord>>(emptyList()) }
    var report by remember { mutableStateOf<MusicTimeMachineReport?>(null) }
    var selectedTab by remember { mutableIntStateOf(0) }
    var randomSeed by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var selectedDate by remember { mutableStateOf<LocalDate?>(null) }

    LaunchedEffect(Unit) {
        val loaded = loadAllPlayRecords(TuneMindDatabase.getInstance(context))
        plays = loaded
        val rep = MusicTimeMachineEngine.buildReport(loaded)
        report = rep
        selectedDate = rep.availableDates.firstOrNull()
    }

    val theme = LocalAdaptiveTheme.current
    val amber = theme.primaryAccent
    val tabs = listOf("On This Day", "1W / 1M Ago", "Forgotten", "Comebacks", "Random", "By Date")

    StudioAmbientBackground {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            StudioFeatureHeader("Time Machine", onBack, modifier = Modifier.fillMaxWidth())
            report?.earliestObservedDateLabel?.let { earliest ->
                Text(
                    text = "Earliest TuneMind record: $earliest (${report?.historySpanDays ?: 0} days of observed history)",
                    color = theme.secondaryText,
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
                        color = if (active) amber.copy(alpha = 0.22f) else theme.border,
                        border = BorderStroke(1.dp, if (active) amber else Color.Transparent),
                        modifier = Modifier.clickable { selectedTab = idx },
                    ) {
                        Text(
                            text = label,
                            color = if (active) amber else theme.secondaryText,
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
                            colors = ButtonDefaults.buttonColors(containerColor = amber, contentColor = theme.primaryBackground),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(Icons.Rounded.Casino, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Pull Another Random Memory", fontWeight = FontWeight.Bold)
                        }
                        if (mem != null) {
                            TimeMachineSongList(listOf(mem), "", onPlayTrack)
                        } else {
                            Text("Play a few songs first to unlock Random Musical Memory.", color = theme.secondaryText, fontSize = 13.sp)
                        }
                    }
                    5 -> {
                        val dates = rep?.availableDates.orEmpty().take(30)
                        if (dates.isEmpty()) {
                            Text("No historical dates recorded yet.", color = theme.secondaryText, fontSize = 13.sp)
                        } else {
                            Row(
                                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                dates.forEach { d ->
                                    val chosen = d == selectedDate
                                    Surface(
                                        shape = RoundedCornerShape(10.dp),
                                        color = if (chosen) amber.copy(alpha = 0.25f) else theme.border,
                                        modifier = Modifier.clickable { selectedDate = d },
                                    ) {
                                        Text(
                                            text = d.toString(),
                                            color = if (chosen) amber else theme.secondaryText,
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
    val theme = LocalAdaptiveTheme.current
    if (items.isEmpty()) {
        if (emptyMessage.isNotBlank()) {
            Text(text = emptyMessage, color = theme.secondaryText, fontSize = 13.sp)
        }
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items.forEach { item ->
            Row(
                    modifier = Modifier.fillMaxWidth().clickable { onPlayTrack(item.title, item.artist) }.padding(vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(item.title, color = theme.primaryText, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(item.artist, color = theme.secondaryText, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(item.detailNote, color = theme.primaryAccent, fontSize = 11.sp)
                    }
                    Icon(Icons.Rounded.PlayArrow, contentDescription = "Play", tint = theme.primaryAccent)
            }
            HorizontalDivider(color = theme.border)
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
        val plays = loadAllPlayRecords(TuneMindDatabase.getInstance(context))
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

    val theme = LocalAdaptiveTheme.current
    val amber = theme.primaryAccent
    StudioFeaturePage(artistName, onDismiss) {
        val p = profile
        if (p == null) {
            Text("No recorded plays found for $artistName yet.", color = theme.secondaryText)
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
                    border = BorderStroke(1.dp, if (isFollowing) amber else theme.border),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        if (isFollowing) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        contentDescription = null,
                        tint = if (isFollowing) amber else theme.primaryText,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(if (isFollowing) "Following" else "Follow Artist", color = theme.primaryText, fontSize = 13.sp)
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
                    colors = ButtonDefaults.buttonColors(containerColor = amber, contentColor = theme.primaryBackground),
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
                color = theme.elevatedSurface,
                border = BorderStroke(1.dp, amber.copy(alpha = 0.28f)),
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("#${p.libraryRank} in your personal library", color = amber, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    Text("${p.totalPlays} observed plays · ${p.totalMinutes} min · ${p.uniqueSongs} unique songs", color = theme.primaryText, fontSize = 14.sp)
                    Text("First observed: ${p.firstObservedDateLabel} · Last heard: ${p.lastObservedDateLabel}", color = theme.secondaryText, fontSize = 12.sp)
                    Text("Longest listening streak: ${p.longestStreakDays} day${if (p.longestStreakDays == 1) "" else "s"}", color = theme.secondaryText, fontSize = 12.sp)
                    if (p.reachedMilestone != null) {
                        Text("Milestone unlocked: ${p.reachedMilestone}+ observed plays", color = theme.success, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                    if (p.hasOneYearAnniversary) {
                        Text("1-Year Artist Relationship Anniversary reached!", color = theme.secondaryAccent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            StudioSectionHeader("Top songs")
            p.topSongs.forEach { (title, count) ->
                Row(
                    modifier = Modifier.fillMaxWidth().clickable { onPlayTrack(title, p.artistName) }.padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(title, color = theme.primaryText, fontSize = 14.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("$count plays", color = theme.secondaryText, fontSize = 12.sp)
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, tint = amber)
                }
                HorizontalDivider(color = theme.border)
            }
        }
    }
}
