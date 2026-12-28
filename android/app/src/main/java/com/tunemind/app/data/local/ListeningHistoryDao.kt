package com.tunemind.app.data.local

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.DatabaseView
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "listening_corrections")
data class ListeningCorrection(
    @PrimaryKey @ColumnInfo(name = "play_log_id") val playLogId: String,
    val title: String?,
    val artist: String?,
    val album: String?,
    val hidden: Boolean
)

internal const val LISTENING_HISTORY_BASE_QUERY = """
    SELECT p.play_log_id, p.canonical_track_key, p.track_id, p.recording_id,
           COALESCE(c.title, p.title) AS title, COALESCE(c.artist, p.artist) AS artist,
           COALESCE(c.album, p.album) AS album, p.source_package, p.source_app_name,
           p.played_at_ms, p.listened_ms, p.track_duration_ms, p.completion_ratio,
           p.was_skipped, p.synced_to_cloud, p.import_batch_id, p.measured_playback_ms
    FROM cross_app_play_log p
    LEFT JOIN listening_corrections c ON c.play_log_id = p.play_log_id
    WHERE COALESCE(c.hidden, 0) = 0
"""

internal const val AD_ID_SQL = """
    LOWER(TRIM(track_id)) IN ('spotify:ad', 'spotify:advertisement', 'spotify_ad', 'spotify-ad')
    OR LOWER(TRIM(track_id)) GLOB 'spotify:ad:*'
    OR LOWER(TRIM(track_id)) GLOB 'spotify:advertisement:*'
    OR LOWER(TRIM(track_id)) GLOB 'spotify[_-]ad[_:-]*'
    OR LOWER(TRIM(track_id)) GLOB 'spotify[_-]advertisement[_:-]*'
    OR LOWER(TRIM(track_id)) GLOB 'ad:*'
    OR LOWER(TRIM(track_id)) GLOB 'advertisement:*'
    OR LOWER(TRIM(track_id)) GLOB 'commercial:*'
"""
internal const val AD_LABELS_SQL = """('ad', 'advertisement', 'spotify ad', 'spotify advertisement',
    'commercial break', 'werbung', 'publicité', 'annonce publicitaire', 'anuncio', 'publicidad',
    'annuncio pubblicitario', 'reklam')"""
internal const val AD_PLACEHOLDER_ARTISTS_SQL = """('', 'unknown artist', 'unknown', 'music',
    'advertisement', 'spotify', 'spotify ads', 'youtube', 'youtube music')"""
internal const val SPOTIFY_AD_ARTISTS_SQL = "('spotify', 'spotify ads', 'advertisement')"

internal const val LISTENING_HISTORY_QUERY = LISTENING_HISTORY_BASE_QUERY + """
      AND NOT (
          $AD_ID_SQL
          OR (LOWER(TRIM(p.source_package)) = 'com.spotify.music'
              AND LOWER(TRIM(COALESCE(c.artist, p.artist))) IN $SPOTIFY_AD_ARTISTS_SQL)
          OR (LOWER(RTRIM(TRIM(COALESCE(c.title, p.title)), '.:!…')) IN $AD_LABELS_SQL
              AND LOWER(TRIM(COALESCE(c.artist, p.artist))) IN $AD_PLACEHOLDER_ARTISTS_SQL)
      )
"""

@DatabaseView(value = LISTENING_HISTORY_QUERY, viewName = "listening_history")
data class ListeningHistoryRow(
    @ColumnInfo(name = "play_log_id") val playLogId: String,
    @ColumnInfo(name = "played_at_ms") val playedAtMs: Long
)

data class ListeningRank(
    val itemKey: String,
    val title: String,
    val artist: String,
    val album: String,
    val plays: Long,
    val estimatedMs: Long,
    val lastPlayedMs: Long,
    val score: Long,
    val tieValue: Long,
)

data class ListeningFact(
    val id: String,
    val recordingKey: String,
    val title: String,
    val artist: String,
    val album: String,
    val genre: String?,
    val source: String,
    val sourceLabel: String,
    val atMs: Long,
    val estimatedMs: Long?,
    val measuredMs: Long?,
    val skipped: Boolean
)

data class ListeningImportBatch(
    val batchId: String,
    @ColumnInfo(name = "rowCount") val rows: Int,
    val firstMs: Long,
    val lastMs: Long
)

@Dao
interface ListeningHistoryDao {
    @Query("SELECT COUNT(*) FROM listening_history")
    fun observeChanges(): Flow<Long>

    @Query("SELECT COUNT(*) FROM listening_history WHERE was_skipped = 0")
    suspend fun countedPlays(): Long

