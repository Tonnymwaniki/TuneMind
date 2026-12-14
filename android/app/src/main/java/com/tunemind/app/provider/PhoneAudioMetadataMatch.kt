package com.tunemind.app.provider

import java.text.Normalizer
import java.util.Locale
import kotlin.math.abs

internal class PhoneAudioMetadataMatch(title: String, artist: String) {
    private val requestedTitle = normalize(title)
    private val requestedArtist = normalize(artist)
    private val hasUnusableQuery = (title.isNotBlank() && requestedTitle.isEmpty()) ||
        (artist.isNotBlank() && requestedArtist.isEmpty())

    enum class Quality { SUGGESTION, PARTIAL, EXACT }

    fun score(title: String, artist: String): Quality? {
        if (hasUnusableQuery) return null
        val normalizedTitle = normalize(title)
        val normalizedArtist = normalize(artist)
        val titleMatch = compare(requestedTitle, normalizedTitle) ?: return null
        val artistMatch = compare(requestedArtist, normalizedArtist)
            ?: if (normalizedArtist.isEmpty() || normalizedArtist == "unknown") {
                compare(requestedArtist, normalizedTitle)?.let { minOf(it, Quality.PARTIAL) }
            } else null
        return minOf(titleMatch, artistMatch ?: return null)
    }

    private fun compare(requested: String, actual: String): Quality? {
        if (requested.isEmpty() || requested == actual) return Quality.EXACT
        if (" $requested " in " $actual ") return Quality.PARTIAL
        val wanted = requested.split(' ')
        val words = actual.split(' ')
        if (wanted.size > words.size) return null
        return if (words.windowed(wanted.size).any { window ->
            wanted.indices.all { wanted[it] == window[it] || differsByOne(wanted[it], window[it]) }
        }) Quality.SUGGESTION else null
    }

    private fun differsByOne(wanted: String, actual: String): Boolean {
        if (wanted.length < 5 || abs(wanted.length - actual.length) > 1) return false
        val firstDifference = (0 until minOf(wanted.length, actual.length))
            .firstOrNull { wanted[it] != actual[it] } ?: minOf(wanted.length, actual.length)
        return when {
            wanted.length > actual.length -> wanted.drop(firstDifference + 1) == actual.drop(firstDifference)
            wanted.length < actual.length -> wanted.drop(firstDifference) == actual.drop(firstDifference + 1)
            else -> wanted.drop(firstDifference + 1) == actual.drop(firstDifference + 1)
        }
    }

    private fun normalize(value: String): String = Normalizer.normalize(value, Normalizer.Form.NFKD)
        .lowercase(Locale.ROOT)
        .replace(MARKS, "")
        .replace(SEPARATORS, " ")
        .trim()

    private companion object {
        val MARKS = Regex("\\p{M}+")
        val SEPARATORS = Regex("[^\\p{L}\\p{N}]+")
    }
}
