package com.tunemind.app.provider

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.app.SearchManager
import android.provider.MediaStore
import com.tunemind.app.data.local.ListeningJourney
import com.tunemind.app.data.local.ListeningJourneyStore
import com.tunemind.app.data.local.journeyTrackKey
import com.tunemind.app.domain.execution.PlaylistTrackInput
import com.tunemind.app.domain.recommendation.RecommendedTrack
import com.tunemind.app.service.TuneMindListenerService
import com.tunemind.app.util.PermissionUtils
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Journey playback owns only a confirmed local file. External players are opened by a tap. */
object ListeningJourneyPlayback {
    private data class LocalRun(val owner: String, val journeyId: String, val position: Int, val uri: String)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val playbackLock = Mutex()
    @Volatile private var localRun: LocalRun? = null
    private val _localPosition = MutableStateFlow<Pair<String, Int>?>(null)
    val localPosition = _localPosition.asStateFlow()
    private var initialized = false

    @Synchronized
    fun initialize(context: Context) {
        if (initialized) return
        initialized = true
        val app = context.applicationContext
        TuneMindInAppPlayer.addOnTrackCompletedListener { _, _, packageName ->
            val completed = localRun
            if (packageName == app.packageName && completed != null && TuneMindInAppPlayer.currentUriFlow.value == completed.uri) {
                scope.launch { finishLocalTrack(app, completed) }
            }
        }
        scope.launch {
            TuneMindInAppPlayer.currentUriFlow.collect { uri ->
                if (localRun?.uri != uri) clearLocalRun()
            }
        }
    }

    fun ownsLocalPlayback(): Boolean = localRun?.uri?.let { it == TuneMindInAppPlayer.currentUriFlow.value } == true

    fun clearLocalRun() {
        localRun = null
        _localPosition.value = null
    }

    suspend fun stopForAccountChange() = playbackLock.withLock { stopOwnedLocal() }

    fun preferredProvider(context: Context, preferred: String = ""): MusicProvider {
        val registry = MusicProviderRegistry.getInstance(context)
        if (preferred.isBlank()) return registry.getProvider(registry.getPreferredProviderId())
        val selected = registry.getProvider(preferred)
        if (selected.providerId != GenericMusicProvider.PROVIDER_ID) return selected
        return registry.getInstalledProviders().firstOrNull { it.packageName == preferred }
            ?: registry.getProvider(registry.getPreferredProviderId())
    }

    fun usesPhoneAudio(provider: MusicProvider): Boolean =
        provider.providerId == LocalFilesAudioProvider.PROVIDER_ID || provider.providerId == TuneMindInAppProvider.PROVIDER_ID

    suspend fun playLocal(context: Context, journey: ListeningJourney): PlaybackLaunchResult =
        playbackLock.withLock { startLocal(context, journey) }

    suspend fun skipLocal(context: Context, journey: ListeningJourney): PlaybackLaunchResult = playbackLock.withLock {
        val next = ListeningJourneyStore.update(context, journey) {
            it.copy(position = (it.position + 1).coerceAtMost(it.tracks.size))
        } ?: return@withLock failed("The journey changed. Open it again.")
        startLocal(context, next)
    }

    private suspend fun finishLocalTrack(context: Context, completed: LocalRun) = playbackLock.withLock {
        if (localRun != completed) return@withLock
        clearLocalRun()
        if (ListeningJourneyStore.owner(context) != completed.owner ||
            TuneMindInAppPlayer.currentUriFlow.value != completed.uri || TuneMindInAppPlayer.isPlaying()
        ) return@withLock
        val journey = ListeningJourneyStore.active(context) ?: return@withLock
        if (journey.id != completed.journeyId || journey.position != completed.position) return@withLock
        val next = ListeningJourneyStore.update(context, journey) { it.copy(position = it.position + 1) }
        if (next?.nextTrack != null) startLocal(context, next)
    }

    private suspend fun startLocal(context: Context, journey: ListeningJourney): PlaybackLaunchResult {
        val track = journey.nextTrack
        if (track == null) {
            stopOwnedLocal()
            return failed("You reached the end of this journey.")
        }
        val owner = ListeningJourneyStore.owner(context) ?: return failed("Sign in to resume this journey.")
        if (!PermissionUtils.hasAudioStoragePermission(context)) {
            stopOwnedLocal()
            return failed("Allow phone audio access in Library.")
        }
        val match = withContext(Dispatchers.IO) {
            TuneMindInAppPlayer.findMatchingLocalAudio(context, track.title, track.artist)
        }
        return withContext(Dispatchers.Main.immediate) {
            val current = ListeningJourneyStore.active(context)
            if (ListeningJourneyStore.owner(context) != owner || current?.id != journey.id ||
                current.position != journey.position || current.nextTrack != track
            ) return@withContext failed("The journey changed. Open it again.")
            if (match == null) {
                stopOwnedLocal()
                return@withContext failed("${track.title} is unavailable in phone audio. Open it in your player.")
            }
            val uri = match.contentUri.toString()
            val started = if (localRun?.uri == uri && TuneMindInAppPlayer.currentUriFlow.value == uri) {
                TuneMindInAppPlayer.isPlaying() || TuneMindInAppPlayer.resume()
            } else {
                TuneMindInAppPlayer.playLocalUri(context, match.contentUri, match.title, match.artist, match.album, match.durationMs)
            }
            if (!started || !TuneMindInAppPlayer.isPlaying()) return@withContext failed("Could not start ${track.title}.")
            localRun = LocalRun(owner, journey.id, journey.position, uri)
            _localPosition.value = journey.id to journey.position
            PlaybackLaunchResult.DirectPlaybackLaunched(
                TuneMindInAppProvider.PROVIDER_ID, "Phone Audio", track.title, uri, "Playing ${track.title} from phone audio."
            )
        }
    }

