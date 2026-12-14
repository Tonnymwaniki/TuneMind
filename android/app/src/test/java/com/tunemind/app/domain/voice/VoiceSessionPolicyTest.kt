package com.tunemind.app.domain.voice

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceSessionPolicyTest {
    @Test
    fun followUpWaitStartsAfterReplyAndMovesWhenCallerSpeaks() {
        assertEquals(27_000L, VoiceSessionPolicy.sleepAt(7_000L, 2_000L, VoiceSessionPolicy.FOLLOW_UP_MS))
        assertEquals(44_000L, VoiceSessionPolicy.sleepAt(7_000L, 24_000L, VoiceSessionPolicy.FOLLOW_UP_MS))
    }

    @Test
    fun onlyTransientStartupFailuresRetryWithinBudget() {
        assertTrue(VoiceSessionPolicy.canRetryStartup(false, 0, 503, null, false))
        assertTrue(VoiceSessionPolicy.canRetryStartup(false, 1, null, "setup_timeout", false))
        assertTrue(VoiceSessionPolicy.canRetryStartup(false, 0, 429, null, true))
        assertFalse(VoiceSessionPolicy.canRetryStartup(false, 0, 429, null, false))
        assertFalse(VoiceSessionPolicy.canRetryStartup(false, 0, 401, null, false))
        assertFalse(VoiceSessionPolicy.canRetryStartup(true, 0, null, "provider_closed", false))
        assertFalse(VoiceSessionPolicy.canRetryStartup(false, 2, 503, null, false))
    }

    @Test
    fun anExplicitDismissalDoesNotMistakeSongTitlesForCommands() {
        assertTrue(VoiceSessionPolicy.isDismissal("That’s all for now."))
        assertTrue(VoiceSessionPolicy.isDismissal("Stop listening!"))
        assertFalse(VoiceSessionPolicy.isDismissal("Play Go To Sleep from my phone."))
        assertFalse(VoiceSessionPolicy.isDismissal("Goodbye is the song title."))
    }
}
