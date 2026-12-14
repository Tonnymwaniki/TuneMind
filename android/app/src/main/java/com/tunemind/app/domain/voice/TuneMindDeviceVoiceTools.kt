package com.tunemind.app.domain.voice

import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.MediaStore
import com.tunemind.app.data.auth.TuneMindAccountStorage
import com.tunemind.app.data.auth.TuneMindAuthSessionManager
import com.tunemind.app.data.local.TuneMindDatabase
import com.tunemind.app.data.local.TuneMindPlaylistEntity
import com.tunemind.app.data.local.TuneMindPlaylistTrackEntity
import com.tunemind.app.domain.vault.DopamineVaultEngine
import com.tunemind.app.domain.vault.VaultSongStateEntity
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
        "play_playlist" -> playPlaylist(args)
        "play_local_mix" -> playLocalMix(args)
        "manage_vault_song" -> manageVaultSong(args)
        "read_local_song_card" -> readLocalSongCard(args)
        "read_device_context" -> readDeviceContext()
        "read_phone_playback" -> withContext(Dispatchers.Main.immediate) { readPlayback() }
        "control_phone_audio" -> withContext(Dispatchers.Main.immediate) { controlPlayback(args) }
        "control_queue" -> controlQueue(args)
        "open_music_player" -> openMusicPlayer(args)
        "open_spotify" -> openMusicPlayer(
            if (args.has("player")) args else JSONObject(args.toString()).put("player", "Spotify")
        )
        "read_fresh_and_resting" -> readFreshAndResting(args)
        "read_daily_insights_and_streaks" -> readDailyInsightsAndStreaks()
        "read_archived_wrap" -> readArchivedWrap(args)
        else -> Result("invalid_request")
    }

    private fun readDeviceContext(): Result {
        val providers = MusicProviderRegistry.getInstance(context)
        val filtered = com.tunemind.app.ui.components.MusicPlayerUiHelper.filterMusicPlayers(
            context,
            providers.getInstalledProviders()
        )
        val preferred = com.tunemind.app.provider.ListeningJourneyPlayback.preferredProvider(context)
        return Result("found", JSONObject()
            .put("preferred_provider", com.tunemind.app.ui.components.MusicPlayerUiHelper.shortDisplayName(preferred))
            .put("phone_audio_permission", PermissionUtils.hasAudioStoragePermission(context))
            .put("tracking_permission", PermissionUtils.hasNotificationListenerPermission(context))
            .put("items", JSONArray(filtered.take(8)
                .map { JSONObject().put("name", com.tunemind.app.ui.components.MusicPlayerUiHelper.shortDisplayName(it)) })))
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
        val mergedTracks = mergeRequestedPlaylistTracks(args)
        val entries = buildPlaylistTrackEntries(playlistId, mergedTracks, startIndex = 0)
        if (entries.isNotEmpty()) dao.upsertPlaylistTracks(entries)
        Result("applied", JSONObject()
            .put("playlist_name", name)
            .put("track_count", entries.size))
    }

    private suspend fun addToPlaylist(args: JSONObject): Result = withContext(Dispatchers.IO) {
        val targetName = args.optString("playlist_name").trim().take(120)
        val mergedTracks = mergeRequestedPlaylistTracks(args)
        if (targetName.isBlank() || mergedTracks.length() == 0) {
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
        val newEntries = buildPlaylistTrackEntries(playlist.playlistId, mergedTracks, startIndex = currentTracks.size)
        if (newEntries.isEmpty()) return@withContext Result("invalid_request")
        dao.upsertPlaylistTracks(newEntries)
        dao.touchPlaylist(playlist.playlistId, now)
        Result("applied", JSONObject()
            .put("playlist_name", playlist.name)
            .put("track_count", currentTracks.size + newEntries.size))
    }

    private suspend fun mergeRequestedPlaylistTracks(args: JSONObject): JSONArray {
        val merged = JSONArray()
        val seen = HashSet<String>()
        fun append(title: String, artist: String) {
            val cleanTitle = title.trim().take(180)
            if (cleanTitle.isBlank()) return
            val cleanArtist = artist.trim().take(120)
            val key = "${cleanTitle.lowercase()}|${cleanArtist.lowercase()}"
            if (seen.add(key) && merged.length() < 25) {
                merged.put(JSONObject().put("title", cleanTitle).put("artist", cleanArtist))
            }
        }
        val explicit = args.optJSONArray("tracks")
        if (explicit != null) {
            for (i in 0 until minOf(explicit.length(), 25)) {
                val obj = explicit.optJSONObject(i)
                if (obj != null) {
                    append(obj.optString("title"), obj.optString("artist"))
                } else {
                    val raw = explicit.optString(i).trim()
                    if (raw.isNotBlank()) append(raw, "")
                }
            }
        }
        val populateFrom = args.optString("populate_from").trim().lowercase()
        val limit = args.optInt("limit", 10).coerceIn(1, 25)
        if (populateFrom.isNotBlank()) {
            when (populateFrom) {
                "top_songs_all_time", "top_songs_today", "top_songs_7d", "top_songs_30d" -> {
                    val scope = when (populateFrom) {
                        "top_songs_today" -> "today"
                        "top_songs_7d" -> "last_7_days"
                        "top_songs_30d" -> "last_30_days"
                        else -> "all_time"
                    }
                    val stats = readLocalListeningStats(JSONObject().put("scope", scope))
                    val items = stats.facts.optJSONArray("items")
                    if (items != null) {
                        for (i in 0 until minOf(items.length(), limit)) {
                            val item = items.optJSONObject(i) ?: continue
                            append(item.optString("title"), item.optString("artist"))
                        }
                    }
                }
                "fresh", "resting" -> {
                    val vault = readFreshAndResting(JSONObject().put("filter", populateFrom))
                    val items = vault.facts.optJSONArray("items")
                    if (items != null) {
                        for (i in 0 until minOf(items.length(), limit)) {
                            val item = items.optJSONObject(i) ?: continue
                            append(item.optString("title"), item.optString("artist"))
                        }
                    }
                }
            }
        }
        return merged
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
        // Respect active curated local mix / playlist queue first on next/previous
        if (action == "next" || action == "previous") {
            val queued = withContext(Dispatchers.Main.immediate) {
                if (action == "next") TuneMindInAppPlayer.playNextInQueue(context)
                else TuneMindInAppPlayer.playPreviousInQueue(context)
            }
            if (queued != null) {
                return Result(
                    "applied",
                    JSONObject()
                        .put("action", action)
                        .put("title", queued.title.take(180))
                        .put("artist", queued.artist.take(120))
                        .put("state", "playing")
                )
            }
        }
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

    private data class VaultVoiceTrack(
        val title: String,
        val artist: String,
        val state: String,
        val plays: Int,
        val freshnessPercent: Int,
        val recoveryPercent: Int,
        val statusLabel: String
    )

    private suspend fun readFreshAndResting(args: JSONObject): Result = withContext(Dispatchers.IO) {
        val filter = args.optString("filter", "all").trim().lowercase()
        val db = TuneMindDatabase.getInstance(context)
        val userId = runCatching {
            TuneMindAuthSessionManager.getInstance(context).sessionFlow.value.userId
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: "local_device_user"

        val roomStates = runCatching {
            val userRows = db.dopamineVaultDao().getStatesForUserSnapshot(userId)
            userRows.ifEmpty { db.dopamineVaultDao().getAllStatesSnapshot() }
        }.getOrDefault(emptyList())

        val restingList = mutableListOf<VaultVoiceTrack>()
        val freshList = mutableListOf<VaultVoiceTrack>()
        val seenKeys = HashSet<String>()
        fun normKey(title: String, artist: String) = DopamineVaultEngine.normalizeTrackKey(title, artist)
        fun isNoiseAd(title: String, artist: String): Boolean {
            val combined = "$title $artist".lowercase()
            return title.equals("Spotify", ignoreCase = true) ||
                combined.contains("advertisement") ||
                combined.contains("sponsored")
        }

        // 1. Authoritative Room vault_song_states (matches DopamineVaultScreen & FreshRestingWidget)
        // Recompute real-time exponential decay since lastCalculatedAtMs so recovery_percent is always live & accurate!
        val nowMs = System.currentTimeMillis()
        val cfg = DopamineVaultEngine.DEFAULT_CONFIG
        for (st in roomStates.filter { it.currentState.equals("RESTING", ignoreCase = true) }
            .sortedByDescending { it.recoveryProgress }) {
            if (st.title.isBlank() || isNoiseAd(st.title, st.artist) || !seenKeys.add(normKey(st.title, st.artist))) continue
            val elapsedDays = if (st.lastCalculatedAtMs > 0L && nowMs > st.lastCalculatedAtMs) {
                (nowMs - st.lastCalculatedAtMs).toDouble() / DopamineVaultEngine.DAY_MS.toDouble()
            } else 0.0
            val rate = st.recoveryRate.takeIf { it > 0.01f } ?: cfg.defaultRecoveryRateLambdaPerDay
            val liveExposure = (st.exposureLoad * kotlin.math.exp(-rate.toDouble() * elapsedDays)).toFloat().coerceAtLeast(0f)
            val liveFreshness = DopamineVaultEngine.computeFreshnessScore(liveExposure, cfg.eMax)
            val liveProgress = DopamineVaultEngine.computeRecoveryProgress(
                liveFreshness,
                DopamineVaultEngine.VaultSongState.RESTING,
                st.entryFreshnessScore.coerceIn(1, cfg.enterRestingFreshnessThreshold),
                cfg
            ).coerceAtLeast(st.recoveryProgress.coerceIn(0f, 1f))
            val pct = (liveProgress * 100f).toInt().coerceIn(0, 100)
            val liveLabel = DopamineVaultEngine.computeStatusLabel(
                DopamineVaultEngine.VaultSongState.RESTING, liveFreshness, liveProgress
            )
            restingList.add(
                VaultVoiceTrack(
                    title = st.title,
                    artist = st.artist,
                    state = "resting",
                    plays = st.recentListeningCount,
                    freshnessPercent = liveFreshness.coerceIn(0, 100),
                    recoveryPercent = pct,
                    statusLabel = "$liveLabel ($pct% recovered)"
                )
            )
        }

        // 2. Active legacy/manual SharedPreferences vault_items (same fallback DopamineVaultScreen merges)
        val rawVaultPrefs = runCatching {
            TuneMindAccountStorage.getUserPrefs(context, "tunemind_vault_prefs").getString("vault_items", null)
        }.getOrNull()
        if (!rawVaultPrefs.isNullOrBlank()) {
            runCatching {
                val arr = JSONArray(rawVaultPrefs)
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val title = obj.optString("title").trim()
                    val artist = obj.optString("artist", "Unknown Artist").trim()
                    if (title.isBlank() || !seenKeys.add(normKey(title, artist))) continue
                    val qAt = obj.optLong("quarantinedAtMs", nowMs)
                    val totalDays = obj.optDouble("totalDays", 3.5).toFloat().coerceIn(0.5f, 14f)
                    val satiety = obj.optInt("satietyScore", 82).coerceIn(40, 99)
                    val entryFresh = (100 - satiety).coerceIn(1, cfg.enterRestingFreshnessThreshold)
                    val entryExp = cfg.eMax * (1f - entryFresh / 100f)
                    val eExit = kotlin.math.max(0.05f, cfg.eMax * (1f - cfg.graduateToFreshFreshnessThreshold / 100f))
                    val lambda = (kotlin.math.ln(kotlin.math.max(eExit + 0.1f, entryExp) / eExit) / totalDays).coerceIn(0.08f, 1.5f)
                    val elapsedDays = (nowMs - qAt).coerceAtLeast(0L).toDouble() / DopamineVaultEngine.DAY_MS.toDouble()
                    val curExp = (entryExp * kotlin.math.exp(-lambda.toDouble() * elapsedDays)).toFloat()
                    val freshness = DopamineVaultEngine.computeFreshnessScore(curExp, cfg.eMax)
                    val progress = DopamineVaultEngine.computeRecoveryProgress(
                        freshness, DopamineVaultEngine.VaultSongState.RESTING, entryFresh, cfg
                    )
                    if (freshness >= cfg.graduateToFreshFreshnessThreshold && (nowMs - qAt) >= cfg.minTransitionIntervalMs) continue
                    val label = DopamineVaultEngine.computeStatusLabel(DopamineVaultEngine.VaultSongState.RESTING, freshness, progress)
                    restingList.add(
                        VaultVoiceTrack(
                            title = title,
                            artist = artist,
                            state = "resting",
                            plays = 0,
                            freshnessPercent = freshness,
                            recoveryPercent = (progress * 100f).toInt().coerceIn(0, 100),
                            statusLabel = label
                        )
                    )
                }
            }
        }

        // 3. Fresh states from Room vault_song_states
        for (st in roomStates.filter { it.currentState.equals("FRESH", ignoreCase = true) }
            .sortedByDescending { it.freshnessScore }) {
            if (st.title.isBlank() || isNoiseAd(st.title, st.artist) || !seenKeys.add(normKey(st.title, st.artist))) continue
            freshList.add(
                VaultVoiceTrack(
                    title = st.title,
                    artist = st.artist,
                    state = "fresh",
                    plays = st.recentListeningCount,
                    freshnessPercent = st.freshnessScore.coerceIn(0, 100),
                    recoveryPercent = 100,
                    statusLabel = st.statusLabel
                )
            )
        }

        // 4. Fallback to cross_app_track_library flags if needed
        val libraryTracks = runCatching { db.crossAppLibraryDao().getAllLibraryTracksOnce() }.getOrDefault(emptyList())
        for (track in libraryTracks.filter { it.isInVault }.sortedByDescending { it.lastPlayedAtMs }) {
            if (track.title.isBlank() || !seenKeys.add(normKey(track.title, track.artist))) continue
            restingList.add(
                VaultVoiceTrack(
                    title = track.title,
                    artist = track.artist,
                    state = "resting",
                    plays = track.playCount,
                    freshnessPercent = 25,
                    recoveryPercent = 25,
                    statusLabel = "Resting"
                )
            )
        }
        if (freshList.isEmpty()) {
            for (track in libraryTracks.filter { !it.isInVault && it.playCount > 0 }.sortedByDescending { it.lastPlayedAtMs }) {
                if (track.title.isBlank() || !seenKeys.add(normKey(track.title, track.artist))) continue
                freshList.add(
                    VaultVoiceTrack(
                        title = track.title,
                        artist = track.artist,
                        state = "fresh",
                        plays = track.playCount,
                        freshnessPercent = 90,
                        recoveryPercent = 100,
                        statusLabel = "Fresh"
                    )
                )
            }
        }

        if (restingList.isEmpty() && freshList.isEmpty()) return@withContext Result("missing")
        val selected = when (filter) {
            "resting" -> restingList.take(8)
            "fresh" -> freshList.take(8)
            else -> (restingList.take(5) + freshList.take(3))
        }
        val items = JSONArray(selected.map { track ->
            JSONObject()
                .put("title", track.title.take(180))
                .put("artist", track.artist.take(120))
                .put("plays", track.plays)
                .put("state", track.state)
                .put("freshness_percent", track.freshnessPercent)
                .put("recovery_percent", track.recoveryPercent)
                .put("status_label", track.statusLabel.take(60))
        })
        Result("found", JSONObject()
            .put("resting_count", restingList.size)
            .put("fresh_count", freshList.size)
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

    private suspend fun openMusicPlayer(args: JSONObject): Result {
        val query = args.optString("query").trim().take(180)
        val requestedPlayer = args.optString("player").trim().take(80)
        val provider = if (requestedPlayer.isNotBlank()) {
            com.tunemind.app.provider.ListeningJourneyPlayback.resolveProviderByNameOrPackage(context, requestedPlayer)
                ?: com.tunemind.app.provider.ListeningJourneyPlayback.preferredProvider(context)
        } else {
            com.tunemind.app.provider.ListeningJourneyPlayback.preferredProvider(context)
        }
        val playerLabel = com.tunemind.app.ui.components.MusicPlayerUiHelper.shortDisplayName(provider)

        if (query.isBlank()) {
            val pkg = if (provider.providerId == com.tunemind.app.provider.BoomplayMusicProvider.PROVIDER_ID) {
                com.tunemind.app.provider.BoomplayMusicProvider().resolveInstalledPackage(context) ?: provider.packageName
            } else {
                provider.packageName
            }
            val opened = withContext(Dispatchers.Main.immediate) {
                val launch = pkg.takeIf { it.isNotBlank() && it != "*" }
                    ?.let { context.packageManager.getLaunchIntentForPackage(it) }
                launch != null && runCatching {
                    context.startActivity(launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }.isSuccess
            }
            return Result(
                if (opened) "applied" else "unavailable",
                JSONObject().put("opened", opened).put("query", "").put("player_name", playerLabel)
            )
        }

        val track = com.tunemind.app.domain.execution.PlaylistTrackInput(
            title = query,
            artist = ""
        )
        val outcome = com.tunemind.app.provider.ListeningJourneyPlayback.playUserSelected(
            context = context,
            track = track,
            provider = provider,
            allowExternalFallback = true
        )
        val launched = outcome is com.tunemind.app.provider.PlaybackLaunchResult.DirectPlaybackLaunched ||
            outcome is com.tunemind.app.provider.PlaybackLaunchResult.SearchHandoffLaunched
        val resolvedName = when (outcome) {
            is com.tunemind.app.provider.PlaybackLaunchResult.DirectPlaybackLaunched -> outcome.providerDisplayName
            is com.tunemind.app.provider.PlaybackLaunchResult.SearchHandoffLaunched -> outcome.providerDisplayName
            else -> playerLabel
        }
        return Result(
            if (launched) "applied" else "unavailable",
            JSONObject()
                .put("opened", launched)
                .put("query", query)
                .put("player_name", resolvedName)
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
        val rawPeriod = args.optString("period").trim().take(60)
        val period = if (rawPeriod.lowercase() in setOf(
                "latest", "recent", "last", "current", "newest", "this week", "this month", "this year", "all"
            )
        ) "" else rawPeriod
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

    private suspend fun playLocalMix(args: JSONObject): Result {
        if (!PermissionUtils.hasAudioStoragePermission(context)) return Result("unavailable")
        val tracksJson = args.optJSONArray("tracks")
        if (tracksJson == null || tracksJson.length() == 0) return Result("invalid_request")
        val resolved = withContext(Dispatchers.IO) {
            val picked = mutableListOf<com.tunemind.app.provider.LocalAudioMatch>()
            val seenUris = HashSet<String>()
            val cap = minOf(tracksJson.length(), 10)
            for (i in 0 until cap) {
                val item = tracksJson.optJSONObject(i) ?: continue
                val title = item.optString("title").trim()
                val artist = item.optString("artist").trim()
                if (title.isBlank() && artist.isBlank()) continue
                val res = TuneMindInAppPlayer.browseOrSearchPhoneAudio(
                    context = context,
                    query = "$title $artist".trim(),
                    title = title,
                    artist = artist,
                    limit = 5,
                    fallbackCatalogSample = false
                )
                val match = res.matches.firstOrNull { seenUris.add(it.track.contentUri.toString()) }?.track
                if (match != null) picked.add(match)
            }
            picked
        }
        if (resolved.isEmpty()) return Result("missing")
        val started = withContext(Dispatchers.Main.immediate) {
            TuneMindInAppPlayer.playLocalQueue(context, resolved)
        } ?: return Result("unavailable")
        val items = JSONArray(resolved.take(8).map {
            JSONObject().put("title", it.title.take(180)).put("artist", it.artist.take(120))
        })
        return Result("applied", JSONObject()
            .put("title", started.title.take(180))
            .put("artist", started.artist.take(120))
            .put("queued_count", resolved.size)
            .put("state", "playing")
            .put("items", items))
    }

    private suspend fun playPlaylist(args: JSONObject): Result {
        val targetName = args.optString("name").trim().take(120)
        if (targetName.isBlank()) return Result("invalid_request")
        val (playlist, tracks) = withContext(Dispatchers.IO) {
            val dao = TuneMindDatabase.getInstance(context).tuneMindPlaylistDao()
            val all = runCatching { dao.getAllPlaylistsOnce() }.getOrDefault(emptyList())
            val found = all.firstOrNull { it.name.equals(targetName, ignoreCase = true) }
                ?: all.firstOrNull { it.name.contains(targetName, ignoreCase = true) }
            if (found == null) null to emptyList()
            else found to runCatching { dao.getTracksForPlaylistOnce(found.playlistId) }.getOrDefault(emptyList())
        }
        if (playlist == null || tracks.isEmpty()) return Result("missing")

        val localMatches = if (PermissionUtils.hasAudioStoragePermission(context)) {
            withContext(Dispatchers.IO) {
                val out = mutableListOf<com.tunemind.app.provider.LocalAudioMatch>()
                val seen = HashSet<String>()
                for (t in tracks.take(15)) {
                    val uriStr = t.externalUri.trim()
                    if (uriStr.startsWith("content://media/") && seen.add(uriStr)) {
                        out.add(com.tunemind.app.provider.LocalAudioMatch(Uri.parse(uriStr), t.title, t.artist, "", 0L))
                    } else {
                        val res = TuneMindInAppPlayer.browseOrSearchPhoneAudio(
                            context, "${t.title} ${t.artist}".trim(), t.title, t.artist, limit = 3, fallbackCatalogSample = false
                        )
                        val match = res.matches.firstOrNull { seen.add(it.track.contentUri.toString()) }?.track
                        if (match != null) out.add(match)
                    }
                }
                out
            }
        } else emptyList()

        if (localMatches.isNotEmpty()) {
            val started = withContext(Dispatchers.Main.immediate) {
                TuneMindInAppPlayer.playLocalQueue(context, localMatches)
            }
            if (started != null) {
                return Result("applied", JSONObject()
                    .put("playlist_name", playlist.name.take(120))
                    .put("title", started.title.take(180))
                    .put("artist", started.artist.take(120))
                    .put("queued_count", localMatches.size)
                    .put("source", "Phone Audio")
                    .put("state", "playing"))
            }
        }

        // Playlist contains streaming tracks (e.g. Spotify) — return its tracks cleanly so Voice can play track 1 on Spotify
        val first = tracks.first()
        val items = JSONArray(tracks.take(8).map {
            JSONObject().put("title", it.title.take(180)).put("artist", it.artist.take(120))
        })
        return Result("found", JSONObject()
            .put("playlist_name", playlist.name.take(120))
            .put("track_count", tracks.size)
            .put("first_song", first.title.take(180))
            .put("first_artist", first.artist.take(120))
            .put("source", "streaming")
            .put("items", items))
    }

    private suspend fun manageVaultSong(args: JSONObject): Result = withContext(Dispatchers.IO) {
        val action = args.optString("action").trim().lowercase()
        val title = args.optString("title").trim().take(180)
        val artist = args.optString("artist").trim().take(120)
        if (title.isBlank() || action !in setOf("rest", "restore")) return@withContext Result("invalid_request")

        val db = TuneMindDatabase.getInstance(context)
        val userId = runCatching {
            TuneMindAuthSessionManager.getInstance(context).sessionFlow.value.userId
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: "local_device_user"
        val nowMs = System.currentTimeMillis()
        val cfg = DopamineVaultEngine.DEFAULT_CONFIG
        val allStates = runCatching {
            val u = db.dopamineVaultDao().getStatesForUserSnapshot(userId)
            u.ifEmpty { db.dopamineVaultDao().getAllStatesSnapshot() }
        }.getOrDefault(emptyList())
        val existing = allStates.firstOrNull {
            it.title.equals(title, ignoreCase = true) &&
                (artist.isBlank() || it.artist.contains(artist, ignoreCase = true))
        } ?: allStates.firstOrNull { it.title.contains(title, ignoreCase = true) }

        val targetTitle = existing?.title ?: title
        val targetArtist = existing?.artist?.ifBlank { artist } ?: artist.ifBlank { "Unknown Artist" }
        val canonicalKey = existing?.canonicalTrackKey ?: DopamineVaultEngine.normalizeTrackKey(targetTitle, targetArtist)
        val recId = existing?.recordingId ?: com.tunemind.app.domain.model.TrackIdentityResolver.resolveCanonicalTrackId(
            trackId = null, spotifyUri = null, title = targetTitle, artist = targetArtist
        )

        val newState = if (action == "rest") DopamineVaultEngine.VaultSongState.RESTING else DopamineVaultEngine.VaultSongState.FRESH
        val newFreshness = if (action == "rest") 18 else 96
        val newExposure = if (action == "rest") cfg.eMax * 0.82f else 0.05f
        val newProgress = if (action == "rest") 0f else 1f
        val updatedEntity = VaultSongStateEntity(
            userId = existing?.userId ?: userId,
            recordingId = recId,
            canonicalTrackKey = canonicalKey,
            title = targetTitle,
            artist = targetArtist,
            spotifyUri = existing?.spotifyUri,
            albumArtUrl = existing?.albumArtUrl,
            sourcePackage = existing?.sourcePackage ?: "unknown_player",
            currentState = newState.name,
            exposureLoad = newExposure,
            manualAnchorExposure = if (action == "rest") newExposure else 0f,
            freshnessScore = newFreshness,
            recoveryProgress = newProgress,
            statusLabel = if (action == "rest") "Resting" else "Fresh",
            totalListeningMs = existing?.totalListeningMs ?: 0L,
            recentListeningCount = existing?.recentListeningCount ?: 0,
            listeningSinceTransitionCount = 0,
            lastPlayedAtMs = existing?.lastPlayedAtMs ?: nowMs,
            enteredCurrentStateAtMs = nowMs,
            entryFreshnessScore = newFreshness,
            recoveryRate = existing?.recoveryRate ?: cfg.defaultRecoveryRateLambdaPerDay,
            modelVersion = cfg.modelVersion,
            lastCalculatedAtMs = nowMs,
            lastEvidenceQuality = existing?.lastEvidenceQuality ?: DopamineVaultEngine.EvidenceQuality.OBSERVED_SESSION.name,
            explanationSummary = if (action == "rest") "Placed in Resting Vault via TuneMind Voice." else "Restored to Fresh via TuneMind Voice.",
            pinnedManualFresh = action == "restore"
        )
        runCatching { db.dopamineVaultDao().upsertState(updatedEntity) }

        // Keep legacy vault_items SharedPreferences in sync with DopamineVaultScreen
        runCatching {
            val prefs = TuneMindAccountStorage.getUserPrefs(context, "tunemind_vault_prefs")
            val raw = prefs.getString("vault_items", null)
            val arr = if (!raw.isNullOrBlank()) JSONArray(raw) else JSONArray()
            val nextArr = JSONArray()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val t = obj.optString("title")
                if (!t.equals(targetTitle, ignoreCase = true)) nextArr.put(obj)
            }
            if (action == "rest") {
                nextArr.put(JSONObject()
                    .put("id", "vault-$recId-$nowMs")
                    .put("title", targetTitle)
                    .put("artist", targetArtist)
                    .put("quarantinedAtMs", nowMs)
                    .put("totalDays", 4)
                    .put("satietyScore", 82)
                    .put("entryReason", "Rested via Voice")
                    .put("updatedAtMs", nowMs)
                    .put("trackId", recId))
            }
            prefs.edit().putString("vault_items", nextArr.toString()).apply()
        }

        Result("applied", JSONObject()
            .put("vault_action", action)
            .put("title", targetTitle.take(180))
            .put("artist", targetArtist.take(120))
            .put("state", if (action == "rest") "resting" else "fresh"))
    }

    private suspend fun readLocalSongCard(args: JSONObject): Result = withContext(Dispatchers.IO) {
        val queryTitle = args.optString("title").trim()
        val queryArtist = args.optString("artist").trim()
        if (queryTitle.isBlank()) return@withContext Result("invalid_request")

        val db = TuneMindDatabase.getInstance(context)
        val library = runCatching { db.crossAppLibraryDao().getAllLibraryTracksOnce() }.getOrDefault(emptyList())
        val track = library.firstOrNull {
            it.title.equals(queryTitle, ignoreCase = true) &&
                (queryArtist.isBlank() || it.artist.contains(queryArtist, ignoreCase = true))
        } ?: library.firstOrNull {
            it.title.contains(queryTitle, ignoreCase = true) &&
                (queryArtist.isBlank() || it.artist.contains(queryArtist, ignoreCase = true))
        }
        if (track == null) return@withContext Result("missing")

        val userId = runCatching {
            TuneMindAuthSessionManager.getInstance(context).sessionFlow.value.userId
        }.getOrNull()?.takeIf { it.isNotBlank() } ?: "local_device_user"
        val vaultStates = runCatching {
            val u = db.dopamineVaultDao().getStatesForUserSnapshot(userId)
            u.ifEmpty { db.dopamineVaultDao().getAllStatesSnapshot() }
        }.getOrDefault(emptyList())
        val vault = vaultStates.filter { it.title.equals(track.title, ignoreCase = true) }
            .maxByOrNull { it.lastCalculatedAtMs }
        val lastPlayedDate = if (track.lastPlayedAtMs > 0L) {
            Instant.ofEpochMilli(track.lastPlayedAtMs).atZone(ZoneId.systemDefault()).toLocalDate().toString()
        } else ""
        val sourceLabel = when {
            track.primarySourcePackage.contains("spotify", true) -> "Spotify"
            track.primarySourcePackage.contains("youtube.music", true) -> "YouTube Music"
            track.primarySourcePackage.contains("apple", true) -> "Apple Music"
            track.primarySourcePackage.contains("audiomack", true) -> "Audiomack"
            track.primarySourcePackage.contains("boomplay", true) -> "Boomplay"
            track.primarySourcePackage.contains("tunemind", true) -> "Phone Audio"
            else -> "TuneMind"
        }
        val facts = JSONObject()
            .put("title", track.title.take(180))
            .put("artist", track.artist.take(120))
            .put("plays", track.playCount)
            .put("minutes", (track.totalListenedMs.coerceAtLeast(0L) / 60_000L).toInt())
            .put("source", sourceLabel)
            .put("last_played", lastPlayedDate)
            .put("state", vault?.currentState?.lowercase() ?: if (track.isInVault) "resting" else "fresh")
            .put("freshness_percent", vault?.freshnessScore ?: 90)
            .put("recovery_percent", ((vault?.recoveryProgress ?: 1f) * 100f).toInt().coerceIn(0, 100))
        Result("found", facts)
    }
}
