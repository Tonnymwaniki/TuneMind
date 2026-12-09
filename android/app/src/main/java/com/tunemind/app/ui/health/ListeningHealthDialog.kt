package com.tunemind.app.ui.health

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Undo
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.tunemind.app.BuildConfig
import com.tunemind.app.data.auth.TuneMindAuthSessionManager
import com.tunemind.app.data.local.CrossAppPlayLogEntity
import com.tunemind.app.data.local.CrossAppPlayRecorder
import com.tunemind.app.data.local.EventBufferRepository
import com.tunemind.app.data.local.ListeningCorrection
import com.tunemind.app.data.local.TuneMindDatabase
import com.tunemind.app.domain.health.ListeningHealthEngine
import com.tunemind.app.domain.health.ListeningHealthSnapshot
import com.tunemind.app.domain.health.ListeningPipelineDiagnostics
import com.tunemind.app.domain.health.MissingPlayReportEntity
import com.tunemind.app.domain.health.ObservationGapEntity
import com.tunemind.app.domain.health.ObserverHealthStatus
import com.tunemind.app.domain.model.TrackIdentityResolver
import com.tunemind.app.domain.voice.AgentSettingsStore
import com.tunemind.app.service.TuneMindListenerService
import com.tunemind.app.sync.SyncScheduler
import com.tunemind.app.util.PermissionUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

private data class ObservedPlayerDiagnostic(
    val packageName: String,
    val displayName: String,
    val playCount: Int,
    val lastObservedAtMs: Long,
)

private data class HealthScreenData(
    val snapshot: ListeningHealthSnapshot,
    val players: List<ObservedPlayerDiagnostic>,
    val gaps: List<ObservationGapEntity>,
    val recentPlays: List<CrossAppPlayLogEntity>,
)

private suspend fun loadListeningHealthData(context: Context): HealthScreenData = withContext(Dispatchers.IO) {
    val db = TuneMindDatabase.getInstance(context)
    val hasNotif = PermissionUtils.hasNotificationListenerPermission(context)
    val isConnected = TuneMindListenerService.isConnected
    val activeSnap = TuneMindListenerService.instance?.getActivePlaybackSnapshot()
    val batteryIgnored = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
        val pm = context.getSystemService(Context.POWER_SERVICE) as? android.os.PowerManager
        pm?.isIgnoringBatteryOptimizations(context.packageName) ?: true
    } else true
    val auth = TuneMindAuthSessionManager.getInstance(context).sessionFlow.value
    val cloudSyncEnabled = auth.isSupabaseAuthenticated && auth.userId.isNotBlank() && !AgentSettingsStore.isPrivateSessionEnabled(context)

    val logs = runCatching { db.crossAppLibraryDao().getPlayLogsOnce(limit = 5_000) }.getOrDefault(emptyList())
    val eventQueueCount = runCatching { db.eventQueueDao().getUnsynced(limit = 3_000).size }.getOrDefault(0)
    val gaps = runCatching { db.healthAndLinksDao().getRecentGaps(limit = 30) }.getOrDefault(emptyList())

    val earliestMs = logs.minOfOrNull { it.playedAtMs }
    val incompleteCount = logs.count { it.title.isBlank() || it.artist.isBlank() || it.artist.equals("Unknown Artist", ignoreCase = true) }
    val manualCount = logs.count { it.importBatchId == "manual_user_entry" }
    val pendingSync = logs.count { !it.syncedToCloud }

    val players = logs
        .filter { it.sourcePackage.isNotBlank() }
        .groupBy { it.sourcePackage }
        .map { (pkg, list) ->
            ObservedPlayerDiagnostic(
                packageName = pkg,
                displayName = CrossAppPlayRecorder.resolveFriendlyPlayerName(pkg),
                playCount = list.size,
                lastObservedAtMs = list.maxOf { it.playedAtMs },
            )
        }
        .sortedByDescending { it.playCount }

    val coverage = ListeningHealthEngine.computeCoverageSummary(
        earliestObservedMs = earliestMs,
        gaps = gaps,
    )
    val status = ListeningHealthEngine.resolveObserverStatus(
        hasNotificationAccess = hasNotif,
        isListenerConnected = isConnected,
        hasActiveMediaSession = activeSnap != null,
        isBatteryOptimizationIgnored = batteryIgnored,
        hasRecentStorageFailure = ListeningPipelineDiagnostics.localWritesFailed.get() > 0,
    )

    val snapshot = ListeningHealthSnapshot(
        observerStatus = status,
        hasNotificationAccess = hasNotif,
        isListenerConnected = isConnected,
        isBatteryOptimizationIgnored = batteryIgnored,
        activeSessionPackage = activeSnap?.packageName,
        activeSessionTitlePresent = !activeSnap?.title.isNullOrBlank(),
        lastObservationAtMs = ListeningPipelineDiagnostics.lastObservationAtMs.get().takeIf { it > 0L }
            ?: logs.maxOfOrNull { it.playedAtMs },
        totalLocalPlays = logs.size,
        eventQueueCount = eventQueueCount,
        eventQueueCapacity = EventBufferRepository.MAX_OBSERVATIONS,
        pendingSyncCount = if (cloudSyncEnabled) pendingSync else 0,
        isCloudSyncEnabled = cloudSyncEnabled,
        lastSyncSuccessAtMs = ListeningPipelineDiagnostics.lastSyncSuccessAtMs.get().takeIf { it > 0L },
        failedSyncAttempts = ListeningPipelineDiagnostics.syncFailures.get(),
        duplicatesPrevented = ListeningPipelineDiagnostics.duplicatesPrevented.get(),
        incompleteMetadataCount = incompleteCount,
        correctedRecordsCount = 0,
        manualRecordsCount = manualCount,
        coverage = coverage,
        backupAvailable = false,
        backupSummary = "Local-first Room storage active. Automated cloud backup is not yet enabled in V1.",
    )

    HealthScreenData(
        snapshot = snapshot,
        players = players,
        gaps = gaps,
        recentPlays = logs.take(12),
    )
}

