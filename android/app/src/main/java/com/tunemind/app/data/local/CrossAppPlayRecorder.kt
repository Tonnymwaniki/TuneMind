package com.tunemind.app.data.local

import com.tunemind.app.domain.memory.SupportedPlayback

import android.content.Context
import android.media.session.PlaybackState
import android.util.Log
import com.tunemind.app.data.ingestion.UniversalMusicVisualRepository
import com.tunemind.app.domain.event.ObservationEventType
import com.tunemind.app.domain.memory.ListeningPlayDeduplicator
import com.tunemind.app.domain.model.PlaybackObservation
import com.tunemind.app.domain.model.TrackIdentityResolver
import com.tunemind.app.domain.voice.AgentSettingsStore
import com.tunemind.app.media.ActivePlaybackSnapshot
import com.tunemind.app.media.MediaAdvertisementFilter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Permanent Cross-App Listening Recorder.
 *
 * Watches every real playback observation from ALL Android music apps (Boomplay, YouTube Music,
 * Spotify Passive, Audiomack, Deezer, SoundCloud, OEM phone players, and TuneMind In-App) and
 * permanently persists verified listens into `cross_app_track_library` and `cross_app_play_log`.
 *
 * Guarantee: Rows in `cross_app_track_library` & `cross_app_play_log` are NEVER pruned. Even
 * weeks/months later after `event_queue` rotates older raw ticks, every player tab and every
 * song ever played across those apps remains intact permanently.
 */
class CrossAppPlayRecorder private constructor(private val context: Context) {

    private val appContext = context.applicationContext
    private val db: TuneMindDatabase get() = TuneMindDatabase.getInstance(appContext)
    private val dao: CrossAppLibraryDao get() = db.crossAppLibraryDao()
    private val visualRepo: UniversalMusicVisualRepository by lazy { UniversalMusicVisualRepository.getInstance(appContext) }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    internal data class ResumePoint(val id: String, val listened: Long, val measured: Long)

    internal data class ActiveSessionState(
        var canonicalKey: String,
        var trackId: String,
        var title: String,
        var artist: String,
        var album: String,
        val sourcePackage: String,
        val startedAtMs: Long,
        var lastEventAtMs: Long,
        var initialPositionMs: Long,
        var lastPositionMs: Long,
        var maxPositionMs: Long,
        var observedPositionProgressMs: Long = 0L,
        var durationMs: Long,
        var activeDwellMs: Long = 0L,
        var everObservedPlaying: Boolean = false,
        var lastStateCode: Int?,
        var flushedAsPlay: Boolean = false,
        var isExplicitReplay: Boolean = false,
        val playLogId: String = UUID.randomUUID().toString(),
        var measurement: PlaybackObservation? = null,
        @Volatile var resumePoint: ResumePoint? = null,
        var lastCheckpointMs: Long = 0L,
        var measuredMs: Long = 0L
    )

    private val activeByPackage = ConcurrentHashMap<String, ActiveSessionState>()
    private val pendingFlushJobs = ConcurrentHashMap<String, Job>()
    private val lastHeartbeatAtByTrack = ConcurrentHashMap<String, Long>()
    private val lastInterruptionByPackage = ConcurrentHashMap<String, Long>()
    private val lastCountedPlayAtByKey = ConcurrentHashMap<String, Long>()
    private val lastAnyPkgPlayAtByKey = ConcurrentHashMap<String, Long>()

    @Volatile
    private var backfillChecked = false

    @Synchronized
    fun resetInMemoryState() {
        pendingFlushJobs.values.forEach { it.cancel() }
        pendingFlushJobs.clear()
        lastHeartbeatAtByTrack.clear()
        lastInterruptionByPackage.clear()
        activeByPackage.clear()
        lastCountedPlayAtByKey.clear()
        lastAnyPkgPlayAtByKey.clear()
        backfillChecked = false
    }

