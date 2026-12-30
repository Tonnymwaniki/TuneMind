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
        val savedTargetPkg = runCatching {
            com.tunemind.app.data.auth.TuneMindAccountStorage
                .getUserPrefs(context, "tunemind_player_prefs")
                .getString("target_player_pkg", "")
                .orEmpty()
                .trim()
        }.getOrDefault("")
        val effectiveHint = preferred.trim().takeIf { it.isNotBlank() && it != "unknown_player" && it != "*" }
            ?: savedTargetPkg.takeIf { it.isNotBlank() && it != "unknown_player" && it != "*" }
            ?: ""
        if (effectiveHint.isBlank()) return registry.getProvider(registry.getPreferredProviderId())
        return resolveProviderByNameOrPackage(context, effectiveHint)
            ?: registry.getProvider(registry.getPreferredProviderId())
    }

    /**
     * Resolves a player by providerId, packageName, or friendly display name (e.g. "Boomplay",
     * "YouTube Music", "Audiomack", "Spotify", "Deezer", "Apple Music", "Phone Audio").
     */
    fun resolveProviderByNameOrPackage(context: Context, query: String?): MusicProvider? {
        val clean = query?.trim().orEmpty()
        if (clean.isBlank() || clean == "unknown_player" || clean == "*") return null
        val lower = clean.lowercase()
        val registry = MusicProviderRegistry.getInstance(context)
        val direct = registry.getProvider(clean)
        if (direct.providerId != GenericMusicProvider.PROVIDER_ID) return direct
        val installed = com.tunemind.app.ui.components.MusicPlayerUiHelper.filterMusicPlayers(
            context,
            registry.getInstalledProviders()
        )
        installed.firstOrNull {
            it.packageName.equals(clean, ignoreCase = true) ||
                it.providerId.equals(clean, ignoreCase = true) ||
                it.displayName.equals(clean, ignoreCase = true) ||
                com.tunemind.app.ui.components.MusicPlayerUiHelper.shortDisplayName(it).equals(clean, ignoreCase = true)
        }?.let { return it }
        // Friendly fuzzy match (e.g. "yt music" / "youtube music", "boomplay", "audiomack", "spotify", "phone audio")
        val normalized = when {
            lower.contains("youtube") || lower == "ytm" || lower == "yt music" -> YouTubeMusicProvider.PROVIDER_ID
            lower.contains("boomplay") -> BoomplayMusicProvider.PROVIDER_ID
            lower.contains("audiomack") -> AudiomackMusicProvider.PROVIDER_ID
            lower.contains("spotify") -> SpotifyMusicProvider.PROVIDER_ID
            lower.contains("phone audio") || lower.contains("local") || lower.contains("in-app") || lower.contains("tunemind") ->
                TuneMindInAppProvider.PROVIDER_ID
            else -> null
        }
        if (normalized != null) {
            val matched = installed.firstOrNull { it.providerId == normalized } ?: registry.getProvider(normalized)
            if (matched.providerId != GenericMusicProvider.PROVIDER_ID) return matched
        }
        return installed.firstOrNull {
            it.displayName.contains(clean, ignoreCase = true) ||
                it.packageName.contains(clean, ignoreCase = true)
        }
    }

    /** Picks the first installed external streaming player (excluding Phone Audio / TuneMind In-App). */
    fun firstInstalledExternalProvider(context: Context): MusicProvider? {
        val registry = MusicProviderRegistry.getInstance(context)
        val installed = com.tunemind.app.ui.components.MusicPlayerUiHelper.filterMusicPlayers(
            context,
            registry.getInstalledProviders()
        )
        return installed.firstOrNull { !usesPhoneAudio(it) && it.isInstalled(context) }
            ?: installed.firstOrNull { !usesPhoneAudio(it) }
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
        provider: MusicProvider,
        allowExternalFallback: Boolean = false
    ): PlaybackLaunchResult {
        var activeProvider = provider
        if (usesPhoneAudio(activeProvider)) {
            val match = withContext(Dispatchers.IO) {
                TuneMindInAppPlayer.findMatchingLocalAudio(context, track.title, track.artist)
            }
            if (match != null) {
                return withContext(Dispatchers.Main.immediate) {
                    clearLocalRun()
                    if (TuneMindInAppPlayer.playLocalUri(context, match.contentUri, match.title, match.artist, match.album, match.durationMs) &&
                        TuneMindInAppPlayer.isPlaying()
                    ) PlaybackLaunchResult.DirectPlaybackLaunched(
                        TuneMindInAppProvider.PROVIDER_ID, "Phone Audio", track.title, match.contentUri.toString(), "Playing ${track.title}."
                    ) else failed("Could not start ${track.title}.")
                }
            }
            if (!allowExternalFallback) {
                return failed("Couldn't find ${track.title} in phone audio.")
            }
            activeProvider = firstInstalledExternalProvider(context)
                ?: return failed("Couldn't find ${track.title} in phone audio.")
        }

        val isSpotify = activeProvider.providerId == SpotifyMusicProvider.PROVIDER_ID ||
            activeProvider.packageName.equals(SpotifyMusicProvider.SPOTIFY_PACKAGE, ignoreCase = true)
        val isYouTube = activeProvider.providerId == YouTubeMusicProvider.PROVIDER_ID ||
            activeProvider.packageName.equals(YouTubeMusicProvider.YTM_PACKAGE, ignoreCase = true)
        val isBoomplay = activeProvider.providerId == BoomplayMusicProvider.PROVIDER_ID ||
            activeProvider.packageName.contains("boomplay", ignoreCase = true)
        val isAudiomack = activeProvider.providerId == AudiomackMusicProvider.PROVIDER_ID ||
            activeProvider.packageName.equals(AudiomackMusicProvider.AUDIOMACK_PACKAGE, ignoreCase = true)
        val isDeezer = activeProvider.packageName.contains("deezer", ignoreCase = true)
        val isAppleMusic = activeProvider.packageName.contains("apple", ignoreCase = true)
        val isSoundCloud = activeProvider.packageName.contains("soundcloud", ignoreCase = true)

        val spotifyUri = MusicPlayerAutoLauncher.extractSpotifyTrackUri(track.spotify_uri)
        val videoId = track.ytm_video_id?.takeIf { Regex("^[A-Za-z0-9_-]{11}$").matches(it) }
        val cardUrl = RecordingLinks.forPlayer(activeProvider.packageName, track.providerLinks)
        val directCard = cardUrl?.takeUnless(RecordingLinks::search)
        val needsCatalogLookup = directCard == null && ((isSpotify && spotifyUri == null) ||
            (isYouTube && videoId == null) ||
            isDeezer || isAudiomack)
        val resolved = if (needsCatalogLookup && track.title.isNotBlank()) {
            withContext(Dispatchers.IO) {
                UniversalTrackResolver.resolveTrackBlocking(context, track.title, track.artist)
            }?.takeIf {
                journeyTrackKey(track) == journeyTrackKey(PlaylistTrackInput(it.cleanTitle, it.cleanArtist)) ||
                    UniversalTrackResolver.isStrictTitleArtistMatch(track.title, track.artist, it.cleanTitle, it.cleanArtist)
            }
        } else null

        val cleanQuery = listOf(
            MusicPlayerAutoLauncher.sanitizeTrackTitleForPlay(track.title),
            MusicPlayerAutoLauncher.sanitizeArtistForPlay(track.artist)
        ).filter { it.isNotBlank() }.joinToString(" ").ifBlank { "${track.title} ${track.artist}".trim() }
        val encodedQuery = Uri.encode(cleanQuery)

        val match = activeProvider.resolveTrack(RecommendedTrack(
            id = track.track_id ?: journeyTrackKey(track), title = track.title, artist = track.artist,
            reason = track.reason.orEmpty(), confidence = 1f,
            spotifyUri = if (isSpotify) (spotifyUri ?: MusicPlayerAutoLauncher.extractSpotifyTrackUri(resolved?.spotifyUri, resolved)) else null,
            providerTrackId = if (isYouTube) (videoId ?: resolved?.ytmVideoId) else null
        ))

        val providerPackage = when {
            isBoomplay -> BoomplayMusicProvider().resolveInstalledPackage(context)
                ?: activeProvider.packageName.takeIf { it.isNotBlank() && it != "*" }
            else -> activeProvider.packageName.takeIf { it.isNotBlank() && it != "*" }
        }
        val isInstalled = providerPackage != null && runCatching {
            context.packageManager.getPackageInfo(providerPackage, 0)
        }.isSuccess

        // Build ordered candidate URIs tailored specifically to the user's chosen music player.
        val candidateUris = buildList<Uri> {
            directCard?.let { add(Uri.parse(it)) }
            when {
                isSpotify -> {
                    val exactSp = match.deepLinkUri?.takeIf { it.startsWith("spotify:track:", ignoreCase = true) }
                    if (exactSp != null) {
                        add(Uri.parse(exactSp))
                        val tid = exactSp.substringAfter("spotify:track:")
                        if (tid.isNotBlank()) add(Uri.parse("https://open.spotify.com/track/$tid"))
                    }
                    if (encodedQuery.isNotBlank()) {
                        add(Uri.parse("spotify:search:$encodedQuery"))
                        add(Uri.parse("https://open.spotify.com/search/$encodedQuery"))
                    }
                }
                isYouTube -> {
                    val ytmId = videoId ?: resolved?.ytmVideoId?.takeIf { Regex("^[A-Za-z0-9_-]{11}$").matches(it) }
                    if (ytmId != null) {
                        add(Uri.parse("https://music.youtube.com/watch?v=$ytmId"))
                    }
                    if (encodedQuery.isNotBlank()) {
                        add(Uri.parse("https://music.youtube.com/search?q=$encodedQuery"))
                    }
                }
                isBoomplay -> {
                    if (encodedQuery.isNotBlank()) {
                        add(Uri.parse("boomplay://search?keyword=$encodedQuery"))
                        add(Uri.parse("https://www.boomplay.com/search/$encodedQuery"))
                    }
                }
                isAudiomack -> {
                    resolved?.audiomackUrl?.takeIf { it.startsWith("https://") }?.let { add(Uri.parse(it)) }
                    if (encodedQuery.isNotBlank()) {
                        add(Uri.parse("audiomack://search?q=$encodedQuery"))
                        add(Uri.parse("https://audiomack.com/search?q=$encodedQuery"))
                    }
                }
                isDeezer -> {
                    resolved?.deezerUrl?.takeIf { it.startsWith("https://") }?.let { add(Uri.parse(it)) }
                    if (encodedQuery.isNotBlank()) {
                        add(Uri.parse("https://www.deezer.com/search/$encodedQuery"))
                    }
                }
                isAppleMusic -> {
                    if (encodedQuery.isNotBlank()) {
                        add(Uri.parse("https://music.apple.com/search?term=$encodedQuery"))
                    }
                }
                isSoundCloud -> {
                    if (encodedQuery.isNotBlank()) {
                        add(Uri.parse("https://soundcloud.com/search?q=$encodedQuery"))
                    }
                }
                else -> {
                    if (cardUrl != null) {
                        if (directCard == null) add(Uri.parse(cardUrl))
                        return@buildList
                    }
                    match.deepLinkUri?.takeIf { it.isNotBlank() }?.let { runCatching { add(Uri.parse(it)) } }
                    match.webFallbackUrl?.takeIf { it.startsWith("https://") }?.let { runCatching { add(Uri.parse(it)) } }
                }
            }
        }

        val effectiveQuery = cleanQuery.ifBlank { match.searchQuery }
        val hasExactDeepLink = directCard != null || (isSpotify && match.deepLinkUri?.startsWith("spotify:track:", ignoreCase = true) == true) ||
            (isYouTube && (videoId != null || resolved?.ytmVideoId != null)) ||
            (isDeezer && !resolved?.deezerUrl.isNullOrBlank()) ||
            (isAudiomack && !resolved?.audiomackUrl.isNullOrBlank())

        return withContext(Dispatchers.Main.immediate) {
            var openedSearch = false
            fun tryMediaPlaySearch(): Boolean {
                if (!isInstalled || providerPackage == null || effectiveQuery.isBlank()) return false
                val intent = Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH).apply {
                    setPackage(providerPackage)
                    putExtra(SearchManager.QUERY, effectiveQuery)
                    putExtra(MediaStore.EXTRA_MEDIA_FOCUS, "vnd.android.cursor.item/audio")
                    if (track.title.isNotBlank()) putExtra(MediaStore.EXTRA_MEDIA_TITLE, track.title)
                    if (track.artist.isNotBlank()) putExtra(MediaStore.EXTRA_MEDIA_ARTIST, track.artist)
                    putExtra(Intent.EXTRA_REFERRER, Uri.parse("android-app://${context.packageName}"))
                }
                return (intent.resolveActivity(context.packageManager) != null && open(context, intent)).also { openedSearch = it }
            }

            fun tryCandidateUrisInApp(): Boolean {
                if (!isInstalled || providerPackage == null) return false
                for (uri in candidateUris) {
                    val targeted = Intent(Intent.ACTION_VIEW, uri).setPackage(providerPackage)
                    if (targeted.resolveActivity(context.packageManager) != null && open(context, targeted)) {
                        openedSearch = uri.toString().contains("search", ignoreCase = true)
                        return true
                    }
                }
                return false
            }

            fun tryWebFallback(): Boolean {
                for (uri in candidateUris) {
                    if (uri.scheme == "https" && open(context, Intent(Intent.ACTION_VIEW, uri))) {
                        openedSearch = uri.toString().contains("search", ignoreCase = true)
                        return true
                    }
                }
                return false
            }

            // 1. If we have a verified exact track URL/URI for this player, open it directly in the app first!
            // 2. Otherwise prefer MEDIA_PLAY_FROM_SEARCH in the installed app (starts search/play natively inside
            //    Spotify, YouTube Music, Boomplay, Audiomack, Deezer, OEM players), then deep links, then web URL.
            val launched = if (hasExactDeepLink) {
                tryCandidateUrisInApp() || tryMediaPlaySearch() || tryWebFallback()
            } else {
                tryMediaPlaySearch() || tryCandidateUrisInApp() || tryWebFallback() ||
                    (isInstalled && providerPackage != null &&
                        context.packageManager.getLaunchIntentForPackage(providerPackage)?.let { open(context, it) } == true)
            }

            val displayLabel = com.tunemind.app.ui.components.MusicPlayerUiHelper.shortDisplayName(activeProvider)
            if (launched) {
                stopOwnedLocal()
                PlaybackLaunchResult.SearchHandoffLaunched(
                    activeProvider.providerId, displayLabel, effectiveQuery,
                    if (openedSearch) "Sent a search to $displayLabel." else "Opened in $displayLabel."
                )
            } else failed("Couldn't open $displayLabel.")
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
