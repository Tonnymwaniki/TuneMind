package com.tunemind.app.domain.recommendation

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

data class RecommendationIdentityProjection(
    val id: String,
    val title: String,
    val artist: String,
    val trackId: String,
    val spotifyUri: String?
)

@Dao
interface AiRecommendationDao {

    @Query("SELECT * FROM ai_recommendation_crate WHERE isDismissed = 0 ORDER BY recommendedAtMs DESC")
    fun observeAll(): Flow<List<AiRecommendationEntity>>

    @Query("SELECT * FROM ai_recommendation_crate WHERE isDismissed = 0 ORDER BY recommendedAtMs DESC LIMIT :limit")
    fun observeRecent(limit: Int = 30): Flow<List<AiRecommendationEntity>>

    @Query("SELECT * FROM ai_recommendation_crate WHERE isSaved = 1 AND isDismissed = 0 ORDER BY recommendedAtMs DESC")
    fun observeSaved(): Flow<List<AiRecommendationEntity>>

    @Query("SELECT * FROM ai_recommendation_crate WHERE timeSlotKey = :slotKey AND isDismissed = 0 ORDER BY recommendedAtMs DESC LIMIT :limit")
    fun observeByTimeSlot(slotKey: String, limit: Int = 20): Flow<List<AiRecommendationEntity>>

    @Query("SELECT * FROM ai_recommendation_crate WHERE dropDateKey = :dateKey AND isDismissed = 0 ORDER BY isWildcard ASC, matchScorePercent DESC")
    suspend fun getByDropDateSnapshot(dateKey: String): List<AiRecommendationEntity>

    @Query("SELECT * FROM ai_recommendation_crate WHERE dropDateKey != '' AND dropDateKey < :todayDateKey ORDER BY recommendedAtMs DESC LIMIT :limit")
    suspend fun getPreviousDropsForEvaluation(todayDateKey: String, limit: Int = 24): List<AiRecommendationEntity>

    @Query("SELECT DISTINCT title FROM ai_recommendation_crate")
    suspend fun getAllKnownTitles(): List<String>

    @Query("SELECT id, title, artist, trackId, spotifyUri FROM ai_recommendation_crate")
    suspend fun getAllIdentityProjections(): List<RecommendationIdentityProjection>

    @Query("UPDATE ai_recommendation_crate SET spotifyUri = NULL WHERE spotifyUri IS NOT NULL AND spotifyUri NOT LIKE 'spotify:track:%'")
    suspend fun clearInvalidSpotifyUris()

    @Query("SELECT DISTINCT (title || ' by ' || artist) FROM ai_recommendation_crate WHERE wasPlayed = 1 OR isSaved = 1 ORDER BY recommendedAtMs DESC LIMIT 15")
    suspend fun getPositiveFeedbackSignals(): List<String>

    @Query("SELECT DISTINCT (title || ' by ' || artist) FROM ai_recommendation_crate WHERE isDismissed = 1 ORDER BY recommendedAtMs DESC LIMIT 15")
    suspend fun getDismissedSignals(): List<String>

    @Query("SELECT EXISTS(SELECT 1 FROM ai_recommendation_crate WHERE dropDateKey = :date)")
    suspend fun hasDrop(date: String): Boolean

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertDrop(items: List<AiRecommendationEntity>)

    @Query("UPDATE ai_recommendation_crate SET album = COALESCE(:album, album), previewUrl = COALESCE(:previewUrl, previewUrl), spotifyUri = COALESCE(:spotifyUri, spotifyUri), trackId = :trackId WHERE id = :id")
    suspend fun updateDropMedia(id: String, album: String?, previewUrl: String?, spotifyUri: String?, trackId: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<AiRecommendationEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(item: AiRecommendationEntity)

    @Query("UPDATE ai_recommendation_crate SET isSaved = :saved, lastInteractedAtMs = :now WHERE id = :id")
    suspend fun updateSaved(id: String, saved: Boolean, now: Long = System.currentTimeMillis())

    @Query("UPDATE ai_recommendation_crate SET wasPlayed = 1, playCount = playCount + 1, avgVolumeUsedRatio = CASE WHEN :volumeRatio > 0 THEN :volumeRatio ELSE avgVolumeUsedRatio END, lastInteractedAtMs = :now WHERE id = :id")
    suspend fun markPlayed(id: String, volumeRatio: Float = 0f, now: Long = System.currentTimeMillis())

    @Query(
        """
        UPDATE ai_recommendation_crate
        SET listenedDurationMs = CASE WHEN :listenedMs > listenedDurationMs THEN :listenedMs ELSE listenedDurationMs END,
            trackDurationMs = CASE WHEN :durationMs > 0 THEN :durationMs ELSE trackDurationMs END,
            avgVolumeUsedRatio = CASE WHEN :volumeRatio > 0 THEN :volumeRatio ELSE avgVolumeUsedRatio END,
            completedListenCount = completedListenCount + CASE WHEN :isCompleted = 1 THEN 1 ELSE 0 END,
            wasPlayed = 1,
            lastInteractedAtMs = :now
        WHERE id = :id
        """
    )
    suspend fun recordListeningOutcome(
        id: String,
        listenedMs: Long,
        durationMs: Long,
        volumeRatio: Float,
        isCompleted: Int,
        now: Long = System.currentTimeMillis()
    )

    @Query("UPDATE ai_recommendation_crate SET isDismissed = 1, lastInteractedAtMs = :now WHERE id = :id")
    suspend fun dismiss(id: String, now: Long = System.currentTimeMillis())

    @Query("UPDATE ai_recommendation_crate SET isDismissed = 0, lastInteractedAtMs = :now WHERE id = :id")
    suspend fun restoreDismissed(id: String, now: Long = System.currentTimeMillis())

    @Query("DELETE FROM ai_recommendation_crate WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM ai_recommendation_crate WHERE isSaved = 0 AND recommendedAtMs < :cutoffMs")
    suspend fun pruneOldUnsaved(cutoffMs: Long)

    @Query("DELETE FROM ai_recommendation_crate WHERE telemetryBasisSummary LIKE 'OFFLINE_FALLBACK:%'")
    suspend fun clearOfflineFallbacks()

    @Query("SELECT COUNT(*) FROM ai_recommendation_crate WHERE wasPlayed = 1")
    fun observePlayedCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM ai_recommendation_crate WHERE isSaved = 1 AND isDismissed = 0")
    fun observeSavedCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM ai_recommendation_crate WHERE isDismissed = 1")
    fun observeDismissedCount(): Flow<Int>
}
