package com.tunemind.app.domain.health

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

enum class ObserverHealthStatus(val label: String, val detail: String) {
    ACTIVE("Recording Normally", "Active media session detected and recording."),
    READY("Ready", "Observer connected and waiting for your next song."),
    ATTENTION_REQUIRED("Needs Attention", "Observer is running but needs battery or reconnection check."),
    PERMISSION_MISSING("Permission Missing", "Notification Access is required to observe music players."),
    DISCONNECTED("Disconnected", "Notification listener is temporarily unbound by Android."),
    UNKNOWN("Checking", "Inspecting observer status…"),
}

data class ObservationCoverageSummary(
    val earliestObservedDateLabel: String?,
    val confirmedDowntimeMinutes: Long,
    val openGapCount: Int,
    val totalGapCount: Int,
    val observerAvailabilityPercent: Double?,
    val disclosureNote: String,
)

data class ListeningHealthSnapshot(
    val observerStatus: ObserverHealthStatus,
    val hasNotificationAccess: Boolean,
    val isListenerConnected: Boolean,
    val isBatteryOptimizationIgnored: Boolean,
    val activeSessionPackage: String?,
    val activeSessionTitlePresent: Boolean,
    val lastObservationAtMs: Long?,
    val totalLocalPlays: Int,
    val eventQueueCount: Int,
    val eventQueueCapacity: Int,
    val pendingSyncCount: Int,
    val isCloudSyncEnabled: Boolean,
    val lastSyncSuccessAtMs: Long?,
    val failedSyncAttempts: Int,
    val duplicatesPrevented: Int,
    val incompleteMetadataCount: Int,
    val correctedRecordsCount: Int,
    val manualRecordsCount: Int,
    val coverage: ObservationCoverageSummary,
    val backupAvailable: Boolean,
    val backupSummary: String,
)

/**
 * Lightweight, zero-PII process-level diagnostic counters for the observation pipeline.
 * Never stores song titles, artist names, or private listening history.
 */
object ListeningPipelineDiagnostics {
    val observationsReceived = AtomicInteger(0)
    val duplicatesPrevented = AtomicInteger(0)
    val observationsRejected = AtomicInteger(0)
    val localWritesSucceeded = AtomicInteger(0)
    val localWritesFailed = AtomicInteger(0)
    val syncFailures = AtomicInteger(0)
    val lastObservationAtMs = AtomicLong(0L)
    val lastWriteAtMs = AtomicLong(0L)
    val lastSyncSuccessAtMs = AtomicLong(0L)
    val lastDisconnectAtMs = AtomicLong(0L)

    fun recordObservationReceived(nowMs: Long = System.currentTimeMillis()) {
        observationsReceived.incrementAndGet()
        lastObservationAtMs.set(nowMs)
    }

    fun recordDuplicatePrevented() {
        duplicatesPrevented.incrementAndGet()
    }

    fun recordLocalWriteSuccess(nowMs: Long = System.currentTimeMillis()) {
        localWritesSucceeded.incrementAndGet()
        lastWriteAtMs.set(nowMs)
    }

    fun recordLocalWriteFailure() {
        localWritesFailed.incrementAndGet()
    }

    fun recordSyncSuccess(nowMs: Long = System.currentTimeMillis()) {
        lastSyncSuccessAtMs.set(nowMs)
    }

    fun recordSyncFailure() {
        syncFailures.incrementAndGet()
    }
}

/**
 * Pure, deterministic Listening Health & Coverage calculator + Privacy-Safe Diagnostic Report Builder.
 */
