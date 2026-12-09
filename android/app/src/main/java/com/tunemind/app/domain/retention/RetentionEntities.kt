package com.tunemind.app.domain.retention

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query

@Entity(
    tableName = "daily_insights_history",
    indices = [
        Index(value = ["user_id", "day_key", "template_id"], unique = true),
        Index(value = ["user_id", "shown_at_ms"]),
    ],
)
data class DailyInsightHistoryEntity(
    @PrimaryKey
    @ColumnInfo(name = "insight_id")
    val insightId: String,
    @ColumnInfo(name = "user_id")
    val userId: String,
    @ColumnInfo(name = "day_key")
    val dayKey: String,
    @ColumnInfo(name = "template_id")
    val templateId: String,
    @ColumnInfo(name = "headline")
    val headline: String,
    @ColumnInfo(name = "body")
    val body: String,
    @ColumnInfo(name = "shown_at_ms")
    val shownAtMs: Long,
)

@Entity(
    tableName = "user_followed_artists",
    primaryKeys = ["user_id", "artist_key"],
    indices = [Index(value = ["user_id", "followed_at_ms"])],
)
data class FollowedArtistEntity(
    @ColumnInfo(name = "user_id")
    val userId: String,
    @ColumnInfo(name = "artist_key")
    val artistKey: String,
    @ColumnInfo(name = "artist_name")
    val artistName: String,
    @ColumnInfo(name = "followed_at_ms")
    val followedAtMs: Long,
)

@Entity(
    tableName = "discovery_feedback",
    indices = [
        Index(value = ["user_id", "recording_id"]),
        Index(value = ["user_id", "created_at_ms"]),
    ],
)
data class DiscoveryFeedbackEntity(
    @PrimaryKey
    @ColumnInfo(name = "feedback_id")
    val feedbackId: String,
    @ColumnInfo(name = "user_id")
    val userId: String,
    @ColumnInfo(name = "recording_id")
    val recordingId: String,
    @ColumnInfo(name = "title")
    val title: String,
    @ColumnInfo(name = "artist")
    val artist: String,
    @ColumnInfo(name = "feedback_type")
    val feedbackType: String, // LIKE, NOT_INTERESTED, MORE_LIKE_THIS, LESS_LIKE_THIS, ALREADY_KNOW, SAVE_FOR_LATER
    @ColumnInfo(name = "discovery_mode")
    val discoveryMode: String, // familiar, balanced, explore
    @ColumnInfo(name = "model_version")
    val modelVersion: String,
    @ColumnInfo(name = "context_label")
    val contextLabel: String = "for_you",
    @ColumnInfo(name = "created_at_ms")
    val createdAtMs: Long,
)

@Dao
interface RetentionDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun recordDailyInsight(entity: DailyInsightHistoryEntity)

    @Query("SELECT * FROM daily_insights_history WHERE user_id = :userId ORDER BY shown_at_ms DESC LIMIT :limit")
    suspend fun recentDailyInsights(userId: String, limit: Int = 30): List<DailyInsightHistoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun followArtist(entity: FollowedArtistEntity)

    @Query("DELETE FROM user_followed_artists WHERE user_id = :userId AND artist_key = :artistKey")
    suspend fun unfollowArtist(userId: String, artistKey: String)

    @Query("SELECT EXISTS(SELECT 1 FROM user_followed_artists WHERE user_id = :userId AND artist_key = :artistKey)")
    suspend fun isFollowingArtist(userId: String, artistKey: String): Boolean

    @Query("SELECT * FROM user_followed_artists WHERE user_id = :userId ORDER BY followed_at_ms DESC")
    suspend fun listFollowedArtists(userId: String): List<FollowedArtistEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun recordDiscoveryFeedback(entity: DiscoveryFeedbackEntity)

    @Query("SELECT * FROM discovery_feedback WHERE user_id = :userId ORDER BY created_at_ms DESC LIMIT :limit")
    suspend fun listDiscoveryFeedback(userId: String, limit: Int = 300): List<DiscoveryFeedbackEntity>
}
