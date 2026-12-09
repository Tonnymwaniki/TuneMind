package com.tunemind.app.domain.health

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query

/**
 * Conservative record of confirmed or suspected observer downtime / tracking gaps.
 * Never fabricates missed plays or assumes the user was listening during downtime.
 */
@Entity(
    tableName = "observation_gaps",
    indices = [Index(value = ["start_ms"], orders = [Index.Order.DESC])]
)
data class ObservationGapEntity(
    @PrimaryKey
    @ColumnInfo(name = "gap_id")
    val gapId: String,

    @ColumnInfo(name = "start_ms")
    val startMs: Long,

    @ColumnInfo(name = "end_ms")
    val endMs: Long? = null,

    @ColumnInfo(name = "category")
    val category: String, // PERMISSION_REVOKED | OBSERVER_DISCONNECTED | PROCESS_RESTART | STORAGE_ERROR | SYNC_BACKLOG

    @ColumnInfo(name = "evidence_source")
    val evidenceSource: String,

    @ColumnInfo(name = "confidence")
    val confidence: String = "CONFIRMED", // CONFIRMED | SUSPECTED

    @ColumnInfo(name = "recovered")
    val recovered: Boolean = false,

    @ColumnInfo(name = "note")
    val note: String = "",
)

/**
 * User-submitted missing play report, kept strictly separate from directly observed plays.
 */
@Entity(
    tableName = "missing_play_reports",
    indices = [Index(value = ["created_at_ms"], orders = [Index.Order.DESC])]
)
data class MissingPlayReportEntity(
    @PrimaryKey
    @ColumnInfo(name = "report_id")
    val reportId: String,

    @ColumnInfo(name = "title")
    val title: String,

    @ColumnInfo(name = "artist")
    val artist: String,

    @ColumnInfo(name = "platform")
    val platform: String,

    @ColumnInfo(name = "approx_played_at_ms")
    val approxPlayedAtMs: Long,

    @ColumnInfo(name = "description")
    val description: String = "",

    @ColumnInfo(name = "converted_to_manual")
    val convertedToManual: Boolean = false,

    @ColumnInfo(name = "created_at_ms")
    val createdAtMs: Long = System.currentTimeMillis(),
)

/**
 * Offline cache of generated Universal Music Links keyed by canonical recordingId (`tm_recording_*`).
 */
@Entity(
    tableName = "universal_link_cache",
    indices = [Index(value = ["slug"], unique = true)]
)
data class UniversalLinkCacheEntity(
    @PrimaryKey
    @ColumnInfo(name = "recording_id")
    val recordingId: String,

    @ColumnInfo(name = "slug")
    val slug: String,

    @ColumnInfo(name = "public_url")
    val publicUrl: String,

    @ColumnInfo(name = "title")
    val title: String,

    @ColumnInfo(name = "artist")
    val artist: String,

    @ColumnInfo(name = "album")
    val album: String = "",

    @ColumnInfo(name = "provider_links_json")
    val providerLinksJson: String = "[]",

    @ColumnInfo(name = "updated_at_ms")
    val updatedAtMs: Long = System.currentTimeMillis(),
)

@Dao
interface HealthAndLinksDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertGap(gap: ObservationGapEntity)

    @Query("SELECT * FROM observation_gaps ORDER BY start_ms DESC LIMIT :limit")
    suspend fun getRecentGaps(limit: Int = 50): List<ObservationGapEntity>

    @Query("SELECT * FROM observation_gaps WHERE recovered = 0 ORDER BY start_ms DESC LIMIT 1")
    suspend fun getOpenGap(): ObservationGapEntity?

    @Query("UPDATE observation_gaps SET end_ms = :endMs, recovered = 1 WHERE recovered = 0")
    suspend fun closeOpenGaps(endMs: Long = System.currentTimeMillis())

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertMissingPlayReport(report: MissingPlayReportEntity)

    @Query("SELECT * FROM missing_play_reports ORDER BY created_at_ms DESC LIMIT :limit")
    suspend fun getMissingPlayReports(limit: Int = 30): List<MissingPlayReportEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertUniversalLink(entry: UniversalLinkCacheEntity)

    @Query("SELECT * FROM universal_link_cache WHERE recording_id = :recordingId LIMIT 1")
    suspend fun getCachedUniversalLink(recordingId: String): UniversalLinkCacheEntity?
}
