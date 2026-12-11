package com.tunemind.app.domain.wrap

import android.content.Context
import com.tunemind.app.data.auth.TuneMindAuthSessionManager
import com.tunemind.app.data.local.TuneMindDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.ZoneId
import java.util.UUID

data class LoadedWrapSnapshot(
    val entity: WrapSnapshotEntity,
    val payload: WrapSnapshotPayload,
)

/**
 * Applies user-configured share privacy redaction before local image export or public publishing.
 */
object WrapPrivacyRedactor {
    fun redactCards(
        cards: List<WrapCard>,
        config: WrapSharePrivacyConfig,
    ): List<WrapCard> {
        val hiddenSongsNorm = config.hiddenSongs.map { it.trim().lowercase() }.filter { it.isNotBlank() }.toSet()
        val hiddenArtistsNorm = config.hiddenArtists.map { it.trim().lowercase() }.filter { it.isNotBlank() }.toSet()

        return cards.mapNotNull { card ->
            if (config.hideListeningTimes && card.containsClockTime) return@mapNotNull null
            if (config.hidePlatformNames && card.category == WrapCardCategory.CROSS_PLATFORM) return@mapNotNull null
            if (card.songTitleRef != null && card.songTitleRef.trim().lowercase() in hiddenSongsNorm) return@mapNotNull null
            if (card.artistNameRef != null && card.artistNameRef.trim().lowercase() in hiddenArtistsNorm) return@mapNotNull null

            val filteredItems = card.items.filterNot { item ->
                val lbl = item.label.trim().lowercase()
                val sub = item.sublabel.trim().lowercase()
                hiddenSongsNorm.any { lbl.contains(it) } ||
                    hiddenArtistsNorm.any { lbl.contains(it) || sub.contains(it) }
            }.map { item ->
                var value = item.value
                var sub = item.sublabel
                if (config.hideListeningDuration) {
                    value = value.replace(Regex("""\b\d+(\.\d+)?\s*(min|m|hrs?|hours?)\b""", RegexOption.IGNORE_CASE), "••")
                    sub = sub.replace(Regex("""\b\d+(\.\d+)?\s*(min|m|hrs?|hours?)\b""", RegexOption.IGNORE_CASE), "")
                        .trim(' ', '·')
                }
                if (config.hidePlatformNames && card.category == WrapCardCategory.CROSS_PLATFORM) {
                    sub = ""
                }
                item.copy(value = value, sublabel = sub)
            }

            var heroVal = card.heroValue
            var heroUnit = card.heroUnit
            var narrative = card.narrative
            if (config.hideListeningDuration && card.containsDuration) {
                heroVal = "••"
                heroUnit = "hidden"
                narrative = narrative.replace(Regex("""\b\d+(\.\d+)?\s*(minutes?|mins?|hours?|hrs?|m)\b""", RegexOption.IGNORE_CASE), "private duration")
            }
            if (config.hidePlatformNames && card.platformNameRef != null) {
                narrative = narrative.replace(card.platformNameRef, "your music apps", ignoreCase = true)
                heroUnit = heroUnit.replace(card.platformNameRef, "music apps", ignoreCase = true)
            }

            card.copy(
                heroValue = heroVal,
                heroUnit = heroUnit,
                narrative = narrative,
                items = filteredItems,
            )
        }
    }
}

class WrapRepository(private val context: Context) {
    private val appContext = context.applicationContext
    private val db: TuneMindDatabase get() = TuneMindDatabase.getInstance(appContext)

    private fun resolveUserId(): String {
        val raw = runCatching {
            TuneMindAuthSessionManager.getInstance(appContext).sessionFlow.value.userId
        }.getOrNull()
        return raw?.takeIf { it.isNotBlank() } ?: "local_device_user"
    }

