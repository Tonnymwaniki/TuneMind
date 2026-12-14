package com.tunemind.app.domain.vault

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface DopamineVaultDao {

    @Query("SELECT * FROM vault_song_states WHERE user_id = :userId ORDER BY freshness_score DESC")
    fun observeStatesForUser(userId: String): Flow<List<VaultSongStateEntity>>

    @Query("SELECT * FROM vault_song_states WHERE user_id = :userId")
    suspend fun getStatesForUserSnapshot(userId: String): List<VaultSongStateEntity>

    @Query("SELECT * FROM vault_song_states ORDER BY freshness_score DESC")
    suspend fun getAllStatesSnapshot(): List<VaultSongStateEntity>

    @Query("SELECT * FROM vault_song_states WHERE user_id = :userId AND recording_id = :recordingId LIMIT 1")
    suspend fun getStateByRecording(userId: String, recordingId: String): VaultSongStateEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertStates(states: List<VaultSongStateEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertState(state: VaultSongStateEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertTransitions(transitions: List<VaultStateTransitionEntity>)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertTransition(transition: VaultStateTransitionEntity)

    @Query("SELECT * FROM vault_state_transitions WHERE user_id = :userId ORDER BY transitioned_at_ms DESC LIMIT :limit")
    fun observeTransitionsForUser(userId: String, limit: Int = 200): Flow<List<VaultStateTransitionEntity>>

    @Query(
        "SELECT * FROM vault_state_transitions WHERE user_id = :userId " +
            "AND transitioned_at_ms >= :startMs AND transitioned_at_ms <= :endMs " +
            "ORDER BY transitioned_at_ms DESC LIMIT :limit"
    )
    suspend fun getTransitionsInWindow(
        userId: String,
        startMs: Long,
        endMs: Long,
        limit: Int = 500
    ): List<VaultStateTransitionEntity>

    @Query(
        "SELECT * FROM vault_state_transitions WHERE user_id = :userId AND recording_id = :recordingId " +
            "ORDER BY transitioned_at_ms DESC LIMIT :limit"
    )
    suspend fun getTransitionsForRecording(
        userId: String,
        recordingId: String,
        limit: Int = 50
    ): List<VaultStateTransitionEntity>

    @Query(
        "SELECT * FROM vault_state_transitions WHERE user_id = :userId AND seen_by_user = 0 " +
            "AND notified_at_ms IS NULL ORDER BY transitioned_at_ms DESC"
    )
    suspend fun getPendingDigestTransitions(userId: String): List<VaultStateTransitionEntity>

    @Query("UPDATE vault_state_transitions SET notified_at_ms = :notifiedAtMs WHERE transition_id IN (:transitionIds)")
    suspend fun markTransitionsNotified(transitionIds: List<String>, notifiedAtMs: Long)

    @Query("UPDATE vault_state_transitions SET seen_by_user = 1 WHERE user_id = :userId AND seen_by_user = 0")
    suspend fun markAllTransitionsSeen(userId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertModelConfig(config: VaultModelConfigEntity)

    @Query("SELECT * FROM vault_model_configs WHERE model_version = :modelVersion LIMIT 1")
    suspend fun getModelConfig(modelVersion: String): VaultModelConfigEntity?
}
