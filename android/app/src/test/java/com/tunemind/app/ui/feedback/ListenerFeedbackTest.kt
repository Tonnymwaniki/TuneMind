package com.tunemind.app.ui.feedback

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException
import java.util.UUID

class ListenerFeedbackTest {
    private val now = DAY_MS * 100
    private val draft = Reply(UUID.randomUUID().toString(), "okay", "tracking", "", false)
    private val ok = 200 to """{"persisted":true,"id":"${draft.id}"}"""

    @Test fun returningUsersIncludingFailedDetection() {
        assertTrue(Invitation().eligible(now, now - DAY_MS, 0, true))
        assertFalse(Invitation().eligible(now, 1, 25, false))
    }
    @Test fun newInstallWaitsForTimeAndMeaningfulUse() {
        assertFalse(Invitation().eligible(now, now-179999, 12, true))
        assertFalse(Invitation().eligible(now, now-180000, 0, true))
        assertTrue(Invitation().eligible(now, now-180000, 1, true))
    }
    @Test fun restoredTimestampsBlockDuplicateAndDismissedOffers() {
        val seen = Invitation().seen(now)
        assertFalse(seen.eligible(now,1,22,true))
        assertFalse(Invitation(seen.nextAt).eligible(now+6*DAY_MS,1,1,true))
        assertTrue(seen.eligible(now+7*DAY_MS,1,1,true))
        val restored = Invitation(seen.dismissed(now).nextAt)
        assertFalse(restored.eligible(now+29*DAY_MS,1,1,true))
        assertTrue(restored.eligible(now+30*DAY_MS,1,1,true))
        assertFalse(Invitation(submitted=true).eligible(now+400*DAY_MS,1,1,true))
    }
    @Test fun invalidDraftAndMissingAuthNeverPost() = runBlocking {
        for (bad in listOf(draft.copy(experience=""), draft.copy(category="invalid"), draft.copy(message="x".repeat(2001)))) {
            assertEquals(Receipt.INVALID, deliver(bad,"1",{ error("token") }) { _,_ -> error("post") })
        }
        assertEquals(Receipt.SESSION, deliver(draft,"1",{ "" }) { _,_ -> error("post") })
    }
    @Test fun retryKeepsIdentityAndRequiresExactConfirmation() = runBlocking {
        val attempts = mutableListOf<String>()
        for ((response, expected) in listOf(null to Receipt.OFFLINE, (503 to "") to Receipt.UNCONFIRMED,
            (200 to """{"persisted":true}""") to Receipt.UNCONFIRMED, (429 to "") to Receipt.LIMITED,
            (422 to "") to Receipt.EMAIL, ok to Receipt.STORED)) {
            assertEquals(expected, deliver(draft,"1",{ "token" }) { _,payload ->
                attempts.add(payload)
                response ?: throw IOException()
            })
        }
        assertEquals(1, attempts.distinct().size)
    }
    @Test fun refreshOnceAndFailClosed() = runBlocking {
        for (success in listOf(true,false)) {
            var calls = 0
            val result = deliver(draft,"1",{ if(it) "new" else "old" }) { token,_ ->
                calls++
                if (token == "new" && success) ok else 401 to ""
            }
            assertEquals(2, calls)
            assertEquals(if(success) Receipt.STORED else Receipt.SESSION, result)
        }
    }
}
