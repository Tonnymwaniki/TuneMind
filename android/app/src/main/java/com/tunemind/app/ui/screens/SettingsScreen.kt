package com.tunemind.app.ui.screens

import android.Manifest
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
import androidx.compose.runtime.saveable.rememberSaveable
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
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.tunemind.app.ui.AudioFocusBehavior
import com.tunemind.app.ui.TuneMindViewModel
import com.tunemind.app.ui.components.SoftGlassCard
import com.tunemind.app.ui.components.StudioActionPage
import com.tunemind.app.ui.components.StudioAmbientBackground
import com.tunemind.app.ui.components.StudioHairlineDivider
import com.tunemind.app.ui.components.StudioSectionHeader
import com.tunemind.app.ui.components.StudioDestinationRow
import com.tunemind.app.ui.theme.*
import com.tunemind.app.util.PermissionUtils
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
    onOpenSubscription: () -> Unit = {},
    onOpenSupport: () -> Unit = {},
    onOpenLegal: (Int) -> Unit = {},
    onOpenAppGuide: () -> Unit = {},
    onOpenRoadmap: () -> Unit = {},
    onReplayWelcomeTour: () -> Unit = {},
    openSpotifySetupInitially: Boolean = false,
    onSpotifySetupSheetConsumed: () -> Unit = {}
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val coroutineScope = rememberCoroutineScope()

    var showResetSheet by remember { mutableStateOf(false) }
    var showListeningHealth by remember { mutableStateOf(false) }
    var showPulse by remember { mutableStateOf(false) }

    val isBatteryIgnored by vm.isBatteryOptimizationIgnored.collectAsState()
    val audioFocusBehavior by vm.audioFocusBehavior.collectAsState()
    val isDecibelSafetyEnabled by vm.isDecibelSafetyAlertEnabled.collectAsState()
    val billingState by remember(context) {
        com.tunemind.app.billing.TuneMindBillingManager.getInstance(context).state
    }.collectAsState()

    var showPermissions by remember { mutableStateOf(false) }
    if (showPermissions) {
        val close = {
            com.tunemind.app.ui.onboarding.ListeningSetup.finish(context)
            showPermissions = false
        }
        com.tunemind.app.ui.components.StudioFeatureWindow(onBack = close) {
            com.tunemind.app.ui.onboarding.ListeningSetupScreen(onFinish = close)
        }
    }
    var hasNotificationAccess by remember { mutableStateOf(com.tunemind.app.util.PermissionUtils.hasNotificationListenerPermission(context)) }
    var hasAudioPermission by remember { mutableStateOf(com.tunemind.app.util.PermissionUtils.hasAudioStoragePermission(context)) }
    var hasMicPermission by remember { mutableStateOf(PermissionUtils.hasMicrophonePermission(context)) }
    var appNotificationsEnabled by remember {
        mutableStateOf(NotificationManagerCompat.from(context).areNotificationsEnabled())
    }

    val fatigueSensitivity by com.tunemind.app.domain.voice.AgentSettingsStore.repetitionSensitivity.collectAsState()
    val chronoReceptivity by com.tunemind.app.domain.voice.AgentSettingsStore.lateNightComfortEnabled.collectAsState()
    val cloakingSession by com.tunemind.app.domain.voice.AgentSettingsStore.privateSessionEnabled.collectAsState()
    val deduplicateLogs by com.tunemind.app.domain.voice.AgentSettingsStore.mergeDuplicatePlaysEnabled.collectAsState()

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
            vm.checkBatteryOptimization(context)
            hasNotificationAccess = com.tunemind.app.util.PermissionUtils.hasNotificationListenerPermission(context)
            hasAudioPermission = com.tunemind.app.util.PermissionUtils.hasAudioStoragePermission(context)
            hasMicPermission = PermissionUtils.hasMicrophonePermission(context)
            appNotificationsEnabled = NotificationManagerCompat.from(context).areNotificationsEnabled()
            if (hasNotificationAccess) {
                com.tunemind.app.util.PermissionUtils.kickstartMediaObservation(context)
            }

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

    val micPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        refreshAllSystemStates()
        if (PermissionUtils.isRuntimePermissionPermanentlyDeniedAfterResult(
                context, Manifest.permission.RECORD_AUDIO, granted
            )
        ) {
            PermissionUtils.openAppDetailsSettings(context)
        }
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

            val settingsSubSubtitle = when {
                billingState.hasReviewerAccess -> "Ultra · Complimentary reviewer access"
                billingState.hasActiveTrial -> "7-day free trial · View usage"
                !billingState.entitlementConfirmed -> "Check your plan and usage"
                billingState.hasActivePremiumAccess && billingState.tier == com.tunemind.app.billing.TuneMindTier.ULTRA ->
                    "TuneMind Ultra active · Monthly usage & billing"
                billingState.hasActivePremiumAccess ->
                    "TuneMind Pro active · View usage or upgrade to Ultra"
                else ->
                    "TuneMind Free · View Pro & Ultra AI plans"
            }
            StudioDestinationRow(
                title = "Subscription & usage",
                onClick = onOpenSubscription,
                subtitle = settingsSubSubtitle
            )
            StudioHairlineDivider()

            // Listening Health & Tracking Centre (100% Free)
            if (com.tunemind.app.domain.retention.RetentionFeatureFlags.isEnabled(
                    context,
                    com.tunemind.app.domain.retention.RetentionFeatureFlags.KEY_LISTENING_HEALTH
                )
            ) {
                val healthStatusText = if (!hasNotificationAccess) {
                    "Notification access needed"
                } else if (!isBatteryIgnored) {
                    "Battery restrictions may interrupt tracking"
                } else {
                    "Tracking tests and diagnostics"
                }
                StudioDestinationRow("Listening health", onClick = { showListeningHealth = true }, subtitle = healthStatusText)
                Spacer(modifier = Modifier.height(16.dp))
            }

            StudioDestinationRow("TuneMind Pulse", subtitle = "Morning recap on your home screen", onClick = { showPulse = true })
            Spacer(Modifier.height(16.dp))

            // 2. Permissions (Open-Canvas Section)
            Column(modifier = Modifier.fillMaxWidth()) {
                StudioSectionHeader(title = "Permissions")
                StudioDestinationRow("Listening setup", onClick = { showPermissions = true },
                    subtitle = "Review progress and optional access")
                Spacer(modifier = Modifier.height(6.dp))
                StudioHairlineDivider()

            SettingsPermissionRow(
                title = "Music Detection",
                description = if (hasNotificationAccess) {
                    "Reads playback information from supported music apps."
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
                title = "App Notifications",
                description = "Manage Android alerts for wraps, listening reminders and other TuneMind updates.",
                isEnabled = appNotificationsEnabled,
                colors = colors,
                enabledLabel = "On",
                disabledLabel = "Off",
                onClick = { PermissionUtils.openAppNotificationSettings(context) }
            )
            StudioHairlineDivider()
            SettingsPermissionRow(
                title = "Microphone",
                description = "Optional for Voice. A session starts when you tap the voice orb.",
                isEnabled = hasMicPermission,
                colors = colors,
                onClick = {
                    if (hasMicPermission) {
                        PermissionUtils.openAppDetailsSettings(context)
                    } else {
                        micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    }
                }
            )
            StudioHairlineDivider()
            SettingsPermissionRow(
                title = "Local Audio Library",
                description = if (hasAudioPermission) {
                    "TuneMind can index songs saved on your phone."
                } else {
                    "Optional: lets TuneMind recognize audio files saved on your phone."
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
                title = "Background Battery",
                description = if (isBatteryIgnored) {
                    "Android battery optimisation is off for TuneMind."
                } else {
                    "Adjust this if Android pauses tracking while your screen is off."
                },
                isEnabled = isBatteryIgnored,
                colors = colors,
                enabledLabel = "Unrestricted",
                disabledLabel = "Optimized",
                onClick = { vm.requestIgnoreBatteryOptimization(context) }
            )
            if (PermissionUtils.hasXiaomiAutostart) {
                StudioHairlineDivider()
                SettingsPermissionRow(
                    title = "Background autostart",
                    description = "Allow TuneMind to restart after your phone clears it from memory.",
                    isEnabled = false, disabledLabel = "Review", colors = colors,
                    onClick = { PermissionUtils.openBackgroundLaunch(context) }
                )
            }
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

            // 6. Freshness & Privacy (Open-Canvas Section)
            Column(modifier = Modifier.fillMaxWidth()) {
                StudioSectionHeader(title = "Freshness & Privacy")
                Spacer(modifier = Modifier.height(6.dp))
                StudioHairlineDivider()

            var editingSensitivity by rememberSaveable { mutableStateOf(false) }
            StudioDestinationRow("Repetition sensitivity", subtitle = "${(fatigueSensitivity * 100).toInt()}% sensitivity", onClick = { editingSensitivity = true })
            if (editingSensitivity) {
                val adaptive = LocalAdaptiveTheme.current
                var draft by rememberSaveable { mutableStateOf(fatigueSensitivity) }
                StudioActionPage(
                    onDismissRequest = { editingSensitivity = false },
                    title = { Text("Repetition sensitivity") },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Text("Choose how strongly repeated plays affect a song’s freshness.", color = adaptive.secondaryText)
                            Text("${(draft * 100).toInt()}%", style = MaterialTheme.typography.displaySmall)
                            Slider(value = draft, onValueChange = { draft = it }, valueRange = 0.2f..1f)
                            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                Text("Less sensitive", color = adaptive.secondaryText)
                                Text("More sensitive", color = adaptive.secondaryText)
                            }
                            TextButton(onClick = { draft = 0.75f }) { Text("Use default") }
                        }
                    },
                    confirmButton = {
                        Button(onClick = {
                            com.tunemind.app.domain.voice.AgentSettingsStore.setRepetitionSensitivity(context, draft)
                            editingSensitivity = false
                        }, enabled = draft != fatigueSensitivity) { Text("Save") }
                    }
                )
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
            var shareUsage by remember(showPermissions) { mutableStateOf(com.tunemind.app.ProductAnalytics.enabled(context)) }
            SettingsSwitchRow(
                title = "Optional analytics",
                description = "Share usage, setup, music detection status, device details and subscription activity with PostHog (US). No songs, audio or chat text. Paused in Private Session.",
                checked = shareUsage,
                onCheckedChange = {
                    com.tunemind.app.ProductAnalytics.choose(context, it)
                    shareUsage = com.tunemind.app.ProductAnalytics.enabled(context)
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

            StudioSectionHeader(title = "Help & legal")
            StudioDestinationRow("TuneMind guide", onClick = onOpenAppGuide)
            StudioDestinationRow(
                title = "What's coming next",
                subtitle = "Spotify integration, Voice upgrades, Business tier & more",
                onClick = onOpenRoadmap
            )
            StudioDestinationRow("Help & feedback", onClick = onOpenSupport)
            StudioDestinationRow("Privacy policy", onClick = { onOpenLegal(0) })
            StudioDestinationRow("Terms of use", onClick = { onOpenLegal(1) })
            StudioDestinationRow("About TuneMind", onClick = { onOpenLegal(2) })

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

    if (showPulse) com.tunemind.app.widget.PulsePreview { showPulse = false }
    if (showListeningHealth) {
        com.tunemind.app.ui.health.ListeningHealthDialog(
            onDismiss = {
                showListeningHealth = false
                refreshAllSystemStates()
            }
        )
    }

    if (showResetSheet) {

        com.tunemind.app.ui.components.StudioFeaturePage(title = "Reset listening data", onBack = { showResetSheet = false }, scroll = true) {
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
                    text = "This clears the local listening event buffer and resets the Vault shown on this device.",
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
                    Text("Reset local listening data", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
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
    enabledLabel: String = "Allowed",
    disabledLabel: String = "Allow",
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
                    text = enabledLabel,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = safeGreen
                )
            }
        } else {
            Text(
                text = disabledLabel,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = colors.primaryAccent
            )
        }
    }
}