    @Query("SELECT * FROM listening_history WHERE was_skipped = 0 AND played_at_ms < :endMs ORDER BY played_at_ms DESC LIMIT 1")
    suspend fun lastCountedBefore(endMs: Long): CrossAppPlayLogEntity?

    @Query("SELECT DISTINCT source_package FROM listening_history WHERE source_package <> '' ORDER BY source_package")
    suspend fun sources(): List<String>

    @Query("""
        SELECT * FROM listening_history
        WHERE played_at_ms >= :startMs AND played_at_ms < :endMs
          AND (:source = '' OR source_package = :source)
          AND (:query = '' OR INSTR(LOWER(title), :query) > 0 OR INSTR(LOWER(artist), :query) > 0
               OR INSTR(LOWER(album), :query) > 0)
          AND (:recording = '' OR recording_id = :recording
               OR (recording_id = '' AND canonical_track_key = :recording))
          AND (:groupKey = '' OR CASE :groupKind
              WHEN 'artists' THEN LOWER(TRIM(artist))
              WHEN 'albums' THEN LOWER(TRIM(album) || '|' || TRIM(artist))
              WHEN 'genres' THEN (SELECT LOWER(l.genre) FROM cross_app_track_library l
                                  WHERE l.canonical_track_key = listening_history.canonical_track_key)
              WHEN 'players' THEN source_package
              ELSE COALESCE(NULLIF(recording_id, ''), canonical_track_key) END = :groupKey)
          AND (played_at_ms < :beforeMs OR (played_at_ms = :beforeMs AND play_log_id < :beforeId))
        ORDER BY played_at_ms DESC, play_log_id DESC LIMIT :limit
    """)
    suspend fun page(
        startMs: Long, endMs: Long, source: String, query: String, recording: String,
        beforeMs: Long, beforeId: String, limit: Int,
        groupKind: String = "", groupKey: String = ""
    ): List<CrossAppPlayLogEntity>

    @Query("""
        SELECT h.play_log_id AS id,
            COALESCE(NULLIF(h.recording_id, ''), h.canonical_track_key) AS recordingKey,
            h.title, h.artist, h.album, NULLIF(NULLIF(l.genre, ''), 'Music') AS genre,
            h.source_package AS source, h.source_app_name AS sourceLabel, h.played_at_ms AS atMs,
            CASE WHEN h.measured_playback_ms IS NOT NULL THEN h.measured_playback_ms
                 WHEN h.play_log_id GLOB 'sp_recent_*' THEN NULL ELSE NULLIF(h.listened_ms, 0) END AS estimatedMs,
            h.measured_playback_ms AS measuredMs, h.was_skipped AS skipped
        FROM listening_history h LEFT JOIN cross_app_track_library l
            ON l.canonical_track_key = h.canonical_track_key
        WHERE h.played_at_ms >= :startMs AND h.played_at_ms < :endMs
          AND (:source = '' OR h.source_package = :source)
          AND (:recording = '' OR h.recording_id = :recording
               OR (h.recording_id = '' AND h.canonical_track_key = :recording))
          AND (:groupKey = '' OR CASE :groupKind
              WHEN 'artists' THEN LOWER(TRIM(h.artist))
              WHEN 'albums' THEN LOWER(TRIM(h.album) || '|' || TRIM(h.artist))
              WHEN 'genres' THEN LOWER(l.genre)
              WHEN 'players' THEN h.source_package
              ELSE COALESCE(NULLIF(h.recording_id, ''), h.canonical_track_key) END = :groupKey)
          AND (h.played_at_ms < :beforeMs OR (h.played_at_ms = :beforeMs AND h.play_log_id < :beforeId))
        ORDER BY h.played_at_ms DESC, h.play_log_id DESC LIMIT 500
    """)
    suspend fun facts(
        startMs: Long, endMs: Long, source: String, recording: String, beforeMs: Long, beforeId: String,
        groupKind: String = "", groupKey: String = ""
    ): List<ListeningFact>

    @Query("""
        SELECT COUNT(*) FROM (
            SELECT MIN(played_at_ms) AS firstPlayed
            FROM listening_history
            WHERE was_skipped = 0 AND played_at_ms < :endMs
               AND (:source = '' OR source_package = :source)
               AND (NOT :artists OR (TRIM(artist) <> '' AND LOWER(TRIM(artist)) <> 'unknown artist'))
            GROUP BY CASE WHEN :artists THEN LOWER(TRIM(artist))
                          ELSE COALESCE(NULLIF(recording_id, ''), canonical_track_key) END
        ) WHERE firstPlayed >= :startMs
    """)
    suspend fun discoveries(startMs: Long, endMs: Long, source: String, artists: Boolean): Int

