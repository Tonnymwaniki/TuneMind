package com.tunemind.app.domain.wrap

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query

@Entity(
    tableName = "wrap_snapshots",
    indices = [
        Index(value = ["user_id", "period_type", "period_key"], unique = true),
        Index(value = ["user_id", "generated_at_ms"]),
    ],
)
data class WrapSnapshotEntity(
    @PrimaryKey
    @ColumnInfo(name = "snapshot_id")
    val snapshotId: String,
    @ColumnInfo(name = "user_id")
    val userId: String,
    @ColumnInfo(name = "period_type")
    val periodType: String,
    @ColumnInfo(name = "period_key")
    val periodKey: String,
    @ColumnInfo(name = "template_version")
    val templateVersion: Int,
    @ColumnInfo(name = "period_label")
    val periodLabel: String,
    @ColumnInfo(name = "period_start_ms")
    val periodStartMs: Long,
    @ColumnInfo(name = "period_end_ms")
    val periodEndMs: Long,
    @ColumnInfo(name = "timezone_id")
    val timezoneId: String,
    @ColumnInfo(name = "payload_json")
    val payloadJson: String,
    @ColumnInfo(name = "dna_json")
    val dnaJson: String?,
    @ColumnInfo(name = "card_count")
    val cardCount: Int,
    @ColumnInfo(name = "generated_at_ms")
    val generatedAtMs: Long,
    @ColumnInfo(name = "last_viewed_card_index")
    val lastViewedCardIndex: Int = 0,
    @ColumnInfo(name = "completed_at_ms")
    val completedAtMs: Long? = null,
    @ColumnInfo(name = "public_slug")
    val publicSlug: String? = null,
    @ColumnInfo(name = "public_revoke_token")
    val publicRevokeToken: String? = null,
)

@Dao
interface WrapSnapshotDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: WrapSnapshotEntity)

    @Query(
        """
        SELECT * FROM wrap_snapshots
        WHERE user_id = :userId AND period_type = :periodType AND period_key = :periodKey
        LIMIT 1
        """
    )
    suspend fun findByKey(userId: String, periodType: String, periodKey: String): WrapSnapshotEntity?

    @Query("SELECT * FROM wrap_snapshots WHERE snapshot_id = :snapshotId LIMIT 1")
    suspend fun findById(snapshotId: String): WrapSnapshotEntity?

    @Query(
        """
        SELECT * FROM wrap_snapshots
        WHERE user_id = :userId
        ORDER BY period_end_ms DESC, generated_at_ms DESC
        LIMIT :limit
        """
    )
    suspend fun listByUser(userId: String, limit: Int = 60): List<WrapSnapshotEntity>

    @Query(
        """
        SELECT * FROM wrap_snapshots
        WHERE user_id = :userId AND period_type = :periodType
        ORDER BY period_end_ms DESC, generated_at_ms DESC
        LIMIT :limit
        """
    )
    suspend fun listByUserAndType(userId: String, periodType: String, limit: Int = 24): List<WrapSnapshotEntity>

    @Query(
        """
        UPDATE wrap_snapshots
        SET last_viewed_card_index = :cardIndex,
            completed_at_ms = CASE WHEN :completedAtMs IS NOT NULL THEN :completedAtMs ELSE completed_at_ms END
        WHERE snapshot_id = :snapshotId
        """
    )
    suspend fun updateProgress(snapshotId: String, cardIndex: Int, completedAtMs: Long?)

    @Query(
        """
        UPDATE wrap_snapshots
        SET public_slug = :slug, public_revoke_token = :revokeToken
        WHERE snapshot_id = :snapshotId
        """
    )
    suspend fun updatePublicShare(snapshotId: String, slug: String?, revokeToken: String?)

    @Query("DELETE FROM wrap_snapshots WHERE snapshot_id = :snapshotId")
    suspend fun deleteById(snapshotId: String)
}
