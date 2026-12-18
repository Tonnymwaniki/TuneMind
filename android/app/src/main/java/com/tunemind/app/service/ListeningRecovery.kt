package com.tunemind.app.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.tunemind.app.data.auth.TuneMindAccountStorage
import com.tunemind.app.data.local.TuneMindDatabase
import com.tunemind.app.domain.voice.AgentSettingsStore
import com.tunemind.app.domain.health.ObservationGapEntity
import androidx.work.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.TimeUnit

class ListeningRestartReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED && intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        if (NotificationAccess.isEnabled(context)) {
            ListeningRecovery.schedule(context)
            ListeningRecovery.request(context, immediate = true)
        }
    }
}

object ListeningRecovery {
    private const val PERIODIC = "listening-observer-health"
    private const val REPAIR = "listening-observer-repair"
    private const val STATE = "listening_recovery_state"

    fun schedule(context: Context) {
        if (!NotificationAccess.isEnabled(context)) return
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            PERIODIC, ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<ListeningHealthWorker>(15, TimeUnit.MINUTES).build()
        )
    }

    fun request(context: Context, immediate: Boolean = false) {
        val repair = OneTimeWorkRequestBuilder<ListeningHealthWorker>()
            .setInitialDelay(if (immediate) 0L else 20L, TimeUnit.SECONDS)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(REPAIR,
            if (immediate) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP, repair)
    }

    private val processId = java.util.UUID.randomUUID().toString()
    private fun prefs(context: Context) = TuneMindAccountStorage.getUserPrefs(context, STATE)

    fun excludeThroughNow(context: Context) {
        prefs(context).edit().putLong("excluded", System.currentTimeMillis()).apply()
    }

    fun excludedThrough(context: Context) = prefs(context).getLong("excluded", 0L)

    fun disable(context: Context) {
        excludeThroughNow(context)
        WorkManager.getInstance(context).cancelUniqueWork(PERIODIC)
    }

    @Synchronized
    fun checked(context: Context, healthy: Boolean, restored: Boolean): Long? {
        val state = prefs(context)
        val edit = state.edit()
        val now = System.currentTimeMillis()
        edit.putLong("checked", now)
        val previous = state.getLong("healthy", 0L)
        val restarted = state.getString("process", null) != processId
        if (healthy) {
            edit.putLong("healthy", now).putString("process", processId)
            if (previous > 0 && (restored || restarted)) edit.putLong("restored", now)
        }
        edit.apply()
        return previous.takeIf { healthy && restarted && it > 0 && now - it > 60_000L }
    }

    fun lastCheck(context: Context, restored: Boolean = false) =
        prefs(context)
            .getLong(if (restored) "restored" else "checked", 0L)

    suspend fun reconcile(context: Context, healthy: Boolean, restored: Boolean) {
        val partition = TuneMindAccountStorage.resolveActivePartitionKey(context)
        val dao = TuneMindDatabase.getInstance(context).healthAndLinksDao()
        val restart = checked(context, healthy, restored)
        val now = System.currentTimeMillis()
        if (!healthy) {
            if (dao.getOpenGap() == null) dao.upsertGap(ObservationGapEntity(
                "observer_$now", now, category = "OBSERVER_DISCONNECTED",
                evidenceSource = "session_registration", note = "Unable to validate media observation."
            ))
            return
        }
        if (restart != null) dao.upsertGap(ObservationGapEntity(
            "restart_$restart", restart, now, "PROCESS_RESTART", "last_healthy_check",
            confidence = "SUSPECTED", recovered = true, note = "Tracking resumed. Coverage during this interval is unknown."
        ))
        if (TuneMindListenerService.isConnected) dao.closeOpenGaps(now)
        if (partition == TuneMindAccountStorage.SIGNED_OUT_PARTITION ||
            partition != TuneMindAccountStorage.resolveActivePartitionKey(context) ||
            AgentSettingsStore.isPrivateSessionEnabled(context)) return
        val gap = dao.getRecentGaps(12).firstOrNull {
            it.category in setOf("PROCESS_RESTART", "OBSERVER_DISCONNECTED") &&
                it.endMs != null && it.endMs > excludedThrough(context)
        } ?: return
        val end = gap.endMs ?: return
        if (end <= prefs(context).getLong("reconciled", 0L)) return
        val work = OneTimeWorkRequestBuilder<SpotifyGapWorker>()
            .setInputData(workDataOf("account" to partition))
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .setInitialDelay(1, TimeUnit.MINUTES).build()
        WorkManager.getInstance(context).enqueueUniqueWork("spotify-gap-$partition", ExistingWorkPolicy.KEEP, work)
    }

    suspend fun recoverSpotify(context: Context, partition: String): Boolean {
        if (partition != TuneMindAccountStorage.resolveActivePartitionKey(context) ||
            !NotificationAccess.isEnabled(context) || AgentSettingsStore.isPrivateSessionEnabled(context)) return true
        val state = prefs(context)
        val cutoff = maxOf(state.getLong("reconciled", 0L), excludedThrough(context))
        val gaps = TuneMindDatabase.getInstance(context).healthAndLinksDao().getRecentGaps(50)
            .filter { it.category in setOf("PROCESS_RESTART", "OBSERVER_DISCONNECTED") && (it.endMs ?: 0) > cutoff }
        val end = gaps.maxOfOrNull { it.endMs ?: 0L } ?: return true
        val done = com.tunemind.app.data.ingestion.SpotifyLibrarySyncEngine.recoverGaps(context, partition, gaps, cutoff)
        if (done) state.edit().putLong("reconciled", end).apply()
        return done
    }
}

class SpotifyGapWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val partition = inputData.getString("account") ?: return@withContext Result.failure()
        try {
            if (ListeningRecovery.recoverSpotify(applicationContext, partition)) Result.success()
            else if (runAttemptCount < 3) Result.retry() else Result.failure()
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Exception) {
            Log.w("ListeningRecovery", "Could not check Spotify history", error)
            if (runAttemptCount < 3) Result.retry() else Result.failure()
        }
    }
}

class ListeningHealthWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val ctx = applicationContext
        try {
            if (!NotificationAccess.isEnabled(ctx)) {
                TuneMindListenerService.ensureObserverRunning(ctx)
                ListeningRecovery.disable(ctx)
                return@withContext Result.success()
            }
            val healthy = TuneMindListenerService.checkAndRecover(ctx)
            Log.i("ListeningRecovery", "Observer ready=$healthy, bound=${TuneMindListenerService.isConnected}")
            if (healthy && TuneMindListenerService.isConnected) Result.success()
            else if (runAttemptCount < 3) Result.retry() else Result.failure()
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (error: Exception) {
            Log.w("ListeningRecovery", "Recovery failed", error)
            if (runAttemptCount < 3) Result.retry() else Result.failure()
        }
    }
}