    suspend fun getOrGenerateWrap(
        period: WrapPeriod,
        forceRegenerate: Boolean = false,
    ): LoadedWrapSnapshot? = withContext(Dispatchers.IO) {
        val userId = resolveUserId()
        val dao = db.wrapSnapshotDao()

        val isLiveOrMutablePeriod =
            period.periodKey.startsWith("sunday:live:") || period.type == WrapPeriodType.MINI
        val liveCacheTtlMs = 2L * 60_000L

        if (!forceRegenerate) {
            val existing = dao.findByKey(userId, period.type.wireValue, period.periodKey)
            if (existing != null) {
                val parsed = WrapSnapshotPayload.fromJson(existing.payloadJson)
                val isStaleLive = isLiveOrMutablePeriod && (System.currentTimeMillis() - existing.generatedAtMs > liveCacheTtlMs)
                val isOutdatedCatalog = existing.templateVersion < WrapCardRegistry.CATALOG_VERSION
                if (parsed != null && parsed.cards.isNotEmpty() && !isStaleLive && !isOutdatedCatalog) {
                    return@withContext LoadedWrapSnapshot(existing, parsed)
                }
            }
        }

        val crossDao = db.crossAppLibraryDao()
        val vaultDao = db.dopamineVaultDao()

        val rawLogs = crossDao.getPlayLogsOnce(limit = 25_000)
        val libraryTracks = crossDao.getAllLibraryTracksOnce()
        val genreByKey = libraryTracks.associate { it.canonicalTrackKey to it.genre.orEmpty() }
        val titleByRecId = libraryTracks
            .filter { it.recordingId.isNotBlank() }
            .associate { it.recordingId to (it.title to it.artist) }

        val playRecords = rawLogs.map { log ->
            val key = log.recordingId.takeIf { it.isNotBlank() } ?: log.canonicalTrackKey
            WrapPlayRecord(
                playId = log.playLogId,
                canonicalSongKey = key,
                title = log.title,
                artist = log.artist,
                album = log.album,
                genre = genreByKey[log.canonicalTrackKey].orEmpty(),
                sourcePackage = log.sourcePackage,
                sourceAppName = log.sourceAppName,
                playedAtMs = log.playedAtMs,
                listenedMs = log.listenedMs,
                measuredPlaybackMs = log.measuredPlaybackMs,
                trackDurationMs = log.trackDurationMs,
                completionRatio = log.completionRatio,
                wasSkipped = log.wasSkipped,
            )
        }

        val vaultStates = runCatching { vaultDao.getStatesForUserSnapshot(userId) }.getOrDefault(emptyList()).map { st ->
            val fallbackMeta = titleByRecId[st.recordingId]
            WrapVaultStateRecord(
                recordingId = st.recordingId,
                canonicalSongKey = st.recordingId,
                title = st.title.ifBlank { fallbackMeta?.first ?: "Track" },
                artist = st.artist.ifBlank { fallbackMeta?.second ?: "Unknown Artist" },
                currentState = st.currentState,
                freshnessScore = st.freshnessScore,
                exposureLoad = st.exposureLoad.toDouble(),
                recoveryProgress = st.recoveryProgress.toDouble(),
                enteredCurrentStateAtMs = st.enteredCurrentStateAtMs,
                lastPlayedAtMs = st.lastPlayedAtMs,
            )
        }

        val vaultTransitions = runCatching {
            vaultDao.getTransitionsInWindow(userId, period.startMs, period.endMs, limit = 500)
        }.getOrDefault(emptyList()).map { tr ->
            val fallbackMeta = titleByRecId[tr.recordingId]
            WrapVaultTransitionRecord(
                recordingId = tr.recordingId,
                canonicalSongKey = tr.recordingId,
                title = tr.title.ifBlank { fallbackMeta?.first ?: "Track" },
                artist = tr.artist.ifBlank { fallbackMeta?.second ?: "Unknown Artist" },
                fromState = tr.previousState.orEmpty(),
                toState = tr.newState,
                transitionedAtMs = tr.transitionedAtMs,
                freshnessAtTransition = tr.freshnessAtTransition,
                reasonCode = tr.reasonCode,
            )
        }

        val stats = WrapStatisticsAggregator.aggregate(
            period = period,
            allHistoryPlays = playRecords,
            vaultStates = vaultStates,
            vaultTransitions = vaultTransitions,
        )
        if (stats.totalPlays == 0) return@withContext null

        // Gather recently used template IDs from last 2 archived Wraps of the same type for variety
        val recentSnapshots = dao.listByUserAndType(userId, period.type.wireValue, limit = 3)
            .filter { it.periodKey != period.periodKey }
            .take(2)
        val recentTemplateSets = recentSnapshots.mapNotNull { snap ->
            WrapSnapshotPayload.fromJson(snap.payloadJson)?.cards?.map { it.templateId }?.toSet()
        }

        val selectedCards = WrapRelevanceEngine.selectStoryCards(stats, recentTemplateSets)
        if (selectedCards.isEmpty()) return@withContext null

        val topSong = stats.topSongs.firstOrNull()
        val topSongTitle = topSong?.title?.takeIf { it.isNotBlank() }
        val topSongArtist = topSong?.subtitle?.takeIf { it.isNotBlank() }
        val cachedPreviewUrl = if (topSong != null) {
            libraryTracks.firstOrNull { tr ->
                (tr.recordingId.isNotBlank() && tr.recordingId == topSong.key) ||
                    tr.canonicalTrackKey == topSong.key ||
                    (tr.title.equals(topSong.title, ignoreCase = true) && tr.artist.equals(topSong.subtitle, ignoreCase = true))
            }?.previewUrl?.takeIf { it.isNotBlank() }
        } else null
        val resolvedPreviewUrl = cachedPreviewUrl ?: if (topSongTitle != null) {
            runCatching {
                com.tunemind.app.provider.UniversalTrackResolver.resolveTrackBlocking(
                    context = appContext,
                    cleanTitle = topSongTitle,
                    cleanArtist = topSongArtist.orEmpty(),
                )?.let { links ->
                    links.previewUrl?.takeIf { it.isNotBlank() } ?: links.audiusStreamUrl?.takeIf { it.isNotBlank() }
                }
            }.getOrNull()
        } else null

        val existingForId = dao.findByKey(userId, period.type.wireValue, period.periodKey)
        val snapshotId = existingForId?.snapshotId ?: UUID.randomUUID().toString()
        val nowMs = System.currentTimeMillis()
        val payload = WrapSnapshotPayload(
            snapshotId = snapshotId,
            templateVersion = WrapCardRegistry.CATALOG_VERSION,
            period = period,
            cards = selectedCards,
            dna = stats.dna,
            generatedAtMs = nowMs,
            totalPlays = stats.totalPlays,
            totalMinutes = stats.totalMinutes,
            uniqueSongs = stats.uniqueSongs,
            uniqueArtists = stats.uniqueArtists,
            topSongTitle = topSongTitle,
            topSongArtist = topSongArtist,
            topSongPreviewUrl = resolvedPreviewUrl,
        )

        val entity = WrapSnapshotEntity(
            snapshotId = snapshotId,
            userId = userId,
            periodType = period.type.wireValue,
            periodKey = period.periodKey,
            templateVersion = WrapCardRegistry.CATALOG_VERSION,
            periodLabel = period.label,
            periodStartMs = period.startMs,
            periodEndMs = period.endMs,
            timezoneId = period.timezoneId,
            payloadJson = payload.toJson().toString(),
            dnaJson = stats.dna.toJson().toString(),
            cardCount = selectedCards.size,
            generatedAtMs = nowMs,
            lastViewedCardIndex = if (forceRegenerate) 0 else (existingForId?.lastViewedCardIndex ?: 0),
            completedAtMs = existingForId?.completedAtMs,
            publicSlug = existingForId?.publicSlug,
            publicRevokeToken = existingForId?.publicRevokeToken,
        )
        dao.upsert(entity)
        LoadedWrapSnapshot(entity, payload)
    }

