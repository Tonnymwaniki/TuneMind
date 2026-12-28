package com.tunemind.app.widget

import java.time.Duration
import java.time.LocalDate
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Test

class MorningPulseTest {
    @Test fun localMorningChangesAtSix() {
        val six = ZonedDateTime.parse("2026-01-01T06:00:00+03:00[Africa/Nairobi]")
        assertEquals(LocalDate.parse("2025-12-31"), pulseDay(six.minusSeconds(1)))
        assertEquals(six.toLocalDate(), pulseDay(six))
        assertEquals(six, nextPulse(six.minusSeconds(1)))
        assertEquals(six.plusDays(1), nextPulse(six))
    }

    @Test fun daylightSavingKeepsLocalHour() {
        val before = ZonedDateTime.parse("2026-03-07T06:00:00-05:00[America/New_York]")
        assertEquals(6, nextPulse(before).hour)
        assertEquals(23L, Duration.between(before, nextPulse(before)).toHours())
    }

    @Test fun rotateCategoriesAndSongsWhenAlternativesExist() {
        val ranked = WidgetContent("Repeat", "Track", "", songKey = "a")
        val recap = WidgetContent("Recap", "Day", "")
        val other = WidgetContent("Peak", "Hour", "")
        assertEquals(other, selectPulse(listOf(ranked, recap, other), listOf("Recap"), setOf("a")))
        assertEquals(ranked, selectPulse(listOf(ranked), listOf("Repeat"), setOf("a")))
    }
}
