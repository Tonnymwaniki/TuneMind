package com.tunemind.app.sync

import android.content.Context
import android.util.Base64
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.tunemind.app.BuildConfig
import com.tunemind.app.data.auth.TuneMindAccountStorage
import com.tunemind.app.data.auth.TuneMindAuthSessionManager
import com.tunemind.app.data.local.PlaybackObservationCodec
import com.tunemind.app.data.local.TuneMindDatabase
import com.tunemind.app.domain.network.BackendEndpointManager
import com.tunemind.app.domain.voice.AgentSettingsStore
import com.tunemind.app.media.MediaAdvertisementFilter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.TimeUnit

/** Delivers pending rows for the current account and keeps permanent rejections local. */
class EventSyncWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val auth = TuneMindAuthSessionManager.getInstance(applicationContext)
        val session = auth.sessionFlow.value
        if (!session.isSupabaseAuthenticated || session.userId.isBlank()) return@withContext Result.success()

        val partition = TuneMindAccountStorage.computePartitionKey(session.userId, session.email)
        val databaseName = "tunemind_${partition}.db"
        fun canSync(): Boolean = auth.sessionFlow.value.userId == session.userId &&
            auth.sessionFlow.value.isSupabaseAuthenticated &&
            auth.activePartitionKeyFlow.value == partition &&
            TuneMindAccountStorage.resolveActivePartitionKey(applicationContext) == partition &&
            !AgentSettingsStore.isPrivateSessionEnabled(applicationContext)
        if (!canSync()) return@withContext Result.success()

        try {
            val database = TuneMindDatabase.getInstance(applicationContext)
            if (database.openHelper.databaseName != databaseName || !canSync()) return@withContext Result.success()
            val dao = database.eventQueueDao()
            repeat(MAX_BATCHES_PER_RUN) {
                if (!canSync()) return@withContext Result.success()
                val pending = dao.getUnsynced(limit = BATCH_SIZE)
                if (pending.isEmpty()) return@withContext Result.success()

                val rejectedLocally = mutableListOf<String>()
                val observations = pending.mapNotNull { row ->
                    val observation = runCatching {
                        PlaybackObservationCodec.decode(row.payloadJson, legacySavedAtMs = row.savedAtMs)
                    }.getOrNull()
                    if (observation?.eventId == row.eventId && !MediaAdvertisementFilter.matches(
                            observation.trackTitle, observation.trackArtist, observation.sourcePackage, observation.trackId
                        )) observation
                    else {
                        rejectedLocally.add(row.eventId)
                        null
                    }
                }
                if (rejectedLocally.isNotEmpty()) dao.markRejected(rejectedLocally)
                if (observations.isEmpty()) return@repeat

                if (!canSync()) return@withContext Result.success()
                val token = auth.getAccessToken()
                if (tokenSubject(token) != session.userId) return@withContext Result.retry()
                if (!canSync()) return@withContext Result.success()
                val body = ListeningEventMapper.toRequestBody(observations, userId = session.userId)
                val result = parseAcknowledgements(
                    httpPost(eventsUrl(), body, token),
                    observations.mapTo(mutableSetOf()) { it.eventId },
                )
                if (!canSync()) return@withContext Result.success()
                if (result.accepted.isNotEmpty()) dao.markSynced(result.accepted)
                if (result.rejected.isNotEmpty()) dao.markRejected(result.rejected)
                if (result.accepted.size + result.rejected.size < observations.size) {
                    return@withContext Result.retry()
                }
            }
            if (dao.unsyncedCount() == 0) Result.success() else Result.retry()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "Event sync will retry (${e.javaClass.simpleName})")
            Result.retry()
        }
    }

    private fun eventsUrl(): URL {
        val production = BackendEndpointManager.PRIMARY_PRODUCTION_URL
        val configured = BackendEndpointManager.getActiveHttpBaseUrl(applicationContext).toHttpUrlOrNull()
        val loopback = configured?.takeIf {
            BuildConfig.DEBUG && it.scheme == "http" && it.host in setOf("localhost", "127.0.0.1") &&
                it.username.isEmpty() && it.password.isEmpty()
        }
        return URL("${loopback?.toString()?.trimEnd('/') ?: production}/api/v1/events")
    }

    private fun tokenSubject(token: String): String? = runCatching {
        val payload = Base64.decode(token.split('.')[1], Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        JSONObject(String(payload, Charsets.UTF_8)).getString("sub")
    }.getOrNull()

    private fun httpPost(url: URL, body: String, accessToken: String): String {
        val conn = url.openConnection() as HttpURLConnection
        try {
            conn.instanceFollowRedirects = false
            conn.requestMethod = "POST"
            conn.setRequestProperty("Content-Type", "application/json")
            conn.setRequestProperty("Authorization", "Bearer $accessToken")
            conn.connectTimeout = CONNECT_TIMEOUT_MS
            conn.readTimeout = READ_TIMEOUT_MS
            conn.doOutput = true
            conn.outputStream.bufferedWriter(Charsets.UTF_8).use { it.write(body) }

            val responseCode = conn.responseCode
            if (responseCode !in 200..299) throw IOException("Event sync HTTP $responseCode")
            return conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        private const val TAG = "TuneMindSync"
        private const val BATCH_SIZE = 100
        private const val MAX_BATCHES_PER_RUN = 5
        private const val CONNECT_TIMEOUT_MS = 15_000
        private const val READ_TIMEOUT_MS = 30_000

        fun enqueue(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val request = OneTimeWorkRequestBuilder<EventSyncWorker>()
                .setConstraints(constraints)
                .setBackoffCriteria(
                    BackoffPolicy.EXPONENTIAL,
                    WorkRequestBackoffInitialMinutes,
                    TimeUnit.MINUTES,
                )
                .addTag(WORK_TAG)
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(WORK_TAG, ExistingWorkPolicy.KEEP, request)
        }
    }
}

internal data class EventAcknowledgements(val accepted: List<String>, val rejected: List<String>)

internal fun parseAcknowledgements(responseBody: String, submitted: Set<String>): EventAcknowledgements {
    val reply = JSONObject(responseBody)
    val acceptedItems = reply.getJSONArray("accepted")
    val accepted = (0 until acceptedItems.length()).map { acceptedItems.getString(it) }
        .filter { it in submitted }.distinct()
    val rejectedItems = reply.optJSONArray("rejected")
    val rejected = (0 until (rejectedItems?.length() ?: 0)).mapNotNull { index ->
        val item = rejectedItems?.optJSONObject(index) ?: return@mapNotNull null
        val id = item.opt("eventId") as? String ?: return@mapNotNull null
        id.takeIf { item.opt("retryable") == false && it in submitted && it !in accepted }
    }.distinct()
    return EventAcknowledgements(accepted, rejected)
}

/** Configuration constants for the sync worker. */
object SyncConfig {
    private const val TAG = "TuneMindSyncConfig"

    /**
     * Returns the backend base URL.
     *
     * Resolution order:
     * 1. System property "tunemind.baseUrl" (set via adb shell setprop for testing)
     * 2. BuildConfig field (set by build type in build.gradle.kts)
     * 3. Default for development
     *
     * Development URLs:
     *   Android emulator  → http://10.0.2.2:3000  (host loopback via emulator)
     *   Physical device    → http://<your-lan-ip>:3000
     */
    fun baseUrl(context: Context): String {
        val customWirelessUrl = com.tunemind.app.domain.network.BackendEndpointManager.getCustomBaseUrl(context)
        if (customWirelessUrl.isNotBlank()) {
            return customWirelessUrl
        }

        val prefUrl = try {
            val prefs = context.getSharedPreferences("tunemind_sync_prefs", Context.MODE_PRIVATE)
            prefs.getString("tunemind_backend_url", null)
        } catch (_: Exception) {
            null
        }
        if (!prefUrl.isNullOrBlank()) {
            return prefUrl.trim().removeSuffix("/")
        }

        return com.tunemind.app.domain.network.BackendEndpointManager.getActiveHttpBaseUrl(context)
    }

    private const val DEFAULT_BASE_URL = "https://tunemind.co"
}

/**
 * Work request initial backoff minutes. Kept in a val to allow test overrides.
 * Default matches WorkManager's default (30 seconds = 0.5 minutes), but exposed
 * here to make the policy visible.
 */
var WorkRequestBackoffInitialMinutes: Long = 1
    internal set

internal const val WORK_TAG = "tunemind_event_sync"
