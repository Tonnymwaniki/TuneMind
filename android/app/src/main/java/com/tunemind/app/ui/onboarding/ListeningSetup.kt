package com.tunemind.app.ui.onboarding

import android.Manifest
import android.content.Context
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalContext
import com.tunemind.app.ProductAnalytics
import com.tunemind.app.ProductAnalytics.Event
import com.tunemind.app.data.auth.TuneMindAuthSessionManager
import com.tunemind.app.service.ListeningPolicy
import com.tunemind.app.service.ListeningRecovery
import com.tunemind.app.service.TuneMindListenerService
import com.tunemind.app.ui.theme.LocalAdaptiveTheme
import com.tunemind.app.util.PermissionUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Android grants belong to this installation. Never restore completion from an account. */
internal object ListeningSetup {
    private fun prefs(context: Context) = context.getSharedPreferences("device_setup", Context.MODE_PRIVATE)
    fun confirmed(context: Context) = prefs(context).getBoolean("autostart_self_reported", false)
    fun confirm(context: Context, value: Boolean) =
        prefs(context).edit().putBoolean("autostart_self_reported", value).apply()
    fun completed(context: Context) = prefs(context).getBoolean("listening_reviewed_v1", false)
    var revision by mutableIntStateOf(0)
        private set
    fun finish(context: Context) {
        if (!PermissionUtils.hasNotificationListenerPermission(context)) {
            ProductAnalytics.track(context, Event.detection_setup_skipped)
        }
        prefs(context).edit().putBoolean("listening_reviewed_v1", true).apply()
        revision++
    }
}

internal data class SetupStatus(
    val detection: Boolean, val battery: Boolean, val audio: Boolean,
    val voice: Boolean, val alerts: Boolean, val overlay: Boolean
) {
    fun trackingWarning(needsAutostart: Boolean, confirmed: Boolean): String? = when {
        !detection -> "Automatic listening history is off. You can enable music detection in Settings."
        !battery -> "Battery restrictions may interrupt tracking when TuneMind is closed."
        needsAutostart && !confirmed -> "Your phone may block tracking after clearing TuneMind from memory."
        else -> null
    }

    companion object {
        fun read(ctx: Context) = SetupStatus(
            PermissionUtils.hasNotificationListenerPermission(ctx),
            PermissionUtils.isIgnoringBatteryOptimizations(ctx),
            PermissionUtils.hasAudioStoragePermission(ctx),
            PermissionUtils.hasMicrophonePermission(ctx),
            PermissionUtils.hasPostNotificationsPermission(ctx) &&
                androidx.core.app.NotificationManagerCompat.from(ctx).areNotificationsEnabled(),
            PermissionUtils.hasOverlayPermission(ctx)
        )
    }
}

