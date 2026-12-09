package com.tunemind.app.media

import android.media.MediaMetadata

/**
 * Excludes media explicitly marked as an advertisement by its media session.
 *
 * AndroidX MediaMetadataCompat defines ADVERTISEMENT as a numeric flag. The
 * framework MediaMetadata can carry that key even though it has no public
 * named constant for it. We intentionally do not infer ads from title/artist
 * text because that can discard legitimate tracks.
 */
object MediaAdvertisementFilter {
    private const val METADATA_KEY_ADVERTISEMENT = "android.media.metadata.ADVERTISEMENT"

    /** True/false only when explicitly reported; null means no reliable marker. */
    fun advertisementMarker(metadata: MediaMetadata?): Boolean? {
        if (metadata == null || !metadata.containsKey(METADATA_KEY_ADVERTISEMENT)) return null
        return runCatching { metadata.getLong(METADATA_KEY_ADVERTISEMENT) != 0L }.getOrNull()
    }
}

/**
 * Tracks explicit advertisement markers without getting permanently stuck after an ad ends.
 *
 * Many players (including Spotify) set `METADATA_KEY_ADVERTISEMENT = 1` on ads, then omit the key
 * completely (`null`) when the next normal song starts. Only preserve an active ad state across
 * null/empty metadata frames or identical ad-title frames; reset immediately when a real track
 * with a new title or artist arrives.
 */
class AdvertisementFilterState {
    private var explicitlyMarkedAdvertisement = false
    private var lastAdTitle: String? = null

    fun shouldSuppress(metadata: MediaMetadata?): Boolean {
        if (metadata == null) return explicitlyMarkedAdvertisement
        val title = runCatching { metadata.getString(MediaMetadata.METADATA_KEY_TITLE)?.trim() }.getOrNull()
        val artist = runCatching { metadata.getString(MediaMetadata.METADATA_KEY_ARTIST)?.trim() }.getOrNull()
        when (MediaAdvertisementFilter.advertisementMarker(metadata)) {
            true -> {
                explicitlyMarkedAdvertisement = true
                lastAdTitle = title?.takeIf { it.isNotBlank() }
            }
            false -> {
                explicitlyMarkedAdvertisement = false
                lastAdTitle = null
            }
            null -> {
                if (explicitlyMarkedAdvertisement && !title.isNullOrBlank()) {
                    val isDifferentTrack = lastAdTitle == null || !title.equals(lastAdTitle, ignoreCase = true)
                    if (isDifferentTrack || !artist.isNullOrBlank()) {
                        explicitlyMarkedAdvertisement = false
                        lastAdTitle = null
                    }
                }
            }
        }
        return explicitlyMarkedAdvertisement
    }
}
