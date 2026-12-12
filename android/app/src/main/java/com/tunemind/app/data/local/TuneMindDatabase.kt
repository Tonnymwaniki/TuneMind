package com.tunemind.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.tunemind.app.domain.audio.AudioDeviceDao
import com.tunemind.app.domain.audio.AudioDeviceSessionEntity
import com.tunemind.app.domain.audio.VolumeObservationEntity
import com.tunemind.app.domain.experiment.ExperimentDao
import com.tunemind.app.domain.experiment.ExperimentEntity
import com.tunemind.app.domain.experiment.ExperimentEventEntity
import com.tunemind.app.domain.provider.MusicProviderDao
import com.tunemind.app.domain.provider.MusicProviderEntity
import com.tunemind.app.domain.study.StudyDao
import com.tunemind.app.domain.study.StudyEntity

/**
 * TuneMind local Room database.
 *
 * Version history:
 *   1 — Initial event queue schema.
 *   2 — Versioned observation payloads, save time and local sequence ordering.
 *   3 — Listening study table.
 *   4 — Experiment + experiment_event tables.
 *   5 — Musical moments, audio device sessions, volume observations, and music providers.
 *   6 — Persistent AI Recommendation Crate (chrono-receptive auto-evolving music discovery).
 *   7 — Index and column constraint alignment for AI Recommendation Crate.
 *   8 — Unique title-artist index, subTier, and reinforcement learning telemetry tracking fields.
 *   9–17 — Legacy Spotify tables & TuneMind playlists.
 *   18 — Clean cross-app architecture: drop legacy spotify_* tables, purge synthetic
 *        spotify_web_api_ingestion queue noise, migrate tunemind_playlist_tracks.external_uri,
 *        and create permanent cross_app_track_library, cross_app_play_log, and universal visual caches.
 *   19 — Dopamine Vault V1: persistent user_song_vault_states (vault_song_states),
 *        auditable vault_state_transitions ledger, and versioned vault_model_configs.
 */
@Database(
    entities = [
        EventQueueEntity::class,
        StudyEntity::class,
        ExperimentEntity::class,
        ExperimentEventEntity::class,
        AudioDeviceSessionEntity::class,
        VolumeObservationEntity::class,
        MusicProviderEntity::class,
        com.tunemind.app.domain.recommendation.AiRecommendationEntity::class,
        CrossAppTrackEntity::class,
        CrossAppPlayLogEntity::class,
        ListeningCorrection::class,
        TrackVisualCacheEntity::class,
        ArtistProfileCacheEntity::class,
        RecordingIdentityEntity::class,
        RecordingPlatformIdentityEntity::class,
        TuneMindPlaylistEntity::class,
        TuneMindPlaylistTrackEntity::class,
        com.tunemind.app.domain.vault.VaultSongStateEntity::class,
        com.tunemind.app.domain.vault.VaultStateTransitionEntity::class,
        com.tunemind.app.domain.vault.VaultModelConfigEntity::class,
        com.tunemind.app.domain.wrap.WrapSnapshotEntity::class,
        com.tunemind.app.domain.retention.DailyInsightHistoryEntity::class,
        com.tunemind.app.domain.retention.FollowedArtistEntity::class,
        com.tunemind.app.domain.retention.DiscoveryFeedbackEntity::class,
        com.tunemind.app.domain.health.ObservationGapEntity::class,
        com.tunemind.app.domain.health.MissingPlayReportEntity::class,
        com.tunemind.app.domain.health.UniversalLinkCacheEntity::class
    ],
    views = [ListeningHistoryRow::class],
    version = 26,
    exportSchema = false,
)
abstract class TuneMindDatabase : RoomDatabase() {

    abstract fun eventQueueDao(): EventQueueDao
    abstract fun listeningHistoryDao(): ListeningHistoryDao
    abstract fun studyDao(): StudyDao
    abstract fun experimentDao(): ExperimentDao
    abstract fun audioDeviceDao(): AudioDeviceDao
    abstract fun musicProviderDao(): MusicProviderDao
    abstract fun aiRecommendationDao(): com.tunemind.app.domain.recommendation.AiRecommendationDao
    abstract fun crossAppLibraryDao(): CrossAppLibraryDao
    abstract fun tuneMindPlaylistDao(): TuneMindPlaylistDao
    abstract fun dopamineVaultDao(): com.tunemind.app.domain.vault.DopamineVaultDao
    abstract fun wrapSnapshotDao(): com.tunemind.app.domain.wrap.WrapSnapshotDao
    abstract fun retentionDao(): com.tunemind.app.domain.retention.RetentionDao
    abstract fun healthAndLinksDao(): com.tunemind.app.domain.health.HealthAndLinksDao

