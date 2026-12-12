package com.tunemind.app.ui.retention

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.BatteryAlert
import androidx.compose.material.icons.rounded.Casino
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Insights
import androidx.compose.material.icons.rounded.NotificationsOff
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SyncProblem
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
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

private fun buildPermissionHealthInsights(context: Context): List<DailyInsight> {
    val alerts = mutableListOf<DailyInsight>()
    val hasNotif = com.tunemind.app.util.PermissionUtils.hasNotificationListenerPermission(context)
    if (!hasNotif) {
        alerts += DailyInsight(
            templateId = "health_permission_notif",
            eyebrow = "ACTION NEEDED · PERMISSION",
            headline = "Music tracking is paused",
            body = "Grant Notification Access so TuneMind can automatically record songs from Spotify, YouTube Music & Boomplay.",
            metricValue = "Enable",
            accentHex = "#EF4444",
            relevanceScore = 120.0,
            actionTarget = "perm_notification"
        )
    } else {
        val observerRunning = com.tunemind.app.service.TuneMindListenerService.isConnected ||
            com.tunemind.app.service.TuneMindListenerService.ensureObserverRunning(context)?.isStarted == true
        if (!observerRunning) {
            alerts += DailyInsight(
                templateId = "health_observer_reconnect",
                eyebrow = "LISTENING HEALTH",
                headline = "Observer needs reconnect",
                body = "Android paused the background listener. Tap to reconnect and resume live song detection.",
                metricValue = "Reconnect",
                accentHex = "#F59E0B",
                relevanceScore = 115.0,
                actionTarget = "perm_reconnect"
            )
        }
    }

    val batteryIgnored = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        pm?.isIgnoringBatteryOptimizations(context.packageName) ?: true
    } else true
    if (!batteryIgnored) {
        alerts += DailyInsight(
            templateId = "health_permission_battery",
            eyebrow = "BACKGROUND TRACKING",
            headline = "Allow unrestricted battery",
            body = "Keep TuneMind unrestricted in battery settings so plays are never missed when your screen is off.",
            metricValue = "Fix",
            accentHex = "#F59E0B",
            relevanceScore = 105.0,
            actionTarget = "perm_battery"
        )
    }
    return alerts
}

private fun parseAccentHex(hex: String, fallback: Color): Color {
    return runCatching {
        Color(android.graphics.Color.parseColor(hex))
    }.getOrDefault(fallback)
}

