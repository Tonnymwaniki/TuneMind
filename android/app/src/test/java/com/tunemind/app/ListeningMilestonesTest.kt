package com.tunemind.app

import com.tunemind.app.ProductAnalytics.Event
import org.junit.Assert.*
import org.junit.Test

class ListeningMilestonesTest {
    private val pending = mutableMapOf<String, Long>()
    private val sent = mutableSetOf<Pair<String, Event>>()
    private val admitted = mutableListOf<Triple<String, Event, Long>>()
    private var active = "account-a"
    private var optedIn = true
    private var privateMode = false
    private var accepting = true

    private val store = object : ListeningMilestones.Store {
        override fun pending(id: String) = pending[id] ?: 0L
        override fun setPending(id: String, timestamp: Long) {
            if (timestamp == 0L) pending.remove(id) else pending[id] = timestamp
        }
        override fun reported(id: String, event: Event) = id to event in sent
        override fun markReported(id: String, event: Event) {
            sent.add(id to event)
            if (event == Event.first_music_detected) pending.remove(id)
        }
    }

    private fun newProcess() = ListeningMilestones(store, { it == active && optedIn && !privateMode }) { id, event, at ->
        if (accepting) admitted.add(Triple(id, event, at))
        accepting
    }

    @Test fun sdkRejectionRetriesOriginalPlayAcrossRestartWithoutDuplicating() {
        val first = newProcess()
        accepting = false
        assertTrue(first.recorded(active, 100))
        first.retry(active)
        assertTrue(sent.isEmpty())
        assertEquals(100L, store.pending(active))
        val next = newProcess()
        assertTrue(next.recorded(active, 200))
        accepting = true
        next.retry(active)
        next.retry(active)
        assertFalse(next.recorded(active, 300))
        assertEquals(listOf(Triple(active, Event.first_music_detected, 100L)), admitted)
        assertTrue(pending.isEmpty())
    }

    @Test fun switchDuringWriteAndQueuedDeliveryCannotAttributeToAnotherAccount() {
        val state = newProcess()
        val original = active
        assertTrue(state.recorded(original, 20))
        active = "account-b"
        assertFalse(state.recorded(original, 30))
        state.retry(original)
        state.retry(active)
        assertTrue(admitted.isEmpty())
        assertTrue(state.recorded(active, 40))
        state.retry(active)
        active = original
        state.retry(original)
        assertEquals(listOf("account-b", "account-a"), admitted.map { it.first })
        assertEquals(listOf(40L, 20L), admitted.map { it.third })
    }

    @Test fun noCollectionOrBackfillWithoutConsentOrWhilePrivate() {
        val state = newProcess()
        optedIn = false
        assertFalse(state.recorded(active, 1))
        state.once(active, Event.permissions_explained)
        optedIn = true
        privateMode = true
        assertFalse(state.recorded(active, 2))
        state.once(active, Event.listener_connected)
        privateMode = false
        state.retry(active)
        assertTrue(admitted.isEmpty())
        assertTrue(pending.isEmpty())
    }

    @Test fun revocationDiscardsUnsentPlayEvenIfConsentReturns() {
        val state = newProcess()
        state.recorded(active, 100)
        optedIn = false
        state.discard(active)
        optedIn = true
        state.retry(active)
        assertTrue(admitted.isEmpty())
        assertTrue(state.recorded(active, 400))
        state.retry(active)
        assertEquals(400L, admitted.single().third)
    }

    @Test fun repeatsAndPreviouslyRecordedPlaysDoNotInflateTheFunnel() {
        sent.add(active to Event.first_music_detected)
        assertFalse(newProcess().recorded(active, 100))
        val steps = listOf(Event.permissions_explained, Event.detection_settings_opened,
            Event.detection_setup_skipped, Event.permissions_granted, Event.listener_connected)
        repeat(3) {
            val state = newProcess()
            steps.forEach { state.once(active, it) }
        }
        assertEquals(steps, admitted.map { it.second })
    }
}