    @Synchronized
    fun onLiveSnapshotHeartbeat(snap: ActivePlaybackSnapshot) {
        if (AgentSettingsStore.isPrivateSessionEnabled(appContext)) return
        if (snap.isAdvertisement || MediaAdvertisementFilter.matches(snap.title, snap.artist, snap.packageName)) return
        val pkg = snap.packageName.trim().takeIf { it.isNotEmpty() } ?: "unknown_player"
        val cleanTitle = snap.title.trim().takeIf { it.isNotEmpty() }
        val nowMs = System.currentTimeMillis()
        if (!snap.isPlaying) {
            // Propagate live pause/stop immediately so a dropped OS callback can never let
            // a pending verification timer flush a paused track as a play.
            val existing = activeByPackage[pkg] ?: return
            if (existing.lastStateCode == PlaybackState.STATE_PLAYING) {
                pendingFlushJobs.remove(pkg)?.cancel()
                val delta = (nowMs - existing.lastEventAtMs).coerceIn(0L, MAX_DELTA_MS)
                val capDur = existing.durationMs.takeIf { it > 0L } ?: 210_000L
                if (delta > 0L) {
                    existing.activeDwellMs += minOf(delta, capDur)
                }
                existing.lastEventAtMs = maxOf(existing.lastEventAtMs, nowMs)
                if (snap.positionMs > 0L) {
                    existing.lastPositionMs = snap.positionMs
                    existing.maxPositionMs = maxOf(existing.maxPositionMs, snap.positionMs)
                }
                existing.lastStateCode = snap.playbackStateCode.takeIf { it != PlaybackState.STATE_PLAYING }
                    ?: PlaybackState.STATE_PAUSED
                val listened = verifiedListenedMs(existing)
                if (!existing.flushedAsPlay && qualifiesAsVerifiedPlay(listened, existing.durationMs)) {
                    existing.flushedAsPlay = true
                    persistVerifiedSessionAsync(existing, isCompletion = false)
                } else if (existing.flushedAsPlay && listened > MIN_VERIFIED_PLAY_MS) {
                    updateSessionDurationDeltaAsync(existing, listened)
                }
            }
            return
        }
        if (cleanTitle == null) return
        val cleanArtist = snap.artist.trim().ifBlank { "Unknown Artist" }
        if (ListeningPlayDeduplicator.isExcludedBrowserOrWeb(pkg, cleanTitle, cleanArtist)) return
        val hbKey = "$pkg::${TrackIdentityResolver.buildNormalizedMatchKey(cleanTitle, cleanArtist)}"
        val lastHb = lastHeartbeatAtByTrack[hbKey] ?: 0L
        if (nowMs - lastHb < 2_000L) return
        lastHeartbeatAtByTrack[hbKey] = nowMs
        onObservation(
            PlaybackObservation(
                eventId = UUID.randomUUID().toString(),
                observerSessionId = "live_snapshot_heartbeat",
                eventType = ObservationEventType.PLAYBACK_STATE_CHANGED,
                eventTimeMs = nowMs,
                sourcePackage = pkg,
                trackTitle = cleanTitle,
                trackArtist = cleanArtist,
                trackAlbum = snap.album,
                playbackStateCode = PlaybackState.STATE_PLAYING,
                positionMs = snap.positionMs,
                positionUpdateElapsedRealtimeMs = snap.updatedAtElapsedMs,
                durationMs = snap.durationMs
            )
        )
    }

    private fun scheduleVerificationTimer(pkg: String, session: ActiveSessionState) {
        pendingFlushJobs.remove(pkg)?.cancel()
        if (session.flushedAsPlay) return
        if (!session.everObservedPlaying || session.lastStateCode != PlaybackState.STATE_PLAYING) return
        val remainingMs = (MIN_VERIFIED_PLAY_MS - verifiedListenedMs(session))
            .coerceIn(750L, MIN_VERIFIED_PLAY_MS + 500L)
        pendingFlushJobs[pkg] = scope.launch {
            delay(remainingMs + 400L)
            val current = activeByPackage[pkg] ?: return@launch
            if (current !== session || current.flushedAsPlay) return@launch
            if (!current.everObservedPlaying || current.lastStateCode != PlaybackState.STATE_PLAYING) return@launch
            // Double-check live OS playback state when observing an external player so a dropped
            // pause callback can never credit elapsed time to a paused track.
            if (pkg != appContext.packageName) {
                val liveObserver = com.tunemind.app.service.TuneMindListenerService.activeObserver(appContext)
                val live = liveObserver?.getActivePlaybackSnapshot(pkg)
                if (live == null || live.packageName != pkg || !live.isPlaying || live.isAdvertisement ||
                    !live.title.trim().equals(current.title.trim(), ignoreCase = true)) {
                    current.lastStateCode = PlaybackState.STATE_PAUSED
                    return@launch
                }
            }
            synchronized(this@CrossAppPlayRecorder) {
                if (current !== activeByPackage[pkg] || current.flushedAsPlay ||
                    current.lastStateCode != PlaybackState.STATE_PLAYING ||
                    AgentSettingsStore.isPrivateSessionEnabled(appContext)) return@launch
                val nowMs = System.currentTimeMillis()
                val extra = (nowMs - current.lastEventAtMs).coerceIn(0L, MAX_DELTA_MS)
                current.activeDwellMs += extra
                current.lastEventAtMs = nowMs
                val estimatedListened = verifiedListenedMs(current)
                if (qualifiesAsVerifiedPlay(estimatedListened, current.durationMs)) {
                    current.flushedAsPlay = true
                    persistVerifiedSessionAsync(current, isCompletion = false)
                }
            }
        }
    }

    @Synchronized
    fun interruptPlayback(source: String?, atMs: Long) {
        val pkg = source?.trim()?.takeIf { it.isNotEmpty() } ?: "unknown_player"
        lastInterruptionByPackage.merge(pkg, atMs, ::maxOf)
        val stopped = activeByPackage[pkg] ?: return
        if (stopped.lastEventAtMs > atMs || !activeByPackage.remove(pkg, stopped)) return
        pendingFlushJobs.remove(pkg)?.cancel()
        if (AgentSettingsStore.isPrivateSessionEnabled(appContext)) return
        val gap = (atMs - stopped.lastEventAtMs).coerceIn(0L, MAX_DELTA_MS)
        if (stopped.lastStateCode == PlaybackState.STATE_PLAYING) {
            stopped.activeDwellMs += minOf(gap, stopped.durationMs.takeIf { it > 0L } ?: 210_000L)
        }
        val listened = verifiedListenedMs(stopped)
        if (!stopped.flushedAsPlay && qualifiesAsVerifiedPlay(listened, stopped.durationMs)) {
            stopped.flushedAsPlay = true
            persistVerifiedSessionAsync(stopped, isCompletion = false)
        } else if (stopped.flushedAsPlay && listened > MIN_VERIFIED_PLAY_MS) {
            updateSessionDurationDeltaAsync(stopped, listened)
        }
    }

