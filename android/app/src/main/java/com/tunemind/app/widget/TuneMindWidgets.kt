package com.tunemind.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.widget.RemoteViews
import com.tunemind.app.MainActivity
import com.tunemind.app.R
import com.tunemind.app.data.auth.TuneMindAuthSessionManager
import com.tunemind.app.data.local.TuneMindDatabase
import com.tunemind.app.domain.retention.RetentionFeatureFlags
import com.tunemind.app.domain.wrap.WrapPeriodResolver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters
import java.util.Date
import java.util.Locale

object TuneMindWidgetUpdater {
    private const val MIN_REFRESH_GAP_MS = 60_000L
    @Volatile
    private var lastRefreshElapsedMs = 0L

    fun requestThrottledRefresh(context: Context, force: Boolean = false) {
        val now = SystemClock.elapsedRealtime()
        if (!force && (now - lastRefreshElapsedMs) < MIN_REFRESH_GAP_MS) return
        lastRefreshElapsedMs = now
        val appCtx = context.applicationContext
        val mgr = AppWidgetManager.getInstance(appCtx)
        listOf(
            TodayMusicWidget::class.java,
            FreshRestingWidget::class.java,
            SundayWrapWidget::class.java,
        ).forEach { cls ->
            val ids = mgr.getAppWidgetIds(ComponentName(appCtx, cls))
            if (ids.isNotEmpty()) {
                val intent = Intent(appCtx, cls).apply {
                    action = AppWidgetManager.ACTION_APPWIDGET_UPDATE
                    putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids)
                }
                appCtx.sendBroadcast(intent)
            }
        }
    }
}

private val widgetScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

private fun launchIntent(context: Context, routeExtra: String): PendingIntent {
    val intent = Intent(context, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        putExtra("tunemind_widget_route", routeExtra)
    }
    return PendingIntent.getActivity(
        context,
        routeExtra.hashCode(),
        intent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
}

private fun formatNowTime(): String =
    SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date())

/** Widget 1: Today's Music (duration, plays, unique artists, top song with privacy option). */
class TodayMusicWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray) {
        val pending = goAsync()
        widgetScope.launch {
            try {
                val hideSongs = RetentionFeatureFlags.isEnabled(context, RetentionFeatureFlags.KEY_WIDGET_HIDE_SENSITIVE_SONGS)
                val zone = ZoneId.systemDefault()
                val startOfDayMs = LocalDate.now(zone).atStartOfDay(zone).toInstant().toEpochMilli()
                val logs = runCatching {
                    TuneMindDatabase.getInstance(context).crossAppLibraryDao().getPlayLogsOnce(400)
                }.getOrDefault(emptyList()).filter { !it.wasSkipped && it.playedAtMs >= startOfDayMs }

                val totalMin = (logs.sumOf { it.listenedMs } / 60_000L).toInt()
                val plays = logs.size
                val artists = logs.map { it.artist.trim().lowercase(Locale.ROOT) }.filter { it.isNotBlank() }.toSet().size
                val topSong = logs.groupBy { it.canonicalTrackKey }.maxByOrNull { it.value.size }?.value?.last()

                val headline = if (plays == 0) "No plays yet today" else "${totalMin}m · $plays plays"
                val sub = when {
                    plays == 0 -> "Play any song to start tracking"
                    hideSongs -> "$artists unique artists · Private mode"
                    topSong != null -> "$artists artists · Top: ${topSong.title}"
                    else -> "$artists unique artists today"
                }

                for (id in appWidgetIds) {
                    val rv = RemoteViews(context.packageName, R.layout.widget_tunemind_amber).apply {
                        setTextViewText(R.id.widget_eyebrow, "TODAY'S MUSIC")
                        setTextViewText(R.id.widget_headline, headline)
                        setTextViewText(R.id.widget_subtitle, sub)
                        setTextViewText(R.id.widget_footer, "Updated ${formatNowTime()}")
                        setOnClickPendingIntent(R.id.widget_root, launchIntent(context, "stats"))
                    }
                    manager.updateAppWidget(id, rv)
                }
            } finally {
                pending.finish()
            }
        }
    }
}

