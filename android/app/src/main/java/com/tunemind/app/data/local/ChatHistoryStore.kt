package com.tunemind.app.data.local

import android.content.Context
import com.tunemind.app.domain.execution.PlaylistTrackInput
import com.tunemind.app.domain.voice.AgentChatMessage
import com.tunemind.app.domain.voice.ChatChartEntry
import com.tunemind.app.domain.voice.ChatConnections
import com.tunemind.app.domain.voice.ChatEraSnapshot
import com.tunemind.app.domain.voice.ChatIdolPulseCard
import com.tunemind.app.domain.voice.ChatListeningLifeCard
import com.tunemind.app.domain.voice.ChatNewsWireCard
import com.tunemind.app.domain.voice.ChatSongStory
import com.tunemind.app.domain.voice.ChatUniversalPlatformCount
import com.tunemind.app.domain.voice.ChatUniversalSongCard
import com.tunemind.app.domain.voice.ChatVerifiedSource
import com.tunemind.app.domain.voice.ListeningLifeArtist
import com.tunemind.app.domain.voice.ListeningLifeSource
import org.json.JSONArray
import org.json.JSONObject

data class ChatThreadRecord(
    val id: String,
    val title: String,
    val createdAtMs: Long,
    val updatedAtMs: Long,
    val messages: List<AgentChatMessage>,
    val activeLeafId: String? = messages.lastOrNull()?.id,
    val revision: Long = 0,
    val pendingId: String? = null,
    val deleted: Boolean = false,
    val legacyImport: Boolean = false
) {
    fun activePath(leafId: String? = activeLeafId): List<AgentChatMessage> {
        val byId = messages.associateBy { it.id }
        val seen = mutableSetOf<String>()
        val path = mutableListOf<AgentChatMessage>()
        var node = byId[leafId]
        while (node != null && seen.add(node.id)) {
            path.add(node)
            node = byId[node.parentId]
        }
        return path.asReversed()
    }
}

/**
 * Persists TuneMind Chat & Voice conversation threads locally on-device so conversations
 * auto-save after every turn and can be resumed from the slide-over history drawer.
 */
object ChatHistoryStore {
    private const val PREFS_NAME = "tunemind_chat_history_prefs"
    private const val KEY_THREADS = "threads_v1"
    private const val KEY_IMPORTED_LEGACY_IDS = "imported_legacy_chat_ids"
    private fun key(owner: String?) = if (owner == null) KEY_THREADS else "${KEY_THREADS}_${owner}"

