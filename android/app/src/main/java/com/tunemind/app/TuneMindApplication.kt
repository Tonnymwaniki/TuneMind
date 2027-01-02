package com.tunemind.app

import android.app.Application
import android.content.ComponentCallbacks2
import android.util.Log
import coil.Coil
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.google.firebase.FirebaseApp
import com.google.firebase.crashlytics.FirebaseCrashlytics
import com.tunemind.app.data.auth.TuneMindAuthSessionManager
import com.tunemind.app.domain.network.BackendEndpointManager
import com.tunemind.app.domain.network.TuneMindAuthOkHttp
import com.tunemind.app.ui.components.DevicePerformanceTier
import com.tunemind.app.ui.components.TuneMindDevicePerf
import com.tunemind.app.ui.components.TuneMindNetworkState
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

class TuneMindApplication : Application(), ImageLoaderFactory {
    override fun newImageLoader(): ImageLoader {
        val tier = TuneMindDevicePerf.getTier(applicationContext)
        val isBudget = tier == DevicePerformanceTier.BUDGET
        val memPercent = when (tier) {
            DevicePerformanceTier.BUDGET -> 0.10
            DevicePerformanceTier.STANDARD -> 0.16
            DevicePerformanceTier.FLAGSHIP -> 0.22
        }
        val diskBytes = when (tier) {
            DevicePerformanceTier.BUDGET -> 35L * 1024 * 1024
            DevicePerformanceTier.STANDARD -> 55L * 1024 * 1024
            DevicePerformanceTier.FLAGSHIP -> 80L * 1024 * 1024
        }
        return ImageLoader.Builder(applicationContext)
            .okHttpClient { TuneMindAuthOkHttp.getLightweightImageClient(applicationContext) }
            .memoryCache {
                MemoryCache.Builder(applicationContext)
                    .maxSizePercent(memPercent)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(File(applicationContext.cacheDir, "tunemind_art_cache"))
                    .maxSizeBytes(diskBytes)
                    .build()
            }
            .allowRgb565(isBudget)
            .crossfade(if (isBudget) 0 else 120)
            .respectCacheHeaders(false)
            .build()
    }

    @Suppress("DEPRECATION")
    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW) {
            runCatching {
                Coil.imageLoader(applicationContext).memoryCache?.clear()
            }
        }
    }
    override fun onCreate() {
        super.onCreate()
        com.tunemind.app.ui.AppHolder.context = applicationContext

        // Initialize Firebase Crashlytics cleanly without blocking Application.onCreate on Keystore IPC.
        val activeBaseUrl = BackendEndpointManager.getActiveHttpBaseUrl(applicationContext)
        runCatching {
            if (FirebaseApp.getApps(this).isNotEmpty()) {
                val crashlytics = FirebaseCrashlytics.getInstance()
                crashlytics.isCrashlyticsCollectionEnabled = true
                crashlytics.setCustomKey("backend_url", activeBaseUrl)
            }
        }

        // Bind user ID + ensure media observer is alive + pre-warm Render instance off the main thread
        Thread {
            // A listener can start the process without MainActivity or Firebase.
            runCatching { TuneMindAuthSessionManager.getInstance(applicationContext).ensureFastInitialized() }
            runCatching {
                com.tunemind.app.service.ListeningRecovery.schedule(applicationContext)
                com.tunemind.app.service.TuneMindListenerService.ensureObserverRunning(applicationContext)
                com.tunemind.app.domain.wrap.WrapInstallReferrerTracker.checkOnceAsync(applicationContext)
            }
            runCatching { Thread.sleep(1_500L) }
            runCatching {
                com.tunemind.app.sync.WeeklyShareDropWorker.ensureChannel(applicationContext)
                com.tunemind.app.sync.VaultRecoveryNotificationWorker.ensureChannel(applicationContext)
                com.tunemind.app.sync.SyncScheduler.scheduleRecapDropReminders(applicationContext)
                com.tunemind.app.sync.SyncScheduler.scheduleVaultDigest(applicationContext)
            }
            runCatching {
                if (FirebaseApp.getApps(this).isNotEmpty()) {
                    val sessionMgr = TuneMindAuthSessionManager.getInstance(applicationContext)
                    sessionMgr.sessionFlow.value.userId
                        .takeIf { it.isNotBlank() }
                        ?.let { FirebaseCrashlytics.getInstance().setUserId(it) }
                }
            }
            runCatching {
                TuneMindNetworkState.checkNow(applicationContext)
                if (!TuneMindNetworkState.shouldDeferHeavyBackgroundWork()) {
                    val conn = (URL("${activeBaseUrl.trimEnd('/')}/health").openConnection() as HttpURLConnection).apply {
                        requestMethod = "GET"
                        connectTimeout = 5_000
                        readTimeout = 5_000
                    }
                    try {
                        conn.responseCode
                    } finally {
                        conn.disconnect()
                    }
                }
            }
        }.apply {
            name = "TuneMindStartupWarmup"
            isDaemon = true
            start()
        }

        // Global uncaught exception logger
        val defaultHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            Log.e("TuneMindFatal", "Fatal crash in thread ${thread.name}: ${throwable.message}", throwable)
            defaultHandler?.uncaughtException(thread, throwable)
        }
    }
}
