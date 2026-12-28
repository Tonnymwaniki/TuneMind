package com.tunemind.app

import org.junit.Assert.*
import org.junit.Test

class AcquisitionTest {
    @Test fun incompleteSuccessNeverStartsSession() {
        for (bad in listOf("", " ", "null")) {
            assertEquals(EmailOutcome.Invalid, emailOutcome(false, bad, "access", "refresh"))
            assertEquals(EmailOutcome.Invalid, emailOutcome(false, "id", bad, "refresh"))
            assertEquals(EmailOutcome.Invalid, emailOutcome(true, "id", "access", bad))
            assertEquals(EmailOutcome.Invalid, emailOutcome(true, bad, "", ""))
        }
        assertEquals(EmailOutcome.Invalid, emailOutcome(false, "id", "", ""))
        assertEquals(EmailOutcome.Invalid, emailOutcome(true, "id", "", "refresh"))
    }

    @Test fun confirmationOnlyForSignupWithUserAndNoSession() {
        assertEquals(EmailOutcome.Pending, emailOutcome(true, "id", "", ""))
        for (signup in listOf(true, false))
            assertEquals(EmailOutcome.Session, emailOutcome(signup, "id", "access", "refresh"))
    }

    @Test fun signupDiagnosticsRequireOptInAndSeparateLoginFromSignup() {
        val events = mutableListOf<String>()
        val flow = SignupDiagnostics { events.add(it) }
        flow.start(false)
        flow.finish(false)
        assertTrue(events.isEmpty())
        flow.choose(true, true)
        flow.choose(true, true)
        flow.finish(true)
        assertEquals(listOf("app_first_open", "welcome_viewed"), events)
        flow.start(false)
        flow.finish(false)
        flow.finish(false)
        flow.start(true)
        flow.finish(true)
        flow.start(false)
        flow.finish(true)
        flow.finish(true)
        assertEquals(listOf("registration_started", "registration_failed", "google_auth_started",
            "google_auth_completed", "registration_started", "registration_completed"), events.drop(2))
        flow.choose(false, false)
        assertNull(flow.id)
        events.clear()
        flow.start(false)
        flow.finish(true)
        assertTrue(events.isEmpty())
        flow.choose(true, false)
        assertEquals(listOf("welcome_viewed"), events)
    }
}
