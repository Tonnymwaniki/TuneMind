package com.tunemind.app.ui.feedback

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.tunemind.app.BuildConfig
import com.tunemind.app.ProductAnalytics
import com.tunemind.app.ProductAnalytics.Event
import com.tunemind.app.data.auth.TuneMindAccountStorage
import com.tunemind.app.data.auth.TuneMindAuthSessionManager
import com.tunemind.app.domain.network.BackendEndpointManager
import com.tunemind.app.ui.components.*
import com.tunemind.app.ui.theme.LocalAdaptiveTheme
import kotlinx.coroutines.*
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.UUID
import java.util.concurrent.TimeUnit

private val surveyClient by lazy {
    OkHttpClient.Builder().callTimeout(18, TimeUnit.SECONDS).followRedirects(false).build()
}

@Composable
internal fun ListenerInvitation(owner: String, plays: Int, home: Boolean) {
    if (owner.isBlank()) return
    val context = LocalContext.current
    val theme = LocalAdaptiveTheme.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val prefs = remember(owner) { TuneMindAccountStorage.getUserPrefs(context, "tunemind_system_prefs") }
    val initial by produceState<Pair<Long, Invitation>?>(null, prefs) {
        value = withContext(Dispatchers.IO) {
            val installed = runCatching {
                context.packageManager.getPackageInfo(context.packageName, 0).firstInstallTime
            }.getOrDefault(System.currentTimeMillis())
            installed to Invitation(prefs.getLong("listener_next", 0), prefs.getBoolean("listener_sent", false))
        }
    }
    val (installed, restored) = initial ?: return
    var invitation by remember(owner) { mutableStateOf(restored) }
    var visible by remember(owner) { mutableStateOf(false) }
    var seen by rememberSaveable(owner) { mutableStateOf(false) }
    var open by rememberSaveable(owner) { mutableStateOf(false) }
    var resumed by remember { mutableStateOf(false) }
    var inView by remember { mutableStateOf(false) }
    fun save(state: Invitation) {
        prefs.edit().putLong("listener_next", state.nextAt).putBoolean("listener_sent", state.submitted).apply()
        invitation = state
    }
    fun track(event: Event) = ProductAnalytics.track(context, event)
    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            resumed = lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
            if (event == Lifecycle.Event.ON_STOP) {
                visible = false
                seen = false
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }
    val safe = home && resumed && !hasStudioWindow()
    LaunchedEffect(safe, plays > 0, invitation, open) {
        if (!safe && seen) visible = false
        if (!safe || open || seen || invitation.submitted) return@LaunchedEffect
        delay(maxOf(1800L, installed + 180_000 - System.currentTimeMillis()))
        visible = invitation.eligible(System.currentTimeMillis(), installed, plays, safe)
    }
    fun impression() {
        if (seen) return
        seen = true
        save(invitation.seen(System.currentTimeMillis()))
        track(Event.feedback_invitation_shown)
    }
    if (visible && safe && !open && !invitation.submitted) {
        DisposableEffect(Unit) { onDispose { inView = false } }
        LaunchedEffect(inView) { if (inView) { delay(400); impression() } }
        SoftGlassCard(Modifier.fillMaxWidth().onGloballyPositioned {
            inView = it.boundsInWindow().height >= it.size.height * .5f && it.size.height > 0
        }, accentTint = theme.secondaryAccent, contentPadding = PaddingValues(14.dp)) {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Help shape TuneMind", Modifier.weight(1f), color = theme.primaryText,
                        style = MaterialTheme.typography.titleMedium)
                    IconButton(onClick = {
                        impression()
                        save(invitation.dismissed(System.currentTimeMillis()))
                        visible = false
                        track(Event.feedback_invitation_dismissed)
                    }) { Icon(Icons.Rounded.Close, "Dismiss feedback invitation", tint = theme.secondaryText) }
                }
                Text(if (plays == 0) "Did TuneMind pick up your music? Tell us what happened."
                    else "You’re among our earliest listeners. What should we improve?",
                    style = MaterialTheme.typography.bodyMedium, color = theme.secondaryText)
                TextButton(onClick = {
                    impression()
                    visible = false
                    open = true
                    track(Event.feedback_opened)
                }) { Text("Share feedback", color = theme.primaryAccent) }
            }
        }
    }
    if (open) Survey(owner, invitation.submitted, onClose = { open = false }) {
        save(invitation.copy(submitted = true))
    }
}

