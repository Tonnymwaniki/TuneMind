package com.tunemind.app.service

internal object ListeningPolicy {
    fun healthy(started: Boolean, registrationsOk: Boolean, callbacksAlive: Boolean,
                watchdogAlive: Boolean, ageMs: Long) =
        started && registrationsOk && callbacksAlive && watchdogAlive && ageMs in 0L until 90_000L

    fun inGap(played: Long, start: Long, end: Long?, excludedThrough: Long) =
        end != null && played > excludedThrough && played in start..end

    fun overlapsCapture(played: Long, localStart: Long, duration: Long) =
        played >= localStart - 30_000L && played <= localStart + duration.coerceIn(0L, 900_000L) + 30_000L

    fun guidance(manufacturer: String): String? = when (manufacturer.lowercase()) {
        "xiaomi", "redmi", "poco" -> "Check Background autostart and set TuneMind’s battery use to No restrictions."
        "samsung" -> "Check Background usage limits and remove TuneMind from Sleeping and Deep sleeping apps."
        "oppo", "realme", "oneplus", "vivo", "huawei", "honor", "tecno", "infinix", "itel" ->
            "In your phone’s app or battery settings, allow auto-launch and background activity for TuneMind."
        else -> null
    }
}
