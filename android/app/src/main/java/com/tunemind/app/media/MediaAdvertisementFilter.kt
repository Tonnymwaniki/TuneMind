package com.tunemind.app.media

import android.media.MediaMetadata
import android.media.session.PlaybackState
import android.os.Bundle
import java.util.Locale

object MediaAdvertisementFilter {
    private const val ADVERTISEMENT = "android.media.metadata.ADVERTISEMENT"
    private val flagKeys = listOf(ADVERTISEMENT, "androidx.media3.session.ADVERTISEMENT", "is_ad", "isAd", "is_advertisement", "isAdvertisement")
    private val typeKeys = listOf("currently_playing_type", "media_type", "content_type", "contentType")
    private val adTypes = setOf("ad", "advertisement", "commercial")
    private val titles = setOf("ad", "advertisement", "spotify ad", "spotify advertisement", "commercial break", "werbung", "publicité", "annonce publicitaire", "anuncio", "publicidad", "annuncio pubblicitario", "reklam")
    private val placeholderArtists = setOf("", "unknown artist", "unknown", "music", "advertisement", "spotify", "spotify ads", "youtube", "youtube music")
    private val adId = Regex("^(?:spotify:ad(?:vertisement)?(?::|$)|(?:ad|advertisement|commercial):|spotify[_-]ad(?:vertisement)?(?:[_:-]|$))")
    private val spotifyPublisher = setOf("spotify", "spotify ads", "advertisement")

    internal fun normalize(text: String?): String = text?.trim()?.lowercase(Locale.ROOT).orEmpty()

    fun matches(title: String?, artist: String?, source: String? = null, vararg identifiers: String?): Boolean {
        if (identifiers.any { adId.containsMatchIn(normalize(it)) }) return true
        val label = normalize(title).trimEnd('.', ':', '!', '…')
        val creator = normalize(artist)
        return (label in titles && creator in placeholderArtists) ||
            (normalize(source) == "com.spotify.music" && creator in spotifyPublisher)
    }

    @Suppress("DEPRECATION")
    internal fun marker(extras: Bundle?): Boolean? {
        if (extras == null) return null
        if (typeKeys.any { normalize(extras.get(it) as? String) in adTypes }) return true
        val flags = flagKeys.mapNotNull { key ->
            when (val value = extras.get(key)) {
                is Boolean -> value
                is Number -> value.toInt() != 0
                is String -> when (normalize(value)) {
                    "true", "1" -> true
                    "false", "0" -> false
                    else -> null
                }
                else -> null
            }
        }
        return when {
            true in flags -> true
            false in flags -> false
            else -> null
        }
    }

    fun advertisementMarker(metadata: MediaMetadata?): Boolean? {
        if (metadata == null) return null
        if (typeKeys.any { metadata.containsKey(it) && normalize(metadata.getString(it)) in adTypes }) return true
        return if (metadata.containsKey(ADVERTISEMENT)) metadata.getLong(ADVERTISEMENT) != 0L else null
    }
}

/** Keeps an ad blocked through incomplete callbacks until a distinct song or an explicit clear arrives. */
class AdvertisementFilterState {
    private var blocked = false
    private var lastAdTitle = ""
    private var lastAdId = ""
    private var previousSongTitle = ""
    private var previousSongId = ""

    fun shouldSuppress(metadata: MediaMetadata?, state: PlaybackState? = null, source: String? = null): Boolean {
        val marker = MediaAdvertisementFilter.advertisementMarker(metadata)
        val extraMarker = MediaAdvertisementFilter.marker(state?.extras)
        val id = metadata?.getString(MediaMetadata.METADATA_KEY_MEDIA_ID)
        val uri = metadata?.getString(MediaMetadata.METADATA_KEY_MEDIA_URI)
        val title = metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)
        val artist = metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST)
        val displayTitle = metadata?.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE)
        return update(
            explicitAd = when {
                marker == true || extraMarker == true -> true
                marker == false || extraMarker == false -> false
                else -> null
            },
            title = title ?: displayTitle, artist = artist, mediaId = id ?: uri,
            recognizedAd = MediaAdvertisementFilter.matches(title, artist, source, id, uri) ||
                (displayTitle != null && MediaAdvertisementFilter.matches(displayTitle, artist, source))
        )
    }

    @Synchronized
    internal fun update(explicitAd: Boolean?, title: String?, artist: String?, mediaId: String?, recognizedAd: Boolean): Boolean {
        val normalizedTitle = MediaAdvertisementFilter.normalize(title)
        val normalizedId = MediaAdvertisementFilter.normalize(mediaId)
        if (explicitAd == true || recognizedAd) {
            if (!blocked || normalizedTitle.isNotEmpty()) lastAdTitle = normalizedTitle
            if (!blocked || normalizedId.isNotEmpty()) lastAdId = normalizedId
            blocked = true
        } else if (explicitAd == false || (normalizedTitle.isNotEmpty() && normalizedTitle != lastAdTitle &&
                (normalizedTitle != previousSongTitle || (normalizedId.isNotEmpty() && normalizedId != previousSongId)) &&
                (!artist.isNullOrBlank() || (normalizedId.isNotEmpty() && normalizedId != lastAdId)))) {
            blocked = false
            lastAdTitle = ""
            lastAdId = ""
        }
        if (!blocked && normalizedTitle.isNotEmpty()) {
            previousSongTitle = normalizedTitle
            previousSongId = normalizedId
        }
        return blocked
    }
}