    @Query("""
        WITH candidates AS (
            SELECT CASE :dimension
                WHEN 'artists' THEN NULLIF(LOWER(TRIM(h.artist)), '')
                WHEN 'albums' THEN CASE WHEN TRIM(h.album) <> '' THEN LOWER(TRIM(h.album) || '|' || TRIM(h.artist)) END
                WHEN 'genres' THEN NULLIF(LOWER(NULLIF(l.genre, 'Music')), '')
                WHEN 'players' THEN NULLIF(h.source_package, '')
                ELSE COALESCE(NULLIF(h.recording_id, ''), h.canonical_track_key)
            END AS itemKey,
            CASE :dimension WHEN 'artists' THEN h.artist WHEN 'albums' THEN h.album
                WHEN 'genres' THEN l.genre WHEN 'players' THEN h.source_app_name ELSE h.title END AS label,
            CASE WHEN :dimension IN ('songs', 'albums') THEN h.artist ELSE '' END AS artist,
            CASE WHEN :dimension = 'songs' THEN h.album ELSE '' END AS album,
            CASE WHEN h.measured_playback_ms IS NOT NULL THEN h.measured_playback_ms
                WHEN h.play_log_id GLOB 'sp_recent_*' THEN 0 ELSE MAX(h.listened_ms, 0) END AS timeMs,
            h.played_at_ms AS playedAt
            FROM listening_history h LEFT JOIN cross_app_track_library l
                ON l.canonical_track_key = h.canonical_track_key
            WHERE h.played_at_ms >= :startMs AND h.played_at_ms < :endMs AND h.was_skipped = 0
              AND (:source = '' OR h.source_package = :source)
        ), metrics AS (
            SELECT itemKey, MIN(label) AS title, MIN(artist) AS artist, MIN(album) AS album,
                COUNT(*) AS plays, SUM(timeMs) AS estimatedMs, MAX(playedAt) AS lastPlayedMs
            FROM candidates WHERE itemKey IS NOT NULL AND itemKey <> '' AND itemKey <> 'unknown artist'
            GROUP BY itemKey
        ), ranked AS (
            SELECT *, CASE WHEN :byTime THEN estimatedMs ELSE plays END AS score,
                      CASE WHEN :byTime THEN plays ELSE estimatedMs END AS tieValue FROM metrics
        )
        SELECT * FROM ranked
        WHERE (:afterScore IS NULL OR score < :afterScore
          OR (score = :afterScore AND (tieValue < :afterTie OR (tieValue = :afterTie AND itemKey > :afterKey))))
          AND lastPlayedMs < :playedBefore AND plays >= :minimumPlays
        ORDER BY CASE WHEN :randomOrder THEN RANDOM() END, score DESC, tieValue DESC, itemKey ASC LIMIT :limit
    """)
    suspend fun ranks(
        startMs: Long, endMs: Long, source: String, dimension: String, byTime: Boolean,
        afterScore: Long?, afterTie: Long?, afterKey: String?, limit: Int,
        playedBefore: Long = Long.MAX_VALUE, minimumPlays: Int = 1, randomOrder: Boolean = false
    ): List<ListeningRank>

    @Query("SELECT * FROM listening_corrections WHERE play_log_id = :id")
    suspend fun correction(id: String): ListeningCorrection?

    @Query("""
        SELECT c.* FROM listening_corrections c JOIN cross_app_play_log p ON p.play_log_id = c.play_log_id
        ORDER BY p.played_at_ms DESC, p.play_log_id DESC LIMIT 100
    """)
    suspend fun corrections(): List<ListeningCorrection>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun correct(value: ListeningCorrection)

    @Query("DELETE FROM listening_corrections WHERE play_log_id = :id")
    suspend fun restore(id: String)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertImports(plays: List<CrossAppPlayLogEntity>): List<Long>

    @Query("""
        SELECT import_batch_id AS batchId, COUNT(*) AS rowCount, MIN(played_at_ms) AS firstMs, MAX(played_at_ms) AS lastMs
        FROM cross_app_play_log WHERE import_batch_id IS NOT NULL GROUP BY import_batch_id ORDER BY lastMs DESC
    """)
    suspend fun imports(): List<ListeningImportBatch>

    @Query("""
        DELETE FROM listening_corrections WHERE play_log_id IN
        (SELECT play_log_id FROM cross_app_play_log WHERE import_batch_id = :batchId)
    """)
    suspend fun removeImportCorrections(batchId: String)

    @Query("DELETE FROM cross_app_play_log WHERE import_batch_id = :batchId")
    suspend fun removeImportedRows(batchId: String)

    @Transaction
    suspend fun undoImport(batchId: String) {
        removeImportCorrections(batchId)
        removeImportedRows(batchId)
    }
}
