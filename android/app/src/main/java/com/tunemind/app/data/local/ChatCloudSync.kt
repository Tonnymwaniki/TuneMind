package com.tunemind.app.data.local

import android.content.Context
import com.tunemind.app.data.auth.TuneMindAuthSessionManager
import com.tunemind.app.domain.network.BackendEndpointManager
import com.tunemind.app.domain.voice.ChatMusicMoment
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.util.concurrent.TimeUnit

data class ChatPreferences(val showActivity: Boolean = true, val region: String = "GLOBAL", val showSummary: Boolean = false)

class ChatCloudSync(private val context: Context) {
    private val auth get() = TuneMindAuthSessionManager.getInstance(context)
    private val lock = Mutex()
    private val client = OkHttpClient.Builder()
        .callTimeout(20, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    private suspend fun tokenFor(owner: String): String {
        check(auth.sessionFlow.value.userId == owner && auth.sessionFlow.value.isSupabaseAuthenticated)
        val token = auth.ensureFreshAccessToken()
        check(auth.sessionFlow.value.userId == owner && token.isNotBlank())
        return token
    }

    suspend fun sync(owner: String) = lock.withLock {
        val token = tokenFor(owner)
        for (pending in ChatHistoryStore.loadThreads(context, owner)) {
            val mutation = pending.pendingId ?: continue
            check(auth.sessionFlow.value.userId == owner)
            val body = JSONObject().apply {
                put("revision", pending.revision)
                put("mutation_id", mutation)
                put("document", if (pending.deleted) JSONObject.NULL else ChatHistoryStore.encodeThread(pending))
            }
            val (status, response) = request(token, "conversations/${pending.id}", body)
            check(status == 200 || status == 409)
            val stored = response.optJSONObject("conversation")?.let(::decodeServer)
                ?: error("The conversation could not be saved.")
            ChatHistoryStore.reconcile(context, owner, stored, pending, accepted = status == 200)
        }
        var offset = 0
        do {
            check(auth.sessionFlow.value.userId == owner)
            val (status, response) = request(token, "conversations?offset=$offset")
            check(status == 200)
            val rows = response.getJSONArray("conversations")
            for (index in 0 until rows.length()) {
                decodeServer(rows.getJSONObject(index))?.let { ChatHistoryStore.reconcile(context, owner, it) }
            }
            val next = response.optInt("next_offset")
            if (next <= offset) break
            offset = next
        } while (true)
    }

    suspend fun preferences(owner: String, updated: ChatPreferences? = null): ChatPreferences = lock.withLock {
        val body = updated?.let {
            JSONObject().put("show_activity", it.showActivity).put("region", it.region).put("show_summary", it.showSummary)
        }
        val (status, json) = request(tokenFor(owner), "settings", body)
        check(status == 200)
        ChatPreferences(json.optBoolean("show_activity", true), json.optString("region", "GLOBAL"), json.optBoolean("show_summary"))
    }

    suspend fun erase(owner: String) = lock.withLock {
        val (status, _) = request(tokenFor(owner), "conversations", delete = true)
        check(status == 200)
        ChatHistoryStore.forgetAccountCache(context, owner)
    }

    suspend fun saveMoment(owner: String, moment: ChatMusicMoment) = lock.withLock {
        val (status, _) = request(tokenFor(owner), "moments", moment.toJson())
        check(status == 200)
    }

    suspend fun shareCommunityMemory(owner: String, moment: ChatMusicMoment) = lock.withLock {
        val (status, _) = request(tokenFor(owner), "community", moment.toJson())
        check(status == 202)
    }

    suspend fun loadMoments(owner: String): List<ChatMusicMoment> = lock.withLock {
        val token = tokenFor(owner)
        val all = mutableListOf<ChatMusicMoment>()
        var offset = 0
        do {
            check(auth.sessionFlow.value.userId == owner)
            val (status, json) = request(token, "moments?offset=$offset")
            check(status == 200)
            all += ChatMusicMoment.decode(json.optJSONArray("moments"))
            val next = json.optInt("next_offset")
            if (next <= offset) break
            offset = next
        } while (true)
        all
    }

    suspend fun deleteMoment(owner: String, id: String) = lock.withLock {
        val (status, _) = request(tokenFor(owner), "moments/$id", delete = true)
        check(status == 200)
    }

    internal suspend fun listeningJourney(owner: String, update: JSONObject? = null): Pair<Int, JSONObject?> =
        lock.withLock {
            val (status, json) = request(tokenFor(owner), "journey", update)
            status to json.optJSONObject("journey")
        }

    private fun request(token: String, path: String, body: JSONObject? = null, delete: Boolean = false): Pair<Int, JSONObject> {
        val activeUrl = BackendEndpointManager.getActiveHttpBaseUrl(context)
        val baseUrl = if (activeUrl.startsWith("http://localhost:") || activeUrl.startsWith("http://127.0.0.1:")) {
            activeUrl
        } else BackendEndpointManager.PRIMARY_PRODUCTION_URL
        val request = Request.Builder().url("$baseUrl/api/v1/chat/$path").header("Authorization", "Bearer $token")
        if (delete) request.delete()
        else if (body != null) request.put(body.toString().toRequestBody("application/json".toMediaType()))
        return client.newCall(request.build()).execute().use { response ->
            val text = response.body?.string().orEmpty()
            response.code to (if (response.isSuccessful || response.code == 409) JSONObject(text) else JSONObject())
        }
    }

    private fun decodeServer(row: JSONObject): ChatThreadRecord? {
        val revision = row.getLong("revision")
        return if (row.optBoolean("deleted")) {
            ChatThreadRecord(row.getString("id"), "", 0, 0, emptyList(), revision = revision, deleted = true)
        } else {
            row.optJSONObject("document")?.let(ChatHistoryStore::decodeThread)?.copy(revision = revision)
        }
    }
}