    suspend fun getOrGenerateBestAvailableWrap(
        preferredType: WrapPeriodType? = null,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): LoadedWrapSnapshot? = withContext(Dispatchers.IO) {
        val nowMs = System.currentTimeMillis()
        when (preferredType) {
            WrapPeriodType.SUNDAY -> {
                getOrGenerateWrap(WrapPeriodResolver.resolveLatestCompletedSundayWrap(nowMs, zoneId))
                    ?: getOrGenerateWrap(WrapPeriodResolver.resolveCurrentWeekPreview(nowMs, zoneId))
            }
            WrapPeriodType.MONTHLY -> getOrGenerateWrap(WrapPeriodResolver.resolveLatestCompletedMonthlyWrap(nowMs, zoneId))
            WrapPeriodType.YEARLY -> getOrGenerateWrap(WrapPeriodResolver.resolveLatestCompletedYearlyWrap(nowMs, zoneId))
            WrapPeriodType.MINI -> generateFirstDayMiniWrapIfEligible(zoneId)
            null -> {
                getOrGenerateWrap(WrapPeriodResolver.resolveLatestCompletedSundayWrap(nowMs, zoneId))
                    ?: getOrGenerateWrap(WrapPeriodResolver.resolveCurrentWeekPreview(nowMs, zoneId))
                    ?: generateFirstDayMiniWrapIfEligible(zoneId)
            }
        }
    }