    @Synchronized
    fun onObservation(obs: PlaybackObservation) {
        if (AgentSettingsStore.isPrivateSessionEnabled(appContext)) return
        if (obs.observerSessionId == "spotify_web_api_ingestion") return
        val pkg = obs.sourcePackage?.trim()?.takeIf { it.isNotEmpty() } ?: "unknown_player"
        if (obs.eventTimeMs <= (lastInterruptionByPackage[pkg] ?: 0L)) return
        val rawTitle = obs.trackTitle?.trim()?.takeIf { it.isNotEmpty() }
        if (MediaAdvertisementFilter.matches(rawTitle, obs.trackArtist, pkg, obs.trackId) ||
            (rawTitle == null && obs.playbackStateCode == PlaybackState.STATE_STOPPED)) {
            interruptPlayback(pkg, obs.eventTimeMs)
            return
        }
        if (rawTitle == null) {
            pendingFlushJobs.remove(pkg)?.cancel()
            val stopped = activeByPackage.remove(pkg)
            if (stopped != null) {
                val gap = (obs.eventTimeMs - stopped.lastEventAtMs).coerceIn(0L, MAX_DELTA_MS)
                if (stopped.lastStateCode == PlaybackState.STATE_PLAYING && gap > 0L) {
                    stopped.activeDwellMs += minOf(gap, (stopped.durationMs.takeIf { it > 0L } ?: 210_000L))
                }
                val estimatedListened = verifiedListenedMs(stopped)
                if (!stopped.flushedAsPlay && qualifiesAsVerifiedPlay(estimatedListened, stopped.durationMs)) {
                    stopped.flushedAsPlay = true
                    persistVerifiedSessionAsync(stopped, isCompletion = true)
                } else if (stopped.flushedAsPlay && estimatedListened > MIN_VERIFIED_PLAY_MS) {
                    updateSessionDurationDeltaAsync(stopped, estimatedListened)
                }
            }
            return
        }
        val title = rawTitle
        val artist = obs.trackArtist?.trim()?.takeIf { it.isNotEmpty() } ?: "Unknown Artist"
        if (ListeningPlayDeduplicator.isExcludedBrowserOrWeb(pkg, title, artist)) return

        val versionResult = TrackIdentityResolver.buildVersionAwareMatchKey(title, artist, obs.trackAlbum)
        val key = if (versionResult.version == com.tunemind.app.domain.model.RecordingVersion.STUDIO ||
            versionResult.version == com.tunemind.app.domain.model.RecordingVersion.UNKNOWN
        ) {
            TrackIdentityResolver.buildNormalizedMatchKey(title, artist)
        } else {
            versionResult.key
        }
        val canonicalIdentity = TrackIdentityResolver.resolveCanonicalIdentity(
            trackId = obs.trackId,
            spotifyUri = null,
            title = title,
            artist = artist,
            album = obs.trackAlbum
        )
        val trackId = canonicalIdentity.trackId
        val dur = (obs.durationMs ?: 0L).coerceAtLeast(0L)
        val pos = (obs.positionMs ?: 0L).coerceAtLeast(0L)
        val stateCode = obs.playbackStateCode
        val isPlayingNow = stateCode == PlaybackState.STATE_PLAYING

        val prev = activeByPackage[pkg]
        // Room writes and controller callbacks can complete after a newer live snapshot.
        if (prev != null && obs.eventTimeMs < prev.lastEventAtMs) return
        val sameTrack = prev != null &&
            ListeningPlayDeduplicator.isSameTrack(prev.title, prev.artist, null, title, artist, null)
        val transition = if (prev != null) {
            classifySamePackageTransition(
                sameTrack = sameTrack,
                prevFlushed = prev.flushedAsPlay,
                prevEverPlaying = prev.everObservedPlaying,
                prevLastEventAtMs = prev.lastEventAtMs,
                prevLastPositionMs = prev.lastPositionMs,
                newEventTimeMs = obs.eventTimeMs,
                newPositionMs = pos,
                newIsPlaying = isPlayingNow
            )
        } else {
            TransitionDecision.START_NEW
        }

        if (prev != null && transition == TransitionDecision.CONTINUE_EXISTING) {
            val delta = (obs.eventTimeMs - prev.lastEventAtMs).coerceIn(0L, MAX_DELTA_MS)
            if (prev.lastStateCode == PlaybackState.STATE_PLAYING && delta > 0L) {
                val capDur = prev.durationMs.takeIf { it > 0L } ?: 210_000L
                prev.activeDwellMs += minOf(delta, capDur)
            }
            if ((prev.lastStateCode == PlaybackState.STATE_PLAYING || isPlayingNow) && pos > prev.lastPositionMs) {
                val posDelta = pos - prev.lastPositionMs
                val maxPlausibleDelta = maxOf(delta + 5_000L, 10_000L)
                if (posDelta <= maxPlausibleDelta) {
                    prev.observedPositionProgressMs += posDelta
                }
            }
            if (isPlayingNow) {
                prev.everObservedPlaying = true
            }
            prev.measuredMs += SupportedPlayback.between(prev.measurement, obs)
            if (prev.measurement?.eventTimeMs?.let { obs.eventTimeMs >= it } != false) {
                prev.measurement = obs
            }
            if ((prev.artist.equals("Unknown Artist", ignoreCase = true) || prev.canonicalKey.endsWith("|")) &&
                !artist.equals("Unknown Artist", ignoreCase = true)
            ) {
                prev.canonicalKey = key
                prev.trackId = trackId
                prev.title = title
                prev.artist = artist
            }
            if (prev.album.isBlank() && !obs.trackAlbum.isNullOrBlank()) {
                prev.album = obs.trackAlbum.trim()
            }
            prev.lastEventAtMs = maxOf(prev.lastEventAtMs, obs.eventTimeMs)
            prev.lastPositionMs = pos
            prev.maxPositionMs = maxOf(prev.maxPositionMs, pos)
            if (dur > 0L) prev.durationMs = maxOf(prev.durationMs, dur)
            if (stateCode != null) prev.lastStateCode = stateCode

            val estimatedListened = verifiedListenedMs(prev)
            if (!prev.flushedAsPlay && qualifiesAsVerifiedPlay(estimatedListened, prev.durationMs)) {
                pendingFlushJobs.remove(pkg)?.cancel()
                prev.flushedAsPlay = true
                persistVerifiedSessionAsync(prev, isCompletion = false)
            } else if (!prev.flushedAsPlay) {
                if (prev.everObservedPlaying && prev.lastStateCode == PlaybackState.STATE_PLAYING) {
                    scheduleVerificationTimer(pkg, prev)
                } else {
                    pendingFlushJobs.remove(pkg)?.cancel()
                }
            } else if (prev.everObservedPlaying && estimatedListened > MIN_VERIFIED_PLAY_MS &&
                (!isPlayingNow || estimatedListened - prev.lastCheckpointMs >= 15_000L)) {
                prev.lastCheckpointMs = estimatedListened
                updateSessionDurationDeltaAsync(prev, estimatedListened)
            }
        } else {
            pendingFlushJobs.remove(pkg)?.cancel()
            if (prev != null) {
                val gap = (obs.eventTimeMs - prev.lastEventAtMs).coerceIn(0L, MAX_DELTA_MS)
                if (prev.lastStateCode == PlaybackState.STATE_PLAYING && gap > 0L) {
                    prev.activeDwellMs += minOf(gap, (prev.durationMs.takeIf { it > 0L } ?: 210_000L))
                }
                val estimatedListened = verifiedListenedMs(prev)
                val isQuickSkip = prev.everObservedPlaying &&
                    estimatedListened in 5_000L until MIN_VERIFIED_PLAY_MS &&
                    prev.durationMs >= 60_000L &&
                    (estimatedListened.toFloat() / prev.durationMs.toFloat()) < 0.18f
                if (!prev.flushedAsPlay && qualifiesAsVerifiedPlay(estimatedListened, prev.durationMs)) {
                    prev.flushedAsPlay = true
                    persistVerifiedSessionAsync(prev, isCompletion = true, wasSkipped = isQuickSkip)
                } else if (prev.flushedAsPlay && prev.everObservedPlaying && estimatedListened > MIN_VERIFIED_PLAY_MS) {
                    updateSessionDurationDeltaAsync(prev, estimatedListened)
                }
            }

            // Never seed activeDwellMs from frozen player position (pos) and never flush on a single
            // initial frame: a play must accumulate genuine active STATE_PLAYING listening time.
            val nextSession = ActiveSessionState(
                canonicalKey = key,
                trackId = trackId,
                title = title,
                artist = artist,
                album = obs.trackAlbum?.trim().orEmpty(),
                sourcePackage = pkg,
                startedAtMs = obs.eventTimeMs,
                lastEventAtMs = obs.eventTimeMs,
                initialPositionMs = pos,
                lastPositionMs = pos,
                maxPositionMs = pos,
                observedPositionProgressMs = 0L,
                durationMs = dur,
                activeDwellMs = 0L,
                everObservedPlaying = isPlayingNow,
                lastStateCode = stateCode,
                flushedAsPlay = false,
                isExplicitReplay = transition == TransitionDecision.START_EXPLICIT_REPLAY,
                measurement = obs
            )
            activeByPackage[pkg] = nextSession
            if (isPlayingNow) {
                scheduleVerificationTimer(pkg, nextSession)
            }
        }
    }

