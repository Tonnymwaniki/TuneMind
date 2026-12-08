package com.tunemind.app.domain.model

import java.security.MessageDigest
import java.util.Locale

enum class RecordingVersion(val wireValue: String, val badgeLabel: String?) {
    STUDIO("studio", null),
    LIVE("live", "Live"),
    REMIX("remix", "Remix"),
    ACOUSTIC("acoustic", "Acoustic"),
    REMASTER("remaster", "Remaster"),
    COVER("cover", "Cover"),
    RADIO_EDIT("radio_edit", "Radio Edit"),
    DELUXE("deluxe", "Deluxe"),
    INSTRUMENTAL("instrumental", "Instrumental"),
    SPED_UP("sped_up", "Sped Up"),
    SLOWED("slowed", "Slowed"),
    UNKNOWN("unknown", null);

    companion object {
        fun fromWire(raw: String?): RecordingVersion {
            val clean = raw?.trim()?.lowercase(Locale.ROOT)?.replace(Regex("[\\s-]+"), "_").orEmpty()
            return entries.firstOrNull { it.wireValue == clean } ?: UNKNOWN
        }
    }
}

enum class IdentityStatus(val wireValue: String) {
    VERIFIED("verified"),
    PROVISIONAL("provisional"),
    AMBIGUOUS("ambiguous")
}

data class CanonicalTrackIdentity(
    val trackId: String,
    val spotifyUri: String? = null,
    val recordingId: String = "",
    val canonicalTitle: String = "",
    val primaryArtistName: String = "",
    val recordingVersion: RecordingVersion = RecordingVersion.STUDIO,
    val versionQualifier: String = "",
    val versionAwareKey: String = "",
    val normalizedMatchKey: String = "",
    val identityConfidence: Double = 0.85,
    val identityStatus: IdentityStatus = IdentityStatus.PROVISIONAL
)

/**
 * Shared canonical track & recording identity resolver across Android Room entities,
 * ViewModel state, Compose cards, and Backend/Supabase telemetry sync.
 *
 * Guarantees:
 * - Every unique recording gets a stable canonical `tm_recording_<24hex>` ID matching backend TS byte-for-byte.
 * - Distinct recording versions (Live, Remix, Acoustic, Cover, Remastered, etc.) stay distinct.
 * - `spotifyUri` is ONLY populated with genuine `spotify:track:<alphanumeric_id>` URIs.
 * - Ephemeral UI Compose keys (`hist_...`, `sp_like_...`, `vault_...`, `rec_...`) are rejected.
 */
object TrackIdentityResolver {

    private val SPOTIFY_URI_RE = Regex("^spotify:track:([A-Za-z0-9]+)$", RegexOption.IGNORE_CASE)
    private val SPOTIFY_OPEN_URL_RE = Regex("^https?://open\\.spotify\\.com/track/([A-Za-z0-9]+).*$", RegexOption.IGNORE_CASE)
    private val SPOTIFY_BASE62_RE = Regex("^[A-Za-z0-9]{22}$")
    private val TM_RECORDING_RE = Regex("^tm_recording_[a-z0-9]{12,32}$", RegexOption.IGNORE_CASE)

    fun isTmRecordingId(raw: String?): Boolean {
        val trimmed = raw?.trim().orEmpty()
        return trimmed.isNotEmpty() && TM_RECORDING_RE.matches(trimmed)
    }

    fun normalizePlatform(raw: String?): String {
        val clean = raw?.trim()?.lowercase(Locale.ROOT).orEmpty()
        if (clean.isEmpty() || clean == "unknown" || clean == "unknown_player" || clean == "music_player" || clean == "music app") {
            return "unknown"
        }
        return when {
            clean == "com.spotify.music" || clean == "spotify" || clean.contains("spotify") -> "spotify"
            clean == "com.afmobi.boomplay" || clean == "com.boomplay.music" || clean.contains("boomplay") -> "boomplay"
            clean == "com.audiomack" || clean.contains("audiomack") -> "audiomack"
            clean == "com.google.android.apps.youtube.music" || clean == "com.google.android.youtube" || clean == "ytm" || clean.contains("youtube") -> "youtube_music"
            clean == "com.apple.android.music" || clean.contains("apple") -> "apple_music"
            clean == "deezer.android.app" || clean.contains("deezer") -> "deezer"
            clean == "com.soundcloud.android" || clean.contains("soundcloud") -> "soundcloud"
            clean == "tunemind_inapp" || clean == "tunemind_preview" || clean.contains("tunemind") -> "tunemind_inapp"
            else -> "other"
        }
    }

