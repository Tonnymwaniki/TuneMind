package com.tunemind.app

/** Local state is scoped to an account and build environment. Never store a track or source. */
internal class ListeningMilestones(
    private val store: Store,
    private val eligible: (String) -> Boolean,
    private val capture: (String, ProductAnalytics.Event, Long) -> Boolean
) {
    interface Store {
        fun pending(id: String): Long
        fun setPending(id: String, timestamp: Long)
        fun reported(id: String, event: ProductAnalytics.Event): Boolean
        fun markReported(id: String, event: ProductAnalytics.Event)
    }

    // Called on recorder IO only after Room successfully inserts a new, verified play.
    @Synchronized fun recorded(id: String, at: Long): Boolean {
        if (!eligible(id) || store.reported(id, ProductAnalytics.Event.first_music_detected)) return false
        if (store.pending(id) == 0L) store.setPending(id, at)
        return true
    }

    @Synchronized fun discard(id: String) {
        if (store.pending(id) != 0L) store.setPending(id, 0L)
    }

    // All SDK calls are serialized by ProductAnalytics. Don't hold a lock across SDK work.
    fun retry(id: String) {
        val time = store.pending(id)
        if (time > 0L) once(id, ProductAnalytics.Event.first_music_detected, time)
    }

    fun once(id: String, event: ProductAnalytics.Event, at: Long = System.currentTimeMillis()) {
        if (!eligible(id) || store.reported(id, event)) return
        if (event == ProductAnalytics.Event.first_music_detected && store.pending(id) != at) return
        if (capture(id, event, at)) store.markReported(id, event)
    }
}