    private suspend fun stopOwnedLocal() = withContext(Dispatchers.Main.immediate) {
        if (ownsLocalPlayback() && TuneMindInAppPlayer.isPlaying()) TuneMindInAppPlayer.pause()
        clearLocalRun()
    }

    suspend fun playUserSelected(
        context: Context,
        track: PlaylistTrackInput,
        provider: MusicProvider
    ): PlaybackLaunchResult {
        if (usesPhoneAudio(provider)) {
            val match = withContext(Dispatchers.IO) {
                TuneMindInAppPlayer.findMatchingLocalAudio(context, track.title, track.artist)
            } ?: return failed("Couldn't find ${track.title} in phone audio.")
            return withContext(Dispatchers.Main.immediate) {
                clearLocalRun()
                if (TuneMindInAppPlayer.playLocalUri(context, match.contentUri, match.title, match.artist, match.album, match.durationMs) &&
                    TuneMindInAppPlayer.isPlaying()
                ) PlaybackLaunchResult.DirectPlaybackLaunched(
                    TuneMindInAppProvider.PROVIDER_ID, "Phone Audio", track.title, match.contentUri.toString(), "Playing ${track.title}."
                ) else failed("Could not start ${track.title}.")
            }
        }

        val isSpotify = provider.providerId == SpotifyMusicProvider.PROVIDER_ID
        val isYouTube = provider.providerId == YouTubeMusicProvider.PROVIDER_ID
        val spotifyUri = MusicPlayerAutoLauncher.extractSpotifyTrackUri(track.spotify_uri)
        val videoId = track.ytm_video_id?.takeIf { Regex("^[A-Za-z0-9_-]{11}$").matches(it) }
        val resolved = if ((isSpotify && spotifyUri == null) || (isYouTube && videoId == null)) {
            withContext(Dispatchers.IO) {
                UniversalTrackResolver.resolveTrackBlocking(context, track.title, track.artist)
            }?.takeIf {
                journeyTrackKey(track) == journeyTrackKey(PlaylistTrackInput(it.cleanTitle, it.cleanArtist))
            }
        } else null
        val match = provider.resolveTrack(RecommendedTrack(
            id = track.track_id ?: journeyTrackKey(track), title = track.title, artist = track.artist,
            reason = track.reason.orEmpty(), confidence = 1f,
            spotifyUri = spotifyUri ?: MusicPlayerAutoLauncher.extractSpotifyTrackUri(resolved?.spotifyUri),
            providerTrackId = if (isYouTube) videoId ?: resolved?.ytmVideoId else null
        ))
        val destination = (match.deepLinkUri ?: match.webFallbackUrl)?.let(Uri::parse)
            ?.takeIf { it.scheme == "https" || (isSpotify && it.scheme == "spotify") }
        val providerPackage = provider.packageName.takeIf { it.isNotBlank() && it != "*" }
        return withContext(Dispatchers.Main.immediate) {
            val opened = destination?.let { uri ->
                open(context, Intent(Intent.ACTION_VIEW, uri).apply {
                    if (providerPackage != null) setPackage(providerPackage)
                }) || when {
                    uri.scheme == "https" -> open(context, Intent(Intent.ACTION_VIEW, uri))
                    isSpotify -> {
                        val trackId = uri.toString().substringAfter("spotify:track:")
                        open(context, Intent(Intent.ACTION_VIEW, Uri.parse("https://open.spotify.com/track/$trackId")))
                    }
                    else -> false
                }
            } ?: false
            val searched = opened || open(context, Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).apply {
                if (providerPackage != null) setPackage(providerPackage)
                putExtra(SearchManager.QUERY, match.searchQuery)
                putExtra(MediaStore.EXTRA_MEDIA_TITLE, match.title)
                putExtra(MediaStore.EXTRA_MEDIA_ARTIST, match.artist)
            })
            if (searched) {
                stopOwnedLocal()
                PlaybackLaunchResult.SearchHandoffLaunched(
                    provider.providerId, provider.displayName, match.searchQuery, "Opened in ${provider.displayName}."
                )
            } else failed("Couldn't open ${provider.displayName}.")
        }
    }

    fun externalPlaying(context: Context, track: PlaylistTrackInput, provider: MusicProvider): Boolean {
        if (provider.packageName.isBlank() || usesPhoneAudio(provider)) return false
        val actual = TuneMindListenerService.getActivePlaybackSnapshot(context, provider.packageName) ?: return false
        return actual.isPlaying && actual.packageName == provider.packageName &&
            journeyTrackKey(track) == journeyTrackKey(PlaylistTrackInput(actual.title, actual.artist))
    }

    private fun open(context: Context, intent: Intent): Boolean = runCatching {
        context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }.isSuccess

    private fun failed(reason: String) = PlaybackLaunchResult.LaunchFailed("listening_journey", reason)
}