    fun getReliablePlatformDisplayName(raw: String?): String? {
        return when (normalizePlatform(raw)) {
            "spotify" -> "Spotify"
            "boomplay" -> "Boomplay"
            "audiomack" -> "Audiomack"
            "youtube_music" -> "YouTube Music"
            "apple_music" -> "Apple Music"
            "deezer" -> "Deezer"
            "soundcloud" -> "SoundCloud"
            "tunemind_inapp" -> "TuneMind"
            else -> null
        }
    }

    private val UI_LIST_KEY_PREFIXES = listOf(
        "hist_",
        "sp_like_",
        "sp_pl_",
        "sp_seed_",
        "vault_",
        "cap_",
        "fy_",
        "np_",
        "search_",
        "rec_",
        "local_",
        "memory:",
        "live_"
    )

    fun isSpotifyTrackUri(raw: String?): Boolean {
        val trimmed = raw?.trim().orEmpty()
        return trimmed.isNotEmpty() && SPOTIFY_URI_RE.matches(trimmed)
    }

    fun extractSpotifyBase62Id(raw: String?): String? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        SPOTIFY_URI_RE.matchEntire(trimmed)?.groupValues?.getOrNull(1)?.let { return it }
        SPOTIFY_OPEN_URL_RE.matchEntire(trimmed)?.groupValues?.getOrNull(1)?.let { return it }
        if (SPOTIFY_BASE62_RE.matches(trimmed)) return trimmed
        return null
    }

    fun normalizeSpotifyUri(raw: String?): String? {
        val id = extractSpotifyBase62Id(raw) ?: return null
        return "spotify:track:$id"
    }

    private val RE_NON_ALNUM = Regex("[^a-z0-9]+")
    private val RE_PARENS = Regex("\\s*\\([^)]*\\)")
    private val RE_BRACKETS = Regex("\\s*\\[[^\\]]*\\]")
    private val RE_FEAT_TITLE = Regex("\\s+(feat\\.?|ft\\.?|featuring|with)\\s+.*$")
    private val RE_SUFFIX_DASH = Regex("\\s+-\\s+((\\d{4}\\s+)?remaster(ed)?|radio edit|single version|live|deluxe|acoustic|explicit|clean|remix|instrumental|official\\s+(audio|video|lyric.*)|lyric\\s+video|audio|video).*$")
    private val RE_ARTIST_SPLIT = Regex("\\s*(,|&|;|/|feat\\.?|ft\\.?|featuring|\\bx\\b|\\bwith\\b)\\s*")
    private val RE_BRACKET_EXTRACT = Regex("[\\(\\[]([^\\)\\]]+)[\\)\\]]")
    private val RE_DASH_SUFFIX_EXTRACT = Regex("\\s+-\\s+(.+)$")
    private val RE_IGNORE_CLAUSE = Regex("^(feat\\.?|ft\\.?|featuring|with|explicit|clean|official\\s+(audio|video|lyric.*)|lyric\\s+video|audio|video)\\b", RegexOption.IGNORE_CASE)

    private val VERSION_RULES: List<Pair<RecordingVersion, Regex>> = listOf(
        RecordingVersion.LIVE to Regex("\\b(live(\\s+at\\b|\\s+in\\b|\\s+from\\b|\\s+version|\\s+session)?|unplugged)\\b", RegexOption.IGNORE_CASE),
        RecordingVersion.ACOUSTIC to Regex("\\b(acoustic|stripped(\\s+version)?)\\b", RegexOption.IGNORE_CASE),
        RecordingVersion.REMIX to Regex("\\b(remix|rmx|vip\\s*mix|club\\s*mix|dub\\s*mix|bootleg|rework)\\b", RegexOption.IGNORE_CASE),
        RecordingVersion.COVER to Regex("\\b(cover|tribute\\s+to)\\b", RegexOption.IGNORE_CASE),
        RecordingVersion.INSTRUMENTAL to Regex("\\b(instrumental|karaoke)\\b", RegexOption.IGNORE_CASE),
        RecordingVersion.SPED_UP to Regex("\\b(sped\\s*up|nightcore)\\b", RegexOption.IGNORE_CASE),
        RecordingVersion.SLOWED to Regex("\\b(slowed(\\s*\\+?\\s*reverb)?)\\b", RegexOption.IGNORE_CASE),
        RecordingVersion.REMASTER to Regex("\\b((\\d{4}\\s+)?remaster(ed)?)\\b", RegexOption.IGNORE_CASE),
        RecordingVersion.RADIO_EDIT to Regex("\\b(radio\\s+edit|single\\s+version)\\b", RegexOption.IGNORE_CASE),
        RecordingVersion.DELUXE to Regex("\\b(deluxe(\\s+edition)?)\\b", RegexOption.IGNORE_CASE)
    )

    data class RecordingVersionInfo(
        val version: RecordingVersion,
        val qualifier: String
    )

    data class VersionAwareKeyResult(
        val key: String,
        val version: RecordingVersion,
        val qualifier: String
    )

    fun slugifyPart(raw: String?, fallback: String = "unknown"): String {
        val cleaned = raw.orEmpty()
            .trim()
            .lowercase()
            .replace(RE_NON_ALNUM, "_")
            .trim('_')
        return cleaned.ifEmpty { fallback }
    }

    fun buildDeterministicTrackId(
        title: String?,
        artist: String?,
        prefix: String = "trk"
    ): String {
        val titleSlug = slugifyPart(title, "untitled").take(48)
        val artistSlug = slugifyPart(artist, "unknown").take(36)
        return "$prefix:$artistSlug::$titleSlug"
    }

    private val NON_ARTIST_PLACEHOLDERS = setOf(
        "unknown",
        "unknown artist",
        "your library",
        "various artists",
        "music",
        "playlist",
        "tunemind playlist",
        "device audio",
        "discovery",
        "music app",
        "spotify",
        "youtube music",
        "boomplay",
        "audiomack"
    )

    fun normalizedTitleOnly(title: String?): String {
        if (title.isNullOrBlank()) return ""
        return title
            .trim()
            .lowercase()
            .replace(RE_PARENS, "")
            .replace(RE_BRACKETS, "")
            .replace(RE_FEAT_TITLE, "")
            .replace(RE_SUFFIX_DASH, "")
            .replace(RE_NON_ALNUM, " ")
            .trim()
    }

    fun extractRecordingVersionInfo(
        title: String? = null,
        album: String? = null,
        explicitVersion: String? = null
    ): RecordingVersionInfo {
        val explicit = explicitVersion?.let { RecordingVersion.fromWire(it) }
        val rawTitle = title?.trim().orEmpty()
        if (rawTitle.isEmpty() && (explicit == null || explicit == RecordingVersion.UNKNOWN)) {
            return RecordingVersionInfo(RecordingVersion.UNKNOWN, "")
        }

        val modifierSegments = mutableListOf<String>()
        for (m in RE_BRACKET_EXTRACT.findAll(rawTitle)) {
            val inner = m.groupValues.getOrNull(1)?.trim().orEmpty()
            if (inner.isNotEmpty() && !RE_IGNORE_CLAUSE.containsMatchIn(inner)) {
                modifierSegments.add(inner)
            }
        }
        RE_DASH_SUFFIX_EXTRACT.find(rawTitle)?.groupValues?.getOrNull(1)?.trim()?.let { seg ->
            if (seg.isNotEmpty() && !RE_IGNORE_CLAUSE.containsMatchIn(seg)) {
                modifierSegments.add(seg)
            }
        }

        for (seg in modifierSegments) {
            for ((version, regex) in VERSION_RULES) {
                if (regex.containsMatchIn(seg)) {
                    val qualifier = slugifyPart(seg, version.wireValue).take(48)
                    val resolved = if (explicit != null && explicit != RecordingVersion.UNKNOWN) explicit else version
                    return RecordingVersionInfo(resolved, qualifier)
                }
            }
        }

        if (!album.isNullOrBlank() && Regex("\\blive\\b", RegexOption.IGNORE_CASE).containsMatchIn(album) &&
            !Regex("\\balive\\b", RegexOption.IGNORE_CASE).containsMatchIn(album)
        ) {
            val resolved = if (explicit != null && explicit != RecordingVersion.UNKNOWN) explicit else RecordingVersion.LIVE
            return RecordingVersionInfo(resolved, "live_album")
        }

        if (explicit != null && explicit != RecordingVersion.UNKNOWN) {
            return RecordingVersionInfo(explicit, if (explicit == RecordingVersion.STUDIO) "" else explicit.wireValue)
        }

        return RecordingVersionInfo(RecordingVersion.STUDIO, "")
    }

    /**
     * Strips featuring tags, remaster/radio-edit suffixes, and secondary artists so
     * Spotify tracks and MediaSession tracks resolve to one consistent lookup key.
     */
    fun buildNormalizedMatchKey(title: String?, artist: String?): String {
        val cleanTitle = normalizedTitleOnly(title)
        val primaryArtist = if (artist.isNullOrBlank()) {
            ""
        } else {
            artist
                .trim()
                .lowercase()
                .split(RE_ARTIST_SPLIT, limit = 2)
                .firstOrNull()
                .orEmpty()
                .replace(RE_NON_ALNUM, " ")
                .trim()
                .takeIf { it.isNotBlank() && it !in NON_ARTIST_PLACEHOLDERS }
                .orEmpty()
        }
        return "$cleanTitle|$primaryArtist"
    }

    /**
     * Version-aware match key that keeps Studio vs Live vs Remix vs Acoustic vs Cover vs Remaster separate.
     */
    fun buildVersionAwareMatchKey(
        title: String?,
        artist: String?,
        album: String? = null,
        explicitVersion: String? = null
    ): VersionAwareKeyResult {
        val baseKey = buildNormalizedMatchKey(title, artist)
        val info = extractRecordingVersionInfo(title, album, explicitVersion)
        if (info.version == RecordingVersion.STUDIO || info.version == RecordingVersion.UNKNOWN) {
            return VersionAwareKeyResult("$baseKey|v=${info.version.wireValue}", info.version, "")
        }
        val qualPart = if (info.qualifier.isNotEmpty()) "|q=${info.qualifier}" else ""
        return VersionAwareKeyResult("$baseKey|v=${info.version.wireValue}$qualPart", info.version, info.qualifier)
    }

    fun buildTmRecordingIdFromKey(seedKey: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("tm_rec_v1|$seedKey".toByteArray(Charsets.UTF_8))
        val hex = digest.joinToString("") { "%02x".format(it) }.take(24)
        return "tm_recording_$hex"
    }

    fun isEphemeralUiListKey(rawId: String?): Boolean {
        val lower = rawId?.trim()?.lowercase().orEmpty()
        if (lower.isEmpty()) return false
        return UI_LIST_KEY_PREFIXES.any { lower.startsWith(it) } ||
            (lower.startsWith("sp_") && !lower.startsWith("spotify:"))
    }

    fun resolveCanonicalIdentity(
        trackId: String? = null,
        spotifyUri: String? = null,
        title: String? = null,
        artist: String? = null,
        prefix: String = "trk",
        recordingId: String? = null,
        album: String? = null,
        isrc: String? = null,
        recordingVersion: String? = null
    ): CanonicalTrackIdentity {
        val rawRecId = recordingId?.trim().orEmpty()
        val rawTrackId = trackId?.trim().orEmpty()
        val rawSpotifyUri = spotifyUri?.trim().orEmpty()
        val rawTitle = title?.trim().orEmpty()
        val rawArtist = artist?.trim().orEmpty()
        val rawIsrc = isrc?.trim()?.uppercase(Locale.ROOT).orEmpty()

        val resolvedSpotifyUri = normalizeSpotifyUri(rawSpotifyUri)
            ?: normalizeSpotifyUri(rawTrackId)

        val resolvedTrackId = when {
            resolvedSpotifyUri != null && (rawTrackId.isEmpty() || isEphemeralUiListKey(rawTrackId) || rawTrackId.startsWith("spotify:") || rawTrackId.startsWith("http")) -> {
                extractSpotifyBase62Id(resolvedSpotifyUri) ?: resolvedSpotifyUri
            }
            rawTrackId.isNotEmpty() && !isEphemeralUiListKey(rawTrackId) && !rawTrackId.startsWith("track:") -> {
                val asSpotifyId = extractSpotifyBase62Id(rawTrackId)
                when {
                    rawTrackId.startsWith("spotify:", ignoreCase = true) ->
                        asSpotifyId ?: buildDeterministicTrackId(rawTitle, rawArtist, prefix)
                    rawTrackId.startsWith("http://", ignoreCase = true) || rawTrackId.startsWith("https://", ignoreCase = true) ->
                        asSpotifyId ?: buildDeterministicTrackId(rawTitle, rawArtist, prefix)
                    else -> rawTrackId
                }
            }
            resolvedSpotifyUri != null -> extractSpotifyBase62Id(resolvedSpotifyUri) ?: resolvedSpotifyUri
            else -> buildDeterministicTrackId(rawTitle, rawArtist, prefix)
        }

        val normalizedMatchKey = buildNormalizedMatchKey(rawTitle, rawArtist)
        val versionInfo = buildVersionAwareMatchKey(rawTitle, rawArtist, album, recordingVersion)

        val hasTitle = rawTitle.isNotEmpty()
        val hasRealArtist = rawArtist.isNotEmpty() &&
            !Regex("^unknown(\\s+artist)?$", RegexOption.IGNORE_CASE).matches(rawArtist)

        val canonicalRecordingId: String
        val identityConfidence: Double
        val identityStatus: IdentityStatus

        when {
            isTmRecordingId(rawRecId) -> {
                canonicalRecordingId = rawRecId.lowercase(Locale.ROOT)
                identityConfidence = when {
                    rawIsrc.isNotEmpty() -> 0.98
                    hasTitle && hasRealArtist -> 0.90
                    else -> 0.78
                }
                identityStatus = if (identityConfidence >= 0.9) IdentityStatus.VERIFIED else IdentityStatus.PROVISIONAL
            }
            isTmRecordingId(rawTrackId) -> {
                canonicalRecordingId = rawTrackId.lowercase(Locale.ROOT)
                identityConfidence = when {
                    rawIsrc.isNotEmpty() -> 0.98
                    hasTitle && hasRealArtist -> 0.90
                    else -> 0.78
                }
                identityStatus = if (identityConfidence >= 0.9) IdentityStatus.VERIFIED else IdentityStatus.PROVISIONAL
            }
            rawIsrc.isNotEmpty() -> {
                canonicalRecordingId = buildTmRecordingIdFromKey("isrc:$rawIsrc|v=${versionInfo.version.wireValue}")
                identityConfidence = 0.97
                identityStatus = IdentityStatus.VERIFIED
            }
            hasTitle -> {
                canonicalRecordingId = buildTmRecordingIdFromKey(versionInfo.key)
                identityConfidence = when {
                    hasRealArtist && resolvedSpotifyUri != null -> 0.93
                    hasRealArtist -> 0.84
                    else -> 0.62
                }
                identityStatus = when {
                    identityConfidence >= 0.88 -> IdentityStatus.VERIFIED
                    hasRealArtist -> IdentityStatus.PROVISIONAL
                    else -> IdentityStatus.AMBIGUOUS
                }
            }
            resolvedSpotifyUri != null -> {
                canonicalRecordingId = buildTmRecordingIdFromKey("spotify:$resolvedSpotifyUri")
                identityConfidence = 0.80
                identityStatus = IdentityStatus.PROVISIONAL
            }
            else -> {
                canonicalRecordingId = buildTmRecordingIdFromKey("ext:$resolvedTrackId")
                identityConfidence = 0.50
                identityStatus = IdentityStatus.AMBIGUOUS
            }
        }

        return CanonicalTrackIdentity(
            trackId = resolvedTrackId,
            spotifyUri = resolvedSpotifyUri,
            recordingId = canonicalRecordingId,
            canonicalTitle = rawTitle.ifEmpty { "Unknown Track" },
            primaryArtistName = rawArtist.ifEmpty { "Unknown Artist" },
            recordingVersion = versionInfo.version,
            versionQualifier = versionInfo.qualifier,
            versionAwareKey = versionInfo.key,
            normalizedMatchKey = normalizedMatchKey,
            identityConfidence = identityConfidence,
            identityStatus = identityStatus
        )
    }

    fun resolveCanonicalTrackId(
        trackId: String? = null,
        spotifyUri: String? = null,
        title: String? = null,
        artist: String? = null
    ): String = resolveCanonicalIdentity(trackId, spotifyUri, title, artist).trackId

    fun resolveCanonicalRecordingId(
        recordingId: String? = null,
        trackId: String? = null,
        spotifyUri: String? = null,
        title: String? = null,
        artist: String? = null,
        album: String? = null,
        isrc: String? = null,
        recordingVersion: String? = null
    ): String = resolveCanonicalIdentity(
        trackId = trackId,
        spotifyUri = spotifyUri,
        title = title,
        artist = artist,
        recordingId = recordingId,
        album = album,
        isrc = isrc,
        recordingVersion = recordingVersion
    ).recordingId
}