    /**
     * Records a direct verified play from TuneMind's built-in engine (local file, Audius stream, or preview).
     */
    fun recordDirectPlay(
        title: String,
        artist: String,
        album: String?,
        sourcePackage: String,
        listenedMs: Long,
        durationMs: Long
    ) {
        if (AgentSettingsStore.isPrivateSessionEnabled(appContext)) return
        val cleanTitle = title.trim().takeIf { it.isNotBlank() } ?: return
        val cleanArtist = artist.trim().ifBlank { "Unknown Artist" }
        if (MediaAdvertisementFilter.matches(cleanTitle, cleanArtist, sourcePackage)) return
        val key = TrackIdentityResolver.buildNormalizedMatchKey(cleanTitle, cleanArtist)
        val session = ActiveSessionState(
            canonicalKey = key,
            trackId = TrackIdentityResolver.buildDeterministicTrackId(cleanTitle, cleanArtist),
            title = cleanTitle,
            artist = cleanArtist,
            album = album?.trim().orEmpty(),
            sourcePackage = sourcePackage.ifBlank { "com.tunemind.app" },
            startedAtMs = System.currentTimeMillis() - listenedMs.coerceAtLeast(1_000L),
            lastEventAtMs = System.currentTimeMillis(),
            initialPositionMs = 0L,
            lastPositionMs = listenedMs,
            maxPositionMs = listenedMs,
            observedPositionProgressMs = listenedMs,
            durationMs = durationMs.coerceAtLeast(listenedMs),
            activeDwellMs = listenedMs,
            everObservedPlaying = true,
            lastStateCode = PlaybackState.STATE_PLAYING,
            flushedAsPlay = true
        )
        persistVerifiedSessionAsync(session, isCompletion = true)
    }

