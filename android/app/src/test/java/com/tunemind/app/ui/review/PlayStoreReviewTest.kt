package com.tunemind.app.ui.review

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.TimeUnit

class PlayStoreReviewTest {
    private val now = TimeUnit.DAYS.toMillis(200)
    private val sevenDaysAgo = now - TimeUnit.DAYS.toMillis(7)
    private val ninetyDaysAgo = now - TimeUnit.DAYS.toMillis(90)

    @Test
    fun `eligible at exactly seven days and twenty verified plays`() {
        assertTrue(isEligibleForPlayReview(now, sevenDaysAgo, 20, 0L))
    }

    @Test
    fun `requires both age and play count`() {
        assertFalse(isEligibleForPlayReview(now, sevenDaysAgo + 1, 20, 0L))
        assertFalse(isEligibleForPlayReview(now, sevenDaysAgo, 19, 0L))
        assertFalse(isEligibleForPlayReview(now, 0L, 20, 0L))
    }

    @Test
    fun `waits ninety days after launching the previous prompt`() {
        assertFalse(isEligibleForPlayReview(now, sevenDaysAgo, 20, ninetyDaysAgo + 1))
        assertTrue(isEligibleForPlayReview(now, sevenDaysAgo, 20, ninetyDaysAgo))
    }
}