object ListeningHealthEngine {
    private val dateFmt = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.ENGLISH)

    /**
     * Distinguishes READY (connected, no music playing) from DISCONNECTED / PERMISSION_MISSING.
     * Never classifies silence/inactivity as a tracking failure.
     */
    fun resolveObserverStatus(
        hasNotificationAccess: Boolean,
        isListenerConnected: Boolean,
        hasActiveMediaSession: Boolean,
        isBatteryOptimizationIgnored: Boolean,
        hasRecentStorageFailure: Boolean = false,
    ): ObserverHealthStatus {
        if (!hasNotificationAccess) return ObserverHealthStatus.PERMISSION_MISSING
        if (!isListenerConnected && !hasActiveMediaSession) return ObserverHealthStatus.DISCONNECTED
        if (hasRecentStorageFailure) return ObserverHealthStatus.ATTENTION_REQUIRED
        if (hasActiveMediaSession) return ObserverHealthStatus.ACTIVE
        if (!isBatteryOptimizationIgnored) return ObserverHealthStatus.ATTENTION_REQUIRED
        return ObserverHealthStatus.READY
    }

    /**
     * Calculates honest observer availability from earliest observation & recorded gaps.
     * Clearly distinguishes observer availability from actual music listening captured.
     */
    fun computeCoverageSummary(
        earliestObservedMs: Long?,
        gaps: List<ObservationGapEntity>,
        nowMs: Long = System.currentTimeMillis(),
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): ObservationCoverageSummary {
        if (earliestObservedMs == null || earliestObservedMs <= 0L) {
            return ObservationCoverageSummary(
                earliestObservedDateLabel = null,
                confirmedDowntimeMinutes = 0L,
                openGapCount = gaps.count { !it.recovered },
                totalGapCount = gaps.size,
                observerAvailabilityPercent = null,
                disclosureNote = "Play your first track to establish your TuneMind tracking baseline.",
            )
        }

        val earliestDate = Instant.ofEpochMilli(earliestObservedMs).atZone(zoneId).toLocalDate()
        val label = earliestDate.format(dateFmt)
        val totalWindowMs = (nowMs - earliestObservedMs).coerceAtLeast(60_000L)

        var confirmedDowntimeMs = 0L
        for (gap in gaps) {
            if (gap.confidence.equals("CONFIRMED", ignoreCase = true)) {
                val start = gap.startMs.coerceAtLeast(earliestObservedMs)
                val end = (gap.endMs ?: nowMs).coerceAtMost(nowMs)
                if (end > start) confirmedDowntimeMs += (end - start)
            }
        }
        val clampedDowntimeMs = confirmedDowntimeMs.coerceAtMost(totalWindowMs)
        val availabilityPct = ((totalWindowMs - clampedDowntimeMs).toDouble() / totalWindowMs.toDouble() * 100.0)
            .coerceIn(0.0, 100.0)
        val downtimeMin = clampedDowntimeMs / 60_000L

        val note = if (downtimeMin > 0L) {
            "Tracking has been available since $label. Observer downtime totalled $downtimeMin min; some listening activity may not have been captured during gap periods."
        } else {
            "Tracking has been available since $label with no confirmed observer downtime gaps recorded."
        }

        return ObservationCoverageSummary(
            earliestObservedDateLabel = label,
            confirmedDowntimeMinutes = downtimeMin,
            openGapCount = gaps.count { !it.recovered },
            totalGapCount = gaps.size,
            observerAvailabilityPercent = kotlin.math.round(availabilityPct * 10.0) / 10.0,
            disclosureNote = note,
        )
    }

    /**
     * Generates a strictly redacted technical diagnostic report for support.
     * Excludes song titles, artist names, raw listening history, credentials, tokens, and PII.
     */
    fun buildPrivacySafeDiagnosticReport(
        appVersion: String,
        androidSdkInt: Int,
        deviceManufacturer: String?,
        includeDeviceManufacturer: Boolean,
        snapshot: ListeningHealthSnapshot,
        recentGaps: List<ObservationGapEntity>,
    ): String {
        val root = JSONObject().apply {
            put("reportType", "tunemind_listening_health_diagnostic_v1")
            put("generatedAtIso", Instant.now().toString())
            put("privacyRedaction", "NO_SONGS_NO_ARTISTS_NO_TOKENS_NO_PII")
            put("appVersion", appVersion)
            put("androidSdkInt", androidSdkInt)
            if (includeDeviceManufacturer && !deviceManufacturer.isNullOrBlank()) {
                put("deviceManufacturer", deviceManufacturer.trim())
            }
            put("observer", JSONObject().apply {
                put("status", snapshot.observerStatus.name)
                put("notificationAccessGranted", snapshot.hasNotificationAccess)
                put("listenerConnected", snapshot.isListenerConnected)
                put("batteryOptimizationIgnored", snapshot.isBatteryOptimizationIgnored)
                put("activeMediaSessionDetected", snapshot.activeSessionPackage != null)
                put("lastObservationAtMs", snapshot.lastObservationAtMs ?: JSONObject.NULL)
            })
            put("storageAndQueue", JSONObject().apply {
                put("totalLocalPlays", snapshot.totalLocalPlays)
                put("eventQueueCount", snapshot.eventQueueCount)
                put("eventQueueCapacity", snapshot.eventQueueCapacity)
                put("localWritesFailed", ListeningPipelineDiagnostics.localWritesFailed.get())
            })
            put("sync", JSONObject().apply {
                put("cloudSyncEnabled", snapshot.isCloudSyncEnabled)
                put("pendingSyncCount", snapshot.pendingSyncCount)
                put("lastSyncSuccessAtMs", snapshot.lastSyncSuccessAtMs ?: JSONObject.NULL)
                put("failedSyncAttempts", snapshot.failedSyncAttempts)
            })
            put("dataQuality", JSONObject().apply {
                put("duplicatesPrevented", snapshot.duplicatesPrevented)
                put("incompleteMetadataCount", snapshot.incompleteMetadataCount)
                put("correctedRecordsCount", snapshot.correctedRecordsCount)
                put("manualRecordsCount", snapshot.manualRecordsCount)
            })
            put("coverage", JSONObject().apply {
                put("earliestObservedDate", snapshot.coverage.earliestObservedDateLabel ?: JSONObject.NULL)
                put("confirmedDowntimeMinutes", snapshot.coverage.confirmedDowntimeMinutes)
                put("observerAvailabilityPercent", snapshot.coverage.observerAvailabilityPercent ?: JSONObject.NULL)
            })
            put("recentGapCategories", JSONArray().apply {
                recentGaps.take(10).forEach { g ->
                    put(JSONObject().apply {
                        put("category", g.category)
                        put("confidence", g.confidence)
                        put("recovered", g.recovered)
                    })
                }
            })
        }
        return root.toString(2)
    }
}
