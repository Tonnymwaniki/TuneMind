package com.tunemind.app.service

import android.service.notification.NotificationListenerService
import android.util.Log
import com.tunemind.app.data.local.EventBufferRepository
import com.tunemind.app.data.local.TuneMindDatabase
import com.tunemind.app.domain.event.ObservationEventType
import com.tunemind.app.domain.experiment.ExperimentRepository
import com.tunemind.app.domain.experiment.ExperimentStatus
import com.tunemind.app.domain.model.PlaybackObservation
import com.tunemind.app.media.MediaSessionObserver
import com.tunemind.app.media.ObservationIdentity
import com.tunemind.app.sync.SyncScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

/** System-bound observer; active media access is available only with Notification Access. */
class TuneMindListenerService : NotificationListenerService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile
    private var observer: MediaSessionObserver? = null
    @Volatile
    private var audioDeviceObserver: com.tunemind.app.domain.audio.AudioDeviceObserver? = null
    @Volatile
    private var listenerConnectedFlag = false
    private val stopEmitted = AtomicBoolean(false)

    override fun onListenerConnected() {
        super.onListenerConnected()
        listenerConnectedFlag = true
        stopEmitted.set(false)
        isConnected = true
        instance = this
        Log.i(TAG, "Notification listener connected; scheduling background observer init")

        serviceScope.launch(Dispatchers.IO) {
            if (!listenerConnectedFlag) return@launch
            try {
                val localAudioObserver = com.tunemind.app.domain.audio.AudioDeviceObserver(
                    this@TuneMindListenerService,
                    serviceScope,
                    db.audioDeviceDao()
                ).also { it.start() }

                val localMediaObserver = MediaSessionObserver(this@TuneMindListenerService, serviceScope) { observation ->
                    if (com.tunemind.app.domain.voice.AgentSettingsStore.isPrivateSessionEnabled(this@TuneMindListenerService)) {
                        return@MediaSessionObserver
                    }
                    repository.record(observation)
                    com.tunemind.app.data.local.CrossAppPlayRecorder.getInstance(this@TuneMindListenerService)
                        .onObservation(observation)
                    serviceScope.launch {
                        SyncScheduler.schedule(this@TuneMindListenerService)
                    }
                    // Ensure 7-day study is active and store observation with zero loss
                    serviceScope.launch {
                        try {
                            var exp = experimentRepo.getExperiment()
                            if (exp == null || exp.status == ExperimentStatus.NOT_STARTED.name) {
                                exp = experimentRepo.start(this@TuneMindListenerService)
                                Log.i(TAG, "Auto-started 7-day listening study from today: ${exp.experimentId}")
                            }
                            if (exp.status == ExperimentStatus.ACTIVE.name) {
                                val windowEnd = exp.endDateMs ?: (System.currentTimeMillis() + 7L * 86_400_000L)
                                if (observation.eventTimeMs > 0L && observation.eventTimeMs <= windowEnd) {
                                    experimentRepo.recordObservation(observation, exp.experimentId)
                                }
                            }
                        } catch (t: Throwable) {
                            Log.w(TAG, "Experiment tracking error: ${t.message}")
                        }
                    }
                }

                if (!listenerConnectedFlag) {
                    localAudioObserver.stop()
                    return@launch
                }

                audioDeviceObserver = localAudioObserver
                observer = localMediaObserver
                localMediaObserver.start()

                SyncScheduler.schedule(this@TuneMindListenerService)
                Log.i(TAG, "Background observers started & sync work scheduled")
            } catch (t: Throwable) {
                Log.e(TAG, "Error in background onListenerConnected: ${t.message}", t)
            }
        }
    }

    override fun onListenerDisconnected() {
        listenerConnectedFlag = false
        emitObservationStop()
        audioDeviceObserver?.stop()
        audioDeviceObserver = null
        observer?.stop()
        observer = null
        isConnected = false
        instance = null
        Log.i(TAG, "Notification listener disconnected")
        super.onListenerDisconnected()
    }

    override fun onDestroy() {
        listenerConnectedFlag = false
        emitObservationStop()
        audioDeviceObserver?.stop()
        audioDeviceObserver = null
        observer?.stop()
        observer = null
        isConnected = false
        instance = null
        serviceScope.cancel()
        super.onDestroy()
    }

    /**
     * Best-effort emission of OBSERVATION_STOPPED.
     *
     * Uses [AtomicBoolean] to prevent duplicate emission for the same observer session.
     *
     * The stop event is persisted on [Dispatchers.IO] with [NonCancellable] context so
     * that it is not cancelled by [serviceScope.cancel] in [onDestroy]. The calling
     * thread (the main thread, for both lifecycle callbacks) is never blocked — the
     * persistence runs asynchronously on an IO thread.
     *
     * Limitations:
     * - Android may kill the process without calling onDestroy() or
     *   onListenerDisconnected(). In that case, this event is never emitted.
     * - The IO thread may not execute the Room write before the process ends.
     * - The backend must not depend on this event for correctness.
     */
    private fun emitObservationStop() {
        if (!stopEmitted.compareAndSet(false, true)) return
        val sessionId = observerOrNull()?.observerSessionId ?: run {
            stopEmitted.set(false)
            return
        }
        val stopEvent = PlaybackObservation(
            eventId = ObservationIdentity.newEventId(),
            observerSessionId = sessionId,
            eventType = ObservationEventType.OBSERVATION_STOPPED,
            eventTimeMs = System.currentTimeMillis(),
            sourcePackage = null,
        )
        // Launch on IO with NonCancellable so the write survives serviceScope.cancel().
        serviceScope.launch(Dispatchers.IO + NonCancellable) {
            try {
                repository.record(stopEvent)
                Log.i(TAG, "OBSERVATION_STOPPED persisted for session $sessionId")
            } catch (e: Exception) {
                Log.e(TAG, "Failed to persist OBSERVATION_STOPPED", e)
            }
        }
    }

    @Volatile
    private var cachedDbInstance: TuneMindDatabase? = null
    @Volatile
    private var cachedRepo: EventBufferRepository? = null
    @Volatile
    private var cachedExpRepo: ExperimentRepository? = null

    private val db: TuneMindDatabase
        get() = TuneMindDatabase.getInstance(this)

    private val repository: EventBufferRepository
        get() {
            val active = db
            val existing = cachedRepo
            if (existing != null && cachedDbInstance === active) return existing
            return synchronized(this) {
                val syncedDb = db
                if (cachedRepo != null && cachedDbInstance === syncedDb) {
                    cachedRepo!!
                } else {
                    cachedDbInstance = syncedDb
                    cachedExpRepo = ExperimentRepository(syncedDb)
                    EventBufferRepository(syncedDb.eventQueueDao()).also { cachedRepo = it }
                }
            }
        }

    private val experimentRepo: ExperimentRepository
        get() {
            repository
            return cachedExpRepo ?: ExperimentRepository(db).also { cachedExpRepo = it }
        }

    fun observerOrNull(): MediaSessionObserver? = observer

    fun isPlaying(targetPackage: String? = null): Boolean = observerOrNull()?.isPlaying(targetPackage) ?: false

    fun isPlayingOrBuffering(targetPackage: String? = null): Boolean =
        observerOrNull()?.isPlayingOrBuffering(targetPackage) ?: false

    fun hasActiveSession(targetPackage: String? = null): Boolean =
        observerOrNull()?.hasActiveSession(targetPackage) ?: false

    fun getActiveTitle(targetPackage: String? = null): String? =
        observerOrNull()?.getActiveTitle(targetPackage)

    fun getActivePlaybackSnapshot(targetPackage: String? = null): com.tunemind.app.media.ActivePlaybackSnapshot? =
        observerOrNull()?.getActivePlaybackSnapshot(targetPackage)

    fun togglePlayback(targetPackage: String? = null): Boolean =
        observerOrNull()?.togglePlayback(targetPackage) ?: false

    fun play(targetPackage: String? = null): Boolean =
        observerOrNull()?.play(targetPackage) ?: false

    fun pause(targetPackage: String? = null): Boolean =
        observerOrNull()?.pause(targetPackage) ?: false

    fun skipNext(targetPackage: String? = null): Boolean =
        observerOrNull()?.skipNext(targetPackage) ?: false

    fun skipPrev(targetPackage: String? = null): Boolean =
        observerOrNull()?.skipPrev(targetPackage) ?: false

    fun seekTo(targetPackage: String? = null, positionMs: Long): Boolean =
        observerOrNull()?.seekTo(targetPackage, positionMs) ?: false

    fun playFromSearch(targetPackage: String?, query: String, extras: android.os.Bundle? = null): Boolean {
        return observerOrNull()?.playFromSearch(targetPackage, query, extras) ?: false
    }

    fun playFromMediaId(targetPackage: String?, mediaId: String, extras: android.os.Bundle? = null): Boolean {
        return observerOrNull()?.playFromMediaId(targetPackage, mediaId, extras) ?: false
    }

    fun playFromUri(targetPackage: String?, uri: android.net.Uri, extras: android.os.Bundle? = null): Boolean {
        return observerOrNull()?.playFromUri(targetPackage, uri, extras) ?: false
    }

    companion object {
        private const val TAG = "TuneMindListener"

        @Volatile
        var isConnected: Boolean = false
            private set

        @Volatile
        var instance: TuneMindListenerService? = null
            private set

        @Volatile
        var latestSnapshot: com.tunemind.app.media.ActivePlaybackSnapshot? = null
            private set

        @Volatile
        var onPlaybackSnapshotUpdated: ((com.tunemind.app.media.ActivePlaybackSnapshot) -> Unit)? = null

        private val snapshotListeners = java.util.concurrent.CopyOnWriteArraySet<(com.tunemind.app.media.ActivePlaybackSnapshot) -> Unit>()

        fun addPlaybackSnapshotListener(listener: (com.tunemind.app.media.ActivePlaybackSnapshot) -> Unit) {
            snapshotListeners.add(listener)
        }

        fun removePlaybackSnapshotListener(listener: (com.tunemind.app.media.ActivePlaybackSnapshot) -> Unit) {
            snapshotListeners.remove(listener)
        }

        fun dispatchPlaybackSnapshot(snap: com.tunemind.app.media.ActivePlaybackSnapshot) {
            latestSnapshot = snap
            onPlaybackSnapshotUpdated?.invoke(snap)
            snapshotListeners.forEach { listener ->
                runCatching { listener.invoke(snap) }
            }
        }
    }
}
