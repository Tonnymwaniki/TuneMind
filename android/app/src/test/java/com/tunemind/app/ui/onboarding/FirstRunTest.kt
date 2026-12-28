package com.tunemind.app.ui.onboarding

import com.tunemind.app.SignupDiagnostics
import org.junit.Assert.*
import org.junit.Test

class FirstRunTest {
    private val ready = SetupStatus(true, true, false, false, false, false)

    @Test fun puzzleRequiresCombiningThePlayers() {
        val best = sampleTracks.maxBy { it.total }
        assertEquals(1, sampleTracks.count { it.total == best.total })
        assertTrue(best.spotify < sampleTracks.maxOf { it.spotify })
        assertTrue(best.phone < sampleTracks.maxOf { it.phone })
        assertEquals(3, sampleTracks.size)
    }

    @Test fun optionalAccessDoesNotGateListening() {
        assertEquals(2, ready.health(false, false).done)
        assertTrue(ready.health(false, false).complete)
        assertEquals(4, ready.optionalMissing)
        assertEquals(0, SetupStatus(true,true,true,true,true,true).optionalMissing)
        assertFalse(ready.copy(detection = false).health(false, true).complete)
        assertFalse(ready.copy(battery = false).health(false, true).complete)
        assertEquals(0, ready.copy(detection = false, battery = false).health(false, false).done)
    }

    @Test fun manualConfirmationOnlyCountsOnRelevantPhones() {
        assertEquals(3, ready.health(true, false).total)
        assertFalse(ready.health(true, false).complete)
        assertTrue(ready.health(true, true).complete)
        assertEquals(2, ready.health(false, true).done)
    }

    @Test fun previewEventsRespectConsentAndDoNotRepeatOrBackfill() {
        val sent = mutableListOf<String>()
        val flow = SignupDiagnostics { sent.add(it) }
        flow.previewSolved()
        assertTrue(sent.isEmpty())
        flow.choose(true, false)
        assertEquals(listOf("welcome_viewed"), sent)
        flow.previewSolved()
        flow.previewSolved()
        flow.enteredApp()
        flow.enteredApp()
        flow.choose(false, false)
        flow.previewSolved()
        assertEquals(listOf("welcome_viewed","preview_solved","onboarding_completed"), sent)
    }
}
