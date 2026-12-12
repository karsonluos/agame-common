package com.robining.games.sportcore

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DistanceReportsTest {
    private val current = DistanceReportPolicy(DistanceReportMode.CURRENT_DISTANCE)

    @Test fun jumpedFixAndLegacyBoundary() {
        val tracker = DistanceReportTracker(current)
        assertEquals(35, tracker.evaluate(35900.0, 10, .001))
        assertNull(tracker.evaluate(40000.0, 10, .001))
        assertNull(tracker.evaluate(18000.0, 10, .001))
        assertEquals(45, tracker.evaluate(45000.0, 10, .001))
        val boundary = DistanceReportPolicy(DistanceReportMode.INTERVAL_BOUNDARY)
        assertEquals(30, boundary.next(35900.0, 10, 0.0, .001))
        assertEquals(40, boundary.next(40000.0, 10, 30.0, .001))
    }

    @Test fun resumeAndPause() {
        val tracker = DistanceReportTracker(current)
        tracker.beginRecording(35)
        assertNull(tracker.evaluate(Double.NaN, 10, .001))
        assertNull(tracker.evaluate(35900.0, 10, .001))
        assertNull(tracker.evaluate(48000.0, 10, .001, paused = true))
        assertEquals(35900.0, tracker.progressMeters, 0.0)
        assertEquals(35, tracker.lastReport)
        assertEquals(45, tracker.evaluate(45000.0, 10, .001))
        tracker.beginRecording()
        assertEquals(10, tracker.evaluate(10000.0, 10, .001))
    }

    @Test fun resetAndTelemetryWhileOff() {
        val tracker = DistanceReportTracker(current)
        tracker.beginRecording(baselineMeters = 600.0)
        assertNull(tracker.evaluate(2000.0, 0, .001))
        assertEquals(1400.0, tracker.progressMeters, 0.0)
        tracker.resetProgress()
        assertNull(tracker.evaluate(2999.99, 1, .001))
        assertEquals(1, tracker.evaluate(3000.0, 1, .001))
        assertEquals(1, tracker.evaluate(3000.0, 1, .001, 1))
        assertEquals(1000, tracker.evaluate(3000.0, 1, 1.0, 1))
        assertEquals(1000, tracker.evaluate(3000.0, 10, 1.0, 1))
    }

    @Test fun milestoneWithSavedBaseline() {
        val policy = DistanceReportPolicy(DistanceReportMode.MILESTONE_INDEX)
        for (step in listOf(100, 500, 1000, 2000, 5000)) {
            val meters = 123.5 + step * 3
            assertNull(policy.next(meters - .001, step, 2.0, 1.0, 123.5))
            assertEquals(3, policy.next(meters, step, 0.0, 1.0, 123.5))
            assertNull(policy.next(meters, step, 3.0, 1.0, 123.5))
        }
    }

    @Test fun invalidAndPhysicalCursor() {
        for (bad in listOf(Double.NaN, Double.POSITIVE_INFINITY, -1.0)) {
            assertNull(current.next(bad, 1, 0.0))
            assertNull(current.next(1234.0, 1, bad))
            assertNull(current.next(1234.0, 1, 0.0, bad))
            assertNull(current.next(1234.0, 1, 0.0, 1.0, bad))
        }
        assertNull(current.next(2147483648.0, 1, 0.0))
        assertNull(current.next(2000.0, 1, 1.609344, .001))
        assertEquals(2, current.next(2609.344, 1, 1.609344, .001))
    }
}
