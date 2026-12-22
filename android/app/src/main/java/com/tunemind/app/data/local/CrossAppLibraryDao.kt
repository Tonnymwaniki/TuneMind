package com.tunemind.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

private const val MUSIC_LIBRARY_WHERE = """NOT (
    $AD_ID_SQL
    OR (LOWER(TRIM(primary_source_package)) = 'com.spotify.music' AND LOWER(TRIM(artist)) IN $SPOTIFY_AD_ARTISTS_SQL)
    OR (LOWER(RTRIM(TRIM(title), '.:!…')) IN $AD_LABELS_SQL AND LOWER(TRIM(artist)) IN $AD_PLACEHOLDER_ARTISTS_SQL)
)"""

@Dao
interface CrossAppLibraryDao {

    @Query("SELECT * FROM cross_app_track_library WHERE $MUSIC_LIBRARY_WHERE ORDER BY last_played_at_ms DESC")
    fun observeAllLibraryTracks(): Flow<List<CrossAppTrackEntity>>

    @Query("SELECT * FROM cross_app_track_library WHERE is_liked = 1 AND $MUSIC_LIBRARY_WHERE ORDER BY last_played_at_ms DESC")
    fun observeLikedLibraryTracks(): Flow<List<CrossAppTrackEntity>>

    @Query("SELECT * FROM listening_history ORDER BY played_at_ms DESC LIMIT :limit")
    fun observePlayLogs(limit: Int = 500): Flow<List<CrossAppPlayLogEntity>>

    @Query("SELECT * FROM cross_app_track_library WHERE $MUSIC_LIBRARY_WHERE ORDER BY last_played_at_ms DESC")
    suspend fun getAllLibraryTracksOnce(): List<CrossAppTrackEntity>

    @Query("SELECT * FROM cross_app_track_library WHERE canonical_track_key = :canonicalTrackKey AND $MUSIC_LIBRARY_WHERE LIMIT 1")
    suspend fun getTrackByKey(canonicalTrackKey: String): CrossAppTrackEntity?

    @Query("SELECT * FROM cross_app_track_library WHERE recording_id = :recordingId AND $MUSIC_LIBRARY_WHERE LIMIT 1")
    suspend fun getTrackByRecordingId(recordingId: String): CrossAppTrackEntity?

