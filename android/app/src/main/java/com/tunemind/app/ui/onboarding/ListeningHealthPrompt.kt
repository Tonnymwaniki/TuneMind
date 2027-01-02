package com.tunemind.app.ui.onboarding

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import com.tunemind.app.ProductAnalytics
import com.tunemind.app.data.auth.TuneMindAuthSessionManager
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.tunemind.app.ui.components.StudioFeatureWindow
import com.tunemind.app.ui.theme.LocalAdaptiveTheme
import com.tunemind.app.util.PermissionUtils

internal data class HealthProgress(val done: Int, val total: Int) {
    val complete get() = done == total
    val fraction get() = done.toFloat() / total
}

internal fun SetupStatus.health(xiaomi: Boolean, confirmed: Boolean) = HealthProgress(
    listOf(detection, battery, xiaomi && confirmed).count { it }, if (xiaomi) 3 else 2
)

internal val SetupStatus.optionalMissing get() = listOf(audio, voice, alerts, overlay).count { !it }

@Composable
internal fun HealthMeter(health: HealthProgress) {
    val t = LocalAdaptiveTheme.current
    val fraction by animateFloatAsState(health.fraction, label = "listening setup")
    Box(Modifier.fillMaxWidth().height(5.dp).clip(CircleShape)
        .semantics { progressBarRangeInfo = ProgressBarRangeInfo(health.fraction, 0f..1f) }
        .background(t.secondaryText.copy(alpha = .16f))) {
        Box(Modifier.fillMaxWidth(fraction).fillMaxHeight().clip(CircleShape)
            .background(if (health.complete) t.success else t.primaryAccent))
    }
}

// In-app reminders only. No polling in the background or automatic Android permission requests.
@Composable
internal fun ListeningHealthPrompt(showOptional: Boolean = false) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val t = LocalAdaptiveTheme.current
    var open by rememberSaveable { mutableStateOf(false) }
    var status by remember { mutableStateOf(SetupStatus.read(context)) }
    var confirmed by remember { mutableStateOf(ListeningSetup.confirmed(context)) }
    var reviewed by remember { mutableStateOf(ListeningSetup.completed(context)) }
    fun refresh() {
        status = SetupStatus.read(context)
        confirmed = ListeningSetup.confirmed(context)
        reviewed = ListeningSetup.completed(context)
    }
    LaunchedEffect(ListeningSetup.revision) { refresh() }
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) refresh()
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    if (open) {
        val close = {
            ListeningSetup.finish(context)
            open = false
        }
        StudioFeatureWindow(onBack = close) { ListeningSetupScreen(onFinish = close) }
    }
    if (!showOptional && !open) OptionalAnalyticsChoice()
    val health = status.health(PermissionUtils.hasXiaomiAutostart, confirmed)
    if (health.complete && status.optionalMissing == 0) return
    if (health.complete && reviewed) {
        if (showOptional) {
            Text("Listening ready   ·   ${4 - status.optionalMissing}/4 optional features enabled   ›",
                Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = "Review optional features") {
                    open = true
                }.padding(vertical = 14.dp), color = t.secondaryText, fontSize = 14.sp)
        }
        return
    }
    Column(Modifier.fillMaxWidth().clickable(role = Role.Button, onClickLabel = "Review permissions") {
        open = true
    }.padding(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(if (!status.detection) "Start your listening history" else "Listening setup",
                Modifier.weight(1f), fontSize = 17.sp, color = t.primaryText, fontWeight = FontWeight.Bold)
            Text("${health.done} / ${health.total}", color = t.primaryAccent, fontWeight = FontWeight.Bold)
        }
        HealthMeter(health)
        Text(when {
            !status.detection -> "Allow music detection so plays from supported apps appear here."
            !status.battery -> "Review battery limits to reduce missed plays when the screen is off."
            !health.complete -> "Check autostart so tracking can restart when you close TuneMind."
            else -> "Your listening setup is ready. Choose which optional features to enable."
        }, color = t.secondaryText, fontSize = 14.sp, lineHeight = 19.sp)
        Text("Review permissions  ›", fontSize = 14.sp, color = t.primaryAccent, fontWeight = FontWeight.SemiBold)
    }
}

internal const val analyticsDisclosure =
    "Share usage, setup, music detection status, device and subscription activity with PostHog (US). " +
    "No song details, audio or chat text. Paused in Private Session. Change anytime in Settings."

/** Independent of the session-only choice in the welcome flow and the listening health score. */
@Composable
private fun OptionalAnalyticsChoice() {
    val context = LocalContext.current
    val theme = LocalAdaptiveTheme.current
    val session by TuneMindAuthSessionManager.getInstance(context).sessionFlow.collectAsState()
    var undecided by remember(session.userId, session.isSupabaseAuthenticated, session.isLoggedIn) {
        mutableStateOf(ProductAnalytics.needsChoice(context))
    }
    if (!undecided || !ProductAnalytics.needsChoice(context)) return
    fun decide(value: Boolean) {
        ProductAnalytics.choose(context, value)
        undecided = false
    }
    Column(Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
        Text("Help improve TuneMind · Optional", color = theme.primaryText, fontWeight = FontWeight.SemiBold)
        Text(analyticsDisclosure, color = theme.secondaryText, fontSize = 13.sp, lineHeight = 18.sp)
        Row {
            TextButton(onClick = { decide(false) }) { Text("No thanks", color = theme.primaryAccent) }
            TextButton(onClick = { decide(true) }) { Text("Share analytics", color = theme.primaryAccent) }
        }
    }
}
