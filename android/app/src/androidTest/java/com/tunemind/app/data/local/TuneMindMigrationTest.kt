package com.tunemind.app.data.local

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class TuneMindMigrationTest {
    @Test
    fun hidesLegacyAdsInHistoryAfterUpgradeWhileKeepingSongsAndRawRows() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "migration-ad-filter-v25-26.db"
        context.deleteDatabase(name)
        val fixture = Room.databaseBuilder(context, TuneMindDatabase::class.java, name).build()
        try {
            fun play(id: String, title: String, artist: String) = CrossAppPlayLogEntity(
                playLogId = id, trackId = id, canonicalTrackKey = "$title|$artist", title = title,
                artist = artist, sourcePackage = "test.player", sourceAppName = "Test Player", playedAtMs = 5000L
            )
            fixture.crossAppLibraryDao().insertPlayLog(play("ad", "Advertisement", "Unknown Artist"))
            fixture.crossAppLibraryDao().insertPlayLog(play("song", "Advertisement", "Real Artist"))
            fixture.crossAppLibraryDao().insertPlayLog(play("spotify:ad:123", "Sponsor", "Brand"))
            fixture.openHelper.writableDatabase.apply {
                execSQL("DROP VIEW listening_history")
                execSQL("CREATE VIEW `listening_history` AS ${LISTENING_HISTORY_BASE_QUERY.trim()}")
                version = 25
            }
        } finally {
            fixture.close()
        }
        val migrated = Room.databaseBuilder(context, TuneMindDatabase::class.java, name)
            .addMigrations(TuneMindDatabase.MIGRATION_25_26).build()
        try {
            assertEquals(1L, migrated.listeningHistoryDao().countedPlays())
            assertEquals(listOf("song"), migrated.crossAppLibraryDao().getPlayLogsOnce().map { it.playLogId })
            migrated.openHelper.readableDatabase.query("SELECT COUNT(*) FROM cross_app_play_log").use {
                it.moveToFirst()
                assertEquals(3, it.getInt(0))
            }
        } finally {
            migrated.close()
            context.deleteDatabase(name)
        }
    }

    @Test
    fun migratesV20ToV22WithoutDroppingQueueOrListeningHistory() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "migration-v20-22-test.db"
        context.deleteDatabase(name)

        val fixture = Room.databaseBuilder(context, TuneMindDatabase::class.java, name).build()
        fixture.openHelper.writableDatabase.apply {
            // Recreate the two changed tables in their v20 shape.
            val legacyHistoryTables = query("""
                SELECT sql FROM sqlite_master WHERE tbl_name = 'cross_app_play_log'
                    AND name NOT IN ('index_cross_app_play_log_played_at_ms_play_log_id',
                                     'index_cross_app_play_log_import_batch_id')
                    AND sql IS NOT NULL
                ORDER BY type DESC
            """.trimIndent()).use { cursor ->
                buildList {
                    while (cursor.moveToNext()) add(cursor.getString(0)
                        .replace(", `import_batch_id` TEXT, `measured_playback_ms` INTEGER", ""))
                }
            }
            execSQL("DROP VIEW listening_history")
            execSQL("DROP TABLE listening_corrections")
            execSQL("DROP TABLE cross_app_play_log")
            legacyHistoryTables.forEach { execSQL(it) }
            execSQL("""
                INSERT INTO cross_app_play_log VALUES (
                    'play-1', 'song|artist', 'track-1', 'recording-1', 'Song', 'Artist', 'Album',
                    'test.player', 'Player', 5000, 15000, 120000, 0.125, 0, 1
                )
            """.trimIndent())
            execSQL("DROP TABLE event_queue")
            execSQL("""CREATE TABLE event_queue (
                sequence_number INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                event_id TEXT NOT NULL,
                payload_json TEXT NOT NULL,
                synced INTEGER NOT NULL,
                event_time_ms INTEGER NOT NULL,
                saved_at_ms INTEGER NOT NULL
            )""")
            execSQL("CREATE UNIQUE INDEX index_event_queue_event_id ON event_queue (event_id)")
            execSQL("INSERT INTO event_queue VALUES (1, 'pending', '{}', 0, 10, 11)")
            execSQL("INSERT INTO event_queue VALUES (2, 'synced', '{}', 1, 12, 13)")
            version = 20
        }
        fixture.close()

        val migrated = Room.databaseBuilder(context, TuneMindDatabase::class.java, name)
            .addMigrations(TuneMindDatabase.MIGRATION_20_21, TuneMindDatabase.MIGRATION_21_22,
                TuneMindDatabase.MIGRATION_22_23, TuneMindDatabase.MIGRATION_23_24,
                TuneMindDatabase.MIGRATION_24_25, TuneMindDatabase.MIGRATION_25_26)
            .build()
        try {
            val dao = migrated.eventQueueDao()
            assertEquals(listOf("pending"), dao.getUnsynced().map { it.eventId })
            assertEquals(listOf("synced", "pending"), dao.getRecentEvents().map { it.eventId })
            dao.markRejected(listOf("pending"))
            assertEquals(emptyList<EventQueueEntity>(), dao.getUnsynced())
            val retained = dao.getRecentEvents().single { it.eventId == "pending" }
            assertEquals(true, retained.syncRejected)
            assertEquals(false, retained.synced)
            assertEquals("{}", retained.payloadJson)
            val history = migrated.listeningHistoryDao()
            val sql = migrated.openHelper.writableDatabase
            sql.query("SELECT title, measured_playback_ms, synced_to_cloud FROM listening_history").use {
                assertEquals(true, it.moveToFirst())
                assertEquals("Song", it.getString(0))
                assertEquals(true, it.isNull(1))
                assertEquals(1, it.getInt(2))
            }
            assertEquals(1L, history.countedPlays())
            history.correct(ListeningCorrection("play-1", null, null, null, hidden = true))
            assertEquals(0L, history.countedPlays())
            history.restore("play-1")
            assertEquals(1L, history.countedPlays())
        } finally {
            migrated.close()
            context.deleteDatabase(name)
        }
    }

    @Test
    fun migratesV1RowsAndPreservesPayloadAndOrdering() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "migration-v1-test.db"
        context.deleteDatabase(name)
        val path = context.getDatabasePath(name)
        path.parentFile?.mkdirs()
        val legacyDb = SQLiteDatabase.openOrCreateDatabase(path, null)
        legacyDb.execSQL("""CREATE TABLE event_queue (
            observation_id TEXT NOT NULL PRIMARY KEY,
            payload_json TEXT NOT NULL,
            synced INTEGER NOT NULL,
            created_at INTEGER NOT NULL
        )""")
        legacyDb.execSQL("CREATE TABLE room_master_table (id INTEGER PRIMARY KEY, identity_hash TEXT)")
        legacyDb.execSQL("INSERT INTO room_master_table (id, identity_hash) VALUES(42, '042fe70b79e0fe03582338af89d1a061')")
        legacyDb.execSQL("""INSERT INTO event_queue VALUES (
            'legacy-id',
            '{"observationId":"legacy-id","sessionId":"legacy-session","mediaSource":null,"eventType":"METADATA_CHANGED","observedAt":100,"elapsedRealtimeMs":null,"trackTitle":"Legacy","trackArtist":null,"trackAlbum":null,"positionMs":null,"isPlaying":null,"playbackSpeed":null}',
            0,
            100
        )""")
        legacyDb.version = 1
        legacyDb.close()

        val migrated = Room.databaseBuilder(context, TuneMindDatabase::class.java, name)
            .addMigrations(TuneMindDatabase.MIGRATION_1_2)
            .build()
        try {
            val row = migrated.eventQueueDao().observeRecent(10).first().single()
            assertEquals("legacy-id", row.eventId)
            assertEquals(1L, row.sequenceNumber)
            assertEquals(100L, row.eventTimeMs)
            assertEquals(100L, row.savedAtMs) // Legacy had no save timestamp; old created_at is fallback.
            assertEquals("Legacy", PlaybackObservationCodec.decode(row.payloadJson, row.savedAtMs).trackTitle)
        } finally {
            migrated.close()
            context.deleteDatabase(name)
        }
    }

    @Test
    fun migratesV18ToV19AndCreatesVaultTablesPreservingHistory() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "migration-v18-19-test.db"
        context.deleteDatabase(name)
        val path = context.getDatabasePath(name)
        path.parentFile?.mkdirs()
        val db = SQLiteDatabase.openOrCreateDatabase(path, null)
        db.execSQL(
            """CREATE TABLE cross_app_play_log (
                play_log_id TEXT NOT NULL PRIMARY KEY,
                canonical_track_key TEXT NOT NULL,
                track_id TEXT NOT NULL,
                title TEXT NOT NULL,
                artist TEXT NOT NULL,
                album TEXT NOT NULL,
                source_package TEXT NOT NULL,
                source_app_name TEXT NOT NULL,
                played_at_ms INTEGER NOT NULL,
                listened_ms INTEGER NOT NULL,
                track_duration_ms INTEGER NOT NULL,
                completion_ratio REAL NOT NULL,
                was_skipped INTEGER NOT NULL,
                synced_to_cloud INTEGER NOT NULL
            )"""
        )
        db.execSQL(
            """INSERT INTO cross_app_play_log VALUES (
                'log-1', 'song|artist', 'trk:1', 'Song', 'Artist', '', 'com.spotify.music',
                'Spotify', 1760000000000, 180000, 200000, 0.9, 0, 1
            )"""
        )
        db.version = 18
        db.close()

        val migrated = Room.databaseBuilder(context, TuneMindDatabase::class.java, name)
            .addMigrations(TuneMindDatabase.MIGRATION_18_19)
            .build()
        try {
            val sqlDb = migrated.openHelper.writableDatabase
            val cursor = sqlDb.query("SELECT count(*) FROM cross_app_play_log")
            cursor.use {
                assertEquals(true, it.moveToFirst())
                assertEquals(1, it.getInt(0))
            }
            val vaultCount = migrated.dopamineVaultDao().getStatesForUserSnapshot("u1").size
            assertEquals(0, vaultCount)
        } finally {
            migrated.close()
            context.deleteDatabase(name)
        }
    }
}
