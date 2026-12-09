package com.tunemind.app.ui.screens

import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.tunemind.app.ui.AudioFocusBehavior
import com.tunemind.app.ui.TuneMindViewModel
import com.tunemind.app.ui.components.SoftGlassCard
import com.tunemind.app.ui.components.StudioAmbientBackground
import com.tunemind.app.ui.components.StudioHairlineDivider
import com.tunemind.app.ui.components.StudioSectionHeader
import com.tunemind.app.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    vm: TuneMindViewModel,
    onBack: () -> Unit,
    onOpenCrossApp: () -> Unit,
    onOpenWeeklyReport: () -> Unit,
    onOpenAccountAuth: () -> Unit = {},
    onOpenSupport: () -> Unit = {},
    onOpenLegal: (Int) -> Unit = {},
    onOpenAppGuide: () -> Unit = {},
    onReplayWelcomeTour: () -> Unit = {},
    openSpotifySetupInitially: Boolean = false,
    onSpotifySetupSheetConsumed: () -> Unit = {}
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val coroutineScope = rememberCoroutineScope()
    val registry = remember(context) { com.tunemind.app.provider.MusicProviderRegistry.getInstance(context) }
    var selectedProviderId by remember { mutableStateOf(registry.getPreferredProviderId()) }
    var alwaysAsk by remember { mutableStateOf(registry.isAlwaysAskEnabled()) }
    val providers = remember(registry) {
        com.tunemind.app.ui.components.MusicPlayerUiHelper.filterMusicPlayers(
            context = context,
            rawProviders = registry.getInstalledProviders()
        )
    }
    var showResetSheet by remember { mutableStateOf(false) }
    var showListeningHealth by remember { mutableStateOf(false) }

    val isBatteryIgnored by vm.isBatteryOptimizationIgnored.collectAsState()
    val audioFocusBehavior by vm.audioFocusBehavior.collectAsState()
    val isDecibelSafetyEnabled by vm.isDecibelSafetyAlertEnabled.collectAsState()

    val autonomousDjEnabled by com.tunemind.app.domain.voice.AgentSettingsStore.autonomousDjEnabled.collectAsState()
    val upNextAutoOverrideEnabled by com.tunemind.app.domain.voice.AgentSettingsStore.upNextAutoOverrideEnabled.collectAsState()
    val stayInTuneMindEnabled by com.tunemind.app.domain.voice.AgentSettingsStore.stayInTuneMindEnabled.collectAsState()
    val strictNoAppSwitchEnabled by com.tunemind.app.domain.voice.AgentSettingsStore.strictNoAppSwitchEnabled.collectAsState()
    val preferInAppPlayerEnabled by com.tunemind.app.domain.voice.AgentSettingsStore.preferInAppPlayerEnabled.collectAsState()
    val backgroundAutoPlayEnabled by com.tunemind.app.domain.voice.AgentSettingsStore.backgroundAutoPlayEnabled.collectAsState()
    val kidsModeEnabled by com.tunemind.app.domain.voice.AgentSettingsStore.kidsModeEnabled.collectAsState()
    val spotifyFreeOpenInSpotify by com.tunemind.app.domain.voice.AgentSettingsStore.spotifyFreeOpenInSpotify.collectAsState()
    val autoReturnAfterSpotifyWake by com.tunemind.app.domain.voice.AgentSettingsStore.autoReturnAfterSpotifyWakeEnabled.collectAsState()

    var hasNotificationAccess by remember { mutableStateOf(com.tunemind.app.util.PermissionUtils.hasNotificationListenerPermission(context)) }
    var hasAudioPermission by remember { mutableStateOf(com.tunemind.app.util.PermissionUtils.hasAudioStoragePermission(context)) }
    var hasOverlayPermission by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT < Build.VERSION_CODES.M || android.provider.Settings.canDrawOverlays(context)
        )
    }

    val fatigueSensitivity by com.tunemind.app.domain.voice.AgentSettingsStore.repetitionSensitivity.collectAsState()
    val chronoReceptivity by com.tunemind.app.domain.voice.AgentSettingsStore.lateNightComfortEnabled.collectAsState()
    val cloakingSession by com.tunemind.app.domain.voice.AgentSettingsStore.privateSessionEnabled.collectAsState()
    val deduplicateLogs by com.tunemind.app.domain.voice.AgentSettingsStore.mergeDuplicatePlaysEnabled.collectAsState()
    val spotifyConnectStatus by com.tunemind.app.provider.SpotifyPremiumConnectManager.statusFlow.collectAsState()
    val billingState by vm.billingState.collectAsState()

    LaunchedEffect(openSpotifySetupInitially) {
        if (openSpotifySetupInitially) {
            onSpotifySetupSheetConsumed()
        }
    }

    val scrollState = rememberScrollState()
    val colors = TuneMindTheme.colors
    val safeGreen = Color(0xFF10B981)
    val warnAmber = Color(0xFFF59E0B)
    val dangerRed = Color(0xFFFF4D6D)

    val refreshAllSystemStates: () -> Unit = remember(context) {
        {
            com.tunemind.app.domain.voice.AgentSettingsStore.ensureLoaded(context)
            com.tunemind.app.provider.SpotifyPremiumConnectManager.ensureLoaded(context)
            com.tunemind.app.data.ingestion.SpotifyLibrarySyncEngine.ensureLoaded(context)
            vm.checkBatteryOptimization(context)
            hasNotificationAccess = com.tunemind.app.util.PermissionUtils.hasNotificationListenerPermission(context)
            hasAudioPermission = com.tunemind.app.util.PermissionUtils.hasAudioStoragePermission(context)
            hasOverlayPermission = com.tunemind.app.util.PermissionUtils.hasOverlayPermission(context)
            if (hasNotificationAccess) {
                com.tunemind.app.util.PermissionUtils.kickstartMediaObservation(context)
            }
            selectedProviderId = registry.getPreferredProviderId()
            alwaysAsk = registry.isAlwaysAskEnabled()
        }
    }

    val audioPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasAudioPermission = granted || com.tunemind.app.util.PermissionUtils.hasAudioStoragePermission(context)
        if (!hasAudioPermission &&
            com.tunemind.app.util.PermissionUtils.isRuntimePermissionPermanentlyDeniedAfterResult(
                context = context,
                permission = com.tunemind.app.util.PermissionUtils.audioStoragePermissionName(),
                granted = false
            )
        ) {
            com.tunemind.app.util.PermissionUtils.openAppDetailsSettings(context)
        }
        refreshAllSystemStates()
    }

    LaunchedEffect(Unit) {
        refreshAllSystemStates()
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshAllSystemStates()
                coroutineScope.launch {
                    delay(350L)
                    refreshAllSystemStates()
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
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
            // Top Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back",
                        tint = Color(0xFFF8FAFC)
                    )
                }
                Text(
                    text = "Settings",
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFFF8FAFC)
                )
            }

            Spacer(modifier = Modifier.height(14.dp))

            // Listening Health & Tracking Centre (100% Free)
            if (com.tunemind.app.domain.retention.RetentionFeatureFlags.isEnabled(
                    context,
                    com.tunemind.app.domain.retention.RetentionFeatureFlags.KEY_LISTENING_HEALTH
                )
            ) {
                val healthStatusColor = if (hasNotificationAccess && isBatteryIgnored) safeGreen else warnAmber
                val healthStatusText = if (!hasNotificationAccess) {
                    "Permission Missing · Tap to fix"
                } else if (!isBatteryIgnored) {
                    "Battery Restricted · Tap to inspect"
                } else {
                    "Healthy · Run Tracking Test & Diagnostics"
                }
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = Color(0xFF17110B),
                    border = BorderStroke(1.dp, healthStatusColor.copy(alpha = 0.45f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showListeningHealth = true }
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "LISTENING HEALTH CENTRE",
                                color = healthStatusColor,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 1.2.sp
                            )
                            Text(
                                text = "Tracking Diagnostics, Test & Coverage",
                                color = Color(0xFFF8FAFC),
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = healthStatusText,
                                color = Color.White.copy(alpha = 0.68f),
                                fontSize = 12.sp
                            )
                        }
                        Icon(
                            imageVector = Icons.Rounded.ChevronRight,
                            contentDescription = "Open Listening Health",
                            tint = healthStatusColor
                        )
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
            }

            // 0. TuneMind Pro & Subscription Plan
            Column(modifier = Modifier.fillMaxWidth()) {
                StudioSectionHeader(title = "TuneMind Pro & Plan")
                Spacer(modifier = Modifier.height(6.dp))
                StudioHairlineDivider()
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            vm.openPaywall(
                                if (billingState.hasProAccess) null
                                else "Start your 7-day free trial for Pulse Voice Agent, 15 daily For You picks & Vault insights."
                            )
                        }
                        .padding(vertical = 13.dp, horizontal = 2.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = if (billingState.hasProAccess) safeGreen else colors.primaryAccent,
                            modifier = Modifier.size(19.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            val planTitle = when {
                                billingState.isTrial -> "7-Day Free Trial Active (${billingState.trialDaysRemaining}d left)"
                                billingState.hasProAccess -> "TuneMind Pro Active"
                                else -> "Free Forever · Upgrade to Pro"
                            }
                            val planDesc = when {
                                billingState.hasProAccess && billingState.dailyAgentLimit > 0 ->
                                    "${billingState.dailyAgentUsed}/${billingState.dailyAgentLimit} daily AI chats used · Tap to manage"
                                billingState.hasProAccess ->
                                    "Full Conversational Agent & 15 Daily Picks active"
                                else ->
                                    "Unlimited tracking & Spotify playback free · Try Pro 7 days free"
                            }
                            Text(
                                text = planTitle,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                                color = Color(0xFFF8FAFC)
                            )
                            Text(
                                text = planDesc,
                                fontSize = 12.sp,
                                color = if (billingState.hasProAccess) safeGreen.copy(alpha = 0.90f) else Color.White.copy(alpha = 0.58f)
                            )
                        }
                    }
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.45f)
                    )
                }
                StudioHairlineDivider()
            }

            Spacer(modifier = Modifier.height(18.dp))

            // 1. Voice & Playback (Open-Canvas Section)
            Column(modifier = Modifier.fillMaxWidth()) {
                StudioSectionHeader(title = "Voice & Playback")
                Spacer(modifier = Modifier.height(6.dp))
                StudioHairlineDivider()

            SettingsSwitchRow(
                title = "Hands-Free DJ",
                description = if (autonomousDjEnabled) {
                    "Asks what to play next when a song finishes."
                } else {
                    "Off: TuneMind stays quiet until you speak or tap."
                },
                checked = autonomousDjEnabled,
                onCheckedChange = {
                    com.tunemind.app.domain.voice.AgentSettingsStore.setAutonomousDjEnabled(context, it)
                }
            )
            StudioHairlineDivider()

            SettingsSwitchRow(
                title = "Override External Player Queue (Up Next)",
                description = if (upNextAutoOverrideEnabled) {
                    "ON: When playing in Spotify or any music player, TuneMind plays your 5-song Fresh Up Next queue next instead of the player's queue."
                } else {
                    "OFF: Lets Spotify or your music player advance its own queue unless you tap Next."
                },
                checked = upNextAutoOverrideEnabled,
                onCheckedChange = {
                    vm.setUpNextAutoOverrideEnabled(it)
                }
            )
            StudioHairlineDivider()

            SettingsSwitchRow(
                title = "Never Leave TuneMind",
                description = if (strictNoAppSwitchEnabled) {
                    "Strictly keeps playback in TuneMind (Spotify Premium Direct Connect, Local, Audius, warm session, or built-in full player)."
                } else {
                    "Hybrid Mode: Plays inside TuneMind first, then opens exact links when external apps are cold."
                },
                checked = strictNoAppSwitchEnabled,
                onCheckedChange = {
                    com.tunemind.app.domain.voice.AgentSettingsStore.setStrictNoAppSwitchEnabled(context, it)
                }
            )
            StudioHairlineDivider()

            SettingsSwitchRow(
                title = "Kids & Family Safe Mode",
                description = if (kidsModeEnabled) {
                    "Active: Filters explicit songs and favors kid-safe music."
                } else {
                    "Off: Ask TuneMind for kids songs anytime or toggle safe mode here."
                },
                checked = kidsModeEnabled,
                onCheckedChange = {
                    com.tunemind.app.domain.voice.AgentSettingsStore.setKidsModeEnabled(context, it)
                }
            )
            StudioHairlineDivider()

            SettingsSwitchRow(
                title = "Stay in TuneMind",
                description = if (stayInTuneMindEnabled) {
                    "Controls active Boomplay, YouTube Music, Spotify, and Audiomack sessions quietly without app-switching."
                } else {
                    "Off: Opens your selected music app directly when starting a track."
                },
                checked = stayInTuneMindEnabled,
                onCheckedChange = {
                    com.tunemind.app.domain.voice.AgentSettingsStore.setStayInTuneMindEnabled(context, it)
                }
            )
            StudioHairlineDivider()

            SettingsSwitchRow(
                title = "Built-In Audio Player",
                description = if (preferInAppPlayerEnabled) {
                    "Plays local files, Audius streams, and previews directly in TuneMind."
                } else {
                    "Off: Routes playback to your selected music app."
                },
                checked = preferInAppPlayerEnabled,
                onCheckedChange = {
                    com.tunemind.app.domain.voice.AgentSettingsStore.setPreferInAppPlayerEnabled(context, it)
                }
            )
            StudioHairlineDivider()

            SettingsSwitchRow(
                title = "Auto-Switch Overplayed Songs",
                description = if (backgroundAutoPlayEnabled) {
                    "Automatically switches away when a song gets overplayed."
                } else {
                    "Recommended off: You approve every track change."
                },
                checked = backgroundAutoPlayEnabled,
                onCheckedChange = {
                    com.tunemind.app.domain.voice.AgentSettingsStore.setBackgroundAutoPlayEnabled(context, it)
                }
            )
            StudioHairlineDivider()

            // Hybrid Cross-App Detection inline status
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Cross-App Hybrid Engine",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color(0xFFF8FAFC)
                    )
                    Text(
                        text = if (hasNotificationAccess) "Ready" else "Grant Access",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (hasNotificationAccess) safeGreen else warnAmber
                    )
                }

                Text(
                    text = if (hasNotificationAccess) {
                        "Detected ${providers.size} installed music player(s). Songs played across any app are saved permanently into dynamic Library tabs."
                    } else {
                        "Grant Music Detection access below so TuneMind detects songs from Boomplay, YouTube Music, Spotify, Audiomack, and phone audio automatically."
                    },
                    fontSize = 12.sp,
                    color = if (hasNotificationAccess) Color.White.copy(alpha = 0.60f) else warnAmber,
                    lineHeight = 17.sp
                )
            }
            }

            Spacer(modifier = Modifier.height(22.dp))

            // 1b. Partner Streaming & Sync (Coming Soon — Official Partner Integrations)
            Column(modifier = Modifier.fillMaxWidth()) {
                StudioSectionHeader(title = "Streaming Partners · Coming Soon")
                Spacer(modifier = Modifier.height(6.dp))
                StudioHairlineDivider()

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Text(
                                    text = "Direct Library Sync & In-App Streaming",
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = Color(0xFFF8FAFC)
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "Official partner integrations with Spotify, Boomplay, Audiomack, and YouTube Music are coming soon so you can sync playlists and stream directly without leaving TuneMind.",
                                fontSize = 12.sp,
                                color = Color.White.copy(alpha = 0.64f),
                                lineHeight = 17.sp
                            )
                        }
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = colors.primaryAccent.copy(alpha = 0.16f),
                            border = BorderStroke(1.dp, colors.primaryAccent.copy(alpha = 0.35f))
                        ) {
                            Text(
                                text = "Coming Soon",
                                fontSize = 11.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.primaryAccent,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        com.tunemind.app.ui.components.SpotifyAttributionBadge()
                        listOf("YouTube Music", "Boomplay", "Audiomack").forEach { partnerName ->
                            Surface(
                                shape = RoundedCornerShape(999.dp),
                                color = Color.White.copy(alpha = 0.06f),
                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.12f))
                            ) {
                                Text(
                                    text = partnerName,
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = Color.White.copy(alpha = 0.72f),
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                        }
                    }

                    Text(
                        text = "Active in v1.0 today: Automatic Listening Detection logs plays across Spotify, Boomplay, Audiomack & YouTube Music. Phone Audio files play right inside TuneMind, while streaming apps open cleanly to your chosen track.",
                        fontSize = 11.5.sp,
                        color = safeGreen.copy(alpha = 0.88f),
                        lineHeight = 16.sp
                    )

                    if (spotifyConnectStatus.isConnected) {
                        OutlinedButton(
                            onClick = {
                                com.tunemind.app.provider.SpotifyPremiumConnectManager.disconnect(context)
                            },
                            modifier = Modifier.fillMaxWidth().height(42.dp),
                            shape = RoundedCornerShape(22.dp),
                            border = BorderStroke(1.dp, dangerRed.copy(alpha = 0.45f)),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = dangerRed)
                        ) {
                            Text("Clear Legacy Spotify Session", fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(22.dp))

            // 2. Permissions (Open-Canvas Section)
            Column(modifier = Modifier.fillMaxWidth()) {
                StudioSectionHeader(title = "Permissions")
                Spacer(modifier = Modifier.height(6.dp))
                StudioHairlineDivider()

            SettingsPermissionRow(
                title = "Music Detection",
                description = if (hasNotificationAccess) {
                    "Reads what song is playing across your music apps."
                } else {
                    "Needed to track plays and freshness automatically."
                },
                isEnabled = hasNotificationAccess,
                colors = colors,
                onClick = {
                    com.tunemind.app.util.PermissionUtils.openNotificationListenerSettings(context)
                }
            )
            if (!hasNotificationAccess && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                Text(
                    text = "Grayed out in Android Settings? Tap here → App Info → ⋮ → Allow restricted settings",
                    fontSize = 11.5.sp,
                    color = warnAmber.copy(alpha = 0.88f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            com.tunemind.app.util.PermissionUtils.openAppDetailsSettings(context)
                        }
                        .padding(bottom = 10.dp)
                )
            }
            StudioHairlineDivider()

            SettingsPermissionRow(
                title = "Local Audio Library",
                description = if (hasAudioPermission) {
                    "Built-in player can play songs saved on your phone."
                } else {
                    "Lets the built-in player find local audio files."
                },
                isEnabled = hasAudioPermission,
                colors = colors,
                onClick = {
                    if (!hasAudioPermission) {
                        runCatching {
                            audioPermissionLauncher.launch(
                                com.tunemind.app.util.PermissionUtils.audioStoragePermissionName()
                            )
                        }.onFailure {
                            com.tunemind.app.util.PermissionUtils.openAppDetailsSettings(context)
                        }
                    } else {
                        com.tunemind.app.util.PermissionUtils.openAppDetailsSettings(context)
                    }
                }
            )
            StudioHairlineDivider()

            SettingsPermissionRow(
                title = "Unrestricted Background",
                description = if (isBatteryIgnored) {
                    "Keeps background sync and tracking running smoothly."
                } else {
                    "Allow unrestricted battery so tracking does not pause."
                },
                isEnabled = isBatteryIgnored,
                colors = colors,
                onClick = { vm.requestIgnoreBatteryOptimization(context) }
            )
            }

            Spacer(modifier = Modifier.height(22.dp))

            // 3. Audio & Hearing (Open-Canvas Section)
            Column(modifier = Modifier.fillMaxWidth()) {
                StudioSectionHeader(title = "Audio & Hearing")
                Spacer(modifier = Modifier.height(6.dp))
                StudioHairlineDivider()

            SettingsSwitchRow(
                title = "Safe Listening Alerts",
                description = "Alerts you before extended high-volume headphone listening passes daily guidelines.",
                checked = isDecibelSafetyEnabled,
                onCheckedChange = { vm.setDecibelSafetyAlertEnabled(it) }
            )
            StudioHairlineDivider()

            Column(modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
                Text(
                    text = "When alerts interrupt music",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                    color = Color.White.copy(alpha = 0.56f),
                    modifier = Modifier.padding(bottom = 6.dp)
                )

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { vm.setAudioFocusBehavior(AudioFocusBehavior.DUCK) }
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    RadioButton(
                        selected = audioFocusBehavior == AudioFocusBehavior.DUCK,
                        onClick = { vm.setAudioFocusBehavior(AudioFocusBehavior.DUCK) },
                        colors = RadioButtonDefaults.colors(selectedColor = colors.primaryAccent)
                    )
                    Column {
                        Text("Lower volume briefly", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = Color(0xFFF8FAFC))
                        Text("Softens music during alerts, then restores it", fontSize = 12.sp, color = Color.White.copy(alpha = 0.56f))
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { vm.setAudioFocusBehavior(AudioFocusBehavior.PAUSE) }
                        .padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    RadioButton(
                        selected = audioFocusBehavior == AudioFocusBehavior.PAUSE,
                        onClick = { vm.setAudioFocusBehavior(AudioFocusBehavior.PAUSE) },
                        colors = RadioButtonDefaults.colors(selectedColor = colors.primaryAccent)
                    )
                    Column {
                        Text("Pause playback", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = Color(0xFFF8FAFC))
                        Text("Pauses music completely until notifications finish", fontSize = 12.sp, color = Color.White.copy(alpha = 0.56f))
                    }
                }
            }
            }

            Spacer(modifier = Modifier.height(22.dp))

            // 4. Appearance Section
            SoftGlassCard(
                modifier = Modifier.fillMaxWidth(),
                accentTint = colors.primaryAccent
            ) {
                AdaptiveAtmosphereSection(vm = vm)
            }

            Spacer(modifier = Modifier.height(22.dp))

            // 5. Default Music Player (Open-Canvas Section)
            Column(modifier = Modifier.fillMaxWidth()) {
                StudioSectionHeader(title = "Default Music Player")
                Spacer(modifier = Modifier.height(6.dp))
                StudioHairlineDivider()

            SettingsSwitchRow(
                title = "Always Ask Before Playing",
                description = "Choose which player to use each time",
                checked = alwaysAsk,
                onCheckedChange = {
                    alwaysAsk = it
                    vm.setAlwaysAskEnabled(context, it)
                }
            )
            StudioHairlineDivider()

            Spacer(modifier = Modifier.height(12.dp))

            com.tunemind.app.ui.components.CompactMusicPlayerGrid(
                providers = providers,
                isProviderSelected = { provider -> provider.providerId == selectedProviderId },
                onSelectProvider = { provider ->
                    selectedProviderId = provider.providerId
                    vm.setPreferredProviderId(context, provider.providerId)
                },
                context = context
            )

            }

            Spacer(modifier = Modifier.height(22.dp))

            // 6. Freshness & Privacy (Open-Canvas Section)
            Column(modifier = Modifier.fillMaxWidth()) {
                StudioSectionHeader(title = "Freshness & Privacy")
                Spacer(modifier = Modifier.height(6.dp))
                StudioHairlineDivider()

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        "Repetition Sensitivity",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color(0xFFF8FAFC)
                    )
                    Text(
                        "${(fatigueSensitivity * 100).toInt()}%",
                        fontSize = 13.sp,
                        color = colors.primaryAccent,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Slider(
                    value = fatigueSensitivity,
                    valueRange = 0.2f..1.0f,
                    onValueChange = {
                        com.tunemind.app.domain.voice.AgentSettingsStore.setRepetitionSensitivity(context, it)
                    },
                    colors = SliderDefaults.colors(
                        thumbColor = colors.primaryAccent,
                        activeTrackColor = colors.primaryAccent,
                        inactiveTrackColor = Color.White.copy(alpha = 0.14f)
                    )
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Relaxed", fontSize = 11.sp, color = Color.White.copy(alpha = 0.50f))
                    Text("Balanced", fontSize = 11.sp, color = Color.White.copy(alpha = 0.50f))
                    Text("Strict", fontSize = 11.sp, color = Color.White.copy(alpha = 0.50f))
                }
            }
            StudioHairlineDivider()

            SettingsSwitchRow(
                title = "Late-Night Comfort",
                description = "Favors warmer, softer tracks after 10:00 PM.",
                checked = chronoReceptivity,
                onCheckedChange = {
                    com.tunemind.app.domain.voice.AgentSettingsStore.setLateNightComfortEnabled(context, it)
                }
            )
            StudioHairlineDivider()

            SettingsSwitchRow(
                title = "Private Session",
                description = "Temporarily pauses listening tracking and history logging.",
                checked = cloakingSession,
                onCheckedChange = {
                    com.tunemind.app.domain.voice.AgentSettingsStore.setPrivateSessionEnabled(context, it)
                }
            )
            StudioHairlineDivider()

            SettingsSwitchRow(
                title = "Merge Duplicate Plays",
                description = "Combines identical songs played across music apps and local players.",
                checked = deduplicateLogs,
                onCheckedChange = {
                    com.tunemind.app.domain.voice.AgentSettingsStore.setMergeDuplicatePlaysEnabled(context, it)
                }
            )
            }

            Spacer(modifier = Modifier.height(22.dp))

            // 6b. Help & Legal (Open-Canvas Section)
            Column(modifier = Modifier.fillMaxWidth()) {
                StudioSectionHeader(title = "Help & Legal")
                Spacer(modifier = Modifier.height(6.dp))
                StudioHairlineDivider()

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenAppGuide() }
                            .padding(vertical = 13.dp, horizontal = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("TuneMind App Guide", fontSize = 15.sp, fontWeight = FontWeight.Medium, color = Color(0xFFF8FAFC))
                            Text("How Freshness, Resting Vault, Voice AI & Music Apps work", fontSize = 12.sp, color = Color.White.copy(alpha = 0.56f))
                        }
                        Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = colors.primaryAccent)
                    }
                    StudioHairlineDivider()

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onReplayWelcomeTour() }
                            .padding(vertical = 13.dp, horizontal = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Replay 4-Step Welcome Tour", fontSize = 15.sp, fontWeight = FontWeight.Medium, color = Color(0xFFF8FAFC))
                            Text("Quick visual overview of TuneMind essentials", fontSize = 12.sp, color = Color.White.copy(alpha = 0.56f))
                        }
                        Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = Color.White.copy(alpha = 0.45f))
                    }
                    StudioHairlineDivider()

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenSupport() }
                            .padding(vertical = 13.dp, horizontal = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Help & Send Feedback", fontSize = 15.sp, fontWeight = FontWeight.Medium, color = Color(0xFFF8FAFC))
                            Text("Troubleshooting guides & bug report form", fontSize = 12.sp, color = Color.White.copy(alpha = 0.56f))
                        }
                        Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = Color.White.copy(alpha = 0.45f))
                    }
                    StudioHairlineDivider()

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenLegal(0) }
                            .padding(vertical = 13.dp, horizontal = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Privacy Policy, Terms & About", fontSize = 15.sp, fontWeight = FontWeight.Medium, color = Color(0xFFF5F3FF))
                            Text("Version, permissions disclosure & open-source notices", fontSize = 12.sp, color = Color(0xFFB8B2CC))
                        }
                        Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = Color(0xFFB8B2CC))
                    }
                    StudioHairlineDivider()

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                val pkg = android.net.Uri.encode(context.packageName)
                                val url = "https://play.google.com/store/account/subscriptions?sku=tunemind_pro_monthly&package=$pkg"
                                runCatching {
                                    context.startActivity(
                                        android.content.Intent(
                                            android.content.Intent.ACTION_VIEW,
                                            android.net.Uri.parse(url)
                                        )
                                    )
                                }
                            }
                            .padding(vertical = 13.dp, horizontal = 2.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Manage or Cancel Subscription", fontSize = 15.sp, fontWeight = FontWeight.Medium, color = Color(0xFFF5F3FF))
                            Text("Open Google Play Subscriptions in one tap", fontSize = 12.sp, color = Color(0xFFB8B2CC))
                        }
                        Icon(Icons.Rounded.ChevronRight, contentDescription = null, tint = Color(0xFFB8B2CC))
                    }
                    StudioHairlineDivider()
            }

            Spacer(modifier = Modifier.height(20.dp))

            // 7. Reset Listening Data
            OutlinedButton(
                onClick = { showResetSheet = true },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(50.dp),
                shape = RoundedCornerShape(28.dp),
                border = BorderStroke(1.dp, dangerRed.copy(alpha = 0.45f)),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = dangerRed)
            ) {
                Icon(Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Reset Listening Data", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }

            Spacer(Modifier.height(28.dp))
        }
    }

    if (showListeningHealth) {
        com.tunemind.app.ui.health.ListeningHealthDialog(
            onDismiss = {
                showListeningHealth = false
                refreshAllSystemStates()
            }
        )
    }

    if (showResetSheet) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showResetSheet = false },
            sheetState = sheetState,
            containerColor = colors.cardSurface,
            contentColor = Color(0xFFF8FAFC),
            dragHandle = { BottomSheetDefaults.DragHandle(color = Color.White.copy(alpha = 0.22f)) }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 24.dp)
                    .padding(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Text(
                    text = "Reset Listening Data?",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = Color(0xFFF8FAFC)
                )
                Text(
                    text = "This clears your local listening history, freshness scores, and resting vault tracks so TuneMind starts fresh.",
                    fontSize = 14.sp,
                    color = Color.White.copy(alpha = 0.66f),
                    lineHeight = 20.sp
                )
                StudioHairlineDivider()
                Button(
                    onClick = {
                        showResetSheet = false
                        vm.resetListeningProfile()
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = dangerRed,
                        contentColor = Color.White
                    ),
                    shape = RoundedCornerShape(28.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                ) {
                    Text("Reset Everything", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                }
                TextButton(
                    onClick = { showResetSheet = false },
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                ) {
                    Text("Cancel", color = Color.White.copy(alpha = 0.64f), fontSize = 14.sp)
                }
            }
        }
    }
}

@Composable
private fun SettingsSwitchRow(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 14.dp, horizontal = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 14.dp)) {
            Text(
                text = title,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                color = Color(0xFFF8FAFC)
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = description,
                fontSize = 12.sp,
                color = Color.White.copy(alpha = 0.56f),
                lineHeight = 17.sp
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange
        )
    }
}

@Composable
private fun SettingsPermissionRow(
    title: String,
    description: String,
    isEnabled: Boolean,
    colors: AdaptiveThemeState,
    onClick: () -> Unit
) {
    val safeGreen = Color(0xFF10B981)

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(vertical = 14.dp, horizontal = 2.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = title,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                color = Color(0xFFF8FAFC)
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = description,
                fontSize = 12.sp,
                color = Color.White.copy(alpha = 0.56f),
                lineHeight = 17.sp
            )
        }

        if (isEnabled) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Check,
                    contentDescription = null,
                    tint = safeGreen,
                    modifier = Modifier.size(16.dp)
                )
                Text(
                    text = "Allowed",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = safeGreen
                )
            }
        } else {
            Text(
                text = "Allow",
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = colors.primaryAccent
            )
        }
    }
}