    /**
     * One-time backfill when upgrading to Room v18 so historical cross-app OS observations already in
     * `event_queue` seed `cross_app_track_library` & `cross_app_play_log` cleanly.
     */
    fun backfillFromObservationsIfEmpty(observations: List<PlaybackObservation>) {
        if (backfillChecked || observations.isEmpty()) return
        backfillChecked = true
        scope.launch {
            runCatching {
                val existingCount = dao.getTotalLibraryTrackCount()
                if (existingCount > 0) return@launch
                val snapshot = ListeningPlayDeduplicator.buildSnapshot(
                    rawObservations = observations,
                    crossAppTracks = emptyList(),
                    crossAppLogs = emptyList(),
                    nowPlayingTitle = null,
                    nowPlayingArtist = null,
                    nowPlayingSourcePkg = null,
                    isMusicPlayingNow = false,
                    mergeDuplicatePlays = true
                )
                for (ev in snapshot.cleanPlayHistory.sortedBy { it.playedAtMs }) {
                    val key = TrackIdentityResolver.buildNormalizedMatchKey(ev.title, ev.artist)
                    val pkg = ev.sourcePackage.ifBlank { "unknown_player" }
                    val appName = ListeningPlayDeduplicator.resolveAppDisplayName(pkg)
                    dao.insertPlayLog(
                        CrossAppPlayLogEntity(
                            playLogId = ev.playId.ifBlank { UUID.randomUUID().toString() },
                            canonicalTrackKey = key,
                            trackId = ev.trackId,
                            title = ev.title,
                            artist = ev.artist,
                            album = ev.album.orEmpty(),
                            sourcePackage = pkg,
                            sourceAppName = appName,
                            playedAtMs = ev.playedAtMs,
                            listenedMs = ev.listenedMs,
                            trackDurationMs = ev.durationMs,
                            completionRatio = if (ev.durationMs > 0L) (ev.listenedMs.toFloat() / ev.durationMs).coerceIn(0f, 1f) else 1f,
                            wasSkipped = false,
                            syncedToCloud = false
                        )
                    )
                    upsertLibraryMergeSync(
                        key = key,
                        trackId = ev.trackId,
                        title = ev.title,
                        artist = ev.artist,
                        album = ev.album.orEmpty(),
                        sourcePackage = pkg,
                        durationMs = ev.durationMs,
                        listenedMs = ev.listenedMs,
                        playedAtMs = ev.playedAtMs,
                        incrementPlayCount = true
                    )
                }
                if (snapshot.unifiedTracks.isNotEmpty()) {
                    visualRepo.enqueueVisualEnrichment(snapshot.unifiedTracks.map { it.title to it.artist })
                }
                Log.i(TAG, "Backfilled ${snapshot.unifiedTracks.size} permanent cross-app tracks from OS observations.")
            }
        }
    }

    private fun verifiedListenedMs(session: ActiveSessionState): Long {
        if (!session.everObservedPlaying) return 0L
        return maxOf(session.activeDwellMs, session.observedPositionProgressMs, session.measuredMs)
    }

    private fun qualifiesAsVerifiedPlay(listenedMs: Long, durationMs: Long): Boolean {
        if (listenedMs >= MIN_VERIFIED_PLAY_MS) return true
        if (durationMs in 5_000L..40_000L && listenedMs >= durationMs / 2L) return true
        return false
    }

