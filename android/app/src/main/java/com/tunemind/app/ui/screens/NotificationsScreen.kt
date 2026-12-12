package com.tunemind.app.ui.screens

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.tunemind.app.data.auth.TuneMindAuthSessionManager
import com.tunemind.app.domain.memory.ListeningPlayDeduplicator
import com.tunemind.app.domain.memory.StatsTimeWindow
import com.tunemind.app.domain.share.ShareCardFormat
import com.tunemind.app.domain.share.ShareRecapPeriod
import com.tunemind.app.domain.share.ViralShareCardEngine
import com.tunemind.app.domain.voice.AgentSettingsStore
import com.tunemind.app.sync.WeeklyShareDropWorker
import com.tunemind.app.ui.TuneMindViewModel
import com.tunemind.app.ui.components.MagicalSegmentedTabs
import com.tunemind.app.ui.components.MagicalTabItem
import com.tunemind.app.ui.components.SoftGlassCard
import com.tunemind.app.ui.components.StudioAmbientBackground
import com.tunemind.app.ui.components.StudioHairlineDivider
import com.tunemind.app.ui.components.StudioSectionHeader
import com.tunemind.app.ui.components.ViralShareCardPreview
import com.tunemind.app.ui.theme.LocalAdaptiveTheme
import com.tunemind.app.util.PermissionUtils
import kotlinx.coroutines.launch

