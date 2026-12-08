package com.tunemind.app.sync

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.tunemind.app.MainActivity
import com.tunemind.app.R
import com.tunemind.app.data.auth.TuneMindAuthSessionManager
import com.tunemind.app.data.local.TuneMindDatabase
import com.tunemind.app.domain.vault.DopamineVaultEngine
import com.tunemind.app.domain.vault.DopamineVaultRepository
import com.tunemind.app.domain.vault.VaultStateTransitionEntity
import com.tunemind.app.domain.voice.AgentSettingsStore
import java.util.Calendar

data class VaultDigestPayload(
    val notificationId: Int,
    val title: String,
    val body: String,
    val transitionIds: List<String>
)

/**
 * Pure, deterministic planner for grouped Vault recovery & overexposure digests.
 * Enforces quiet hours, digest interval throttling, deduplication, and in-app seen suppression.
 */
object VaultDigestPlanner {
    const val MIN_DIGEST_INTERVAL_MS: Long = 10L * 3_600_000L

    fun isWithinQuietHours(
        hourOfDay: Int,
        quietStartHour: Int = 22,
        quietEndHour: Int = 8
    ): Boolean {
        val h = ((hourOfDay % 24) + 24) % 24
        val start = ((quietStartHour % 24) + 24) % 24
        val end = ((quietEndHour % 24) + 24) % 24
        if (start == end) return false
        return if (start > end) {
            h >= start || h < end
        } else {
            h in start until end
        }
    }

    fun buildGroupedDigest(
        pendingTransitions: List<VaultStateTransitionEntity>,
        alertsEnabled: Boolean,
        isQuietNow: Boolean,
        nowMs: Long,
        lastNotifiedAtMs: Long,
        minIntervalMs: Long = MIN_DIGEST_INTERVAL_MS
    ): VaultDigestPayload? {
        if (!alertsEnabled || isQuietNow) return null
        if (lastNotifiedAtMs > 0L && nowMs - lastNotifiedAtMs < minIntervalMs) return null

        val meaningful = pendingTransitions.filter { tr ->
            !tr.seenByUser &&
                tr.notifiedAtMs == null &&
                tr.previousState != null &&
                tr.previousState != tr.newState &&
                tr.reasonCode != DopamineVaultEngine.TransitionReason.LEGACY_MIGRATION.name
        }
        if (meaningful.isEmpty()) return null

        val dedupedIds = meaningful.map { it.transitionId }.distinct()
        val uniqueRecovered = meaningful
            .filter { it.newState == DopamineVaultEngine.VaultSongState.FRESH.name }
            .distinctBy { it.recordingId }
        val uniqueResting = meaningful
            .filter { it.newState == DopamineVaultEngine.VaultSongState.RESTING.name }
            .distinctBy { it.recordingId }

        val recoveredCount = uniqueRecovered.size
        val restingCount = uniqueResting.size
        if (recoveredCount == 0 && restingCount == 0) return null

        val title: String
        val body: String
        if (recoveredCount > 0) {
            title = "Your music is refreshing."
            val baseRecovered = if (recoveredCount == 1) {
                "1 song has completed its recovery and is ready to rediscover."
            } else {
                "$recoveredCount songs have completed their recovery and are ready to rediscover."
            }
            body = if (restingCount > 0) {
                "$baseRecovered $restingCount overplayed ${if (restingCount == 1) "track" else "tracks"} also moved to Resting."
            } else {
                baseRecovered
            }
        } else {
            title = "Listening library update"
            body = if (restingCount == 1) {
                "1 song in your Fresh collection is becoming overexposed and moved to Resting."
            } else {
                "Some songs in your Fresh collection are becoming overexposed ($restingCount). Your listening library is adjusting."
            }
        }

        return VaultDigestPayload(
            notificationId = 4301,
            title = title,
            body = body,
            transitionIds = dedupedIds
        )
    }
}

/**
 * Low-priority background worker that recalculates time-decayed Vault states cleanly
 * and delivers grouped, non-intrusive recovery digests outside quiet hours.
 */
class VaultRecoveryNotificationWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val ctx = applicationContext
        AgentSettingsStore.ensureLoaded(ctx)

        val userId = TuneMindAuthSessionManager.getInstance(ctx).sessionFlow.value.userId
            .trim()
            .ifBlank { "local_device_user" }
        val repo = DopamineVaultRepository.getInstance(ctx)
        val db = TuneMindDatabase.getInstance(ctx)
        val nowMs = System.currentTimeMillis()
        val sensitivity = AgentSettingsStore.getRepetitionSensitivity(ctx)

        // 1. Background deterministic recalculation over cached Room states & recent evidence
        val existingStates = repo.getStatesSnapshot(userId)
        if (existingStates.isNotEmpty()) {
            val allLogs = db.crossAppLibraryDao().getPlayLogsOnce(1000)
            val logsByRec = allLogs.groupBy { it.trackId }
            val logsByKey = allLogs.groupBy {
                DopamineVaultEngine.normalizeTrackKey(it.title, it.artist)
            }

            val updatedStates = mutableListOf<DopamineVaultEngine.UserSongVaultState>()
            val newTransitions = mutableListOf<DopamineVaultEngine.VaultStateTransition>()

            for (entity in existingStates) {
                val matchingLogs = (logsByRec[entity.recordingId].orEmpty() +
                    logsByKey[entity.canonicalTrackKey].orEmpty())
                    .distinctBy { it.playLogId }
                val evidence = matchingLogs.map { ev ->
                    val dur = ev.trackDurationMs.takeIf { it > 20_000L }
                    val lis = ev.listenedMs.takeIf { it > 0L }
                    DopamineVaultEngine.VaultListeningEvidence(
                        eventId = ev.playLogId,
                        recordingId = entity.recordingId,
                        observedAtMs = ev.playedAtMs,
                        listenedMs = lis,
                        durationMs = dur,
                        sourcePlatform = ev.sourcePackage,
                        wasSkipped = ev.wasSkipped,
                        isInterrupted = lis != null && lis < 15_000L,
                        evidenceQuality = if (lis != null && dur != null) {
                            DopamineVaultEngine.EvidenceQuality.DIRECT_TIMED
                        } else if (lis != null) {
                            DopamineVaultEngine.EvidenceQuality.OBSERVED_SESSION
                        } else {
                            DopamineVaultEngine.EvidenceQuality.UNAVAILABLE
                        }
                    )
                }
                val res = DopamineVaultEngine.evaluateSong(
                    DopamineVaultEngine.EvaluateSongInput(
                        userId = userId,
                        recordingId = entity.recordingId,
                        title = entity.title,
                        artist = entity.artist,
                        spotifyUri = entity.spotifyUri,
                        albumArtUrl = entity.albumArtUrl,
                        sourcePackage = entity.sourcePackage,
                        previousState = repo.toDomainState(entity),
                        evidence = evidence,
                        sensitivity = sensitivity,
                        nowMs = nowMs
                    )
                )
                updatedStates.add(res.state)
                res.transition?.let { newTransitions.add(it) }
            }
            repo.persistEvaluationBatch(userId, updatedStates, newTransitions)
        }

        // 2. Plan & post grouped digest notification respecting quiet hours and deduplication
        val prefs = com.tunemind.app.data.auth.TuneMindAccountStorage.getUserPrefs(ctx, PREFS_VAULT_DIGEST)
        val lastNotifiedAt = prefs.getLong(KEY_LAST_DIGEST_MS, 0L)
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        val quietNow = AgentSettingsStore.isVaultQuietHoursEnabled(ctx) &&
            VaultDigestPlanner.isWithinQuietHours(hour)

        val pending = repo.getPendingDigestTransitions(userId)
        val digest = VaultDigestPlanner.buildGroupedDigest(
            pendingTransitions = pending,
            alertsEnabled = AgentSettingsStore.isVaultRecoveryAlertsEnabled(ctx),
            isQuietNow = quietNow,
            nowMs = nowMs,
            lastNotifiedAtMs = lastNotifiedAt
        )

        if (digest != null && postGroupedDigestNotification(ctx, digest)) {
            repo.markTransitionsNotified(digest.transitionIds, nowMs)
            prefs.edit().putLong(KEY_LAST_DIGEST_MS, nowMs).apply()
        }

        return Result.success()
    }

    companion object {
        const val CHANNEL_ID_VAULT_DIGEST = "tunemind_vault_digest"
        private const val PREFS_VAULT_DIGEST = "tunemind_vault_digest_prefs"
        private const val KEY_LAST_DIGEST_MS = "last_vault_digest_ms"

        fun ensureChannel(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            if (nm.getNotificationChannel(CHANNEL_ID_VAULT_DIGEST) != null) return
            val channel = NotificationChannel(
                CHANNEL_ID_VAULT_DIGEST,
                "Listening Library Digest",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Quiet summaries when songs finish recovering or enter Resting."
                enableVibration(false)
                setSound(null, null)
            }
            nm.createNotificationChannel(channel)
        }

        private fun hasNotificationPermission(context: Context): Boolean {
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED
            } else {
                true
            }
        }

        fun postGroupedDigestNotification(context: Context, payload: VaultDigestPayload): Boolean {
            if (!hasNotificationPermission(context)) return false
            ensureChannel(context)
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return false

            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val pendingIntent = PendingIntent.getActivity(
                context,
                payload.notificationId,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val notification = NotificationCompat.Builder(context, CHANNEL_ID_VAULT_DIGEST)
                .setSmallIcon(R.drawable.ic_launcher_foreground)
                .setContentTitle(payload.title)
                .setContentText(payload.body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(payload.body))
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setSilent(true)
                .setAutoCancel(true)
                .setContentIntent(pendingIntent)
                .build()

            return runCatching {
                nm.notify(payload.notificationId, notification)
                true
            }.getOrDefault(false)
        }
    }
}