    private fun persistVerifiedSessionAsync(
        session: ActiveSessionState,
        isCompletion: Boolean,
        wasSkipped: Boolean = false
    ) {
        if (!session.everObservedPlaying) return
        val nowMs = System.currentTimeMillis()
        val dedupeLookupKey = "${session.sourcePackage}::${session.canonicalKey}"
        val anyLookupKey = TrackIdentityResolver.normalizedTitleOnly(session.title)
        val prevCountedAt = lastCountedPlayAtByKey[dedupeLookupKey] ?: 0L
        val prevAnyPkgAt = lastAnyPkgPlayAtByKey[anyLookupKey] ?: 0L
        val minSamePkgGap = if (session.isExplicitReplay) MIN_EXPLICIT_REPLAY_GAP_MS else MERGE_WINDOW_MS
        val inMemoryAllowsIncrement = (nowMs - prevCountedAt) > minSamePkgGap &&
            (nowMs - prevAnyPkgAt) > CROSS_PKG_MIRROR_WINDOW_MS

        val listenedMs = verifiedListenedMs(session).coerceAtLeast(MIN_VERIFIED_PLAY_MS)
        val durMs = session.durationMs.takeIf { it > 0L } ?: maxOf(listenedMs, 195_000L)
        val appName = ListeningPlayDeduplicator.resolveAppDisplayName(session.sourcePackage)
        val identity = TrackIdentityResolver.resolveCanonicalIdentity(
            trackId = session.trackId,
            title = session.title,
            artist = session.artist,
            album = session.album
        )

        val recordingDao = dao
        val onSaved = if (inMemoryAllowsIncrement) com.tunemind.app.ProductAnalytics.onPlaySaved(appContext) else null
        scope.launch {
            runCatching {
                // Persistent DB dedupe guard across process restarts: prevents resuming a paused
                // song after TuneMind restarts from double-counting as a brand-new play.
                var shouldIncrementCount = inMemoryAllowsIncrement
                if (shouldIncrementCount) {
                    val recentLogs = recordingDao.getPlayLogsOnce(limit = 8)
                    val latestAny = recentLogs.firstOrNull()
                    val latestSameTrack = recentLogs.firstOrNull {
                        it.canonicalTrackKey == session.canonicalKey && it.sourcePackage == session.sourcePackage
                    }
                    if (latestSameTrack != null) {
                        val gapFromLatestMs = kotlin.math.abs(session.startedAtMs - latestSameTrack.playedAtMs)
                        val isWithinMergeWindow = !session.isExplicitReplay && gapFromLatestMs <= MERGE_WINDOW_MS
                        val isMidTrackResumeAfterRestart = !session.isExplicitReplay &&
                            session.initialPositionMs >= 25_000L &&
                            latestAny?.playLogId == latestSameTrack.playLogId &&
                            gapFromLatestMs <= RESUME_DEDUPE_WINDOW_MS
                        if (isWithinMergeWindow || isMidTrackResumeAfterRestart) {
                            shouldIncrementCount = false
                            // Add only the newly observed interval, never time during downtime.
                            if (isMidTrackResumeAfterRestart && latestSameTrack.importBatchId == null &&
                                !latestSameTrack.playLogId.startsWith("sp_recent_")) {
                                val point = ResumePoint(latestSameTrack.playLogId, latestSameTrack.listenedMs,
                                    latestSameTrack.measuredPlaybackMs ?: 0L)
                                session.resumePoint = point
                                recordingDao.checkpoint(point.id, point.listened + listenedMs,
                                    point.measured + session.measuredMs, session.lastEventAtMs)
                            }
                        }
                    }
                }

                if (shouldIncrementCount) {
                    lastCountedPlayAtByKey[dedupeLookupKey] = nowMs
                    if (anyLookupKey.isNotBlank()) {
                        lastAnyPkgPlayAtByKey[anyLookupKey] = nowMs
                    }
                    recordingDao.insertPlayLog(
                        CrossAppPlayLogEntity(
                            playLogId = session.playLogId,
                            canonicalTrackKey = session.canonicalKey,
                            trackId = identity.trackId,
                            recordingId = identity.recordingId,
                            title = session.title,
                            artist = session.artist,
                            album = session.album,
                            sourcePackage = session.sourcePackage,
                            sourceAppName = appName,
                            playedAtMs = session.startedAtMs,
                            listenedMs = minOf(listenedMs, durMs),
                            trackDurationMs = durMs,
                            completionRatio = (minOf(listenedMs, durMs).toFloat() / durMs.toFloat()).coerceIn(0f, 1f),
                            wasSkipped = wasSkipped,
                            syncedToCloud = false,
                            measuredPlaybackMs = session.measuredMs.takeIf { it > 0 }
                        )
                    )
                    // Room succeeded. Optional artwork, library and sync work must not gate activation.
                    onSaved?.invoke()
                }

                upsertLibraryMergeSync(
                    key = session.canonicalKey,
                    trackId = identity.trackId,
                    recordingId = identity.recordingId,
                    recordingVersion = identity.recordingVersion.wireValue,
                    title = session.title,
                    artist = session.artist,
                    album = session.album,
                    sourcePackage = session.sourcePackage,
                    durationMs = durMs,
                    listenedMs = minOf(listenedMs, durMs),
                    playedAtMs = session.startedAtMs,
                    incrementPlayCount = shouldIncrementCount
                )

                persistRecordingIdentityGraph(identity, session.album, durMs, session.sourcePackage, session.startedAtMs)
                runCatching { com.tunemind.app.widget.TuneMindWidgetUpdater.requestThrottledRefresh(appContext) }

                visualRepo.enqueueVisualEnrichment(listOf(session.title to session.artist))
                com.tunemind.app.domain.mpe.OnDeviceMpeExtractor.enqueueIfLocalAudioMatches(
                    context = appContext,
                    title = session.title,
                    artist = session.artist,
                    trackId = session.trackId
                )
                if (shouldIncrementCount) {
                    com.tunemind.app.data.supabase.SupabaseIntelligenceSyncManager
                        .triggerRelationalTrackCardsSyncAsync(appContext)
                }
                Log.i(TAG, "Library update ($appName) newPlay=$shouldIncrementCount resumed=${session.resumePoint != null} completion=$isCompletion")
            }.onFailure { err ->
                Log.w(TAG, "CrossAppPlayRecorder persist warning: ${err.message}")
            }
        }
    }

