package com.tunemind.app.domain.voice

import java.util.Locale

internal object VoiceSessionPolicy {
    const val FOLLOW_UP_MS = 20_000L
    const val WAITING_FOR_USER_MS = 45_000L
    const val STARTUP_RETRIES = 2
    private val dismissalWords = setOf("goodbye", "thats all", "thats all for now", "im done", "im done for now",
        "go to sleep", "end voice session", "stop listening")
    private val dismissalPunctuation = Regex("[^a-z ]")

    fun sleepAt(readyAt: Long, lastSpeechAt: Long, waitMs: Long): Long =
        maxOf(readyAt, lastSpeechAt) + waitMs

    fun isDismissal(text: String): Boolean =
        text.lowercase(Locale.ROOT).replace(dismissalPunctuation, "").trim() in dismissalWords

    fun canRetryStartup(
        configured: Boolean,
        retries: Int,
        httpStatus: Int?,
        closeReason: String?,
        busy: Boolean
    ): Boolean {
        if (configured || retries >= STARTUP_RETRIES) return false
        if (httpStatus != null) return httpStatus in 500..599 || httpStatus == 429 && busy
        return closeReason !in setOf("session_limit", "idle_timeout", "provider_ended", "unsupported_audio")
    }
}