private data class TuneMindAlertItem(
    val id: String,
    val title: String,
    val body: String,
    val icon: ImageVector,
    val accent: Color,
    val actionLabel: String? = null,
    val onAction: (() -> Unit)? = null
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun NotificationsScreen(
    vm: TuneMindViewModel,
    onBack: () -> Unit,
    onOpenVault: () -> Unit,
    onOpenHearing: () -> Unit,
    onOpenWeeklyReport: () -> Unit,
    onOpenSettings: () -> Unit,
    initialSectionTab: Int = 0,
    focusedInsight: com.tunemind.app.domain.retention.DailyInsight? = null,
    onClearFocusedInsight: () -> Unit = {},
    onOpenStats: () -> Unit = {}
) {
    val context = LocalContext.current
    val theme = LocalAdaptiveTheme.current
    val scope = rememberCoroutineScope()
    val scrollState = rememberScrollState()

    val authSession by TuneMindAuthSessionManager.getInstance(context).sessionFlow.collectAsState()
    val userProfile by vm.userProfile.collectAsState()
    val vaultTracks by vm.vaultState.collectAsState()
    val hearingInsights by vm.hearingInsightsState.collectAsState()
    val listeningStats by vm.listeningStats.collectAsState()
    val cleanPlayHistory by vm.cleanPlayHistory.collectAsState()
    val tasteShifts by vm.tasteShiftSummary.collectAsState()
    val homeState by vm.homeState.collectAsState()
    val billingState by vm.billingState.collectAsState()

    // 0 = Share Drops, 1 = Alerts, 2 = Schedule
    var selectedSectionTab by rememberSaveable { mutableStateOf(initialSectionTab) }
    LaunchedEffect(initialSectionTab, focusedInsight) {
        if (focusedInsight != null) {
            selectedSectionTab = 1
        } else if (initialSectionTab != selectedSectionTab) {
            selectedSectionTab = initialSectionTab
        }
    }
    // 0 = 7 Days (Sunday Drop), 1 = Monthly (30 Days)
    var selectedPeriodIndex by rememberSaveable { mutableStateOf(0) }
    val selectedPeriod = if (selectedPeriodIndex == 1) ShareRecapPeriod.MONTHLY else ShareRecapPeriod.SEVEN_DAYS
    val selectedWindow = if (selectedPeriodIndex == 1) StatsTimeWindow.THIRTY_DAYS else StatsTimeWindow.SEVEN_DAYS

    val windowedStats = remember(cleanPlayHistory, listeningStats, selectedWindow) {
        ListeningPlayDeduplicator.buildWindowedStats(
            cleanPlayHistory = cleanPlayHistory,
            overallStats = listeningStats,
            window = selectedWindow
        )
    }

    val weeklyTrackCount = remember(cleanPlayHistory, listeningStats) {
        ListeningPlayDeduplicator.buildWindowedStats(
            cleanPlayHistory = cleanPlayHistory,
            overallStats = listeningStats,
            window = StatsTimeWindow.SEVEN_DAYS
        ).uniqueTrackCount
    }

    val effectiveListenerName = remember(authSession.displayName, userProfile.name) {
        authSession.displayName.takeIf {
            it.isNotBlank() && !it.equals("TuneMind Listener", ignoreCase = true)
        } ?: userProfile.name
    }

    val shareCardModel = remember(
        selectedPeriod,
        effectiveListenerName,
        userProfile.archetype,
        windowedStats,
        homeState.nowPlaying,
        vaultTracks,
        tasteShifts
    ) {
        ViralShareCardEngine.buildShareCardModel(
            context = context,
            period = selectedPeriod,
            listenerName = effectiveListenerName,
            stats = windowedStats,
            nowPlaying = homeState.nowPlaying,
            vaultTracks = vaultTracks,
            tasteShift = tasteShifts,
            resolvePlayCount = { t, a, uri -> vm.resolvePlayCount(t, a, uri) },
            archetypeOverride = com.tunemind.app.data.local.ProfileCustomizationStore.load(context).archetype
        )
    }

    val cardFormats = remember { ShareCardFormat.entries }
    val cardPagerState = rememberPagerState(initialPage = 0, pageCount = { cardFormats.size })
    val activeFormat = cardFormats[cardPagerState.currentPage.coerceIn(0, cardFormats.lastIndex)]

    var isExportingCard by remember { mutableStateOf(false) }
    var shareFeedback by remember { mutableStateOf<String?>(null) }

    val vaultAlertsEnabled by AgentSettingsStore.vaultRecoveryAlertsEnabled.collectAsState()
    val vaultQuietHoursEnabled by AgentSettingsStore.vaultQuietHoursEnabled.collectAsState()
    val weeklyRecapEnabled by AgentSettingsStore.weeklyRecapAlertsEnabled.collectAsState()
    val monthlyRecapEnabled by AgentSettingsStore.monthlyRecapAlertsEnabled.collectAsState()
    val yearlyRecapEnabled by AgentSettingsStore.yearlyRecapAlertsEnabled.collectAsState()
    val hearingAlertsEnabled by AgentSettingsStore.hearingAlertsEnabled.collectAsState()
    val syncAlertsEnabled by AgentSettingsStore.syncStatusAlertsEnabled.collectAsState()

    var dismissedIds by remember { mutableStateOf<Set<String>>(emptySet()) }

    var hasListenerAccess by remember {
        mutableStateOf(PermissionUtils.hasNotificationListenerPermission(context))
    }
    var hasPostNotifAccess by remember {
        mutableStateOf(PermissionUtils.hasPostNotificationsPermission(context))
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasListenerAccess = PermissionUtils.hasNotificationListenerPermission(context)
                hasPostNotifAccess = PermissionUtils.hasPostNotificationsPermission(context)
                if (hasListenerAccess) {
                    PermissionUtils.kickstartMediaObservation(context)
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(Unit) {
        AgentSettingsStore.ensureLoaded(context)
        vm.refreshLiveListeningStatsNow()
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasPostNotifAccess = granted || PermissionUtils.hasPostNotificationsPermission(context)
        if (hasPostNotifAccess) {
            val sent = WeeklyShareDropWorker.postInstantDropPreviewNotification(
                context = context,
                isMonthly = selectedPeriod == ShareRecapPeriod.MONTHLY
            )
            shareFeedback = if (sent) {
                "Notification sent — check your phone shade!"
            } else {
                "Notifications enabled for Sunday & Monthly drops."
            }
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            PermissionUtils.isRuntimePermissionPermanentlyDeniedAfterResult(
                context = context,
                permission = Manifest.permission.POST_NOTIFICATIONS,
                granted = false
            )
        ) {
            PermissionUtils.openAppNotificationSettings(context)
            shareFeedback = "Turn on Notifications in Android Settings for Sunday drop alerts."
        } else {
            shareFeedback = "Notification permission denied. Enable notifications in Android Settings for Sunday drop alerts."
        }
    }

    val neonCyan = theme.primaryAccent
    val safeGreen = Color(0xFF10B981)
    val whatsAppGreen = Color(0xFF25D366)
    val warnAmber = Color(0xFFF59E0B)
    val electricPurple = theme.secondaryAccent
    val isSundayToday = remember { WeeklyShareDropWorker.isSundayToday() }

    val liveAlerts = remember(
        vaultTracks,
        hearingInsights,
        weeklyTrackCount,
        vaultAlertsEnabled,
        weeklyRecapEnabled,
        hearingAlertsEnabled,
        syncAlertsEnabled,
        dismissedIds,
        isSundayToday,
        hasListenerAccess,
        hasPostNotifAccess,
        billingState
    ) {
        buildList {
            if (syncAlertsEnabled && !hasListenerAccess) {
                add(
                    TuneMindAlertItem(
                        id = "perm_listener",
                        title = "Music detection paused",
                        body = "Notification access is off, so TuneMind cannot detect active tracks from your players.",
                        icon = Icons.Rounded.NotificationsActive,
                        accent = warnAmber,
                        actionLabel = "Enable Access",
                        onAction = {
                            PermissionUtils.openNotificationListenerSettings(context)
                        }
                    )
                )
            }

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && !hasPostNotifAccess) {
                add(
                    TuneMindAlertItem(
                        id = "perm_post_notifications",
                        title = "Phone notifications are off",
                        body = "Allow notifications so TuneMind can send Sunday Roast Drop alerts and playback recovery banners.",
                        icon = Icons.Rounded.NotificationsOff,
                        accent = neonCyan,
                        actionLabel = "Allow Alerts",
                        onAction = {
                            runCatching {
                                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            }.onFailure {
                                PermissionUtils.openAppNotificationSettings(context)
                            }
                        }
                    )
                )
            }

            if (hearingAlertsEnabled && hearingInsights.currentHeadroomDb < 6f) {
                add(
                    TuneMindAlertItem(
                        id = "hearing_headroom",
                        title = "Safe volume headroom running low",
                        body = "Current headroom is +%.1f dB. Lowering volume slightly helps prevent listening fatigue."
                            .format(hearingInsights.currentHeadroomDb),
                        icon = Icons.Rounded.Hearing,
                        accent = warnAmber,
                        actionLabel = "View Hearing",
                        onAction = {
                            onBack()
                            onOpenHearing()
                        }
                    )
                )
            }

            if (vaultAlertsEnabled) {
                val recovered = vaultTracks.filter { it.recoveryProgress >= 0.75f }
                if (recovered.isNotEmpty()) {
                    val sample = recovered.first()
                    add(
                        TuneMindAlertItem(
                            id = "vault_ready_${sample.id}",
                            title = "${recovered.size} Vault ${if (recovered.size == 1) "track" else "tracks"} ready for comeback",
                            body = "\"${sample.title}\" by ${sample.artist} has refreshed cleanly and won't trigger fatigue.",
                            icon = Icons.Rounded.LockOpen,
                            accent = safeGreen,
                            actionLabel = "Open Discover",
                            onAction = {
                                onBack()
                                onOpenVault()
                            }
                        )
                    )
                }
            }

            if (billingState.playPurchasesEnabled && billingState.hasActivePremiumAccess && billingState.isNearDailyLimit && !billingState.hasAnyBoostBalance) {
                add(
                    TuneMindAlertItem(
                        id = "ai_quota_low",
                        title = "Running low on today's AI allowance",
                        body = "Add a +25 Voice min or Research Boost ($1.99 / KSh 259) or upgrade to Ultra to keep exploring without waiting.",
                        icon = Icons.Rounded.Bolt,
                        accent = warnAmber,
                        actionLabel = "Add Boost",
                        onAction = {
                            onBack()
                            vm.openPaywall(
                                reason = "Top up your Voice or Research allowance instantly ($1.99 / KSh 259).",
                                focusTopUps = true
                            )
                        }
                    )
                )
            } else if (billingState.playPurchasesEnabled && billingState.hasConfirmedPaywall && !billingState.hasActivePremiumAccess) {
                add(
                    TuneMindAlertItem(
                        id = "upgrade_plans_offer",
                        title = "Unlock TuneMind Pro & Ultra AI",
                        body = "Get Live Voice DJ, AI Music Research & 15 Daily For You Drops — Pro from KSh 399 · Ultra from KSh 1,299.",
                        icon = Icons.Rounded.AutoAwesome,
                        accent = neonCyan,
                        actionLabel = "View Plans",
                        onAction = {
                            onBack()
                            vm.openPaywall(
                                reason = "All stats, Wraps & tracking stay free forever — Pro & Ultra unlock Voice, Chat & For You.",
                                focusTopUps = false
                            )
                        }
                    )
                )
            }

            if (weeklyRecapEnabled && weeklyTrackCount > 0) {
                add(
                    TuneMindAlertItem(
                        id = "weekly_recap_ready",
                        title = "Full Weekly Listening Breakdown",
                        body = "Deep-dive into your 7-day listening timeline, artists & completion scores.",
                        icon = Icons.Rounded.AutoGraph,
                        accent = electricPurple,
                        actionLabel = "Full Report",
                        onAction = {
                            onBack()
                            onOpenWeeklyReport()
                        }
                    )
                )
            }
        }.filterNot { dismissedIds.contains(it.id) }
    }

    StudioAmbientBackground {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .verticalScroll(scrollState)
                .padding(horizontal = 20.dp, vertical = 12.dp)
        ) {
            // Refined Top Bar — replaces the casual double-tab-bar arrangement with clean contextual actions
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    IconButton(
                        onClick = {
                            if (selectedSectionTab != 0) selectedSectionTab = 0 else onBack()
                        }
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = "Back",
                            tint = Color(0xFFF8FAFC)
                        )
                    }
                    Column {
                        Text(
                            text = when (selectedSectionTab) {
                                1 -> "Alerts"
                                2 -> "Drop Schedule"
                                else -> "Drops & Alerts"
                            },
                            fontSize = 22.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.15).sp,
                            color = Color(0xFFF8FAFC)
                        )
                        Text(
                            text = when (selectedSectionTab) {
                                1 -> if (liveAlerts.isEmpty()) "All caught up" else "${liveAlerts.size} active ${if (liveAlerts.size == 1) "alert" else "alerts"}"
                                2 -> "Sunday · Month-end · Year-end"
                                else -> if (isSundayToday) "Sunday Drop Live · Ready to share" else "Sunday · Monthly · Yearly Cards"
                            },
                            fontSize = 12.sp,
                            color = if (selectedSectionTab == 0 && isSundayToday) whatsAppGreen else Color.White.copy(alpha = 0.58f),
                            fontWeight = if (selectedSectionTab == 0 && isSundayToday) FontWeight.SemiBold else FontWeight.Normal
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (selectedSectionTab == 1 && liveAlerts.isNotEmpty()) {
                        TextButton(
                            onClick = { dismissedIds = dismissedIds + liveAlerts.map { it.id } }
                        ) {
                            Text("Clear", color = neonCyan, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                    } else {
                        Box {
                            Surface(
                                shape = CircleShape,
                                color = if (selectedSectionTab == 1) neonCyan.copy(alpha = 0.20f) else theme.cardSurface,
                                modifier = Modifier
                                    .size(42.dp)
                                    .clip(CircleShape)
                                    .clickable { selectedSectionTab = if (selectedSectionTab == 1) 0 else 1 }
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.Rounded.NotificationsNone,
                                        contentDescription = "Alerts",
                                        tint = if (selectedSectionTab == 1) neonCyan else Color(0xFFF8FAFC),
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                            if (liveAlerts.isNotEmpty() && selectedSectionTab != 1) {
                                Box(
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(2.dp)
                                        .size(10.dp)
                                        .clip(CircleShape)
                                        .background(neonCyan)
                                )
                            }
                        }

                        Surface(
                            shape = CircleShape,
                            color = if (selectedSectionTab == 2) neonCyan.copy(alpha = 0.20f) else theme.cardSurface,
                            modifier = Modifier
                                .size(42.dp)
                                .clip(CircleShape)
                                .clickable { selectedSectionTab = if (selectedSectionTab == 2) 0 else 2 }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.Tune,
                                    contentDescription = "Drop Schedule",
                                    tint = if (selectedSectionTab == 2) neonCyan else Color(0xFFF8FAFC),
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            when (selectedSectionTab) {
                0 -> {
                    // Full-screen Wrap & Photo Share Cards Studio (Sunday · Monthly · Yearly)
                    com.tunemind.app.ui.wrap.WrapDropsStudioPanel()
                }

                1 -> {
                    // 2. Upgraded Full-Screen Editorial Alerts & Daily Insight Center
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        // Daily Insight Spotlight when opened by tapping a Daily Insight card
                        focusedInsight?.let { insight ->
                            val insightAccent = remember(insight.accentHex, neonCyan) {
                                runCatching { Color(android.graphics.Color.parseColor(insight.accentHex)) }
                                    .getOrDefault(neonCyan)
                            }
                            Surface(
                                shape = RoundedCornerShape(22.dp),
                                color = theme.elevatedSurface,
                                border = BorderStroke(1.dp, insightAccent.copy(alpha = 0.40f)),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(18.dp),
                                    verticalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.AutoAwesome,
                                                contentDescription = null,
                                                tint = insightAccent,
                                                modifier = Modifier.size(16.dp)
                                            )
                                            Text(
                                                text = insight.eyebrow.ifBlank { "Daily Insight" },
                                                color = insightAccent,
                                                fontSize = 11.sp,
                                                fontWeight = FontWeight.Bold,
                                                letterSpacing = 0.6.sp
                                            )
                                        }
                                        IconButton(
                                            onClick = onClearFocusedInsight,
                                            modifier = Modifier.size(32.dp)
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Close,
                                                contentDescription = "Dismiss insight",
                                                tint = theme.secondaryText,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }

                                    Text(
                                        text = insight.headline,
                                        color = theme.primaryText,
                                        fontSize = 19.sp,
                                        lineHeight = 25.sp,
                                        fontWeight = FontWeight.Bold
                                    )

                                    if (!insight.metricValue.isNullOrBlank()) {
                                        Surface(
                                            shape = RoundedCornerShape(10.dp),
                                            color = insightAccent.copy(alpha = 0.16f)
                                        ) {
                                            Text(
                                                text = insight.metricValue,
                                                color = insightAccent,
                                                fontSize = 13.sp,
                                                fontWeight = FontWeight.ExtraBold,
                                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                            )
                                        }
                                    }

                                    Text(
                                        text = insight.body,
                                        color = theme.secondaryText,
                                        fontSize = 13.5.sp,
                                        lineHeight = 20.sp
                                    )

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        Button(
                                            onClick = {
                                                onClearFocusedInsight()
                                                onBack()
                                                onOpenStats()
                                            },
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = insightAccent,
                                                contentColor = theme.primaryBackground
                                            ),
                                            shape = RoundedCornerShape(14.dp),
                                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Text("View Stats", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                        }
                                        OutlinedButton(
                                            onClick = {
                                                onClearFocusedInsight()
                                                onBack()
                                                onOpenVault()
                                            },
                                            shape = RoundedCornerShape(14.dp),
                                            border = BorderStroke(1.dp, theme.border),
                                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Text("Open Fresh", color = theme.primaryText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                                        }
                                    }
                                }
                            }
                        }

                        // Compact Status Summary Strip
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = if (liveAlerts.isEmpty()) "Listening Health & Activity" else "Active Alerts (${liveAlerts.size})",
                                color = theme.primaryText,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Surface(
                                shape = CircleShape,
                                color = theme.cardSurface,
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .clickable { selectedSectionTab = 2 }
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Tune,
                                        contentDescription = null,
                                        tint = neonCyan,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = "Schedule",
                                        color = theme.primaryText,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }

                        if (liveAlerts.isEmpty()) {
                            Surface(
                                shape = RoundedCornerShape(24.dp),
                                color = theme.cardSurface,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 340.dp)
                            ) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(28.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                    verticalArrangement = Arrangement.spacedBy(12.dp, Alignment.CenterVertically)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(56.dp)
                                            .clip(CircleShape)
                                            .background(safeGreen.copy(alpha = 0.14f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.CheckCircle,
                                            contentDescription = null,
                                            tint = safeGreen,
                                            modifier = Modifier.size(28.dp)
                                        )
                                    }
                                    Text(
                                        text = "You're all caught up",
                                        color = theme.primaryText,
                                        fontSize = 18.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = "Graduated Vault comebacks, safe listening warnings, and Sunday, Monthly & Yearly wrap alerts appear here.",
                                        color = theme.secondaryText,
                                        fontSize = 13.sp,
                                        lineHeight = 19.sp
                                    )
                                    Spacer(modifier = Modifier.height(4.dp))
                                    Button(
                                        onClick = { selectedSectionTab = 0 },
                                        colors = ButtonDefaults.buttonColors(
                                            containerColor = neonCyan,
                                            contentColor = theme.primaryBackground
                                        ),
                                        shape = RoundedCornerShape(14.dp)
                                    ) {
                                        Text("Explore Wrap Drops", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        } else {
                            liveAlerts.forEach { alert ->
                                Surface(
                                    shape = RoundedCornerShape(20.dp),
                                    color = theme.cardSurface,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(IntrinsicSize.Min)
                                    ) {
                                        // Refined vertical accent bar instead of boxed full border
                                        Box(
                                            modifier = Modifier
                                                .width(3.5.dp)
                                                .fillMaxHeight()
                                                .background(alert.accent)
                                        )
                                        Column(
                                            modifier = Modifier
                                                .weight(1f)
                                                .padding(horizontal = 16.dp, vertical = 15.dp),
                                            verticalArrangement = Arrangement.spacedBy(10.dp)
                                        ) {
                                            Row(
                                                modifier = Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                                verticalAlignment = Alignment.Top
                                            ) {
                                                Box(
                                                    modifier = Modifier
                                                        .size(40.dp)
                                                        .clip(CircleShape)
                                                        .background(alert.accent.copy(alpha = 0.14f)),
                                                    contentAlignment = Alignment.Center
                                                ) {
                                                    Icon(
                                                        imageVector = alert.icon,
                                                        contentDescription = null,
                                                        tint = alert.accent,
                                                        modifier = Modifier.size(20.dp)
                                                    )
                                                }
                                                Column(
                                                    modifier = Modifier.weight(1f),
                                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                                ) {
                                                    Text(
                                                        text = alert.title,
                                                        color = theme.primaryText,
                                                        fontSize = 15.sp,
                                                        fontWeight = FontWeight.Bold
                                                    )
                                                    Text(
                                                        text = alert.body,
                                                        color = theme.secondaryText,
                                                        fontSize = 13.sp,
                                                        lineHeight = 19.sp
                                                    )
                                                }
                                                IconButton(
                                                    onClick = { dismissedIds = dismissedIds + alert.id },
                                                    modifier = Modifier.size(30.dp)
                                                ) {
                                                    Icon(
                                                        imageVector = Icons.Rounded.Close,
                                                        contentDescription = "Dismiss alert",
                                                        tint = theme.secondaryText.copy(alpha = 0.7f),
                                                        modifier = Modifier.size(16.dp)
                                                    )
                                                }
                                            }
                                            if (!alert.actionLabel.isNullOrBlank() && alert.onAction != null) {
                                                Button(
                                                    onClick = alert.onAction,
                                                    colors = ButtonDefaults.buttonColors(
                                                        containerColor = alert.accent.copy(alpha = 0.18f),
                                                        contentColor = alert.accent
                                                    ),
                                                    shape = RoundedCornerShape(12.dp),
                                                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                                                    elevation = ButtonDefaults.buttonElevation(0.dp, 0.dp)
                                                ) {
                                                    Text(
                                                        text = alert.actionLabel,
                                                        fontSize = 12.5.sp,
                                                        fontWeight = FontWeight.Bold
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                else -> {
                    // 3. Sunday & Monthly Drop Schedule + Alert Preferences
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        SoftGlassCard(
                            modifier = Modifier.fillMaxWidth(),
                            accentTint = whatsAppGreen
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Text(
                                        text = if (isSundayToday) "Sunday Drop is Live Today" else "Automated Drop Schedule",
                                        color = Color(0xFFF8FAFC),
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = "Sunday Wraps drop every Sunday · Monthly Wraps drop at month-end · Yearly Wraps drop at year-end.",
                                        color = Color.White.copy(alpha = 0.64f),
                                        fontSize = 12.sp,
                                        lineHeight = 17.sp
                                    )
                                }
                                Spacer(modifier = Modifier.width(10.dp))
                                OutlinedButton(
                                    onClick = {
                                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                            !WeeklyShareDropWorker.hasNotificationPermission(context)
                                        ) {
                                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                        } else {
                                            val sent = WeeklyShareDropWorker.postInstantDropPreviewNotification(
                                                context = context,
                                                isMonthly = selectedPeriod == ShareRecapPeriod.MONTHLY
                                            )
                                            shareFeedback = if (sent) {
                                                "Test notification sent — check your phone shade!"
                                            } else {
                                                "Enable notifications in Android Settings."
                                            }
                                        }
                                    },
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, neonCyan.copy(alpha = 0.55f)),
                                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                                ) {
                                    Text(
                                        text = "Test Alert",
                                        color = neonCyan,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }

                        if (!shareFeedback.isNullOrBlank()) {
                            Text(
                                text = shareFeedback!!,
                                color = neonCyan,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }

                        SoftGlassCard(modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.fillMaxWidth()) {
                                StudioSectionHeader(title = "Alert Preferences")
                                Spacer(modifier = Modifier.height(4.dp))
                                StudioHairlineDivider()

                                AlertPrefSwitchRow(
                                    title = "Every Sunday Weekly Drop",
                                    description = "Notify every Sunday when your 7-day roast cards are ready to share.",
                                    checked = weeklyRecapEnabled,
                                    accent = whatsAppGreen,
                                    onCheckedChange = { AgentSettingsStore.setWeeklyRecapAlertsEnabled(context, it) }
                                )
                                StudioHairlineDivider()

                                AlertPrefSwitchRow(
                                    title = "End-of-Month Wrap Drop",
                                    description = "Notify at the end of each month when your monthly listening story and cards are ready.",
                                    checked = monthlyRecapEnabled,
                                    accent = electricPurple,
                                    onCheckedChange = { AgentSettingsStore.setMonthlyRecapAlertsEnabled(context, it) }
                                )
                                StudioHairlineDivider()

                                AlertPrefSwitchRow(
                                    title = "End-of-Year Wrap Drop",
                                    description = "Notify at year-end when your full Yearly Wrap story and cards are ready.",
                                    checked = yearlyRecapEnabled,
                                    accent = neonCyan,
                                    onCheckedChange = { AgentSettingsStore.setYearlyRecapAlertsEnabled(context, it) }
                                )
                                StudioHairlineDivider()

                                AlertPrefSwitchRow(
                                    title = "Library Recovery Digests",
                                    description = "Quiet grouped summaries when resting songs finish recovering or your Fresh library adjusts.",
                                    checked = vaultAlertsEnabled,
                                    accent = safeGreen,
                                    onCheckedChange = { AgentSettingsStore.setVaultRecoveryAlertsEnabled(context, it) }
                                )
                                StudioHairlineDivider()

                                AlertPrefSwitchRow(
                                    title = "Digest Quiet Hours (10 PM – 8 AM)",
                                    description = "Pause library digest notifications overnight so alerts stay unobtrusive.",
                                    checked = vaultQuietHoursEnabled,
                                    accent = neonCyan,
                                    onCheckedChange = { AgentSettingsStore.setVaultQuietHoursEnabled(context, it) }
                                )
                                StudioHairlineDivider()

                                AlertPrefSwitchRow(
                                    title = "Safe Listening Warnings",
                                    description = "Alert when continuous high-volume headroom gets low.",
                                    checked = hearingAlertsEnabled,
                                    accent = warnAmber,
                                    onCheckedChange = { AgentSettingsStore.setHearingAlertsEnabled(context, it) }
                                )
                                StudioHairlineDivider()

                                AlertPrefSwitchRow(
                                    title = "Sync & Permission Health",
                                    description = "Alert if music detection or background sync needs attention.",
                                    checked = syncAlertsEnabled,
                                    accent = neonCyan,
                                    onCheckedChange = { AgentSettingsStore.setSyncStatusAlertsEnabled(context, it) }
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(28.dp))
        }
    }
}

@Composable
private fun AlertPrefSwitchRow(
    title: String,
    description: String,
    checked: Boolean,
    accent: Color,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 12.dp, horizontal = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(text = title, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = Color(0xFFF8FAFC))
            Text(text = description, fontSize = 12.sp, color = Color.White.copy(alpha = 0.56f), lineHeight = 16.sp)
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color(0xFF0D0D0D),
                checkedTrackColor = accent,
                uncheckedThumbColor = Color.White.copy(alpha = 0.8f),
                uncheckedTrackColor = Color.White.copy(alpha = 0.16f)
            )
        )
    }
}
