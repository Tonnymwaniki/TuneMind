package com.tunemind.app.ui.onboarding

import org.junit.Assert.*
import org.junit.Test

class ListeningSetupTest {
    private val tracking = SetupStatus(true, true, false, false, false, false)

    @Test fun optionalPermissionsNeverBlockListening() {
        assertNull(tracking.trackingWarning(false, false))
        assertNull(tracking.trackingWarning(true, true))
    }

    @Test fun unrestrictedBatteryDoesNotProveAutostart() {
        assertNotNull(tracking.trackingWarning(true, false))
        assertNotNull(tracking.copy(battery = false).trackingWarning(true, true))
    }

    @Test fun notificationPostingNeverSubstitutesForDetection() {
        assertTrue(tracking.copy(detection = false, alerts = true)
            .trackingWarning(true, true)!!.contains("history is off"))
    }
}
