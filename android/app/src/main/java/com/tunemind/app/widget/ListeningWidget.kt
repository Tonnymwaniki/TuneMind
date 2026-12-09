package com.tunemind.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.tunemind.app.MainActivity
import com.tunemind.app.R
import com.tunemind.app.data.auth.TuneMindAccountStorage
import com.tunemind.app.data.auth.TuneMindAuthSessionManager
import com.tunemind.app.data.local.TuneMindDatabase
import com.tunemind.app.domain.memory.ListeningRange
import com.tunemind.app.domain.memory.ListeningReviewRepository
import com.tunemind.app.ui.screens.studioDuration
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

enum class ListeningWidgetType(val label: String) {
    TOP_SONG("Top song"), TOP_ARTIST("Top artist"), PLAYBACK("Playback time"),
    STREAK("Listening streak"), CHART("Activity chart"), FRESH("Fresh songs")
}

class ListeningWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                update(context, manager, ids)
            } finally {
                pending.finish()
            }
        }
    }

    override fun onDisabled(context: Context) {
        synchronized(renderLock) { preferences(context).edit().clear().apply() }
    }

    companion object {
        private const val OWNER = "owner"
        private const val TYPE = "type"
        private val renderLock = Any()

        private fun preferences(context: Context) = context.getSharedPreferences("tunemind_listening_widget", Context.MODE_PRIVATE)
        private fun component(context: Context) = ComponentName(context, ListeningWidget::class.java)

        fun requestPin(context: Context, type: ListeningWidgetType): Boolean {
            val manager = AppWidgetManager.getInstance(context)
            val component = component(context)
            synchronized(renderLock) {
                val owner = TuneMindAccountStorage.resolveActivePartitionKey(context)
                preferences(context).edit().putString(OWNER, owner).putString(TYPE, type.name).apply()
            }
            val ids = manager.getAppWidgetIds(component)
            if (ids.isNotEmpty()) {
                context.sendBroadcast(Intent(context, ListeningWidget::class.java).apply {
                    action = AppWidgetManager.ACTION_APPWIDGET_UPDATE
                    putExtra(AppWidgetManager.EXTRA_APPWIDGET_IDS, ids)
                })
                return true
            }
            return manager.isRequestPinAppWidgetSupported && manager.requestPinAppWidget(component, null, null)
        }

        fun hideForAccountChange(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(component(context))
            synchronized(renderLock) {
                if (ids.isNotEmpty()) manager.updateAppWidget(ids, views(context, null, "Open TuneMind to enable this widget."))
            }
        }

        private suspend fun update(context: Context, manager: AppWidgetManager, ids: IntArray) {
            val prefs = preferences(context)
            val owner = TuneMindAccountStorage.resolveActivePartitionKey(context)
            val type = ListeningWidgetType.entries.firstOrNull { it.name == prefs.getString(TYPE, null) }
            if (type == null || owner != prefs.getString(OWNER, null)) {
                manager.updateAppWidget(ids, views(context, null, "Open TuneMind to enable this widget."))
                return
            }
            val database = TuneMindDatabase.getInstance(context)
            val name = TuneMindAccountStorage.resolveDatabaseName(context)
            if (database.openHelper.databaseName != name || owner != TuneMindAccountStorage.resolveActivePartitionKey(context)) return
            val zone = ZoneId.systemDefault()
            val today = LocalDate.now(zone)
            val range = ListeningRange.of(today.minusDays(6), today, zone, Instant.now())
            val repo = ListeningReviewRepository(database.listeningHistoryDao(), zone)
            val body = runCatching {
                when (type) {
                    ListeningWidgetType.TOP_SONG, ListeningWidgetType.TOP_ARTIST -> {
                        val dimension = if (type == ListeningWidgetType.TOP_SONG) "songs" else "artists"
                        repo.ranks(range, "", dimension, false, limit = 1).firstOrNull()?.let {
                            "${it.title} · ${it.plays} plays"
                        } ?: "No plays in the last 7 days"
                    }
                    ListeningWidgetType.PLAYBACK -> {
                        val stats = repo.review(range, "")
                        if (stats.knownDuration > 0) "${studioDuration(stats.playbackMs)} estimated · 7 days" else "No playback time recorded"
                    }
                    ListeningWidgetType.STREAK -> {
                        val stats = repo.review(range, "")
                        "${stats.longestStreak} consecutive days · last 7 days"
                    }
                    ListeningWidgetType.CHART -> {
                        val stats = repo.review(range, "")
                        val days = (6L downTo 0).map { stats.days[today.minusDays(it)]?.plays ?: 0 }
                        if (days.sum() == 0) "No plays in the last 7 days" else {
                            val highest = days.maxOrNull() ?: 1
                            val ticks = "▁▂▃▄▅▆▇█"
                            "${days.joinToString(" ") { ticks[(it * 7 / highest)].toString() }}   ${days.sum()} plays"
                        }
                    }
                    ListeningWidgetType.FRESH -> {
                        val user = TuneMindAuthSessionManager.getInstance(context).sessionFlow.value.userId
                        val count = database.dopamineVaultDao().getStatesForUserSnapshot(user).count { it.currentState == "FRESH" }
                        "$count Fresh songs"
                    }
                }
            }.getOrDefault("Open TuneMind to refresh")
            synchronized(renderLock) {
                if (owner != TuneMindAccountStorage.resolveActivePartitionKey(context) ||
                    owner != prefs.getString(OWNER, null) || type.name != prefs.getString(TYPE, null)) return
                manager.updateAppWidget(ids, views(context, type.label, body))
            }
        }

        private fun views(context: Context, title: String?, body: String): RemoteViews =
            RemoteViews(context.packageName, R.layout.listening_home_widget).apply {
                setTextViewText(R.id.listening_widget_title, title ?: "TuneMind")
                setTextViewText(R.id.listening_widget_value, body)
                setOnClickPendingIntent(R.id.listening_widget_layout, PendingIntent.getActivity(
                    context, 0, Intent(context, MainActivity::class.java),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                ))
            }
    }
}
