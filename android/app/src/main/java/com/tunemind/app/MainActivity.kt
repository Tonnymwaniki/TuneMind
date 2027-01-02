package com.tunemind.app

import com.tunemind.app.data.local.ListeningJourneyStore
import com.tunemind.app.domain.execution.PlaylistTrackInput
import com.tunemind.app.provider.ListeningJourneyPlayback

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.tunemind.app.domain.voice.AgentSettingsStore
import com.tunemind.app.service.NotificationAccess
import com.tunemind.app.service.TuneMindListenerService
import com.tunemind.app.ui.AppHolder
import com.tunemind.app.ui.components.FloatingGlassDock
import com.tunemind.app.ui.onboarding.OnboardingScreen
import com.tunemind.app.ui.retention.MusicTimeMachineScreen
import com.tunemind.app.ui.review.PlayStoreReview
import com.tunemind.app.ui.screens.DopamineVaultScreen
import com.tunemind.app.ui.screens.FlowOverviewDestination
import com.tunemind.app.ui.screens.FlowPlaybackOutputScreen
import com.tunemind.app.ui.screens.PulseAgentScreen
import com.tunemind.app.ui.screens.RhythmDnaScreen
import com.tunemind.app.ui.theme.TuneMindTheme
import com.tunemind.app.util.PermissionUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import com.tunemind.app.billing.AiEntry
import com.tunemind.app.billing.aiEntry
import kotlinx.coroutines.withContext

/** Keep playback and saved pager state mounted while another screen owns the window. */
private fun Modifier.placeWhenVisible(visible: Boolean): Modifier = layout { measurable, constraints ->
    val child = measurable.measure(constraints)
    layout(child.width, child.height) {
        if (visible) child.placeRelative(0, 0)
    }
}

open class MainActivity : ComponentActivity() {

    private val playStoreReview = PlayStoreReview(this)
    private var startupError: Throwable? = null
    private val pendingRecoveryBundleFlow =
        kotlinx.coroutines.flow.MutableStateFlow<Bundle?>(null)
    private val pendingOpenNotificationsFlow =
        kotlinx.coroutines.flow.MutableStateFlow(false)
    private val pendingOpenVoiceOrbFlow =
        kotlinx.coroutines.flow.MutableStateFlow(false)
    private val pendingOpenPricingFlow =
        kotlinx.coroutines.flow.MutableStateFlow(false)
    private val pendingPricingTopUpsFlow =
        kotlinx.coroutines.flow.MutableStateFlow(false)
    private val pendingPricingReasonFlow =
        kotlinx.coroutines.flow.MutableStateFlow<String?>(null)

    private val pendingPulse = kotlinx.coroutines.flow.MutableStateFlow<String?>(null)

    private fun captureRecoveryIntent(intent: Intent?) {
        intent?.getStringExtra(com.tunemind.app.widget.MorningPulse.EXTRA)?.let {
            pendingPulse.value = it
            intent.removeExtra(com.tunemind.app.widget.MorningPulse.EXTRA)
        }
        if (intent?.getBooleanExtra(com.tunemind.app.provider.MusicPlayerAutoLauncher.EXTRA_OPEN_VOICE_ORB, false) == true) {
            pendingOpenVoiceOrbFlow.value = true
            intent.removeExtra(com.tunemind.app.provider.MusicPlayerAutoLauncher.EXTRA_OPEN_VOICE_ORB)
        }
        if (intent?.getBooleanExtra(com.tunemind.app.sync.WeeklyShareDropWorker.EXTRA_OPEN_NOTIFICATIONS, false) == true) {
            pendingOpenNotificationsFlow.value = true
            intent.removeExtra(com.tunemind.app.sync.WeeklyShareDropWorker.EXTRA_OPEN_NOTIFICATIONS)
            intent.removeExtra(com.tunemind.app.sync.WeeklyShareDropWorker.EXTRA_OPEN_SHARE_STUDIO)
        }
        if (intent?.getBooleanExtra(com.tunemind.app.sync.UpgradeNudgeNotificationWorker.EXTRA_OPEN_PRICING_SCREEN, false) == true) {
            pendingPricingTopUpsFlow.value = intent.getBooleanExtra(com.tunemind.app.sync.UpgradeNudgeNotificationWorker.EXTRA_OPEN_TOPUP_TAB, false)
            pendingPricingReasonFlow.value = intent.getStringExtra(com.tunemind.app.sync.UpgradeNudgeNotificationWorker.EXTRA_PRICING_REASON)
            pendingOpenPricingFlow.value = true
            intent.removeExtra(com.tunemind.app.sync.UpgradeNudgeNotificationWorker.EXTRA_OPEN_PRICING_SCREEN)
            intent.removeExtra(com.tunemind.app.sync.UpgradeNudgeNotificationWorker.EXTRA_OPEN_TOPUP_TAB)
            intent.removeExtra(com.tunemind.app.sync.UpgradeNudgeNotificationWorker.EXTRA_PRICING_REASON)
        }
        if (intent?.action == com.tunemind.app.provider.MusicPlayerAutoLauncher.ACTION_RECOVER_PLAYBACK_IN_TUNEMIND) {
            val extras = intent.extras ?: return
            pendingRecoveryBundleFlow.value = Bundle(extras)
            intent.action = Intent.ACTION_MAIN
        }
    }

    @OptIn(ExperimentalFoundationApi::class)
    override fun onCreate(savedInstanceState: Bundle?) {
        // 1. Initialize official AndroidX splash screen before super.onCreate
        val splashScreen = installSplashScreen()

        super.onCreate(savedInstanceState)
        AppHolder.context = applicationContext
        ProductAnalytics.foregroundCreated(applicationContext)
        captureRecoveryIntent(intent)

        var isInitializationComplete by mutableStateOf(false)

        // 2. Keep native splash on screen until core auth/settings/DB init finishes (zero double-splash)
        splashScreen.setKeepOnScreenCondition {
            !isInitializationComplete
        }

        // 3. Fast startup initialization (lightweight fast meta & settings, hard-capped so splash never hangs)
        lifecycleScope.launch {
            try {
                kotlinx.coroutines.withTimeoutOrNull(800L) {
                    withContext(Dispatchers.IO) {
                        com.tunemind.app.domain.voice.AgentSettingsStore.ensureLoaded(applicationContext)
                        com.tunemind.app.data.auth.TuneMindAuthSessionManager
                            .getInstance(applicationContext)
                            .ensureFastInitialized()
                    }
                }
            } finally {
                isInitializationComplete = true
            }
        }

        val defaultHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            Log.e("MainActivity", "UNCAUGHT EXCEPTION on thread ${thread.name}: ${throwable.message}", throwable)
            startupError = throwable
            defaultHandler?.uncaughtException(thread, throwable)
        }

        // Safe rebind attempt on IO thread without touching component enabled settings
        lifecycleScope.launch(Dispatchers.IO) {
            forceRebindListener(this@MainActivity)
        }

