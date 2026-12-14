package com.tunemind.app.domain.voice

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.tunemind.app.data.local.TuneMindDatabase
import com.tunemind.app.data.local.TuneMindPlaylistEntity
import com.tunemind.app.data.local.TuneMindPlaylistTrackEntity
import com.tunemind.app.domain.wrap.WrapPeriodType
import com.tunemind.app.domain.wrap.WrapRepository
import com.tunemind.app.provider.MusicProviderRegistry
import com.tunemind.app.provider.SpotifyMusicProvider
import com.tunemind.app.provider.TuneMindInAppPlayer
import com.tunemind.app.service.TuneMindListenerService
import com.tunemind.app.util.PermissionUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.UUID

internal class TuneMindDeviceVoiceTools(private val context: Context) {
    data class Result(val status: String, val facts: JSONObject = JSONObject())

    suspend fun execute(name: String, args: JSONObject): Result = when (name) {
        "read_device_status" -> readDeviceStatus()
        "read_now_playing" -> withContext(Dispatchers.Main.immediate) { readNowPlaying() }
        "read_local_listening_stats" -> readLocalListeningStats(args)
        "read_playlists" -> readPlaylists(args)
        "create_playlist" -> createPlaylist(args)
        "add_to_playlist" -> addToPlaylist(args)
        "read_device_context" -> readDeviceContext()
        "read_phone_playback" -> withContext(Dispatchers.Main.immediate) { readPlayback() }
        "control_phone_audio" -> withContext(Dispatchers.Main.immediate) { controlPlayback(args) }
        "control_queue" -> controlQueue(args)
        "open_spotify" -> withContext(Dispatchers.Main.immediate) { openSpotify(args) }
        "read_fresh_and_resting" -> readFreshAndResting(args)
        "read_daily_insights_and_streaks" -> readDailyInsightsAndStreaks()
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

    private suspend fun readLocalListeningStats(args: JSONObject): Result = withContext(Dispatchers.IO) {
        val scope = args.optString("scope", "all_time").trim().lowercase()
        val dao = TuneMindDatabase.getInstance(context).crossAppLibraryDao()
        if (scope == "all_time" || scope.isBlank()) {
            val allTracks = runCatching { dao.getAllLibraryTracksOnce() }.getOrDefault(emptyList())
                .filter { it.playCount > 0 || it.totalListenedMs > 0L }
            if (allTracks.isEmpty()) return@withContext Result("missing")
            val sortedSongs = allTracks.sortedWith(
                compareByDescending<com.tunemind.app.data.local.CrossAppTrackEntity> { it.playCount }
                    .thenByDescending { it.totalListenedMs }
            )
            val totalPlays = allTracks.sumOf { it.playCount }
            val totalMinutes = (allTracks.sumOf { it.totalListenedMs.coerceAtLeast(0L) } / 60_000L).toInt()
            val topArtist = allTracks
                .filter { it.artist.isNotBlank() && !it.artist.equals("Unknown Artist", true) }
                .groupBy { it.artist.trim().lowercase() }
                .maxByOrNull { (_, rows) -> rows.sumOf { it.playCount } }
                ?.value?.firstOrNull()?.artist.orEmpty()
            val topSong = sortedSongs.first()
            val items = JSONArray(sortedSongs.take(8).map { track ->
                JSONObject()
                    .put("title", track.title.take(180))
                    .put("artist", track.artist.take(120))
                    .put("plays", track.playCount)
                    .put("minutes", (track.totalListenedMs / 60_000L).toInt())
            })
            return@withContext Result("found", JSONObject()
                .put("period", "all_time")
                .put("plays", totalPlays)
                .put("minutes", totalMinutes)
                .put("unique_songs", allTracks.size)
                .put("top_song", topSong.title.take(180))
                .put("top_artist", topArtist.ifBlank { topSong.artist.take(120) })
                .put("items", items))
        }

        val logs = runCatching { dao.getPlayLogsOnce(500) }.getOrDefault(emptyList()).filter { !it.wasSkipped }
        if (logs.isEmpty()) return@withContext Result("missing")
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val cutoff = when (scope) {
            "today" -> today
            "last_7_days" -> today.minusDays(6)
            else -> today.minusDays(29)
        }
        val filtered = logs.filter { !Instant.ofEpochMilli(it.playedAtMs).atZone(zone).toLocalDate().isBefore(cutoff) }
        if (filtered.isEmpty()) return@withContext Result("missing")
        val grouped = filtered.groupBy { "${it.title.trim().lowercase()}:::${it.artist.trim().lowercase()}" }
            .values.sortedByDescending { it.size }
        val topGroup = grouped.first()
        val topArtist = filtered
            .filter { it.artist.isNotBlank() && !it.artist.equals("Unknown Artist", true) }
            .groupBy { it.artist.trim().lowercase() }
            .maxByOrNull { it.value.size }?.value?.firstOrNull()?.artist.orEmpty()
        val items = JSONArray(grouped.take(8).map { group ->
            val first = group.first()
            JSONObject()
                .put("title", first.title.take(180))
                .put("artist", first.artist.take(120))
                .put("plays", group.size)
                .put("minutes", (group.sumOf { it.listenedMs.coerceAtLeast(0L) } / 60_000L).toInt())
        })
        Result("found", JSONObject()
            .put("period", scope)
            .put("plays", filtered.size)
            .put("minutes", (filtered.sumOf { it.listenedMs.coerceAtLeast(0L) } / 60_000L).toInt())
            .put("unique_songs", grouped.size)
            .put("top_song", topGroup.first().title.take(180))
            .put("top_artist", topArtist.ifBlank { topGroup.first().artist.take(120) })
            .put("items", items))
    }

    private suspend fun readPlaylists(args: JSONObject): Result = withContext(Dispatchers.IO) {
        val dao = TuneMindDatabase.getInstance(context).tuneMindPlaylistDao()
        val playlists = runCatching { dao.getAllPlaylistsOnce() }.getOrDefault(emptyList())
        if (playlists.isEmpty()) return@withContext Result("missing", JSONObject().put("playlist_count", 0))
        val queryName = args.optString("name").trim()
        if (queryName.isNotBlank()) {
            val matched = playlists.firstOrNull { it.name.equals(queryName, ignoreCase = true) }
                ?: playlists.firstOrNull { it.name.contains(queryName, ignoreCase = true) }
                ?: return@withContext Result("missing", JSONObject().put("playlist_count", playlists.size))
            val tracks = runCatching { dao.getTracksForPlaylistOnce(matched.playlistId) }.getOrDefault(emptyList())
            val items = JSONArray(tracks.take(8).map { t ->
                JSONObject()
                    .put("title", t.title.take(180))
                    .put("artist", t.artist.take(120))
                    .put("source", t.sourcePlayer.take(60))
            })
            return@withContext Result("found", JSONObject()
                .put("playlist_name", matched.name.take(120))
                .put("description", matched.description.take(180))
                .put("track_count", tracks.size)
                .put("items", items))
        }
        val allTracks = runCatching { dao.getAllPlaylistTracksOnce() }.getOrDefault(emptyList())
        val countsById = allTracks.groupingBy { it.playlistId }.eachCount()
        val items = JSONArray(playlists.take(8).map { p ->
            JSONObject()
                .put("name", p.name.take(120))
                .put("track_count", countsById[p.playlistId] ?: 0)
                .put("description", p.description.take(120))
        })
        Result("found", JSONObject()
            .put("playlist_count", playlists.size)
            .put("items", items))
    }

    private suspend fun createPlaylist(args: JSONObject): Result = withContext(Dispatchers.IO) {
        val name = args.optString("name").trim().take(120)
        if (name.isBlank()) return@withContext Result("invalid_request")
        val description = args.optString("description").trim().take(240)
        val dao = TuneMindDatabase.getInstance(context).tuneMindPlaylistDao()
        val now = System.currentTimeMillis()
        val playlistId = UUID.randomUUID().toString()
        val entity = TuneMindPlaylistEntity(
            playlistId = playlistId,
            name = name,
            description = description,
            moodOrAudience = "Voice AI",
            createdAtMs = now,
            updatedAtMs = now
        )
        dao.upsertPlaylist(entity)
        val entries = buildPlaylistTrackEntries(playlistId, args.optJSONArray("tracks"), startIndex = 0)
        if (entries.isNotEmpty()) dao.upsertPlaylistTracks(entries)
        Result("applied", JSONObject()
            .put("playlist_name", name)
            .put("track_count", entries.size))
    }

    private suspend fun addToPlaylist(args: JSONObject): Result = withContext(Dispatchers.IO) {
        val targetName = args.optString("playlist_name").trim().take(120)
        val tracksJson = args.optJSONArray("tracks")
        if (targetName.isBlank() || tracksJson == null || tracksJson.length() == 0) {
            return@withContext Result("invalid_request")
        }
        val dao = TuneMindDatabase.getInstance(context).tuneMindPlaylistDao()
        val playlists = runCatching { dao.getAllPlaylistsOnce() }.getOrDefault(emptyList())
        val now = System.currentTimeMillis()
        val existing = playlists.firstOrNull { it.name.equals(targetName, ignoreCase = true) }
            ?: playlists.firstOrNull { it.name.contains(targetName, ignoreCase = true) }
        val playlist = existing ?: TuneMindPlaylistEntity(
            playlistId = UUID.randomUUID().toString(),
            name = targetName,
            description = "",
            moodOrAudience = "Voice AI",
            createdAtMs = now,
            updatedAtMs = now
        ).also { dao.upsertPlaylist(it) }
        val currentTracks = runCatching { dao.getTracksForPlaylistOnce(playlist.playlistId) }.getOrDefault(emptyList())
        val newEntries = buildPlaylistTrackEntries(playlist.playlistId, tracksJson, startIndex = currentTracks.size)
        if (newEntries.isEmpty()) return@withContext Result("invalid_request")
        dao.upsertPlaylistTracks(newEntries)
        dao.touchPlaylist(playlist.playlistId, now)
        Result("applied", JSONObject()
            .put("playlist_name", playlist.name)
            .put("track_count", currentTracks.size + newEntries.size))
    }

    private fun buildPlaylistTrackEntries(
        playlistId: String,
        tracksJson: JSONArray?,
        startIndex: Int
    ): List<TuneMindPlaylistTrackEntity> {
        if (tracksJson == null || tracksJson.length() == 0) return emptyList()
        val now = System.currentTimeMillis()
        val localFiles = if (PermissionUtils.hasAudioStoragePermission(context)) {
            runCatching { TuneMindInAppPlayer.queryLocalAudioLibrary(context, limit = 200) }.getOrDefault(emptyList())
        } else emptyList()
        val entries = mutableListOf<TuneMindPlaylistTrackEntity>()
        val cap = minOf(tracksJson.length(), 25)
        for (i in 0 until cap) {
            val item = tracksJson.optJSONObject(i) ?: continue
            val title = item.optString("title").trim().take(180)
            if (title.isBlank()) continue
            val artist = item.optString("artist").trim().take(120)
            val localMatch = localFiles.firstOrNull {
                it.title.equals(title, ignoreCase = true) &&
                    (artist.isBlank() || it.artist.contains(artist, ignoreCase = true))
            }
            entries.add(
                TuneMindPlaylistTrackEntity(
                    entryId = UUID.randomUUID().toString(),
                    playlistId = playlistId,
                    title = localMatch?.title ?: title,
                    artist = localMatch?.artist?.ifBlank { artist } ?: artist,
                    externalUri = localMatch?.contentUri?.toString().orEmpty(),
                    trackId = "",
                    sourcePlayer = if (localMatch != null) "phone_audio" else "tunemind_voice",
                    positionIndex = startIndex + entries.size,
                    addedAtMs = now + entries.size
                )
            )
        }
        return entries
    }

    private fun readNowPlaying(): Result {
        if (isPhoneAudio()) {
            return Result("found", JSONObject()
                .put("source", "Phone Audio")
                .put("title", TuneMindInAppPlayer.currentTitleFlow.value.orEmpty())
                .put("artist", TuneMindInAppPlayer.currentArtistFlow.value.orEmpty())
                .put("state", if (TuneMindInAppPlayer.isPlaying()) "playing" else "paused")
                .put("duration_seconds", TuneMindInAppPlayer.durationMsFlow.value / 1000)
                .put("position_seconds", TuneMindInAppPlayer.positionMsFlow.value / 1000))
        }
        val snap = TuneMindListenerService.latestSnapshot
        if (snap != null && !snap.isAdvertisement && snap.title.isNotBlank()) {
            val sourceLabel = when {
                snap.packageName.contains("spotify", true) -> "Spotify"
                snap.packageName.contains("youtube.music", true) -> "YouTube Music"
                snap.packageName.contains("apple", true) -> "Apple Music"
                snap.packageName.contains("audiomack", true) -> "Audiomack"
                snap.packageName.contains("boomplay", true) -> "Boomplay"
                else -> snap.packageName.substringAfterLast('.').ifBlank { "Music Player" }
            }
            val facts = JSONObject()
                .put("source", sourceLabel)
                .put("title", snap.title)
                .put("artist", snap.artist)
                .put("state", if (snap.isPlaying) "playing" else "paused")
                .put("duration_seconds", snap.durationMs / 1000)
                .put("position_seconds", snap.positionMs / 1000)
            if (!snap.album.isNullOrBlank()) facts.put("album", snap.album)
            return Result("found", facts)
        }
        return Result("missing", JSONObject().put("state", "idle"))
    }

    private suspend fun controlQueue(args: JSONObject): Result {
        if (!PermissionUtils.hasAudioStoragePermission(context)) {
            return Result("unavailable")
        }
        val action = args.optString("action").trim().lowercase()
        if (action !in setOf("next", "previous", "shuffle")) return Result("invalid_request")
        val library = withContext(Dispatchers.IO) {
            TuneMindInAppPlayer.queryLocalAudioLibrary(context, limit = 200)
        }
        if (library.isEmpty()) return Result("missing")
        val currentUri = TuneMindInAppPlayer.currentUriFlow.value
        val currentIndex = library.indexOfFirst { it.contentUri.toString() == currentUri }
        val target = when (action) {
            "next" -> library[if (currentIndex >= 0) (currentIndex + 1) % library.size else 0]
            "previous" -> library[if (currentIndex >= 0) (currentIndex - 1 + library.size) % library.size else 0]
            else -> library.filterNot { it.contentUri.toString() == currentUri }.ifEmpty { library }.random()
        }
        val started = withContext(Dispatchers.Main.immediate) {
            TuneMindInAppPlayer.playLocalUri(
                context, target.contentUri, target.title, target.artist, target.album, target.durationMs
            ) && TuneMindInAppPlayer.isPlaying()
        }
        return Result(
            if (started) "applied" else "unavailable",
            JSONObject()
                .put("action", action)
                .put("title", target.title.take(180))
                .put("artist", target.artist.take(120))
                .put("state", if (started) "playing" else "stopped")
        )
    }

    private suspend fun readFreshAndResting(args: JSONObject): Result = withContext(Dispatchers.IO) {
        val filter = args.optString("filter", "all").trim().lowercase()
        val tracks = runCatching {
            TuneMindDatabase.getInstance(context).crossAppLibraryDao().getAllLibraryTracksOnce()
        }.getOrDefault(emptyList())
        if (tracks.isEmpty()) return@withContext Result("missing")
        val resting = tracks.filter { it.isInVault }.sortedByDescending { it.lastPlayedAtMs }
        val fresh = tracks.filter { !it.isInVault && it.playCount > 0 }.sortedByDescending { it.lastPlayedAtMs }
        val selected = when (filter) {
            "resting" -> resting.take(8)
            "fresh" -> fresh.take(8)
            else -> (resting.take(4) + fresh.take(4))
        }
        val items = JSONArray(selected.map { track ->
            JSONObject()
                .put("title", track.title.take(180))
                .put("artist", track.artist.take(120))
                .put("plays", track.playCount)
                .put("state", if (track.isInVault) "resting" else "fresh")
        })
        Result("found", JSONObject()
            .put("resting_count", resting.size)
            .put("fresh_count", fresh.size)
            .put("items", items))
    }

    private suspend fun readDailyInsightsAndStreaks(): Result = withContext(Dispatchers.IO) {
        val logs = runCatching {
            TuneMindDatabase.getInstance(context).crossAppLibraryDao().getPlayLogsOnce(500)
        }.getOrDefault(emptyList()).filter { !it.wasSkipped }
        if (logs.isEmpty()) return@withContext Result("missing")
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val byDay = logs.groupBy { Instant.ofEpochMilli(it.playedAtMs).atZone(zone).toLocalDate() }
        var streak = 0
        var cursor = if (byDay.containsKey(today)) today else today.minusDays(1)
        while (byDay.containsKey(cursor)) {
            streak++
            cursor = cursor.minusDays(1)
        }
        val todayLogs = byDay[today].orEmpty()
        val minutesToday = (todayLogs.sumOf { it.listenedMs.coerceAtLeast(0L) } / 60_000L).toInt()
        val uniqueArtistsToday = todayLogs.map { it.artist.trim().lowercase() }.filter { it.isNotBlank() }.toSet().size
        val weekCutoff = today.minusDays(6)
        val weekLogs = logs.filter { !Instant.ofEpochMilli(it.playedAtMs).atZone(zone).toLocalDate().isBefore(weekCutoff) }
        val topSource = todayLogs.ifEmpty { weekLogs }
        val topTrack = topSource.groupBy { "${it.title}:::${it.artist}" }.maxByOrNull { it.value.size }?.value?.firstOrNull()
        val facts = JSONObject()
            .put("streak_days", streak)
            .put("plays_today", todayLogs.size)
            .put("minutes_today", minutesToday)
            .put("unique_artists_today", uniqueArtistsToday)
            .put("plays_last_7_days", weekLogs.size)
        if (topTrack != null) {
            facts.put("top_song", topTrack.title.take(180)).put("top_artist", topTrack.artist.take(120))
        }
        Result("found", facts)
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