    @Query("SELECT * FROM listening_history WHERE canonical_track_key = :canonicalTrackKey OR (recording_id != '' AND recording_id = :recordingId) ORDER BY played_at_ms DESC LIMIT :limit")
    suspend fun getPlayLogsForRecording(canonicalTrackKey: String, recordingId: String, limit: Int = 100): List<CrossAppPlayLogEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRecordingIdentity(identity: RecordingIdentityEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertRecordingPlatformIdentity(platform: RecordingPlatformIdentityEntity)

    @Query("SELECT * FROM recording_identities WHERE recording_id = :recordingId LIMIT 1")
    suspend fun getRecordingIdentity(recordingId: String): RecordingIdentityEntity?

    @Query("SELECT * FROM recording_platform_identities WHERE recording_id = :recordingId ORDER BY matching_confidence DESC, last_observed_at_ms DESC")
    suspend fun getPlatformIdentitiesForRecording(recordingId: String): List<RecordingPlatformIdentityEntity>

    @Query("SELECT * FROM listening_history ORDER BY played_at_ms DESC LIMIT :limit")
    suspend fun getPlayLogsOnce(limit: Int = 500): List<CrossAppPlayLogEntity>

    @Query("""
        SELECT * FROM listening_history p WHERE p.import_batch_id IS NULL
        AND NOT EXISTS (SELECT 1 FROM listening_corrections c WHERE c.play_log_id = p.play_log_id)
        ORDER BY played_at_ms DESC LIMIT :limit
    """)
    suspend fun getSyncablePlayLogs(limit: Int): List<CrossAppPlayLogEntity>

    @Query("SELECT COUNT(*) FROM cross_app_track_library WHERE $MUSIC_LIBRARY_WHERE")
    suspend fun getTotalLibraryTrackCount(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertLibraryTrack(item: CrossAppTrackEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertLibraryTracks(items: List<CrossAppTrackEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPlayLog(entry: CrossAppPlayLogEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertRestoredPlayLogs(entries: List<CrossAppPlayLogEntity>)

    @Query("UPDATE cross_app_track_library SET is_liked = :liked, updated_at_ms = :updatedAtMs WHERE canonical_track_key = :canonicalTrackKey")
    suspend fun setTrackLiked(canonicalTrackKey: String, liked: Boolean, updatedAtMs: Long = System.currentTimeMillis())

    @Query("UPDATE cross_app_track_library SET is_in_vault = :inVault, updated_at_ms = :updatedAtMs WHERE canonical_track_key = :canonicalTrackKey")
    suspend fun setTrackVaultState(canonicalTrackKey: String, inVault: Boolean, updatedAtMs: Long = System.currentTimeMillis())

    @Query("UPDATE cross_app_track_library SET play_count = :playCount, updated_at_ms = :updatedAtMs WHERE canonical_track_key = :canonicalTrackKey")
    suspend fun updateVerifiedPlayCount(canonicalTrackKey: String, playCount: Int, updatedAtMs: Long = System.currentTimeMillis())

    @Query("SELECT COUNT(*) FROM listening_history WHERE canonical_track_key = :canonicalTrackKey AND was_skipped = 0")
    suspend fun getPlayLogCountForTrack(canonicalTrackKey: String): Int

    @Query(
        """
        UPDATE cross_app_track_library SET
            album_art_url = COALESCE(:albumArtUrl, album_art_url),
            preview_url = COALESCE(:previewUrl, preview_url),
            audius_stream_url = COALESCE(:audiusStreamUrl, audius_stream_url),
            ytm_video_id = COALESCE(:ytmVideoId, ytm_video_id),
            deezer_url = COALESCE(:deezerUrl, deezer_url),
            genre = COALESCE(:genre, genre),
            updated_at_ms = :updatedAtMs
        WHERE canonical_track_key = :canonicalTrackKey
        """
    )
    suspend fun updateTrackMediaLinks(
        canonicalTrackKey: String,
        albumArtUrl: String?,
        previewUrl: String?,
        audiusStreamUrl: String?,
        ytmVideoId: String?,
        deezerUrl: String?,
        genre: String?,
        updatedAtMs: Long = System.currentTimeMillis()
    )

    @Query("DELETE FROM cross_app_track_library")
    suspend fun clearLibraryTracks()

    @Query("DELETE FROM listening_corrections")
    suspend fun clearPlayCorrections()

    @Query("DELETE FROM cross_app_play_log")
    suspend fun deletePlayRows()

    @Transaction
    suspend fun clearPlayLogs() {
        clearPlayCorrections()
        deletePlayRows()
    }

    @Query("""SELECT * FROM cross_app_play_log WHERE source_package IN ('com.spotify.music','com.spotify.lite')
        AND played_at_ms BETWEEN :fromMs AND :toMs AND play_log_id NOT LIKE 'sp_recent_%'""")
    suspend fun spotifyCaptures(fromMs: Long, toMs: Long): List<CrossAppPlayLogEntity>

    @Query("SELECT * FROM cross_app_play_log WHERE play_log_id = :id LIMIT 1")
    suspend fun originalPlay(id: String): CrossAppPlayLogEntity?

    @Query("""UPDATE cross_app_play_log SET listened_ms = :elapsed,
        completion_ratio = MIN(1.0, :elapsed * 1.0 / MAX(1, track_duration_ms)),
        synced_to_cloud = 0 WHERE play_log_id = :id AND listened_ms < :elapsed""")
    suspend fun advancePlay(id: String, elapsed: Long): Int

    @Query("""UPDATE cross_app_track_library SET total_listened_ms = total_listened_ms + :delta,
        last_played_at_ms = MAX(last_played_at_ms, :at), updated_at_ms = :at
        WHERE canonical_track_key = :key""")
    suspend fun advanceTrack(key: String, delta: Long, at: Long)

    @Transaction
    suspend fun checkpoint(id: String, elapsed: Long, measured: Long, at: Long) {
        val play = originalPlay(id) ?: return
        val capped = elapsed.coerceAtMost(play.trackDurationMs)
        if (capped > play.listenedMs && advancePlay(id, capped) == 1) {
            advanceTrack(play.canonicalTrackKey, capped - play.listenedMs, at)
        }
        if (measured > (play.measuredPlaybackMs ?: 0L)) updateMeasuredPlayback(id, measured)
    }

    @Query("UPDATE cross_app_play_log SET measured_playback_ms = MAX(COALESCE(measured_playback_ms, 0), :durationMs) WHERE play_log_id = :id")
    suspend fun updateMeasuredPlayback(id: String, durationMs: Long)

    // ── Universal Visual & Open Catalog Caches ──────────────────────────────────

    @Query("SELECT * FROM universal_track_visual_cache")
    fun observeAllTrackVisuals(): Flow<List<TrackVisualCacheEntity>>

    @Query("SELECT * FROM universal_artist_profile_cache")
    fun observeAllArtistProfiles(): Flow<List<ArtistProfileCacheEntity>>

    @Query("SELECT * FROM universal_track_visual_cache")
    suspend fun getTrackVisualSnapshot(): List<TrackVisualCacheEntity>

    @Query("SELECT * FROM universal_artist_profile_cache")
    suspend fun getArtistProfileSnapshot(): List<ArtistProfileCacheEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTrackVisual(item: TrackVisualCacheEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTrackVisuals(items: List<TrackVisualCacheEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertArtistProfile(item: ArtistProfileCacheEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertArtistProfiles(items: List<ArtistProfileCacheEntity>)

    @Query("DELETE FROM universal_track_visual_cache")
    suspend fun clearTrackVisuals()

    @Query("DELETE FROM universal_artist_profile_cache")
    suspend fun clearArtistProfiles()
}