    @Synchronized
    fun loadThreads(context: Context, owner: String? = null): List<ChatThreadRecord> {
        return runCatching {
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val raw = prefs.getString(key(owner), null).orEmpty()
            if (raw.isBlank()) return@runCatching emptyList()
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    decodeThread(obj)?.let(::add)
                }
            }.sortedByDescending { it.updatedAtMs }
        }.getOrDefault(emptyList())
    }

    @Synchronized
    fun upsertThread(
        context: Context,
        owner: String,
        threadId: String,
        messages: List<AgentChatMessage>,
        title: String? = null
    ): List<ChatThreadRecord> {
        val existing = loadThreads(context, owner)
        if (messages.isEmpty()) return existing
        val prev = existing.firstOrNull { it.id == threadId }
        if (prev?.deleted == true) return existing
        val tree = prev?.messages.orEmpty().associateByTo(linkedMapOf()) { it.id }
        messages.forEachIndexed { index, msg ->
            tree[msg.id] = msg.copy(parentId = messages.getOrNull(index - 1)?.id)
        }
        val updated = ChatThreadRecord(
            id = threadId,
            title = title?.trim()?.take(80)?.ifBlank { null } ?: prev?.title ?: deriveTitle(messages),
            createdAtMs = prev?.createdAtMs ?: messages.first().timestampMs,
            updatedAtMs = System.currentTimeMillis(),
            messages = tree.values.toList(),
            activeLeafId = messages.last().id,
            revision = prev?.revision ?: 0,
            pendingId = java.util.UUID.randomUUID().toString()
        )
        return store(context, owner, existing, updated)
    }

    @Synchronized
    fun deleteThread(context: Context, owner: String, threadId: String): List<ChatThreadRecord> {
        val existing = loadThreads(context, owner)
        val previous = existing.firstOrNull { it.id == threadId } ?: return existing
        return store(context, owner, existing, previous.copy(
            deleted = true, messages = emptyList(), activeLeafId = null,
            pendingId = java.util.UUID.randomUUID().toString()
        ))
    }

    @Synchronized
    fun loadImportableThreads(context: Context): List<ChatThreadRecord> {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val imported = prefs.getStringSet(KEY_IMPORTED_LEGACY_IDS, emptySet()).orEmpty()
        return loadThreads(context).filterNot { it.id in imported }
    }

    @Synchronized
    fun stageImport(context: Context, owner: String, ids: Set<String>) {
        val existing = loadThreads(context, owner)
        val known = existing.mapTo(mutableSetOf()) { it.id }
        val imports = loadImportableThreads(context).filter { it.id in ids && known.add(it.id) }
            .map { it.copy(pendingId = java.util.UUID.randomUUID().toString(), legacyImport = true) }
        if (imports.isNotEmpty()) saveAll(context, owner, existing + imports, imports.map { it.id })
    }

    @Synchronized
    fun forgetAccountCache(context: Context, owner: String) {
        saveAll(context, owner, emptyList())
    }

    @Synchronized
    fun reconcile(
        context: Context,
        owner: String,
        server: ChatThreadRecord,
        sent: ChatThreadRecord? = null,
        accepted: Boolean = false
    ) {
        val rows = loadThreads(context, owner)
        val local = rows.firstOrNull { it.id == server.id }
        if (local != null && local.revision > server.revision) return
        if (local?.pendingId != null) {
            if (sent == null) return
            if (accepted && local.pendingId != sent.pendingId) {
                store(context, owner, rows, local.copy(revision = server.revision))
                return
            }
            if (!accepted && !server.deleted && !local.deleted && !sent.legacyImport) {
                val copy = local.copy(
                    id = java.util.UUID.randomUUID().toString(),
                    title = (local.title.take(64) + " · device copy"),
                    revision = 0,
                    pendingId = java.util.UUID.randomUUID().toString()
                )
                saveAll(context, owner, rows.filterNot { it.id == server.id } + listOf(server, copy))
                return
            }
        }
        store(context, owner, rows, server)
    }

    private fun store(context: Context, owner: String, rows: List<ChatThreadRecord>, thread: ChatThreadRecord): List<ChatThreadRecord> {
        val next = (rows.filterNot { it.id == thread.id } + thread).sortedByDescending { it.updatedAtMs }
        saveAll(context, owner, next)
        return next
    }

    fun deriveTitle(messages: List<AgentChatMessage>): String {
        val firstPrompt = messages.firstOrNull { it.isUser && it.text.isNotBlank() }?.text
            ?: messages.firstOrNull { it.text.isNotBlank() }?.text
            ?: "New conversation"
        val compact = firstPrompt.replace(Regex("\\s+"), " ").trim()
        return if (compact.length <= 44) compact else compact.take(41).trimEnd() + "…"
    }

    private fun saveAll(
        context: Context,
        owner: String,
        threads: List<ChatThreadRecord>,
        importedIds: List<String> = emptyList()
    ) {
        runCatching {
            val arr = JSONArray()
            threads.forEach { t ->
                arr.put(encodeThread(t).apply {
                    put("revision", t.revision)
                    put("deleted", t.deleted)
                    put("legacy_import", t.legacyImport)
                    t.pendingId?.let { put("pending_id", it) }
                })
            }
            val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            prefs.edit().apply {
                putString(key(owner), arr.toString())
                if (importedIds.isNotEmpty()) {
                    val imported = prefs.getStringSet(KEY_IMPORTED_LEGACY_IDS, emptySet()).orEmpty()
                    putStringSet(KEY_IMPORTED_LEGACY_IDS, imported + importedIds)
                }
            }.apply()
        }
    }

    fun encodeThread(t: ChatThreadRecord) = JSONObject().apply {
        put("id", t.id)
        put("title", t.title)
        put("created_at_ms", t.createdAtMs)
        put("updated_at_ms", t.updatedAtMs)
        t.activeLeafId?.let { put("active_leaf_id", it) }
        put("messages", encodeMessages(t.messages))
    }

    fun decodeThread(o: JSONObject): ChatThreadRecord? {
        val id = o.optString("id").ifBlank { return null }
        val messages = decodeMessages(o.optJSONArray("messages"))
        val deleted = o.optBoolean("deleted")
        if (messages.isEmpty() && !deleted) return null
        val created = o.optLong("created_at_ms", messages.firstOrNull()?.timestampMs ?: 0)
        return ChatThreadRecord(
            id, o.optString("title").ifBlank { deriveTitle(messages) }, created,
            o.optLong("updated_at_ms", messages.lastOrNull()?.timestampMs ?: created), messages,
            o.optString("active_leaf_id").ifBlank { messages.lastOrNull()?.id },
            o.optLong("revision"), o.optString("pending_id").ifBlank { null }, deleted,
            o.optBoolean("legacy_import")
        )
    }

    private fun encodeMessages(messages: List<AgentChatMessage>): JSONArray {
        val arr = JSONArray()
        messages.forEach { m ->
            arr.put(JSONObject().apply {
                put("id", m.id)
                put("is_user", m.isUser)
                put("text", m.text)
                put("parent_id", m.parentId ?: JSONObject.NULL)
                put("chat_status", m.chatStatus)
                m.feedback?.let { put("feedback", it) }
                if (m.hadResearch) put("had_research", true)
                m.approachSummary?.let { put("approach_summary", it) }
                if (m.graphOptions.isNotEmpty()) put("graph_options", JSONArray(m.graphOptions))
                m.graphQuestion?.let { put("graph_question", it) }
                if (m.isConfirmedMatch) put("confirmed_match", true)
                if (!m.flowNote.isNullOrBlank()) put("flow_note", m.flowNote)
                if (m.reasoningSteps.isNotEmpty()) put("reasoning_steps", JSONArray(m.reasoningSteps))
                if (m.tracks.isNotEmpty()) put("tracks", encodeTracks(m.tracks))
                if (!m.chartTitle.isNullOrBlank()) put("chart_title", m.chartTitle)
                if (m.chartEntries.isNotEmpty()) put("chart_entries", encodeCharts(m.chartEntries))
                m.universalCard?.let { put("universal_card", encodeUniversalCard(it)) }
                m.songStory?.let { put("song_story", it.toJson()) }
                m.connections?.let { put("graph_connections", it.toJson()) }
                if (m.journeyTracks.isNotEmpty()) put("journey_tracks", encodeTracks(m.journeyTracks))
                if (m.eras.isNotEmpty()) put("era_snapshots", JSONArray(m.eras.map { it.toJson() }))
                if (!m.playlistName.isNullOrBlank()) put("playlist_name", m.playlistName)
                if (m.playlistTracks.isNotEmpty()) put("playlist_tracks", encodeTracks(m.playlistTracks))
                m.listeningLifeCard?.let { put("listening_life_card", encodeListeningLifeCard(it)) }
                if (m.newsWireCards.isNotEmpty()) put("news_wire_cards", encodeNewsWireCards(m.newsWireCards))
                if (m.idolPulseCards.isNotEmpty()) put("idol_pulse_cards", encodeIdolPulseCards(m.idolPulseCards))
                if (m.verifiedSources.isNotEmpty()) put("verified_sources", encodeVerifiedSources(m.verifiedSources))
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
                        parentId = if (o.has("parent_id")) o.optString("parent_id").takeUnless { it.isBlank() || it == "null" }
                            else lastOrNull()?.id,
                        chatStatus = o.optString("chat_status").ifBlank { "complete" },
                        feedback = o.optInt("feedback").takeIf { it == 1 || it == -1 },
                        hadResearch = o.optBoolean("had_research", false),
                        approachSummary = o.optString("approach_summary").ifBlank { null },
                        graphQuestion = o.optString("graph_question").ifBlank { null },
                        graphOptions = decodeStringList(o.optJSONArray("graph_options")),
                        isConfirmedMatch = o.optBoolean("confirmed_match"),
                        flowNote = o.optString("flow_note", "").takeIf { it.isNotBlank() && it != "null" },
                        reasoningSteps = decodeStringList(o.optJSONArray("reasoning_steps")),
                        tracks = decodeTracks(o.optJSONArray("tracks")),
                        chartTitle = o.optString("chart_title", "").takeIf { it.isNotBlank() && it != "null" },
                        chartEntries = decodeCharts(o.optJSONArray("chart_entries")),
                        universalCard = decodeUniversalCard(o.optJSONObject("universal_card")),
                        songStory = ChatSongStory.fromJson(o.optJSONObject("song_story")),
                        connections = ChatConnections.fromJson(o.optJSONObject("graph_connections")),
                        journeyTracks = decodeTracks(o.optJSONArray("journey_tracks")),
                        eras = ChatEraSnapshot.decode(o.optJSONArray("era_snapshots")),
                        playlistName = o.optString("playlist_name", "").takeIf { it.isNotBlank() && it != "null" },
                        playlistTracks = decodeTracks(o.optJSONArray("playlist_tracks")),
                        listeningLifeCard = decodeListeningLifeCard(o.optJSONObject("listening_life_card")),
                        newsWireCards = decodeNewsWireCards(o.optJSONArray("news_wire_cards")),
                        idolPulseCards = decodeIdolPulseCards(o.optJSONArray("idol_pulse_cards")),
                        verifiedSources = decodeVerifiedSources(o.optJSONArray("verified_sources")),
                        followUpSuggestions = decodeStringList(o.optJSONArray("follow_up_suggestions")),
                        actionTag = o.optString("action_tag", "").takeIf { it.isNotBlank() && it != "null" },
                        isFromVoice = o.optBoolean("is_from_voice", false),
                        timestampMs = o.optLong("timestamp_ms", System.currentTimeMillis())
                    )
                )
            }
        }
    }

    internal fun encodeTracks(tracks: List<PlaylistTrackInput>): JSONArray {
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
                t.preview_url?.let { put("preview_url", it) }
                t.play_url?.let { put("play_url", it) }
                t.provenance_label?.let { put("provenance_label", it) }
                put("provider_links", org.json.JSONArray(t.providerLinks))
                put("is_ai_inferred", t.is_ai_inferred)
            })
        }
        return arr
    }

    internal fun decodeTracks(arr: JSONArray?): List<PlaylistTrackInput> {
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
                        duration_ms = if (o.has("duration_ms") && !o.isNull("duration_ms")) o.optLong("duration_ms") else null,
                        preview_url = o.optString("preview_url").ifBlank { null },
                        play_url = o.optString("play_url").ifBlank { null },
                        provenance_label = o.optString("provenance_label").ifBlank { null },
                        is_ai_inferred = o.optBoolean("is_ai_inferred"),
                        providerLinks = com.tunemind.app.provider.RecordingLinks.read(o.optJSONArray("provider_links"))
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

    private fun encodeListeningLifeCard(card: ChatListeningLifeCard) = JSONObject().apply {
        put("period_label", card.periodLabel)
        put("total_hours", card.totalHours)
        put("total_plays", card.totalPlays)
        put("streak_days", card.streakDays)
        put("peak_daypart", card.peakDaypart)
        put("freshness_percent", card.freshnessPercent)
        put("resting_count", card.restingCount)
        put("local_tracks_count", card.localTracksCount)
        put("top_artists", JSONArray().apply {
            card.topArtists.forEach { a ->
                put(JSONObject().apply {
                    put("name", a.name)
                    put("plays", a.plays)
                    put("share_percent", a.sharePercent)
                })
            }
        })
        put("sources", JSONArray().apply {
            card.sources.forEach { s ->
                put(JSONObject().apply {
                    put("name", s.name)
                    put("percent", s.percent)
                })
            }
        })
    }

    private fun decodeListeningLifeCard(o: JSONObject?): ChatListeningLifeCard? {
        if (o == null) return null
        val artists = buildList {
            val arr = o.optJSONArray("top_artists")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val a = arr.optJSONObject(i) ?: continue
                    val name = a.optString("name").trim()
                    if (name.isNotBlank()) add(ListeningLifeArtist(name, a.optInt("plays", 0), a.optInt("share_percent", 0)))
                }
            }
        }
        val sources = buildList {
            val arr = o.optJSONArray("sources")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    val s = arr.optJSONObject(i) ?: continue
                    val name = s.optString("name").trim()
                    if (name.isNotBlank()) add(ListeningLifeSource(name, s.optInt("percent", 0)))
                }
            }
        }
        return ChatListeningLifeCard(
            periodLabel = o.optString("period_label", "Your Listening Life"),
            totalHours = o.optDouble("total_hours", 0.0),
            totalPlays = o.optInt("total_plays", 0),
            streakDays = o.optInt("streak_days", 0),
            topArtists = artists,
            peakDaypart = o.optString("peak_daypart", "Evening"),
            sources = sources,
            freshnessPercent = o.optInt("freshness_percent", 100),
            restingCount = o.optInt("resting_count", 0),
            localTracksCount = o.optInt("local_tracks_count", 0)
        )
    }

    private fun encodeVerifiedSources(list: List<ChatVerifiedSource>) = JSONArray().apply {
        list.forEach { s ->
            put(JSONObject().apply {
                put("title", s.title)
                put("domain", s.domain)
                put("url", s.url)
            })
        }
    }

    private fun decodeVerifiedSources(arr: JSONArray?): List<ChatVerifiedSource> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val url = o.optString("url", "").trim()
                if (url.isBlank()) continue
                val domain = o.optString("domain", "").ifBlank { "source" }
                add(ChatVerifiedSource(o.optString("title", "").ifBlank { domain }, domain, url))
            }
        }
    }

    private fun encodeNewsWireCards(cards: List<ChatNewsWireCard>) = JSONArray().apply {
        cards.forEach { c ->
            put(JSONObject().apply {
                put("id", c.id)
                put("category", c.category)
                put("published_date", c.publishedDate)
                put("headline", c.headline)
                put("takeaway", c.takeaway)
                c.fullBrief?.let { put("full_brief", it) }
                put("source_name", c.sourceName)
                c.sourceUrl?.let { put("source_url", it) }
                put("source_count", c.sourceCount)
                if (c.sources.isNotEmpty()) put("sources", encodeVerifiedSources(c.sources))
                c.relatedTrack?.let { put("related_track", encodeTracks(listOf(it)).optJSONObject(0)) }
                c.personalHook?.let { put("personal_hook", it) }
            })
        }
    }

    private fun decodeNewsWireCards(arr: JSONArray?): List<ChatNewsWireCard> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val headline = o.optString("headline", "").trim()
                if (headline.isBlank()) continue
                val relObj = o.optJSONObject("related_track")
                val relTrack = relObj?.let { decodeTracks(JSONArray().put(it)).firstOrNull() }
                add(
                    ChatNewsWireCard(
                        id = o.optString("id", "wire_$i"),
                        category = o.optString("category", "INDUSTRY"),
                        publishedDate = o.optString("published_date", "Recent"),
                        headline = headline,
                        takeaway = o.optString("takeaway", ""),
                        fullBrief = o.optString("full_brief", "").takeIf { it.isNotBlank() && it != "null" },
                        sourceName = o.optString("source_name", "Music Wire"),
                        sourceUrl = o.optString("source_url", "").takeIf { it.isNotBlank() && it != "null" },
                        sourceCount = o.optInt("source_count", 1).coerceAtLeast(1),
                        sources = decodeVerifiedSources(o.optJSONArray("sources")),
                        relatedTrack = relTrack,
                        personalHook = o.optString("personal_hook", "").takeIf { it.isNotBlank() && it != "null" }
                    )
                )
            }
        }
    }

    private fun encodeIdolPulseCards(cards: List<ChatIdolPulseCard>) = JSONArray().apply {
        cards.forEach { c ->
            put(JSONObject().apply {
                put("artist", c.artist)
                c.artistImageUrl?.let { put("artist_image_url", it) }
                put("status_badge", c.statusBadge)
                put("headline", c.headline)
                c.headlineDate?.let { put("headline_date", it) }
                c.latestDropTitle?.let { put("latest_drop_title", it) }
                c.latestDropDate?.let { put("latest_drop_date", it) }
                c.latestDropCoverUrl?.let { put("latest_drop_cover_url", it) }
                c.latestDropLink?.let { put("latest_drop_link", it) }
                c.latestDropPreviewUrl?.let { put("latest_drop_preview_url", it) }
                put("personal_plays", c.personalPlays)
                c.personalHook?.let { put("personal_hook", it) }
                c.sourceName?.let { put("source_name", it) }
                c.sourceUrl?.let { put("source_url", it) }
            })
        }
    }

    private fun decodeIdolPulseCards(arr: JSONArray?): List<ChatIdolPulseCard> {
        if (arr == null) return emptyList()
        return buildList {
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val artist = o.optString("artist", "").trim()
                if (artist.isBlank()) continue
                add(
                    ChatIdolPulseCard(
                        artist = artist,
                        artistImageUrl = o.optString("artist_image_url", "").takeIf { it.isNotBlank() && it != "null" },
                        statusBadge = o.optString("status_badge", "TRENDING"),
                        headline = o.optString("headline", ""),
                        headlineDate = o.optString("headline_date", "").takeIf { it.isNotBlank() && it != "null" },
                        latestDropTitle = o.optString("latest_drop_title", "").takeIf { it.isNotBlank() && it != "null" },
                        latestDropDate = o.optString("latest_drop_date", "").takeIf { it.isNotBlank() && it != "null" },
                        latestDropCoverUrl = o.optString("latest_drop_cover_url", "").takeIf { it.isNotBlank() && it != "null" },
                        latestDropLink = o.optString("latest_drop_link", "").takeIf { it.isNotBlank() && it != "null" },
                        latestDropPreviewUrl = o.optString("latest_drop_preview_url", "").takeIf { it.isNotBlank() && it != "null" },
                        personalPlays = o.optInt("personal_plays", 0),
                        personalHook = o.optString("personal_hook", "").takeIf { it.isNotBlank() && it != "null" },
                        sourceName = o.optString("source_name", "").takeIf { it.isNotBlank() && it != "null" },
                        sourceUrl = o.optString("source_url", "").takeIf { it.isNotBlank() && it != "null" }
                    )
                )
            }
        }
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
