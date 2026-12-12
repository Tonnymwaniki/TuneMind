package com.tunemind.app.domain.retention

import android.content.Context

/**
 * Centralized, toggleable feature flags for TuneMind Retention & Connection Engine V1.
 *
 * Allows any individual capability to be disabled cleanly without affecting the rest of TuneMind.
 * Private Music Circles & Artist Community Foundations default to disabled in production until enabled.
 */
object RetentionFeatureFlags {
    private const val PREFS = "tunemind_retention_feature_flags"

    const val KEY_DAILY_INTELLIGENCE = "flag_daily_intelligence"
    const val KEY_TODAY_WIDGET = "flag_today_widget"
    const val KEY_FRESH_RESTING_WIDGET = "flag_fresh_resting_widget"
    const val KEY_SUNDAY_WRAP_WIDGET = "flag_sunday_wrap_widget"
    const val KEY_TIME_MACHINE = "flag_time_machine"
    const val KEY_MUSICAL_COMPATIBILITY = "flag_musical_compatibility"
    const val KEY_PRIVATE_MUSIC_CIRCLES = "flag_private_music_circles"
    const val KEY_ARTIST_JOURNEY = "flag_artist_journey"
    const val KEY_ARTIST_COMMUNITY_FOUNDATIONS = "flag_artist_community_foundations"
    const val KEY_DISCOVERY_PREFERENCES = "flag_discovery_preferences"
    const val KEY_RECOMMENDATION_FEEDBACK = "flag_recommendation_feedback"
    const val KEY_WIDGET_HIDE_SENSITIVE_SONGS = "pref_widget_hide_sensitive_songs"
    const val KEY_DAILY_INSIGHT_NOTIFICATIONS = "pref_daily_insight_notifications"
    const val KEY_UNIVERSAL_LINKS = "flag_universal_links"
    const val KEY_UNIVERSAL_LINK_LANDING = "flag_universal_link_landing"
    const val KEY_UNIVERSAL_LINK_ANALYTICS = "flag_universal_link_analytics"
    const val KEY_LISTENING_HEALTH = "flag_listening_health"
    const val KEY_TRACKING_TEST = "flag_tracking_test"
    const val KEY_OBSERVATION_GAP_DETECTION = "flag_observation_gap_detection"
    const val KEY_MISSING_PLAY_REPORTING = "flag_missing_play_reporting"
    const val KEY_METADATA_CORRECTIONS = "flag_metadata_corrections"
    const val KEY_DIAGNOSTIC_EXPORT = "flag_diagnostic_export"

    private val defaults: Map<String, Boolean> = mapOf(
        KEY_DAILY_INTELLIGENCE to true,
        KEY_TODAY_WIDGET to true,
        KEY_FRESH_RESTING_WIDGET to true,
        KEY_SUNDAY_WRAP_WIDGET to true,
        KEY_TIME_MACHINE to true,
        KEY_MUSICAL_COMPATIBILITY to false,
        KEY_PRIVATE_MUSIC_CIRCLES to false, // Ready foundation; opt-in toggle for beta/launch
        KEY_ARTIST_JOURNEY to true,
        KEY_ARTIST_COMMUNITY_FOUNDATIONS to true,
        KEY_DISCOVERY_PREFERENCES to true,
        KEY_RECOMMENDATION_FEEDBACK to true,
        KEY_WIDGET_HIDE_SENSITIVE_SONGS to false,
        KEY_DAILY_INSIGHT_NOTIFICATIONS to true,
        KEY_UNIVERSAL_LINKS to true,
        KEY_UNIVERSAL_LINK_LANDING to true,
        KEY_UNIVERSAL_LINK_ANALYTICS to true,
        KEY_LISTENING_HEALTH to true,
        KEY_TRACKING_TEST to true,
        KEY_OBSERVATION_GAP_DETECTION to true,
        KEY_MISSING_PLAY_REPORTING to true,
        KEY_METADATA_CORRECTIONS to true,
        KEY_DIAGNOSTIC_EXPORT to true,
    )

    fun isEnabled(context: Context, key: String): Boolean {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return prefs.getBoolean(key, defaults[key] ?: false)
    }

    fun setEnabled(context: Context, key: String, enabled: Boolean) {
        context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(key, enabled)
            .apply()
    }
}
