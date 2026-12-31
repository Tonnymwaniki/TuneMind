package com.tunemind.app.provider

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.provider.MediaStore
import android.util.Log
import com.tunemind.app.domain.recommendation.RecommendedTrack

/**
 * Registry and orchestrator for all external music providers, unpopular third-party/OEM players,
 * and local phone audio files.
 * Dynamically queries Android system to discover every audio player installed on the user's phone.
 */
class MusicProviderRegistry(
    private val context: Context,
    private val prefs: SharedPreferences? = null
) {
    private fun activePrefs(): SharedPreferences {
        return prefs ?: com.tunemind.app.data.auth.TuneMindAccountStorage.getUserPrefs(context, PREFS_NAME)
    }
    private val staticProviders: List<MusicProvider> = listOf(
        SpotifyMusicProvider(),
        YouTubeMusicProvider(),
        BoomplayMusicProvider(),
        AudiomackMusicProvider(),
        LocalFilesAudioProvider(),
        GenericMusicProvider()
    )

    /** Returns all static registered providers. */
    fun getAllProviders(): List<MusicProvider> = staticProviders

    /**
     * Dynamically queries Android system to find EVERY music app, audio player,
     * or phone files audio player installed on this phone.
     */
    fun getInstalledProviders(): List<MusicProvider> {
        val result = mutableListOf<MusicProvider>()
        val seenPackages = mutableSetOf<String>()

        // 1. Add known installed streaming services (TuneMind is not a music player — never expose tunemind_inapp)
        for (provider in staticProviders) {
            if (provider.providerId != GenericMusicProvider.PROVIDER_ID &&
                provider.providerId != LocalFilesAudioProvider.PROVIDER_ID &&
                provider.providerId != TuneMindInAppProvider.PROVIDER_ID &&
                provider.isInstalled(context)
            ) {
                result.add(provider)
                if (provider.packageName != "*") {
                    seenPackages.add(provider.packageName)
                }
            }
        }
        // Always include Spotify so every user finds Spotify as the default unless changed in Playback Output
        if (result.none { it.providerId == SpotifyMusicProvider.PROVIDER_ID }) {
            result.add(0, SpotifyMusicProvider())
        }

        // 2. Discover ANY unpopular, regional, or OEM player installed on the phone
        try {
            val pm = context.packageManager
            val searchIntents = listOf(
                Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_APP_MUSIC),
                Intent(MediaStore.INTENT_ACTION_MEDIA_PLAY_FROM_SEARCH),
                Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(Uri.parse("content://media/external/audio/media"), "audio/*")
                },
                Intent(Intent.ACTION_VIEW).apply {
                    setDataAndType(Uri.parse("content://media/external/audio/media"), "audio/mpeg")
                }
            )

            for (intent in searchIntents) {
                val matches = pm.queryIntentActivities(intent, 0)
                for (info in matches) {
                    val pkg = info.activityInfo?.packageName ?: continue
                    if (pkg == context.packageName || seenPackages.contains(pkg)) continue
                    seenPackages.add(pkg)

                    val appLabel = runCatching { info.loadLabel(pm).toString() }.getOrNull()
                        ?.takeIf { it.isNotBlank() } ?: pkg

                    result.add(
                        InstalledAppMusicProvider(
                            packageName = pkg,
                            displayName = appLabel,
                            providerId = "pkg_$pkg"
                        )
                    )
                }
            }
        } catch (_: Exception) {}

        // 3. Ensure Local Phone Audio Files option is always present
        if (result.none { it.providerId == LocalFilesAudioProvider.PROVIDER_ID }) {
            result.add(LocalFilesAudioProvider())
        }

        return if (result.isEmpty()) listOf(SpotifyMusicProvider()) else result
    }

    /** True if the user has explicitly selected a default player. */
    fun hasExplicitDefault(): Boolean {
        val saved = activePrefs().getString(KEY_PREFERRED_PROVIDER, null)
        return !saved.isNullOrBlank() && saved != TuneMindInAppProvider.PROVIDER_ID
    }

    /**
     * True if TuneMind should prompt the user to choose their music player before playing.
     * Defaults to false because Spotify is the clean default unless changed in Playback Output.
     */
    fun isAlwaysAskEnabled(): Boolean {
        return activePrefs().getBoolean(KEY_ALWAYS_ASK, false)
    }

    /** Toggles the 'Always ask before playing' preference. */
    fun setAlwaysAskEnabled(enabled: Boolean) {
        activePrefs().edit().putBoolean(KEY_ALWAYS_ASK, enabled).apply()
    }

    /** Returns the user's preferred music provider ID — always defaults to Spotify unless changed in Playback Output. */
    fun getPreferredProviderId(): String {
        val saved = activePrefs().getString(KEY_PREFERRED_PROVIDER, null)
        if (!saved.isNullOrBlank() && saved != TuneMindInAppProvider.PROVIDER_ID) {
            val p = getProvider(saved)
            if (p.providerId == SpotifyMusicProvider.PROVIDER_ID || p.isInstalled(context)) return saved
        }
        if (saved == TuneMindInAppProvider.PROVIDER_ID) {
            activePrefs().edit().putString(KEY_PREFERRED_PROVIDER, SpotifyMusicProvider.PROVIDER_ID).apply()
        }
        return SpotifyMusicProvider.PROVIDER_ID
    }

    /** Updates the user's preferred music provider ID. */
    fun setPreferredProviderId(providerId: String) {
        activePrefs().edit()
            .putString(KEY_PREFERRED_PROVIDER, providerId)
            .putBoolean(KEY_ALWAYS_ASK, false)
            .apply()
    }

    /** Saves player choice and optionally remembers as permanent default. */
    fun selectPlayer(providerId: String, rememberAsDefault: Boolean) {
        if (rememberAsDefault) {
            setPreferredProviderId(providerId)
        }
    }

    /** Resets the default player choice so the dialog prompts again. */
    fun resetDefaultPlayer() {
        activePrefs().edit()
            .remove(KEY_PREFERRED_PROVIDER)
            .putBoolean(KEY_ALWAYS_ASK, true)
            .apply()
    }

    /** Finds a provider by ID or dynamic package or returns the generic fallback. */
    fun getProvider(providerId: String): MusicProvider {
        // Check static providers
        staticProviders.firstOrNull { it.providerId == providerId }?.let { return it }

        // Check dynamic installed providers
        getInstalledProviders().firstOrNull { it.providerId == providerId }?.let { return it }

        // If providerId starts with "pkg_", extract package
        if (providerId.startsWith("pkg_")) {
            val pkg = providerId.removePrefix("pkg_")
            val pm = context.packageManager
            val label = runCatching {
                val appInfo = pm.getApplicationInfo(pkg, 0)
                pm.getApplicationLabel(appInfo).toString()
            }.getOrNull() ?: pkg
            return InstalledAppMusicProvider(packageName = pkg, displayName = label, providerId = providerId)
        }

        return if (providerId == LocalFilesAudioProvider.PROVIDER_ID) LocalFilesAudioProvider() else GenericMusicProvider()
    }

    /**
     * Resolves a recommended track and launches it through the requested or preferred provider.
     * Respects user preference, installed apps, and provider capabilities.
     */
    fun launchRecommendation(track: RecommendedTrack, explicitProviderId: String? = null): PlaybackLaunchResult {
        val targetProviderId = explicitProviderId ?: getPreferredProviderId()
        val provider = getProvider(targetProviderId)
        val match = provider.resolveTrack(track)
        return provider.launchPlayback(context, match)
    }

    companion object {
        private const val PREFS_NAME = "tunemind_provider_prefs"
        const val KEY_PREFERRED_PROVIDER = "preferred_music_provider"
        const val KEY_ALWAYS_ASK = "always_ask_music_player"

        @Volatile
        private var INSTANCE: MusicProviderRegistry? = null

        fun getInstance(context: Context): MusicProviderRegistry {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: MusicProviderRegistry(context.applicationContext).also { INSTANCE = it }
            }
        }
    }
}

