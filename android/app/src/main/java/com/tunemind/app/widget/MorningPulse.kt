package com.tunemind.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.*
import android.os.Bundle
import android.widget.RemoteViews
import androidx.compose.ui.graphics.toArgb
import androidx.work.*
import com.tunemind.app.MainActivity
import com.tunemind.app.R
import com.tunemind.app.data.auth.TuneMindAccountStorage
import com.tunemind.app.domain.retention.RetentionFeatureFlags
import com.tunemind.app.ui.theme.AdaptiveThemeEngine
import com.tunemind.app.ui.theme.ThemePreferencesRepository
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.*
import java.util.concurrent.TimeUnit

class MorningPulse : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = refresh(context)
    override fun onAppWidgetOptionsChanged(context: Context, manager: AppWidgetManager, id: Int, options: Bundle) = refresh(context)
    override fun onDisabled(context: Context) {
        WorkManager.getInstance(context).cancelAllWorkByTag(TAG)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action in listOf(Intent.ACTION_TIMEZONE_CHANGED, Intent.ACTION_TIME_CHANGED, Intent.ACTION_BOOT_COMPLETED)) {
            refresh(context)
        }
    }

    companion object {
        const val EXTRA = "tunemind_morning_pulse"
        const val TAG = "tunemind.pulse"
        private val lock = Any()
        private var revision = 0
        private fun ids(context: Context) = AppWidgetManager.getInstance(context).getAppWidgetIds(ComponentName(context, MorningPulse::class.java))
        fun pinned(context: Context) = ids(context).isNotEmpty()
        fun pin(context: Context): Boolean = runCatching {
            val manager = AppWidgetManager.getInstance(context)
            manager.isRequestPinAppWidgetSupported && manager.requestPinAppWidget(ComponentName(context, MorningPulse::class.java), null, null)
        }.getOrDefault(false)

        fun refresh(context: Context) {
            if (!pinned(context)) return
            val request = OneTimeWorkRequestBuilder<PulseWorker>().addTag(TAG).build()
            WorkManager.getInstance(context).enqueueUniqueWork("$TAG.refresh", ExistingWorkPolicy.REPLACE, request)
        }

        fun clear(context: Context) = synchronized(lock) {
            revision++
            val manager = AppWidgetManager.getInstance(context)
            for (id in ids(context)) {
                val view = RemoteViews(context.packageName, R.layout.morning_pulse)
                // Launchers can reapply a layout to the previous account's existing view.
                view.setTextViewText(R.id.pulse_label, "TuneMind Pulse")
                view.setTextViewText(R.id.pulse_title, "Open TuneMind")
                view.setTextViewText(R.id.pulse_detail, "Your morning recap")
                view.setImageViewResource(R.id.pulse_graphic, 0)
                view.setImageViewResource(R.id.pulse_background, R.drawable.bg_tunemind_amber_widget)
                view.setTextColor(R.id.pulse_label, android.graphics.Color.WHITE)
                view.setTextColor(R.id.pulse_title, android.graphics.Color.WHITE)
                view.setTextColor(R.id.pulse_detail, android.graphics.Color.WHITE)
                view.setOnClickPendingIntent(R.id.pulse_root, launch(context, id, "home"))
                manager.updateAppWidget(id, view)
            }
        }

        private fun launch(context: Context, id: Int, route: String): PendingIntent {
            val intent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
                putExtra(EXTRA, route)
            }
            return PendingIntent.getActivity(context, id, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        }

        internal suspend fun render(context: Context) {
            val token = synchronized(lock) { revision }
            val owner = TuneMindAccountStorage.resolveActivePartitionKey(context)
            if (owner == TuneMindAccountStorage.SIGNED_OUT_PARTITION) {
                clear(context)
                return
            }
            val now = ZonedDateTime.now()
            val story = morningStory(context, now, true)
            val hide = RetentionFeatureFlags.isEnabled(context, RetentionFeatureFlags.KEY_WIDGET_HIDE_SENSITIVE_SONGS)
            val hidden = hide && (story.songKey != null || story.label == "Top artist")
            val art = if (hidden) null else loadWidgetArtwork(context, story.artwork)
            val theme = AdaptiveThemeEngine.composeTheme(ThemePreferencesRepository(context).loadPreferences(),
                trackTitle = if (hidden) null else story.title.takeIf { story.songKey != null })
            val colors = WidgetColors(theme.primaryBackground.toArgb(), theme.primaryAccent.toArgb()).withArt(art)
            val manager = AppWidgetManager.getInstance(context)
            val background = colors.background()
            val graphic = colors.graphic(story, art)
            synchronized(lock) {
                if (revision != token || owner != TuneMindAccountStorage.resolveActivePartitionKey(context)) return
                for (id in ids(context)) {
                    val width = manager.getAppWidgetOptions(id).getInt(AppWidgetManager.OPTION_APPWIDGET_MIN_WIDTH)
                    val layout = if (width in 1..205) R.layout.morning_pulse_small else R.layout.morning_pulse
                    val view = RemoteViews(context.packageName, layout).apply {
                        setImageViewBitmap(R.id.pulse_background, background)
                        setImageViewBitmap(R.id.pulse_graphic, graphic)
                        setTextViewText(R.id.pulse_label, "Pulse  /  ${story.label}")
                        setTextViewText(R.id.pulse_title, if (hidden) "Tap to reveal" else story.title)
                        setTextViewText(R.id.pulse_detail, story.detail)
                        setTextColor(R.id.pulse_label, colors.muted)
                        setTextColor(R.id.pulse_title, colors.ink)
                        setTextColor(R.id.pulse_detail, colors.muted)
                        val target = if (story.route in listOf("activity", "week", "songs", "artists")) {
                            "${story.route}@${pulseDay(now).minusDays(1)}"
                        } else story.route
                        setOnClickPendingIntent(R.id.pulse_root, launch(context, id, target))
                    }
                    manager.updateAppWidget(id, view)
                }
            }
        }
    }
}

class PulseWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = mutex.withLock {
        val context = applicationContext
        if (!MorningPulse.pinned(context)) return@withLock Result.success()
        val now = ZonedDateTime.now()
        val next = nextPulse(now)
        val request = OneTimeWorkRequestBuilder<PulseWorker>()
            .setInitialDelay(Duration.between(now, next).toMillis(), TimeUnit.MILLISECONDS)
            .addTag(MorningPulse.TAG).build()
        // A unique name per morning avoids replacing the worker that is currently running.
        WorkManager.getInstance(context).enqueueUniqueWork("${MorningPulse.TAG}.${next.toEpochSecond()}", ExistingWorkPolicy.KEEP, request)
        try {
            MorningPulse.render(context)
            Result.success()
        } catch (cancel: kotlinx.coroutines.CancellationException) {
            throw cancel
        } catch (_: Exception) {
            MorningPulse.clear(context)
            if (runAttemptCount < 3) Result.retry() else Result.failure()
        }
    }
    companion object { private val mutex = Mutex() }
}