    private fun updateSessionDurationDeltaAsync(session: ActiveSessionState, totalListenedMs: Long) {
        val recordingDao = dao
        val measuredMs = session.measuredMs
        scope.launch {
            runCatching {
                val point = session.resumePoint
                recordingDao.checkpoint(point?.id ?: session.playLogId,
                    totalListenedMs + (point?.listened ?: 0L),
                    measuredMs + (point?.measured ?: 0L), session.lastEventAtMs)
            }.onFailure {
                com.tunemind.app.domain.health.ListeningPipelineDiagnostics.recordLocalWriteFailure()
                Log.w(TAG, "Could not checkpoint playback", it)
            }
        }
    }

    private suspend fun persistRecordingIdentityGraph(
        identity: com.tunemind.app.domain.model.CanonicalTrackIdentity,
        album: String,
        durationMs: Long,
        sourcePackage: String,
        observedAtMs: Long
    ) {
        val nowMs = System.currentTimeMillis()
        val existingRec = dao.getRecordingIdentity(identity.recordingId)
        dao.upsertRecordingIdentity(
            RecordingIdentityEntity(
                recordingId = identity.recordingId,
                canonicalTitle = identity.canonicalTitle.ifBlank { existingRec?.canonicalTitle ?: "Unknown Track" },
                primaryArtistName = identity.primaryArtistName.ifBlank { existingRec?.primaryArtistName ?: "Unknown Artist" },
                albumName = existingRec?.albumName ?: album.takeIf { it.isNotBlank() },
                durationMs = maxOf(durationMs, existingRec?.durationMs ?: 0L),
                artworkReference = existingRec?.artworkReference,
                recordingVersion = identity.recordingVersion.wireValue,
                versionQualifier = identity.versionQualifier,
                versionAwareKey = identity.versionAwareKey,
                isrc = existingRec?.isrc,
                identityConfidence = maxOf(identity.identityConfidence, existingRec?.identityConfidence ?: 0.0),
                identityStatus = identity.identityStatus.wireValue,
                createdAtMs = existingRec?.createdAtMs ?: observedAtMs,
                updatedAtMs = nowMs
            )
        )

        val platform = TrackIdentityResolver.normalizePlatform(sourcePackage)
        if (platform != "unknown") {
            val extId = identity.spotifyUri?.let { TrackIdentityResolver.extractSpotifyBase62Id(it) }
                ?: identity.trackId.takeIf { !it.startsWith("trk:") && !TrackIdentityResolver.isTmRecordingId(it) }
            val platId = "tm_plat_" + identity.recordingId.removePrefix("tm_recording_").take(12) + "_" + platform
            val existingPlat = dao.getPlatformIdentitiesForRecording(identity.recordingId)
                .firstOrNull { it.platform == platform && it.externalTrackId == extId }
            dao.upsertRecordingPlatformIdentity(
                RecordingPlatformIdentityEntity(
                    platformIdentityId = existingPlat?.platformIdentityId ?: platId,
                    recordingId = identity.recordingId,
                    platform = platform,
                    externalTrackId = extId,
                    sourcePackage = sourcePackage,
                    matchingMethod = if (extId != null) "external_id" else "strict_metadata",
                    matchingConfidence = if (extId != null) 0.93 else identity.identityConfidence,
                    verificationStatus = if (extId != null || identity.identityConfidence >= 0.88) "verified" else "provisional",
                    firstObservedAtMs = existingPlat?.firstObservedAtMs ?: observedAtMs,
                    lastObservedAtMs = maxOf(observedAtMs, existingPlat?.lastObservedAtMs ?: observedAtMs)
                )
            )
        }
    }

