package com.tunemind.app.media

import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.MediaSessionManager
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.os.SystemClock
import android.util.Log
import com.tunemind.app.domain.event.ObservationEventType
import com.tunemind.app.domain.model.PlaybackObservation
import com.tunemind.app.media.adapters.GenericMediaAdapter
import com.tunemind.app.service.TuneMindListenerService
import com.tunemind.app.service.NotificationAccess
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

data class ActivePlaybackSnapshot(
    val packageName: String,
    val title: String,
    val artist: String,
    val isPlaying: Boolean,
    val positionMs: Long,
    val durationMs: Long,
    val updatedAtElapsedMs: Long,
    val album: String? = null,
    val playbackStateCode: Int = if (isPlaying) 3 else 2,
    val speed: Float = 1.0f,
    val isAdvertisement: Boolean = false
)

/** Manages active MediaController callbacks whenever Notification Access is granted. */
class MediaSessionObserver(
    context: Context,
    private val scope: CoroutineScope,
    private val onObservation: suspend (PlaybackObservation) -> Unit,
) {
    private val appContext: Context = context.applicationContext
    private val listenerComponent = ComponentName(appContext, TuneMindListenerService::class.java)
    private val manager = appContext.getSystemService(MediaSessionManager::class.java)
    private val handlerLock = Any()
    @Volatile
    private var callbackThread: HandlerThread? = null
    @Volatile
    private var callbackHandler: Handler? = null
    private val adapter = GenericMediaAdapter()
    private val controllersLock = Any()
    private val controllers = mutableMapOf<MediaSession.Token, Entry>()
    @Volatile
    private var orderedTokens: List<MediaSession.Token> = emptyList()
    val observerSessionId: String = java.util.UUID.randomUUID().toString()
    private val deduplicator = CallbackDeduplicator()
    @Volatile
    private var started = false
    @Volatile
    private var lastRefreshElapsedMs = 0L
    @Volatile
    private var watchdogJob: Job? = null
    @Volatile
    private var lastDispatchedSnapshotKey: String? = null
    private val lastObservedStateByToken = ConcurrentHashMap<MediaSession.Token, String>()
    private data class PersistedObsMarker(
        val title: String,
        val artist: String,
        val stateCode: Int,
        val positionMs: Long
    )
    private val lastPersistedObsByToken = ConcurrentHashMap<MediaSession.Token, PersistedObsMarker>()

    private fun ensureCallbackHandler(): Handler {
        val existing = callbackHandler
        val thread = callbackThread
        if (existing != null && thread?.isAlive == true) return existing
        return synchronized(handlerLock) {
            val recheckHandler = callbackHandler
            val recheckThread = callbackThread
            if (recheckHandler != null && recheckThread?.isAlive == true) {
                recheckHandler
            } else {
                val newThread = HandlerThread("TuneMindMediaObserver", Process.THREAD_PRIORITY_BACKGROUND).apply {
                    start()
                }
                val newHandler = Handler(newThread.looper)
                callbackThread = newThread
                callbackHandler = newHandler
                newHandler
            }
        }
    }

    private fun orderedEntries(): List<Entry> = synchronized(controllersLock) {
        val tokenOrder = orderedTokens
        if (tokenOrder.isEmpty()) return@synchronized controllers.values.toList()
        val seen = HashSet<MediaSession.Token>(controllers.size)
        val ordered = ArrayList<Entry>(controllers.size)
        for (tok in tokenOrder) {
            controllers[tok]?.let { entry ->
                ordered.add(entry)
                seen.add(tok)
            }
        }
        for ((tok, entry) in controllers) {
            if (seen.add(tok)) {
                ordered.add(entry)
            }
        }
        ordered
    }

    /** True when callbacks are registered and media-session access is active. */
    val isStarted: Boolean get() = started
    @Volatile private var registrationFailed = false
    val isHealthy: Boolean get() = com.tunemind.app.service.ListeningPolicy.healthy(
        started, !registrationFailed, callbackThread?.isAlive == true, watchdogJob?.isActive == true,
        SystemClock.elapsedRealtime() - lastRefreshElapsedMs
    )

    @Synchronized
    fun recoverIfNeeded() {
        if (started && (callbackThread?.isAlive != true || watchdogJob?.isActive != true)) stop()
        refreshSessions(force = true)
        if (!isHealthy && hasNotificationAccess()) {
            stop()
            start()
        }
    }

    private val activeSessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { active ->
        runCatching { reconcile(active.orEmpty()) }.onFailure {
            registrationFailed = true
            Log.w(TAG, "Media session callback failed", it)
        }
    }

    /** Starts observing. Returns false when the caller should schedule a retry. */
    @Synchronized
    fun start(): Boolean {
        if (started) return true
        if (!hasNotificationAccess()) {
            diagnosticStatus = "Observer idle: Notification Access unavailable"
            return false
        }
        val mgr = manager ?: run {
            diagnosticStatus = "Observer unavailable: MediaSessionManager null"
            return false
        }
        diagnosticStatus = "Checking active media sessions…"
        started = true
        return try {
            val bgHandler = ensureCallbackHandler()
            mgr.addOnActiveSessionsChangedListener(
                activeSessionsListener,
                listenerComponent,
                bgHandler,
            )
            val active = mgr.getActiveSessions(listenerComponent).orEmpty()
            lastRefreshElapsedMs = SystemClock.elapsedRealtime()
            diagnosticStatus = "Watching ${active.size} active media session(s)"
            Log.i(TAG, "Observer started with ${active.size} active media sessions")
            reconcile(active)
            startWatchdog()
            started
        } catch (_: SecurityException) {
            diagnosticStatus = "Observer blocked: Android denied media-session access"
            stop()
            false
        } catch (_: IllegalStateException) {
            diagnosticStatus = "Observer unavailable: Android media-session service not ready"
            stop()
            false
        } catch (t: Throwable) {
            diagnosticStatus = "Observer error: ${t.message}"
            stop()
            false
        }
    }

    private fun matchesTargetPackage(controllerPkg: String?, targetPackage: String?): Boolean {
        val cleanPkg = targetPackage?.trim()?.takeIf { it.isNotBlank() && it != "*" } ?: return true
        val actual = controllerPkg?.trim()?.takeIf { it.isNotBlank() } ?: return false
        if (actual.equals(cleanPkg, ignoreCase = true)) return true
        if (cleanPkg.contains("spotify", ignoreCase = true) && actual.contains("spotify", ignoreCase = true)) {
            return true
        }
        return false
    }

    private fun refreshIfStale() {
        val now = SystemClock.elapsedRealtime()
        val elapsed = now - lastRefreshElapsedMs
        val isEmpty = synchronized(controllersLock) { controllers.isEmpty() }
        if (!started || (isEmpty && elapsed >= REFRESH_COOLDOWN_MS) || elapsed >= STALE_REFRESH_MS) {
            refreshSessions(force = false)
        }
    }

    fun isPlaying(targetPackage: String? = null): Boolean {
        refreshIfStale()
        return orderedEntries().any { entry ->
            matchesTargetPackage(sourcePackage(entry.controller), targetPackage) &&
                entry.controller.playbackState?.state == android.media.session.PlaybackState.STATE_PLAYING &&
                !isAdvertisement(entry)
        }
    }

    fun isPlayingOrBuffering(targetPackage: String? = null): Boolean {
        refreshIfStale()
        return orderedEntries().any { entry ->
            val pkgOk = matchesTargetPackage(sourcePackage(entry.controller), targetPackage)
            val state = entry.controller.playbackState?.state
            pkgOk && !isAdvertisement(entry) && (
                state == android.media.session.PlaybackState.STATE_PLAYING ||
                    state == android.media.session.PlaybackState.STATE_BUFFERING ||
                    state == android.media.session.PlaybackState.STATE_CONNECTING
                )
        }
    }

    fun hasActiveSession(targetPackage: String? = null): Boolean {
        refreshIfStale()
        return orderedEntries().any { entry ->
            matchesTargetPackage(sourcePackage(entry.controller), targetPackage)
        }
    }

    fun getActiveTitle(targetPackage: String? = null): String? {
        if (targetPackage.isNullOrBlank() || targetPackage == "*") {
            return getActivePlaybackSnapshot()?.title?.takeIf { it.isNotBlank() }
        }
        refreshIfStale()
        val entries = orderedEntries().filter { matchesTargetPackage(sourcePackage(it.controller), targetPackage) }
        val entry = entries.firstOrNull { it.controller.playbackState?.state == android.media.session.PlaybackState.STATE_PLAYING }
            ?: entries.firstOrNull() ?: return null
        return buildSnapshotFromController(entry).title.takeIf { it.isNotBlank() }
    }

    /**
     * Returns a real-time snapshot of the currently active music player session, including
     * live interpolated `positionMs` and `durationMs` so TuneMind can detect when a song reaches
     * its end even when the phone screen is off.
     */
    fun getActivePlaybackSnapshot(targetPackage: String? = null): ActivePlaybackSnapshot? {
        refreshIfStale()
        val entries = orderedEntries()
        if (entries.isEmpty()) return null
        val cleanPkg = targetPackage?.trim()?.takeIf { it.isNotBlank() && it != "*" }
        fun pkgMatches(entry: Entry): Boolean {
            if (cleanPkg == null) return true
            val pkg = sourcePackage(entry.controller) ?: return false
            return pkg.equals(cleanPkg, ignoreCase = true) ||
                pkg.contains(cleanPkg, ignoreCase = true) ||
                cleanPkg.contains(pkg, ignoreCase = true)
        }
        fun isPlaying(entry: Entry): Boolean =
            entry.controller.playbackState?.state == android.media.session.PlaybackState.STATE_PLAYING
        fun isBufferingOrConnecting(entry: Entry): Boolean {
            val st = entry.controller.playbackState?.state
            return st == android.media.session.PlaybackState.STATE_BUFFERING ||
                st == android.media.session.PlaybackState.STATE_CONNECTING
        }
        fun hasTitle(entry: Entry): Boolean =
            !entry.controller.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE).isNullOrBlank()

        val (ads, music) = entries.partition(::isAdvertisement)
        val activeAd = ads.firstOrNull { pkgMatches(it) && isPlaying(it) }
        val entry = music.firstOrNull { pkgMatches(it) && isPlaying(it) && hasTitle(it) }
            ?: activeAd
            ?: music.firstOrNull { isPlaying(it) && hasTitle(it) }
            ?: entries.firstOrNull { pkgMatches(it) && isPlaying(it) }
            ?: ads.firstOrNull { pkgMatches(it) && isBufferingOrConnecting(it) }
            ?: music.firstOrNull { pkgMatches(it) && isBufferingOrConnecting(it) && hasTitle(it) }
            ?: music.firstOrNull { pkgMatches(it) && hasTitle(it) }
            ?: music.firstOrNull { hasTitle(it) }
            ?: entries.firstOrNull { pkgMatches(it) }
            ?: entries.firstOrNull()
            ?: return null

        return buildSnapshotFromController(entry)
    }

    private fun isAdvertisement(entry: Entry): Boolean = entry.advertisementFilterState.shouldSuppress(
        entry.controller.metadata, entry.controller.playbackState, sourcePackage(entry.controller)
    )

    private fun adSnapshot(source: String?) = ActivePlaybackSnapshot(
        packageName = source.orEmpty(), title = "", artist = "", isPlaying = false,
        positionMs = 0, durationMs = 0, updatedAtElapsedMs = SystemClock.elapsedRealtime(),
        playbackStateCode = android.media.session.PlaybackState.STATE_STOPPED, isAdvertisement = true
    )

    private fun buildSnapshotFromController(entry: Entry): ActivePlaybackSnapshot {
        val controller = entry.controller
        val metadata = controller.metadata
        val state = controller.playbackState
        if (entry.advertisementFilterState.shouldSuppress(metadata, state, sourcePackage(controller))) {
            return adSnapshot(sourcePackage(controller))
        }
        val title = metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)?.trim() ?: ""
        val artist = metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST)?.trim() ?: ""
        val album = metadata?.getString(MediaMetadata.METADATA_KEY_ALBUM)?.trim()?.takeIf { it.isNotBlank() }
        val durationMs = metadata?.takeIf { it.containsKey(MediaMetadata.METADATA_KEY_DURATION) }
            ?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L

        val stateCode = state?.state ?: android.media.session.PlaybackState.STATE_NONE
        val isPlayingNow = stateCode == android.media.session.PlaybackState.STATE_PLAYING
        val basePos = state?.position ?: 0L
        val lastUpdateElapsed = state?.lastPositionUpdateTime ?: 0L
        val speed = (state?.playbackSpeed ?: 1.0f).takeIf { it > 0f } ?: 1.0f
        val nowElapsed = SystemClock.elapsedRealtime()
        val interpolatedPos = if (isPlayingNow && lastUpdateElapsed > 0L && nowElapsed >= lastUpdateElapsed) {
            basePos + ((nowElapsed - lastUpdateElapsed) * speed).toLong()
        } else {
            basePos
        }

        return ActivePlaybackSnapshot(
            packageName = sourcePackage(controller) ?: "",
            title = title,
            artist = artist,
            isPlaying = isPlayingNow,
            positionMs = interpolatedPos.coerceAtLeast(0L),
            durationMs = durationMs.coerceAtLeast(0L),
            updatedAtElapsedMs = nowElapsed,
            album = album,
            playbackStateCode = stateCode,
            speed = speed
        )
    }

    private fun resolveTargetController(targetPackage: String? = null): Entry? {
        refreshIfStale()
        val entries = orderedEntries()
        if (entries.isEmpty()) return null
        val cleanPkg = targetPackage?.trim()?.takeIf { it.isNotBlank() && it != "*" }
        fun pkgMatches(entry: Entry): Boolean {
            if (cleanPkg == null) return true
            val pkg = sourcePackage(entry.controller) ?: return false
            return pkg.equals(cleanPkg, ignoreCase = true) ||
                pkg.contains(cleanPkg, ignoreCase = true) ||
                cleanPkg.contains(pkg, ignoreCase = true)
        }
        fun isPlayingState(stateCode: Int?): Boolean =
            stateCode == android.media.session.PlaybackState.STATE_PLAYING
        fun isActiveState(stateCode: Int?): Boolean =
            stateCode == android.media.session.PlaybackState.STATE_PLAYING ||
                stateCode == android.media.session.PlaybackState.STATE_BUFFERING ||
                stateCode == android.media.session.PlaybackState.STATE_CONNECTING

        return entries.firstOrNull { pkgMatches(it) && isPlayingState(it.controller.playbackState?.state) }
            ?: entries.firstOrNull { isPlayingState(it.controller.playbackState?.state) }
            ?: entries.firstOrNull { pkgMatches(it) && isActiveState(it.controller.playbackState?.state) }
            ?: entries.firstOrNull { pkgMatches(it) && !it.controller.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE).isNullOrBlank() }
            ?: entries.firstOrNull { pkgMatches(it) }
            ?: entries.firstOrNull { isActiveState(it.controller.playbackState?.state) }
            ?: entries.firstOrNull { !it.controller.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE).isNullOrBlank() }
            ?: entries.firstOrNull()
    }

    fun togglePlayback(targetPackage: String? = null): Boolean {
        val entry = resolveTargetController(targetPackage) ?: return false
        val state = entry.controller.playbackState?.state
        val tc = entry.controller.transportControls ?: return false
        return try {
            if (state == android.media.session.PlaybackState.STATE_PLAYING ||
                state == android.media.session.PlaybackState.STATE_BUFFERING
            ) {
                tc.pause()
            } else {
                tc.play()
            }
            true
        } catch (e: Exception) {
            Log.w(TAG, "togglePlayback error: ${e.message}")
            false
        }
    }

    fun play(targetPackage: String? = null): Boolean {
        val entry = resolveTargetController(targetPackage) ?: return false
        return try {
            val tc = entry.controller.transportControls ?: return false
            tc.play()
            true
        } catch (e: Exception) {
            Log.w(TAG, "play error: ${e.message}")
            false
        }
    }

    fun pause(targetPackage: String? = null): Boolean {
        refreshIfStale()
        var dispatched = false
        val cleanPkg = targetPackage?.trim()?.takeIf { it.isNotBlank() && it != "*" }
        orderedEntries().forEach { entry ->
            val pkg = sourcePackage(entry.controller)
            val isTarget = cleanPkg == null ||
                (pkg != null && (pkg.equals(cleanPkg, ignoreCase = true) || pkg.contains(cleanPkg, ignoreCase = true)))
            val isActivelyPlaying = entry.controller.playbackState?.state == android.media.session.PlaybackState.STATE_PLAYING ||
                entry.controller.playbackState?.state == android.media.session.PlaybackState.STATE_BUFFERING
            if (isTarget || isActivelyPlaying) {
                try {
                    entry.controller.transportControls?.let { tc ->
                        tc.pause()
                        dispatched = true
                    }
                } catch (_: Exception) {}
            }
        }
        return dispatched
    }

    fun skipNext(targetPackage: String? = null): Boolean {
        val entry = resolveTargetController(targetPackage) ?: return false
        return try {
            val tc = entry.controller.transportControls ?: return false
            tc.skipToNext()
            true
        } catch (e: Exception) {
            Log.w(TAG, "skipNext error: ${e.message}")
            false
        }
    }

    fun skipPrev(targetPackage: String? = null): Boolean {
        val entry = resolveTargetController(targetPackage) ?: return false
        return try {
            val tc = entry.controller.transportControls ?: return false
            tc.skipToPrevious()
            true
        } catch (e: Exception) {
            Log.w(TAG, "skipPrev error: ${e.message}")
            false
        }
    }

    fun seekTo(targetPackage: String? = null, positionMs: Long): Boolean {
        val entry = resolveTargetController(targetPackage) ?: return false
        return try {
            val tc = entry.controller.transportControls ?: return false
            tc.seekTo(positionMs.coerceAtLeast(0L))
            true
        } catch (e: Exception) {
            Log.w(TAG, "seekTo error: ${e.message}")
            false
        }
    }

    /**
     * Attempts to trigger playback in an active background media session via MediaController.
     * Returns true if an active session matching targetPackage was found and playFromSearch dispatched.
     */
    fun playFromSearch(targetPackage: String?, query: String, extras: android.os.Bundle? = null): Boolean {
        return try {
            refreshSessions()
            val cleanPkg = targetPackage?.trim()?.takeIf { it.isNotBlank() && it != "*" }
            val entry = if (cleanPkg != null) {
                orderedEntries().firstOrNull { candidate ->
                    matchesTargetPackage(sourcePackage(candidate.controller), cleanPkg)
                } ?: return false
            } else {
                orderedEntries().firstOrNull() ?: return false
            }

            val tc = entry.controller.transportControls ?: return false
            tc.playFromSearch(query, extras)
            true
        } catch (e: Exception) {
            Log.w(TAG, "playFromSearch error: ${e.message}")
            false
        }
    }

    fun playFromMediaId(targetPackage: String?, mediaId: String, extras: android.os.Bundle? = null): Boolean {
        return try {
            refreshSessions()
            val cleanPkg = targetPackage?.trim()?.takeIf { it.isNotBlank() && it != "*" }
            val entry = if (cleanPkg != null) {
                orderedEntries().firstOrNull { candidate ->
                    matchesTargetPackage(sourcePackage(candidate.controller), cleanPkg)
                } ?: return false
            } else {
                orderedEntries().firstOrNull() ?: return false
            }

            val tc = entry.controller.transportControls ?: return false
            tc.playFromMediaId(mediaId, extras)
            true
        } catch (e: Exception) {
            Log.w(TAG, "playFromMediaId error: ${e.message}")
            false
        }
    }

    fun playFromUri(targetPackage: String?, uri: android.net.Uri, extras: android.os.Bundle? = null): Boolean {
        return try {
            refreshSessions()
            val cleanPkg = targetPackage?.trim()?.takeIf { it.isNotBlank() && it != "*" }
            val entry = if (cleanPkg != null) {
                orderedEntries().firstOrNull { candidate ->
                    matchesTargetPackage(sourcePackage(candidate.controller), cleanPkg)
                } ?: return false
            } else {
                orderedEntries().firstOrNull() ?: return false
            }

            val tc = entry.controller.transportControls ?: return false
            tc.playFromUri(uri, extras)
            true
        } catch (e: Exception) {
            Log.w(TAG, "playFromUri error: ${e.message}")
            false
        }
    }

    private fun startWatchdog() {
        watchdogJob?.cancel()
        watchdogJob = scope.launch {
            while (isActive && started) {
                val intervalMs = if (runCatching { isPlayingOrBuffering() }.getOrDefault(false)) WATCHDOG_ACTIVE_MS else WATCHDOG_IDLE_MS
                delay(intervalMs)
                if (!started) break
                runCatching { refreshSessions(force = true) }
                if (started && !isHealthy) {
                    com.tunemind.app.service.ListeningRecovery.request(appContext)
                }
            }
        }
    }

    @Synchronized
    fun refreshSessions(force: Boolean = false) {
        if (!started) {
            start()
            return
        }
        val now = SystemClock.elapsedRealtime()
        if (!force && (now - lastRefreshElapsedMs) < REFRESH_COOLDOWN_MS) {
            return
        }
        try {
            val active = manager?.getActiveSessions(listenerComponent).orEmpty()
            reconcile(active)
        } catch (e: Exception) {
            registrationFailed = true
            Log.w(TAG, "refreshSessions error: ${e.message}")
        }
    }

    @Synchronized
    fun stop() {
        watchdogJob?.cancel()
        watchdogJob = null
        val entriesToUnregister = synchronized(controllersLock) {
            if (!started && controllers.isEmpty()) return
            started = false
            val copy = controllers.values.toList()
            controllers.clear()
            orderedTokens = emptyList()
            lastObservedStateByToken.clear()
            lastPersistedObsByToken.clear()
            lastDispatchedSnapshotKey = null
            copy
        }
        diagnosticStatus = "Observer stopped"
        runCatching { manager?.removeOnActiveSessionsChangedListener(activeSessionsListener) }
        entriesToUnregister.forEach { entry ->
            runCatching { entry.controller.unregisterCallback(entry.callback) }
        }
        synchronized(handlerLock) {
            runCatching { callbackThread?.quitSafely() }
            callbackThread = null
            callbackHandler = null
        }
    }

    private fun hasNotificationAccess(): Boolean = NotificationAccess.isEnabled(appContext)

    @Synchronized
    private fun reconcile(activeControllers: List<MediaController>) {
        if (!started || !hasNotificationAccess()) {
            stop()
            return
        }
        val eligibleControllers = activeControllers.filterNot {
            isExcludedSource(sourcePackage(it)) || isWebOrNonMusic(it.metadata, sourcePackage(it))
        }
        val excludedCount = activeControllers.size - eligibleControllers.size
        Log.i(TAG, "Active media session update: ${eligibleControllers.size} eligible sessions")
        diagnosticStatus = buildString {
            append("Watching ${eligibleControllers.size} active media session(s)")
            if (excludedCount > 0) append("; non-music sessions excluded")
        }
        val previousTopToken = orderedTokens.firstOrNull()
        val activeByToken = eligibleControllers.associateBy { it.sessionToken }
        val bgHandler = ensureCallbackHandler()

        val removedEntries = mutableListOf<Entry>()
        val newlyRegisteredEntries = mutableListOf<Entry>()
        val driftedEntries = mutableListOf<Pair<Entry, MediaController>>()

        synchronized(controllersLock) {
            orderedTokens = eligibleControllers.map { it.sessionToken }
            val staleTokens = controllers.keys - activeByToken.keys
            staleTokens.forEach { token ->
                lastObservedStateByToken.remove(token)
                lastPersistedObsByToken.remove(token)
                controllers.remove(token)?.let { removedEntries.add(it) }
            }

            activeByToken.forEach { (token, controller) ->
                val existing = controllers[token]
                if (existing == null) {
                    val entry = Entry(controller)
                    entry.callback = object : MediaController.Callback() {
                        override fun onPlaybackStateChanged(state: android.media.session.PlaybackState?) {
                            emit(entry, ObservationEventType.PLAYBACK_STATE_CHANGED, state = state)
                        }

                        override fun onMetadataChanged(metadata: MediaMetadata?) {
                            emit(entry, ObservationEventType.METADATA_CHANGED, metadata = metadata)
                        }

                        override fun onSessionDestroyed() {
                            synchronized(controllersLock) {
                                lastObservedStateByToken.remove(token)
                                lastPersistedObsByToken.remove(token)
                                controllers.remove(token)?.let { removed ->
                                    runCatching { removed.controller.unregisterCallback(this) }
                                }
                                orderedTokens = orderedTokens.filter { it != token }
                            }
                            emit(entry, ObservationEventType.SESSION_DESTROYED)
                        }
                    }
                    controllers[token] = entry
                    try {
                        controller.registerCallback(entry.callback, bgHandler)
                        newlyRegisteredEntries.add(entry)
                    } catch (_: SecurityException) {
                        controllers.remove(token)
                    } catch (_: IllegalStateException) {
                        controllers.remove(token)
                    }
                } else {
                    // Detect silent metadata or playback-state drift (e.g. Spotify advancing tracks
                    // on the same MediaSession.Token if a MediaController.Callback binder event dropped).
                    val liveMeta = controller.metadata
                    val liveState = controller.playbackState
                    val liveTitle = liveMeta?.getString(MediaMetadata.METADATA_KEY_TITLE)?.trim().orEmpty()
                    val liveArtist = liveMeta?.getString(MediaMetadata.METADATA_KEY_ARTIST)?.trim().orEmpty()
                    val liveCode = liveState?.state ?: android.media.session.PlaybackState.STATE_NONE
                    val stateKey = if (existing.advertisementFilterState.shouldSuppress(liveMeta, liveState, sourcePackage(controller))) {
                        "advertisement"
                    } else "$liveTitle|$liveArtist|$liveCode|false"
                    if (lastObservedStateByToken[token] != stateKey) {
                        driftedEntries.add(existing to controller)
                    }
                }
            }
        }

        registrationFailed = synchronized(controllersLock) { !controllers.keys.containsAll(activeByToken.keys) }
        lastRefreshElapsedMs = SystemClock.elapsedRealtime()
        val removedAny = removedEntries.isNotEmpty()
        removedEntries.forEach { entry ->
            runCatching { entry.controller.unregisterCallback(entry.callback) }
            emit(entry, ObservationEventType.SESSION_DESTROYED)
        }
        newlyRegisteredEntries.forEach { entry ->
            emit(entry, ObservationEventType.SESSION_CREATED)
        }
        driftedEntries.forEach { (entry, freshController) ->
            emit(
                entry = entry,
                eventType = ObservationEventType.METADATA_CHANGED,
                metadata = freshController.metadata,
                state = freshController.playbackState,
            )
        }

        val entries = orderedEntries()
        val bestEntry = entries.firstOrNull {
            it.controller.playbackState?.state == android.media.session.PlaybackState.STATE_PLAYING &&
                !it.controller.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE).isNullOrBlank() && !isAdvertisement(it)
        } ?: entries.firstOrNull {
            it.controller.playbackState?.state == android.media.session.PlaybackState.STATE_PLAYING
        } ?: entries.firstOrNull {
            val st = it.controller.playbackState?.state
            (st == android.media.session.PlaybackState.STATE_BUFFERING ||
                st == android.media.session.PlaybackState.STATE_CONNECTING) &&
                !it.controller.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE).isNullOrBlank()
        } ?: entries.firstOrNull {
            !it.controller.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE).isNullOrBlank()
        } ?: entries.firstOrNull()

        if (eligibleControllers.isEmpty() && removedAny) {
            lastDispatchedSnapshotKey = "empty|stopped"
            TuneMindListenerService.dispatchPlaybackSnapshot(
                ActivePlaybackSnapshot(
                    packageName = "",
                    title = "",
                    artist = "",
                    isPlaying = false,
                    positionMs = 0L,
                    durationMs = 0L,
                    updatedAtElapsedMs = SystemClock.elapsedRealtime(),
                    album = null,
                    playbackStateCode = android.media.session.PlaybackState.STATE_STOPPED,
                    speed = 1.0f
                )
            )
        } else if (bestEntry != null) {
            val topSrc = sourcePackage(bestEntry.controller)
            val topMeta = bestEntry.controller.metadata
            if (!isExcludedSource(topSrc) && !isWebOrNonMusic(topMeta, topSrc)) {
                val snap = buildSnapshotFromController(bestEntry)
                // Session progress must survive the entire UI going away. Use the same
                // filtered snapshot as Now Playing, never a cached notification title.
                if (snap.isPlaying && !snap.isAdvertisement && snap.title.isNotBlank()) {
                    com.tunemind.app.data.local.CrossAppPlayRecorder.getInstance(appContext)
                        .onLiveSnapshotHeartbeat(snap)
                }
                val snapKey = "${snap.packageName}|${snap.title}|${snap.artist}|${snap.isPlaying}|${snap.playbackStateCode}|${snap.isAdvertisement}"
                if (snapKey != lastDispatchedSnapshotKey || snap.isPlaying || bestEntry.controller.sessionToken != previousTopToken || removedAny) {
                    lastDispatchedSnapshotKey = snapKey
                    TuneMindListenerService.dispatchPlaybackSnapshot(snap)
                }
            }
        }
    }

    private fun emit(
        entry: Entry,
        eventType: ObservationEventType,
        metadata: MediaMetadata? = entry.controller.metadata,
        state: android.media.session.PlaybackState? = entry.controller.playbackState,
    ) {
        if (!started) return
        if (!hasNotificationAccess()) {
            stop()
            return
        }
        val source = sourcePackage(entry.controller)
        // Keep this guard in the callback path as well as reconciliation so a controller
        // cannot be persisted if its package or media becomes excluded during its lifecycle.
        if (isExcludedSource(source) || isWebOrNonMusic(metadata, source)) {
            diagnosticStatus = "Ignoring excluded browser/non-music media session"
            return
        }
        if (entry.advertisementFilterState.shouldSuppress(metadata, state, source)) {
            diagnosticStatus = "Ignoring provider advertisement"
            val interrupted = lastObservedStateByToken.put(entry.controller.sessionToken, "advertisement") != "advertisement"
            if (interrupted) {
                val time = System.currentTimeMillis()
                com.tunemind.app.data.local.CrossAppPlayRecorder.getInstance(appContext).interruptPlayback(source, time)
                TuneMindListenerService.dispatchPlaybackSnapshot(adSnapshot(source))
                // A trackless stop closes the previous music segment without saving ad metadata.
                scope.launch {
                    val boundary = PlaybackObservation(
                        eventId = ObservationIdentity.newEventId(), observerSessionId = observerSessionId,
                        eventType = ObservationEventType.PLAYBACK_STATE_CHANGED, eventTimeMs = time,
                        sourcePackage = source, playbackStateCode = android.media.session.PlaybackState.STATE_STOPPED
                    )
                    try {
                        onObservation(boundary)
                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        Log.w(TAG, "Could not persist playback interruption", error)
                    }
                }
            }
            return
        }
        val remainingEntries = orderedEntries()
        val anyOtherActivelyPlaying = remainingEntries.any { other ->
            other.controller.sessionToken != entry.controller.sessionToken &&
                other.controller.playbackState?.state == android.media.session.PlaybackState.STATE_PLAYING &&
                !isAdvertisement(other) &&
                !other.controller.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE).isNullOrBlank()
        }
        val stateCode = if (eventType == ObservationEventType.SESSION_DESTROYED) {
            android.media.session.PlaybackState.STATE_STOPPED
        } else {
            state?.state ?: android.media.session.PlaybackState.STATE_NONE
        }
        val isPlayingNow = eventType != ObservationEventType.SESSION_DESTROYED &&
            stateCode == android.media.session.PlaybackState.STATE_PLAYING

        if (isPlayingNow || !anyOtherActivelyPlaying) {
            runCatching {
                if (eventType == ObservationEventType.SESSION_DESTROYED) {
                    val fallbackEntry = remainingEntries.firstOrNull {
                        it.controller.sessionToken != entry.controller.sessionToken &&
                            !it.controller.metadata?.getString(MediaMetadata.METADATA_KEY_TITLE).isNullOrBlank() && !isAdvertisement(it)
                    }
                    if (fallbackEntry != null) {
                        TuneMindListenerService.dispatchPlaybackSnapshot(buildSnapshotFromController(fallbackEntry))
                    } else {
                        TuneMindListenerService.dispatchPlaybackSnapshot(
                            ActivePlaybackSnapshot(
                                packageName = "",
                                title = "",
                                artist = "",
                                isPlaying = false,
                                positionMs = 0L,
                                durationMs = 0L,
                                updatedAtElapsedMs = SystemClock.elapsedRealtime(),
                                album = null,
                                playbackStateCode = android.media.session.PlaybackState.STATE_STOPPED,
                                speed = 1.0f
                            )
                        )
                    }
                } else {
                    val snapTitle = metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)?.trim() ?: ""
                    val snapArtist = metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST)?.trim() ?: ""
                    val snapAlbum = metadata?.getString(MediaMetadata.METADATA_KEY_ALBUM)?.trim()?.takeIf { it.isNotBlank() }
                    val snapDur = metadata?.takeIf { it.containsKey(MediaMetadata.METADATA_KEY_DURATION) }
                        ?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
                    val basePos = state?.position ?: 0L
                    val lastUpd = state?.lastPositionUpdateTime ?: 0L
                    val spd = (state?.playbackSpeed ?: 1.0f).takeIf { it > 0f } ?: 1.0f
                    val nowElapsed = SystemClock.elapsedRealtime()
                    val interpPos = if (isPlayingNow && lastUpd > 0L && nowElapsed >= lastUpd) {
                        basePos + ((nowElapsed - lastUpd) * spd).toLong()
                    } else {
                        basePos
                    }
                    // Never clobber an active song title with a transient empty-metadata frame unless genuinely stopped
                    if (snapTitle.isNotBlank() || !isPlayingNow) {
                        val pkgName = source ?: "com.spotify.music"
                        lastObservedStateByToken[entry.controller.sessionToken] = "$snapTitle|$snapArtist|$stateCode|false"
                        lastDispatchedSnapshotKey = "$pkgName|$snapTitle|$snapArtist|$isPlayingNow|$stateCode|false"
                        TuneMindListenerService.dispatchPlaybackSnapshot(
                            ActivePlaybackSnapshot(
                                packageName = pkgName,
                                title = snapTitle,
                                artist = snapArtist,
                                isPlaying = isPlayingNow,
                                positionMs = interpPos.coerceAtLeast(0L),
                                durationMs = snapDur.coerceAtLeast(0L),
                                updatedAtElapsedMs = nowElapsed,
                                album = snapAlbum,
                                playbackStateCode = stateCode,
                                speed = spd
                            )
                        )
                    }
                }
            }
        }
        val obsTitle = metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)?.trim().orEmpty()
        val obsArtist = metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST)?.trim().orEmpty()
        val obsPos = (state?.position ?: 0L).coerceAtLeast(0L)
        if (eventType == ObservationEventType.SESSION_DESTROYED) {
            lastPersistedObsByToken.remove(entry.controller.sessionToken)
        } else if (stateCode != android.media.session.PlaybackState.STATE_PLAYING) {
            // UI snapshot was already dispatched above so Now Playing stays accurate.
            // Never flood event_queue / CrossAppPlayRecorder with already-paused attach events
            // or repeated unchanged paused/stopped heartbeats from Spotify or polling refreshes.
            if (eventType == ObservationEventType.SESSION_CREATED) {
                return
            }
            val lastPersisted = lastPersistedObsByToken[entry.controller.sessionToken]
            if (lastPersisted == null) {
                return
            }
            val unchangedNonPlaying = lastPersisted.stateCode == stateCode &&
                lastPersisted.title == obsTitle &&
                lastPersisted.artist == obsArtist &&
                kotlin.math.abs(obsPos - lastPersisted.positionMs) < 2_000L
            if (unchangedNonPlaying) {
                return
            }
        }

        val fingerprint = callbackFingerprint(
            controllerKey = entry.controller.sessionToken.toString(),
            type = eventType,
            source = source,
            metadata = metadata,
            state = state,
        )
        if (!deduplicator.shouldAccept(fingerprint, SystemClock.elapsedRealtime())) return
        if (eventType != ObservationEventType.SESSION_DESTROYED) {
            lastPersistedObsByToken[entry.controller.sessionToken] = PersistedObsMarker(
                title = obsTitle,
                artist = obsArtist,
                stateCode = stateCode,
                positionMs = obsPos
            )
        }
        val observation = adapter.extractObservation(
            eventId = ObservationIdentity.newEventId(),
            eventType = eventType,
            metadata = metadata,
            playbackState = state,
            observerSessionId = observerSessionId,
            sourcePackage = source,
            eventTimeMs = System.currentTimeMillis(),
        )
        diagnosticStatus = "Saving ${eventType.name} from ${source ?: "unknown source"}"
        Log.d(TAG, "Observed ${eventType.name} from ${source ?: "unknown source"}")
        scope.launch {
            try {
                onObservation(observation)
                diagnosticStatus = "Saved ${eventType.name} from ${source ?: "unknown source"}"
                Log.d(TAG, "Stored ${eventType.name} observation from ${source ?: "unknown source"}")
            } catch (error: Exception) {
                diagnosticStatus = "Room write failed: ${error.javaClass.simpleName}"
                Log.e(TAG, "Could not store ${eventType.name} observation", error)
            }
        }
    }

    private fun callbackFingerprint(
        controllerKey: String,
        type: ObservationEventType,
        source: String?,
        metadata: MediaMetadata?,
        state: android.media.session.PlaybackState?,
    ): CallbackFingerprint = CallbackFingerprint(
        controllerKey = controllerKey,
        type = type,
        source = source,
        mediaId = metadata?.getString(MediaMetadata.METADATA_KEY_MEDIA_ID),
        title = metadata?.getString(MediaMetadata.METADATA_KEY_TITLE),
        artist = metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST),
        album = metadata?.getString(MediaMetadata.METADATA_KEY_ALBUM),
        durationMs = metadata?.takeIf { it.containsKey(MediaMetadata.METADATA_KEY_DURATION) }
            ?.getLong(MediaMetadata.METADATA_KEY_DURATION),
        playbackState = state?.state,
        positionMs = state?.position,
        playbackSpeed = state?.playbackSpeed,
        positionUpdateElapsedRealtimeMs = state?.lastPositionUpdateTime,
    )

    private data class CallbackFingerprint(
        val controllerKey: String,
        val type: ObservationEventType,
        val source: String?,
        val mediaId: String?,
        val title: String?,
        val artist: String?,
        val album: String?,
        val durationMs: Long?,
        val playbackState: Int?,
        val positionMs: Long?,
        val playbackSpeed: Float?,
        val positionUpdateElapsedRealtimeMs: Long?,
    )

    private fun sourcePackage(controller: MediaController): String? =
        runCatching { controller.packageName }.getOrNull()

    private fun isExcludedSource(packageName: String?): Boolean {
        if (packageName.isNullOrBlank()) return true
        // TuneMind's internal players already dispatch authoritative snapshots & observations directly.
        if (packageName.equals(appContext.packageName, ignoreCase = true)) return true
        val pkg = packageName.lowercase()
        if (EXCLUDED_PACKAGES.any { pkg.contains(it) }) return true
        return pkg.contains("chrome") ||
               pkg.contains("chromium") ||
               pkg.contains("browser") ||
               pkg.contains("webview") ||
               pkg.contains("firefox") ||
               pkg.contains("fenix") ||
               pkg.contains("opera") ||
               pkg.contains("brave") ||
               pkg.contains("edge") ||
               pkg.contains("emmx") ||
               pkg.contains("duckduckgo") ||
               pkg.contains("vivaldi") ||
               pkg.contains("sbrowser") ||
               pkg.contains("ucmini") ||
               pkg.contains("ucbrowser") ||
               pkg.contains("dolphin") ||
               pkg.contains("searchbox") ||
               pkg.contains("googlequicksearchbox")
    }

    private fun isWebOrNonMusic(metadata: MediaMetadata?, source: String?): Boolean {
        if (isExcludedSource(source)) return true
        val title = metadata?.getString(MediaMetadata.METADATA_KEY_TITLE)?.lowercase()?.trim() ?: ""
        val artist = metadata?.getString(MediaMetadata.METADATA_KEY_ARTIST)?.lowercase()?.trim() ?: ""
        val album = metadata?.getString(MediaMetadata.METADATA_KEY_ALBUM)?.lowercase()?.trim() ?: ""

        // Check for web page titles or URLs in title/artist
        if (title.startsWith("http://") || title.startsWith("https://") || title.startsWith("www.") ||
            title.contains(".com/") || title.contains(".org/") || title.contains(".net/") || title.contains(".io/")) {
            return true
        }
        if (artist.startsWith("http://") || artist.startsWith("https://") || artist.startsWith("www.") ||
            artist.contains(".com") || artist.contains(".org") || artist.contains(".net")) {
            return true
        }
        if (title.contains("chrome") || title.contains("new tab") ||
            artist.contains("chrome") || artist.contains("browser") || album.contains("chrome")) {
            return true
        }
        return false
    }

    private class Entry(val controller: MediaController) {
        lateinit var callback: MediaController.Callback
        val advertisementFilterState = AdvertisementFilterState()
    }

    companion object {
        private const val TAG = "TuneMindObserver"
        private const val REFRESH_COOLDOWN_MS = 1_500L
        private const val STALE_REFRESH_MS = 4_000L
        private const val WATCHDOG_ACTIVE_MS = 5_000L
        private const val WATCHDOG_IDLE_MS = 12_000L
        private val EXCLUDED_PACKAGES = setOf(
            "com.google.android.youtube",
            "com.android.chrome",
            "com.chrome.beta",
            "com.chrome.canary",
            "com.chrome.dev",
            "org.chromium.chrome",
            "org.chromium.webview_shell",
            "com.google.android.apps.chrome",
            "com.sec.android.app.sbrowser",
            "org.mozilla.firefox",
            "org.mozilla.fenix",
            "com.opera.browser",
            "com.opera.mini.native",
            "com.microsoft.emmx",
            "com.brave.browser",
            "com.duckduckgo.mobile.android",
            "com.kiwibrowser.browser",
            "com.vivaldi.browser",
            "com.google.android.googlequicksearchbox"
        )

        @Volatile
        var diagnosticStatus: String = "Observer not started"
            private set
    }
}

