package com.tunemind.app

internal class ConfirmationPending : IllegalStateException(
    "Check your inbox for a confirmation link if required, then sign in."
)

internal enum class EmailOutcome { Invalid, Pending, Session }

internal fun emailOutcome(signup: Boolean, user: String, access: String, refresh: String): EmailOutcome {
    fun missing(value: String) = value.isBlank() || value.trim().equals("null", true)
    return when {
        missing(user) -> EmailOutcome.Invalid
        !missing(access) && !missing(refresh) -> EmailOutcome.Session
        signup && missing(access) && missing(refresh) -> EmailOutcome.Pending
        else -> EmailOutcome.Invalid
    }
}

// One welcome composition. No disk identifier or account link. Only fixed event names can be emitted.
internal class SignupDiagnostics(private val emit: (String) -> Unit) {
    @Volatile var id: String? = null
        private set
    private var attempt: String? = null

    fun choose(enabled: Boolean, first: Boolean) {
        if (!enabled) {
            seen.clear()
            id = null
            attempt = null
        } else if (id == null) {
            id = java.util.UUID.randomUUID().toString()
            if (first) emit("app_first_open")
            emit("welcome_viewed")
        }
    }

    private val seen = mutableSetOf<String>()
    private fun once(event: String) {
        if (id != null && seen.add(event)) emit(event)
    }
    fun previewSolved() = once("preview_solved")
    fun enteredApp() = once("onboarding_completed")

    fun start(google: Boolean) {
        if (id == null || attempt != null) return
        attempt = if (google) "google_auth" else "registration"
        emit("${attempt}_started")
    }

    fun finish(success: Boolean, cancelled: Boolean = false) {
        val active = attempt ?: return
        attempt = null
        if (!cancelled) emit(active + if (success) "_completed" else "_failed")
    }
}