        enableEdgeToEdge()
        try {
            setContent {
                if (!isInitializationComplete) return@setContent
                var interceptedError by remember { mutableStateOf(startupError) }
                var showBrandSplash by rememberSaveable { mutableStateOf(true) }

                if (interceptedError != null) {
                    CrashDiagnosticsScreen(
                        error = interceptedError!!,
                        onRestart = {
                            interceptedError = null
                            startupError = null
                            com.tunemind.app.data.local.TuneMindDatabase.closeDatabase()
                            recreate()
                        }
                    )
                } else {
                    val context = LocalContext.current
                    val authSessionManager = remember {
                        com.tunemind.app.data.auth.TuneMindAuthSessionManager.getInstance(context)
                    }
                    val authSession by authSessionManager.sessionFlow.collectAsState()
                    val activePartitionKey by authSessionManager.activePartitionKeyFlow.collectAsState()
                    LaunchedEffect(authSession.userId, authSession.isSupabaseAuthenticated) { ProductAnalytics.resume(context) }

                    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
                    DisposableEffect(lifecycleOwner) {
                        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
                            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) {
                                lifecycleScope.launch(Dispatchers.IO) {
                                    authSessionManager.refreshSessionStateIfNeeded()
                                }
                            }
                        }
                        lifecycleOwner.lifecycle.addObserver(observer)
                        onDispose {
                            lifecycleOwner.lifecycle.removeObserver(observer)
                        }
                    }

                    var hasCompletedLaunchStartFlow by rememberSaveable {
                        mutableStateOf(authSession.hasCompletedStartFlow)
                    }
                    var hasPassedLaunchOnboardingGate by rememberSaveable {
                        mutableStateOf(!ALWAYS_SHOW_ONBOARDING_AFTER_SPLASH_FOR_TESTING)
                    }
                    val hasExplicitAccount = authSession.primaryProvider == "GOOGLE" ||
                        authSession.primaryProvider == "EMAIL"
                    val hasCompletedAccountGate = authSession.hasCompletedAccountOnboarding

                    // Returning users with a valid Google or Email account who finished onboarding once
                    // go directly from the brand splash into TuneMind without re-onboarding.
                    val isMainAppActive = authSession.isLoggedIn &&
                        hasExplicitAccount &&
                        hasPassedLaunchOnboardingGate &&
                        hasCompletedLaunchStartFlow &&
                        authSession.hasCompletedStartFlow &&
                        hasCompletedAccountGate

                    var showLegalOnOnboarding by rememberSaveable { mutableStateOf(false) }
                    var legalTabOnOnboarding by rememberSaveable { mutableStateOf(0) }
                    var shellReady by remember(activePartitionKey, isMainAppActive) { mutableStateOf(false) }

                    com.tunemind.app.ui.components.StudioWindowHost(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color(0xFF07020F))
                    ) {
                        if (!isMainAppActive) {
                            TuneMindTheme(
                                adaptiveState = remember {
                                    com.tunemind.app.ui.theme.AdaptiveThemeEngine.composeTheme(
                                        preferences = com.tunemind.app.ui.theme.ThemePreferences()
                                    )
                                }
                            ) {
                                Box(modifier = Modifier.fillMaxSize()) {
                                    OnboardingScreen(
                                        alwaysShowAuthFirst = ALWAYS_SHOW_ONBOARDING_AFTER_SPLASH_FOR_TESTING,
                                        isSplashFinished = !showBrandSplash,
                                        onComplete = {
                                            authSessionManager.markStartFlowCompleted()
                                            com.tunemind.app.ProductAnalytics.track(context, com.tunemind.app.ProductAnalytics.Event.onboarding_completed)
                                            authSessionManager.refreshSessionState()
                                            hasPassedLaunchOnboardingGate = true
                                            hasCompletedLaunchStartFlow = true
                                        },
                                        onOpenLegal = { tab ->
                                            legalTabOnOnboarding = tab
                                            showLegalOnOnboarding = true
                                        }
                                    )
                                    if (showLegalOnOnboarding) {
                                        androidx.activity.compose.BackHandler {
                                            showLegalOnOnboarding = false
                                        }
                                        com.tunemind.app.ui.screens.LegalAboutScreen(
                                            initialTab = legalTabOnOnboarding,
                                            onBack = { showLegalOnOnboarding = false }
                                        )
                                    }
                                }
                            }
                        } else {
                            key(activePartitionKey) {
                                TuneMindMainShell(
                                    activity = this@MainActivity,
                                    onPromptReady = { shellReady = it },
                                    activePartitionKey = activePartitionKey,
                                    authSession = authSession,
                                    pendingRecoveryBundleFlow = pendingRecoveryBundleFlow,
                                    pendingOpenNotificationsFlow = pendingOpenNotificationsFlow,
                                    pendingOpenVoiceOrbFlow = pendingOpenVoiceOrbFlow,
                                    onAccountSwitched = {
                                        this@MainActivity.viewModelStore.clear()
                                    },
                                    onSignedOutToAuth = {
                                        this@MainActivity.viewModelStore.clear()
                                        hasCompletedLaunchStartFlow = false
                                        hasPassedLaunchOnboardingGate = false
                                    }
                                )
                            }
                        }

                        Box(Modifier.align(Alignment.BottomCenter)) {
                            val ready = if (isMainAppActive) shellReady else !showLegalOnOnboarding
                            PlayUpdates(this@MainActivity, !showBrandSplash && ready &&
                                !com.tunemind.app.ui.components.hasStudioWindow())
                        }
                        if (showBrandSplash) {
                            com.tunemind.app.ui.components.TuneMindSplashOverlay(
                                onFinished = { showBrandSplash = false }
                            )
                        }
                    }
                }
            }
        } catch (t: Throwable) {
            Log.e("MainActivity", "Fatal content initialization error: ${t.message}", t)
            setContent {
                CrashDiagnosticsScreen(
                    error = t,
                    onRestart = {
                        startupError = null
                        com.tunemind.app.data.local.TuneMindDatabase.closeDatabase()
                        recreate()
                    }
                )
            }
        }
    }

    @OptIn(ExperimentalFoundationApi::class)
    @Composable
    private fun TuneMindMainShell(
        activity: ComponentActivity,
        onPromptReady: (Boolean) -> Unit,
        activePartitionKey: String,
        authSession: com.tunemind.app.data.auth.TuneMindUserSession,
        pendingRecoveryBundleFlow: kotlinx.coroutines.flow.MutableStateFlow<Bundle?>,
        pendingOpenNotificationsFlow: kotlinx.coroutines.flow.MutableStateFlow<Boolean>,
        pendingOpenVoiceOrbFlow: kotlinx.coroutines.flow.MutableStateFlow<Boolean>,
        onAccountSwitched: () -> Unit,
        onSignedOutToAuth: () -> Unit
    ) {
        val context = LocalContext.current
        val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
        val coroutineScope = rememberCoroutineScope()

        val vm: com.tunemind.app.ui.TuneMindViewModel = androidx.lifecycle.viewmodel.compose.viewModel(
            key = "tunemind_vm_$activePartitionKey",
            factory = com.tunemind.app.ui.TuneMindViewModelFactory()
        )
        val homeState by vm.homeState.collectAsState()
        val historyState by vm.historyState.collectAsState()
        val vaultState by vm.vaultState.collectAsState()
        val hearingInsights by vm.hearingInsightsState.collectAsState()
        val adaptiveState by vm.adaptiveThemeState.collectAsState()
        val themePreferences by vm.themePreferences.collectAsState()

        val shellLifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
        DisposableEffect(shellLifecycleOwner, vm) {
            val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
                when (event) {
                    androidx.lifecycle.Lifecycle.Event.ON_STOP -> vm.onAppBackgrounded()
                    androidx.lifecycle.Lifecycle.Event.ON_RESUME -> vm.onAppReturnedToForeground()
                    else -> Unit
                }
            }
            shellLifecycleOwner.lifecycle.addObserver(observer)
            onDispose {
                shellLifecycleOwner.lifecycle.removeObserver(observer)
            }
        }

        val listeningStats by vm.listeningStats.collectAsState()
        val cleanPlayHistory by vm.cleanPlayHistory.collectAsState()
        val crossAppLibraryTracks by vm.crossAppLibraryTracks.collectAsState()
        val detectedPlayerTabs by vm.detectedPlayerTabs.collectAsState()
        val aiDiscoveryCrate by vm.aiDiscoveryCrate.collectAsState()
        val savedAiRecommendations by vm.savedAiRecommendations.collectAsState()
        val isDiscovering by vm.isDiscovering.collectAsState()
        val forYouSyncError by vm.forYouSyncError.collectAsState()
        val tasteShiftSummary by vm.tasteShiftSummary.collectAsState()
        val libraryActionFeedback by vm.libraryActionFeedback.collectAsState()
        val manualFreshTracks by vm.manualFreshTracks.collectAsState()
        val freshExcludedKeys by vm.freshExcludedKeys.collectAsState()

        val playerPrefs = remember(activePartitionKey) {
            com.tunemind.app.data.auth.TuneMindAccountStorage.getUserPrefs(context, "tunemind_player_prefs")
        }
        var selectedTargetPlayer by remember {
            mutableStateOf(
                (playerPrefs.getString("target_player_pkg", "") ?: "").let { saved ->
                    if (saved.equals("tunemind_inapp", ignoreCase = true) || saved.equals(context.packageName, ignoreCase = true)) {
                        playerPrefs.edit().remove("target_player_pkg").apply()
                        ""
                    } else {
                        saved
                    }
                }
            )
        }

        var requestedScreenPage by remember { mutableStateOf<Int?>(null) }
        var requestedDopamineSubTab by remember { mutableStateOf<Int?>(null) }
        var requestedRhythmSubDeck by remember { mutableStateOf<Int?>(null) }
        var flowDestination by rememberSaveable(activePartitionKey) { mutableStateOf<FlowOverviewDestination?>(null) }
        var showSettingsScreen by remember { mutableStateOf(false) }
        var openSpotifySetupInSettings by remember { mutableStateOf(false) }
        var showProfileScreen by remember { mutableStateOf(false) }
        var showStatsScreen by remember { mutableStateOf(false) }
        var showWeeklyReportScreen by remember { mutableStateOf(false) }
        var showHearingScreen by remember { mutableStateOf(false) }
        var showMusicProfileScreen by remember { mutableStateOf(false) }
        var showSearchScreen by remember { mutableStateOf(false) }
        var showNowPlayingScreen by remember { mutableStateOf(false) }
        var showAgentCompanionScreen by remember { mutableStateOf(false) }
        var showPlaylistsScreen by remember { mutableStateOf(false) }
        var selectedPlaylistNavName by remember { mutableStateOf<String?>(null) }
        var showLegalScreen by remember { mutableStateOf(false) }
        var legalInitialTab by remember { mutableStateOf(0) }
        var showSupportScreen by remember { mutableStateOf(false) }
        var showRoadmapScreen by remember { mutableStateOf(false) }
        var showSubscriptionManagementScreen by remember { mutableStateOf(false) }
        var subscriptionUsageFirst by remember { mutableStateOf(false) }
        fun openSubscriptionManagement(usageFirst: Boolean = false) {
            subscriptionUsageFirst = usageFirst
            showSubscriptionManagementScreen = true
        }
        var showNotificationsScreen by remember { mutableStateOf(false) }
        var notificationsInitialTab by remember { mutableStateOf(0) }
        var focusedDailyInsight by remember { mutableStateOf<com.tunemind.app.domain.retention.DailyInsight?>(null) }
        var activeListeningStudioTab by remember { mutableStateOf<com.tunemind.app.ui.screens.ListeningStudioTab?>(null) }
        var activeListeningStudioDate by remember { mutableStateOf<java.time.LocalDate?>(null) }
        var activeWrapStoryPeriod by remember { mutableStateOf<com.tunemind.app.domain.wrap.WrapPeriodType?>(null) }
        var showAgentGuideSheet by remember { mutableStateOf(false) }
        var activeGuideSection by remember { mutableStateOf<com.tunemind.app.ui.components.TuneMindGuideSection?>(null) }
        var showWelcomeTour by remember(activePartitionKey) {
            mutableStateOf(false) // The optional guide stays available from Settings.
        }
        var currentPagerPage by remember { mutableStateOf(1) }

        val openGuideSection: (com.tunemind.app.ui.components.TuneMindGuideSection) -> Unit = { section ->
            activeGuideSection = section
            showAgentGuideSheet = true
        }

        val autonomousDjEnabled by AgentSettingsStore.autonomousDjEnabled.collectAsState()
        val kidsModeEnabled by AgentSettingsStore.kidsModeEnabled.collectAsState()
        val tuneMindPlaylists by vm.tuneMindPlaylists.collectAsState()
        val playbackLaunchFeedback by vm.playbackLaunchFeedback.collectAsState()
        val billingManager = remember(context) { com.tunemind.app.billing.TuneMindBillingManager.getInstance(context) }
        val snapshot by billingManager.state.collectAsState()
        val billingState = if (snapshot.entitlementOwner.isNotEmpty() &&
            snapshot.entitlementOwner != authSession.userId) com.tunemind.app.billing.BillingUiState() else snapshot
        val reviewer = billingState.reviewer
        LaunchedEffect(reviewer?.id, authSession.userId, lifecycleOwner) {
            if (reviewer == null || reviewer.owner != authSession.userId) return@LaunchedEffect
            lifecycleOwner.lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
                val manager = com.tunemind.app.billing.TuneMindBillingManager.getInstance(context)
                while (manager.state.value.reviewer?.id == reviewer.id) {
                    val currentRefreshBy = manager.state.value.reviewer?.refreshByMs ?: 0L
                    val waitMs = (currentRefreshBy - System.currentTimeMillis() - 18_000L).coerceIn(5_000L, 40_000L)
                    kotlinx.coroutines.delay(waitMs)
                    manager.refreshEntitlementFromBackend()
                }
            }
        }
        val accessUntil = maxOf(billingState.premiumAccessUntilMs, reviewer?.refreshByMs ?: 0L)
        var premiumExpired by remember(accessUntil) { mutableStateOf(false) }
        LaunchedEffect(accessUntil) {
            if (accessUntil <= 0L) return@LaunchedEffect
            val remaining = accessUntil - System.currentTimeMillis()
            if (remaining > 0L) kotlinx.coroutines.delay(remaining)
            val refreshed = com.tunemind.app.billing.TuneMindBillingManager.getInstance(context)
                .refreshEntitlementFromBackend()
            val refreshedUntil = maxOf(refreshed.premiumAccessUntilMs, refreshed.reviewer?.refreshByMs ?: 0L)
            if (refreshedUntil <= System.currentTimeMillis()) {
                premiumExpired = true
            }
        }
        val hasAiFeatureAccess = authSession.isSupabaseAuthenticated &&
            billingState.hasAiFeatureAccess && (billingState.aiOpenAccess || !premiumExpired || !billingState.paywallEnforced)
        val accessDecision = billingState.aiEntry(authSession.userId)
        var pendingChat by remember(authSession.userId) { mutableStateOf<String?>(null) }
        val requireAiFeatureAccess: () -> Boolean = {
            if (!authSession.isSupabaseAuthenticated) {
                com.tunemind.app.ui.feedback.TuneMindFeedbackCenter.showInfo("Sign in", "Sign in to use this feature.")
                false
            } else {
                when (billingManager.state.value.aiEntry(authSession.userId)) {
                    AiEntry.ALLOW -> true
                    AiEntry.UPGRADE -> { vm.openPaywall(); false }
                    AiEntry.CHECK -> {
                        vm.refreshBillingEntitlement(context)
                        com.tunemind.app.ui.feedback.TuneMindFeedbackCenter.showInfo(
                            "Checking access", "Connect to the internet and try again in a moment.")
                        false
                    }
                    AiEntry.UNAVAILABLE -> {
                        com.tunemind.app.ui.feedback.TuneMindFeedbackCenter.showInfo(
                            "AI unavailable", "Please try again later.")
                        false
                    }
                }
            }
        }
        val showPaywallSheet by vm.showPaywallSheet.collectAsState()
        val paywallTriggerReason by vm.paywallTriggerReason.collectAsState()
        var showPremiumWelcomeDialog by remember(activePartitionKey) { mutableStateOf(false) }

        LaunchedEffect(
            authSession.isSupabaseAuthenticated,
            authSession.userId,
            billingState.entitlementConfirmed,
            billingState.hasPaidAccess,
            billingState.hasActiveTrial,
            billingState.tier,
            billingState.premiumAccessUntilMs,
            billingState.trialEndsAtMs
        ) {
            if (authSession.isSupabaseAuthenticated && billingState.entitlementConfirmed) {
                val periodKey = when {
                    billingState.hasPaidAccess && billingState.premiumAccessUntilMs > 0L ->
                        "${billingState.tier.name}_${billingState.premiumAccessUntilMs}"
                    billingState.hasActiveTrial && billingState.trialEndsAtMs > 0L ->
                        "TRIAL_${billingState.trialEndsAtMs}"
                    else -> null
                }
                if (periodKey != null) {
                    val welcomedKey = playerPrefs.getString("welcomed_premium_period", null)
                    if (welcomedKey != periodKey) {
                        showPremiumWelcomeDialog = true
                    }
                }
            }
        }

        LaunchedEffect(Unit) {
            kotlinx.coroutines.delay(150L)
            withContext(Dispatchers.IO) {
                com.tunemind.app.domain.voice.AgentSettingsStore.ensureLoaded(context)
                com.tunemind.app.sync.SyncScheduler.scheduleSpotifyTokenKeepAlive(context)
                com.tunemind.app.sync.SyncScheduler.scheduleUpgradeNudgeChecks(context)
            }
            vm.initBilling(context)
        }

        LaunchedEffect(activePartitionKey, authSession.userId, authSession.isSupabaseAuthenticated) {
            kotlinx.coroutines.delay(250L)
            vm.refreshBillingEntitlement(context)
            withContext(Dispatchers.IO) {
                com.tunemind.app.data.supabase.SupabaseIntelligenceSyncManager.restoreUserAccountSnapshotFromCloud(context)
                com.tunemind.app.data.supabase.SupabaseIntelligenceSyncManager.syncTrackCardsAndPlaylistsToBackend(context)
                com.tunemind.app.provider.SpotifyPremiumConnectManager.syncAppDefaultClientId(context)
                com.tunemind.app.provider.SpotifyPremiumConnectManager.restoreConnectionFromCloudIfNeeded(context)
                if (com.tunemind.app.provider.SpotifyPremiumConnectManager.isConnected(context)) {
                    com.tunemind.app.data.ingestion.SpotifyLibrarySyncEngine.syncAll(
                        context = context,
                        forceRefresh = false,
                        minIntervalMs = 60 * 60 * 1000L
                    )
                }
            }
        }

        fun applyPlayerPreferenceUpdate(rawPlayer: String?, rememberDefault: Boolean) {
            val target = rawPlayer?.trim()?.takeIf { it.isNotBlank() } ?: return
            val registry = com.tunemind.app.provider.MusicProviderRegistry.getInstance(context)
            val matched = registry.getInstalledProviders().firstOrNull { p ->
                p.packageName.equals(target, ignoreCase = true) ||
                    p.providerId.equals(target, ignoreCase = true) ||
                    p.displayName.equals(target, ignoreCase = true) ||
                    p.displayName.contains(target, ignoreCase = true)
            }
            val resolvedPkg = matched?.packageName?.ifBlank { matched.providerId } ?: target
            val resolvedId = matched?.providerId ?: when {
                resolvedPkg.contains("boomplay", ignoreCase = true) -> "boomplay"
                resolvedPkg.contains("youtube", ignoreCase = true) -> "youtube_music"
                resolvedPkg.contains("audiomack", ignoreCase = true) -> "audiomack"
                resolvedPkg.contains("spotify", ignoreCase = true) -> "spotify"
                resolvedPkg.contains("local", ignoreCase = true) -> "local_files"
                else -> "spotify"
            }
            selectedTargetPlayer = resolvedPkg
            if (rememberDefault) {
                playerPrefs.edit().putString("target_player_pkg", resolvedPkg).apply()
                registry.selectPlayer(resolvedId, true)
            }
        }

        var playAnyTrackCallback: ((String, String, String?, String) -> Unit)? = null

        fun executeSingleAppToolAction(
            tool: com.tunemind.app.domain.execution.AgentToolCallPayload,
            isPrimaryTurnAction: Boolean = false
        ) {
            if (tool.remember_default_player == true && !tool.target_player.isNullOrBlank() && tool.action != "SELECT_MUSIC_PLAYER") {
                applyPlayerPreferenceUpdate(tool.target_player, rememberDefault = true)
            }
            when (tool.action) {
                "SELECT_MUSIC_PLAYER" -> {
                    applyPlayerPreferenceUpdate(
                        rawPlayer = tool.target_player,
                        rememberDefault = tool.remember_default_player != false
                    )
                }
                "OPEN_MUSIC_PLAYER_APP" -> {
                    val targetPkg = tool.target_player?.takeIf { it.isNotBlank() }
                        ?: selectedTargetPlayer.ifBlank { playerPrefs.getString("target_player_pkg", "") ?: "" }
                    if (targetPkg.isNotBlank()) {
                        runCatching {
                            val launchIntent = context.packageManager.getLaunchIntentForPackage(targetPkg)
                                ?.apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
                            if (launchIntent != null) {
                                context.startActivity(launchIntent)
                            }
                        }
                    }
                }
                "PAUSE_PLAYBACK" -> {
                    vm.setAgentPlaybackPaused()
                    if (!isPrimaryTurnAction) {
                        vm.pausePlayback()
                    }
                }
                "RESUME_PLAYBACK" -> {
                    vm.setAgentPlaybackResumed()
                    if (!isPrimaryTurnAction) {
                        vm.resumePlayback()
                    }
                }
                "SKIP_NEXT" -> {
                    if (!isPrimaryTurnAction) {
                        vm.skipNext()
                    }
                }
                "SKIP_PREVIOUS" -> {
                    if (!isPrimaryTurnAction) {
                        vm.skipPrev()
                    }
                }
                "LIKE_TRACK" -> {
                    val np = vm.homeState.value.nowPlaying
                    val lTitle = tool.track_title?.takeIf { it.isNotBlank() } ?: np?.title
                    val lArtist = tool.track_artist?.takeIf { it.isNotBlank() } ?: np?.artist ?: ""
                    if (!lTitle.isNullOrBlank() && lTitle != "Standing By") {
                        vm.saveTrackToCrossAppLiked(
                            title = lTitle,
                            artist = lArtist,
                            sourcePkg = tool.target_player ?: np?.sourcePackage,
                            trackId = tool.track_id ?: np?.trackId
                        )
                        vm.addToFresh(
                            title = lTitle,
                            artist = lArtist,
                            sourcePackage = tool.target_player ?: np?.sourcePackage,
                            spotifyUri = tool.spotify_uri ?: np?.spotifyUri,
                            trackId = tool.track_id ?: np?.trackId
                        )
                        if (com.tunemind.app.provider.SpotifyPremiumConnectManager.isConnected(context)) {
                            val likeUri = tool.spotify_uri ?: np?.spotifyUri
                            coroutineScope.launch(Dispatchers.IO) {
                                com.tunemind.app.provider.SpotifyPremiumConnectManager.likeTrackOnSpotify(
                                    context = context,
                                    title = lTitle,
                                    artist = lArtist,
                                    spotifyUri = likeUri
                                )
                            }
                        }
                    }
                }
                "UNLIKE_TRACK" -> {
                    val np = vm.homeState.value.nowPlaying
                    val uTitle = tool.track_title?.takeIf { it.isNotBlank() } ?: np?.title
                    val uArtist = tool.track_artist?.takeIf { it.isNotBlank() } ?: np?.artist ?: ""
                    if (!uTitle.isNullOrBlank() && uTitle != "Standing By") {
                        val canonicalKey = com.tunemind.app.domain.model.TrackIdentityResolver
                            .buildNormalizedMatchKey(uTitle, uArtist)
                        vm.toggleLibraryTrackLike(canonicalKey, liked = false)
                        if (com.tunemind.app.provider.SpotifyPremiumConnectManager.isConnected(context)) {
                            val unlikeUri = tool.spotify_uri ?: np?.spotifyUri
                            coroutineScope.launch(Dispatchers.IO) {
                                com.tunemind.app.provider.SpotifyPremiumConnectManager.unlikeTrackOnSpotify(
                                    context = context,
                                    title = uTitle,
                                    artist = uArtist,
                                    spotifyUri = unlikeUri
                                )
                            }
                        }
                    }
                }
                "PLAY_SPOTIFY_CONTEXT" -> {
                    if (!isPrimaryTurnAction) {
                        val ctxUri = tool.context_uri?.takeIf { it.isNotBlank() }
                            ?: tool.spotify_uri?.takeIf { it.isNotBlank() }
                        if (!ctxUri.isNullOrBlank()) {
                            coroutineScope.launch(Dispatchers.IO) {
                                com.tunemind.app.provider.SpotifyPremiumConnectManager.playSpotifyContextSilently(
                                    context = context,
                                    contextUri = ctxUri,
                                    shuffleEnabled = tool.shuffle_enabled
                                )
                            }
                        }
                    }
                }
                "SET_SHUFFLE" -> {
                    val shuffleTarget = tool.shuffle_enabled ?: true
                    coroutineScope.launch(Dispatchers.IO) {
                        com.tunemind.app.provider.SpotifyPremiumConnectManager.setShuffle(
                            context = context,
                            enabled = shuffleTarget
                        )
                    }
                }
                "SET_REPEAT_MODE" -> {
                    val mode = tool.repeat_mode?.takeIf { it.isNotBlank() } ?: "off"
                    coroutineScope.launch(Dispatchers.IO) {
                        com.tunemind.app.provider.SpotifyPremiumConnectManager.setRepeatMode(
                            context = context,
                            mode = mode
                        )
                    }
                }
                "SEEK_TO_POSITION" -> {
                    if (!isPrimaryTurnAction) {
                        val posMs = tool.seek_position_ms
                        val deltaMs = tool.seek_delta_ms
                        val np = vm.homeState.value.nowPlaying
                        if (com.tunemind.app.provider.TuneMindInAppPlayer.hasActiveTrack() ||
                            com.tunemind.app.provider.TuneMindYouTubeEmbedController.hasActiveVideo()
                        ) {
                            val cur = np?.positionMs ?: 0L
                            val dest = (posMs ?: (cur + (deltaMs ?: 0L))).coerceAtLeast(0L)
                            vm.seekTo(dest)
                        } else if (com.tunemind.app.provider.SpotifyPremiumConnectManager.isConnectedAndPremium(context)) {
                            coroutineScope.launch(Dispatchers.IO) {
                                com.tunemind.app.provider.SpotifyPremiumConnectManager.seekPlayback(
                                    context = context,
                                    positionMs = posMs,
                                    deltaMs = deltaMs
                                )
                            }
                        } else {
                            val cur = np?.positionMs ?: 0L
                            val dest = (posMs ?: (cur + (deltaMs ?: 0L))).coerceAtLeast(0L)
                            vm.seekTo(dest)
                        }
                    }
                }
                "TRANSFER_SPOTIFY_DEVICE" -> {
                    coroutineScope.launch(Dispatchers.IO) {
                        com.tunemind.app.provider.SpotifyPremiumConnectManager.transferPlaybackDevice(
                            context = context,
                            deviceId = tool.device_id,
                            deviceName = tool.device_name
                        )
                    }
                }
                "LAUNCH_DOPAMINE_CAPSULE" -> {
                    vm.compileDopamineCapsule()
                    requestedScreenPage = 0
                    requestedDopamineSubTab = 0
                }
                "REFRESH_FOR_YOU_PICKS" -> {
                    vm.triggerChronoDiscovery(forceRefresh = true)
                    requestedScreenPage = 0
                    requestedDopamineSubTab = 2
                }
                "QUARANTINE_TO_VAULT" -> {
                    val np = vm.homeState.value.nowPlaying
                    val qTitle = tool.track_title ?: np?.title
                    val qArtist = tool.track_artist ?: np?.artist ?: ""
                    if (!qTitle.isNullOrBlank()) {
                        vm.quarantineTrack(
                            title = qTitle,
                            artist = qArtist,
                            sourcePackage = np?.sourcePackage,
                            spotifyUri = np?.spotifyUri,
                            trackId = np?.trackId
                        )
                    }
                }
                "RESTORE_FROM_VAULT" -> {
                    val rTitle = tool.track_title ?: ""
                    vm.restoreTrackFromVaultByTitle(rTitle)
                }
                "SHIFT_ATMOSPHERE" -> {
                    val pid = tool.palette_id
                    if (!pid.isNullOrBlank()) {
                        vm.setAtmospherePaletteById(pid)
                    } else {
                        vm.cycleAtmospherePalette()
                    }
                }
                "SET_THEME_COLOR" -> {
                    val hex = tool.custom_accent_hex
                    val behavior = when (tool.theme_behavior?.uppercase()) {
                        "FIXED" -> com.tunemind.app.ui.theme.ThemeBehavior.FIXED
                        "ADAPTIVE" -> com.tunemind.app.ui.theme.ThemeBehavior.ADAPTIVE
                        "TIME_BASED" -> com.tunemind.app.ui.theme.ThemeBehavior.TIME_BASED
                        else -> null
                    }
                    vm.setCustomThemeAccentHex(hex, behavior)
                }
                "TOGGLE_STAY_IN_TUNEMIND" -> {
                    val target = tool.stay_in_tunemind_enabled
                        ?: !AgentSettingsStore.isStayInTuneMindEnabled(context)
                    AgentSettingsStore.setStayInTuneMindEnabled(context, target)
                }
                "TOGGLE_STRICT_NO_APP_SWITCH" -> {
                    val target = tool.strict_no_app_switch_enabled
                        ?: !AgentSettingsStore.isStrictNoAppSwitchEnabled(context)
                    AgentSettingsStore.setStrictNoAppSwitchEnabled(context, target)
                }
                "CREATE_TUNEMIND_PLAYLIST", "ADD_TO_TUNEMIND_PLAYLIST" -> {
                    val targetName = tool.playlist_name?.takeIf { it.isNotBlank() } ?: "TuneMind Mix"
                    val resolvedTracks = when {
                        tool.playlist_tracks.isNotEmpty() -> tool.playlist_tracks
                        !tool.track_title.isNullOrBlank() -> listOf(
                            com.tunemind.app.domain.execution.PlaylistTrackInput(
                                title = tool.track_title,
                                artist = tool.track_artist.orEmpty(),
                                spotify_uri = tool.spotify_uri,
                                track_id = tool.track_id
                            )
                        )
                        else -> {
                            val np = vm.homeState.value.nowPlaying
                            val npTitle = np?.title
                            if (!npTitle.isNullOrBlank() && npTitle != "Standing By") {
                                listOf(
                                    com.tunemind.app.domain.execution.PlaylistTrackInput(
                                        title = npTitle,
                                        artist = np.artist.orEmpty(),
                                        spotify_uri = np.spotifyUri,
                                        track_id = np.trackId,
                                        source_player = np.sourcePackage
                                    )
                                )
                            } else {
                                emptyList()
                            }
                        }
                    }
                    vm.createOrAddToTuneMindPlaylistAsync(
                        name = targetName,
                        description = tool.playlist_description.orEmpty(),
                        moodOrAudience = tool.mood_or_audience.orEmpty(),
                        tracks = resolvedTracks,
                        appendIfExists = true
                    ) {
                        if (tool.open_playlist_screen != false) {
                            coroutineScope.launch {
                                selectedPlaylistNavName = targetName
                                showPlaylistsScreen = true
                            }
                        }
                    }
                }
                "REMOVE_FROM_TUNEMIND_PLAYLIST" -> {
                    val query = tool.playlist_name?.trim().orEmpty()
                    val match = vm.tuneMindPlaylists.value.firstOrNull {
                        it.playlist.name.equals(query, ignoreCase = true) ||
                            (query.isNotBlank() && it.playlist.name.contains(query, ignoreCase = true))
                    } ?: vm.tuneMindPlaylists.value.firstOrNull()
                    val targetTrackTitle = tool.track_title?.takeIf { it.isNotBlank() }
                        ?: vm.homeState.value.nowPlaying?.title.orEmpty()
                    if (match != null && targetTrackTitle.isNotBlank()) {
                        val entry = match.tracks.firstOrNull {
                            it.title.equals(targetTrackTitle, ignoreCase = true) ||
                                it.title.contains(targetTrackTitle, ignoreCase = true)
                        }
                        if (entry != null) {
                            vm.removeTrackFromTuneMindPlaylist(match.playlist.playlistId, entry.entryId)
                        }
                    }
                }
                "RENAME_TUNEMIND_PLAYLIST" -> {
                    val query = tool.playlist_name?.trim().orEmpty()
                    val newName = tool.new_playlist_name?.trim().orEmpty()
                    val match = vm.tuneMindPlaylists.value.firstOrNull {
                        it.playlist.name.equals(query, ignoreCase = true) ||
                            (query.isNotBlank() && it.playlist.name.contains(query, ignoreCase = true))
                    }
                    if (match != null && newName.isNotBlank()) {
                        vm.renameTuneMindPlaylist(match.playlist.playlistId, newName)
                    }
                }
                "DELETE_TUNEMIND_PLAYLIST" -> {
                    val query = tool.playlist_name?.trim().orEmpty()
                    val match = vm.tuneMindPlaylists.value.firstOrNull {
                        it.playlist.name.equals(query, ignoreCase = true) ||
                            (query.isNotBlank() && it.playlist.name.contains(query, ignoreCase = true))
                    }
                    if (match != null) {
                        vm.deleteTuneMindPlaylist(match.playlist.playlistId)
                    }
                }
                "PLAY_TUNEMIND_PLAYLIST" -> {
                    val query = tool.playlist_name?.trim().orEmpty()
                    val match = vm.tuneMindPlaylists.value.firstOrNull {
                        it.playlist.name.equals(query, ignoreCase = true) ||
                            (query.isNotBlank() && it.playlist.name.contains(query, ignoreCase = true))
                    } ?: vm.tuneMindPlaylists.value.firstOrNull()
                    if (match != null) {
                        val chosenPkg = tool.target_player?.takeIf { it.isNotBlank() }
                            ?: playerPrefs.getString("target_player_pkg", "spotify")
                            ?: "tunemind_inapp"
                        vm.playTuneMindPlaylist(match, chosenPkg) { title, artist, uri, pkg ->
                            coroutineScope.launch {
                                if (isPrimaryTurnAction) {
                                    kotlinx.coroutines.delay(2200L)
                                }
                                playAnyTrackCallback?.invoke(title, artist, uri, pkg)
                            }
                        }
                    }
                }
                "QUEUE_TRACKS" -> {
                    val tracksToQueue = when {
                        tool.queue_tracks.isNotEmpty() -> tool.queue_tracks
                        !tool.track_title.isNullOrBlank() -> listOf(
                            com.tunemind.app.domain.execution.PlaylistTrackInput(
                                title = tool.track_title,
                                artist = tool.track_artist.orEmpty(),
                                spotify_uri = tool.spotify_uri
                            )
                        )
                        else -> emptyList()
                    }
                    tracksToQueue.reversed().forEach { qt ->
                        vm.enqueueUpNextTrack(
                            title = qt.title,
                            artist = qt.artist,
                            spotifyUri = qt.spotify_uri,
                            reason = "Queued by TuneMind",
                            freshnessPercent = 96,
                            playNext = true
                        )
                    }
                    if (tracksToQueue.isNotEmpty() &&
                        com.tunemind.app.provider.SpotifyPremiumConnectManager.isConnectedAndPremium(context)
                    ) {
                        coroutineScope.launch(Dispatchers.IO) {
                            tracksToQueue.forEach { qt ->
                                com.tunemind.app.provider.SpotifyPremiumConnectManager.queueTrack(
                                    context = context,
                                    title = qt.title,
                                    artist = qt.artist,
                                    spotifyUri = qt.spotify_uri
                                )
                            }
                        }
                    }
                }
                "PLAY_NEXT_IN_QUEUE" -> {
                    val chosenPkg = tool.target_player?.takeIf { it.isNotBlank() }
                        ?: selectedTargetPlayer.ifBlank { null }
                    vm.playNextFromQueue(chosenPkg)
                }
                "CLEAR_UP_NEXT_QUEUE" -> {
                    val snapshot = vm.compileDopamineCapsule().tracks
                    snapshot.forEach { t ->
                        vm.removeFromUpNextQueue(t)
                    }
                }
                "SET_SLEEP_TIMER" -> {
                    val mins = tool.sleep_timer_minutes ?: 0
                    if (mins > 0) {
                        vm.startSleepTimerMinutes(mins)
                    } else {
                        vm.cancelSleepTimer()
                    }
                }
                "OPEN_SETTINGS" -> {
                    showProfileScreen = true
                    showSettingsScreen = true
                }
                "OPEN_SPOTIFY_CONNECT_GUIDE" -> {
                    openSpotifySetupInSettings = true
                    showProfileScreen = true
                    showSettingsScreen = true
                }
                "SYNC_SPOTIFY_LIBRARY" -> {
                    if (com.tunemind.app.provider.SpotifyPremiumConnectManager.isConnected(context)) {
                        vm.syncSpotifyLibraryNow(forceRefresh = true)
                        if (tool.open_playlist_screen == true) {
                            showSettingsScreen = false
                            showProfileScreen = false
                            showPlaylistsScreen = true
                        }
                    } else {
                        openSpotifySetupInSettings = true
                        showProfileScreen = true
                        showSettingsScreen = true
                    }
                }
                "EXPORT_PLAYLIST_TO_SPOTIFY" -> {
                    if (com.tunemind.app.provider.SpotifyPremiumConnectManager.isConnected(context)) {
                        vm.exportTuneMindPlaylistToSpotify(tool.playlist_name.orEmpty())
                    } else {
                        openSpotifySetupInSettings = true
                        showProfileScreen = true
                        showSettingsScreen = true
                    }
                }
                "NAVIGATE_SCREEN" -> {
                    val screen = tool.target_screen?.uppercase() ?: ""
                    when {
                        screen.contains("SETTING") -> {
                            showProfileScreen = true
                            showSettingsScreen = true
                        }
                        screen.contains("SEARCH") || screen.contains("FIND") -> {
                            showSettingsScreen = false
                            showSearchScreen = true
                        }
                        screen.contains("NOW_PLAYING") || screen.contains("MINI_PLAYER") || screen.contains("QUEUE") -> {
                            showNowPlayingScreen = true
                        }
                        screen.contains("NOTIF") || screen.contains("ALERT") -> {
                            showSettingsScreen = false
                            showProfileScreen = true
                            showNotificationsScreen = true
                        }
                        screen.contains("SUPPORT") || screen.contains("HELP") || screen.contains("FEEDBACK") -> {
                            showSettingsScreen = false
                            showProfileScreen = true
                            showSupportScreen = true
                        }
                        screen.contains("LEGAL") || screen.contains("PRIVACY") || screen.contains("TERM") -> {
                            legalInitialTab = if (screen.contains("TERM")) 1 else 0
                            showLegalScreen = true
                        }
                        screen.contains("TUNEMIND_PLAYLIST") || screen.contains("MY_PLAYLIST") || screen == "PLAYLISTS" || screen == "PLAYLIST" -> {
                            showSettingsScreen = false
                            showProfileScreen = false
                            showStatsScreen = false
                            selectedPlaylistNavName = tool.playlist_name?.takeIf { it.isNotBlank() }
                            showPlaylistsScreen = true
                        }
                        screen.contains("STAT") || screen.contains("LISTENING_SUMMARY") -> {
                            showSettingsScreen = false
                            showProfileScreen = false
                            showWeeklyReportScreen = false
                            showHearingScreen = false
                            showMusicProfileScreen = false
                            showStatsScreen = true
                        }
                        screen.contains("WEEKLY") || screen.contains("RECAP") -> {
                            showSettingsScreen = false
                            showWeeklyReportScreen = true
                        }
                        screen.contains("HEARING") || screen.contains("EAR") -> {
                            showSettingsScreen = false
                            showHearingScreen = true
                        }
                        screen.contains("TASTE") -> {
                            showSettingsScreen = false
                            showMusicProfileScreen = true
                        }
                        screen.contains("PROFILE") || screen.contains("ACCOUNT") -> {
                            showSettingsScreen = false
                            showProfileScreen = true
                        }
                        else -> {
                            showAgentCompanionScreen = false
                            showSettingsScreen = false
                            showProfileScreen = false
                            showStatsScreen = false
                            showWeeklyReportScreen = false
                            showHearingScreen = false
                            showMusicProfileScreen = false
                            showSearchScreen = false
                            showNowPlayingScreen = false
                            showPlaylistsScreen = false
                            showNotificationsScreen = false
                            showSupportScreen = false
                            showLegalScreen = false
                            when {
                                screen.contains("FOR_YOU") || screen.contains("SUGGEST") || screen.contains("DISCOVER") -> {
                                    requestedScreenPage = 0
                                    requestedDopamineSubTab = 2
                                }
                                screen.contains("RESTING") || screen.contains("VAULT") || screen.contains("COOL") -> {
                                    requestedScreenPage = 0
                                    requestedDopamineSubTab = 1
                                }
                                screen.contains("FRESH") || screen.contains("DOPAMINE") -> {
                                    requestedScreenPage = 0
                                    requestedDopamineSubTab = 0
                                }
                                screen.contains("SPOTIFY") || screen.contains("LIBRARY") || screen.contains("PLAYLIST") -> {
                                    requestedScreenPage = 2
                                    requestedRhythmSubDeck = 1
                                }
                                screen.contains("HISTORY") -> {
                                    requestedScreenPage = 2
                                    requestedRhythmSubDeck = 2
                                }
                                screen.contains("RHYTHM") || screen.contains("DNA") -> {
                                    requestedScreenPage = 2
                                    requestedRhythmSubDeck = 0
                                }
                                else -> {
                                    requestedScreenPage = 1
                                }
                            }
                        }
                    }
                }
            }
        }

        // Foreground Voice Agent & Orchestrator Lifecycle (allocated ONLY after entering main app)
        val agentVoiceManager = remember(context) {
            com.tunemind.app.domain.voice.AgentVoiceManager(
                context = context,
                getNowPlaying = { vm.homeState.value.nowPlaying },
                getRecentTracks = { vm.historyState.value.tracks.ifEmpty { vm.homeState.value.recentTracks } },
                getHearingInsights = { vm.getFreshHearingInsightsNow() },
                getVaultTracks = { vm.vaultState.value },
                getDopamineCapsule = { vm.compileDopamineCapsule() },
                getForYouPicks = { vm.aiDiscoveryCrate.value },
                getCrossAppLibraryTracks = { vm.crossAppLibraryTracks.value },
                getDetectedPlayerTabs = { vm.detectedPlayerTabs.value },
                getListeningStats = {
                    vm.refreshLiveListeningStatsNow()
                    vm.listeningStats.value
                },
                getCleanPlayHistory = { vm.cleanPlayHistory.value },
                getTuneMindPlaylists = { vm.tuneMindPlaylists.value },
                getSleepTimerRemainingMinutes = {
                    vm.sleepTimerEndsAtMs.value?.let { endMs ->
                        ((endMs - System.currentTimeMillis()) / 60_000L).toInt().coerceAtLeast(1)
                    }
                },
                getAppState = {
                    val prefs = vm.themePreferences.value
                    val screenName = when {
                        showAgentCompanionScreen -> "AGENT_COMPANION"
                        showLegalScreen -> "LEGAL"
                        showSupportScreen -> "SUPPORT"
                        showRoadmapScreen -> "ROADMAP"
                        showNotificationsScreen -> "NOTIFICATIONS"
                        showSettingsScreen -> "SETTINGS"
                        showProfileScreen -> "PROFILE"
                        showPlaylistsScreen -> "TUNEMIND_PLAYLISTS"
                        showSearchScreen -> "SEARCH"
                        showNowPlayingScreen -> "NOW_PLAYING"
                        showWeeklyReportScreen -> "WEEKLY_REPORT"
                        showHearingScreen -> "HEARING_HEALTH"
                        showMusicProfileScreen -> "MUSIC_PROFILE"
                        showStatsScreen -> "STATS"
                        currentPagerPage == 0 -> "DOPAMINE_VAULT"
                        currentPagerPage == 2 -> "RHYTHM_DNA"
                        else -> "PULSE_AGENT"
                    }
                    org.json.JSONObject().apply {
                        put("current_screen", screenName)
                        put("theme_behavior", prefs.behavior.name)
                        put("palette_id", vm.adaptiveThemeState.value.activePalette.id)
                        put("custom_accent_hex", prefs.customAccentHex ?: "")
                        put("autonomous_dj_enabled", AgentSettingsStore.isAutonomousDjEnabled(context))
                        put("stay_in_tunemind_enabled", AgentSettingsStore.isStayInTuneMindEnabled(context))
                        put("strict_no_app_switch_enabled", AgentSettingsStore.isStrictNoAppSwitchEnabled(context))
                        put("prefer_in_app_player_enabled", AgentSettingsStore.isPreferInAppPlayerEnabled(context))
                        put("kids_mode_enabled", AgentSettingsStore.isKidsModeEnabled(context))
                        put("tunemind_playlists_count", vm.tuneMindPlaylists.value.size)
                        put(
                            "inapp_player_active",
                            com.tunemind.app.provider.TuneMindInAppPlayer.isPlaying() ||
                                com.tunemind.app.provider.TuneMindYouTubeEmbedController.isPlaying()
                        )
                        val spotifyConnectStatus = com.tunemind.app.provider.SpotifyPremiumConnectManager.ensureLoaded(context)
                        put("spotify_connected", spotifyConnectStatus.isConnected)
                        put("spotify_premium_connected", spotifyConnectStatus.isConnected && spotifyConnectStatus.isPremium)
                        put("spotify_account_tier", spotifyConnectStatus.accountTierLabel)
                        put("spotify_user_name", spotifyConnectStatus.displayName)
                        put("spotify_last_device_name", spotifyConnectStatus.lastDeviceName)
                        put("spotify_cloud_backup_synced", spotifyConnectStatus.cloudBackedUp)
                        put("spotify_last_error", spotifyConnectStatus.lastError ?: "")
                        put("spotify_free_open_in_spotify", AgentSettingsStore.isSpotifyFreeOpenInSpotifyEnabled(context))
                        put("inapp_youtube_active", com.tunemind.app.provider.TuneMindYouTubeEmbedController.isPlaying())
                        put("detected_players_count", vm.detectedPlayerTabs.value.size)
                    }
                },
                onTrackDispatched = { title, artist, sourcePlayer ->
                    vm.setAgentActiveTrack(title, artist, sourcePlayer)
                },
                onToolActionExecuted = { toolCall ->
                    executeSingleAppToolAction(toolCall, isPrimaryTurnAction = true)
                    toolCall.extra_actions.forEach { extra ->
                        executeSingleAppToolAction(extra, isPrimaryTurnAction = false)
                    }
                },
                onPlaybackLaunchResult = { result ->
                    vm.reportPlaybackLaunchResult(result)
                },
                onProTrialRequired = { reason ->
                    val access = billingManager.state.value
                    if (access.aiEntry(access.entitlementOwner) == AiEntry.UPGRADE) {
                        vm.openPaywall(reason)
                    } else {
                        vm.refreshBillingEntitlement(context)
                        com.tunemind.app.ui.feedback.TuneMindFeedbackCenter.showInfo("Chat unavailable", reason)
                    }
                }
            )
        }
        val realtimeVoiceAgent = remember(context) {
            com.tunemind.app.domain.voice.RealtimeVoiceAgent(context)
        }
        val realtimeState by realtimeVoiceAgent.uiState.collectAsState()
        val orchestrator = remember(agentVoiceManager) {
            com.tunemind.app.domain.voice.AgentOrchestrator(
                context = context,
                agentVoiceManager = agentVoiceManager,
                getNowPlaying = { vm.homeState.value.nowPlaying }
            )
        }
        val agentState by agentVoiceManager.agentState.collectAsState()
        val flowAnalysis by agentVoiceManager.flowAnalysisFlow.collectAsState()
        val agentSatiety by agentVoiceManager.agentSatietyFlow.collectAsState()
        val pendingProposedTrack by agentVoiceManager.pendingProposedTrackFlow.collectAsState()
        val accountChatMessages by agentVoiceManager.chatMessagesFlow.collectAsState()
        val accountThinkingSteps by agentVoiceManager.thinkingStepsFlow.collectAsState()
        val accountChatThreads by agentVoiceManager.savedChatThreadsFlow.collectAsState()
        val activeChatThreadId by agentVoiceManager.activeChatThreadIdFlow.collectAsState()
        val chatOwner = authSession.userId.takeIf { hasAiFeatureAccess && it.isNotBlank() }
        val savedJourneyState by ListeningJourneyStore.state.collectAsState()
        val journey = savedJourneyState.journey.takeIf { chatOwner != null && savedJourneyState.owner == chatOwner }
        val localJourneyPosition by ListeningJourneyPlayback.localPosition.collectAsState()
        LaunchedEffect(context, chatOwner) {
            ListeningJourneyPlayback.initialize(context)
            ListeningJourneyPlayback.stopForAccountChange()
            ListeningJourneyStore.bind(context, chatOwner)
        }
        val boundChatOwner by agentVoiceManager.chatOwnerFlow.collectAsState()
        var detectiveOpen by remember(chatOwner) { mutableStateOf(false) }
        val chatMessages = if (boundChatOwner == chatOwner) accountChatMessages else emptyList()
        val thinkingSteps = if (boundChatOwner == chatOwner) accountThinkingSteps else emptyList()
        val savedChatThreads = if (boundChatOwner == chatOwner) accountChatThreads else emptyList()
        androidx.compose.runtime.LaunchedEffect(agentVoiceManager, chatOwner) {
            agentVoiceManager.bindChatAccount(chatOwner)
        }
        LaunchedEffect(chatOwner, activeChatThreadId, authSession.userId) {
            if (realtimeVoiceAgent.uiState.value.isSessionActive) realtimeVoiceAgent.stopSession()
        }
        LaunchedEffect(hasAiFeatureAccess, authSession.userId) {
            if (!hasAiFeatureAccess) {
                showAgentCompanionScreen = false
                if (realtimeVoiceAgent.uiState.value.isSessionActive ||
                    realtimeVoiceAgent.uiState.value.phase == com.tunemind.app.domain.voice.RealtimePhase.CONNECTING
                ) realtimeVoiceAgent.stopSession()
            }
        }

        var selectedAgentModeTab by remember { mutableStateOf(com.tunemind.app.ui.screens.AgentModeTab.CHAT) }
        var awaitingOrbPermission by remember { mutableStateOf(false) }
        val voiceReadyHaptics = androidx.compose.ui.platform.LocalHapticFeedback.current
        LaunchedEffect(realtimeState.isStreamReady) {
            if (realtimeState.isStreamReady && showAgentCompanionScreen &&
                selectedAgentModeTab == com.tunemind.app.ui.screens.AgentModeTab.VOICE
            ) {
                voiceReadyHaptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.TextHandleMove)
            }
        }
        LaunchedEffect(showAgentCompanionScreen, selectedAgentModeTab, chatOwner) {
            if (showAgentCompanionScreen && selectedAgentModeTab == com.tunemind.app.ui.screens.AgentModeTab.VOICE &&
                chatOwner != null
            ) realtimeVoiceAgent.prepareConnection()
        }
        LaunchedEffect(showAgentCompanionScreen) {
            if (!showAgentCompanionScreen) {
                selectedAgentModeTab = com.tunemind.app.ui.screens.AgentModeTab.CHAT
                awaitingOrbPermission = false
                if (realtimeVoiceAgent.uiState.value.isSessionActive) realtimeVoiceAgent.stopSession()
            }
        }
        val updateAgentModeTab: (com.tunemind.app.ui.screens.AgentModeTab) -> Unit = mode@{ newTab ->
            if (newTab == com.tunemind.app.ui.screens.AgentModeTab.VOICE && !requireAiFeatureAccess()) return@mode
            if (newTab != com.tunemind.app.ui.screens.AgentModeTab.VOICE) {
                awaitingOrbPermission = false
                if (realtimeVoiceAgent.uiState.value.isSessionActive) realtimeVoiceAgent.stopSession()
            }
            selectedAgentModeTab = newTab
            // 1-tap Voice entry from Chat (like ChatGPT): connect immediately when switching into Voice Mode
            if (newTab == com.tunemind.app.ui.screens.AgentModeTab.VOICE &&
                !realtimeVoiceAgent.uiState.value.isSessionActive
            ) {
                val hasMic = androidx.core.content.ContextCompat.checkSelfPermission(
                    context,
                    android.Manifest.permission.RECORD_AUDIO
                ) == android.content.pm.PackageManager.PERMISSION_GRANTED
                if (hasMic) {
                    agentVoiceManager.setForegroundActive(false)
                    realtimeVoiceAgent.startSession()
                }
            }
        }
        DisposableEffect(realtimeVoiceAgent, agentVoiceManager) {
            realtimeVoiceAgent.bindChatBridge(
                provideContext = { agentVoiceManager.buildRecentChatContextForVoice(6) },
                onTurnRecorded = { isUser, text, tracks, playlistName, reasoningSteps, newsWireCards, idolPulseCards ->
                    agentVoiceManager.recordRealtimeVoiceTurn(
                        isUser = isUser,
                        text = text,
                        tracks = tracks,
                        playlistName = playlistName,
                        reasoningSteps = reasoningSteps,
                        newsWireCards = newsWireCards,
                        idolPulseCards = idolPulseCards
                    )
                },
                onStudioModeRequested = { mode, autoStartSinging ->
                    showAgentCompanionScreen = true
                    updateAgentModeTab(com.tunemind.app.ui.screens.AgentModeTab.CHAT)
                    when (mode) {
                        "artist_radar" -> {
                            agentVoiceManager.selectChatMode("news")
                            agentVoiceManager.requestOpenArtistRadar()
                        }
                        "lyrics" -> {
                            agentVoiceManager.selectChatMode("lyrics")
                            if (autoStartSinging) {
                                agentVoiceManager.requestAutoStartLyricsSinging()
                            }
                        }
                        else -> {
                            agentVoiceManager.selectChatMode(mode)
                        }
                    }
                }
            )
            onDispose { }
        }

        val micPermissionLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
            contract = androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
        ) { granted ->
            if (!awaitingOrbPermission || !showAgentCompanionScreen || selectedAgentModeTab != com.tunemind.app.ui.screens.AgentModeTab.VOICE) return@rememberLauncherForActivityResult
            awaitingOrbPermission = false
            if (granted) {
                if (!requireAiFeatureAccess()) return@rememberLauncherForActivityResult
                agentVoiceManager.setForegroundActive(false)
                realtimeVoiceAgent.startSession()
            } else {
                com.tunemind.app.ui.feedback.TuneMindFeedbackCenter.showMappedError(
                    rawError = "RECORD_AUDIO permission denied",
                    contextHint = "mic"
                )
            }
        }
        var stalledRecoveryAttempt by remember {
            mutableStateOf<com.tunemind.app.provider.MusicPlayerAutoLauncher.StalledPlaybackAttempt?>(null)
        }
        val pendingRecoveryBundle by pendingRecoveryBundleFlow.collectAsState()
        val pendingOpenNotifications by pendingOpenNotificationsFlow.collectAsState()
        val pendingOpenVoiceOrb by pendingOpenVoiceOrbFlow.collectAsState()
        val pendingOpenPricing by pendingOpenPricingFlow.collectAsState()
        val pulseRoute by pendingPulse.collectAsState()
        var pulseRange by remember { mutableStateOf(false) }
        var pulseArtists by remember { mutableStateOf(false) }
        LaunchedEffect(activePartitionKey, themePreferences) {
            com.tunemind.app.widget.MorningPulse.refresh(context)
        }
        LaunchedEffect(pulseRoute) {
            val target = pulseRoute ?: return@LaunchedEffect
            val route = target.substringBefore('@')
            pendingPulse.value = null
            if (route == "home") return@LaunchedEffect
            showSettingsScreen = false
            showProfileScreen = false
            showNotificationsScreen = false
            showStatsScreen = false
            showNowPlayingScreen = false
            showSearchScreen = false
            showPlaylistsScreen = false
            showMusicProfileScreen = false
            showWeeklyReportScreen = false
            showHearingScreen = false
            showSupportScreen = false
            showLegalScreen = false
            showRoadmapScreen = false
            flowDestination = null
            activeListeningStudioTab = null
            activeWrapStoryPeriod = null
            pulseRange = false
            pulseArtists = false
            when (route) {
                "vault" -> requestedScreenPage = 0
                "memory" -> flowDestination = FlowOverviewDestination.TIME_MACHINE
                else -> {
                    val date = if (route.startsWith("date:")) route.substringAfter(':') else target.substringAfter('@')
                    activeListeningStudioDate = runCatching { java.time.LocalDate.parse(date) }.getOrNull()
                    pulseRange = route == "week"
                    pulseArtists = route == "artists"
                    activeListeningStudioTab = if (route == "songs" || pulseArtists)
                        com.tunemind.app.ui.screens.ListeningStudioTab.RANKINGS
                    else com.tunemind.app.ui.screens.ListeningStudioTab.ACTIVITY
                }
            }
        }

        // Wait for the authenticated check before acting on a cold-start Chat tap.
        // Never open a microphone or replay a submitted request automatically.
        val openChat: (String) -> Unit = { mode ->
            if (authSession.isSupabaseAuthenticated && accessDecision == AiEntry.CHECK) {
                pendingChat = mode
            } else if (requireAiFeatureAccess()) {
                if (mode == "lyrics") agentVoiceManager.selectChatMode("lyrics")
                updateAgentModeTab(com.tunemind.app.ui.screens.AgentModeTab.CHAT)
                showAgentCompanionScreen = true
            }
        }
        LaunchedEffect(pendingChat, authSession.userId, authSession.isSupabaseAuthenticated) {
            val mode = pendingChat ?: return@LaunchedEffect
            val owner = authSession.userId
            if (authSession.isSupabaseAuthenticated) {
                val checked = billingManager.refreshEntitlementFromBackend()
                if (checked.aiEntry(owner) == AiEntry.CHECK) {
                    com.tunemind.app.ui.feedback.TuneMindFeedbackCenter.showInfo(
                        "Couldn’t check access", "Check your connection and try again.")
                } else if (requireAiFeatureAccess()) {
                    if (mode == "lyrics") agentVoiceManager.selectChatMode("lyrics")
                    updateAgentModeTab(com.tunemind.app.ui.screens.AgentModeTab.CHAT)
                    showAgentCompanionScreen = true
                }
            }
            pendingChat = null
        }

        LaunchedEffect(pendingOpenPricing) {
            if (pendingOpenPricing) {
                val topUps = pendingPricingTopUpsFlow.value
                val reason = pendingPricingReasonFlow.value
                pendingOpenPricingFlow.value = false
                pendingPricingTopUpsFlow.value = false
                pendingPricingReasonFlow.value = null
                vm.openPaywall(reason, focusTopUps = topUps)
            }
        }

        LaunchedEffect(pendingOpenNotifications) {
            if (pendingOpenNotifications) {
                pendingOpenNotificationsFlow.value = false
                showNotificationsScreen = true
            }
        }

        LaunchedEffect(pendingOpenVoiceOrb) {
            if (pendingOpenVoiceOrb) {
                pendingOpenVoiceOrbFlow.value = false
                if (!requireAiFeatureAccess()) return@LaunchedEffect
                updateAgentModeTab(com.tunemind.app.ui.screens.AgentModeTab.VOICE)
                showAgentCompanionScreen = true
            }
        }

        var hasNotificationListenerAccess by remember { mutableStateOf(true) }

        LaunchedEffect(activePartitionKey) {
            com.tunemind.app.provider.SpotifyPremiumConnectManager.reloadForActiveAccount(context)
            com.tunemind.app.data.ingestion.SpotifyLibrarySyncEngine.ensureLoaded(context)
            com.tunemind.app.billing.TuneMindBillingManager.getInstance(context).reloadForActiveAccount()
        }

        LaunchedEffect(Unit) {
            orchestrator.start()
            agentVoiceManager.setForegroundActive(true)
            vm.setUiForegroundActive(true)
            withContext(Dispatchers.IO) {
                hasNotificationListenerAccess = PermissionUtils.hasNotificationListenerPermission(context)
            }
        }

        LaunchedEffect(pendingRecoveryBundle) {
            val bundle = pendingRecoveryBundle ?: return@LaunchedEffect
            pendingRecoveryBundleFlow.value = null
            stalledRecoveryAttempt = null
            com.tunemind.app.provider.MusicPlayerAutoLauncher.cancelReturnNotification(context)
            val rTitle = bundle.getString(com.tunemind.app.provider.MusicPlayerAutoLauncher.EXTRA_RECOVER_TITLE).orEmpty()
            val rArtist = bundle.getString(com.tunemind.app.provider.MusicPlayerAutoLauncher.EXTRA_RECOVER_ARTIST).orEmpty()
            val rPlayerName = bundle.getString(com.tunemind.app.provider.MusicPlayerAutoLauncher.EXTRA_RECOVER_PLAYER_NAME).orEmpty().ifBlank { "External player" }
            if (rTitle.isNotBlank()) {
                val recoverTargetPkg = if (com.tunemind.app.provider.YouTubeMusicProvider().isInstalled(context)) {
                    com.tunemind.app.provider.YouTubeMusicProvider.YTM_PACKAGE
                } else {
                    com.tunemind.app.provider.TuneMindInAppProvider.PROVIDER_ID
                }
                agentVoiceManager.playTrackImmediatelyWithVoice(
                    title = rTitle,
                    artist = rArtist,
                    targetPlayer = recoverTargetPkg,
                    customSpokenLine = "$rPlayerName stayed paused, so I'm playing $rTitle right here inside TuneMind.",
                    neverOpenExternalApp = true
                )
            }
        }

        DisposableEffect(lifecycleOwner, agentVoiceManager, orchestrator) {
            val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
                when (event) {
                    androidx.lifecycle.Lifecycle.Event.ON_RESUME -> {
                        orchestrator.start()
                        ListeningJourneyStore.refresh(context)
                        agentVoiceManager.setForegroundActive(true)
                        vm.setUiForegroundActive(true)
                        coroutineScope.launch(Dispatchers.IO) {
                            hasNotificationListenerAccess = PermissionUtils.hasNotificationListenerPermission(context)
                        }
                        val stalled = com.tunemind.app.provider.MusicPlayerAutoLauncher
                            .consumeFreshStalledPlaybackAttempt()
                        val isPlayingTarget = stalled?.let {
                            TuneMindListenerService.instance
                                ?.isPlayingOrBuffering(it.targetPackage) == true
                        } ?: false
                        stalledRecoveryAttempt = if (
                            com.tunemind.app.provider.MusicPlayerAutoLauncher.shouldShowStalledRecoveryForAttempt(
                                stalled,
                                isPlayingTarget
                            )
                        ) {
                            stalled
                        } else {
                            null
                        }
                    }
                    androidx.lifecycle.Lifecycle.Event.ON_PAUSE -> {
                        agentVoiceManager.setForegroundActive(false)
                        vm.setUiForegroundActive(false)
                    }
                    androidx.lifecycle.Lifecycle.Event.ON_STOP -> {
                        agentVoiceManager.setForegroundActive(false)
                        vm.setUiForegroundActive(false)
                        if (realtimeVoiceAgent.uiState.value.isSessionActive ||
                            realtimeVoiceAgent.uiState.value.phase == com.tunemind.app.domain.voice.RealtimePhase.CONNECTING
                        ) {
                            realtimeVoiceAgent.stopSession()
                        }
                    }
                    else -> {}
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose {
                lifecycleOwner.lifecycle.removeObserver(observer)
                orchestrator.stop()
                realtimeVoiceAgent.shutdown()
                agentVoiceManager.destroy()
            }
        }

        LaunchedEffect(realtimeState.isSessionActive) {
            if (realtimeState.isSessionActive) {
                agentVoiceManager.setForegroundActive(false)
            }
        }

        // Live Cross-App / Audio Telemetry
        val nowPlaying = homeState.nowPlaying
        val trackTitle = nowPlaying?.title?.takeIf { it.isNotBlank() }
        val artistName = nowPlaying?.artist?.takeIf { it.isNotBlank() }
        val isMusicPlaying = nowPlaying?.isPlaying == true
        val energy = if (isMusicPlaying) 0.85f else 0.55f

        val combinedRecentTracks = remember(historyState.tracks, homeState.recentTracks) {
            historyState.tracks.ifEmpty { homeState.recentTracks }
        }
        val freshTrackCount by remember(combinedRecentTracks) {
            derivedStateOf { combinedRecentTracks.count { it.distinctAppearanceCount <= 3 } }
        }
        val unifiedTracks by vm.unifiedTracks.collectAsState()
        val currentTrackPlayCount = remember(
            trackTitle,
            artistName,
            nowPlaying?.spotifyUri,
            nowPlaying?.trackId,
            combinedRecentTracks,
            unifiedTracks
        ) {
            if (trackTitle != null) {
                val canonicalId = nowPlaying?.trackId?.takeIf { it.isNotBlank() }
                    ?: com.tunemind.app.domain.model.TrackIdentityResolver.resolveCanonicalIdentity(
                        spotifyUri = nowPlaying?.spotifyUri,
                        title = trackTitle,
                        artist = artistName
                    ).trackId
                vm.resolvePlayCount(
                    title = trackTitle,
                    artist = artistName,
                    spotifyUri = nowPlaying?.spotifyUri,
                    trackId = canonicalId
                )
            } else {
                0
            }
        }
        val recentlyGraduatedVault by vm.recentlyGraduatedVaultTracks.collectAsState()

        LaunchedEffect(Unit) {
            while (true) {
                kotlinx.coroutines.delay(60_000L)
                vm.refreshVaultLifecycleNow(syncWithBackend = false)
            }
        }

        val dopamineCapsule by vm.upNextQueueState.collectAsState()
        LaunchedEffect(combinedRecentTracks.isEmpty(), nowPlaying?.title) {
            vm.requestDopamineCapsuleCompileAsync()
        }

        TuneMindTheme(adaptiveState = adaptiveState) {
            val ytHasActiveVideo by com.tunemind.app.provider.TuneMindYouTubeEmbedController.hasActiveVideoFlow.collectAsState()
            // Lazy Chromium WebView: only allocate (~80MB) when in-app YouTube video playback is actually active
            val sharedYouTubeWebView = if (ytHasActiveVideo) {
                com.tunemind.app.ui.components.rememberSharedYouTubeWebView(context)
            } else {
                null
            }
            val ytPlaying by com.tunemind.app.provider.TuneMindYouTubeEmbedController.isPlayingFlow.collectAsState()
            val ytTitle by com.tunemind.app.provider.TuneMindYouTubeEmbedController.currentTitleFlow.collectAsState()
            val ytArtist by com.tunemind.app.provider.TuneMindYouTubeEmbedController.currentArtistFlow.collectAsState()
            val inAppHasActive by com.tunemind.app.provider.TuneMindInAppPlayer.hasActiveTrackFlow.collectAsState()
            val inAppPlaying by com.tunemind.app.provider.TuneMindInAppPlayer.isPlayingFlow.collectAsState()
            val inAppTitle by com.tunemind.app.provider.TuneMindInAppPlayer.currentTitleFlow.collectAsState()
            val inAppArtist by com.tunemind.app.provider.TuneMindInAppPlayer.currentArtistFlow.collectAsState()
            val ytAuthoritative = ytPlaying || (ytHasActiveVideo && (nowPlaying?.sourcePackage == null || nowPlaying.sourcePackage == context.packageName))
            val inAppAuthoritative = !ytAuthoritative && (inAppPlaying || (inAppHasActive && (nowPlaying?.sourcePackage == null || nowPlaying.sourcePackage == context.packageName)))
            val effectiveGlobalTitle = when {
                ytAuthoritative -> ytTitle?.takeIf { it.isNotBlank() } ?: trackTitle
                inAppAuthoritative -> inAppTitle?.takeIf { it.isNotBlank() } ?: trackTitle
                else -> trackTitle
            }
            val effectiveGlobalArtist = when {
                ytAuthoritative -> ytArtist?.takeIf { it.isNotBlank() } ?: artistName
                inAppAuthoritative -> inAppArtist?.takeIf { it.isNotBlank() } ?: artistName
                else -> artistName
            }
            val effectiveGlobalPlaying = ytPlaying || inAppPlaying || isMusicPlaying

            val pagerState = rememberPagerState(
                initialPage = 1,
                pageCount = { 3 }
            )

            LaunchedEffect(pagerState.currentPage) {
                currentPagerPage = pagerState.currentPage
            }

            LaunchedEffect(requestedScreenPage) {
                val target = requestedScreenPage
                if (target != null && target in 0..2) {
                    pagerState.animateScrollToPage(target)
                    requestedScreenPage = null
                }
            }

            fun openSelectedTrack(track: PlaylistTrackInput, fallback: String = "", allowExternalFallback: Boolean = true) {
                val target = selectedTargetPlayer.ifBlank { fallback }
                coroutineScope.launch {
                    val provider = ListeningJourneyPlayback.preferredProvider(context, target)
                    vm.reportPlaybackLaunchResult(
                        ListeningJourneyPlayback.playUserSelected(
                            context = context,
                            track = track,
                            provider = provider,
                            allowExternalFallback = allowExternalFallback
                        )
                    )
                }
            }

            fun playAnyTrack(title: String, artist: String, spotifyUri: String?, sourcePkg: String) {
                openSelectedTrack(PlaylistTrackInput(title, artist, spotify_uri = spotifyUri), sourcePkg, allowExternalFallback = true)
            }

            playAnyTrackCallback = ::playAnyTrack

            val stableResolvePlayCount: (String?, String?, String?) -> Int = remember(vm, unifiedTracks.size) {
                { title, artist, uri -> vm.resolvePlayCount(title, artist, uri) }
            }
            val stableIsTrackPlaying: (String?, String?, String?) -> Boolean = remember(
                vm,
                effectiveGlobalTitle,
                effectiveGlobalArtist,
                effectiveGlobalPlaying,
                nowPlaying?.spotifyUri
            ) {
                { title, artist, uri -> vm.isTrackCurrentlyPlaying(title, artist, uri) }
            }
            val stableResolveVaultStatus: (String?, String?, String?, String?) -> com.tunemind.app.ui.TrackVaultUiStatus = remember(vm) {
                { t, a, uri, id -> vm.resolveTrackVaultStatus(t, a, uri, id) }
            }
            val stableRestoredAtMap = remember(vaultState, recentlyGraduatedVault) {
                vm.getRestoredVaultTimestampsSnapshot()
            }

            val toggleRealtimeVoiceOrb: () -> Unit = voice@{
                if (realtimeVoiceAgent.uiState.value.isSessionActive) {
                    realtimeVoiceAgent.stopSession()
                    return@voice
                }
                if (!requireAiFeatureAccess()) return@voice
                if (!showAgentCompanionScreen) {
                    selectedAgentModeTab = com.tunemind.app.ui.screens.AgentModeTab.VOICE
                    showAgentCompanionScreen = true
                }
                val hasMic = androidx.core.content.ContextCompat.checkSelfPermission(
                    context,
                    android.Manifest.permission.RECORD_AUDIO
                ) == android.content.pm.PackageManager.PERMISSION_GRANTED
                if (hasMic) {
                    agentVoiceManager.setForegroundActive(false)
                    realtimeVoiceAgent.startSession()
                } else {
                    awaitingOrbPermission = true
                    micPermissionLauncher.launch(android.Manifest.permission.RECORD_AUDIO)
                }
            }
            val openCompanionChatForTrack: (String, String, Int, String?, String?) -> Unit = openChat@{ title, artist, freshness, spotifyUri, trackId ->
                if (!requireAiFeatureAccess()) return@openChat
                updateAgentModeTab(com.tunemind.app.ui.screens.AgentModeTab.CHAT)
                showAgentCompanionScreen = true
                agentVoiceManager.askAgentAboutTrack(
                    title = title,
                    artist = artist,
                    freshnessPercent = freshness,
                    spotifyUri = spotifyUri,
                    targetPlayer = selectedTargetPlayer,
                    trackId = trackId,
                    silentChatMode = true
                )
            }

            val hasOverlayOpen = flowDestination != null ||
                showSubscriptionManagementScreen ||
                showRoadmapScreen ||
                showLegalScreen ||
                showSupportScreen ||
                showNotificationsScreen ||
                showSettingsScreen ||
                showProfileScreen ||
                showWeeklyReportScreen ||
                showHearingScreen ||
                showMusicProfileScreen ||
                showStatsScreen ||
                showSearchScreen ||
                showNowPlayingScreen ||
                showAgentCompanionScreen || detectiveOpen ||
                showPlaylistsScreen ||
                showAgentGuideSheet ||
                showWelcomeTour

            val baseVisible = !hasOverlayOpen && !showPaywallSheet &&
                !(showPremiumWelcomeDialog && billingState.hasPaidAccess) &&
                activeListeningStudioTab == null && activeWrapStoryPeriod == null
            SideEffect { onPromptReady(baseVisible && !realtimeState.isSessionActive) }

            fun finishViewingStats() {
                showStatsScreen = false
                coroutineScope.launch {
                    withFrameNanos { }
                    playStoreReview.maybeLaunch(vm.listeningStats.value.totalVerifiedPlays) {
                        coroutineScope.isActive && !showStatsScreen && !showWelcomeTour &&
                            !showAgentGuideSheet && !showAgentCompanionScreen && !showNowPlayingScreen &&
                            !showPaywallSheet && !showSubscriptionManagementScreen && !showPremiumWelcomeDialog &&
                            activeListeningStudioTab == null && activeWrapStoryPeriod == null &&
                            !(billingState.hasActivePremiumAccess && billingState.isNearDailyLimit) &&
                            !realtimeState.isSessionActive &&
                            realtimeState.phase != com.tunemind.app.domain.voice.RealtimePhase.CONNECTING
                    }
                }
            }

            androidx.activity.compose.BackHandler(enabled = hasOverlayOpen) {
                when {
                    showWelcomeTour -> {
                        playerPrefs.edit().putBoolean("completed_welcome_tour", true).apply()
                        showWelcomeTour = false
                    }
                    showAgentGuideSheet -> showAgentGuideSheet = false
                    showAgentCompanionScreen -> {
                        if (selectedAgentModeTab == com.tunemind.app.ui.screens.AgentModeTab.VOICE) {
                            realtimeVoiceAgent.stopSession()
                            updateAgentModeTab(com.tunemind.app.ui.screens.AgentModeTab.CHAT)
                        } else {
                            showAgentCompanionScreen = false
                        }
                    }
                    showSubscriptionManagementScreen -> showSubscriptionManagementScreen = false
                    showRoadmapScreen -> showRoadmapScreen = false
                    showLegalScreen -> showLegalScreen = false
                    showSupportScreen -> showSupportScreen = false
                    showNotificationsScreen -> showNotificationsScreen = false
                    showSettingsScreen -> showSettingsScreen = false
                    showMusicProfileScreen -> showMusicProfileScreen = false
                    showWeeklyReportScreen -> showWeeklyReportScreen = false
                    showHearingScreen -> showHearingScreen = false
                    showStatsScreen -> finishViewingStats()
                    showPlaylistsScreen -> showPlaylistsScreen = false
                    showNowPlayingScreen -> showNowPlayingScreen = false
                    showSearchScreen -> showSearchScreen = false
                    showProfileScreen -> showProfileScreen = false
                    flowDestination != null -> flowDestination = null
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(adaptiveState.primaryBackground)
            ) {
                HorizontalPager(
                    state = pagerState,
                    beyondViewportPageCount = 1,
                    key = { it },
                    userScrollEnabled = baseVisible,
                    modifier = Modifier.fillMaxSize().placeWhenVisible(baseVisible)
                ) { page ->
                    when (page) {
                        0 -> {
                            DopamineVaultScreen(
                                visibleForAnalytics = pagerState.settledPage == 0,
                                recentTracks = combinedRecentTracks,
                                vaultTracks = vaultState,
                                nowPlayingTitle = effectiveGlobalTitle,
                                onPlayTrack = ::playAnyTrack,
                                onAskAgentAboutTrack = { title, artist, freshness, spotifyUri ->
                                    openCompanionChatForTrack(title, artist, freshness, spotifyUri, null)
                                },
                                onSyncAtmosphereToTrack = { title, artist ->
                                    vm.syncAtmosphereToTrack(title, artist)
                                },
                                onQuarantineTrack = { title, artist ->
                                    vm.quarantineTrack(title, artist)
                                },
                                onRestoreVaultTrack = { vaultId ->
                                    vm.restoreFromVault(vaultId)
                                },
                                onCycleAtmospherePalette = {
                                    vm.cycleAtmospherePalette()
                                },
                                forYouPicks = aiDiscoveryCrate,
                                isDiscovering = isDiscovering,
                                forYouSyncError = forYouSyncError,
                                isForYouAiEnabled = vm.isForYouAiEnabled.collectAsState().value,
                                onToggleForYouAi = { enabled -> vm.setForYouAiEnabled(enabled) },
                                resolvePlayCount = stableResolvePlayCount,
                                isTrackCurrentlyPlaying = stableIsTrackPlaying,
                                onRefreshForYou = {
                                    vm.triggerChronoDiscovery(forceRefresh = true)
                                },
                                onEnsureForYouLoaded = {
                                    vm.ensureTodayForYouLoaded()
                                },
                                hasProAccess = hasAiFeatureAccess,
                                accessPending = accessDecision == AiEntry.CHECK,
                                premiumAiEnabled = billingState.premiumAiEnabled,
                                aiOpenAccess = billingState.aiOpenAccess,
                                onOpenProUpgrade = { reason ->
                                    if (accessDecision == AiEntry.CHECK) vm.refreshBillingEntitlement(context)
                                    else if (billingState.aiOpenAccess) showProfileScreen = true
                                    else vm.openPaywall(reason)
                                },
                                onSaveForYou = { rec, saved ->
                                    vm.toggleSaveRecommendation(rec.id, saved)
                                },
                                onSaveWildcard = { title, artist, chart, year, save ->
                                    vm.toggleSaveWildcardTrack(title, artist, chart, year, save)
                                },
                                onDismissForYou = { rec ->
                                    vm.dismissAiRecommendation(rec.id)
                                },
                                onPlayForYouTrack = { rec ->
                                    vm.markRecommendationPlayed(rec.id)
                                    val validSpUri = com.tunemind.app.domain.model.TrackIdentityResolver.normalizeSpotifyUri(rec.spotifyUri)
                                    playAnyTrack(rec.title, rec.artist, validSpUri, selectedTargetPlayer)
                                },
                                onPreviewForYouTrack = { rec ->
                                    val validSpUri = com.tunemind.app.domain.model.TrackIdentityResolver.normalizeSpotifyUri(rec.spotifyUri)
                                    if (com.tunemind.app.provider.SpotifyPremiumConnectManager.isConnectedAndPremium(context)) {
                                        vm.markRecommendationPlayed(rec.id)
                                        playAnyTrack(rec.title, rec.artist, validSpUri, selectedTargetPlayer)
                                    } else {
                                        val previewed = vm.previewAiRecommendation(context, rec)
                                        if (!previewed) {
                                            vm.markRecommendationPlayed(rec.id)
                                            playAnyTrack(rec.title, rec.artist, validSpUri, selectedTargetPlayer)
                                        }
                                    }
                                },
                                onAddToQueue = { title, artist, uri ->
                                    vm.enqueueUpNextTrack(title, artist, uri, reason = "Added to Up Next")
                                },
                                onSaveToLiked = { title, artist, _ ->
                                    vm.saveTrackToCrossAppLiked(title, artist)
                                },
                                onExportForYouPlaylist = { recs ->
                                    val triples = recs.map {
                                        Triple(
                                            it.title,
                                            it.artist,
                                            com.tunemind.app.domain.model.TrackIdentityResolver.normalizeSpotifyUri(it.spotifyUri)
                                        )
                                    }
                                    vm.exportForYouDropAsPlaylist("TuneMind Daily Drop", triples)
                                },
                                requestedSubTab = requestedDopamineSubTab,
                                onConsumeRequestedSubTab = { requestedDopamineSubTab = null },
                                graduatedTracks = recentlyGraduatedVault,
                                onTickVaultLifecycle = { vm.refreshVaultLifecycleNow(syncWithBackend = false) },
                                resolveTrackVaultStatus = stableResolveVaultStatus,
                                crossAppLibraryTracks = crossAppLibraryTracks,
                                tuneMindPlaylists = tuneMindPlaylists,
                                savedRecommendations = savedAiRecommendations,
                                restoredAtMap = stableRestoredAtMap,
                                manualFreshTracks = manualFreshTracks,
                                freshExcludedKeys = freshExcludedKeys,
                                onAddToFresh = { title, artist, pkg, uri, tid, art ->
                                    vm.addToFresh(title, artist, pkg, uri, tid, art)
                                },
                                onRemoveFromFresh = { title, artist, uri, tid ->
                                    vm.removeFromFresh(title, artist, uri, tid)
                                },
                                vaultSongStates = vm.dopamineVaultStates.collectAsState().value,
                                vaultTransitions = vm.vaultTransitions.collectAsState().value,
                                vaultPlayLogs = vm.vaultPlayLogs.collectAsState().value,
                                onMarkTransitionsSeen = { vm.markVaultTransitionsSeen() },
                                onOpenGuide = {
                                    openGuideSection(com.tunemind.app.ui.components.TuneMindGuideSection.VAULT_FRESH)
                                }
                            )
                        }
                        1 -> {
                            val useRealtimeUi = realtimeState.isSessionActive ||
                                realtimeState.phase == com.tunemind.app.domain.voice.RealtimePhase.ERROR
                            PulseAgentScreen(
                                listenerFeedback = {
                                    if (authSession.isSupabaseAuthenticated) {
                                        com.tunemind.app.ui.feedback.ListenerInvitation(
                                            authSession.userId, listeningStats.totalVerifiedPlays,
                                            baseVisible && pagerState.settledPage == 1 && !pagerState.isScrollInProgress &&
                                                !realtimeState.isSessionActive && !useRealtimeUi &&
                                                realtimeState.phase != com.tunemind.app.domain.voice.RealtimePhase.CONNECTING &&
                                                agentState == com.tunemind.app.domain.voice.AgentState.IDLE
                                        )
                                    }
                                },
                                agentState = if (useRealtimeUi) realtimeState.toLegacyAgentState() else agentState,
                                satietyPercentage = agentSatiety,
                                currentTrackName = effectiveGlobalTitle,
                                artistName = effectiveGlobalArtist,
                                isMusicPlaying = effectiveGlobalPlaying,
                                energy = if (realtimeState.isSessionActive) {
                                    (0.5f + realtimeState.micEnergy * 0.5f).coerceIn(0.4f, 1f)
                                } else {
                                    energy
                                },
                                flowAnalysis = realtimeState.lastToolSummary.ifBlank { flowAnalysis },
                                recentTracks = combinedRecentTracks,
                                dopamineCapsule = dopamineCapsule,
                                pendingProposedTrack = pendingProposedTrack,
                                onApproveProposedTrack = {
                                    agentVoiceManager.approvePendingProposedTrack()
                                },
                                onRejectProposedTrack = {
                                    agentVoiceManager.rejectPendingProposedTrack()
                                },
                                onOrbTapped = toggleRealtimeVoiceOrb,
                                onLaunchDopamineCapsule = {
                                    val lead = dopamineCapsule.tracks.firstOrNull()
                                    if (lead != null) {
                                        playAnyTrack(lead.title, lead.artist, lead.spotifyUri, selectedTargetPlayer)
                                    }
                                    showNowPlayingScreen = true
                                },
                                onCycleAtmospherePalette = {
                                    vm.cycleAtmospherePalette()
                                },
                                onOpenProfile = {
                                    showProfileScreen = true
                                },
                                onOpenStats = {
                                    showStatsScreen = true
                                },
                                onOpenNotifications = {
                                    focusedDailyInsight = null
                                    notificationsInitialTab = 0
                                    showNotificationsScreen = true
                                },
                                hasUnreadNotifications = com.tunemind.app.sync.WeeklyShareDropWorker.isSundayToday() ||
                                    vaultState.any { it.recoveryProgress >= 0.75f } ||
                                    hearingInsights.currentHeadroomDb < 6f ||
                                    !hasNotificationListenerAccess,
                                onOpenNowPlaying = {
                                    showNowPlayingScreen = true
                                },
                                onOpenAgentGuide = {
                                    openGuideSection(com.tunemind.app.ui.components.TuneMindGuideSection.VOICE)
                                },
                                profileInitial = if (authSession.isGoogleConnected || authSession.email.isNotBlank()) {
                                    authSession.displayName
                                } else {
                                    ""
                                },
                                profileAvatarUrl = com.tunemind.app.data.local.ProfileCustomizationStore.load(context)
                                    .avatarFilePath
                                    .ifBlank { authSession.avatarUrl },
                                currentTrackSpotifyUri = nowPlaying?.spotifyUri,
                                currentTrackPlayCount = currentTrackPlayCount,
                                autonomousDjEnabled = autonomousDjEnabled,
                                tuneMindPlaylistCount = tuneMindPlaylists.size,
                                kidsModeEnabled = kidsModeEnabled,
                                hasExternalMiniVideoDock = ytHasActiveVideo && !showNowPlayingScreen,
                                isOrbActive = !hasOverlayOpen && currentPagerPage == 1,
                                onOpenPlaylists = {
                                    selectedPlaylistNavName = null
                                    showPlaylistsScreen = true
                                },
                                realtimePhase = if (useRealtimeUi) realtimeState.phase else null,
                                isRealtimeMicCapturing = realtimeState.isMicCapturing,
                                activeToolStatus = if (realtimeState.isSessionActive) realtimeState.activeToolStatus else "",
                                chatMessages = chatMessages,
                                onOpenChatCompanion = { openChat("chat") }
                            )
                        }
                        2 -> {
                            RhythmDnaScreen(
                                onOpenSongDetective = { openChat("lyrics") },
                                recentTracks = combinedRecentTracks,
                                hearingInsights = hearingInsights,
                                selectedTargetPlayer = selectedTargetPlayer,
                                themePreferences = themePreferences,
                                onUpdateThemePreferences = { newPrefs ->
                                    vm.updateThemePreferences(newPrefs)
                                },
                                onOpenOverviewDestination = { destination ->
                                    flowDestination = destination
                                    if (destination == FlowOverviewDestination.TIME_MACHINE) coroutineScope.launch {
                                        com.tunemind.app.ProductAnalytics.track(context, com.tunemind.app.ProductAnalytics.Event.time_machine_viewed)
                                        com.tunemind.app.domain.retention.RetentionAnalyticsClient.track(
                                            context, "time_machine_opened", "flow_overview"
                                        )
                                    }
                                },
                                onPlayTrack = ::playAnyTrack,
                                onAskAgentAboutTrack = { title, artist, freshness, spotifyUri ->
                                    openCompanionChatForTrack(title, artist, freshness, spotifyUri, null)
                                },
                                onSyncAtmosphereToTrack = { title, artist ->
                                    vm.syncAtmosphereToTrack(title, artist)
                                },
                                onQuarantineTrack = { title, artist ->
                                    vm.quarantineTrack(title, artist)
                                },
                                listeningStats = listeningStats,
                                cleanPlayHistory = cleanPlayHistory,
                                crossAppLibraryTracks = crossAppLibraryTracks,
                                detectedPlayerTabs = detectedPlayerTabs,
                                tuneMindPlaylists = tuneMindPlaylists,
                                resolvePlayCount = stableResolvePlayCount,
                                isTrackCurrentlyPlaying = stableIsTrackPlaying,
                                onToggleLibraryLike = { canonicalTrackKey, liked ->
                                    vm.toggleLibraryTrackLike(canonicalTrackKey, liked)
                                },
                                onOpenPlaylistsManager = {
                                    selectedPlaylistNavName = null
                                    showPlaylistsScreen = true
                                },
                                onOpenPlaylistByName = { playlistName ->
                                    selectedPlaylistNavName = playlistName
                                    showPlaylistsScreen = true
                                },
                                onOpenWeeklyReport = { showWeeklyReportScreen = true },
                                onOpenHearingHealth = { showHearingScreen = true },
                                onOpenMusicProfile = { showMusicProfileScreen = true },
                                onOpenStats = { showStatsScreen = true },
                                onOpenSearch = { showSearchScreen = true },
                                tasteShiftSummary = tasteShiftSummary,
                                onRefreshStats = { vm.refreshLiveListeningStatsNow() },
                                requestedSubDeck = requestedRhythmSubDeck,
                                onConsumeRequestedSubDeck = { requestedRhythmSubDeck = null },
                                resolveTrackVaultStatus = stableResolveVaultStatus,
                                onToggleTrackVault = { t, a, pkg, uri, id ->
                                    vm.toggleTrackVaultStatus(t, a, pkg, uri, id)
                                },
                                onToggleTrackFresh = { t, a, pkg, uri, id ->
                                    vm.toggleTrackFreshStatus(t, a, pkg, uri, id)
                                },
                                onSaveTrackToLibrary = { title, artist, sourcePkg, album, durationMs ->
                                    vm.saveTrackToCrossAppLiked(
                                        title = title,
                                        artist = artist,
                                        sourcePkg = sourcePkg,
                                        album = album,
                                        durationMs = durationMs
                                    )
                                },
                                onOpenGuide = {
                                    openGuideSection(com.tunemind.app.ui.components.TuneMindGuideSection.LIBRARY_CARDS)
                                },
                                onOpenDailyInsightAlert = { insight ->
                                    focusedDailyInsight = insight
                                    notificationsInitialTab = 1
                                    showNotificationsScreen = true
                                },
                                onOpenListeningHistory = { date ->
                                    activeListeningStudioDate = date
                                    activeListeningStudioTab = com.tunemind.app.ui.screens.ListeningStudioTab.HISTORY
                                },
                                onOpenSundayWrap = {
                                    activeWrapStoryPeriod = com.tunemind.app.domain.wrap.WrapPeriodType.SUNDAY
                                }
                            )
                        }
                    }
                }

                // Centered Floating Glass Pill Dock (Consistently visible across all 3 pager tabs)
                androidx.compose.animation.AnimatedVisibility(
                    visible = baseVisible,
                    enter = androidx.compose.animation.fadeIn() + androidx.compose.animation.slideInVertically { it },
                    exit = androidx.compose.animation.fadeOut() + androidx.compose.animation.slideOutVertically { it },
                    modifier = Modifier.align(Alignment.BottomCenter)
                ) {
                    FloatingGlassDock(
                        currentPage = pagerState.currentPage,
                        agentState = agentState,
                        freshTrackCount = freshTrackCount,
                        onSelectPage = { targetPage ->
                            coroutineScope.launch {
                                if (targetPage == 1 && pagerState.currentPage == 1) {
                                    openChat("chat")
                                } else {
                                    pagerState.animateScrollToPage(targetPage)
                                }
                            }
                        }
                    )
                }

                // Feed realtime voice, playback, billing & library notices into the unified global error/feedback banner
                LaunchedEffect(realtimeState.phase, realtimeState.errorMessage) {
                    if (realtimeState.phase == com.tunemind.app.domain.voice.RealtimePhase.ERROR &&
                        !realtimeState.errorMessage.isNullOrBlank()
                    ) {
                        com.tunemind.app.ui.feedback.TuneMindFeedbackCenter.showMappedError(
                            rawError = realtimeState.errorMessage,
                            contextHint = "voice",
                            onRetry = { updateAgentModeTab(com.tunemind.app.ui.screens.AgentModeTab.VOICE); showAgentCompanionScreen = true }
                        )
                    }
                }

                LaunchedEffect(playbackLaunchFeedback) {
                    val fb = playbackLaunchFeedback ?: return@LaunchedEffect
                    when (fb) {
                        is com.tunemind.app.provider.PlaybackLaunchResult.LaunchFailed -> {
                            com.tunemind.app.ui.feedback.TuneMindFeedbackCenter.showMappedError(
                                rawError = fb.message,
                                contextHint = "play"
                            )
                            vm.clearPlaybackLaunchFeedback()
                        }
                        is com.tunemind.app.provider.PlaybackLaunchResult.DirectPlaybackLaunched -> {
                            if (fb.providerId == "tunemind_inapp" || fb.message.contains("Spotify Free", ignoreCase = true)) {
                                com.tunemind.app.ui.feedback.TuneMindFeedbackCenter.showInfo(
                                    title = "Playing in ${fb.providerDisplayName}",
                                    message = fb.message,
                                    autoDismissMs = 4500L
                                )
                            }
                            vm.clearPlaybackLaunchFeedback()
                        }
                        else -> vm.clearPlaybackLaunchFeedback()
                    }
                }

                LaunchedEffect(stalledRecoveryAttempt) {
                    val stalled = stalledRecoveryAttempt ?: return@LaunchedEffect
                    com.tunemind.app.ui.feedback.TuneMindFeedbackCenter.showWarning(
                        title = "${stalled.playerDisplayName} didn't start automatically",
                        message = "Tap Use YouTube to play '${stalled.title}' right inside TuneMind instead.",
                        action = com.tunemind.app.ui.feedback.TuneMindBannerAction.USE_YOUTUBE_IN_APP,
                        actionLabel = "Use YouTube",
                        autoDismissMs = 11_000L
                    )
                }

                LaunchedEffect(libraryActionFeedback) {
                    val msg = libraryActionFeedback?.takeIf { it.isNotBlank() } ?: return@LaunchedEffect
                    val isErr = msg.contains("fail", true) || msg.contains("error", true) || msg.contains("couldn't", true)
                    if (isErr) {
                        com.tunemind.app.ui.feedback.TuneMindFeedbackCenter.showMappedError(msg, contextHint = "sync")
                    } else {
                        com.tunemind.app.ui.feedback.TuneMindFeedbackCenter.showSuccess("TuneMind", msg)
                    }
                    vm.clearLibraryActionFeedback()
                }

                LaunchedEffect(billingState.statusMessage) {
                    val bMsg = billingState.statusMessage?.takeIf { it.isNotBlank() } ?: return@LaunchedEffect
                    val isErr = bMsg.contains("fail", true) || bMsg.contains("error", true) || bMsg.contains("unavailable", true)
                    if (isErr) {
                        com.tunemind.app.ui.feedback.TuneMindFeedbackCenter.showMappedError(bMsg, contextHint = "billing")
                    } else if (bMsg.contains("activated", true)) {
                        com.tunemind.app.ui.feedback.TuneMindFeedbackCenter.showSuccess("TuneMind Pro", bMsg)
                    }
                }

                val spotifyStatus by com.tunemind.app.provider.SpotifyPremiumConnectManager.statusFlow.collectAsState()
                LaunchedEffect(spotifyStatus.lastError) {
                    val spErr = spotifyStatus.lastError?.takeIf { it.isNotBlank() } ?: return@LaunchedEffect
                    com.tunemind.app.ui.feedback.TuneMindFeedbackCenter.showMappedError(
                        rawError = spErr,
                        contextHint = "spotify"
                    )
                }

                // Network Connectivity & Feedback are docked cleanly together at BottomCenter below
                var upgradeBannerDismissedForSession by remember { mutableStateOf(false) }
                val canShowInlineUpgradeBanner = !billingState.aiOpenAccess && !upgradeBannerDismissedForSession &&
                    baseVisible
                com.tunemind.app.ui.components.TuneMindUpgradePromptBanner(
                    billingState = billingState,
                    visible = canShowInlineUpgradeBanner,
                    onViewUsage = { openSubscriptionManagement(usageFirst = true) },
                    onViewPlans = {
                        vm.openPaywall(reason = "Unlock Voice AI, Music Research Chat & Daily For You — Pro from KSh 249/mo.")
                    },
                    onDismiss = { upgradeBannerDismissedForSession = true },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(start = 16.dp, end = 16.dp, bottom = 92.dp)
                )

                when (flowDestination) {
                    FlowOverviewDestination.TIME_MACHINE -> MusicTimeMachineScreen(
                        onPlayTrack = { title, artist -> playAnyTrack(title, artist, null, "") },
                        onBack = { flowDestination = null }
                    )
                    FlowOverviewDestination.PLAYBACK_OUTPUT -> FlowPlaybackOutputScreen(
                        hearingInsights = hearingInsights,
                        selectedTargetPlayer = selectedTargetPlayer,
                        onSelectTargetPlayer = { newPkg ->
                            selectedTargetPlayer = newPkg
                            playerPrefs.edit().putString("target_player_pkg", newPkg).apply()
                        },
                        onOpenHearingHealth = { showHearingScreen = true },
                        onOpenRoadmap = { showRoadmapScreen = true },
                        onBack = { flowDestination = null }
                    )
                    null -> Unit
                }

                // Fullscreen Search Overlay
                if (showSearchScreen) {
                    com.tunemind.app.ui.screens.SearchScreen(
                        vm = vm,
                        selectedTargetPlayer = selectedTargetPlayer,
                        onBack = { showSearchScreen = false },
                        onPlayTrack = ::playAnyTrack,
                        onAskAgentAboutTrack = { title, artist, freshness, spotifyUri ->
                            openCompanionChatForTrack(title, artist, freshness, spotifyUri, null)
                        }
                    )
                }

                // Expanded Now Playing & Up Next Queue Screen
                if (showNowPlayingScreen) {
                    com.tunemind.app.ui.screens.NowPlayingSheet(
                        vm = vm,
                        selectedTargetPlayer = selectedTargetPlayer,
                        dopamineCapsule = dopamineCapsule,
                        pendingProposedTrack = pendingProposedTrack,
                        onBack = { showNowPlayingScreen = false },
                        onApproveProposedTrack = {
                            agentVoiceManager.approvePendingProposedTrack()
                        },
                        onRejectProposedTrack = {
                            agentVoiceManager.rejectPendingProposedTrack()
                        },
                        onPlayTrack = ::playAnyTrack,
                        onAskAgentAboutCurrent = { title, artist ->
                            openCompanionChatForTrack(
                                title,
                                artist,
                                80,
                                nowPlaying?.spotifyUri,
                                nowPlaying?.trackId?.takeIf { it.isNotBlank() }
                            )
                        },
                        youTubeWebView = sharedYouTubeWebView,
                        onPlayInAppYouTube = { ytPlayTitle, ytPlayArtist ->
                            agentVoiceManager.playTrackImmediatelyWithVoice(
                                title = ytPlayTitle,
                                artist = ytPlayArtist,
                                targetPlayer = com.tunemind.app.provider.YouTubeMusicProvider.YTM_PACKAGE,
                                neverOpenExternalApp = true
                            )
                        }
                    )
                }

                // Fullscreen TuneMind-Owned Playlists Overlay
                if (showPlaylistsScreen) {
                    com.tunemind.app.ui.screens.TuneMindPlaylistsScreen(
                        vm = vm,
                        selectedTargetPlayer = selectedTargetPlayer,
                        initialSelectedPlaylistName = selectedPlaylistNavName,
                        onBack = {
                            showPlaylistsScreen = false
                            selectedPlaylistNavName = null
                        },
                        onPlayTrack = ::playAnyTrack,
                        onAskAgentForPlaylist = askPlaylist@{ prompt ->
                            if (!requireAiFeatureAccess()) return@askPlaylist
                            showPlaylistsScreen = false
                            selectedPlaylistNavName = null
                            updateAgentModeTab(com.tunemind.app.ui.screens.AgentModeTab.CHAT)
                            showAgentCompanionScreen = true
                            if (prompt.isNotBlank()) {
                                agentVoiceManager.submitChatTextMessage(prompt)
                            }
                        }
                    )
                }

                // Fullscreen Cross-App Listening Stats Overlay
                if (showStatsScreen) {
                    androidx.compose.runtime.LaunchedEffect(Unit) { com.tunemind.app.ProductAnalytics.track(context, com.tunemind.app.ProductAnalytics.Event.stats_viewed) }
                    com.tunemind.app.ui.screens.StatsScreen(
                        vm = vm,
                        onBack = ::finishViewingStats,
                        onCloseForTrackAction = { showStatsScreen = false },
                        onPlayTrack = ::playAnyTrack,
                        onOpenWeeklyReport = { showWeeklyReportScreen = true },
                        onOpenHearingHealth = { showHearingScreen = true },
                        onOpenMusicProfile = { showMusicProfileScreen = true },
                        onOpenListeningStudio = { tab ->
                            activeListeningStudioDate = null
                            activeListeningStudioTab = tab
                        },
                        onOpenSundayWrap = { activeWrapStoryPeriod = com.tunemind.app.domain.wrap.WrapPeriodType.SUNDAY }
                    )
                }

                // Fullscreen Profile Screen
                if (showProfileScreen) {
                    com.tunemind.app.ui.screens.ProfileScreen(
                        vm = vm,
                        onBack = { showProfileScreen = false },
                        onOpenSettings = { showSettingsScreen = true },
                        onOpenTasteProfile = { showMusicProfileScreen = true },
                        onOpenWeeklyReport = { showWeeklyReportScreen = true },
                        onOpenNotifications = { showNotificationsScreen = true },
                        onOpenSubscription = { openSubscriptionManagement() },
                        onOpenSupport = { showSupportScreen = true },
                        onOpenLegal = { tab ->
                            legalInitialTab = tab
                            showLegalScreen = true
                        },
                        onAccountSwitched = {
                            showSubscriptionManagementScreen = false
                            showSettingsScreen = false
                            showProfileScreen = false
                            onAccountSwitched()
                        },
                        onSignedOutToAuth = {
                            showSubscriptionManagementScreen = false
                            showSettingsScreen = false
                            showProfileScreen = false
                            onSignedOutToAuth()
                        }
                    )
                }

                if (showWeeklyReportScreen) {
                    com.tunemind.app.ui.screens.WeeklyReportScreen(
                        vm = vm,
                        onBack = { showWeeklyReportScreen = false },
                        onPlayTrack = ::playAnyTrack
                    )
                }

                if (showHearingScreen) {
                    com.tunemind.app.ui.screens.HearingInsightsScreen(
                        vm = vm,
                        onBack = { showHearingScreen = false },
                        onOpenGuide = {
                            openGuideSection(com.tunemind.app.ui.components.TuneMindGuideSection.HEARING_TRIAL)
                        }
                    )
                }

                if (showMusicProfileScreen) {
                    com.tunemind.app.ui.screens.MusicProfileScreen(
                        vm = vm,
                        onBack = { showMusicProfileScreen = false },
                        onOpenSettings = { showSettingsScreen = true }
                    )
                }

                if (showNotificationsScreen) {
                    com.tunemind.app.ui.screens.NotificationsScreen(
                        vm = vm,
                        onBack = {
                            focusedDailyInsight = null
                            showNotificationsScreen = false
                        },
                        onOpenVault = {
                            showProfileScreen = false
                            requestedScreenPage = 0
                        },
                        onOpenHearing = { showHearingScreen = true },
                        onOpenWeeklyReport = { showWeeklyReportScreen = true },
                        onOpenSettings = { showSettingsScreen = true },
                        initialSectionTab = notificationsInitialTab,
                        focusedInsight = focusedDailyInsight,
                        onClearFocusedInsight = { focusedDailyInsight = null },
                        onOpenStats = { showStatsScreen = true }
                    )
                }

                // Independent Full-Screen Listening Studio (no Dialog — zero underlying screen peek)
                activeListeningStudioTab?.let { studioTab ->
                    key(studioTab, activeListeningStudioDate, pulseRange, pulseArtists) {
                    com.tunemind.app.ui.screens.ListeningStudio(
                        initialTab = studioTab,
                        onClose = {
                            activeListeningStudioTab = null
                            pulseRange = false
                            pulseArtists = false
                            activeListeningStudioDate = null
                        },
                        vm = vm,
                        onPlay = ::playAnyTrack,
                        useDialog = false,
                        initialDate = activeListeningStudioDate,
                        rollingWeek = pulseRange,
                        startWithArtists = pulseArtists
                    )
                    }
                }

                // Independent Full-Screen Sunday / Monthly / Yearly Wrap Story (no Dialog — zero underlying screen peek)
                activeWrapStoryPeriod?.let { wrapPeriod ->
                    androidx.activity.compose.BackHandler { activeWrapStoryPeriod = null }
                    com.tunemind.app.ui.components.StudioAmbientBackground(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(com.tunemind.app.ui.theme.LocalAdaptiveTheme.current.primaryBackground)
                    ) {
                        com.tunemind.app.ui.wrap.WrapStoryScreen(
                            initialPeriodType = wrapPeriod,
                            onClose = { activeWrapStoryPeriod = null }
                        )
                    }
                }

                if (showSettingsScreen) {
                    com.tunemind.app.ui.screens.SettingsScreen(
                        vm = vm,
                        onBack = {
                            openSpotifySetupInSettings = false
                            showSettingsScreen = false
                        },
                        onOpenCrossApp = {
                            openSpotifySetupInSettings = false
                            showSettingsScreen = false
                            showProfileScreen = false
                            showStatsScreen = true
                        },
                        onOpenWeeklyReport = {
                            openSpotifySetupInSettings = false
                            showSettingsScreen = false
                            showWeeklyReportScreen = true
                        },
                        onOpenAccountAuth = {
                            openSpotifySetupInSettings = false
                            showSettingsScreen = false
                            showProfileScreen = true
                        },
                        onOpenSubscription = { openSubscriptionManagement() },
                        onOpenSupport = { showSupportScreen = true },
                        onOpenLegal = { tab ->
                            legalInitialTab = tab
                            showLegalScreen = true
                        },
                        onOpenAppGuide = {
                            openGuideSection(com.tunemind.app.ui.components.TuneMindGuideSection.SETUP)
                        },
                        onOpenRoadmap = { showRoadmapScreen = true },
                        onReplayWelcomeTour = {
                            showSettingsScreen = false
                            showWelcomeTour = true
                        },
                        openSpotifySetupInitially = openSpotifySetupInSettings,
                        onSpotifySetupSheetConsumed = { openSpotifySetupInSettings = false }
                    )
                }

                if (showSupportScreen) {
                    com.tunemind.app.ui.screens.SupportFeedbackScreen(
                        onBack = { showSupportScreen = false },
                        onOpenSettings = {
                            showSupportScreen = false
                            showSettingsScreen = true
                        },
                        onOpenLegal = {
                            legalInitialTab = 0
                            showLegalScreen = true
                        }
                    )
                }

                if (showLegalScreen) {
                    com.tunemind.app.ui.screens.LegalAboutScreen(
                        initialTab = legalInitialTab,
                        onBack = { showLegalScreen = false },
                        onOpenSupport = {
                            showLegalScreen = false
                            showSupportScreen = true
                        }
                    )
                }

                // Visible In-App YouTube Mini Dock (renders only when WebView is active & sheet minimized)
                if (ytHasActiveVideo && !showNowPlayingScreen && !showAgentCompanionScreen && sharedYouTubeWebView != null) {
                    com.tunemind.app.ui.components.TuneMindYouTubeMiniDock(
                        webView = sharedYouTubeWebView,
                        title = ytTitle.orEmpty(),
                        artist = ytArtist.orEmpty(),
                        isPlaying = ytPlaying,
                        accentColor = adaptiveState.primaryAccent,
                        onTogglePlay = { vm.togglePlayback() },
                        onExpand = { showNowPlayingScreen = true },
                        onClose = {
                            com.tunemind.app.provider.TuneMindYouTubeEmbedController.stop(clearMetadata = true)
                        },
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .placeWhenVisible(baseVisible)
                            .navigationBarsPadding()
                            .padding(bottom = 86.dp)
                    )
                }

                if (detectiveOpen && hasAiFeatureAccess && chatOwner != null && boundChatOwner == chatOwner) {
                    com.tunemind.app.ui.screens.SongDetectiveScreen(
                        agentVoiceManager, chatOwner, onClose = { detectiveOpen = false }
                    )
                }

                // Dedicated Full-Screen Chat & Voice Companion Modal Overlay
                androidx.compose.animation.AnimatedVisibility(
                    visible = showAgentCompanionScreen && hasAiFeatureAccess,
                    enter = androidx.compose.animation.fadeIn() +
                        androidx.compose.animation.slideInVertically { it / 6 },
                    exit = androidx.compose.animation.fadeOut() +
                        androidx.compose.animation.slideOutVertically { it / 6 }
                ) {
                    val useRealtimeUi = selectedAgentModeTab == com.tunemind.app.ui.screens.AgentModeTab.VOICE ||
                        realtimeState.isSessionActive ||
                        realtimeState.phase == com.tunemind.app.domain.voice.RealtimePhase.ERROR
                    var inspectedChatUniversalCard by remember {
                        mutableStateOf<com.tunemind.app.domain.voice.ChatUniversalSongCard?>(null)
                    }
                    com.tunemind.app.ui.screens.AgentCompanionOverlay(
                        onOpenSongDetective = {
                            if (requireAiFeatureAccess()) {
                                agentVoiceManager.selectChatMode("lyrics")
                                updateAgentModeTab(com.tunemind.app.ui.screens.AgentModeTab.CHAT)
                            }
                        },
                        agentState = if (useRealtimeUi) realtimeState.toLegacyAgentState() else agentState,
                        currentTrackName = effectiveGlobalTitle,
                        artistName = effectiveGlobalArtist,
                        isMusicPlaying = effectiveGlobalPlaying,
                        energy = if (realtimeState.isSessionActive) {
                            (0.5f + realtimeState.micEnergy * 0.5f).coerceIn(0.4f, 1f)
                        } else {
                            energy
                        },
                        voiceStatus = realtimeState.liveTranscript,
                        pendingProposedTrack = pendingProposedTrack,
                        onApproveProposedTrack = {
                            agentVoiceManager.approvePendingProposedTrack()
                        },
                        onOrbTapped = toggleRealtimeVoiceOrb,
                        onStopVoice = realtimeVoiceAgent::stopSession,
                        isOrbActive = showAgentCompanionScreen,
                        onOpenPlaylists = {
                            selectedPlaylistNavName = null
                            showPlaylistsScreen = true
                        },
                        onOpenPlaybackOutput = {
                            showAgentCompanionScreen = false
                            flowDestination = FlowOverviewDestination.PLAYBACK_OUTPUT
                        },
                        realtimePhase = if (useRealtimeUi) realtimeState.phase else null,
                        isRealtimeMicCapturing = realtimeState.isMicCapturing,
                        activeToolStatus = if (realtimeState.isSessionActive) realtimeState.activeToolStatus else "",
                        voiceToolSteps = if (realtimeState.isSessionActive) realtimeState.toolSteps else emptyList(),
                        selectedModeTab = selectedAgentModeTab,
                        onSelectModeTab = updateAgentModeTab,
                        chatMessages = chatMessages,
                        thinkingSteps = thinkingSteps,
                        savedThreads = savedChatThreads,
                        chatManager = agentVoiceManager.takeIf { boundChatOwner == chatOwner },
                        chatAccountLabel = chatOwner?.takeIf { boundChatOwner == it }
                            ?.let { authSession.email.ifBlank { authSession.displayName } },
                        activeThreadId = activeChatThreadId,
                        currentTrackPlayerLabel = homeState.nowPlaying?.sourcePackage?.let { pkg ->
                            when {
                                pkg.contains("spotify", true) -> "Spotify"
                                pkg.contains("youtube.music", true) -> "YouTube Music"
                                pkg.contains("boomplay", true) -> "Boomplay"
                                pkg.contains("audiomack", true) -> "Audiomack"
                                pkg.contains("local", true) || pkg.contains("tunemind", true) -> "Phone Audio"
                                else -> null
                            }
                        },
                        defaultPlayerName = run {
                            val reg = com.tunemind.app.provider.MusicProviderRegistry.getInstance(context)
                            val rawId = selectedTargetPlayer.takeUnless {
                                it.isBlank() || it.equals("tunemind_inapp", ignoreCase = true)
                            } ?: reg.getPreferredProviderId()
                            val pref = reg.getProvider(rawId)
                            com.tunemind.app.ui.components.MusicPlayerUiHelper.shortDisplayName(pref)
                        },
                        onSendChatMessage = { msg ->
                            agentVoiceManager.submitChatTextMessage(msg)
                        },
                        onClearChat = {
                            agentVoiceManager.clearChatMessages()
                        },
                        onSelectThread = { threadId ->
                            agentVoiceManager.switchToChatThread(threadId)
                        },
                        onDeleteThread = { threadId ->
                            agentVoiceManager.deleteChatThread(threadId)
                        },
                        onPlayChatTrack = { track -> openSelectedTrack(track) },
                        onSaveJourney = { id, tracks, continueInVoice ->
                            val saved = ListeningJourneyStore.select(context, id, tracks)
                            if (saved != null) {
                                if (continueInVoice) {
                                    updateAgentModeTab(com.tunemind.app.ui.screens.AgentModeTab.VOICE)
                                    showAgentCompanionScreen = true
                                } else {
                                    com.tunemind.app.ui.feedback.TuneMindFeedbackCenter.showSuccess("Journey saved", saved.title)
                                }
                            }
                        },
                        journey = journey,
                        journeyPlaying = journey?.nextTrack?.let { track ->
                            val provider = ListeningJourneyPlayback.preferredProvider(context, selectedTargetPlayer)
                            (localJourneyPosition == (journey.id to journey.position) &&
                                com.tunemind.app.provider.TuneMindInAppPlayer.isPlaying()) ||
                                ListeningJourneyPlayback.externalPlaying(context, track, provider)
                        } == true,
                        journeyPlayLabel = ListeningJourneyPlayback.preferredProvider(context, selectedTargetPlayer).let { provider ->
                            if (ListeningJourneyPlayback.usesPhoneAudio(provider)) "Play" else "Open in " + provider.displayName
                        },
                        onResumeJourney = {
                            val active = ListeningJourneyStore.active(context)
                            val track = active?.nextTrack
                            if (active != null && track != null) {
                                val provider = ListeningJourneyPlayback.preferredProvider(context, selectedTargetPlayer)
                                if (ListeningJourneyPlayback.usesPhoneAudio(provider)) {
                                    coroutineScope.launch {
                                        vm.reportPlaybackLaunchResult(ListeningJourneyPlayback.playLocal(context, active))
                                    }
                                } else {
                                    openSelectedTrack(track)
                                }
                            }
                        },
                        onAdvanceJourney = {
                            val active = ListeningJourneyStore.active(context)
                            if (active?.nextTrack != null) {
                                val provider = ListeningJourneyPlayback.preferredProvider(context, selectedTargetPlayer)
                                if (ListeningJourneyPlayback.ownsLocalPlayback() || ListeningJourneyPlayback.usesPhoneAudio(provider)) {
                                    coroutineScope.launch {
                                        val result = ListeningJourneyPlayback.skipLocal(context, active)
                                        if (ListeningJourneyStore.active(context)?.nextTrack != null) vm.reportPlaybackLaunchResult(result)
                                    }
                                } else {
                                    ListeningJourneyStore.update(context, active) { it.copy(position = it.position + 1) }
                                }
                            }
                        },
                        onDismiss = {
                            awaitingOrbPermission = false
                            if (realtimeVoiceAgent.uiState.value.isSessionActive) realtimeVoiceAgent.stopSession()
                            inspectedChatUniversalCard = null
                            showAgentCompanionScreen = false
                        },
                        onInspectUniversalCard = { card ->
                            inspectedChatUniversalCard = card
                        },
                        savedTrackKeys = remember(crossAppLibraryTracks) {
                            crossAppLibraryTracks
                                .filter { it.isLiked }
                                .map { com.tunemind.app.domain.model.TrackIdentityResolver.buildNormalizedMatchKey(it.title, it.artist) }
                                .toSet()
                        },
                        onSaveChatTrack = { trackItem ->
                            vm.saveTrackToCrossAppLiked(
                                title = trackItem.title,
                                artist = trackItem.artist,
                                sourcePkg = trackItem.source_player ?: selectedTargetPlayer,
                                trackId = trackItem.track_id,
                                album = trackItem.album,
                                albumArtUrl = trackItem.album_art_url,
                                durationMs = trackItem.duration_ms ?: 0L
                            )
                        }
                    )

                    inspectedChatUniversalCard?.let { card ->
                        val vaultStatus = stableResolveVaultStatus(
                            card.title,
                            card.artist,
                            null,
                            card.recordingId
                        )
                        com.tunemind.app.ui.components.UniversalSongMemoryProfileSheet(
                            target = com.tunemind.app.ui.components.SongMemorySheetTarget(
                                title = card.title,
                                artist = card.artist,
                                recordingId = card.recordingId,
                                trackId = card.recordingId,
                                album = card.album,
                                albumArtUrl = card.albumArtUrl,
                                playCountHint = card.observedPlayCount,
                                vaultStatusHint = vaultStatus
                            ),
                            vm = vm,
                            onDismiss = { inspectedChatUniversalCard = null },
                            onPlayNow = {
                                playAnyTrack(card.title, card.artist, null, selectedTargetPlayer)
                            }
                        )
                    }
                }

                if (showAgentGuideSheet) {
                    com.tunemind.app.ui.components.TuneMindGuideSheet(
                        initialSection = activeGuideSection,
                        onDismiss = { showAgentGuideSheet = false },
                        onRunPrompt = runPrompt@{ prompt ->
                            if (!requireAiFeatureAccess()) return@runPrompt
                            updateAgentModeTab(com.tunemind.app.ui.screens.AgentModeTab.CHAT)
                            showAgentCompanionScreen = true
                            agentVoiceManager.submitChatTextMessage(prompt)
                        },
                        onOpenSettings = { showSettingsScreen = true },
                        onReplayWelcomeTour = { showWelcomeTour = true }
                    )
                }

                if (showWelcomeTour) {
                    com.tunemind.app.ui.components.TuneMindWelcomeTourDialog(
                        onFinish = {
                            playerPrefs.edit().putBoolean("completed_welcome_tour", true).apply()
                            showWelcomeTour = false
                        },
                        onOpenFullGuide = {
                            playerPrefs.edit().putBoolean("completed_welcome_tour", true).apply()
                            showWelcomeTour = false
                            openGuideSection(com.tunemind.app.ui.components.TuneMindGuideSection.SETUP)
                        }
                    )
                }

                if (showPremiumWelcomeDialog && (billingState.hasPaidAccess || billingState.hasActiveTrial)) {
                    val markPremiumWelcomed = {
                        val periodKey = if (billingState.hasPaidAccess) {
                            "${billingState.tier.name}_${billingState.premiumAccessUntilMs}"
                        } else {
                            "TRIAL_${billingState.trialEndsAtMs}"
                        }
                        playerPrefs.edit().putString("welcomed_premium_period", periodKey).apply()
                        showPremiumWelcomeDialog = false
                    }
                    com.tunemind.app.ui.components.TuneMindPremiumWelcomeDialog(
                        billingState = billingState,
                        onDismiss = markPremiumWelcomed,
                        onTryVoice = {
                            markPremiumWelcomed()
                            toggleRealtimeVoiceOrb()
                        },
                        onTryChat = {
                            markPremiumWelcomed()
                            updateAgentModeTab(com.tunemind.app.ui.screens.AgentModeTab.CHAT)
                            showAgentCompanionScreen = true
                        },
                        onTryForYou = {
                            markPremiumWelcomed()
                            requestedDopamineSubTab = 2
                            requestedScreenPage = 0
                        }
                    )
                }

                if (showSubscriptionManagementScreen || showPaywallSheet) {
                    androidx.compose.runtime.LaunchedEffect(lifecycleOwner, authSession.userId, showPaywallSheet) {
                        lifecycleOwner.lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
                            com.tunemind.app.billing.TuneMindBillingManager.getInstance(context).watchPlayPrices()
                        }
                    }
                }

                if (showSubscriptionManagementScreen) {
                    androidx.compose.runtime.LaunchedEffect(Unit) { com.tunemind.app.ProductAnalytics.track(context, com.tunemind.app.ProductAnalytics.Event.subscription_viewed) }
                    com.tunemind.app.ui.screens.SubscriptionManagementScreen(
                        billingState = billingState,
                        signedIn = authSession.isSupabaseAuthenticated,
                        showUsageFirst = subscriptionUsageFirst,
                        onBack = { showSubscriptionManagementScreen = false },
                        onOpenPlans = { vm.openPaywall(reason = null, focusTopUps = false) },
                        onUpgradeToUltra = {
                            com.tunemind.app.billing.TuneMindBillingManager.getInstance(context)
                                .launchSubscriptionPurchase(
                                    this@MainActivity,
                                    com.tunemind.app.billing.TuneMindBillingManager.PRODUCT_ULTRA_MONTHLY
                                )
                        },
                        onPurchaseBoost = { productId ->
                            com.tunemind.app.billing.TuneMindBillingManager.getInstance(context)
                                .launchBoostPurchase(this@MainActivity, productId)
                        },
                        onRestore = {
                            com.tunemind.app.billing.TuneMindBillingManager.getInstance(context).restorePurchases()
                        },
                        onManageInPlay = {
                            com.tunemind.app.billing.TuneMindBillingManager.getInstance(context)
                                .openManageSubscriptionsInPlayStore(context)
                        },
                        onRefreshAccess = {
                            com.tunemind.app.billing.TuneMindBillingManager.getInstance(context).refreshSubscription()
                        }
                    )
                }

                if (showPaywallSheet) {
                    androidx.compose.runtime.LaunchedEffect(Unit) { com.tunemind.app.ProductAnalytics.track(context, com.tunemind.app.ProductAnalytics.Event.subscription_viewed) }
                    com.tunemind.app.ui.components.PremiumAccessPage(
                        billingState = billingState,
                        signedIn = authSession.isSupabaseAuthenticated,
                        reason = paywallTriggerReason,
                        onBack = vm::dismissPaywall,
                        onCheckAccess = {
                            com.tunemind.app.billing.TuneMindBillingManager.getInstance(context).refreshSubscription()
                        },
                        onPurchase = { productId ->
                            com.tunemind.app.billing.TuneMindBillingManager.getInstance(context)
                                .launchSubscriptionPurchase(this@MainActivity, productId)
                        },
                        onRestore = {
                            com.tunemind.app.billing.TuneMindBillingManager.getInstance(context).restorePurchases()
                        },
                        onManage = {
                            com.tunemind.app.billing.TuneMindBillingManager.getInstance(context)
                                .openManageSubscriptionsInPlayStore(context)
                        },
                        onOpenRoadmap = { showRoadmapScreen = true }
                    )
                }

                if (showRoadmapScreen) {
                    com.tunemind.app.ui.screens.WhatsComingNextScreen(
                        onBack = { showRoadmapScreen = false },
                        onOpenFeedback = {
                            showRoadmapScreen = false
                            if (showPaywallSheet) vm.dismissPaywall()
                            showSupportScreen = true
                        }
                    )
                }

                // Unified bottom-docked feedback & offline status stack (never blocks top headers or overlaps)
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(start = 14.dp, end = 14.dp, bottom = if (baseVisible) 92.dp else 12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    com.tunemind.app.ui.feedback.TuneMindGlobalBannerHost(
                        primaryAccent = adaptiveState.primaryAccent,
                        onOpenSettings = { showSettingsScreen = true },
                        onReconnectSpotify = {
                            openSpotifySetupInSettings = true
                            showSettingsScreen = true
                        },
                        onAllowMicPermission = { com.tunemind.app.util.PermissionUtils.openAppDetailsSettings(context) },
                        onAllowNotificationAccess = {
                            com.tunemind.app.util.PermissionUtils.openNotificationListenerSettings(context)
                        },
                        onUseYouTubeInApp = {
                            val recovered = stalledRecoveryAttempt
                            stalledRecoveryAttempt = null
                            val target = recovered?.let { it.title to it.artist }
                                ?: homeState.nowPlaying?.let { (it.title ?: "") to (it.artist ?: "") }
                            if (target != null && target.first.isNotBlank()) {
                                agentVoiceManager.playTrackImmediatelyWithVoice(
                                    title = target.first,
                                    artist = target.second,
                                    targetPlayer = com.tunemind.app.provider.YouTubeMusicProvider.YTM_PACKAGE,
                                    neverOpenExternalApp = true
                                )
                            }
                        }
                    )

                    if (baseVisible) com.tunemind.app.ui.components.NetworkConnectivityBanner(
                        onRetrySync = {
                            vm.refreshBillingEntitlement(context)
                            vm.refreshCrossAppIntelligence()
                        }
                    )
                }

            }
        }
    }

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        captureRecoveryIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        ProductAnalytics.resume(applicationContext)
        com.tunemind.app.provider.MusicPlayerAutoLauncher.cancelReturnNotification(this)
        lifecycleScope.launch(Dispatchers.IO) {
            forceRebindListener(this@MainActivity)
        }
    }

    companion object {
        // Production behavior: returning signed-in users go straight into TuneMind after splash.
        private const val ALWAYS_SHOW_ONBOARDING_AFTER_SPLASH_FOR_TESTING = false

        fun forceRebindListener(context: Context) {
            try {
                if (!NotificationAccess.isEnabled(context)) return

                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    NotificationListenerService.requestRebind(
                        ComponentName(context, TuneMindListenerService::class.java)
                    )
                }
                TuneMindListenerService.instance?.observerOrNull()?.let { obs ->
                    if (!obs.isStarted) {
                        obs.start()
                    } else {
                        obs.refreshSessions(force = true)
                    }
                }
            } catch (t: Throwable) {
                Log.w("MainActivity", "forceRebindListener notice: ${t.message}")
            }
        }
    }
}

@Composable
private fun CrashDiagnosticsScreen(error: Throwable, onRestart: () -> Unit) {
    Surface(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF05060A))
            .padding(24.dp),
        color = Color(0xFF05060A)
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                "TuneMind Diagnostics",
                color = Color(0xFFFF2A55),
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                "An unexpected condition occurred during startup:",
                color = Color.White,
                fontSize = 13.sp
            )
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = Color(0xFF1E1014),
                border = androidx.compose.foundation.BorderStroke(1.dp, Color.White.copy(alpha = 0.1f)),
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                Text(
                    text = "${error::class.java.simpleName}: ${error.message}\n\n" +
                            error.stackTrace.take(12).joinToString("\n"),
                    color = Color.White.copy(alpha = 0.7f),
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.padding(14.dp)
                )
            }
            Button(
                onClick = onRestart,
                colors = ButtonDefaults.buttonColors(
                    containerColor = Color(0xFF00E5FF),
                    contentColor = Color.Black
                ),
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp)
            ) {
                Text("Restart TuneMind", fontWeight = FontWeight.Bold)
            }
        }
    }
}
