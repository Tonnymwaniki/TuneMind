package com.tunemind.app.data.local

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.tunemind.app.domain.event.ObservationEventType
import com.tunemind.app.domain.model.PlaybackObservation
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EventBufferRepositoryTest {
    private lateinit var database: TuneMindDatabase
    private lateinit var repository: EventBufferRepository

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext<Context>(),
            TuneMindDatabase::class.java,
        ).allowMainThreadQueries().build()
        repository = EventBufferRepository(database.eventQueueDao())
    }

    @After
    fun tearDown() = database.close()

    @Test
    fun playbackCheckpointsAreMonotonicAndNeverCreateAnotherPlay() = runBlocking {
        val dao = database.crossAppLibraryDao()
        dao.upsertLibraryTrack(CrossAppTrackEntity(
            canonicalTrackKey = "key", trackId = "track", title = "Track", artist = "Artist",
            playCount = 2, totalListenedMs = 75_000L
        ))
        dao.insertPlayLog(CrossAppPlayLogEntity(
            playLogId = "session", canonicalTrackKey = "key", trackId = "track",
            title = "Track", artist = "Artist", sourcePackage = "com.spotify.music",
            sourceAppName = "Spotify", playedAtMs = 1_000, listenedMs = 15_000,
            trackDurationMs = 60_000, syncedToCloud = true
        ))
        listOf(30_000L, 30_000L, 20_000L, 75_000L).forEach {
            dao.checkpoint("session", it, 10_000L, 81_000L)
        }
        val play = dao.originalPlay("session")!!
        assertEquals(60_000L, play.listenedMs)
        assertEquals(1f, play.completionRatio, 0f)
        assertEquals(false, play.syncedToCloud)
        assertEquals(1, dao.spotifyCaptures(0, 100_000).size)
        val track = dao.getTrackByKey("key")!!
        assertEquals(2, track.playCount)
        assertEquals(120_000L, track.totalListenedMs)
    }

    @Test
    fun persistsVersionedObservationAndIgnoresDuplicateEventId() = runBlocking {
        val observation = observation("same-event", eventTimeMs = 300L)
        repository.record(observation)
        repository.record(observation.copy(trackTitle = "changed payload with same ID"))

        assertEquals(1, repository.observeCount().first())
        val saved = repository.observeRecent().first().single()
        assertEquals("Track", saved.trackTitle)
        assertEquals(1, saved.schemaVersion)
        assertNotNull(saved.savedAtMs)
        assertEquals(observation.playbackStateCode, saved.playbackStateCode)
        assertNull(saved.positionMs)
        repository.record(observation.copy(eventId = "no-state", playbackStateCode = null))
        assertNull(repository.observeRecent().first().first().playbackStateCode)
    }

    @Test
    fun databaseSequenceOrdersByAcceptedInsertNotWallClockAndIncreases() = runBlocking {
        repository.record(observation("later-event-time", eventTimeMs = 900L))
        repository.record(observation("earlier-event-time", eventTimeMs = 100L))

        val newestFirst = database.eventQueueDao().observeRecent(10).first()
        assertEquals("earlier-event-time", newestFirst[0].eventId)
        assertEquals("later-event-time", newestFirst[1].eventId)
        assertEquals(true, newestFirst[0].sequenceNumber > newestFirst[1].sequenceNumber)
        assertEquals(listOf(100L, 900L), repository.observeRecent().first().map { it.eventTimeMs })
    }

    @Test
    fun offlineBacklogSurvivesReopenAndOnlyCompletedRowsArePruned() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "test-observations-${java.util.UUID.randomUUID()}.db"
        fun open() = Room.databaseBuilder(context, TuneMindDatabase::class.java, name).build()
        val count = EventBufferRepository.MAX_OBSERVATIONS + 2
        try {
            val writer = open()
            try {
                val dao = writer.eventQueueDao()
                dao.insertAll((0 until count).map {
                    EventQueueEntity(eventId = "event-$it", payloadJson = "{}", eventTimeMs = it.toLong(), savedAtMs = 1)
                })
                dao.pruneToLimit(EventBufferRepository.MAX_OBSERVATIONS)
            } finally { writer.close() }
            val reader = open()
            try {
                val dao = reader.eventQueueDao()
                assertEquals(count, dao.unsyncedCount())
                dao.markSynced(listOf("event-0"))
                dao.markRejected(listOf("event-1"))
                dao.pruneToLimit(EventBufferRepository.MAX_OBSERVATIONS)
                assertEquals(count - 2, dao.observeCount().first())
                assertEquals("event-2", dao.getUnsynced(1).single().eventId)
            } finally { reader.close() }
        } finally {
            context.deleteDatabase(name)
        }
    }

    @Test
    fun clearRemovesAllLocalObservations() = runBlocking {
        repository.record(observation("clear-me", 100L))
        repository.clear()
        assertEquals(0, repository.observeCount().first())
    }

    private fun observation(eventId: String, eventTimeMs: Long) = PlaybackObservation(
        eventId = eventId,
        observerSessionId = "local-session",
        eventType = ObservationEventType.METADATA_CHANGED,
        eventTimeMs = eventTimeMs,
        sourcePackage = "com.example.player",
        trackTitle = "Track",
        trackArtist = "Artist",
        playbackStateCode = android.media.session.PlaybackState.STATE_PAUSED,
        positionMs = null,
        playbackSpeed = null,
        positionUpdateElapsedRealtimeMs = null,
    )
}