/** Widget 2: Fresh and Resting (Vault counts + song approaching recovery). */
class FreshRestingWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray) {
        val pending = goAsync()
        widgetScope.launch {
            try {
                val hideSongs = RetentionFeatureFlags.isEnabled(context, RetentionFeatureFlags.KEY_WIDGET_HIDE_SENSITIVE_SONGS)
                val userId = runCatching {
                    TuneMindAuthSessionManager.getInstance(context).sessionFlow.value.userId
                }.getOrNull()?.takeIf { it.isNotBlank() } ?: "local_device_user"
                val states = runCatching {
                    TuneMindDatabase.getInstance(context).dopamineVaultDao().getStatesForUserSnapshot(userId)
                }.getOrDefault(emptyList())

                val freshCount = states.count { it.currentState.equals("FRESH", ignoreCase = true) }
                val resting = states.filter { it.currentState.equals("RESTING", ignoreCase = true) }
                val closest = resting.maxByOrNull { it.recoveryProgress }

                val headline = if (states.isEmpty()) "Vault warming up" else "$freshCount Fresh · ${resting.size} Resting"
                val sub = when {
                    closest == null -> "Your listening balance looks fresh"
                    hideSongs -> "1 song at ${(closest.recoveryProgress * 100).toInt()}% recovery"
                    else -> "Recovering: ${closest.title} (${(closest.recoveryProgress * 100).toInt()}%)"
                }

                for (id in appWidgetIds) {
                    val rv = RemoteViews(context.packageName, R.layout.widget_tunemind_amber).apply {
                        setTextViewText(R.id.widget_eyebrow, "FRESH & RESTING")
                        setTextViewText(R.id.widget_headline, headline)
                        setTextViewText(R.id.widget_subtitle, sub)
                        setTextViewText(R.id.widget_footer, "Dopamine Vault · ${formatNowTime()}")
                        setOnClickPendingIntent(R.id.widget_root, launchIntent(context, "vault"))
                    }
                    manager.updateAppWidget(id, rv)
                }
            } finally {
                pending.finish()
            }
        }
    }
}

/** Widget 3: Sunday Wrap (countdown, reporting week, readiness, weekly highlight). */
class SundayWrapWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray) {
        val pending = goAsync()
        widgetScope.launch {
            try {
                val zone = ZoneId.systemDefault()
                val today = LocalDate.now(zone)
                val nextSunday = today.with(TemporalAdjusters.next(DayOfWeek.SUNDAY))
                val daysUntil = if (today.dayOfWeek == DayOfWeek.SUNDAY) 0 else ChronoUnit.DAYS.between(today, nextSunday).toInt()
                val weekPeriod = WrapPeriodResolver.resolveLatestCompletedSundayWrap(zoneId = zone)

                val weekStartMs = today.minusDays(6).atStartOfDay(zone).toInstant().toEpochMilli()
                val weekLogs = runCatching {
                    TuneMindDatabase.getInstance(context).crossAppLibraryDao().getPlayLogsOnce(1000)
                }.getOrDefault(emptyList()).filter { !it.wasSkipped && it.playedAtMs >= weekStartMs }
                val weekMins = (weekLogs.sumOf { it.listenedMs } / 60_000L).toInt()

                val headline = if (daysUntil == 0) "Sunday Wrap is Ready!" else "$daysUntil day${if (daysUntil == 1) "" else "s"} to Sunday Wrap"
                val sub = if (weekLogs.isNotEmpty()) {
                    "${weekLogs.size} plays (${weekMins}m) tracked this week"
                } else {
                    "Reporting week: ${weekPeriod.dateRangeLabel}"
                }

                for (id in appWidgetIds) {
                    val rv = RemoteViews(context.packageName, R.layout.widget_tunemind_amber).apply {
                        setTextViewText(R.id.widget_eyebrow, "TUNEMIND SUNDAYS")
                        setTextViewText(R.id.widget_headline, headline)
                        setTextViewText(R.id.widget_subtitle, sub)
                        setTextViewText(R.id.widget_footer, "Tap to open Wrap · Free")
                        setOnClickPendingIntent(R.id.widget_root, launchIntent(context, "wrap"))
                    }
                    manager.updateAppWidget(id, rv)
                }
            } finally {
                pending.finish()
            }
        }
    }
}
