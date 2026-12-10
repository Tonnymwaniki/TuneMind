package com.tunemind.app.data.local

import android.content.Context
import com.tunemind.app.data.auth.TuneMindAuthSessionManager
import com.tunemind.app.domain.execution.PlaylistTrackInput
import com.tunemind.app.domain.model.TrackIdentityResolver
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

data class ListeningJourney(
    val id: String,
    val title: String,
    val tracks: List<PlaylistTrackInput>,
    val position: Int = 0
) {
    val nextTrack get() = tracks.getOrNull(position)

    fun replaceUpcoming(start: Int, count: Int, replacements: List<PlaylistTrackInput>): ListeningJourney? {
        if (start <= position || count <= 0 || start >= tracks.size || count > tracks.size - start ||
            replacements.size != count
        ) return null
        val updated = tracks.take(start) + replacements + tracks.drop(start + count)
        if (updated.distinctBy(::journeyTrackKey).size != updated.size) return null
        return copy(tracks = updated)
    }
}

internal fun journeyTrackKey(track: PlaylistTrackInput): String =
    TrackIdentityResolver.buildNormalizedMatchKey(track.title, track.artist)
        .ifBlank { "${track.title.lowercase()}|${track.artist.lowercase()}" }

data class ListeningJourneyState(val owner: String? = null, val journey: ListeningJourney? = null)

/** One active sequence per signed-in account, available offline and reconciled with Chat sync. */
object ListeningJourneyStore {
    private const val PREFS = "tunemind_listening_journeys"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val cloudLock = Mutex()
    private val _state = MutableStateFlow(ListeningJourneyState())
    val state = _state.asStateFlow()

    private data class Stored(val journey: ListeningJourney, val revision: Long, val pendingMutation: String?)

    fun owner(context: Context): String? = TuneMindAuthSessionManager.getInstance(context)
        .sessionFlow.value.let { session -> session.userId.takeIf { session.isSupabaseAuthenticated && it.isNotBlank() } }

    @Synchronized
    fun bind(context: Context, owner: String?) {
        if (owner != null && this.owner(context) != owner) return
        _state.value = ListeningJourneyState(owner, owner?.let { read(context, it)?.journey })
        if (owner != null) scheduleSync(context, owner)
    }

    fun refresh(context: Context) {
        owner(context)?.takeIf { it == _state.value.owner }?.let { scheduleSync(context, it) }
    }

    @Synchronized
    fun select(context: Context, id: String, tracks: List<PlaylistTrackInput>): ListeningJourney? {
        val owner = owner(context) ?: return null
        val previous = read(context, owner)
        val journeyId = runCatching { UUID.fromString(id).toString() }
            .getOrElse { UUID.nameUUIDFromBytes(id.toByteArray(Charsets.UTF_8)).toString() }
        if (previous?.journey?.id == journeyId) return previous.journey
        val ordered = tracks.asSequence().filter { it.title.isNotBlank() }
            .distinctBy(::journeyTrackKey).take(30).toList()
        if (ordered.isEmpty()) return null
        val journey = ListeningJourney(journeyId, "Journey from ${ordered.first().title.take(140)}", ordered)
        persistUpdate(context, owner, journey, previous?.revision ?: 0)
        return journey
    }

    @Synchronized
    fun active(context: Context): ListeningJourney? = owner(context)?.let { read(context, it)?.journey }

    @Synchronized
    fun update(context: Context, expected: ListeningJourney, edit: (ListeningJourney) -> ListeningJourney?): ListeningJourney? {
        val owner = owner(context) ?: return null
        val current = read(context, owner) ?: return null
        if (current.journey != expected) return null
        val changed = edit(current.journey) ?: return null
        if (changed != current.journey) persistUpdate(context, owner, changed, current.revision)
        return changed
    }

    @Synchronized
    fun forget(context: Context, owner: String) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(owner).apply()
        if (_state.value.owner == owner) _state.value = ListeningJourneyState()
    }

    private fun persistUpdate(context: Context, owner: String, journey: ListeningJourney, revision: Long) {
        write(context, owner, Stored(journey, revision, UUID.randomUUID().toString()))
        scheduleSync(context, owner)
    }

    private fun scheduleSync(context: Context, owner: String) {
        val app = context.applicationContext
        scope.launch {
            try {
                cloudLock.withLock {
                    if (owner(app) != owner) return@withLock
                    val local = read(app, owner)
                    val update = local?.pendingMutation?.let { mutation ->
                        JSONObject().put("revision", local.revision).put("mutation_id", mutation)
                            .put("document", encode(local.journey))
                    }
                    val (status, row) = ChatCloudSync(app).listeningJourney(owner, update)
                    if (status != 200 && status != 409) return@withLock
                    val remote = row?.let { json ->
                        json.optJSONObject("document")?.let(::decode)?.let { Stored(it, json.getLong("revision"), null) }
                    } ?: return@withLock
                    synchronized(this@ListeningJourneyStore) {
                        if (owner(app) != owner) return@synchronized
                        val current = read(app, owner)
                        if (current == local) {
                            write(app, owner, remote)
                        } else if (current?.pendingMutation != null && status == 200 && update != null) {
                            // An edit occurred while this device's previous write was in flight.
                            write(app, owner, current.copy(revision = remote.revision))
                        }
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // The local copy remains available. Retry on the next edit or foreground refresh.
            }
        }
    }

    private fun read(context: Context, owner: String): Stored? = runCatching {
        val raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(owner, null) ?: return null
        val json = JSONObject(raw)
        Stored(
            decode(json.getJSONObject("document")) ?: return null,
            json.getLong("revision"),
            json.optString("mutation_id").takeIf { it.isNotBlank() }
        )
    }.getOrNull()

    private fun write(context: Context, owner: String, stored: Stored) {
        val json = JSONObject().put("document", encode(stored.journey))
            .put("revision", stored.revision).put("mutation_id", stored.pendingMutation)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(owner, json.toString()).apply()
        if (owner(context) == owner) _state.value = ListeningJourneyState(owner, decode(json.getJSONObject("document")))
    }

    private fun encode(journey: ListeningJourney): JSONObject {
        val tracks = journey.tracks.map { track ->
            track.copy(
                title = track.title.take(400),
                artist = track.artist.take(400),
                album = track.album?.take(600),
                album_art_url = track.album_art_url?.take(600),
                genre = track.genre?.take(600),
                reason = track.reason?.take(600),
                spotify_uri = TrackIdentityResolver.normalizeSpotifyUri(track.spotify_uri)
                    ?.takeIf { Regex("^spotify:track:[A-Za-z0-9]{22}$").matches(it) },
                track_id = track.track_id?.take(600),
                ytm_video_id = track.ytm_video_id?.takeIf { Regex("^[A-Za-z0-9_-]{11}$").matches(it) },
                source_player = null,
                preview_url = null,
                play_url = null,
                duration_ms = track.duration_ms?.takeIf { it >= 0 },
                provenance_label = track.provenance_label?.take(600)
            )
        }
        return JSONObject().put("id", journey.id).put("title", journey.title)
            .put("position", journey.position).put("tracks", ChatHistoryStore.encodeTracks(tracks))
    }

    private fun decode(json: JSONObject): ListeningJourney? {
        val tracks = ChatHistoryStore.decodeTracks(json.optJSONArray("tracks"))
        if (tracks.isEmpty()) return null
        return ListeningJourney(
            json.getString("id"), json.getString("title"), tracks,
            json.optInt("position").coerceIn(0, tracks.size)
        )
    }
}
