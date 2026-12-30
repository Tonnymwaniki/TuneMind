package com.tunemind.app.provider

import java.net.URI
import org.json.JSONArray

/** Links arrive from catalog lookups or restored conversations. Never route by model text. */
object RecordingLinks {
    private val hosts = mapOf(
        "com.spotify.music" to setOf("open.spotify.com"),
        "com.google.android.apps.youtube.music" to setOf("music.youtube.com"),
        "com.apple.android.music" to setOf("music.apple.com", "itunes.apple.com"),
        "deezer.android.app" to setOf("deezer.com", "www.deezer.com"),
        "com.aspiro.tidal" to setOf("listen.tidal.com", "tidal.com"),
        "com.amazon.mp3" to setOf("music.amazon.com"),
        "com.soundcloud.android" to setOf("soundcloud.com"),
        "com.audiomack" to setOf("audiomack.com"),
        "com.afmobi.boomplayer" to setOf("www.boomplay.com", "boomplay.com")
    )

    fun read(array: JSONArray?): List<String> = List(minOf(array?.length() ?: 0, 12)) {
        array?.optString(it).orEmpty()
    }.filter { safeHost(it) != null }

    fun safeHost(url: String): String? = runCatching {
        if (url.length > 2048 || !url.startsWith("https://")) return null
        val uri = URI(url)
        uri.host?.lowercase()?.takeIf {
            uri.rawAuthority == uri.host && it.contains('.') && it.last().isLetter() &&
                !it.endsWith(".local") && !it.endsWith(".internal")
        }
    }.getOrNull()

    fun forPlayer(pkg: String, urls: List<String>): String? {
        val allowed = hosts[pkg] ?: return null
        return urls.firstOrNull { safeHost(it) in allowed }
    }

    fun search(url: String): Boolean = URI(url).path.split('/').any { it == "search" }
}
