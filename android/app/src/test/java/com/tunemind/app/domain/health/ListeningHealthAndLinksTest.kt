package com.tunemind.app.domain.health

import com.tunemind.app.domain.links.UniversalMusicLinkClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneOffset

class ListeningHealthAndLinksTest {

    @Test
    fun resolveObserverStatus_distinguishesReadyFromDisconnectedAndPermissionMissing() {
        assertEquals(
            ObserverHealthStatus.PERMISSION_MISSING,
            ListeningHealthEngine.resolveObserverStatus(
                hasNotificationAccess = false,
                isListenerConnected = false,
                hasActiveMediaSession = false,
                isBatteryOptimizationIgnored = true,
            )
        )
        assertEquals(
            ObserverHealthStatus.DISCONNECTED,
            ListeningHealthEngine.resolveObserverStatus(
                hasNotificationAccess = true,
                isListenerConnected = false,
                hasActiveMediaSession = false,
                isBatteryOptimizationIgnored = true,
            )
        )
        // Connected with no music playing -> READY (not an error!)
        assertEquals(
            ObserverHealthStatus.READY,
            ListeningHealthEngine.resolveObserverStatus(
                hasNotificationAccess = true,
                isListenerConnected = true,
                hasActiveMediaSession = false,
                isBatteryOptimizationIgnored = true,
            )
        )
        assertEquals(
            ObserverHealthStatus.ACTIVE,
            ListeningHealthEngine.resolveObserverStatus(
                hasNotificationAccess = true,
                isListenerConnected = true,
                hasActiveMediaSession = true,
                isBatteryOptimizationIgnored = true,
            )
        )
        assertEquals(
            ObserverHealthStatus.ATTENTION_REQUIRED,
            ListeningHealthEngine.resolveObserverStatus(
                hasNotificationAccess = true,
                isListenerConnected = true,
                hasActiveMediaSession = false,
                isBatteryOptimizationIgnored = false,
            )
        )
    }

    @Test
    fun computeCoverageSummary_calculatesConfirmedDowntimeHonestly() {
        val empty = ListeningHealthEngine.computeCoverageSummary(null, emptyList(), nowMs = 1_000_000L, zoneId = ZoneOffset.UTC)
        assertNull(empty.earliestObservedDateLabel)
        assertNull(empty.observerAvailabilityPercent)

        val startMs = 1_700_000_000_000L
        val nowMs = startMs + 100L * 60_000L // 100 minutes window
        val gap = ObservationGapEntity(
            gapId = "g1",
            startMs = startMs + 10L * 60_000L,
            endMs = startMs + 30L * 60_000L, // 20 minutes confirmed downtime
            category = "OBSERVER_DISCONNECTED",
            evidenceSource = "test",
            confidence = "CONFIRMED",
            recovered = true,
        )
        val summary = ListeningHealthEngine.computeCoverageSummary(startMs, listOf(gap), nowMs = nowMs, zoneId = ZoneOffset.UTC)
        assertNotNull(summary.earliestObservedDateLabel)
        assertEquals(20L, summary.confirmedDowntimeMinutes)
        assertEquals(80.0, summary.observerAvailabilityPercent!!, 0.1)
        assertTrue(summary.disclosureNote.contains("20 min"))
    }

    @Test
    fun diagnosticReport_redactsPrivateDataAndRespectsManufacturerToggle() {
        val snap = ListeningHealthSnapshot(
            observerStatus = ObserverHealthStatus.READY,
            hasNotificationAccess = true,
            isListenerConnected = true,
            isBatteryOptimizationIgnored = true,
            activeSessionPackage = null,
            activeSessionTitlePresent = false,
            lastObservationAtMs = 1_700_000_000_000L,
            totalLocalPlays = 42,
            eventQueueCount = 12,
            eventQueueCapacity = 3000,
            pendingSyncCount = 0,
            isCloudSyncEnabled = false,
            lastSyncSuccessAtMs = null,
            failedSyncAttempts = 0,
            duplicatesPrevented = 3,
            incompleteMetadataCount = 1,
            correctedRecordsCount = 2,
            manualRecordsCount = 1,
            coverage = ObservationCoverageSummary("4 December 2026", 0, 0, 0, 100.0, "Tracking active."),
            backupAvailable = false,
            backupSummary = "Local-first",
        )
        val redacted = ListeningHealthEngine.buildPrivacySafeDiagnosticReport(
            appVersion = "1.0.0",
            androidSdkInt = 34,
            deviceManufacturer = "Xiaomi",
            includeDeviceManufacturer = false,
            snapshot = snap,
            recentGaps = emptyList(),
        )
        assertTrue(redacted.contains("NO_SONGS_NO_ARTISTS_NO_TOKENS_NO_PII"))
        assertFalse(redacted.contains("Xiaomi"))

        val withMfg = ListeningHealthEngine.buildPrivacySafeDiagnosticReport(
            appVersion = "1.0.0",
            androidSdkInt = 34,
            deviceManufacturer = "Xiaomi",
            includeDeviceManufacturer = true,
            snapshot = snap,
            recentGaps = emptyList(),
        )
        assertTrue(withMfg.contains("Xiaomi"))
    }

    @Test
    fun universalLinkFormatter_includesTitleArtistAndPublicUrl() {
        val msg = UniversalMusicLinkClient.formatShareMessage("Anybody", "Burna Boy", "https://tunemind.co/s/abc123")
        assertTrue(msg.contains("Anybody — Burna Boy"))
        assertTrue(msg.contains("Shared through TuneMind."))
        assertTrue(msg.contains("https://tunemind.co/s/abc123"))
    }
}