    private suspend fun upsertLibraryMergeSync(
        key: String,
        trackId: String,
        recordingId: String = "",
        recordingVersion: String = "studio",
        title: String,
        artist: String,
        album: String,
        sourcePackage: String,
        durationMs: Long,
        listenedMs: Long,
        playedAtMs: Long,
        incrementPlayCount: Boolean
    ) {
        val resolvedRecId = recordingId.ifBlank {
            TrackIdentityResolver.resolveCanonicalRecordingId(trackId = trackId, title = title, artist = artist, album = album)
        }
        val existing = dao.getTrackByKey(key)
        val mergedPackages = buildSet {
            existing?.sourcePackagesCsv?.split(",")?.map { it.trim() }?.filter { it.isNotBlank() }?.let { addAll(it) }
            add(sourcePackage)
        }.sorted().joinToString(",")

        val nowMs = System.currentTimeMillis()
        val updated = if (existing == null) {
            CrossAppTrackEntity(
                canonicalTrackKey = key,
                trackId = trackId,
                recordingId = resolvedRecId,
                recordingVersion = recordingVersion,
                title = title,
                artist = artist,
                album = album,
                genre = "Music",
                durationMs = durationMs,
                primarySourcePackage = sourcePackage,
                sourcePackagesCsv = mergedPackages,
                playCount = if (incrementPlayCount) 1 else 0,
                totalListenedMs = listenedMs,
                firstPlayedAtMs = playedAtMs,
                lastPlayedAtMs = playedAtMs,
                isLiked = false,
                isInVault = false,
                updatedAtMs = nowMs
            )
        } else {
            val shouldUpgradeArtist = existing.artist.equals("Unknown Artist", ignoreCase = true) &&
                !artist.equals("Unknown Artist", ignoreCase = true)
            existing.copy(
                recordingId = existing.recordingId.ifBlank { resolvedRecId },
                recordingVersion = recordingVersion.ifBlank { existing.recordingVersion },
                title = if (shouldUpgradeArtist) title else existing.title,
                artist = if (shouldUpgradeArtist) artist else existing.artist,
                album = existing.album.ifBlank { album },
                durationMs = maxOf(existing.durationMs, durationMs),
                primarySourcePackage = sourcePackage,
                sourcePackagesCsv = mergedPackages,
                playCount = existing.playCount + if (incrementPlayCount) 1 else 0,
                totalListenedMs = existing.totalListenedMs + if (incrementPlayCount) listenedMs else 0L,
                firstPlayedAtMs = minOf(existing.firstPlayedAtMs.takeIf { it > 0L } ?: playedAtMs, playedAtMs),
                lastPlayedAtMs = maxOf(existing.lastPlayedAtMs, playedAtMs),
                updatedAtMs = nowMs
            )
        }
        dao.upsertLibraryTrack(updated)
    }

    internal enum class TransitionDecision {
        CONTINUE_EXISTING,
        START_NEW,
        START_EXPLICIT_REPLAY
    }

    companion object {
        private const val TAG = "CrossAppPlayRecorder"
        internal const val MERGE_WINDOW_MS = 240_000L // 4 minutes same-track session collapse
        internal const val RESUME_DEDUPE_WINDOW_MS = 30 * 60_000L // 30 minutes pause-resume dedupe across restarts
        internal const val MIN_EXPLICIT_REPLAY_GAP_MS = 30_000L
        private const val CROSS_PKG_MIRROR_WINDOW_MS = 90_000L // Prevent simultaneous cross-controller mirror duplicates
        internal const val MIN_VERIFIED_PLAY_MS = 15_000L
        private const val MAX_DELTA_MS = 300_000L

        internal fun classifySamePackageTransition(
            sameTrack: Boolean,
            prevFlushed: Boolean,
            prevEverPlaying: Boolean,
            prevLastEventAtMs: Long,
            prevLastPositionMs: Long,
            newEventTimeMs: Long,
            newPositionMs: Long,
            newIsPlaying: Boolean
        ): TransitionDecision {
            if (!sameTrack) return TransitionDecision.START_NEW
            val gapMs = (newEventTimeMs - prevLastEventAtMs).coerceAtLeast(0L)
            val isPositionRestart = newIsPlaying &&
                prevEverPlaying &&
                prevLastPositionMs >= 20_000L &&
                newPositionMs <= 15_000L &&
                (prevLastPositionMs - newPositionMs) >= 15_000L
            val isLongGapFreshStart = newIsPlaying &&
                prevEverPlaying &&
                gapMs > MERGE_WINDOW_MS &&
                newPositionMs <= 15_000L
            if (prevFlushed && (isPositionRestart || isLongGapFreshStart)) {
                return TransitionDecision.START_EXPLICIT_REPLAY
            }
            // If paused/stopped/idle on the same track, or resuming near/after where it paused,
            // ALWAYS continue the existing session rather than creating a phantom play.
            val isSameTrackPauseOrResume = gapMs <= MERGE_WINDOW_MS ||
                !newIsPlaying ||
                newPositionMs >= (prevLastPositionMs - 5_000L).coerceAtLeast(15_000L)
            return if (isSameTrackPauseOrResume) {
                TransitionDecision.CONTINUE_EXISTING
            } else {
                TransitionDecision.START_NEW
            }
        }

        @Volatile
        private var INSTANCE: CrossAppPlayRecorder? = null

        fun getInstance(context: Context): CrossAppPlayRecorder {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: CrossAppPlayRecorder(context.applicationContext).also { INSTANCE = it }
            }
        }

        fun resolveFriendlyPlayerName(pkg: String): String {
            return ListeningPlayDeduplicator.resolveAppDisplayName(pkg)
        }
    }
}
