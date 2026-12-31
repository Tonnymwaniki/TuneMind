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
import com.tunemind.app.billing.TuneMindBillingManager
import com.tunemind.app.data.local.TuneMindDatabase
import java.util.Calendar

/**
 * Pure planner & Android notification worker for tasteful Upgrade & Low-Allowance Boost alerts.
 *
 * Rules:
 * - Never notifies during quiet hours (22:00 – 08:00).
 * - Requires genuine engagement (>= 8 observed plays) before suggesting Pro/Ultra to Free users.
 * - Frequency-capped: minimum 5 days between Free-tier upgrade notifications; minimum 18 hours
 *   between low-quota Boost alerts for active subscribers.
 * - Tapping notification opens MainActivity straight to the Full-Screen Pricing Screen.
 */
object UpgradeNudgePlanner {
    const val FREE_COOLDOWN_MS = 5L * 24L * 3_600_000L
    const val BOOST_COOLDOWN_MS = 18L * 3_600_000L

    fun shouldSendFreeUpgradeNudge(
        hasActivePremium: Boolean,
        observedTrackCount: Int,
        isQuietHours: Boolean,
        nowMs: Long,
        lastSentAtMs: Long
    ): Boolean {
        if (hasActivePremium || isQuietHours) return false
        if (observedTrackCount < 8) return false
        if (lastSentAtMs > 0L && (nowMs - lastSentAtMs) < FREE_COOLDOWN_MS) return false
        return true
    }

    fun shouldSendBoostNudge(
        hasActivePremium: Boolean,
        isNearDailyLimit: Boolean,
        hasAnyBoostBalance: Boolean,
        isQuietHours: Boolean,
        nowMs: Long,
        lastSentAtMs: Long
    ): Boolean {
        if (!hasActivePremium || !isNearDailyLimit || hasAnyBoostBalance || isQuietHours) return false
        if (lastSentAtMs > 0L && (nowMs - lastSentAtMs) < BOOST_COOLDOWN_MS) return false
        return true
    }
}

