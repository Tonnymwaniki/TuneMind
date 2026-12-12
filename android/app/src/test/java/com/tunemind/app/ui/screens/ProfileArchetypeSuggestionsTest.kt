package com.tunemind.app.ui.screens

import com.tunemind.app.domain.memory.OverallListeningStats
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfileArchetypeSuggestionsTest {
    @Test
    fun emptyHistoryOffersLabelsWithoutInferringListeningHabits() {
        val labels = profileArchetypeSuggestions(OverallListeningStats()).map { it.first }
        assertEquals(listOf("Mood Listener", "Music Explorer"), labels)
    }

    @Test
    fun sufficientHistoryUsesObservedHoursAndTrackVariety() {
        val labels = profileArchetypeSuggestions(
            OverallListeningStats(totalVerifiedPlays = 20, uniqueTrackCount = 17, peakHourOfDay = 23)
        ).map { it.first }
        assertTrue("Night Listener" in labels)
        assertTrue("Track Explorer" in labels)
    }
}
