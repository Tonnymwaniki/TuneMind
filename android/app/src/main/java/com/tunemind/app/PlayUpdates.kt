package com.tunemind.app

import android.app.Activity
import android.util.Log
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
import com.google.android.play.core.appupdate.AppUpdateInfo
import com.google.android.play.core.appupdate.AppUpdateManager
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

internal fun updateMode(
    continuing: Boolean,
    priority: Int,
    immediate: Boolean,
    flexible: Boolean,
    alreadyOffered: Boolean
): Int? = when {
    continuing -> AppUpdateType.IMMEDIATE
    alreadyOffered -> null
    immediate -> AppUpdateType.IMMEDIATE
    flexible -> AppUpdateType.FLEXIBLE
    else -> null
}

internal fun resetOfferOnStop(launchingPlay: Boolean, changingConfiguration: Boolean): Boolean =
    !launchingPlay && !changingConfiguration

private suspend fun AppUpdateManager.checkPlay(): AppUpdateInfo? =
    suspendCancellableCoroutine { result ->
        appUpdateInfo.addOnCompleteListener { task ->
            if (!task.isSuccessful) Log.w("PlayUpdates", "Play check failed: " + task.exception?.javaClass?.simpleName)
            result.resume(if (task.isSuccessful) task.result else null)
        }
    }

@Composable
internal fun PlayUpdates(activity: MainActivity, canPrompt: Boolean) {
    val manager = remember(activity) {
        runCatching { AppUpdateManagerFactory.create(activity) }.getOrNull()
    } ?: return
    var downloaded by remember { mutableStateOf(false) }
    var completing by remember { mutableStateOf(false) }
    var deferred by remember { mutableStateOf(false) }
    var launching by remember { mutableStateOf(false) }
    var offeredVersion by rememberSaveable { mutableIntStateOf(0) }
    var resume by remember { mutableIntStateOf(0) }
    var checkedResume by remember { mutableIntStateOf(-1) }

    fun finishDownloadedUpdate() {
        if (completing) return
        completing = true
        manager.completeUpdate()
            .addOnFailureListener { err ->
                Log.w("PlayUpdates", "completeUpdate failed: " + err.javaClass.simpleName)
                completing = false
                deferred = false
            }
    }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        launching = false
        if (it.resultCode == Activity.RESULT_OK) {
            // Re-check once Play returns so any in-progress or downloaded update completes cleanly.
            checkedResume = -1
        } else if (it.resultCode != Activity.RESULT_CANCELED) {
            Log.w("PlayUpdates", "Play update returned " + it.resultCode)
        }
    }
    DisposableEffect(manager) {
        val listener = InstallStateUpdatedListener { state ->
            when (state.installStatus()) {
                InstallStatus.DOWNLOADED -> {
                    downloaded = true
                    finishDownloadedUpdate()
                }
                InstallStatus.INSTALLED, InstallStatus.CANCELED, InstallStatus.FAILED -> {
                    downloaded = false
                    completing = false
                }
                else -> Unit
            }
        }
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) resume++
            // Returning from Play's own prompt must not trigger a second offer.
            if (event == Lifecycle.Event.ON_STOP && resetOfferOnStop(launching, activity.isChangingConfigurations)) {
                offeredVersion = 0
                deferred = false
            }
        }
        manager.registerListener(listener)
        activity.lifecycle.addObserver(observer)
        onDispose {
            activity.lifecycle.removeObserver(observer)
            manager.unregisterListener(listener)
        }
    }
    LaunchedEffect(canPrompt, resume, launching) {
        if (!canPrompt || launching || checkedResume == resume) return@LaunchedEffect
        delay(350)
        if (!activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return@LaunchedEffect
        val info = try {
            manager.checkPlay()
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            Log.w("PlayUpdates", "Play service unavailable")
            null
        }
        // Navigating back from a feature is not a new app opening.
        checkedResume = resume
        if (info == null) return@LaunchedEffect
        if (launching || !activity.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return@LaunchedEffect
        downloaded = info.installStatus() == InstallStatus.DOWNLOADED
        if (downloaded) {
            finishDownloadedUpdate()
            return@LaunchedEffect
        }
        val continuing = info.updateAvailability() == UpdateAvailability.DEVELOPER_TRIGGERED_UPDATE_IN_PROGRESS
        if (!continuing && info.updateAvailability() != UpdateAvailability.UPDATE_AVAILABLE) return@LaunchedEffect
        if (!continuing && info.installStatus() in listOf(
                InstallStatus.DOWNLOADING, InstallStatus.PENDING, InstallStatus.INSTALLING
            )) return@LaunchedEffect
        val version = info.availableVersionCode()
        val mode = updateMode(
            continuing, info.updatePriority(),
            info.isUpdateTypeAllowed(AppUpdateType.IMMEDIATE),
            info.isUpdateTypeAllowed(AppUpdateType.FLEXIBLE),
            version == offeredVersion
        ) ?: return@LaunchedEffect
        launching = runCatching {
            manager.startUpdateFlowForResult(
                info,
                launcher,
                AppUpdateOptions.newBuilder(mode)
                    .setAllowAssetPackDeletion(true)
                    .build()
            )
        }.getOrDefault(false)
        if (launching) offeredVersion = version
        else Log.w("PlayUpdates", "Play did not start the update flow")
    }
    if (downloaded && !completing && !deferred && canPrompt) {
        val theme = LocalAdaptiveTheme.current
        Snackbar(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(start = 16.dp, end = 16.dp, bottom = 96.dp),
            containerColor = theme.elevatedSurface,
            contentColor = theme.primaryText,
            action = {
                TextButton(onClick = {
                    deferred = true
                    finishDownloadedUpdate()
                }) { Text("Restart", color = theme.primaryAccent) }
            },
            dismissAction = { TextButton(onClick = { deferred = true }) { Text("Later", color = theme.secondaryText) } }
        ) { Text("TuneMind update ready") }
    }
}