class UpgradeNudgeNotificationWorker(
    appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        return try {
            val ctx = applicationContext
            if (Build.VERSION.SDK_INT >= 33) {
                val granted = ContextCompat.checkSelfPermission(
                    ctx,
                    Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED
                if (!granted) return Result.success()
            }

            val prefs = ctx.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val nowMs = System.currentTimeMillis()
            val hourOfDay = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
            val isQuiet = VaultDigestPlanner.isWithinQuietHours(hourOfDay)

            val billingState = TuneMindBillingManager.getInstance(ctx).refreshEntitlementFromBackend()
            if (!billingState.hasConfirmedPaywall) return Result.success()

            // 1. Notify all existing & new users when their 7-Day Free Discovery Trial unlocks (once per trial)
            if (billingState.hasActiveTrial && !billingState.hasPaidAccess && !isQuiet) {
                val trialKey = billingState.trialEndsAtMs.toString()
                val notifiedUnlock = prefs.getString(KEY_NOTIFIED_TRIAL_UNLOCK, null)
                if (notifiedUnlock != trialKey) {
                    postUpgradeNotification(
                        ctx = ctx,
                        notificationId = NOTIF_ID_TRIAL_UNLOCK,
                        focusTopUps = false,
                        openPricing = false,
                        title = "Your 7-Day Free TuneMind AI Trial is live",
                        body = "No card needed — enjoy 17 daily For You songs, AI Voice & Lyrics Singing free for 7 days. Tap to open TuneMind."
                    )
                    prefs.edit().putString(KEY_NOTIFIED_TRIAL_UNLOCK, trialKey).apply()
                    return Result.success()
                }
                // 2. Final 24-hour gentle reminder before the 7-day trial ends
                val notifiedEnding = prefs.getString(KEY_NOTIFIED_TRIAL_ENDING, null)
                if (billingState.trialDaysRemaining <= 1 && notifiedEnding != trialKey) {
                    postUpgradeNotification(
                        ctx = ctx,
                        notificationId = NOTIF_ID_TRIAL_ENDING,
                        focusTopUps = false,
                        openPricing = true,
                        title = "1 day left on your TuneMind AI Free Trial",
                        body = "Keep your 17 daily For You songs, AI Voice & Lyrics Studio — subscribe to TuneMind Pro or Ultra anytime."
                    )
                    prefs.edit().putString(KEY_NOTIFIED_TRIAL_ENDING, trialKey).apply()
                    return Result.success()
                }
            }

            if (!billingState.playPurchasesEnabled) return Result.success()
            val lastFreeSentAt = prefs.getLong(KEY_LAST_FREE_NUDGE_MS, 0L)
            val lastBoostSentAt = prefs.getLong(KEY_LAST_BOOST_NUDGE_MS, 0L)

            if (UpgradeNudgePlanner.shouldSendBoostNudge(
                    hasActivePremium = billingState.hasPaidAccess,
                    isNearDailyLimit = billingState.isNearDailyLimit,
                    hasAnyBoostBalance = billingState.hasAnyBoostBalance,
                    isQuietHours = isQuiet,
                    nowMs = nowMs,
                    lastSentAtMs = lastBoostSentAt
                )
            ) {
                postUpgradeNotification(
                    ctx = ctx,
                    notificationId = NOTIF_ID_BOOST,
                    focusTopUps = true,
                    openPricing = true,
                    title = "Close to today's AI limit",
                    body = "Keep going seamlessly — add a Voice or Chat Boost pack."
                )
                prefs.edit().putLong(KEY_LAST_BOOST_NUDGE_MS, nowMs).apply()
                return Result.success()
            }

            val observedCount = runCatching {
                TuneMindDatabase.getInstance(ctx).crossAppLibraryDao().getTotalLibraryTrackCount()
            }.getOrDefault(0)

            if (UpgradeNudgePlanner.shouldSendFreeUpgradeNudge(
                    hasActivePremium = billingState.hasActivePremiumAccess,
                    observedTrackCount = observedCount,
                    isQuietHours = isQuiet,
                    nowMs = nowMs,
                    lastSentAtMs = lastFreeSentAt
                )
            ) {
                postUpgradeNotification(
                    ctx = ctx,
                    notificationId = NOTIF_ID_UPGRADE,
                    focusTopUps = false,
                    openPricing = true,
                    title = "Your listening profile is ready for TuneMind AI",
                    body = "Unlock Live AI Voice, Lyrics Singing & 17 Daily For You songs with TuneMind Pro & Ultra."
                )
                prefs.edit().putLong(KEY_LAST_FREE_NUDGE_MS, nowMs).apply()
            }

            Result.success()
        } catch (_: Throwable) {
            Result.success()
        }
    }

    private fun postUpgradeNotification(
        ctx: Context,
        notificationId: Int,
        focusTopUps: Boolean,
        openPricing: Boolean = true,
        title: String,
        body: String
    ) {
        val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "TuneMind Plans & Boost Alerts",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Optional upgrade offers, 7-day free trial updates and AI allowance alerts"
            }
            nm.createNotificationChannel(channel)
        }

        val intent = Intent(ctx, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            if (openPricing) {
                putExtra(EXTRA_OPEN_PRICING_SCREEN, true)
                putExtra(EXTRA_OPEN_TOPUP_TAB, focusTopUps)
                putExtra(EXTRA_PRICING_REASON, body)
            }
        }
        val pi = PendingIntent.getActivity(
            ctx,
            notificationId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(ctx, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(pi)
            .setAutoCancel(true)
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .build()

        nm.notify(notificationId, notification)
    }

    companion object {
        private const val PREFS_NAME = "tunemind_upgrade_nudges_v1"
        private const val KEY_LAST_FREE_NUDGE_MS = "last_free_upgrade_nudge_ms"
        private const val KEY_LAST_BOOST_NUDGE_MS = "last_boost_nudge_ms"
        private const val KEY_NOTIFIED_TRIAL_UNLOCK = "notified_trial_unlock_key"
        private const val KEY_NOTIFIED_TRIAL_ENDING = "notified_trial_ending_key"
        private const val CHANNEL_ID = "tunemind_plans_v1"
        private const val NOTIF_ID_UPGRADE = 4501
        private const val NOTIF_ID_BOOST = 4502
        private const val NOTIF_ID_TRIAL_UNLOCK = 4503
        private const val NOTIF_ID_TRIAL_ENDING = 4504

        const val EXTRA_OPEN_PRICING_SCREEN = "tunemind_extra_open_pricing"
        const val EXTRA_OPEN_TOPUP_TAB = "tunemind_extra_open_topups"
        const val EXTRA_PRICING_REASON = "tunemind_extra_pricing_reason"
    }
}
