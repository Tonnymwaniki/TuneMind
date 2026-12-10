package com.tunemind.app.domain.ai

import java.time.Instant
import java.util.Calendar
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Test

class MidnightDropScheduleTest {
    @Test
    fun nairobiDropChangesAtMidnight() {
        val before = clock("Africa/Nairobi", "2026-12-09T20:59:59Z")
        assertEquals("2026-12-09@12AM", MidnightDropSchedule.getCycleKey(before))
        assertEquals(1_000L, MidnightDropSchedule.millisUntilNextMidnight(before))
        assertEquals("2026-12-10@12AM", MidnightDropSchedule.getCycleKey(clock("Africa/Nairobi", "2026-12-09T21:00:00Z")))
    }

    @Test
    fun nextDropFollowsLocalDayAcrossDaylightSaving() {
        val springForward = clock("America/New_York", "2026-03-08T05:00:00Z")
        assertEquals(23 * 60 * 60 * 1_000L, MidnightDropSchedule.millisUntilNextMidnight(springForward))
    }

    private fun clock(zone: String, instant: String) = Calendar.getInstance(TimeZone.getTimeZone(zone)).apply {
        timeInMillis = Instant.parse(instant).toEpochMilli()
    }
}
