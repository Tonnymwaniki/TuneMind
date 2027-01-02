package com.tunemind.app

import android.content.Context
import android.os.Build
import com.posthog.PostHog
import com.posthog.android.PostHogAndroid
import com.posthog.android.PostHogAndroidConfig
import com.tunemind.app.data.auth.TuneMindAuthSessionManager
import com.tunemind.app.domain.voice.AgentSettingsStore
import com.tunemind.app.service.TuneMindListenerService
import com.tunemind.app.util.PermissionUtils
import kotlinx.coroutines.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/** The event vocabulary is closed. No free text, media metadata or auth objects enter the SDK. */
object ProductAnalytics {
    enum class Event {
        app_opened, first_launch, permissions_explained, permissions_granted, first_music_detected, onboarding_completed, onboarding_blocked,
        detection_settings_opened, detection_setup_skipped, listener_connected,
        stats_viewed, song_card_opened, wrap_viewed, wrap_shared, wrap_share_sheet,
        fresh_viewed, resting_viewed, vault_viewed, time_machine_viewed,
        for_you_viewed, recommendation_feedback, wildcard_revealed,
        voice_started, voice_failed, research_requested, subscription_viewed,
        pro_attempt, ultra_attempt, checkout_failed, api_error,
        feedback_invitation_shown, feedback_invitation_dismissed, feedback_opened,
        feedback_submitted, feedback_submission_failed
    }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO.limitedParallelism(1))
    private val consentScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val consentMutex = kotlinx.coroutines.sync.Mutex()
    private val http by lazy { OkHttpClient.Builder().callTimeout(5, TimeUnit.SECONDS)
        .followRedirects(false).followSslRedirects(false).build() }
    private val environment get() = if (BuildConfig.DEBUG || BuildConfig.TUNEMIND_USB_BACKEND) "test" else "production"
    private fun prefs(c: Context) = c.getSharedPreferences("optional_analytics", Context.MODE_PRIVATE)
    private fun owner(c: Context): String? {
        val s = TuneMindAuthSessionManager.getInstance(c).sessionFlow.value
        if (!s.isSupabaseAuthenticated || !s.isLoggedIn || s.userId.isBlank()) return null
        val digest = MessageDigest.getInstance("SHA-256").digest("tunemind:analytics:v1:${s.userId}".toByteArray())
        return environment + "_" + digest.joinToString("") { "%02x".format(it) }
    }
    val configured get() = BuildConfig.POSTHOG_PROJECT_TOKEN.isNotBlank()
    fun enabled(c: Context) = configured && owner(c)?.let { prefs(c).getBoolean(it, false) } == true
    fun needsChoice(c: Context) = configured && owner(c)?.let { !prefs(c).contains(it) } == true
    private var firstActivity = false
    private var activitySeen = false

    // Only an opt-in during the first foreground process of a fresh install qualifies.
    fun foregroundCreated(c: Context) {
        if (activitySeen) return
        activitySeen = true
        runCatching {
            val p = prefs(c)
            if (p.contains("seen_activity")) return
            p.edit().putBoolean("seen_activity", true).apply()
            val info = c.packageManager.getPackageInfo(c.packageName, 0)
            firstActivity = info.firstInstallTime == info.lastUpdateTime
        }
    }
    private fun allowed(c: Context) = enabled(c) && !AgentSettingsStore.isPrivateSessionEnabled(c)
    fun choose(c: Context, value: Boolean) {
        if (value && !configured) return
        val id = owner(c) ?: return
        prefs(c).edit().putBoolean(id, value).putBoolean("sync_$id", true).apply()
        if (firstActivity && value && allowed(c)) {
            firstActivity = false
            enqueue(c.applicationContext, id, Event.first_launch)
        }
        resume(c)
    }

    // Retry a failed preference change on foreground. Never send a credential to a custom host.
    fun resume(context: Context) {
        runCatching { syncForeground(context) }
    }
    private fun syncForeground(context: Context) {
        val c = context.applicationContext
        val id = owner(c) ?: return
        val p = prefs(c)
        if (allowed(c)) {
            scope.launch {
                runCatching {
                    val now = System.currentTimeMillis()
                    val last = p.getLong("open_$id", 0)
                    if ((last == 0L || now - last !in 0..1_800_000L) && capture(c, id, Event.app_opened, now)) {
                        p.edit().putLong("open_$id", now).apply()
                    }
                    val milestones = milestones(c)
                    milestones.retry(id)
                    if (PermissionUtils.hasNotificationListenerPermission(c)) {
                        milestones.once(id, Event.permissions_granted)
                        if (TuneMindListenerService.isConnected) milestones.once(id, Event.listener_connected)
                    }
                }
            }
        } else {
            milestones(c).discard(id)
        }
        if (environment != "production" || (!enabled(c) && !p.getBoolean("sync_$id", false))) return
        consentScope.launch {
            consentMutex.lock()
            try {
                runCatching {
                    if (owner(c) != id || !BuildConfig.TUNEMIND_BASE_URL.startsWith("https://")) return@runCatching
                    val value = allowed(c)
                    val now = System.currentTimeMillis()
                    if (!p.getBoolean("sync_$id", false) && p.getBoolean("sent_$id", false) == value &&
                        now - p.getLong("at_$id", 0) in 0..21_600_000L) return@runCatching
                    val token = TuneMindAuthSessionManager.getInstance(c).ensureFreshAccessToken()
                    if (token.isBlank() || owner(c) != id) return@runCatching
                    val request = Request.Builder()
                        .url(BuildConfig.TUNEMIND_BASE_URL.trimEnd('/') + "/api/v1/analytics/consent")
                        .header("Authorization", "Bearer $token")
                        .post("""{"enabled":$value,"subject":"$id"}""".toRequestBody("application/json".toMediaType())).build()
                    http.newCall(request).execute().use {
                        if (it.isSuccessful && owner(c) == id && allowed(c) == value)
                            p.edit().putBoolean("sync_$id", false).putLong("at_$id", now).putBoolean("sent_$id", value).apply()
                    }
                }
            } finally { consentMutex.unlock() }
        }
    }
    // Independent opt-in on the welcome screen. Never alias this identifier to an account.
    @Volatile private var signup: SignupDiagnostics? = null
    private val setupNames = setOf("preview_solved", "onboarding_completed", "app_first_open", "welcome_viewed", "registration_started",
        "registration_completed", "registration_failed", "google_auth_started",
        "google_auth_completed", "google_auth_failed", "google_auth_cancelled", "google_auth_interrupted",
        "registration_confirmation_required", "email_login_started", "email_login_completed",
        "email_login_failed").map { "tm_$it" }.toSet()

    internal fun diagnostics(context: Context): SignupDiagnostics {
        val c = context.applicationContext
        lateinit var session: SignupDiagnostics
        session = SignupDiagnostics { name ->
            val id = session.id
            if (id != null && BuildConfig.POSTHOG_PROJECT_TOKEN.isNotBlank() &&
                !AgentSettingsStore.isPrivateSessionEnabled(c)) {
                signup = session
                scope.launch {
                    runCatching {
                        if (session.id == id && signup === session && !AgentSettingsStore.isPrivateSessionEnabled(c)) {
                            setup(c)
                            PostHog.capture("tm_$name", distinctId = id, properties = mapOf(
                                "environment" to environment, "surface" to "android",
                                "app_version" to BuildConfig.VERSION_NAME
                            ))
                        }
                    }
                }
            }
        }
        return session
    }

    internal fun chooseDiagnostics(session: SignupDiagnostics, value: Boolean) {
        session.choose(value, firstActivity && !diagnosedFirstOpen)
        if (value && firstActivity) diagnosedFirstOpen = true
    }
    private var diagnosedFirstOpen = false

    private var ledger: ListeningMilestones? = null
    @Synchronized private fun milestones(context: Context): ListeningMilestones {
        ledger?.let { return it }
        val c = context.applicationContext
        val p = prefs(c)
        val storage = object : ListeningMilestones.Store {
            private fun key(id: String, event: Event) =
                if (event == Event.first_music_detected) "observed_$id" else "once_${event.name}_$id"
            override fun pending(id: String) = p.getLong("pending_play_$id", 0L)
            override fun setPending(id: String, timestamp: Long) {
                if (timestamp == 0L) p.edit().remove("pending_play_$id").apply()
                else p.edit().putLong("pending_play_$id", timestamp).commit() // Recorder IO, before enqueue.
            }
            override fun reported(id: String, event: Event) = p.getBoolean(key(id, event), false)
            override fun markReported(id: String, event: Event) {
                val edit = p.edit().putBoolean(key(id, event), true)
                if (event == Event.first_music_detected) edit.remove("pending_play_$id")
                edit.apply()
            }
        }
        return ListeningMilestones(storage, { id -> owner(c) == id && allowed(c) },
            { id, event, time -> capture(c, id, event, time) }).also { ledger = it }
    }

    /** Bind the consented account before async work. Never resolve a new recipient after insertion. */
    internal fun onPlaySaved(context: Context): (() -> Unit)? = runCatching {
        val c = context.applicationContext
        if (!allowed(c)) return null
        val id = owner(c) ?: return null
        val report: () -> Unit = {
            runCatching {
                val state = milestones(c)
                if (state.recorded(id, System.currentTimeMillis())) {
                    scope.launch { runCatching { state.retry(id) } }
                }
            }
            Unit
        }
        report
    }.getOrNull()

    // The SDK invokes beforeSend synchronously during capture. This is admission to
    // the SDK, not a receipt from PostHog. Its persisted queue handles network retries.
    private var admitted = false

    private var ready = false
    private val fields = setOf("environment","surface","app_version","android_version","device_model","region_setting","distinct_id")
    private fun setup(c: Context) {
        if (ready) return
        val config = PostHogAndroidConfig(BuildConfig.POSTHOG_PROJECT_TOKEN, host = "https://us.i.posthog.com").apply {
            captureApplicationLifecycleEvents = false
            captureDeepLinks = false
            captureScreenViews = false
            capturePushNotificationOpened = false
            capturePushNotificationSubscriptions = false
            captureElementInteractions = false
            sessionReplay = false
            surveys = false
            preloadFeatureFlags = false
            sendFeatureFlagEvent = false
            setDefaultPersonProperties = false
            disableGeoIp = true
            addBeforeSend { event ->
                val preAuth = event.event in setupNames && signup?.id?.let { it == event.distinctId } == true
                val accept = if (preAuth) {
                    signup?.id?.let { it == event.distinctId } == true && !AgentSettingsStore.isPrivateSessionEnabled(c)
                } else {
                    event.distinctId == owner(c) && allowed(c) && Event.entries.any { event.event == "tm_" + it.name }
                }
                if (!accept) null
                else {
                    event.properties?.keys?.retainAll(if (preAuth) setOf("environment", "surface", "app_version", "distinct_id") else fields)
                    event.properties?.put("\$geoip_disable", true)
                    event.properties?.put("\$process_person_profile", false)
                    admitted = true
                    event
                }
            }
        }
        PostHogAndroid.setup(c, config)
        ready = true
    }
    private fun capture(c: Context, id: String, event: Event, at: Long): Boolean {
        if (owner(c) != id || !allowed(c)) return false
        setup(c)
        admitted = false
        PostHog.capture("tm_" + event.name, distinctId = id, timestamp = java.util.Date(at), properties = mapOf(
            "environment" to environment, "surface" to "android", "app_version" to BuildConfig.VERSION_NAME,
            "android_version" to Build.VERSION.SDK_INT, "device_model" to Build.MODEL.take(48),
            "region_setting" to java.util.Locale.getDefault().country.take(2)
        ))
        if (admitted && event == Event.first_music_detected) PostHog.flush()
        return admitted
    }

    private fun enqueue(c: Context, id: String, event: Event) {
        scope.launch {
            runCatching {
                when (event) {
                    Event.permissions_explained, Event.permissions_granted, Event.listener_connected,
                    Event.detection_settings_opened, Event.detection_setup_skipped -> milestones(c).once(id, event)
                    Event.first_music_detected -> milestones(c).retry(id)
                    else -> capture(c, id, event, System.currentTimeMillis())
                }
            }
        }
    }

    fun track(context: Context, event: Event) {
        val c = context.applicationContext
        runCatching {
            if (BuildConfig.POSTHOG_PROJECT_TOKEN.isBlank() || !allowed(c)) return
            val id = owner(c) ?: return
            enqueue(c, id, event)
        }
    }
}