@Composable
private fun Choices(question: String, options: Map<String,String>, selected: String,
    enabled: Boolean, select: (String) -> Unit) {
    val theme = LocalAdaptiveTheme.current
    Column(Modifier.fillMaxWidth().selectableGroup()) {
        Text(question, Modifier.semantics { heading() }, color = theme.primaryText,
            style = MaterialTheme.typography.titleMedium)
        options.forEach { (code, label) ->
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .selectable(selected == code, enabled, Role.RadioButton) { select(code) },
                verticalAlignment = Alignment.CenterVertically) {
                RadioButton(selected == code, onClick = null, enabled = enabled,
                    colors = RadioButtonDefaults.colors(selectedColor = theme.primaryAccent))
                Spacer(Modifier.width(12.dp))
                Text(label, color = theme.primaryText)
            }
        }
    }
}

@Composable
private fun Survey(owner: String, submitted: Boolean, onClose: () -> Unit, onStored: () -> Unit) {
    val context = LocalContext.current
    val auth = remember { TuneMindAuthSessionManager.getInstance(context) }
    val theme = LocalAdaptiveTheme.current
    val scope = rememberCoroutineScope()
    var experience by rememberSaveable { mutableStateOf("") }
    var category by rememberSaveable { mutableStateOf("") }
    var message by rememberSaveable { mutableStateOf("") }
    var contact by rememberSaveable { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<Receipt?>(null) }
    val id = rememberSaveable(experience, category, message, contact) { UUID.randomUUID().toString() }
    val draft = Reply(id, experience, category, message, contact)
    StudioFeaturePage("Share feedback", onBack = { if (!sending) onClose() }) {
        val focus = LocalFocusManager.current
        if (submitted) {
            Text("Thanks for helping shape TuneMind.", Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                color = theme.primaryText, style = MaterialTheme.typography.headlineSmall)
            Text("Your feedback goes directly to the team building it.", color = theme.secondaryText)
            Button(onClick = onClose, modifier = Modifier.fillMaxWidth()) { Text("Done") }
            return@StudioFeaturePage
        }
        Choices("How has TuneMind been for you?", experiences, experience, !sending) { experience = it }
        HorizontalDivider(color = theme.border)
        Choices("What would you like to tell us?", topics, category, !sending) { category = it }
        OutlinedTextField(value = message, onValueChange = { if (it.length <= MESSAGE_LIMIT) message = it },
            enabled = !sending, modifier = Modifier.fillMaxWidth(), minLines = 3, maxLines = 7,
            label = { Text("Tell us more (optional)") }, supportingText = { Text("${message.length} / $MESSAGE_LIMIT") })
        Text("Your report includes your account ID and app version. Please leave out private details.",
            color = theme.secondaryText, style = MaterialTheme.typography.bodySmall)
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(contact, !sending, Role.Checkbox) { contact = it },
            verticalAlignment = Alignment.CenterVertically) {
            Checkbox(contact, null, enabled = !sending)
            Spacer(Modifier.width(12.dp))
            Text("May we follow up about this using your verified account email?", color = theme.primaryText)
        }
        error?.let {
            Text(it.explanation, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = theme.error)
        }
        Button(enabled = !sending && draft.valid(), modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
            colors = ButtonDefaults.buttonColors(containerColor = theme.primaryAccent, contentColor = theme.primaryBackground),
            onClick = {
                if (sending) return@Button
                sending = true
                error = null
                focus.clearFocus()
                scope.launch {
                    val receipt = withContext(Dispatchers.IO) {
                        deliver(draft, BuildConfig.VERSION_NAME, token = { force ->
                            if (auth.sessionFlow.value.userId != owner) ""
                            else auth.ensureFreshAccessToken(forceRefresh = force).takeIf {
                                auth.sessionFlow.value.userId == owner
                            }.orEmpty()
                        }) { token, body ->
                            val base = BackendEndpointManager.getActiveHttpBaseUrl(context).trimEnd('/')
                            val request = Request.Builder().url("$base/api/v1/support/experience")
                                .header("Authorization", "Bearer $token")
                                .post(body.toRequestBody("application/json".toMediaType())).build()
                            surveyClient.newCall(request).execute().use { it.code to it.body?.string().orEmpty() }
                        }
                    }
                    sending = false
                    if (auth.sessionFlow.value.userId != owner) return@launch
                    if (receipt == Receipt.STORED) {
                        onStored()
                        ProductAnalytics.track(context, Event.feedback_submitted)
                    } else {
                        error = receipt
                        ProductAnalytics.track(context, Event.feedback_submission_failed)
                    }
                }
            }) {
            if (sending) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
            }
            Text(if (sending) "Sending…" else if (error != null) "Retry" else "Send feedback")
        }
    }
}
