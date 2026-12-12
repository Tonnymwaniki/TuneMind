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
import com.tunemind.app.data.local.TuneMindDatabase
import com.tunemind.app.data.auth.TuneMindAccountStorage
import com.tunemind.app.domain.voice.AgentSettingsStore
import java.util.Calendar

/**
 * Periodic worker that posts TuneMind's Sunday Weekly Drop & Monthly Recap notifications
 * prompting listeners to check their viral roast cards and share them to WhatsApp Status
 * and across social platforms.
 */
class WeeklyShareDropWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val ctx = applicationContext
        AgentSettingsStore.ensureLoaded(ctx)

        val cal = Calendar.getInstance()
        val year = cal.get(Calendar.YEAR)
        val week = cal.get(Calendar.WEEK_OF_YEAR)
        val dayOfWeek = cal.get(Calendar.DAY_OF_WEEK)
        val dayOfMonth = cal.get(Calendar.DAY_OF_MONTH)
        val month = cal.get(Calendar.MONTH) + 1
        val hour = cal.get(Calendar.HOUR_OF_DAY)

        val owner = TuneMindAccountStorage.resolveActivePartitionKey(ctx)
        val prefs = TuneMindAccountStorage.getUserPrefs(ctx, PREFS_DROP_ALERTS)
        if (hasNotificationPermission(ctx) && prefs.getBoolean(KEY_MILESTONES_ENABLED, false)) {
            val current = runCatching {
                latestMilestone(TuneMindDatabase.getInstance(ctx).listeningHistoryDao().countedPlays())
            }.getOrDefault(0)
            if (current > prefs.getInt(KEY_MILESTONE_REACHED, 0) &&
                owner == TuneMindAccountStorage.resolveActivePartitionKey(ctx)) {
                postDropNotification(ctx, 4204, "You reached $current recorded plays",
                    "Open Listening Studio to see your listening records.")
                prefs.edit().putInt(KEY_MILESTONE_REACHED, current).apply()
            }
        }

        // Check if user actually has tracked listening history so notifications feel real & earned
        val recentCount = runCatching {
            val db = TuneMindDatabase.getInstance(ctx)
            db.eventQueueDao().getRecentEvents(15).size +
                db.crossAppLibraryDao().getAllLibraryTracksOnce().size
        }.getOrDefault(0)

        if (recentCount <= 0) {
            return Result.success()
        }
        if (owner != TuneMindAccountStorage.resolveActivePartitionKey(ctx)) return Result.success()

        val wrapRepo = com.tunemind.app.domain.wrap.WrapRepository(ctx)

        // 1. Sunday Wrap Midnight Auto-Generation:
        //    As soon as Sunday 12:00 AM local midnight passes, pre-generate the completed 7-day snapshot
        //    immediately so opening TuneMind at midnight shows the fresh Sunday Wrap with zero wait.
        val sundayPeriod = com.tunemind.app.domain.wrap.WrapPeriodResolver.resolveLatestCompletedSundayWrap()
        val weekKey = sundayPeriod.periodKey
        val generatedSunday = if (prefs.getString(KEY_LAST_SUNDAY_WEEK, "") != weekKey) {
            runCatching { wrapRepo.getOrGenerateWrap(sundayPeriod) }.getOrNull()
        } else null

        // Pre-generate Monthly (end-of-month evening or days 1..3 catch-up)
        // and Yearly (Dec 31 evening or Jan 1..7 catch-up)
        val lastDayOfMonth = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
        val isMonthEndWindow = (dayOfMonth == lastDayOfMonth && hour >= 18) || dayOfMonth in 1..3
        val isYearEndWindow = (month == 12 && dayOfMonth == 31 && hour >= 18) || (month == 1 && dayOfMonth in 1..7)

        val monthlyPeriod = com.tunemind.app.domain.wrap.WrapPeriodResolver.resolveLatestCompletedMonthlyWrap()
        val monthKey = monthlyPeriod.periodKey
        val generatedMonthly = if (isMonthEndWindow && prefs.getString(KEY_LAST_MONTHLY_KEY, "") != monthKey) {
            runCatching { wrapRepo.getOrGenerateWrap(monthlyPeriod) }.getOrNull()
        } else null

        val yearlyPeriod = com.tunemind.app.domain.wrap.WrapPeriodResolver.resolveLatestCompletedYearlyWrap()
        val yearKey = yearlyPeriod.periodKey
        val generatedYearly = if (isYearEndWindow && prefs.getString(KEY_LAST_YEARLY_KEY, "") != yearKey) {
            runCatching { wrapRepo.getOrGenerateWrap(yearlyPeriod) }.getOrNull()
        } else null

        // Respect local quiet hours for audible push notifications (only notify between 8 AM and 9:59 PM)
        if (hour !in 8..21) {
            return Result.success()
        }

        if (generatedSunday != null &&
            AgentSettingsStore.isWeeklyRecapAlertsEnabled(ctx) &&
            shouldNotifySundayWrap(dayOfWeek, hour, prefs.getString(KEY_LAST_SUNDAY_WEEK, ""), weekKey)
        ) {
            val anthemSuffix = generatedSunday.payload.topSongTitle?.let { " #1 track: $it." }.orEmpty()
            postDropNotification(
                context = ctx,
                notificationId = NOTIF_ID_SUNDAY_DROP,
                title = "Your Sunday Wrap is ready",
                body = "Discover your week in sound (${sundayPeriod.dateRangeLabel}).$anthemSuffix"
            )
            prefs.edit().putString(KEY_LAST_SUNDAY_WEEK, weekKey).apply()
        }

        if (generatedMonthly != null &&
            isMonthEndWindow &&
            (dayOfMonth == lastDayOfMonth || hour >= 9) &&
            AgentSettingsStore.isMonthlyRecapAlertsEnabled(ctx)
        ) {
            postDropNotification(
                context = ctx,
                notificationId = NOTIF_ID_MONTHLY_DROP,
                title = "${monthlyPeriod.label} is ready",
                body = "Explore your monthly listening story, Musical DNA, and Vault journey."
            )
            prefs.edit().putString(KEY_LAST_MONTHLY_KEY, monthKey).apply()
        }

        if (generatedYearly != null &&
            isYearEndWindow &&
            (month == 12 || hour >= 9) &&
            AgentSettingsStore.isYearlyRecapAlertsEnabled(ctx)
        ) {
            postDropNotification(
                context = ctx,
                notificationId = NOTIF_ID_YEARLY_DROP,
                title = "Your ${yearlyPeriod.label} has arrived",
                body = "Relive your entire year in sound — always free."
            )
            prefs.edit().putString(KEY_LAST_YEARLY_KEY, yearKey).apply()
        }

        return Result.success()
    }

    companion object {
        const val CHANNEL_ID_SHARE_DROPS = "tunemind_share_drops"
        const val EXTRA_OPEN_NOTIFICATIONS = "tunemind_open_notifications"
        const val EXTRA_OPEN_SHARE_STUDIO = "tunemind_open_share_studio"

        private const val PREFS_DROP_ALERTS = "tunemind_share_drop_alerts"
        private const val KEY_LAST_SUNDAY_WEEK = "last_sunday_week_key"
        private const val KEY_LAST_MONTHLY_KEY = "last_monthly_drop_key"
        private const val KEY_LAST_YEARLY_KEY = "last_yearly_drop_key"
        private const val NOTIF_ID_SUNDAY_DROP = 4201
        private const val NOTIF_ID_MONTHLY_DROP = 4202
        private const val NOTIF_ID_TEST_DROP = 4203
        private const val NOTIF_ID_YEARLY_DROP = 4205
        private const val KEY_MILESTONES_ENABLED = "listening_milestones_enabled"
        private const val KEY_MILESTONE_REACHED = "listening_milestone_reached"
        private val milestones = listOf(10, 25, 75, 200, 500, 1_500, 5_000, 12_000, 30_000)

        fun latestMilestone(plays: Long): Int = milestones.lastOrNull { it <= plays } ?: 0

        fun milestonesEnabled(context: Context): Boolean =
            TuneMindAccountStorage.getUserPrefs(context, PREFS_DROP_ALERTS).getBoolean(KEY_MILESTONES_ENABLED, false)

        fun setMilestonesEnabled(context: Context, enabled: Boolean, plays: Long) {
            TuneMindAccountStorage.getUserPrefs(context, PREFS_DROP_ALERTS).edit()
                .putBoolean(KEY_MILESTONES_ENABLED, enabled)
                .putInt(KEY_MILESTONE_REACHED, latestMilestone(plays)).apply()
        }

        fun hasNotificationPermission(context: Context): Boolean {
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.POST_NOTIFICATIONS
                ) == PackageManager.PERMISSION_GRANTED
            } else {
                true
            }
        }

        fun isSundayToday(): Boolean =
            Calendar.getInstance().get(Calendar.DAY_OF_WEEK) == Calendar.SUNDAY

        /**
         * Returns true when a Sunday Wrap notification should fire:
         * - Sunday from 9:00 AM onward (within quiet-hours window), OR
         * - Monday morning/daytime catch-up if the device was offline on Sunday.
         * Never fires twice for the same [currentWeekKey].
         */
        fun shouldNotifySundayWrap(
            dayOfWeek: Int,
            hourOfDay: Int,
            lastNotifiedWeekKey: String?,
            currentWeekKey: String
        ): Boolean {
            if (currentWeekKey.isBlank() || lastNotifiedWeekKey == currentWeekKey) return false
            if (hourOfDay !in 8..21) return false
            return (dayOfWeek == Calendar.SUNDAY && hourOfDay >= 9) ||
                (dayOfWeek == Calendar.MONDAY && hourOfDay >= 8)
        }

        fun ensureChannel(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
            val existing = nm.getNotificationChannel(CHANNEL_ID_SHARE_DROPS)
            if (existing != null) return
            val channel = NotificationChannel(
                CHANNEL_ID_SHARE_DROPS,
                "Sunday, Monthly & Yearly Wrap Drops",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Notifies you every Sunday, at the end of each month, and at year-end when your Wrap cards are ready."
                enableVibration(true)
            }
            nm.createNotificationChannel(channel)
        }

        fun postInstantDropPreviewNotification(
            context: Context,
            isMonthly: Boolean = false
        ): Boolean {
            if (!hasNotificationPermission(context)) return false
            val title = if (isMonthly) {
                "Monthly Music Roast Cards Ready"
            } else {
                "Sunday Drop: Your 7-Day Roast is Live"
            }
            val body = if (isMonthly) {
                "Tap to preview your 30-day Personality, Receipt & Vibe cards and share to WhatsApp, IG, or TikTok."
            } else {
                "Happy Sunday! Your 7-day completion %, skips & top obsession cards are ready for WhatsApp Status & socials."
            }
            postDropNotification(
                context = context,
                notificationId = NOTIF_ID_TEST_DROP,
                title = title,
                body = body
            )
            return true
        }

        fun postDropNotification(
            context: Context,
            notificationId: Int,
            title: String,
            body: String
        ) {
            if (!hasNotificationPermission(context)) return
            ensureChannel(context)
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return

            val openIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_OPEN_NOTIFICATIONS, true)
                putExtra(EXTRA_OPEN_SHARE_STUDIO, true)
            }

            val pendingIntent = PendingIntent.getActivity(
                context,
                notificationId,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )

            val notification = NotificationCompat.Builder(context, CHANNEL_ID_SHARE_DROPS)
                .setSmallIcon(R.drawable.ic_launcher_foreground)
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setAutoCancel(true)
                .setContentIntent(pendingIntent)
                .build()

            runCatching {
                nm.notify(notificationId, notification)
            }
        }
    }
}
