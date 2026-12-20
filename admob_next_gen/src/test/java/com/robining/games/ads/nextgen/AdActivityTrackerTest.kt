package com.robining.games.ads.nextgen

import org.junit.Assert.*
import org.junit.Test

class AdActivityTrackerTest {
    @Test fun excludedAdsInterruptReviewButDoNotAffectElapsedTime() {
        val ads = mutableListOf<Boolean>()
        val foreground = mutableListOf<Long?>()
        var background = 0
        val tracker = VisibilityCounter(false, ads::add, foreground::add) { background++ }
        tracker.start(false, 0)
        tracker.stop(false, true, 1)
        tracker.start(false, 2)
        tracker.stop(false, false, 3)
        tracker.start(true, 10)
        tracker.stop(true, false, 20)
        tracker.start(false, 20003)
        assertEquals(listOf(true, false), ads)
        assertEquals(listOf(null, null, 20000L), foreground)
        assertEquals(1, background)
    }

    @Test fun overlappingAdCountsOnce() {
        var foreground = 0
        var background = 0
        val tracker = VisibilityCounter(true, {}, { foreground++ }, { background++ })
        tracker.start(false, 0)
        tracker.start(true, 1)
        tracker.stop(false, false, 2)
        tracker.stop(true, false, 3)
        tracker.stop(true, false, 4)
        assertEquals(1, foreground)
        assertEquals(1, background)
    }
}