    suspend fun generateFirstDayMiniWrapIfEligible(
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): LoadedWrapSnapshot? = withContext(Dispatchers.IO) {
        val logs = db.crossAppLibraryDao().getPlayLogsOnce(limit = 200).filterNot { it.wasSkipped }
        val uniqueSongs = logs.map { it.recordingId.ifBlank { it.canonicalTrackKey } }.toSet().size
        if (logs.size < 4 || uniqueSongs < 2) return@withContext null
        val firstPlayMs = logs.minOf { it.playedAtMs }
        val period = WrapPeriodResolver.resolveFirstDayMiniWrap(firstPlayMs, System.currentTimeMillis(), zoneId)
        getOrGenerateWrap(period)
    }

    suspend fun listArchivedWraps(type: WrapPeriodType? = null): List<LoadedWrapSnapshot> = withContext(Dispatchers.IO) {
        val userId = resolveUserId()
        val dao = db.wrapSnapshotDao()
        val rows = if (type != null) dao.listByUserAndType(userId, type.wireValue) else dao.listByUser(userId)
        rows.mapNotNull { entity ->
            WrapSnapshotPayload.fromJson(entity.payloadJson)?.let { LoadedWrapSnapshot(entity, it) }
        }
    }

    suspend fun loadById(snapshotId: String): LoadedWrapSnapshot? = withContext(Dispatchers.IO) {
        val entity = db.wrapSnapshotDao().findById(snapshotId) ?: return@withContext null
        val payload = WrapSnapshotPayload.fromJson(entity.payloadJson) ?: return@withContext null
        LoadedWrapSnapshot(entity, payload)
    }

    suspend fun saveViewProgress(snapshotId: String, cardIndex: Int, completed: Boolean) = withContext(Dispatchers.IO) {
        db.wrapSnapshotDao().updateProgress(
            snapshotId = snapshotId,
            cardIndex = cardIndex.coerceAtLeast(0),
            completedAtMs = if (completed) System.currentTimeMillis() else null,
        )
    }

    suspend fun savePublicShareLink(snapshotId: String, slug: String?, revokeToken: String?) = withContext(Dispatchers.IO) {
        db.wrapSnapshotDao().updatePublicShare(snapshotId, slug, revokeToken)
    }
}