/**
 * Option 3 — Built-In Native TuneMind In-App Audio Provider.
 * Plays local device audio or Spotify preview URLs directly inside TuneMind with zero external app switching.
 */
class TuneMindInAppProvider : MusicProvider {
    override val providerId: String = PROVIDER_ID
    override val displayName: String = "TuneMind In-App Player (Built-In)"
    override val packageName: String = "com.tunemind.app"

    override val supportedCapabilities: Set<ProviderCapability> = setOf(
        ProviderCapability.CAN_DEEP_LINK,
        ProviderCapability.CAN_CONTROL_ACTIVE_SESSION,
        ProviderCapability.CAN_REPORT_PLAYBACK
    )

    override fun isInstalled(context: Context): Boolean = true

    override fun resolveTrack(track: RecommendedTrack): TrackMatch {
        val query = "${track.artist} ${track.title}".trim()
        return TrackMatch(
            providerId = providerId,
            providerDisplayName = displayName,
            title = track.title,
            artist = track.artist,
            providerTrackId = track.providerTrackId,
            deepLinkUri = track.spotifyUri ?: track.providerTrackId,
            webFallbackUrl = null,
            searchQuery = query,
            confidence = track.confidence
        )
    }

    override fun launchPlayback(context: Context, match: TrackMatch): PlaybackLaunchResult {
        // 0. If user has connected Spotify Premium Direct Connect, play the FULL song silently on Spotify first!
        if (SpotifyPremiumConnectManager.isConnectedAndPremium(context)) {
            try {
                TuneMindInAppPlayer.pause()
                TuneMindYouTubeEmbedController.pause()
            } catch (_: Throwable) {}

            when (
                val connectRes = SpotifyPremiumConnectManager.playTrackSilently(
                    context = context,
                    title = match.title,
                    artist = match.artist,
                    query = match.searchQuery,
                    spotifyUri = match.deepLinkUri
                )
            ) {
                is SpotifyPlayResult.Success -> {
                    return PlaybackLaunchResult.DirectPlaybackLaunched(
                        providerId = SpotifyMusicProvider.PROVIDER_ID,
                        providerDisplayName = "Spotify",
                        trackTitle = match.title,
                        destinationUri = connectRes.trackUri,
                        message = "Playing '${match.title}' silently on Spotify (${connectRes.deviceName}) without leaving TuneMind."
                    )
                }
                is SpotifyPlayResult.NoActiveDevice -> {
                    // Stay inside TuneMind! Fall cleanly to Local Audio -> Audius -> Built-In Full YouTube Player.
                    Log.i("TuneMindInAppProvider", "Spotify Connect offline (${connectRes.message}); continuing to in-app full-song tiers without leaving TuneMind.")
                }
                else -> Unit
            }
        }

        // 1. Try local device audio file next
        if (TuneMindInAppPlayer.playLocalMatch(context, match.title, match.artist)) {
            val localUri = TuneMindInAppPlayer.currentUriFlow.value ?: "content://media/external/audio/media"
            return PlaybackLaunchResult.DirectPlaybackLaunched(
                providerId = providerId,
                providerDisplayName = displayName,
                trackTitle = match.title,
                destinationUri = localUri,
                message = "Playing '${match.title}' inside TuneMind's built-in audio engine."
            )
        }

        // 2. Resolve open metadata; never play Audius streams. Built-in YouTube plays ONLY if user chose YouTube Music.
        val resolved = UniversalTrackResolver.resolveTrackBlocking(
            context = context,
            cleanTitle = match.title,
            cleanArtist = match.artist,
            fullQuery = match.searchQuery
        )

        val preferredId = MusicProviderRegistry.getInstance(context).getPreferredProviderId()
        val ytmChosen = preferredId == YouTubeMusicProvider.PROVIDER_ID
        val ytmVideoId = resolved?.ytmVideoId?.takeIf { it.isNotBlank() }
            ?: match.providerTrackId?.trim()?.takeIf { Regex("^[A-Za-z0-9_-]{11}$").matches(it) }

        if (ytmChosen && ytmVideoId != null && TuneMindYouTubeEmbedController.startVideo(
                context = context,
                videoId = ytmVideoId,
                title = match.title,
                artist = match.artist,
                album = resolved?.albumName,
                previewFallback = null,
                fallbackExternalPkg = YouTubeMusicProvider.YTM_PACKAGE,
                fallbackExternalName = "YouTube Music"
            )
        ) {
            return PlaybackLaunchResult.DirectPlaybackLaunched(
                providerId = YouTubeMusicProvider.PROVIDER_ID,
                providerDisplayName = "YouTube Music",
                trackTitle = match.title,
                destinationUri = "https://music.youtube.com/watch?v=$ytmVideoId",
                message = "Playing '${match.title}' inside TuneMind's built-in YouTube player."
            )
        }

        // 3. Hand off directly to the user's detected installed music app (Spotify Free, Boomplay, Audiomack, etc.)
        val preferredProvider = MusicProviderRegistry.getInstance(context)
            .let { reg -> reg.getInstalledProviders().firstOrNull { it.providerId == reg.getPreferredProviderId() && it.providerId != PROVIDER_ID }
                ?: reg.getInstalledProviders().firstOrNull { it.providerId != PROVIDER_ID && it.providerId != LocalFilesAudioProvider.PROVIDER_ID } }
        val fallbackPkg = preferredProvider?.packageName ?: SpotifyMusicProvider.SPOTIFY_PACKAGE
        val fallbackName = preferredProvider?.displayName ?: "Spotify"
        val exactSpotifyUri = if (fallbackPkg == SpotifyMusicProvider.SPOTIFY_PACKAGE) {
            MusicPlayerAutoLauncher.extractSpotifyTrackUri(match.deepLinkUri, resolved)
                ?: if (SpotifyPremiumConnectManager.isConnected(context)) {
                    SpotifyPremiumConnectManager.searchExactTrackUri(
                        context = context,
                        title = match.title,
                        artist = match.artist,
                        query = match.searchQuery
                    )
                } else null
        } else null

        val rec = RecommendedTrack(
            id = exactSpotifyUri ?: resolved?.trackId ?: match.providerTrackId ?: match.title,
            title = match.title,
            artist = match.artist,
            reason = "Opening track in $fallbackName",
            confidence = match.confidence,
            spotifyUri = exactSpotifyUri
        )
        return MusicPlayerAutoLauncher.launchWithAutoPlay(
            context = context,
            providerId = preferredProvider?.providerId ?: SpotifyMusicProvider.PROVIDER_ID,
            displayName = fallbackName,
            packageName = fallbackPkg,
            track = rec,
            query = match.searchQuery,
            deepLinkUri = exactSpotifyUri ?: match.deepLinkUri,
            neverOpenExternalApp = false
        )
    }

    companion object {
        const val PROVIDER_ID = "tunemind_inapp"
    }
}
