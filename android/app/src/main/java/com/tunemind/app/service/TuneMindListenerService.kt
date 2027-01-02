package com.tunemind.app.service

import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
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
import java.util.concurrent.atomic.AtomicBoolean

/** System-bound observer; active media access is available only with Notification Access. */
class TuneMindListenerService : NotificationListenerService() {
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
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
        com.tunemind.app.ProductAnalytics.track(applicationContext, com.tunemind.app.ProductAnalytics.Event.listener_connected)
        Log.i(TAG, "Notification listener connected; ensuring shared media observer is active")

        serviceScope.launch {
            // Audio routing and sync are optional. Neither may block session registration.
            runCatching { ListeningRecovery.schedule(applicationContext) }
            if (listenerConnectedFlag && !checkAndRecover(applicationContext)) {
                ListeningRecovery.request(applicationContext)
            }
        }
        serviceScope.launch(Dispatchers.IO) {
            if (!listenerConnectedFlag) return@launch
            try {
                val localAudioObserver = com.tunemind.app.domain.audio.AudioDeviceObserver(
                    this@TuneMindListenerService,
                    serviceScope,
                    TuneMindDatabase.getInstance(applicationContext).audioDeviceDao()
                ).also { it.start() }

                if (!listenerConnectedFlag) {
                    localAudioObserver.stop()
                    return@launch
                }

                audioDeviceObserver = localAudioObserver

                SyncScheduler.schedule(applicationContext)
                Log.i(TAG, "Background observers started & sync work scheduled")
            } catch (t: Throwable) {
                Log.e(TAG, "Error in background onListenerConnected: ${t.message}", t)
            }
        }
    }

    private val lastMediaSignal = java.util.concurrent.atomic.AtomicLong(-5_000L)

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        // A media notification is a wake-up signal only. Never read notification text.
        if (!listenerConnectedFlag || sbn.packageName == packageName ||
            !sbn.notification.extras.containsKey(android.app.Notification.EXTRA_MEDIA_SESSION)) return
        val now = SystemClock.elapsedRealtime()
        val previous = lastMediaSignal.get()
        if (now - previous < 2_000L || !lastMediaSignal.compareAndSet(previous, now)) return
        serviceScope.launch {
            val observer = ensureObserverRunning(applicationContext)
            observer?.refreshSessions(force = true)
            if (observer?.isHealthy != true && NotificationAccess.isEnabled(applicationContext)) {
                ListeningRecovery.request(applicationContext)
            }
        }
    }

    override fun onListenerDisconnected() {
        listenerConnectedFlag = false
        audioDeviceObserver?.stop()
        audioDeviceObserver = null
        if (instance != null && instance !== this) {
            super.onListenerDisconnected()
            return
        }
        isConnected = false
        instance = null
        val accessStillGranted = NotificationAccess.isEnabled(applicationContext)
        com.tunemind.app.domain.health.ListeningPipelineDiagnostics.lastDisconnectAtMs.set(System.currentTimeMillis())
        sharedScope.launch(Dispatchers.IO) {
            runCatching {
                val now = System.currentTimeMillis()
                TuneMindDatabase.getInstance(applicationContext).healthAndLinksDao().upsertGap(
                    com.tunemind.app.domain.health.ObservationGapEntity(
                        gapId = "gap_${now}",
                        startMs = now,
                        endMs = null,
                        category = if (accessStillGranted) "OBSERVER_DISCONNECTED" else "PERMISSION_REVOKED",
                        evidenceSource = "TuneMindListenerService.onListenerDisconnected",
                        confidence = "CONFIRMED",
                        recovered = false,
                        note = if (accessStillGranted) {
                            "Notification listener temporarily unbound by Android; rebind requested."
                        } else {
                            "Notification access permission was revoked."
                        }
                    )
                )
            }
        }
        if (!accessStillGranted) {
            ListeningRecovery.disable(applicationContext)
            emitObservationStop()
            stopSharedObserver()
        } else {
            // Keep shared process-level MediaSessionObserver running while asking Android to rebind
            // (crucial on Xiaomi/HyperOS/Android 14 where the OS transiently unbinds listener services).
            requestRebindThrottled(applicationContext)
            ListeningRecovery.request(applicationContext)
        }
        Log.i(TAG, "Notification listener disconnected (accessStillGranted=$accessStillGranted)")
        super.onListenerDisconnected()
    }

    override fun onDestroy() {
        val wasBound = instance === this
        listenerConnectedFlag = false
        audioDeviceObserver?.stop()
        audioDeviceObserver = null
        if (wasBound) {
            isConnected = false
            instance = null
        }
        if (!NotificationAccess.isEnabled(applicationContext)) {
            ListeningRecovery.disable(applicationContext)
            emitObservationStop()
            stopSharedObserver()
        } else if (wasBound) {
            ListeningRecovery.request(applicationContext)
        }
        serviceScope.cancel()
        super.onDestroy()
    }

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
        sharedScope.launch(Dispatchers.IO + NonCancellable) {
            try {
                getRepository(applicationContext).record(stopEvent)
                Log.i(TAG, "OBSERVATION_STOPPED persisted for session $sessionId")
            } catch (e: Exception) {
                Log.e(TAG, "Failed to persist OBSERVATION_STOPPED", e)
            }
        }
    }

    fun observerOrNull(): MediaSessionObserver? = sharedObserver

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
        private const val REBIND_COOLDOWN_MS = 15_000L

        private val sharedScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val observerLock = Any()

        @Volatile
        private var sharedObserver: MediaSessionObserver? = null

        @Volatile
        private var lastRebindAttemptElapsedMs: Long = -REBIND_COOLDOWN_MS

        @Volatile
        private var cachedDbInstance: TuneMindDatabase? = null

        @Volatile
        private var cachedRepo: EventBufferRepository? = null

        @Volatile
        private var cachedExpRepo: ExperimentRepository? = null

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

        private fun getRepository(appContext: Context): EventBufferRepository {
            val active = TuneMindDatabase.getInstance(appContext)
            val existing = cachedRepo
            if (existing != null && cachedDbInstance === active) return existing
            return synchronized(observerLock) {
                val syncedDb = TuneMindDatabase.getInstance(appContext)
                if (cachedRepo != null && cachedDbInstance === syncedDb) {
                    cachedRepo!!
                } else {
                    cachedDbInstance = syncedDb
                    cachedExpRepo = ExperimentRepository(syncedDb)
                    EventBufferRepository(syncedDb.eventQueueDao()).also { cachedRepo = it }
                }
            }
        }

        private fun getExperimentRepo(appContext: Context): ExperimentRepository {
            getRepository(appContext)
            return cachedExpRepo ?: ExperimentRepository(TuneMindDatabase.getInstance(appContext)).also {
                cachedExpRepo = it
            }
        }

        private suspend fun persistObservation(appContext: Context, observation: PlaybackObservation) {
            if (com.tunemind.app.domain.voice.AgentSettingsStore.isPrivateSessionEnabled(appContext)) {
                return
            }
            if (com.tunemind.app.media.MediaAdvertisementFilter.matches(
                    observation.trackTitle, observation.trackArtist, observation.sourcePackage, observation.trackId
                )) return
            val diagnostics = com.tunemind.app.domain.health.ListeningPipelineDiagnostics
            diagnostics.recordObservationReceived()
            try {
                getRepository(appContext).record(observation)
                diagnostics.recordLocalWriteSuccess()
            } catch (error: Exception) {
                diagnostics.recordLocalWriteFailure()
                Log.e(TAG, "Could not queue playback event", error)
            }
            com.tunemind.app.data.local.CrossAppPlayRecorder.getInstance(appContext)
                .onObservation(observation)
            sharedScope.launch {
                SyncScheduler.schedule(appContext)
            }
            sharedScope.launch {
                try {
                    val experimentRepo = getExperimentRepo(appContext)
                    var exp = experimentRepo.getExperiment()
                    if (exp == null || exp.status == ExperimentStatus.NOT_STARTED.name) {
                        exp = experimentRepo.start(appContext)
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

        fun requestRebindThrottled(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return
            val appCtx = context.applicationContext
            if (!NotificationAccess.isEnabled(appCtx)) return
            val now = SystemClock.elapsedRealtime()
            if (now - lastRebindAttemptElapsedMs < REBIND_COOLDOWN_MS) return
            lastRebindAttemptElapsedMs = now
            runCatching {
                requestRebind(ComponentName(appCtx, TuneMindListenerService::class.java))
                Log.i(TAG, "Requested NotificationListenerService rebind from Android")
            }.onFailure { err ->
                Log.w(TAG, "requestRebind failed: ${err.message}")
            }
        }

        /**
         * Explicit user-triggered reconnect from Listening Health: bypasses throttle,
         * starts/refreshes the process-level MediaSessionObserver, and requests Android rebind.
         */
        fun forceRebindNow(context: Context): Boolean {
            val appCtx = context.applicationContext
            if (!NotificationAccess.isEnabled(appCtx)) return false
            lastRebindAttemptElapsedMs = SystemClock.elapsedRealtime()
            val obs = ensureObserverRunning(appCtx)
            obs?.refreshSessions(force = true)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                runCatching {
                    requestRebind(ComponentName(appCtx, TuneMindListenerService::class.java))
                    Log.i(TAG, "User-triggered NotificationListenerService forceRebindNow requested")
                }.onFailure { err ->
                    Log.w(TAG, "forceRebindNow failed: ${err.message}")
                }
            }
            return isObserverActive(appCtx)
        }

        suspend fun checkAndRecover(context: Context): Boolean {
            val ctx = context.applicationContext
            val previouslyHealthy = sharedObserver?.isHealthy == true
            val observer = ensureObserverRunning(ctx) ?: return false
            observer.recoverIfNeeded()
            val healthy = observer.isHealthy
            runCatching { ListeningRecovery.reconcile(ctx, healthy, !previouslyHealthy) }.onFailure {
                Log.w(TAG, "Could not update coverage", it)
            }
            return healthy
        }

        fun isObserverActive(context: Context): Boolean {
            val appCtx = context.applicationContext
            if (!NotificationAccess.isEnabled(appCtx)) return false
            return sharedObserver?.isHealthy == true
        }

        /**
         * Ensures a live MediaSessionObserver is running whenever Notification Access is granted,
         * even if the OS has temporarily unbound [TuneMindListenerService].
         */
        fun ensureObserverRunning(context: Context): MediaSessionObserver? {
            val appCtx = context.applicationContext
            if (!NotificationAccess.isEnabled(appCtx)) {
                stopSharedObserver()
                return null
            }
            if (!isConnected || instance == null) {
                requestRebindThrottled(appCtx)
            }
            val current = sharedObserver
            if (current != null && current.isStarted) return current
            return synchronized(observerLock) {
                val recheck = sharedObserver
                if (recheck != null && recheck.isStarted) {
                    recheck
                } else {
                    val obs = recheck ?: MediaSessionObserver(appCtx, sharedScope) { observation ->
                        persistObservation(appCtx, observation)
                    }.also { sharedObserver = it }
                    if (!obs.start() && NotificationAccess.isEnabled(appCtx)) {
                        ListeningRecovery.request(appCtx)
                    }
                    obs
                }
            }
        }

        private fun stopSharedObserver() {
            synchronized(observerLock) {
                sharedObserver?.stop()
                sharedObserver = null
            }
        }

        fun activeObserver(context: Context? = null): MediaSessionObserver? {
            val ctx = context ?: instance?.applicationContext ?: com.tunemind.app.ui.AppHolder.context
            if (ctx != null) {
                return ensureObserverRunning(ctx)
            }
            return sharedObserver
        }

        fun getActivePlaybackSnapshot(
            context: Context? = null,
            targetPackage: String? = null
        ): com.tunemind.app.media.ActivePlaybackSnapshot? {
            return activeObserver(context)?.getActivePlaybackSnapshot(targetPackage)
        }

        fun addPlaybackSnapshotListener(listener: (com.tunemind.app.media.ActivePlaybackSnapshot) -> Unit) {
            snapshotListeners.add(listener)
        }

        fun removePlaybackSnapshotListener(listener: (com.tunemind.app.media.ActivePlaybackSnapshot) -> Unit) {
            snapshotListeners.remove(listener)
        }

        fun dispatchPlaybackSnapshot(snap: com.tunemind.app.media.ActivePlaybackSnapshot) {
            val visible = if (snap.isAdvertisement || com.tunemind.app.media.MediaAdvertisementFilter.matches(
                    snap.title, snap.artist, snap.packageName
                )) snap.copy(title = "", artist = "", album = null, positionMs = 0, durationMs = 0,
                    isPlaying = false, playbackStateCode = 1, isAdvertisement = true) else snap
            latestSnapshot = visible
            onPlaybackSnapshotUpdated?.invoke(visible)
            snapshotListeners.forEach { listener ->
                runCatching { listener.invoke(visible) }
            }
        }
    }
}
