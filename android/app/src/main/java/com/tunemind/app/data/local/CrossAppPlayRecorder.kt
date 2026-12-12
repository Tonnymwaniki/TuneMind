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

    private data class ActiveSessionState(
        var canonicalKey: String,
        var trackId: String,
        var title: String,
        var artist: String,
        var album: String,
        val sourcePackage: String,
        val startedAtMs: Long,
        var lastEventAtMs: Long,
        var maxPositionMs: Long,
        var durationMs: Long,
        var activeDwellMs: Long,
        var lastStateCode: Int?,
        var flushedAsPlay: Boolean = false,
        val playLogId: String = UUID.randomUUID().toString(),
        var measurement: PlaybackObservation? = null,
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

    fun onLiveSnapshotHeartbeat(snap: ActivePlaybackSnapshot) {
        if (!snap.isPlaying || snap.isAdvertisement || MediaAdvertisementFilter.matches(snap.title, snap.artist, snap.packageName)) return
        val cleanTitle = snap.title.trim().takeIf { it.isNotEmpty() } ?: return
        val pkg = snap.packageName.trim().takeIf { it.isNotEmpty() } ?: "unknown_player"
        val cleanArtist = snap.artist.trim().ifBlank { "Unknown Artist" }
        if (ListeningPlayDeduplicator.isExcludedBrowserOrWeb(pkg, cleanTitle, cleanArtist)) return
        val nowMs = System.currentTimeMillis()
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
                playbackStateCode = snap.playbackStateCode,
                positionMs = snap.positionMs,
                positionUpdateElapsedRealtimeMs = snap.updatedAtElapsedMs,
                durationMs = snap.durationMs
            )
        )
    }

    private fun scheduleVerificationTimer(pkg: String, session: ActiveSessionState) {
        pendingFlushJobs.remove(pkg)?.cancel()
        if (session.flushedAsPlay) return
        val isPlayingState = session.lastStateCode == null || session.lastStateCode == PlaybackState.STATE_PLAYING
        if (!isPlayingState) return
        val remainingMs = (MIN_VERIFIED_PLAY_MS - maxOf(session.activeDwellMs, session.maxPositionMs))
            .coerceIn(750L, MIN_VERIFIED_PLAY_MS + 500L)
        pendingFlushJobs[pkg] = scope.launch {
            delay(remainingMs + 400L)
            val current = activeByPackage[pkg] ?: return@launch
            if (current !== session || current.flushedAsPlay) return@launch
            val stillPlaying = current.lastStateCode == null || current.lastStateCode == PlaybackState.STATE_PLAYING
            if (!stillPlaying) return@launch
            val nowMs = System.currentTimeMillis()
            val extra = (nowMs - current.lastEventAtMs).coerceIn(0L, MAX_DELTA_MS)
            current.activeDwellMs += extra
            current.lastEventAtMs = nowMs
            val estimatedListened = maxOf(current.activeDwellMs, current.maxPositionMs)
            if (qualifiesAsVerifiedPlay(estimatedListened, current.durationMs)) {
                current.flushedAsPlay = true
                persistVerifiedSessionAsync(current, isCompletion = false)
            }
        }
    }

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
        val listened = maxOf(stopped.activeDwellMs, stopped.maxPositionMs)
        if (!stopped.flushedAsPlay && qualifiesAsVerifiedPlay(listened, stopped.durationMs)) {
            stopped.flushedAsPlay = true
            persistVerifiedSessionAsync(stopped, isCompletion = false)
        } else if (stopped.flushedAsPlay && listened > 8_000L) {
            updateSessionDurationDeltaAsync(stopped, listened)
        }
    }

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
                val estimatedListened = maxOf(stopped.activeDwellMs, stopped.maxPositionMs)
                if (!stopped.flushedAsPlay && qualifiesAsVerifiedPlay(estimatedListened, stopped.durationMs)) {
                    stopped.flushedAsPlay = true
                    persistVerifiedSessionAsync(stopped, isCompletion = true)
                } else if (stopped.flushedAsPlay && estimatedListened > 8_000L) {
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

        val prev = activeByPackage[pkg]
        if (prev != null &&
            ListeningPlayDeduplicator.isSameTrack(prev.title, prev.artist, null, title, artist, null) &&
            (obs.eventTimeMs - prev.lastEventAtMs) <= MERGE_WINDOW_MS
        ) {
            val delta = (obs.eventTimeMs - prev.lastEventAtMs).coerceIn(0L, MAX_DELTA_MS)
            val wasPlaying = prev.lastStateCode == PlaybackState.STATE_PLAYING ||
                (prev.lastStateCode == null && (stateCode == PlaybackState.STATE_PLAYING || pos > prev.maxPositionMs))
            if (wasPlaying && delta > 0L) {
                prev.activeDwellMs += delta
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
            prev.maxPositionMs = maxOf(prev.maxPositionMs, pos)
            if (dur > 0L) prev.durationMs = maxOf(prev.durationMs, dur)
            if (stateCode != null) prev.lastStateCode = stateCode

            val estimatedListened = maxOf(prev.activeDwellMs, prev.maxPositionMs)
            if (!prev.flushedAsPlay && qualifiesAsVerifiedPlay(estimatedListened, prev.durationMs)) {
                pendingFlushJobs.remove(pkg)?.cancel()
                prev.flushedAsPlay = true
                persistVerifiedSessionAsync(prev, isCompletion = false)
            } else if (!prev.flushedAsPlay) {
                if (prev.lastStateCode == null || prev.lastStateCode == PlaybackState.STATE_PLAYING) {
                    scheduleVerificationTimer(pkg, prev)
                } else {
                    pendingFlushJobs.remove(pkg)?.cancel()
                }
            } else if (estimatedListened > 8_000L) {
                updateSessionDurationDeltaAsync(prev, estimatedListened)
            }
        } else {
            pendingFlushJobs.remove(pkg)?.cancel()
            if (prev != null) {
                val gap = (obs.eventTimeMs - prev.lastEventAtMs).coerceIn(0L, MAX_DELTA_MS)
                if (prev.lastStateCode == PlaybackState.STATE_PLAYING && gap > 0L) {
                    prev.activeDwellMs += minOf(gap, (prev.durationMs.takeIf { it > 0L } ?: 210_000L))
                }
                val estimatedListened = maxOf(prev.activeDwellMs, prev.maxPositionMs)
                val isQuickSkip = prev.lastStateCode == PlaybackState.STATE_PLAYING &&
                    estimatedListened in 5_000L..19_999L &&
                    prev.durationMs >= 60_000L &&
                    (estimatedListened.toFloat() / prev.durationMs.toFloat()) < 0.18f
                if (!prev.flushedAsPlay && qualifiesAsVerifiedPlay(estimatedListened, prev.durationMs)) {
                    prev.flushedAsPlay = true
                    persistVerifiedSessionAsync(prev, isCompletion = true, wasSkipped = isQuickSkip)
                } else if (prev.flushedAsPlay && estimatedListened > 8_000L) {
                    updateSessionDurationDeltaAsync(prev, estimatedListened)
                }
            }

            val nextSession = ActiveSessionState(
                canonicalKey = key,
                trackId = trackId,
                title = title,
                artist = artist,
                album = obs.trackAlbum?.trim().orEmpty(),
                sourcePackage = pkg,
                startedAtMs = obs.eventTimeMs,
                lastEventAtMs = obs.eventTimeMs,
                maxPositionMs = pos,
                durationMs = dur,
                activeDwellMs = pos.coerceAtMost(MIN_VERIFIED_PLAY_MS),
                lastStateCode = stateCode,
                flushedAsPlay = false,
                measurement = obs
            )
            activeByPackage[pkg] = nextSession
            if (qualifiesAsVerifiedPlay(maxOf(nextSession.activeDwellMs, nextSession.maxPositionMs), nextSession.durationMs)) {
                nextSession.flushedAsPlay = true
                persistVerifiedSessionAsync(nextSession, isCompletion = false)
            } else {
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
            maxPositionMs = listenedMs,
            durationMs = durationMs.coerceAtLeast(listenedMs),
            activeDwellMs = listenedMs,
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
        val nowMs = System.currentTimeMillis()
        val dedupeLookupKey = "${session.sourcePackage}::${session.canonicalKey}"
        val anyLookupKey = TrackIdentityResolver.normalizedTitleOnly(session.title)
        val prevCountedAt = lastCountedPlayAtByKey[dedupeLookupKey] ?: 0L
        val prevAnyPkgAt = lastAnyPkgPlayAtByKey[anyLookupKey] ?: 0L
        val shouldIncrementCount = (nowMs - prevCountedAt) > MERGE_WINDOW_MS &&
            (nowMs - prevAnyPkgAt) > CROSS_PKG_MIRROR_WINDOW_MS
        if (shouldIncrementCount) {
            lastCountedPlayAtByKey[dedupeLookupKey] = nowMs
            if (anyLookupKey.isNotBlank()) {
                lastAnyPkgPlayAtByKey[anyLookupKey] = nowMs
            }
        }

        val listenedMs = maxOf(session.activeDwellMs, session.maxPositionMs).coerceAtLeast(MIN_VERIFIED_PLAY_MS)
        val durMs = session.durationMs.takeIf { it > 0L } ?: maxOf(listenedMs, 195_000L)
        val appName = ListeningPlayDeduplicator.resolveAppDisplayName(session.sourcePackage)
        val identity = TrackIdentityResolver.resolveCanonicalIdentity(
            trackId = session.trackId,
            title = session.title,
            artist = session.artist,
            album = session.album
        )

        val recordingDao = dao
        scope.launch {
            runCatching {
                if (shouldIncrementCount) {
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
                Log.i(TAG, "✅ Permanent library recorded '$session.title' (${appName}) [completion=$isCompletion]")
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
                if (measuredMs > 0) recordingDao.updateMeasuredPlayback(session.playLogId, measuredMs)
                val existing = recordingDao.getTrackByKey(session.canonicalKey) ?: return@launch
                recordingDao.upsertLibraryTrack(
                    existing.copy(
                        totalListenedMs = maxOf(existing.totalListenedMs, totalListenedMs),
                        lastPlayedAtMs = maxOf(existing.lastPlayedAtMs, session.lastEventAtMs),
                        updatedAtMs = System.currentTimeMillis()
                    )
                )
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

    companion object {
        private const val TAG = "CrossAppPlayRecorder"
        private const val MERGE_WINDOW_MS = 210_000L // 3.5 minutes same-track session collapse
        private const val CROSS_PKG_MIRROR_WINDOW_MS = 90_000L // Prevent simultaneous cross-controller mirror duplicates
        private const val MIN_VERIFIED_PLAY_MS = 5_000L
        private const val MAX_DELTA_MS = 300_000L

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
