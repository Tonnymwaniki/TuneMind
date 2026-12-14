package com.tunemind.app.domain.voice

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.tunemind.app.domain.wrap.WrapPeriodType
import com.tunemind.app.domain.wrap.WrapRepository
import com.tunemind.app.provider.MusicProviderRegistry
import com.tunemind.app.provider.SpotifyMusicProvider
import com.tunemind.app.provider.TuneMindInAppPlayer
import com.tunemind.app.util.PermissionUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

internal class TuneMindDeviceVoiceTools(private val context: Context) {
    data class Result(val status: String, val facts: JSONObject = JSONObject())

    suspend fun execute(name: String, args: JSONObject): Result = when (name) {
        "read_device_status" -> readDeviceStatus()
        "read_device_context" -> readDeviceContext()
        "read_phone_playback" -> withContext(Dispatchers.Main.immediate) { readPlayback() }
        "control_phone_audio" -> withContext(Dispatchers.Main.immediate) { controlPlayback(args) }
        "open_spotify" -> withContext(Dispatchers.Main.immediate) { openSpotify(args) }
        "read_archived_wrap" -> readArchivedWrap(args)
        else -> Result("invalid_request")
    }

    private fun readDeviceContext(): Result {
        val providers = MusicProviderRegistry.getInstance(context)
        return Result("found", JSONObject()
            .put("preferred_provider", providers.getProvider(providers.getPreferredProviderId()).displayName)
            .put("phone_audio_permission", PermissionUtils.hasAudioStoragePermission(context))
            .put("tracking_permission", PermissionUtils.hasNotificationListenerPermission(context))
            .put("items", JSONArray(providers.getInstalledProviders().take(8)
                .map { JSONObject().put("name", it.displayName) })))
    }

    private suspend fun readDeviceStatus(): Result {
        val facts = readDeviceContext().facts
        val playback = withContext(Dispatchers.Main.immediate) { readPlayback() }
        if (playback.status == "found") {
            for (key in listOf("title", "artist", "state", "duration_seconds", "position_seconds")) {
                if (playback.facts.has(key)) facts.put(key, playback.facts.get(key))
            }
        } else {
            facts.put("state", "idle")
        }
        return Result("found", facts)
    }

    private fun openSpotify(args: JSONObject): Result {
        val query = args.optString("query").trim().take(180)
        val pkg = SpotifyMusicProvider.SPOTIFY_PACKAGE
        val intent = if (query.isBlank()) {
            context.packageManager.getLaunchIntentForPackage(pkg)
        } else {
            Intent(Intent.ACTION_VIEW, Uri.parse("spotify:search:${Uri.encode(query)}")).setPackage(pkg)
        }
        if (intent == null) {
            return Result("unavailable", JSONObject().put("opened", false).put("query", query))
        }
        val opened = runCatching {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.isSuccess
        return Result(
            if (opened) "applied" else "unavailable",
            JSONObject().put("opened", opened).put("query", query)
        )
    }

    private fun isPhoneAudio(): Boolean = TuneMindInAppPlayer.hasActiveTrack() &&
        TuneMindInAppPlayer.currentUriFlow.value?.startsWith("content://media/") == true

    private fun readPlayback(): Result {
        if (!isPhoneAudio()) return Result("missing")
        return Result("found", JSONObject()
            .put("title", TuneMindInAppPlayer.currentTitleFlow.value.orEmpty())
            .put("artist", TuneMindInAppPlayer.currentArtistFlow.value.orEmpty())
            .put("state", if (TuneMindInAppPlayer.isPlaying()) "playing" else "paused")
            .put("duration_seconds", TuneMindInAppPlayer.durationMsFlow.value / 1000)
            .put("position_seconds", TuneMindInAppPlayer.positionMsFlow.value / 1000))
    }

    private fun controlPlayback(args: JSONObject): Result {
        if (!isPhoneAudio()) return Result("missing")
        val action = args.optString("action")
        val applied = when (action) {
            "pause" -> !TuneMindInAppPlayer.isPlaying() ||
                (TuneMindInAppPlayer.pause() && !TuneMindInAppPlayer.isPlaying())
            "resume" -> TuneMindInAppPlayer.isPlaying() ||
                (TuneMindInAppPlayer.resume() && TuneMindInAppPlayer.isPlaying())
            "stop" -> {
                TuneMindInAppPlayer.stop()
                !TuneMindInAppPlayer.hasActiveTrack()
            }
            "seek" -> {
                val seconds = args.optLong("position_seconds", -1)
                if (seconds !in 0..86400 || seconds * 1000 > TuneMindInAppPlayer.durationMsFlow.value) {
                    return Result("invalid_request")
                }
                TuneMindInAppPlayer.seekTo(seconds * 1000)
            }
            else -> return Result("invalid_request")
        }
        val facts = readPlayback().facts.put("action", action)
        if (applied && action == "stop") facts.put("state", "stopped")
        return Result(if (applied) "applied" else "unavailable", facts)
    }

    private suspend fun readArchivedWrap(args: JSONObject): Result {
        val type = args.optString("type").let { raw -> WrapPeriodType.entries.find { it.wireValue == raw } }
        val period = args.optString("period").trim().take(60)
        val wraps = WrapRepository(context).listArchivedWraps(type).map { it.payload }
            .filter { period.isEmpty() || it.period.periodKey.equals(period, true) ||
                it.period.label.contains(period, ignoreCase = true) }
            .sortedByDescending { it.period.endMs }
        if (wraps.isEmpty()) return Result("missing")
        if (args.optString("view", "list") == "list") {
            return Result("found", JSONObject().put("items", JSONArray(wraps.take(6).map {
                JSONObject().put("label", it.period.label).put("period", it.period.periodKey).put("type", it.period.type.wireValue)
            })))
        }
        val snapshot = wraps.first()
        val facts = JSONObject().put("label", snapshot.period.label).put("period", snapshot.period.periodKey)
        when (args.optString("view")) {
            "summary" -> facts.put("plays", snapshot.totalPlays).put("minutes", snapshot.totalMinutes)
                .put("unique_songs", snapshot.uniqueSongs).put("unique_artists", snapshot.uniqueArtists)
                .put("top_song", snapshot.topSongTitle.orEmpty()).put("top_artist", snapshot.topSongArtist.orEmpty())
            "insights" -> facts.put("items", JSONArray(snapshot.cards.filter { it.heroValue.isNotBlank() }.take(6)
                .map { JSONObject().put("headline", it.headline).put("value", it.heroValue).put("unit", it.heroUnit) }))
            "dna" -> {
                if (!snapshot.dna.sufficientEvidence) return Result("missing", facts)
                facts.put("name", snapshot.dna.archetype?.title.orEmpty()).put("plays", snapshot.dna.samplePlayCount)
                    .put("items", JSONArray(snapshot.dna.dimensionList().map { (label, value) ->
                        JSONObject().put("label", label).put("value", value)
                    }))
            }
            else -> return Result("invalid_request")
        }
        return Result("found", facts)
    }
}
