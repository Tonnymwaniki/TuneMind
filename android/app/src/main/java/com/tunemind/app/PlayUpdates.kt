package com.tunemind.app

import android.app.Activity
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.google.android.play.core.appupdate.AppUpdateManagerFactory
import com.google.android.play.core.appupdate.AppUpdateOptions
import com.google.android.play.core.install.InstallStateUpdatedListener
import com.google.android.play.core.install.model.*
import com.tunemind.app.ui.theme.LocalAdaptiveTheme
import kotlinx.coroutines.delay
import java.util.concurrent.TimeUnit

internal fun updateMode(
    continuing: Boolean,
    priority: Int,
    immediate: Boolean,
    flexible: Boolean,
    recentlyDismissed: Boolean
): Int? = when {
    continuing -> AppUpdateType.IMMEDIATE
    recentlyDismissed -> null
    priority == 5 && immediate -> AppUpdateType.IMMEDIATE
    flexible -> AppUpdateType.FLEXIBLE
    else -> null
}

@Composable
internal fun PlayUpdates(activity: MainActivity, canPrompt: Boolean) {
    val manager = remember { AppUpdateManagerFactory.create(activity) }
    val prefs = remember { activity.getSharedPreferences("play_updates", Context.MODE_PRIVATE) }
    val allowed by rememberUpdatedState(canPrompt)
    var downloaded by remember { mutableStateOf(false) }
    var deferred by remember { mutableStateOf(false) }
    var checking by remember { mutableStateOf(false) }
    var launching by rememberSaveable { mutableStateOf(false) }
    var offeredVersion by rememberSaveable { mutableIntStateOf(0) }
    var resume by remember { mutableIntStateOf(0) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        launching = false
        if (it.resultCode != Activity.RESULT_OK) {
            prefs.edit().putInt("version", offeredVersion).putLong("later", System.currentTimeMillis()).apply()
        }
    }
    DisposableEffect(manager) {
        val listener = InstallStateUpdatedListener { state ->
            downloaded = state.installStatus() == InstallStatus.DOWNLOADED
        }
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) resume++
        }
        manager.registerListener(listener)
        activity.lifecycle.addObserver(observer)
        onDispose {
            activity.lifecycle.removeObserver(observer)
            manager.unregisterListener(listener)
        }
    }
    LaunchedEffect(canPrompt, resume) {
        if (!canPrompt || launching || checking) return@LaunchedEffect
        delay(1500)
        if (!activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return@LaunchedEffect
        checking = true
        manager.appUpdateInfo.addOnCompleteListener { task ->
            checking = false
            if (!task.isSuccessful || !allowed || launching ||
                !activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return@addOnCompleteListener
            val info = task.result
            downloaded = info.installStatus() == InstallStatus.DOWNLOADED
            if (downloaded) return@addOnCompleteListener
            val continuing = info.updateAvailability() == UpdateAvailability.DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS
            if (!continuing && info.updateAvailability() != UpdateAvailability.UPDATE_AVAILABLE) return@addOnCompleteListener
            if (!continuing && info.installStatus() in listOf(InstallStatus.DOWNLOADING, InstallStatus.PENDING, InstallStatus.INSTALLING)) return@addOnCompleteListener
            val version = info.availableVersionCode()
            val elapsed = System.currentTimeMillis() - prefs.getLong("later", 0)
            val mode = updateMode(
                continuing, info.updatePriority(),
                info.isUpdateTypeAllowed(AppUpdateType.IMMEDIATE),
                info.isUpdateTypeAllowed(AppUpdateType.FLEXIBLE),
                version == prefs.getInt("version", -1) && elapsed in 0L until TimeUnit.DAYS.toMillis(3)
            ) ?: return@addOnCompleteListener
            offeredVersion = version
            launching = runCatching {
                manager.startUpdateFlowForResult(info, launcher, AppUpdateOptions.newBuilder(mode).build())
            }.getOrDefault(false)
        }
    }
    if (downloaded && !deferred && canPrompt) {
        val theme = LocalAdaptiveTheme.current
        Snackbar(
            modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(16.dp),
            containerColor = theme.elevatedSurface, contentColor = theme.primaryText,
            action = {
                TextButton(onClick = {
                    deferred = true
                    manager.completeUpdate().addOnFailureListener { deferred = false }
                }) { Text("Restart", color = theme.primaryAccent) }
            },
            dismissAction = { TextButton(onClick = { deferred = true }) { Text("Later", color = theme.secondaryText) } }
        ) { Text("TuneMind update ready") }
    }
}