@Composable
internal fun ListeningSetupScreen(onFinish: () -> Unit) {
    val context = LocalContext.current
    val theme = LocalAdaptiveTheme.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var status by remember { mutableStateOf(SetupStatus.read(context)) }
    var requested by rememberSaveable { mutableStateOf("") }
    var blocked by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    var openedAutostart by rememberSaveable { mutableStateOf(false) }
    var confirmed by remember { mutableStateOf(ListeningSetup.confirmed(context)) }
    var refresh by remember { mutableIntStateOf(0) }
    val xiaomi = PermissionUtils.hasXiaomiAutostart
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (requested.isNotBlank() && !granted &&
            PermissionUtils.isRuntimePermissionPermanentlyDeniedAfterResult(context, requested, false)) {
            blocked = ArrayList(blocked + requested)
        }
        requested = ""
        status = SetupStatus.read(context)
    }
    fun request(permission: String) {
        if (permission in blocked) {
            PermissionUtils.openAppDetailsSettings(context)
        } else {
            requested = permission
            runCatching { launcher.launch(permission) }.onFailure {
                requested = ""
                PermissionUtils.openAppDetailsSettings(context)
            }
        }
    }

    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                status = SetupStatus.read(context)
                refresh++
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(refresh, status.detection) {
        if (status.detection) withContext(Dispatchers.IO) {
            val app = context.applicationContext
            ListeningRecovery.schedule(app)
            if (!TuneMindListenerService.checkAndRecover(app)) ListeningRecovery.request(app)
        }
    }

    val health = status.health(xiaomi, confirmed)
    val session by TuneMindAuthSessionManager.getInstance(context).sessionFlow.collectAsState()
    var analytics by remember(session.userId, refresh) { mutableStateOf(ProductAnalytics.enabled(context)) }
    LaunchedEffect(session.userId, analytics, status.detection) {
        if (analytics) {
            ProductAnalytics.track(context, Event.permissions_explained)
            if (status.detection) ProductAnalytics.track(context, Event.permissions_granted)
        }
    }
    Column(Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 24.dp)) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical = 24.dp)) {
            Text("Listening setup", color = theme.primaryText, fontSize = 30.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            Text("Choose what to allow. You can change your mind in Settings.",
                color = theme.secondaryText, fontSize = 15.sp, lineHeight = 21.sp)
            Spacer(Modifier.height(24.dp))
            Text("Listening health  ·  ${health.done} of ${health.total}", color = theme.primaryAccent, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(10.dp))
            HealthMeter(health)
            AccessRow("Music detection", "Allow notification access to identify songs from music players, even when TuneMind is closed. Titles, artists and play times are saved on this phone and synced to your account.",
                status.detection) {
                ProductAnalytics.track(context, Event.detection_settings_opened)
                PermissionUtils.openNotificationListenerSettings(context)
            }
            if (ProductAnalytics.configured && session.isSupabaseAuthenticated && session.isLoggedIn) {
                Row(Modifier.fillMaxWidth().toggleable(analytics, role = Role.Checkbox) {
                    ProductAnalytics.choose(context, it)
                    analytics = ProductAnalytics.enabled(context)
                }.padding(vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = analytics, onCheckedChange = null)
                    Column(Modifier.padding(start = 14.dp)) {
                        Text("Optional analytics", color = theme.primaryText, fontWeight = FontWeight.SemiBold)
                        Text(analyticsDisclosure, color = theme.secondaryText, fontSize = 13.sp, lineHeight = 18.sp)
                    }
                }
            }
            AccessRow("Background battery use", "Find TuneMind in battery settings and allow unrestricted use to reduce gaps when the screen is off.",
                status.battery, "Review") { PermissionUtils.openBatteryOptimizationSettings(context) }
            if (xiaomi) {
                AccessRow("Background autostart", "Turn on TuneMind in the list so your phone can restart tracking after clearing apps. Only you can verify this switch.",
                    false, if (confirmed) "Review" else "Open") {
                    openedAutostart = PermissionUtils.openBackgroundLaunch(context)
                }
                if (openedAutostart || confirmed) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = confirmed, onCheckedChange = {
                            confirmed = it
                            ListeningSetup.confirm(context, it)
                        })
                        Text("I enabled autostart for TuneMind", color = theme.primaryText, fontSize = 14.sp)
                    }
                }
            } else {
                ListeningPolicy.guidance(Build.MANUFACTURER)?.let { hint ->
                    AccessRow("Background activity", hint, false, "Review") {
                        PermissionUtils.openAppDetailsSettings(context)
                    }
                }
            }
            Spacer(Modifier.height(22.dp))
            Text("Optional features  ·  ${4 - status.optionalMissing} of 4", color = theme.primaryAccent, fontWeight = FontWeight.SemiBold)
            Text("These do not affect music detection.", color = theme.secondaryText, fontSize = 13.sp)
            val audio = PermissionUtils.audioStoragePermissionName()
            AccessRow("Phone Audio", "Find and play music files stored on this phone.", status.audio,
                if (audio in blocked) "Settings" else "Allow") { request(audio) }
            AccessRow("Microphone", "Use your voice when you start a Voice session. Music detection works without the microphone.",
                status.voice, if (Manifest.permission.RECORD_AUDIO in blocked) "Settings" else "Allow") {
                request(Manifest.permission.RECORD_AUDIO)
            }
            AccessRow("Notifications", "Get reminders and listening recaps from TuneMind.", status.alerts,
                if (Manifest.permission.POST_NOTIFICATIONS in blocked || Build.VERSION.SDK_INT < 33) "Settings" else "Allow") {
                if (Build.VERSION.SDK_INT >= 33 && !PermissionUtils.hasPostNotificationsPermission(context) &&
                    Manifest.permission.POST_NOTIFICATIONS !in blocked) request(Manifest.permission.POST_NOTIFICATIONS)
                else PermissionUtils.openAppNotificationSettings(context)
            }
            AccessRow("Return from Spotify", "Display over other apps lets TuneMind return to the foreground after starting playback in Spotify.",
                status.overlay, "Review") { PermissionUtils.openOverlayPermissionSettings(context) }
        }
        Button(onClick = onFinish, modifier = Modifier.fillMaxWidth().padding(vertical = 12.dp).heightIn(min = 52.dp),
            colors = ButtonDefaults.buttonColors(containerColor = theme.primaryText, contentColor = theme.cardSurface)) {
            Text(if (health.complete) "Done" else "Keep current settings")
        }
    }
}

@Composable
private fun AccessRow(title: String, detail: String, granted: Boolean, action: String = "Allow", open: () -> Unit) {
    val theme = LocalAdaptiveTheme.current
    Row(Modifier.fillMaxWidth().clickable(enabled = !granted, role = Role.Button, onClick = open)
        .padding(vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 16.dp)) {
            Text(title, color = theme.primaryText, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(4.dp))
            Text(detail, color = theme.secondaryText, fontSize = 13.sp, lineHeight = 19.sp)
        }
        Text(if (granted) "Allowed" else action, color = if (granted) theme.success else theme.primaryAccent,
            fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
    }
    HorizontalDivider(color = theme.secondaryText.copy(alpha = .16f))
}