    companion object {
        @Volatile
        private var INSTANCE: TuneMindDatabase? = null

        @Volatile
        private var currentDatabaseName: String? = null

        fun getInstance(context: Context): TuneMindDatabase {
            val appCtx = context.applicationContext
            val targetDbName = com.tunemind.app.data.auth.TuneMindAccountStorage.resolveDatabaseName(appCtx)
            val existing = INSTANCE
            if (existing != null && currentDatabaseName == targetDbName) {
                return existing
            }
            return synchronized(this) {
                val syncedExisting = INSTANCE
                if (syncedExisting != null && currentDatabaseName == targetDbName) {
                    return@synchronized syncedExisting
                }
                if (syncedExisting != null && currentDatabaseName != targetDbName) {
                    runCatching { syncedExisting.close() }
                    INSTANCE = null
                }
                val built = Room.databaseBuilder(
                    appCtx,
                    TuneMindDatabase::class.java,
                    targetDbName,
                ).addMigrations(
                        MIGRATION_1_2,
                        MIGRATION_2_3,
                        MIGRATION_3_4,
                        MIGRATION_4_5,
                        MIGRATION_5_6,
                        MIGRATION_6_7,
                        MIGRATION_5_7,
                        MIGRATION_7_8,
                        MIGRATION_8_9,
                        MIGRATION_9_10,
                        MIGRATION_10_11,
                        MIGRATION_11_12,
                        MIGRATION_12_13,
                        MIGRATION_13_14,
                        MIGRATION_14_15,
                        MIGRATION_15_16,
                        MIGRATION_16_17,
                        MIGRATION_15_17,
                        MIGRATION_17_18,
                        MIGRATION_18_19,
                        MIGRATION_19_20,
                        MIGRATION_20_21,
                        MIGRATION_21_22,
                        MIGRATION_22_23,
                        MIGRATION_23_24,
                        MIGRATION_24_25,
                        MIGRATION_25_26,
                    )
                        .setJournalMode(JournalMode.WRITE_AHEAD_LOGGING)
                        .build()
                currentDatabaseName = targetDbName
                INSTANCE = built
                built
            }
        }

        fun closeDatabase() {
            try {
                synchronized(this) {
                    INSTANCE?.close()
                    INSTANCE = null
                    currentDatabaseName = null
                }
            } catch (e: Exception) {
                android.util.Log.e("TuneMindDB", "Error closing database", e)
            }
        }

        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """CREATE TABLE event_queue_v2 (
                        sequence_number INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        event_id TEXT NOT NULL,
                        payload_json TEXT NOT NULL,
                        synced INTEGER NOT NULL,
                        event_time_ms INTEGER NOT NULL,
                        saved_at_ms INTEGER NOT NULL
                    )""".trimIndent(),
                )
                db.execSQL(
                    """INSERT INTO event_queue_v2
                        (event_id, payload_json, synced, event_time_ms, saved_at_ms)
                        SELECT observation_id, payload_json, synced, created_at, created_at
                        FROM event_queue ORDER BY created_at ASC, observation_id ASC""".trimIndent(),
                )
                db.execSQL("DROP TABLE event_queue")
                db.execSQL("ALTER TABLE event_queue_v2 RENAME TO event_queue")
                db.execSQL("CREATE UNIQUE INDEX index_event_queue_event_id ON event_queue(event_id)")
            }
        }

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS listening_study (studyId TEXT PRIMARY KEY NOT NULL, status TEXT NOT NULL, startDateMs INTEGER, endDateMs INTEGER, completedDays INTEGER NOT NULL DEFAULT 0, totalDays INTEGER NOT NULL DEFAULT 7)")
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS experiment (experimentId TEXT PRIMARY KEY NOT NULL, status TEXT NOT NULL, startDateMs INTEGER, endDateMs INTEGER, lastObservationMs INTEGER, observationCount INTEGER NOT NULL DEFAULT 0, totalDays INTEGER NOT NULL DEFAULT 7)")
                db.execSQL("CREATE TABLE IF NOT EXISTS experiment_event (eventId TEXT PRIMARY KEY NOT NULL, experimentId TEXT NOT NULL, payloadJson TEXT NOT NULL, eventTimeMs INTEGER NOT NULL, savedAtMs INTEGER NOT NULL, sourcePackage TEXT NOT NULL)")
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS musical_moments (
                        momentId TEXT PRIMARY KEY NOT NULL,
                        trackTitle TEXT NOT NULL,
                        trackArtist TEXT NOT NULL,
                        trackAlbum TEXT,
                        sourcePackage TEXT,
                        providerTrackId TEXT,
                        startPositionMs INTEGER NOT NULL,
                        endPositionMs INTEGER NOT NULL,
                        preferredPlaybackDurationMs INTEGER NOT NULL,
                        discoveryMethod TEXT NOT NULL DEFAULT 'USER_MARKED',
                        confidence REAL,
                        userConfirmed INTEGER NOT NULL DEFAULT 1,
                        customName TEXT,
                        createdAt INTEGER NOT NULL,
                        updatedAt INTEGER NOT NULL,
                        lastPlayedAt INTEGER
                    )
                """.trimIndent())
                db.execSQL("CREATE INDEX IF NOT EXISTS index_musical_moments_trackTitle_trackArtist ON musical_moments(trackTitle, trackArtist)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_musical_moments_userConfirmed ON musical_moments(userConfirmed)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_musical_moments_createdAt ON musical_moments(createdAt)")

                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS audio_device_sessions (
                        deviceSessionId TEXT PRIMARY KEY NOT NULL,
                        episodeId TEXT,
                        deviceType TEXT NOT NULL,
                        deviceName TEXT,
                        connectionType TEXT NOT NULL,
                        connectedAt INTEGER NOT NULL,
                        disconnectedAt INTEGER,
                        identificationConfidence TEXT NOT NULL DEFAULT 'OBSERVED_HARDWARE'
                    )
                """.trimIndent())
                db.execSQL("CREATE INDEX IF NOT EXISTS index_audio_device_sessions_deviceType ON audio_device_sessions(deviceType)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_audio_device_sessions_connectedAt ON audio_device_sessions(connectedAt)")

                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS volume_observations (
                        volumeObservationId TEXT PRIMARY KEY NOT NULL,
                        deviceSessionId TEXT,
                        occurredAt INTEGER NOT NULL,
                        streamType TEXT NOT NULL,
                        volumeIndex INTEGER NOT NULL,
                        maximumVolumeIndex INTEGER NOT NULL,
                        outputDeviceType TEXT,
                        estimatedExposureDb REAL,
                        measurementMethod TEXT NOT NULL
                    )
                """.trimIndent())
                db.execSQL("CREATE INDEX IF NOT EXISTS index_volume_observations_occurredAt ON volume_observations(occurredAt)")

                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS music_provider_summaries (
                        packageName TEXT PRIMARY KEY NOT NULL,
                        displayName TEXT NOT NULL,
                        firstObservedAt INTEGER NOT NULL,
                        lastObservedAt INTEGER NOT NULL,
                        totalObservedEpisodes INTEGER NOT NULL DEFAULT 1,
                        totalObservedPlaybackMs INTEGER NOT NULL DEFAULT 0,
                        integrationStatus TEXT NOT NULL,
                        capabilitiesJson TEXT NOT NULL
                    )
                """.trimIndent())
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("DROP TABLE IF EXISTS ai_recommendation_crate")
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS ai_recommendation_crate (
                        id TEXT PRIMARY KEY NOT NULL,
                        title TEXT NOT NULL,
                        artist TEXT NOT NULL,
                        album TEXT,
                        category TEXT NOT NULL,
                        reason TEXT NOT NULL,
                        confidence REAL NOT NULL,
                        timeSlotKey TEXT NOT NULL,
                        timeSlotLabel TEXT NOT NULL,
                        recommendedAtMs INTEGER NOT NULL,
                        suggestedProviderId TEXT NOT NULL,
                        isSaved INTEGER NOT NULL,
                        wasPlayed INTEGER NOT NULL,
                        telemetryBasisSummary TEXT NOT NULL
                    )
                """.trimIndent())
                db.execSQL("CREATE INDEX IF NOT EXISTS index_ai_recommendation_crate_timeSlotKey ON ai_recommendation_crate(timeSlotKey)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_ai_recommendation_crate_recommendedAtMs ON ai_recommendation_crate(recommendedAtMs)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_ai_recommendation_crate_isSaved ON ai_recommendation_crate(isSaved)")
            }
        }

        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                MIGRATION_5_6.migrate(db)
            }
        }

        val MIGRATION_5_7 = object : Migration(5, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                MIGRATION_5_6.migrate(db)
            }
        }

        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("DROP TABLE IF EXISTS ai_recommendation_crate")
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS ai_recommendation_crate (
                        id TEXT PRIMARY KEY NOT NULL,
                        title TEXT NOT NULL,
                        artist TEXT NOT NULL,
                        album TEXT,
                        category TEXT NOT NULL,
                        subTier TEXT NOT NULL DEFAULT 'CORE_DOPAMINE',
                        reason TEXT NOT NULL,
                        confidence REAL NOT NULL,
                        timeSlotKey TEXT NOT NULL,
                        timeSlotLabel TEXT NOT NULL,
                        recommendedAtMs INTEGER NOT NULL,
                        suggestedProviderId TEXT NOT NULL,
                        isSaved INTEGER NOT NULL,
                        wasPlayed INTEGER NOT NULL,
                        isDismissed INTEGER NOT NULL DEFAULT 0,
                        playCount INTEGER NOT NULL DEFAULT 0,
                        completedListenCount INTEGER NOT NULL DEFAULT 0,
                        lastInteractedAtMs INTEGER,
                        telemetryBasisSummary TEXT NOT NULL
                    )
                """.trimIndent())
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_ai_rec_crate_title_artist ON ai_recommendation_crate(title, artist)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_ai_recommendation_crate_timeSlotKey ON ai_recommendation_crate(timeSlotKey)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_ai_recommendation_crate_recommendedAtMs ON ai_recommendation_crate(recommendedAtMs)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_ai_recommendation_crate_isSaved ON ai_recommendation_crate(isSaved)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_ai_recommendation_crate_isDismissed ON ai_recommendation_crate(isDismissed)")
            }
        }

        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS spotify_listening_history (
                        history_id TEXT PRIMARY KEY NOT NULL,
                        track_id TEXT NOT NULL,
                        spotify_uri TEXT NOT NULL,
                        track_title TEXT NOT NULL,
                        artist_name TEXT NOT NULL,
                        artist_ids_csv TEXT NOT NULL DEFAULT '',
                        album_name TEXT NOT NULL DEFAULT '',
                        album_art_url TEXT,
                        duration_ms INTEGER NOT NULL DEFAULT 0,
                        popularity INTEGER NOT NULL DEFAULT 0,
                        played_at_iso TEXT NOT NULL,
                        played_at_epoch_ms INTEGER NOT NULL,
                        ingestion_source TEXT NOT NULL DEFAULT 'RECENTLY_PLAYED',
                        context_uri TEXT,
                        synced_at_epoch_ms INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_spotify_listening_history_played_at_epoch_ms ON spotify_listening_history(played_at_epoch_ms DESC)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_spotify_listening_history_track_id ON spotify_listening_history(track_id)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_spotify_listening_history_track_title_artist_name ON spotify_listening_history(track_title, artist_name)")
            }
        }

        val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS track_history_telemetry (
                        telemetry_id TEXT PRIMARY KEY NOT NULL,
                        track_id TEXT NOT NULL,
                        spotify_uri TEXT NOT NULL,
                        track_title TEXT NOT NULL,
                        artist_name TEXT NOT NULL,
                        album_name TEXT NOT NULL DEFAULT '',
                        album_art_url TEXT,
                        duration_ms INTEGER NOT NULL DEFAULT 0,
                        played_at_iso TEXT NOT NULL,
                        played_at_epoch_ms INTEGER NOT NULL,
                        context_uri TEXT,
                        ingested_at_epoch_ms INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_track_history_telemetry_played_at_epoch_ms ON track_history_telemetry(played_at_epoch_ms DESC)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_track_history_telemetry_track_id ON track_history_telemetry(track_id)")
            }
        }

        val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS spotify_liked_tracks (
                        track_id TEXT PRIMARY KEY NOT NULL,
                        spotify_uri TEXT NOT NULL,
                        track_title TEXT NOT NULL,
                        artist_name TEXT NOT NULL,
                        album_name TEXT NOT NULL DEFAULT '',
                        album_art_url TEXT,
                        duration_ms INTEGER NOT NULL DEFAULT 0,
                        added_at_iso TEXT NOT NULL DEFAULT '',
                        added_at_epoch_ms INTEGER NOT NULL DEFAULT 0,
                        synced_at_epoch_ms INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_spotify_liked_tracks_added_at_epoch_ms ON spotify_liked_tracks(added_at_epoch_ms DESC)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS spotify_playlists (
                        playlist_id TEXT PRIMARY KEY NOT NULL,
                        uri TEXT NOT NULL,
                        name TEXT NOT NULL,
                        description TEXT NOT NULL DEFAULT '',
                        owner_name TEXT NOT NULL DEFAULT '',
                        image_url TEXT,
                        track_count INTEGER NOT NULL DEFAULT 0,
                        tracks_json TEXT NOT NULL DEFAULT '[]',
                        synced_at_epoch_ms INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_spotify_playlists_synced_at_epoch_ms ON spotify_playlists(synced_at_epoch_ms DESC)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS spotify_podcasts (
                        item_id TEXT PRIMARY KEY NOT NULL,
                        show_id TEXT NOT NULL,
                        show_name TEXT NOT NULL,
                        publisher TEXT NOT NULL DEFAULT '',
                        episode_title TEXT NOT NULL,
                        description TEXT NOT NULL DEFAULT '',
                        uri TEXT NOT NULL,
                        image_url TEXT,
                        duration_ms INTEGER NOT NULL DEFAULT 0,
                        resume_position_ms INTEGER NOT NULL DEFAULT 0,
                        fully_played INTEGER NOT NULL DEFAULT 0,
                        release_date TEXT NOT NULL DEFAULT '',
                        total_episodes INTEGER NOT NULL DEFAULT 0,
                        is_show_summary INTEGER NOT NULL DEFAULT 0,
                        added_at_epoch_ms INTEGER NOT NULL DEFAULT 0
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_spotify_podcasts_added_at_epoch_ms ON spotify_podcasts(added_at_epoch_ms DESC)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_spotify_podcasts_show_id ON spotify_podcasts(show_id)")
            }
        }

        val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE ai_recommendation_crate ADD COLUMN genreTag TEXT NOT NULL DEFAULT 'Discovery'")
                db.execSQL("ALTER TABLE ai_recommendation_crate ADD COLUMN dropDateKey TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE ai_recommendation_crate ADD COLUMN matchScorePercent INTEGER NOT NULL DEFAULT 92")
                db.execSQL("ALTER TABLE ai_recommendation_crate ADD COLUMN avgVolumeUsedRatio REAL NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE ai_recommendation_crate ADD COLUMN listenedDurationMs INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE ai_recommendation_crate ADD COLUMN trackDurationMs INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE ai_recommendation_crate ADD COLUMN isWildcard INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE ai_recommendation_crate ADD COLUMN spotifyUri TEXT")
                db.execSQL("ALTER TABLE ai_recommendation_crate ADD COLUMN previewUrl TEXT")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_ai_recommendation_crate_dropDateKey ON ai_recommendation_crate(dropDateKey)")
            }
        }

        val MIGRATION_12_13 = object : Migration(12, 13) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS spotify_track_visual_cache (
                        track_key TEXT PRIMARY KEY NOT NULL,
                        spotify_track_id TEXT,
                        spotify_uri TEXT,
                        title TEXT NOT NULL,
                        artist TEXT NOT NULL,
                        artist_id TEXT,
                        album_name TEXT,
                        album_art_url TEXT,
                        artist_image_url TEXT,
                        genres_csv TEXT NOT NULL,
                        popularity INTEGER NOT NULL,
                        updated_at_ms INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_spotify_track_visual_cache_spotify_uri ON spotify_track_visual_cache(spotify_uri)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_spotify_track_visual_cache_updated_at_ms ON spotify_track_visual_cache(updated_at_ms)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS spotify_artist_profile_cache (
                        artist_key TEXT PRIMARY KEY NOT NULL,
                        artist_id TEXT,
                        artist_name TEXT NOT NULL,
                        image_url TEXT,
                        genres_csv TEXT NOT NULL,
                        popularity INTEGER NOT NULL,
                        followers_total INTEGER NOT NULL,
                        updated_at_ms INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS index_spotify_artist_profile_cache_artist_id ON spotify_artist_profile_cache(artist_id)")
                db.execSQL("CREATE INDEX IF NOT EXISTS index_spotify_artist_profile_cache_updated_at_ms ON spotify_artist_profile_cache(updated_at_ms)")
            }
        }

        val MIGRATION_13_14 = object : Migration(13, 14) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE ai_recommendation_crate ADD COLUMN trackId TEXT NOT NULL DEFAULT ''")
            }
        }

        val MIGRATION_14_15 = object : Migration(14, 15) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("DROP TABLE IF EXISTS musical_moments")
            }
        }

        val MIGRATION_15_16 = object : Migration(15, 16) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `tunemind_playlists` (`playlist_id` TEXT NOT NULL, `name` TEXT NOT NULL, `description` TEXT NOT NULL, `mood_or_audience` TEXT NOT NULL, `created_at_ms` INTEGER NOT NULL, `updated_at_ms` INTEGER NOT NULL, PRIMARY KEY(`playlist_id`))")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_tunemind_playlists_updated_at_ms` ON `tunemind_playlists` (`updated_at_ms` DESC)")

                db.execSQL("CREATE TABLE IF NOT EXISTS `tunemind_playlist_tracks` (`entry_id` TEXT NOT NULL, `playlist_id` TEXT NOT NULL, `title` TEXT NOT NULL, `artist` TEXT NOT NULL, `spotify_uri` TEXT NOT NULL, `track_id` TEXT NOT NULL, `source_player` TEXT NOT NULL, `position_index` INTEGER NOT NULL, `added_at_ms` INTEGER NOT NULL, PRIMARY KEY(`entry_id`))")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_tunemind_playlist_tracks_playlist_id` ON `tunemind_playlist_tracks` (`playlist_id`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_tunemind_playlist_tracks_added_at_ms` ON `tunemind_playlist_tracks` (`added_at_ms`)")
            }
        }

        val MIGRATION_16_17 = object : Migration(16, 17) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("CREATE TABLE IF NOT EXISTS `_new_tunemind_playlists` (`playlist_id` TEXT NOT NULL, `name` TEXT NOT NULL, `description` TEXT NOT NULL, `mood_or_audience` TEXT NOT NULL, `created_at_ms` INTEGER NOT NULL, `updated_at_ms` INTEGER NOT NULL, PRIMARY KEY(`playlist_id`))")
                runCatching {
                    db.execSQL("INSERT OR IGNORE INTO `_new_tunemind_playlists` (`playlist_id`, `name`, `description`, `mood_or_audience`, `created_at_ms`, `updated_at_ms`) SELECT `playlist_id`, `name`, `description`, `mood_or_audience`, `created_at_ms`, `updated_at_ms` FROM `tunemind_playlists`")
                }
                db.execSQL("DROP TABLE IF EXISTS `tunemind_playlists`")
                db.execSQL("ALTER TABLE `_new_tunemind_playlists` RENAME TO `tunemind_playlists`")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_tunemind_playlists_updated_at_ms` ON `tunemind_playlists` (`updated_at_ms` DESC)")

                db.execSQL("CREATE TABLE IF NOT EXISTS `_new_tunemind_playlist_tracks` (`entry_id` TEXT NOT NULL, `playlist_id` TEXT NOT NULL, `title` TEXT NOT NULL, `artist` TEXT NOT NULL, `spotify_uri` TEXT NOT NULL, `track_id` TEXT NOT NULL, `source_player` TEXT NOT NULL, `position_index` INTEGER NOT NULL, `added_at_ms` INTEGER NOT NULL, PRIMARY KEY(`entry_id`))")
                runCatching {
                    db.execSQL("INSERT OR IGNORE INTO `_new_tunemind_playlist_tracks` (`entry_id`, `playlist_id`, `title`, `artist`, `spotify_uri`, `track_id`, `source_player`, `position_index`, `added_at_ms`) SELECT `entry_id`, `playlist_id`, `title`, `artist`, `spotify_uri`, `track_id`, `source_player`, `position_index`, `added_at_ms` FROM `tunemind_playlist_tracks`")
                }
                db.execSQL("DROP TABLE IF EXISTS `tunemind_playlist_tracks`")
                db.execSQL("ALTER TABLE `_new_tunemind_playlist_tracks` RENAME TO `tunemind_playlist_tracks`")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_tunemind_playlist_tracks_playlist_id` ON `tunemind_playlist_tracks` (`playlist_id`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_tunemind_playlist_tracks_added_at_ms` ON `tunemind_playlist_tracks` (`added_at_ms`)")
            }
        }

        val MIGRATION_15_17 = object : Migration(15, 17) {
            override fun migrate(db: SupportSQLiteDatabase) {
                MIGRATION_15_16.migrate(db)
            }
        }

        val MIGRATION_17_18 = object : Migration(17, 18) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // 1. Drop legacy Spotify OAuth / SDK / library tables for a clean data baseline
                db.execSQL("DROP TABLE IF EXISTS `spotify_listening_history`")
                db.execSQL("DROP TABLE IF EXISTS `track_history_telemetry`")
                db.execSQL("DROP TABLE IF EXISTS `spotify_liked_tracks`")
                db.execSQL("DROP TABLE IF EXISTS `spotify_playlists`")
                db.execSQL("DROP TABLE IF EXISTS `spotify_podcasts`")
                db.execSQL("DROP TABLE IF EXISTS `spotify_track_visual_cache`")
                db.execSQL("DROP TABLE IF EXISTS `spotify_artist_profile_cache`")

                // 2. Purge synthetic Spotify Web API ingestion rows from event_queue while preserving real OS observations
                runCatching {
                    db.execSQL("DELETE FROM `event_queue` WHERE `payload_json` LIKE '%spotify_web_api_ingestion%'")
                }

                // 3. Migrate tunemind_playlist_tracks column `spotify_uri` -> `external_uri` without losing user playlists
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `_new_tunemind_playlist_tracks` (
                        `entry_id` TEXT NOT NULL,
                        `playlist_id` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `artist` TEXT NOT NULL,
                        `external_uri` TEXT NOT NULL,
                        `track_id` TEXT NOT NULL,
                        `source_player` TEXT NOT NULL,
                        `position_index` INTEGER NOT NULL,
                        `added_at_ms` INTEGER NOT NULL,
                        PRIMARY KEY(`entry_id`)
                    )
                    """.trimIndent()
                )
                runCatching {
                    db.execSQL(
                        """
                        INSERT OR IGNORE INTO `_new_tunemind_playlist_tracks`
                            (`entry_id`, `playlist_id`, `title`, `artist`, `external_uri`, `track_id`, `source_player`, `position_index`, `added_at_ms`)
                        SELECT `entry_id`, `playlist_id`, `title`, `artist`, `spotify_uri`, `track_id`,
                            CASE WHEN `source_player` = 'com.spotify.music' THEN 'unknown_player' ELSE `source_player` END,
                            `position_index`, `added_at_ms`
                        FROM `tunemind_playlist_tracks`
                        """.trimIndent()
                    )
                }
                db.execSQL("DROP TABLE IF EXISTS `tunemind_playlist_tracks`")
                db.execSQL("ALTER TABLE `_new_tunemind_playlist_tracks` RENAME TO `tunemind_playlist_tracks`")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_tunemind_playlist_tracks_playlist_id` ON `tunemind_playlist_tracks` (`playlist_id`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_tunemind_playlist_tracks_added_at_ms` ON `tunemind_playlist_tracks` (`added_at_ms`)")

                // 4. Create permanent Cross-App Library & Play Log tables
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `cross_app_track_library` (
                        `canonical_track_key` TEXT NOT NULL,
                        `track_id` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `artist` TEXT NOT NULL,
                        `album` TEXT NOT NULL,
                        `genre` TEXT NOT NULL,
                        `duration_ms` INTEGER NOT NULL,
                        `primary_source_package` TEXT NOT NULL,
                        `source_packages_csv` TEXT NOT NULL,
                        `play_count` INTEGER NOT NULL,
                        `total_listened_ms` INTEGER NOT NULL,
                        `first_played_at_ms` INTEGER NOT NULL,
                        `last_played_at_ms` INTEGER NOT NULL,
                        `is_liked` INTEGER NOT NULL,
                        `is_in_vault` INTEGER NOT NULL,
                        `album_art_url` TEXT,
                        `preview_url` TEXT,
                        `audius_stream_url` TEXT,
                        `ytm_video_id` TEXT,
                        `deezer_url` TEXT,
                        `updated_at_ms` INTEGER NOT NULL,
                        PRIMARY KEY(`canonical_track_key`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_cross_app_track_library_last_played_at_ms` ON `cross_app_track_library` (`last_played_at_ms` DESC)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_cross_app_track_library_play_count` ON `cross_app_track_library` (`play_count` DESC)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_cross_app_track_library_primary_source_package` ON `cross_app_track_library` (`primary_source_package`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `cross_app_play_log` (
                        `play_log_id` TEXT NOT NULL,
                        `canonical_track_key` TEXT NOT NULL,
                        `track_id` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `artist` TEXT NOT NULL,
                        `album` TEXT NOT NULL,
                        `source_package` TEXT NOT NULL,
                        `source_app_name` TEXT NOT NULL,
                        `played_at_ms` INTEGER NOT NULL,
                        `listened_ms` INTEGER NOT NULL,
                        `track_duration_ms` INTEGER NOT NULL,
                        `completion_ratio` REAL NOT NULL,
                        `was_skipped` INTEGER NOT NULL,
                        `synced_to_cloud` INTEGER NOT NULL,
                        PRIMARY KEY(`play_log_id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_cross_app_play_log_played_at_ms` ON `cross_app_play_log` (`played_at_ms` DESC)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_cross_app_play_log_source_package` ON `cross_app_play_log` (`source_package`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_cross_app_play_log_canonical_track_key` ON `cross_app_play_log` (`canonical_track_key`)")

                // 5. Create Universal Open-Catalog Visual & Artist caches
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `universal_track_visual_cache` (
                        `track_key` TEXT NOT NULL,
                        `track_id` TEXT,
                        `title` TEXT NOT NULL,
                        `artist` TEXT NOT NULL,
                        `artist_id` TEXT,
                        `album_name` TEXT,
                        `album_art_url` TEXT,
                        `artist_image_url` TEXT,
                        `genres_csv` TEXT NOT NULL,
                        `popularity` INTEGER NOT NULL,
                        `preview_url` TEXT,
                        `audius_stream_url` TEXT,
                        `ytm_video_id` TEXT,
                        `deezer_url` TEXT,
                        `updated_at_ms` INTEGER NOT NULL,
                        PRIMARY KEY(`track_key`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_universal_track_visual_cache_track_id` ON `universal_track_visual_cache` (`track_id`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_universal_track_visual_cache_updated_at_ms` ON `universal_track_visual_cache` (`updated_at_ms`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `universal_artist_profile_cache` (
                        `artist_key` TEXT NOT NULL,
                        `artist_id` TEXT,
                        `artist_name` TEXT NOT NULL,
                        `image_url` TEXT,
                        `genres_csv` TEXT NOT NULL,
                        `popularity` INTEGER NOT NULL,
                        `followers_total` INTEGER NOT NULL,
                        `updated_at_ms` INTEGER NOT NULL,
                        PRIMARY KEY(`artist_key`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_universal_artist_profile_cache_artist_id` ON `universal_artist_profile_cache` (`artist_id`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_universal_artist_profile_cache_updated_at_ms` ON `universal_artist_profile_cache` (`updated_at_ms`)")
            }
        }

        val MIGRATION_18_19 = object : Migration(18, 19) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `vault_song_states` (
                        `user_id` TEXT NOT NULL,
                        `recording_id` TEXT NOT NULL,
                        `canonical_track_key` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `artist` TEXT NOT NULL,
                        `spotify_uri` TEXT,
                        `album_art_url` TEXT,
                        `source_package` TEXT NOT NULL,
                        `current_state` TEXT NOT NULL,
                        `exposure_load` REAL NOT NULL,
                        `manual_anchor_exposure` REAL NOT NULL,
                        `freshness_score` INTEGER NOT NULL,
                        `recovery_progress` REAL NOT NULL,
                        `status_label` TEXT NOT NULL,
                        `total_listening_ms` INTEGER NOT NULL,
                        `recent_listening_count` INTEGER NOT NULL,
                        `listening_since_transition_count` INTEGER NOT NULL,
                        `last_played_at_ms` INTEGER NOT NULL,
                        `entered_current_state_at_ms` INTEGER NOT NULL,
                        `entry_freshness_score` INTEGER NOT NULL,
                        `recovery_rate` REAL NOT NULL,
                        `model_version` TEXT NOT NULL,
                        `last_calculated_at_ms` INTEGER NOT NULL,
                        `last_evidence_quality` TEXT NOT NULL,
                        `explanation_summary` TEXT NOT NULL,
                        `pinned_manual_fresh` INTEGER NOT NULL,
                        PRIMARY KEY(`user_id`, `recording_id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_vault_song_states_user_id_current_state_freshness_score` ON `vault_song_states` (`user_id`, `current_state`, `freshness_score`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_vault_song_states_user_id_last_calculated_at_ms` ON `vault_song_states` (`user_id`, `last_calculated_at_ms`)"
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `vault_state_transitions` (
                        `transition_id` TEXT NOT NULL,
                        `user_id` TEXT NOT NULL,
                        `recording_id` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `artist` TEXT NOT NULL,
                        `previous_state` TEXT,
                        `new_state` TEXT NOT NULL,
                        `transitioned_at_ms` INTEGER NOT NULL,
                        `triggering_evidence` TEXT NOT NULL,
                        `reason_code` TEXT NOT NULL,
                        `model_version` TEXT NOT NULL,
                        `exposure_at_transition` REAL NOT NULL,
                        `freshness_at_transition` INTEGER NOT NULL,
                        `seen_by_user` INTEGER NOT NULL,
                        `notified_at_ms` INTEGER,
                        PRIMARY KEY(`transition_id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_vault_state_transitions_user_id_transitioned_at_ms` ON `vault_state_transitions` (`user_id`, `transitioned_at_ms`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_vault_state_transitions_user_id_recording_id_transitioned_at_ms` ON `vault_state_transitions` (`user_id`, `recording_id`, `transitioned_at_ms`)"
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `vault_model_configs` (
                        `model_version` TEXT NOT NULL,
                        `default_recovery_rate` REAL NOT NULL,
                        `e_max` REAL NOT NULL,
                        `enter_resting_freshness_threshold` INTEGER NOT NULL,
                        `graduate_fresh_freshness_threshold` INTEGER NOT NULL,
                        `min_transition_interval_ms` INTEGER NOT NULL,
                        `config_json` TEXT NOT NULL,
                        `created_at_ms` INTEGER NOT NULL,
                        PRIMARY KEY(`model_version`)
                    )
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_19_20 = object : Migration(19, 20) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `cross_app_track_library` ADD COLUMN `recording_id` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `cross_app_track_library` ADD COLUMN `recording_version` TEXT NOT NULL DEFAULT 'studio'")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_cross_app_track_library_recording_id` ON `cross_app_track_library` (`recording_id`)")

                db.execSQL("ALTER TABLE `cross_app_play_log` ADD COLUMN `recording_id` TEXT NOT NULL DEFAULT ''")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_cross_app_play_log_recording_id` ON `cross_app_play_log` (`recording_id`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `recording_identities` (
                        `recording_id` TEXT NOT NULL,
                        `canonical_title` TEXT NOT NULL,
                        `primary_artist_name` TEXT NOT NULL,
                        `album_name` TEXT,
                        `duration_ms` INTEGER NOT NULL,
                        `artwork_reference` TEXT,
                        `recording_version` TEXT NOT NULL,
                        `version_qualifier` TEXT NOT NULL,
                        `version_aware_key` TEXT NOT NULL,
                        `isrc` TEXT,
                        `identity_confidence` REAL NOT NULL,
                        `identity_status` TEXT NOT NULL,
                        `schema_version` TEXT NOT NULL,
                        `created_at_ms` INTEGER NOT NULL,
                        `updated_at_ms` INTEGER NOT NULL,
                        PRIMARY KEY(`recording_id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_recording_identities_version_aware_key` ON `recording_identities` (`version_aware_key`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_recording_identities_isrc` ON `recording_identities` (`isrc`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `recording_platform_identities` (
                        `platform_identity_id` TEXT NOT NULL,
                        `recording_id` TEXT NOT NULL,
                        `platform` TEXT NOT NULL,
                        `external_track_id` TEXT,
                        `external_album_id` TEXT,
                        `external_artist_id` TEXT,
                        `source_package` TEXT,
                        `matching_method` TEXT NOT NULL,
                        `matching_confidence` REAL NOT NULL,
                        `verification_status` TEXT NOT NULL,
                        `first_observed_at_ms` INTEGER NOT NULL,
                        `last_observed_at_ms` INTEGER NOT NULL,
                        PRIMARY KEY(`platform_identity_id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_recording_platform_identities_recording_id` ON `recording_platform_identities` (`recording_id`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_recording_platform_identities_platform_external_track_id` ON `recording_platform_identities` (`platform`, `external_track_id`)")
            }
        }

        val MIGRATION_20_21 = object : Migration(20, 21) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE event_queue ADD COLUMN sync_rejected INTEGER NOT NULL DEFAULT 0")
            }
        }

        val MIGRATION_21_22 = object : Migration(21, 22) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE cross_app_play_log ADD COLUMN import_batch_id TEXT")
                db.execSQL("ALTER TABLE cross_app_play_log ADD COLUMN measured_playback_ms INTEGER")
                db.execSQL("CREATE INDEX index_cross_app_play_log_played_at_ms_play_log_id ON cross_app_play_log (played_at_ms DESC, play_log_id DESC)")
                db.execSQL("CREATE INDEX index_cross_app_play_log_import_batch_id ON cross_app_play_log (import_batch_id)")
                db.execSQL("""
                    CREATE TABLE listening_corrections (
                        play_log_id TEXT NOT NULL PRIMARY KEY,
                        title TEXT, artist TEXT, album TEXT, hidden INTEGER NOT NULL
                    )
                """.trimIndent())
                db.execSQL("CREATE VIEW `listening_history` AS ${LISTENING_HISTORY_BASE_QUERY.trim()}")
            }
        }

        val MIGRATION_22_23 = object : Migration(22, 23) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `wrap_snapshots` (
                        `snapshot_id` TEXT NOT NULL,
                        `user_id` TEXT NOT NULL,
                        `period_type` TEXT NOT NULL,
                        `period_key` TEXT NOT NULL,
                        `template_version` INTEGER NOT NULL,
                        `period_label` TEXT NOT NULL,
                        `period_start_ms` INTEGER NOT NULL,
                        `period_end_ms` INTEGER NOT NULL,
                        `timezone_id` TEXT NOT NULL,
                        `payload_json` TEXT NOT NULL,
                        `dna_json` TEXT,
                        `card_count` INTEGER NOT NULL,
                        `generated_at_ms` INTEGER NOT NULL,
                        `last_viewed_card_index` INTEGER NOT NULL DEFAULT 0,
                        `completed_at_ms` INTEGER,
                        `public_slug` TEXT,
                        `public_revoke_token` TEXT,
                        PRIMARY KEY(`snapshot_id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_wrap_snapshots_user_id_period_type_period_key` ON `wrap_snapshots` (`user_id`, `period_type`, `period_key`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_wrap_snapshots_user_id_generated_at_ms` ON `wrap_snapshots` (`user_id`, `generated_at_ms`)")
            }
        }

        val MIGRATION_23_24 = object : Migration(23, 24) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `daily_insights_history` (
                        `insight_id` TEXT NOT NULL,
                        `user_id` TEXT NOT NULL,
                        `day_key` TEXT NOT NULL,
                        `template_id` TEXT NOT NULL,
                        `headline` TEXT NOT NULL,
                        `body` TEXT NOT NULL,
                        `shown_at_ms` INTEGER NOT NULL,
                        PRIMARY KEY(`insight_id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_daily_insights_history_user_id_day_key_template_id` ON `daily_insights_history` (`user_id`, `day_key`, `template_id`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_daily_insights_history_user_id_shown_at_ms` ON `daily_insights_history` (`user_id`, `shown_at_ms`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `user_followed_artists` (
                        `user_id` TEXT NOT NULL,
                        `artist_key` TEXT NOT NULL,
                        `artist_name` TEXT NOT NULL,
                        `followed_at_ms` INTEGER NOT NULL,
                        PRIMARY KEY(`user_id`, `artist_key`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_user_followed_artists_user_id_followed_at_ms` ON `user_followed_artists` (`user_id`, `followed_at_ms`)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `discovery_feedback` (
                        `feedback_id` TEXT NOT NULL,
                        `user_id` TEXT NOT NULL,
                        `recording_id` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `artist` TEXT NOT NULL,
                        `feedback_type` TEXT NOT NULL,
                        `discovery_mode` TEXT NOT NULL,
                        `model_version` TEXT NOT NULL,
                        `context_label` TEXT NOT NULL DEFAULT 'for_you',
                        `created_at_ms` INTEGER NOT NULL,
                        PRIMARY KEY(`feedback_id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_discovery_feedback_user_id_recording_id` ON `discovery_feedback` (`user_id`, `recording_id`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_discovery_feedback_user_id_created_at_ms` ON `discovery_feedback` (`user_id`, `created_at_ms`)")
            }
        }

        val MIGRATION_24_25 = object : Migration(24, 25) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `observation_gaps` (
                        `gap_id` TEXT NOT NULL,
                        `start_ms` INTEGER NOT NULL,
                        `end_ms` INTEGER,
                        `category` TEXT NOT NULL,
                        `evidence_source` TEXT NOT NULL,
                        `confidence` TEXT NOT NULL DEFAULT 'CONFIRMED',
                        `recovered` INTEGER NOT NULL DEFAULT 0,
                        `note` TEXT NOT NULL DEFAULT '',
                        PRIMARY KEY(`gap_id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_observation_gaps_start_ms` ON `observation_gaps` (`start_ms` DESC)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `missing_play_reports` (
                        `report_id` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `artist` TEXT NOT NULL,
                        `platform` TEXT NOT NULL,
                        `approx_played_at_ms` INTEGER NOT NULL,
                        `description` TEXT NOT NULL DEFAULT '',
                        `converted_to_manual` INTEGER NOT NULL DEFAULT 0,
                        `created_at_ms` INTEGER NOT NULL,
                        PRIMARY KEY(`report_id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_missing_play_reports_created_at_ms` ON `missing_play_reports` (`created_at_ms` DESC)")

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `universal_link_cache` (
                        `recording_id` TEXT NOT NULL,
                        `slug` TEXT NOT NULL,
                        `public_url` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `artist` TEXT NOT NULL,
                        `album` TEXT NOT NULL DEFAULT '',
                        `provider_links_json` TEXT NOT NULL DEFAULT '[]',
                        `updated_at_ms` INTEGER NOT NULL,
                        PRIMARY KEY(`recording_id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_universal_link_cache_slug` ON `universal_link_cache` (`slug`)")
            }
        }

        val MIGRATION_25_26 = object : Migration(25, 26) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("DROP VIEW IF EXISTS `listening_history`")
                db.execSQL("CREATE VIEW `listening_history` AS ${LISTENING_HISTORY_QUERY.trim()}")
            }
        }
    }
}
