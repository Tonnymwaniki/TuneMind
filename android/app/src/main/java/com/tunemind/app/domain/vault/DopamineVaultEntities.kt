package com.tunemind.app.domain.vault

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "vault_song_states",
    primaryKeys = ["user_id", "recording_id"],
    indices = [
        Index(value = ["user_id", "current_state", "freshness_score"]),
        Index(value = ["user_id", "last_calculated_at_ms"])
    ]
)
data class VaultSongStateEntity(
    @ColumnInfo(name = "user_id")
    val userId: String,

    @ColumnInfo(name = "recording_id")
    val recordingId: String,

    @ColumnInfo(name = "canonical_track_key")
    val canonicalTrackKey: String,

    @ColumnInfo(name = "title")
    val title: String,

    @ColumnInfo(name = "artist")
    val artist: String,

    @ColumnInfo(name = "spotify_uri")
    val spotifyUri: String? = null,

    @ColumnInfo(name = "album_art_url")
    val albumArtUrl: String? = null,

    @ColumnInfo(name = "source_package")
    val sourcePackage: String = "unknown_player",

    @ColumnInfo(name = "current_state")
    val currentState: String,

    @ColumnInfo(name = "exposure_load")
    val exposureLoad: Float,

    @ColumnInfo(name = "manual_anchor_exposure")
    val manualAnchorExposure: Float = 0f,

    @ColumnInfo(name = "freshness_score")
    val freshnessScore: Int,

    @ColumnInfo(name = "recovery_progress")
    val recoveryProgress: Float,

    @ColumnInfo(name = "status_label")
    val statusLabel: String,

    @ColumnInfo(name = "total_listening_ms")
    val totalListeningMs: Long = 0L,

    @ColumnInfo(name = "recent_listening_count")
    val recentListeningCount: Int = 0,

    @ColumnInfo(name = "listening_since_transition_count")
    val listeningSinceTransitionCount: Int = 0,

    @ColumnInfo(name = "last_played_at_ms")
    val lastPlayedAtMs: Long = 0L,

    @ColumnInfo(name = "entered_current_state_at_ms")
    val enteredCurrentStateAtMs: Long = 0L,

    @ColumnInfo(name = "entry_freshness_score")
    val entryFreshnessScore: Int = 100,

    @ColumnInfo(name = "recovery_rate")
    val recoveryRate: Float = 0.28f,

    @ColumnInfo(name = "model_version")
    val modelVersion: String = "dv-v1.0.0",

    @ColumnInfo(name = "last_calculated_at_ms")
    val lastCalculatedAtMs: Long = 0L,

    @ColumnInfo(name = "last_evidence_quality")
    val lastEvidenceQuality: String = "UNAVAILABLE",

    @ColumnInfo(name = "explanation_summary")
    val explanationSummary: String = "",

    @ColumnInfo(name = "pinned_manual_fresh")
    val pinnedManualFresh: Boolean = false
)

@Entity(
    tableName = "vault_state_transitions",
    indices = [
        Index(value = ["user_id", "transitioned_at_ms"]),
        Index(value = ["user_id", "recording_id", "transitioned_at_ms"])
    ]
)
data class VaultStateTransitionEntity(
    @PrimaryKey
    @ColumnInfo(name = "transition_id")
    val transitionId: String,

    @ColumnInfo(name = "user_id")
    val userId: String,

    @ColumnInfo(name = "recording_id")
    val recordingId: String,

    @ColumnInfo(name = "title")
    val title: String,

    @ColumnInfo(name = "artist")
    val artist: String,

    @ColumnInfo(name = "previous_state")
    val previousState: String? = null,

    @ColumnInfo(name = "new_state")
    val newState: String,

    @ColumnInfo(name = "transitioned_at_ms")
    val transitionedAtMs: Long,

    @ColumnInfo(name = "triggering_evidence")
    val triggeringEvidence: String,

    @ColumnInfo(name = "reason_code")
    val reasonCode: String,

    @ColumnInfo(name = "model_version")
    val modelVersion: String = "dv-v1.0.0",

    @ColumnInfo(name = "exposure_at_transition")
    val exposureAtTransition: Float = 0f,

    @ColumnInfo(name = "freshness_at_transition")
    val freshnessAtTransition: Int = 100,

    @ColumnInfo(name = "seen_by_user")
    val seenByUser: Boolean = false,

    @ColumnInfo(name = "notified_at_ms")
    val notifiedAtMs: Long? = null
)

@Entity(tableName = "vault_model_configs")
data class VaultModelConfigEntity(
    @PrimaryKey
    @ColumnInfo(name = "model_version")
    val modelVersion: String,

    @ColumnInfo(name = "default_recovery_rate")
    val defaultRecoveryRate: Float,

    @ColumnInfo(name = "e_max")
    val eMax: Float,

    @ColumnInfo(name = "enter_resting_freshness_threshold")
    val enterRestingFreshnessThreshold: Int,

    @ColumnInfo(name = "graduate_fresh_freshness_threshold")
    val graduateFreshFreshnessThreshold: Int,

    @ColumnInfo(name = "min_transition_interval_ms")
    val minTransitionIntervalMs: Long,

    @ColumnInfo(name = "config_json")
    val configJson: String = "{}",

    @ColumnInfo(name = "created_at_ms")
    val createdAtMs: Long = System.currentTimeMillis()
)
