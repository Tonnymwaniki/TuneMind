package com.tunemind.app.domain.voice

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.tunemind.app.MainActivity
import com.tunemind.app.R
import com.tunemind.app.domain.network.BackendEndpointManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

data class ArtistRadarUpdate(
    val artist: String,
    val artistImageUrl: String? = null,
    val latestTitle: String,
    val releaseDate: String,
    val recordType: String,
    val coverUrl: String? = null,
    val link: String? = null,
    val isRecentDrop: Boolean = false,
    val daysAgo: Int = 999
)

data class ArtistRadarState(
    val followedArtists: List<String> = emptyList(),
    val alertsEnabled: Boolean = false,
    val updates: List<ArtistRadarUpdate> = emptyList()
)

object ArtistRadarStore {
    private const val PREFS = "tunemind_artist_radar_v1"
    private const val KEY_ARTISTS = "followed_artists"
    private const val KEY_ALERTS = "alerts_enabled"
    private const val KEY_NOTIFIED = "notified_releases"
    private const val WORK_NAME = "tunemind_artist_radar_digest"
    private const val CHANNEL_ID = "tunemind_artist_radar"

    private val _state = MutableStateFlow(ArtistRadarState())
    val state: StateFlow<ArtistRadarState> = _state

    private val httpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .build()
    }

    fun load(context: Context): ArtistRadarState {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_ARTISTS, null)
        val list = mutableListOf<String>()
        if (!raw.isNullOrBlank()) {
            runCatching {
                val arr = JSONArray(raw)
                for (i in 0 until arr.length()) {
                    val v = arr.optString(i).trim()
                    if (v.isNotBlank() && list.none { it.equals(v, ignoreCase = true) }) list.add(v)
                }
            }
        }
        val alerts = prefs.getBoolean(KEY_ALERTS, false)
        val next = _state.value.copy(followedArtists = list, alertsEnabled = alerts)
        _state.value = next
        return next
    }

    fun followArtist(context: Context, rawName: String) {
        val clean = rawName.replace(Regex("\\s+"), " ").trim().take(60)
        if (clean.length < 2) return
        val current = load(context)
        if (current.followedArtists.any { it.equals(clean, ignoreCase = true) }) return
        val updated = (listOf(clean) + current.followedArtists).take(12)
        saveArtists(context, updated)
    }

    fun unfollowArtist(context: Context, artistName: String) {
        val current = load(context)
        val updated = current.followedArtists.filterNot { it.equals(artistName, ignoreCase = true) }
        saveArtists(context, updated)
    }

    fun setAlertsEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_ALERTS, enabled)
            .apply()
        _state.value = _state.value.copy(alertsEnabled = enabled)
        syncSchedule(context, enabled)
    }

    private fun saveArtists(context: Context, artists: List<String>) {
        val arr = JSONArray().apply { artists.forEach { put(it) } }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_ARTISTS, arr.toString())
            .apply()
        _state.value = _state.value.copy(followedArtists = artists)
        syncSchedule(context, _state.value.alertsEnabled && artists.isNotEmpty())
    }

    private fun syncSchedule(context: Context, shouldRun: Boolean) {
        val wm = runCatching { WorkManager.getInstance(context) }.getOrNull() ?: return
        if (!shouldRun) {
            wm.cancelUniqueWork(WORK_NAME)
            return
        }
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
        val req = PeriodicWorkRequestBuilder<ArtistRadarDigestWorker>(12, TimeUnit.HOURS)
            .setConstraints(constraints)
            .build()
        wm.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.KEEP, req)
    }

    suspend fun fetchUpdates(context: Context, artists: List<String>): List<ArtistRadarUpdate> =
        withContext(Dispatchers.IO) {
            if (artists.isEmpty()) return@withContext emptyList()
            try {
                val baseUrl = BackendEndpointManager.getActiveHttpBaseUrl(context).trimEnd('/')
                val encoded = URLEncoder.encode(artists.take(5).joinToString(","), "UTF-8")
                val req = Request.Builder()
                    .url("$baseUrl/api/v1/music/artist-radar?artists=$encoded")
                    .get()
                    .build()
                httpClient.newCall(req).execute().use { resp ->
                    if (!resp.isSuccessful) return@withContext emptyList()
                    val body = resp.body?.string().orEmpty()
                    val arr = JSONObject(body).optJSONArray("updates") ?: return@withContext emptyList()
                    val parsed = buildList {
                        for (i in 0 until arr.length()) {
                            val obj = arr.optJSONObject(i) ?: continue
                            val artist = obj.optString("artist").trim()
                            val title = obj.optString("latestTitle").trim()
                            if (artist.isBlank() || title.isBlank()) continue
                            add(
                                ArtistRadarUpdate(
                                    artist = artist,
                                    artistImageUrl = obj.optString("artistImageUrl").takeIf { it.isNotBlank() && it != "null" },
                                    latestTitle = title,
                                    releaseDate = obj.optString("releaseDate"),
                                    recordType = obj.optString("recordType", "release"),
                                    coverUrl = obj.optString("coverUrl").takeIf { it.isNotBlank() && it != "null" },
                                    link = obj.optString("link").takeIf { it.isNotBlank() && it != "null" },
                                    isRecentDrop = obj.optBoolean("isRecentDrop", false),
                                    daysAgo = obj.optInt("daysAgo", 999)
                                )
                            )
                        }
                    }
                    _state.value = _state.value.copy(updates = parsed)
                    parsed
                }
            } catch (_: Exception) {
                emptyList()
            }
        }

    internal fun markAndNotifyIfNew(context: Context, updates: List<ArtistRadarUpdate>) {
        val recent = updates.filter { it.isRecentDrop }
        if (recent.isEmpty()) return
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val seen = prefs.getStringSet(KEY_NOTIFIED, emptySet()).orEmpty().toMutableSet()
        val fresh = recent.filter { "${it.artist.lowercase()}::${it.latestTitle.lowercase()}::${it.releaseDate}" !in seen }
        if (fresh.isEmpty()) return

        fresh.forEach { seen.add("${it.artist.lowercase()}::${it.latestTitle.lowercase()}::${it.releaseDate}") }
        prefs.edit().putStringSet(KEY_NOTIFIED, seen.take(60).toSet()).apply()

        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel(
                    CHANNEL_ID,
                    "Artist Radar Alerts",
                    NotificationManager.IMPORTANCE_DEFAULT
                ).apply {
                    description = "New releases and updates from artists you follow in TuneMind."
                }
            )
        }
        val lead = fresh.first()
        val launchIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pending = PendingIntent.getActivity(
            context,
            4041,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val title = if (fresh.size == 1) {
            "New drop from ${lead.artist}"
        } else {
            "${fresh.size} new drops on your Artist Radar"
        }
        val body = "${lead.latestTitle} (${lead.releaseDate}) — tap to explore in TuneMind Chat."
        val notif = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(body)
            .setContentIntent(pending)
            .setAutoCancel(true)
            .build()
        runCatching { nm.notify(4041, notif) }
    }
}

class ArtistRadarDigestWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val st = ArtistRadarStore.load(applicationContext)
        if (!st.alertsEnabled || st.followedArtists.isEmpty()) return Result.success()
        val updates = ArtistRadarStore.fetchUpdates(applicationContext, st.followedArtists)
        ArtistRadarStore.markAndNotifyIfNew(applicationContext, updates)
        return Result.success()
    }
}