@Composable
fun DailyIntelligenceOverviewCard(
    today: LocalDate,
    onOpenTimeMachine: (() -> Unit)?,
    onOpenWrapStory: () -> Unit,
    onOpenInsightAlerts: ((DailyInsight) -> Unit)? = null
) {
    val context = LocalContext.current
    val auth = remember(context) { TuneMindAuthSessionManager.getInstance(context) }
    val owner by auth.activePartitionKeyFlow.collectAsState()
    var insights by remember(owner) { mutableStateOf<List<DailyInsight>>(emptyList()) }
    var emptyMessage by remember(owner) { mutableStateOf("Reading your listening history…") }
    var refreshTrigger by remember { mutableIntStateOf(0) }

    LaunchedEffect(owner, today, refreshTrigger) {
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
                val musicInsights = withContext(Dispatchers.Default) {
                    DailyInsightEngine.generateDailyInsights(
                        allPlays = plays,
                        recentVaultTransitions = transitions,
                        recentlyShownTemplateIds = recentShown,
                        nowMs = nowMs,
                        maxInsights = 10
                    )
                }
                val permissionAlerts = withContext(Dispatchers.IO) {
                    buildPermissionHealthInsights(context)
                }
                val combined = (permissionAlerts + musicInsights).distinctBy { it.templateId }
                if (expectedOwner != auth.activePartitionKeyFlow.value) return@collect
                emptyMessage = if (plays.none { !it.wasSkipped }) {
                    "Play a song in your music player — your live daily updates will start flowing here."
                } else {
                    "New daily updates appear automatically as your listening evolves."
                }

                if (combined != insights) {
                    insights = combined
                    withContext(Dispatchers.IO) {
                        musicInsights.forEach { insight ->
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
                if (!trackedView && combined.isNotEmpty()) {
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
    val scope = rememberCoroutineScope()

    if (insights.isEmpty()) {
        SoftGlassCard(modifier = Modifier.fillMaxWidth(), accentTint = theme.primaryAccent) {
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = theme.primaryAccent, modifier = Modifier.size(18.dp))
                    Text(
                        "Daily updates",
                        color = theme.primaryText,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
                Text(
                    text = emptyMessage,
                    color = theme.secondaryText,
                    style = MaterialTheme.typography.bodyMedium,
                    lineHeight = 19.sp
                )
            }
        }
        return
    }

    val pagerState = rememberPagerState(initialPage = 0, pageCount = { insights.size })
    val isDragged by pagerState.interactionSource.collectIsDraggedAsState()

    // Continuously auto-advance daily insight cards every 4.8s; pauses seamlessly while user swipes
    LaunchedEffect(insights.size, isDragged) {
        if (insights.size <= 1 || isDragged) return@LaunchedEffect
        while (true) {
            delay(4800L)
            val next = (pagerState.currentPage + 1) % insights.size
            runCatching { pagerState.animateScrollToPage(next) }
        }
    }

    val activeInsight = insights.getOrNull(pagerState.currentPage.coerceIn(0, insights.lastIndex))
    val activeAccent by animateColorAsState(
        targetValue = activeInsight?.let { parseAccentHex(it.accentHex, theme.primaryAccent) } ?: theme.primaryAccent,
        animationSpec = tween(350),
        label = "daily_insight_accent"
    )

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.AutoAwesome,
                contentDescription = null,
                tint = activeAccent,
                modifier = Modifier.size(17.dp)
            )
            Text(
                text = "Daily updates",
                modifier = Modifier.weight(1f),
                color = theme.primaryText,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold
            )
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = activeAccent.copy(alpha = 0.14f),
                border = BorderStroke(1.dp, activeAccent.copy(alpha = 0.30f))
            ) {
                Text(
                    text = "${pagerState.currentPage + 1} / ${insights.size}",
                    color = activeAccent,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                )
            }
        }

        HorizontalPager(
            state = pagerState,
            pageSpacing = 12.dp,
            modifier = Modifier.fillMaxWidth()
        ) { page ->
            val item = insights[page]
            val cardAccent = parseAccentHex(item.accentHex, theme.primaryAccent)
            val isPermissionCard = item.actionTarget?.startsWith("perm_") == true
            val onCardClick: (() -> Unit)? = when (item.actionTarget) {
                "time_machine" -> onOpenTimeMachine
                "wrap" -> onOpenWrapStory
                "perm_notification" -> ({
                    runCatching { context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
                })
                "perm_battery" -> ({
                    runCatching {
                        val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
                        intent.data = Uri.parse("package:${context.packageName}")
                        context.startActivity(intent)
                    }
                })
                "perm_reconnect" -> ({
                    scope.launch {
                        com.tunemind.app.service.TuneMindListenerService.ensureObserverRunning(context)?.refreshSessions(force = true)
                        com.tunemind.app.service.TuneMindListenerService.requestRebindThrottled(context)
                        delay(800L)
                        refreshTrigger++
                    }
                })
                else -> onOpenInsightAlerts?.let { openAlerts -> { openAlerts(item) } }
            }

            Surface(
                shape = RoundedCornerShape(22.dp),
                color = Color(0xFF171310).copy(alpha = 0.94f),
                border = BorderStroke(1.dp, cardAccent.copy(alpha = 0.38f)),
                modifier = Modifier
                    .fillMaxWidth()
                    .then(if (onCardClick != null) Modifier.clickable(onClick = onCardClick) else Modifier)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            Brush.linearGradient(
                                colors = listOf(
                                    cardAccent.copy(alpha = 0.20f),
                                    cardAccent.copy(alpha = 0.04f),
                                    Color.Transparent
                                )
                            )
                        )
                        .padding(horizontal = 16.dp, vertical = 15.dp)
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                val badgeIcon = when (item.actionTarget) {
                                    "perm_notification" -> Icons.Rounded.NotificationsOff
                                    "perm_battery" -> Icons.Rounded.BatteryAlert
                                    "perm_reconnect" -> Icons.Rounded.SyncProblem
                                    else -> Icons.Rounded.Insights
                                }
                                Icon(
                                    imageVector = badgeIcon,
                                    contentDescription = null,
                                    tint = cardAccent,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = item.eyebrow.uppercase(),
                                    color = cardAccent,
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    letterSpacing = 0.9.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            if (!item.metricValue.isNullOrBlank()) {
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = cardAccent.copy(alpha = if (isPermissionCard) 0.24f else 0.16f),
                                    border = BorderStroke(1.dp, cardAccent.copy(alpha = 0.42f))
                                ) {
                                    Text(
                                        text = item.metricValue,
                                        color = if (isPermissionCard) Color.White else cardAccent,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.ExtraBold,
                                        maxLines = 1,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp)
                                    )
                                }
                            }
                        }

                        Text(
                            text = item.headline,
                            color = Color(0xFFFDFCFB),
                            fontSize = 19.sp,
                            fontWeight = FontWeight.ExtraBold,
                            lineHeight = 24.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )

                        Text(
                            text = item.body,
                            color = Color.White.copy(alpha = 0.76f),
                            fontSize = 13.sp,
                            lineHeight = 18.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        if (insights.size > 1) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                insights.indices.forEach { dotIdx ->
                    val selected = dotIdx == pagerState.currentPage
                    val dotWidth by animateDpAsState(
                        targetValue = if (selected) 20.dp else 6.dp,
                        animationSpec = tween(240),
                        label = "dot_w_$dotIdx"
                    )
                    Box(
                        modifier = Modifier
                            .padding(horizontal = 3.dp)
                            .height(6.dp)
                            .width(dotWidth)
                            .clip(CircleShape)
                            .background(
                                if (selected) activeAccent else Color.White.copy(alpha = 0.22f)
                            )
                            .clickable {
                                scope.launch { pagerState.animateScrollToPage(dotIdx) }
                            }
                    )
                }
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
