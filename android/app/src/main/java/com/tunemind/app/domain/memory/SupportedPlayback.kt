package com.tunemind.app.domain.memory

import com.tunemind.app.domain.model.PlaybackObservation
import kotlin.math.abs

internal object SupportedPlayback {
    /** Credits elapsed observation time only when a second sample corroborates it. */
    fun between(first: PlaybackObservation?, second: PlaybackObservation): Long {
        if (first == null || first.observerSessionId != second.observerSessionId ||
            first.sourcePackage != second.sourcePackage || first.playbackStateCode != 3 ||
            second.playbackStateCode !in listOf(2, 3)) return 0
        if (first.trackId != null && second.trackId != null && first.trackId != second.trackId) return 0
        val start = first.positionUpdateElapsedRealtimeMs ?: return 0
        val end = second.positionUpdateElapsedRealtimeMs ?: return 0
        val elapsed = end - start
        if (elapsed !in 500..30_000 || abs((second.eventTimeMs - first.eventTimeMs) - elapsed) > 3_000) return 0
        val positionBefore = first.positionMs ?: return 0
        val positionAfter = second.positionMs ?: return 0
        val speed = first.playbackSpeed?.toDouble() ?: 1.0
        val secondSpeed = second.playbackSpeed?.toDouble()
        if (!speed.isFinite() || speed !in 0.25..4.0 ||
            (second.playbackStateCode == 3 && secondSpeed != null && abs(speed - secondSpeed) > 0.05)) return 0
        val consumed = positionAfter - positionBefore
        val expected = elapsed * speed
        if (consumed <= 0 || abs(consumed - expected) > maxOf(300.0, expected * 0.15)) return 0
        return elapsed
    }
}