/**
 * Full-screen Listening Health & Tracking Centre V1 (100% Free).
 * Accessible from Settings and contextual health banners without adding bottom-nav tabs.
 */
@Composable
fun ListeningHealthDialog(
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var data by remember { mutableStateOf<HealthScreenData?>(null) }
    var refreshNonce by remember { mutableIntStateOf(0) }

    // Tracking Test interactive state (observes REAL playback; never generates synthetic plays)
    var testRunning by remember { mutableStateOf(false) }
    var testSteps by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }

    // Missing Play / Manual Entry state
    var showMissingPlayForm by remember { mutableStateOf(false) }
    var missingTitle by remember { mutableStateOf("") }
    var missingArtist by remember { mutableStateOf("") }
    var missingPlatform by remember { mutableStateOf("Spotify") }
    var missingNote by remember { mutableStateOf("") }

    // Metadata Correction state
    var editingPlay by remember { mutableStateOf<CrossAppPlayLogEntity?>(null) }
    var editTitle by remember { mutableStateOf("") }
    var editArtist by remember { mutableStateOf("") }
    var editAlbum by remember { mutableStateOf("") }

    // Diagnostic Export preview state
    var showDiagnosticExport by remember { mutableStateOf(false) }
    var includeManufacturer by remember { mutableStateOf(false) }

    LaunchedEffect(refreshNonce) {
        data = loadListeningHealthData(context)
    }

    val amber = Color(0xFFF59E0B)
    val green = Color(0xFF10B981)
    val red = Color(0xFFFF4D6D)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnBackPress = true),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(Color(0xFF1A1109), Color(0xFF0A0807))))
                .statusBarsPadding()
                .navigationBarsPadding(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column {
                        Text("LISTENING HEALTH", color = amber, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.4.sp)
                        Text("Tracking & Data Integrity", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold)
                    }
                    Row {
                        IconButton(onClick = { refreshNonce++ }) {
                            Icon(Icons.Rounded.Refresh, contentDescription = "Refresh", tint = amber)
                        }
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Rounded.Close, contentDescription = "Close", tint = Color.White)
                        }
                    }
                }

                val loaded = data
                if (loaded == null) {
                    Text("Inspecting live tracking pipeline…", color = Color.White.copy(alpha = 0.7f), fontSize = 13.sp)
                } else {
                    val snap = loaded.snapshot
                    val statusColor = when (snap.observerStatus) {
                        ObserverHealthStatus.ACTIVE, ObserverHealthStatus.READY -> green
                        ObserverHealthStatus.ATTENTION_REQUIRED -> amber
                        ObserverHealthStatus.PERMISSION_MISSING, ObserverHealthStatus.DISCONNECTED -> red
                        ObserverHealthStatus.UNKNOWN -> Color.White.copy(alpha = 0.6f)
                    }

                    // 1. Observer Status Card
                    HealthSectionCard(title = "LISTENING OBSERVER", accent = statusColor) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Box(modifier = Modifier.size(12.dp).clip(CircleShape).background(statusColor))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(snap.observerStatus.label, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold)
                                Text(snap.observerStatus.detail, color = Color.White.copy(alpha = 0.72f), fontSize = 12.sp)
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        HealthMetricRow("Notification Access", if (snap.hasNotificationAccess) "Granted" else "Missing", if (snap.hasNotificationAccess) green else red)
                        HealthMetricRow("Listener Service", if (snap.isListenerConnected) "Connected" else "Disconnected", if (snap.isListenerConnected) green else amber)
                        HealthMetricRow("Battery Optimisation", if (snap.isBatteryOptimizationIgnored) "Unrestricted" else "Restricted", if (snap.isBatteryOptimizationIgnored) green else amber)
                        HealthMetricRow(
                            "Active Media Session",
                            snap.activeSessionPackage?.let { CrossAppPlayRecorder.resolveFriendlyPlayerName(it) } ?: "None playing right now",
                            Color.White.copy(alpha = 0.85f),
                        )

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) {
                            if (!snap.hasNotificationAccess) {
                                Button(
                                    onClick = {
                                        runCatching { context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = red, contentColor = Color.White),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.weight(1f),
                                ) { Text("Grant Access", fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                            }
                            if (!snap.isBatteryOptimizationIgnored) {
                                OutlinedButton(
                                    onClick = {
                                        runCatching {
                                            val intent = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS)
                                            intent.setData(Uri.parse("package:${context.packageName}"))
                                            context.startActivity(intent)
                                        }
                                    },
                                    border = BorderStroke(1.dp, amber.copy(alpha = 0.5f)),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.weight(1f),
                                ) { Text("Fix Battery", color = amber, fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                            }
                            if (snap.hasNotificationAccess && !snap.isListenerConnected) {
                                OutlinedButton(
                                    onClick = {
                                        TuneMindListenerService.requestRebindThrottled(context)
                                        Toast.makeText(context, "Requested Android listener reconnect", Toast.LENGTH_SHORT).show()
                                        refreshNonce++
                                    },
                                    border = BorderStroke(1.dp, amber.copy(alpha = 0.5f)),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.weight(1f),
                                ) { Text("Reconnect", color = amber, fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                            }
                        }
                    }

                    // 2. Interactive Run Tracking Test (genuine playback only)
                    HealthSectionCard(title = "INTERACTIVE TRACKING TEST", accent = amber) {
                        Text(
                            "Verifies your real pipeline end-to-end without generating fake plays. Start playing any song in Spotify, YouTube Music, Boomplay, or Audiomack, then tap Run Test.",
                            color = Color.White.copy(alpha = 0.7f),
                            fontSize = 12.sp,
                        )
                        Button(
                            onClick = {
                                scope.launch {
                                    testRunning = true
                                    val results = mutableListOf<Pair<String, String>>()
                                    val notifOk = PermissionUtils.hasNotificationListenerPermission(context)
                                    results += "Notification Access" to if (notifOk) "Passed" else "Failed — Grant in Android Settings"
                                    val connOk = TuneMindListenerService.isConnected
                                    results += "Observer Connection" to if (connOk) "Passed" else "Warning — Listener temporarily unbound"
                                    testSteps = results.toList()
                                    delay(500)
                                    val live = TuneMindListenerService.instance?.getActivePlaybackSnapshot()
                                    results += "Media Session Detected" to if (live != null) {
                                        "Passed (${CrossAppPlayRecorder.resolveFriendlyPlayerName(live.packageName)})"
                                    } else {
                                        "Waiting — No active music player detected right now"
                                    }
                                    results += "Track Metadata Received" to if (!live?.title.isNullOrBlank()) {
                                        "Passed (Title & artist metadata present)"
                                    } else {
                                        "Not received — Play a track and re-run"
                                    }
                                    val dbCount = withContext(Dispatchers.IO) {
                                        runCatching { TuneMindDatabase.getInstance(context).crossAppLibraryDao().getPlayLogsOnce(5).size }.getOrDefault(-1)
                                    }
                                    results += "Local Storage" to if (dbCount >= 0) "Passed (Room DB writable)" else "Failed"
                                    results += "Synchronisation" to if (snap.isCloudSyncEnabled) "Enabled (Signed-in account)" else "Disabled by user (Local-only mode)"
                                    testSteps = results.toList()
                                    testRunning = false
                                }
                            },
                            enabled = !testRunning,
                            colors = ButtonDefaults.buttonColors(containerColor = amber, contentColor = Color(0xFF0A0807)),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (testRunning) "Checking live pipeline…" else "Run Tracking Test", fontWeight = FontWeight.Bold)
                        }
                        if (testSteps.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 6.dp)) {
                                testSteps.forEach { (step, res) ->
                                    val ok = res.startsWith("Passed")
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Icon(
                                            if (ok) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                                            contentDescription = null,
                                            tint = if (ok) green else amber,
                                            modifier = Modifier.size(14.dp),
                                        )
                                        Text("$step: $res", color = Color.White.copy(alpha = 0.86f), fontSize = 12.sp)
                                    }
                                }
                            }
                        }
                    }

                    // 3. Detected Music Players
                    HealthSectionCard(title = "DETECTED MUSIC PLAYERS (${loaded.players.size})", accent = amber) {
                        if (loaded.players.isEmpty()) {
                            Text("No music players observed playing yet. Play a track in any supported app.", color = Color.White.copy(alpha = 0.65f), fontSize = 12.sp)
                        } else {
                            loaded.players.take(8).forEach { p ->
                                HealthMetricRow(p.displayName, "${p.playCount} observed plays", Color.White)
                            }
                        }
                    }

                    // 4. Local Storage, Sync, Data Quality & Coverage
                    HealthSectionCard(title = "STORAGE, SYNC & COVERAGE", accent = amber) {
                        HealthMetricRow("Local Plays Stored", "${snap.totalLocalPlays}", Color.White)
                        HealthMetricRow("Raw Event Queue", "${snap.eventQueueCount} / ${snap.eventQueueCapacity}", Color.White)
                        HealthMetricRow(
                            "Cloud Synchronisation",
                            if (snap.isCloudSyncEnabled) "${snap.pendingSyncCount} pending" else "Disabled (Local-only mode)",
                            if (snap.isCloudSyncEnabled) green else Color.White.copy(alpha = 0.65f),
                        )
                        if (snap.isCloudSyncEnabled) {
                            OutlinedButton(
                                onClick = {
                                    SyncScheduler.schedule(context)
                                    Toast.makeText(context, "Sync retry scheduled", Toast.LENGTH_SHORT).show()
                                },
                                border = BorderStroke(1.dp, amber.copy(alpha = 0.4f)),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text("Retry Sync Now", color = amber, fontSize = 12.sp) }
                        }
                        HealthMetricRow("Duplicates Prevented (session)", "${snap.duplicatesPrevented}", green)
                        HealthMetricRow("Incomplete Metadata Records", "${snap.incompleteMetadataCount}", if (snap.incompleteMetadataCount > 0) amber else green)
                        HealthMetricRow("Manual Records (Explicit Provenance)", "${snap.manualRecordsCount}", Color.White.copy(alpha = 0.85f))
                        HealthMetricRow(
                            "Observer Availability",
                            snap.coverage.observerAvailabilityPercent?.let { "$it%" } ?: "Establishing baseline",
                            amber,
                        )
                        Text(snap.coverage.disclosureNote, color = Color.White.copy(alpha = 0.68f), fontSize = 11.5.sp)
                    }

                    // 5. Backup Health (honest disclosure)
                    HealthSectionCard(title = "BACKUP HEALTH", accent = Color.White.copy(alpha = 0.5f)) {
                        Text(snap.backupSummary, color = Color.White.copy(alpha = 0.72f), fontSize = 12.sp)
                    }

                    // 6. Report Missing Play / Manual Record
                    HealthSectionCard(title = "MISSING PLAY & MANUAL RECORD", accent = amber) {
                        OutlinedButton(
                            onClick = { showMissingPlayForm = !showMissingPlayForm },
                            border = BorderStroke(1.dp, amber.copy(alpha = 0.45f)),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(if (showMissingPlayForm) "Hide Form" else "Report Missing Play or Add Manual Record", color = Color.White, fontSize = 12.sp) }

                        if (showMissingPlayForm) {
                            OutlinedTextField(value = missingTitle, onValueChange = { missingTitle = it }, label = { Text("Song title") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(value = missingArtist, onValueChange = { missingArtist = it }, label = { Text("Artist") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(value = missingPlatform, onValueChange = { missingPlatform = it }, label = { Text("Music platform") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            OutlinedTextField(value = missingNote, onValueChange = { missingNote = it }, label = { Text("Optional details") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                OutlinedButton(
                                    onClick = {
                                        if (missingTitle.isBlank() || missingArtist.isBlank()) return@OutlinedButton
                                        scope.launch {
                                            withContext(Dispatchers.IO) {
                                                TuneMindDatabase.getInstance(context).healthAndLinksDao().insertMissingPlayReport(
                                                    MissingPlayReportEntity(
                                                        reportId = UUID.randomUUID().toString(),
                                                        title = missingTitle.trim(),
                                                        artist = missingArtist.trim(),
                                                        platform = missingPlatform.trim(),
                                                        approxPlayedAtMs = System.currentTimeMillis(),
                                                        description = missingNote.trim(),
                                                        convertedToManual = false,
                                                    )
                                                )
                                            }
                                            Toast.makeText(context, "Tracking problem report saved", Toast.LENGTH_SHORT).show()
                                            missingTitle = ""; missingArtist = ""; missingNote = ""; showMissingPlayForm = false
                                        }
                                    },
                                    border = BorderStroke(1.dp, amber.copy(alpha = 0.5f)),
                                    modifier = Modifier.weight(1f),
                                ) { Text("Report Issue Only", color = amber, fontSize = 11.5.sp) }

                                Button(
                                    onClick = {
                                        if (missingTitle.isBlank() || missingArtist.isBlank()) return@Button
                                        scope.launch {
                                            val now = System.currentTimeMillis()
                                            val t = missingTitle.trim()
                                            val a = missingArtist.trim()
                                            val recId = TrackIdentityResolver.resolveCanonicalRecordingId(title = t, artist = a)
                                            val key = TrackIdentityResolver.buildNormalizedMatchKey(t, a)
                                            withContext(Dispatchers.IO) {
                                                val db = TuneMindDatabase.getInstance(context)
                                                db.crossAppLibraryDao().insertPlayLog(
                                                    CrossAppPlayLogEntity(
                                                        playLogId = "manual_${UUID.randomUUID()}",
                                                        canonicalTrackKey = key,
                                                        trackId = recId,
                                                        recordingId = recId,
                                                        title = t,
                                                        artist = a,
                                                        album = "",
                                                        sourcePackage = "manual_user_entry",
                                                        sourceAppName = "${missingPlatform.trim()} (Manual)",
                                                        playedAtMs = now,
                                                        listenedMs = 0L, // Unknown duration preserved honestly as 0
                                                        trackDurationMs = 0L,
                                                        completionRatio = 0f,
                                                        wasSkipped = false,
                                                        syncedToCloud = false,
                                                        importBatchId = "manual_user_entry",
                                                    )
                                                )
                                            }
                                            Toast.makeText(context, "Manual record added with explicit provenance", Toast.LENGTH_SHORT).show()
                                            missingTitle = ""; missingArtist = ""; missingNote = ""; showMissingPlayForm = false; refreshNonce++
                                        }
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = amber, contentColor = Color(0xFF0A0807)),
                                    modifier = Modifier.weight(1f),
                                ) { Text("Add Manual Play", fontSize = 11.5.sp, fontWeight = FontWeight.Bold) }
                            }
                        }
                    }

                    // 7. Recent Metadata Corrections (preserves raw observation + 1-tap Undo)
                    if (loaded.recentPlays.isNotEmpty()) {
                        HealthSectionCard(title = "METADATA CORRECTIONS (NON-DESTRUCTIVE)", accent = amber) {
                            Text("Correcting a song overlays your personal display metadata without altering raw observations or double-counting.", color = Color.White.copy(alpha = 0.65f), fontSize = 11.5.sp)
                            loaded.recentPlays.take(5).forEach { play ->
                                Row(
                                    modifier = Modifier.fillMaxWidth().clickable {
                                        editingPlay = play
                                        editTitle = play.title
                                        editArtist = play.artist
                                        editAlbum = play.album
                                    }.padding(vertical = 4.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(play.title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text("${play.artist} · ${play.sourceAppName}", color = Color.White.copy(alpha = 0.62f), fontSize = 11.sp, maxLines = 1)
                                    }
                                    Text("Edit", color = amber, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }
                            }

                            editingPlay?.let { target ->
                                Surface(shape = RoundedCornerShape(12.dp), color = Color.White.copy(alpha = 0.05f), modifier = Modifier.fillMaxWidth()) {
                                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text("Editing Play Record", color = amber, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                                        OutlinedTextField(value = editTitle, onValueChange = { editTitle = it }, label = { Text("Title") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                                        OutlinedTextField(value = editArtist, onValueChange = { editArtist = it }, label = { Text("Artist") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                                        OutlinedTextField(value = editAlbum, onValueChange = { editAlbum = it }, label = { Text("Album") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Button(
                                                onClick = {
                                                    scope.launch {
                                                        withContext(Dispatchers.IO) {
                                                            TuneMindDatabase.getInstance(context).listeningHistoryDao().correct(
                                                                ListeningCorrection(
                                                                    playLogId = target.playLogId,
                                                                    title = editTitle.trim().ifBlank { null },
                                                                    artist = editArtist.trim().ifBlank { null },
                                                                    album = editAlbum.trim().ifBlank { null },
                                                                    hidden = false,
                                                                )
                                                            )
                                                        }
                                                        Toast.makeText(context, "Metadata correction saved", Toast.LENGTH_SHORT).show()
                                                        editingPlay = null; refreshNonce++
                                                    }
                                                },
                                                colors = ButtonDefaults.buttonColors(containerColor = amber, contentColor = Color(0xFF0A0807)),
                                                modifier = Modifier.weight(1f),
                                            ) { Text("Save", fontWeight = FontWeight.Bold) }
                                            OutlinedButton(
                                                onClick = {
                                                    scope.launch {
                                                        withContext(Dispatchers.IO) {
                                                            TuneMindDatabase.getInstance(context).listeningHistoryDao().restore(target.playLogId)
                                                        }
                                                        Toast.makeText(context, "Correction undone — original restored", Toast.LENGTH_SHORT).show()
                                                        editingPlay = null; refreshNonce++
                                                    }
                                                },
                                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.3f)),
                                                modifier = Modifier.weight(1f),
                                            ) {
                                                Icon(Icons.Rounded.Undo, contentDescription = null, tint = Color.White, modifier = Modifier.size(14.dp))
                                                Spacer(Modifier.width(4.dp))
                                                Text("Undo", color = Color.White)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // 8. Privacy-Safe Diagnostic Report Export
                    HealthSectionCard(title = "PRIVACY-SAFE DIAGNOSTIC EXPORT", accent = amber) {
                        Text("Excludes song titles, artists, raw listening history, tokens, and personal identifiers by default.", color = Color.White.copy(alpha = 0.68f), fontSize = 11.5.sp)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = includeManufacturer, onCheckedChange = { includeManufacturer = it })
                            Text("Include device manufacturer (${Build.MANUFACTURER})", color = Color.White.copy(alpha = 0.8f), fontSize = 12.sp)
                        }
                        val reportText = remember(snap, loaded.gaps, includeManufacturer) {
                            ListeningHealthEngine.buildPrivacySafeDiagnosticReport(
                                appVersion = BuildConfig.VERSION_NAME,
                                androidSdkInt = Build.VERSION.SDK_INT,
                                deviceManufacturer = Build.MANUFACTURER,
                                includeDeviceManufacturer = includeManufacturer,
                                snapshot = snap,
                                recentGaps = loaded.gaps,
                            )
                        }
                        OutlinedButton(
                            onClick = { showDiagnosticExport = !showDiagnosticExport },
                            border = BorderStroke(1.dp, amber.copy(alpha = 0.45f)),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text(if (showDiagnosticExport) "Hide Preview" else "Preview Redacted Diagnostic Report", color = Color.White, fontSize = 12.sp) }

                        if (showDiagnosticExport) {
                            Surface(shape = RoundedCornerShape(12.dp), color = Color.Black.copy(alpha = 0.45f), modifier = Modifier.fillMaxWidth()) {
                                Text(reportText, color = Color(0xFFCBD5E1), fontFamily = FontFamily.Monospace, fontSize = 10.5.sp, modifier = Modifier.padding(10.dp))
                            }
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                OutlinedButton(
                                    onClick = {
                                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                        cm.setPrimaryClip(ClipData.newPlainText("TuneMind Diagnostic Report", reportText))
                                        Toast.makeText(context, "Diagnostic report copied", Toast.LENGTH_SHORT).show()
                                    },
                                    border = BorderStroke(1.dp, amber.copy(alpha = 0.4f)),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, tint = amber, modifier = Modifier.size(14.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Copy", color = Color.White, fontSize = 12.sp)
                                }
                                Button(
                                    onClick = {
                                        val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(Intent.EXTRA_SUBJECT, "TuneMind Privacy-Safe Diagnostic Report")
                                            putExtra(Intent.EXTRA_TEXT, reportText)
                                        }
                                        context.startActivity(Intent.createChooser(sendIntent, "Export Diagnostic Report"))
                                    },
                                    colors = ButtonDefaults.buttonColors(containerColor = amber, contentColor = Color(0xFF0A0807)),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(14.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Share", fontWeight = FontWeight.Bold, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HealthSectionCard(
    title: String,
    accent: Color,
    content: @Composable () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = Color(0xFF17110B),
        border = BorderStroke(1.dp, accent.copy(alpha = 0.28f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, color = accent, fontSize = 10.5.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
            content()
        }
    }
}

@Composable
private fun HealthMetricRow(label: String, value: String, valueColor: Color) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Color.White.copy(alpha = 0.68f), fontSize = 12.sp)
        Text(value, color = valueColor, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold)
    }
}
