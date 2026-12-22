package com.tunemind.app.ui.screens

import android.content.Intent
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.tunemind.app.BuildConfig
import com.tunemind.app.data.auth.TuneMindAuthSessionManager
import com.tunemind.app.domain.network.BackendEndpointManager
import com.tunemind.app.ui.components.StudioAmbientBackground
import com.tunemind.app.ui.components.StudioDestinationRow
import com.tunemind.app.ui.components.StudioFeatureHeader
import com.tunemind.app.ui.review.openPlayStoreListing
import com.tunemind.app.ui.theme.LocalAdaptiveTheme
import com.tunemind.app.util.PermissionUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

private val feedbackCategories = listOf("Bug Report", "Player Detection", "Voice & Agent", "Feature Idea", "Account & Privacy", "Other")
private val feedbackClient = OkHttpClient.Builder().callTimeout(18, TimeUnit.SECONDS).build()

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SupportFeedbackScreen(
    onBack: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenLegal: () -> Unit
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val theme = LocalAdaptiveTheme.current
    val scope = rememberCoroutineScope()
    val auth = remember(context) { TuneMindAuthSessionManager.getInstance(context) }
    val session by auth.sessionFlow.collectAsState()
    var category by rememberSaveable(session.userId) { mutableStateOf(feedbackCategories.first()) }
    var message by rememberSaveable(session.userId) { mutableStateOf("") }
    var includeDiagnostics by rememberSaveable(session.userId) { mutableStateOf(false) }
    var showHelp by rememberSaveable { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    var result by rememberSaveable(session.userId) { mutableStateOf<String?>(null) }
    var failed by rememberSaveable(session.userId) { mutableStateOf(false) }

    fun send() {
        val clean = message.trim()
        if (sending || clean.length !in 3..4000) return
        val owner = session.userId
        val payload = JSONObject().put("category", category).put("message", clean)
        if (includeDiagnostics) {
            payload.put("diagnostics", JSONObject()
                .put("app_version", BuildConfig.VERSION_NAME)
                .put("version_code", BuildConfig.VERSION_CODE)
                .put("device", "${Build.MANUFACTURER} ${Build.MODEL}")
                .put("android_release", Build.VERSION.RELEASE)
                .put("has_notification_access", PermissionUtils.hasNotificationListenerPermission(context))
                .put("has_mic_permission", PermissionUtils.hasMicrophonePermission(context))
                .put("battery_unrestricted", PermissionUtils.isIgnoringBatteryOptimizations(context)))
        }
        sending = true
        result = null
        focusManager.clearFocus()
        scope.launch {
            val persisted = try {
                withContext(Dispatchers.IO) {
                    val token = auth.ensureFreshAccessToken()
                    if (auth.sessionFlow.value.userId != owner) return@withContext false
                    val base = BackendEndpointManager.getActiveHttpBaseUrl(context).trimEnd('/')
                    val req = Request.Builder().url("$base/api/v1/support/feedback")
                        .post(payload.toString().toRequestBody("application/json".toMediaType()))
                        .apply { if (token.isNotBlank()) header("Authorization", "Bearer $token") }
                        .build()
                    feedbackClient.newCall(req).execute().use {
                        it.isSuccessful && JSONObject(it.body?.string().orEmpty()).optBoolean("persisted")
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                false
            } finally {
                sending = false
            }
            if (auth.sessionFlow.value.userId != owner) return@launch
            failed = !persisted
            if (persisted) message = ""
            result = if (persisted) "Feedback sent." else "Delivery could not be confirmed. You can retry or share a copy."
        }
    }

    androidx.activity.compose.BackHandler(enabled = showHelp) { showHelp = false }
    StudioAmbientBackground {
        Column(
            modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing).imePadding(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            StudioFeatureHeader(
                title = if (showHelp) "Troubleshooting" else "Help & feedback",
                onBack = { if (showHelp) showHelp = false else onBack() },
                actions = { if (!showHelp) TextButton(onClick = { showHelp = true }) { Text("Help") } },
                modifier = Modifier.widthIn(max = 680.dp).fillMaxWidth()
            )
            Column(
                Modifier.widthIn(max = 680.dp).fillMaxWidth().weight(1f)
                    .verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                if (showHelp) {
                    SupportTopic("Missing plays", "Open Settings → Music Detection and verify notification access. Use Listening health to test a supported player.")
                    SupportTopic("Tracking stops with the screen off", "Check Background Battery in Settings if Android is pausing TuneMind.")
                    SupportTopic("A song opens in another app", "Tap Play in the music app after TuneMind opens the track or its search results. For downloads, enable Local Audio Library in Settings.")
                    StudioDestinationRow("Open Settings", onClick = onOpenSettings)
                    StudioDestinationRow("Privacy policy", onClick = onOpenLegal)
                } else {
                    StudioDestinationRow(
                        title = "Rate TuneMind",
                        subtitle = "Open Google Play",
                        onClick = {
                            if (!openPlayStoreListing(context)) {
                                Toast.makeText(context, "Couldn't open Google Play.", Toast.LENGTH_SHORT).show()
                            }
                        }
                    )
                    Text("Send feedback", style = MaterialTheme.typography.headlineMedium, color = theme.primaryText)
                    Text("Tell us what you were doing and what you expected to happen.", color = theme.secondaryText)
                    Text("Category", style = MaterialTheme.typography.titleSmall, color = theme.primaryText)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        feedbackCategories.forEach { choice ->
                            FilterChip(selected = category == choice, onClick = { category = choice },
                                label = { Text(choice) }, enabled = !sending)
                        }
                    }
                    OutlinedTextField(
                        value = message, onValueChange = { message = it; result = null; failed = false },
                        modifier = Modifier.fillMaxWidth(), enabled = !sending,
                        label = { Text("Your feedback") }, minLines = 8, maxLines = 14,
                        supportingText = { Text("${message.length} / 4000") }, isError = message.length > 4000
                    )
                    HorizontalDivider(color = theme.border)
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 52.dp)
                            .toggleable(includeDiagnostics, enabled = !sending, role = Role.Switch) { includeDiagnostics = it },
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Include device diagnostics", color = theme.primaryText)
                            Text("App version, phone model and permission status.", color = theme.secondaryText, style = MaterialTheme.typography.bodySmall)
                        }
                        Switch(checked = includeDiagnostics, onCheckedChange = null, enabled = !sending)
                    }
                }
            }
            if (!showHelp) {
                HorizontalDivider(color = theme.border)
                Column(Modifier.widthIn(max = 680.dp).fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
                    result?.let {
                        Text(it, modifier = Modifier.padding(bottom = 8.dp).semantics { liveRegion = LiveRegionMode.Polite },
                            color = if (failed) theme.error else theme.primaryText)
                    }
                    Button(onClick = ::send, enabled = !sending && message.trim().length in 3..4000,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)) {
                        Text(if (sending) "Sending…" else if (failed) "Retry" else "Send feedback")
                    }
                    if (failed && message.isNotBlank()) {
                        TextButton(modifier = Modifier.align(Alignment.CenterHorizontally), onClick = {
                            val share = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_SUBJECT, "TuneMind feedback")
                                putExtra(Intent.EXTRA_TEXT, message.trim())
                            }
                            runCatching { context.startActivity(Intent.createChooser(share, "Share feedback")) }
                        }) { Text("Share a copy") }
                    }
                }
            }
        }
    }
}

@Composable
private fun SupportTopic(title: String, description: String) {
    val theme = LocalAdaptiveTheme.current
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, color = theme.primaryText)
        Text(description, color = theme.secondaryText, style = MaterialTheme.typography.bodyMedium)
    }
}
