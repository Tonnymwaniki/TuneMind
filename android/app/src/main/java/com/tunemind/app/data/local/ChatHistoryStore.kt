package com.tunemind.app.data.local

import android.content.Context
import com.tunemind.app.domain.execution.PlaylistTrackInput
import com.tunemind.app.domain.voice.AgentChatMessage
import com.tunemind.app.domain.voice.ChatChartEntry
import com.tunemind.app.domain.voice.ChatUniversalPlatformCount
import com.tunemind.app.domain.voice.ChatUniversalSongCard
import org.json.JSONArray
import org.json.JSONObject

data class ChatThreadRecord(
    val id: String,
    val title: String,
    val createdAtMs: Long,
    val updatedAtMs: Long,
    val messages: List<AgentChatMessage>
)

/**
 * Persists TuneMind Chat & Voice conversation threads locally on-device so conversations
 * auto-save after every turn and can be resumed from the slide-over history drawer.
 */
object ChatHistoryStore {
    private const val PREFS_NAME = "tunemind_chat_history_prefs"
    private const val KEY_THREADS = "threads_v1"
    private const val MAX_THREADS = 30
    private const val MAX_MESSAGES_PER_THREAD = 50

    fun loadThreads(context: Context): List<ChatThreadRecord> {
        return runCatching {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val raw = prefs.getString(KEY_THREADS, null).orEmpty()
            if (raw.isBlank()) return@runCatching emptyList()
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val id = obj.optString("id", "").trim()
                    if (id.isBlank()) continue
                    val msgs = decodeMessages(obj.optJSONArray("messages"))
                    if (msgs.isEmpty()) continue
                    add(
                        ChatThreadRecord(
                            id = id,
                            title = obj.optString("title", "New conversation").ifBlank { deriveTitle(msgs) },
                            createdAtMs = obj.optLong("created_at_ms", msgs.firstOrNull()?.timestampMs ?: System.currentTimeMillis()),
                            updatedAtMs = obj.optLong("updated_at_ms", msgs.lastOrNull()?.timestampMs ?: System.currentTimeMillis()),
                            messages = msgs
                        )
                    )
                }
            }.sortedByDescending { it.updatedAtMs }
        }.getOrDefault(emptyList())
    }

    fun upsertThread(
        context: Context,
        threadId: String,
        messages: List<AgentChatMessage>
    ): List<ChatThreadRecord> {
        val cleanId = threadId.trim().ifBlank { return loadThreads(context) }
        val existing = loadThreads(context).toMutableList()
        if (messages.isEmpty()) {
            existing.removeAll { it.id == cleanId }
            saveAll(context, existing)
            return existing
        }

        val clippedMessages = messages.takeLast(MAX_MESSAGES_PER_THREAD)
        val prev = existing.firstOrNull { it.id == cleanId }
        val updated = ChatThreadRecord(
            id = cleanId,
            title = deriveTitle(clippedMessages),
            createdAtMs = prev?.createdAtMs ?: clippedMessages.firstOrNull()?.timestampMs ?: System.currentTimeMillis(),
            updatedAtMs = System.currentTimeMillis(),
            messages = clippedMessages
        )
        existing.removeAll { it.id == cleanId }
        existing.add(0, updated)
        val bounded = existing.sortedByDescending { it.updatedAtMs }.take(MAX_THREADS)
        saveAll(context, bounded)
        return bounded
    }

    fun deleteThread(context: Context, threadId: String): List<ChatThreadRecord> {
        val next = loadThreads(context).filterNot { it.id == threadId }
        saveAll(context, next)
        return next
    }

    fun deriveTitle(messages: List<AgentChatMessage>): String {
        val firstPrompt = messages.firstOrNull { it.isUser && it.text.isNotBlank() }?.text
            ?: messages.firstOrNull { it.text.isNotBlank() }?.text
            ?: "New conversation"
        val compact = firstPrompt.replace(Regex("\\s+"), " ").trim()
        return if (compact.length <= 44) compact else compact.take(41).trimEnd() + "…"
    }

    private fun saveAll(context: Context, threads: List<ChatThreadRecord>) {
        runCatching {
            val arr = JSONArray()
            threads.forEach { t ->
                arr.put(JSONObject().apply {
                    put("id", t.id)
                    put("title", t.title)
                    put("created_at_ms", t.createdAtMs)
                    put("updated_at_ms", t.updatedAtMs)
                    put("messages", encodeMessages(t.messages))
                })
            }
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            prefs.edit().putString(KEY_THREADS, arr.toString()).apply()
        }
    }

    private fun encodeMessages(messages: List<AgentChatMessage>): JSONArray {
        val arr = JSONArray()
        messages.forEach { m ->
            arr.put(JSONObject().apply {
                put("id", m.id)
                put("is_user", m.isUser)
                put("text", m.text)
                if (!m.flowNote.isNullOrBlank()) put("flow_note", m.flowNote)
                if (m.reasoningSteps.isNotEmpty()) put("reasoning_steps", JSONArray(m.reasoningSteps))
                if (m.tracks.isNotEmpty()) put("tracks", encodeTracks(m.tracks))
                if (!m.chartTitle.isNullOrBlank()) put("chart_title", m.chartTitle)
                if (m.chartEntries.isNotEmpty()) put("chart_entries", encodeCharts(m.chartEntries))
                m.universalCard?.let { put("universal_card", encodeUniversalCard(it)) }
                if (!m.playlistName.isNullOrBlank()) put("playlist_name", m.playlistName)
                if (m.playlistTracks.isNotEmpty()) put("playlist_tracks", encodeTracks(m.playlistTracks))
                if (m.followUpSuggestions.isNotEmpty()) put("follow_up_suggestions", JSONArray(m.followUpSuggestions))
                if (!m.actionTag.isNullOrBlank()) put("action_tag", m.actionTag)
                put("is_from_voice", m.isFromVoice)
                put("timestamp_ms", m.timestampMs)
            })
        }
        return arr
    }

    private fun decodeMessages(arr: JSONArray?): List<AgentChatMessage> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id", "").ifBlank { java.util.UUID.randomUUID().toString() }
                add(
                    AgentChatMessage(
                        id = id,
                        isUser = o.optBoolean("is_user", false),
                        text = o.optString("text", ""),
                        flowNote = o.optString("flow_note", "").takeIf { it.isNotBlank() && it != "null" },
                        reasoningSteps = decodeStringList(o.optJSONArray("reasoning_steps")),
                        tracks = decodeTracks(o.optJSONArray("tracks")),
                        chartTitle = o.optString("chart_title", "").takeIf { it.isNotBlank() && it != "null" },
                        chartEntries = decodeCharts(o.optJSONArray("chart_entries")),
                        universalCard = decodeUniversalCard(o.optJSONObject("universal_card")),
                        playlistName = o.optString("playlist_name", "").takeIf { it.isNotBlank() && it != "null" },
                        playlistTracks = decodeTracks(o.optJSONArray("playlist_tracks")),
                        followUpSuggestions = decodeStringList(o.optJSONArray("follow_up_suggestions")),
                        actionTag = o.optString("action_tag", "").takeIf { it.isNotBlank() && it != "null" },
                        isFromVoice = o.optBoolean("is_from_voice", false),
                        timestampMs = o.optLong("timestamp_ms", System.currentTimeMillis())
                    )
                )
            }
        }
    }

    private fun encodeTracks(tracks: List<PlaylistTrackInput>): JSONArray {
        val arr = JSONArray()
        tracks.forEach { t ->
            arr.put(JSONObject().apply {
                put("title", t.title)
                put("artist", t.artist)
                t.album?.let { put("album", it) }
                t.album_art_url?.let { put("album_art_url", it) }
                t.genre?.let { put("genre", it) }
                t.reason?.let { put("reason", it) }
                t.spotify_uri?.let { put("spotify_uri", it) }
                t.track_id?.let { put("track_id", it) }
                t.ytm_video_id?.let { put("ytm_video_id", it) }
                t.source_player?.let { put("source_player", it) }
                t.duration_ms?.let { put("duration_ms", it) }
            })
        }
        return arr
    }

    private fun decodeTracks(arr: JSONArray?): List<PlaylistTrackInput> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val title = o.optString("title", "").trim()
                if (title.isBlank()) continue
                add(
                    PlaylistTrackInput(
                        title = title,
                        artist = o.optString("artist", ""),
                        album = o.optString("album", "").takeIf { it.isNotBlank() && it != "null" },
                        album_art_url = o.optString("album_art_url", "").takeIf { it.isNotBlank() && it != "null" },
                        genre = o.optString("genre", "").takeIf { it.isNotBlank() && it != "null" },
                        reason = o.optString("reason", "").takeIf { it.isNotBlank() && it != "null" },
                        spotify_uri = o.optString("spotify_uri", "").takeIf { it.isNotBlank() && it != "null" },
                        track_id = o.optString("track_id", "").takeIf { it.isNotBlank() && it != "null" },
                        ytm_video_id = o.optString("ytm_video_id", "").takeIf { it.isNotBlank() && it != "null" },
                        source_player = o.optString("source_player", "").takeIf { it.isNotBlank() && it != "null" },
                        duration_ms = if (o.has("duration_ms") && !o.isNull("duration_ms")) o.optLong("duration_ms") else null
                    )
                )
            }
        }
    }

    private fun encodeCharts(rows: List<ChatChartEntry>): JSONArray {
        val arr = JSONArray()
        rows.forEach { c ->
            arr.put(JSONObject().apply {
                put("rank", c.rank)
                put("title", c.title)
                put("artist", c.artist)
                c.album?.let { put("album", it) }
                c.albumArtUrl?.let { put("album_art_url", it) }
                c.genre?.let { put("genre", it) }
                c.trackId?.let { put("track_id", it) }
                c.url?.let { put("url", it) }
                c.previewUrl?.let { put("preview_url", it) }
                c.durationMs?.let { put("duration_ms", it) }
            })
        }
        return arr
    }

    private fun decodeCharts(arr: JSONArray?): List<ChatChartEntry> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val title = o.optString("title", "").trim()
                if (title.isBlank()) continue
                add(
                    ChatChartEntry(
                        rank = o.optInt("rank", i + 1),
                        title = title,
                        artist = o.optString("artist", ""),
                        album = o.optString("album", "").takeIf { it.isNotBlank() && it != "null" },
                        albumArtUrl = o.optString("album_art_url", "").takeIf { it.isNotBlank() && it != "null" },
                        genre = o.optString("genre", "").takeIf { it.isNotBlank() && it != "null" },
                        trackId = o.optString("track_id", "").takeIf { it.isNotBlank() && it != "null" },
                        url = o.optString("url", "").takeIf { it.isNotBlank() && it != "null" },
                        previewUrl = o.optString("preview_url", "").takeIf { it.isNotBlank() && it != "null" },
                        durationMs = if (o.has("duration_ms") && !o.isNull("duration_ms")) o.optLong("duration_ms") else null
                    )
                )
            }
        }
    }

    private fun encodeUniversalCard(c: ChatUniversalSongCard): JSONObject = JSONObject().apply {
        put("recording_id", c.recordingId)
        put("canonical_track_key", c.canonicalTrackKey)
        put("title", c.title)
        put("artist", c.artist)
        c.album?.let { put("album", it) }
        c.albumArtUrl?.let { put("album_art_url", it) }
        put("observed_play_count", c.observedPlayCount)
        put("total_listened_ms", c.totalListenedMs)
        c.firstPlayedAt?.let { put("first_played_at", it) }
        c.lastPlayedAt?.let { put("last_played_at", it) }
        put("listening_state", c.listeningState)
        c.freshnessScore?.let { put("freshness_score", it) }
        c.recoveryProgressPercent?.let { put("recovery_progress_percent", it) }
        c.primaryPlatform?.let { put("primary_platform", it) }
        c.lastPlayedPlatform?.let { put("last_played_platform", it) }
        c.mostOftenPlayedPlatform?.let { put("most_often_played_platform", it) }
        put("is_in_local_files", c.isInLocalFiles)
        c.insight?.let { put("insight", it) }
        val pArr = JSONArray()
        c.perPlatformCounts.forEach { p ->
            pArr.put(JSONObject().apply {
                put("platform", p.platform)
                put("play_count", p.playCount)
                put("listened_ms", p.listenedMs)
                p.lastPlayedAt?.let { put("last_played_at", it) }
            })
        }
        put("per_platform_counts", pArr)
    }

    private fun decodeUniversalCard(o: JSONObject?): ChatUniversalSongCard? {
        if (o == null) return null
        val title = o.optString("title", "").trim()
        if (title.isBlank()) return null
        val platArr = o.optJSONArray("per_platform_counts")
        val plats = buildList {
            if (platArr != null) {
                for (i in 0 until platArr.length()) {
                    val p = platArr.optJSONObject(i) ?: continue
                    val name = p.optString("platform", "").trim()
                    if (name.isBlank()) continue
                    add(
                        ChatUniversalPlatformCount(
                            platform = name,
                            playCount = p.optInt("play_count", 0),
                            listenedMs = p.optLong("listened_ms", 0L),
                            lastPlayedAt = p.optString("last_played_at", "").takeIf { it.isNotBlank() && it != "null" }
                        )
                    )
                }
            }
        }
        return ChatUniversalSongCard(
            recordingId = o.optString("recording_id", ""),
            canonicalTrackKey = o.optString("canonical_track_key", ""),
            title = title,
            artist = o.optString("artist", "Unknown Artist"),
            album = o.optString("album", "").takeIf { it.isNotBlank() && it != "null" },
            albumArtUrl = o.optString("album_art_url", "").takeIf { it.isNotBlank() && it != "null" },
            observedPlayCount = o.optInt("observed_play_count", 0),
            totalListenedMs = o.optLong("total_listened_ms", 0L),
            firstPlayedAt = o.optString("first_played_at", "").takeIf { it.isNotBlank() && it != "null" },
            lastPlayedAt = o.optString("last_played_at", "").takeIf { it.isNotBlank() && it != "null" },
            listeningState = o.optString("listening_state", "UNOBSERVED"),
            freshnessScore = if (o.has("freshness_score") && !o.isNull("freshness_score")) o.optInt("freshness_score") else null,
            recoveryProgressPercent = if (o.has("recovery_progress_percent") && !o.isNull("recovery_progress_percent")) o.optInt("recovery_progress_percent") else null,
            primaryPlatform = o.optString("primary_platform", "").takeIf { it.isNotBlank() && it != "null" },
            lastPlayedPlatform = o.optString("last_played_platform", "").takeIf { it.isNotBlank() && it != "null" },
            mostOftenPlayedPlatform = o.optString("most_often_played_platform", "").takeIf { it.isNotBlank() && it != "null" },
            perPlatformCounts = plats,
            isInLocalFiles = o.optBoolean("is_in_local_files", false),
            insight = o.optString("insight", "").takeIf { it.isNotBlank() && it != "null" }
        )
    }

    private fun decodeStringList(arr: JSONArray?): List<String> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val s = arr.optString(i, "").trim()
                if (s.isNotBlank() && s != "null") add(s)
            }
        }
    }
}
