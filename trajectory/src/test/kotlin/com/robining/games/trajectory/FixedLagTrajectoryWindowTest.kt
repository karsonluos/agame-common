package com.robining.games.trajectory

import com.robining.games.trajectory.filter.FixedLagTrajectoryWindow
import com.robining.games.trajectory.filter.FixedLagWindowOptions
import com.robining.games.trajectory.filter.WindowTrackSample
import com.robining.games.trajectory.geom.GeoMath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FixedLagTrajectoryWindowTest {

    private fun sample(
        sec: Long,
        lat: Double,
        lng: Double,
        acc: Double = 5.0,
        speed: Double = 1.4,
    ): WindowTrackSample = WindowTrackSample(
        latitude = lat,
        longitude = lng,
        altitude = 30.0,
        speedMetersPerSecond = speed,
        courseDegrees = 0.0,
        horizontalAccuracyMeters = acc,
        timestampMillis = 1_700_000_000_000L + sec * 1_000L,
        elapsedRealtimeMillis = sec * 1_000L,
    )

    @Test
    fun emitsImmediateProvisionalAndCommitsAfterLag() {
        val window = FixedLagTrajectoryWindow(FixedLagWindowOptions(maxLagMs = 4_000L))
        val start = sample(0L, 31.2300, 121.4700)
        window.seedAnchor(start)

        // Second 1: immediately yields provisional point without committing yet
        val r1 = window.push(sample(1L, 31.23003, 121.4700), 1_000L, confirmedMotion = true, startsNewSegment = false, forceCommit = false)
        assertTrue(r1.committed.isEmpty())
        assertTrue(r1.provisional.isNotEmpty())

        // Push up to second 8: earlier points slide out into committed
        var totalCommitted = 0
        for (s in 2L..8L) {
            val r = window.push(
                sample(s, 31.2300 + s * 0.00003, 121.4700),
                s * 1_000L,
                confirmedMotion = true,
                startsNewSegment = false,
                forceCommit = false,
            )
            totalCommitted += r.committed.size
        }
        assertTrue("Expected points to slide out and commit, got $totalCommitted", totalCommitted >= 2)
        assertTrue(window.hasEntries())

        // Flush finalizes remaining preview tail WYSIWYG
        val flushed = window.flush(includeTentative = true)
        assertTrue(flushed.committed.isNotEmpty())
        assertFalse(window.hasEntries())
        assertTrue(window.getProvisionalPoints().isEmpty())
    }

    @Test
    fun removesSingleFrameRoundTripSpikeInsideWindow() {
        val window = FixedLagTrajectoryWindow(FixedLagWindowOptions(maxLagMs = 5_000L))
        window.seedAnchor(sample(0L, 31.23000, 121.47000))
        window.push(sample(1L, 31.23002, 121.47000), 1_000L, confirmedMotion = true, startsNewSegment = false, forceCommit = false)
        // 80m lateral spike at second 2
        window.push(sample(2L, 31.23004, 121.47085), 2_000L, confirmedMotion = true, startsNewSegment = false, forceCommit = false)
        val afterReturn = window.push(sample(3L, 31.23006, 121.47000), 3_000L, confirmedMotion = true, startsNewSegment = false, forceCommit = false)

        for (pt in afterReturn.provisional) {
            val lateralMeters = GeoMath.distanceMeters(pt.latitude, 121.47000, pt.latitude, pt.longitude)
            assertTrue("Expected spike removed, lateral=$lateralMeters", lateralMeters < 15.0)
        }
    }

    @Test
    fun tickDiscardsUnconfirmedTentativeAndCommitsConfirmed() {
        val window = FixedLagTrajectoryWindow(FixedLagWindowOptions(maxLagMs = 4_000L))
        window.seedAnchor(sample(0L, 31.2300, 121.4700))

        // Unconfirmed drift
        window.push(sample(1L, 31.23002, 121.4700), 1_000L, confirmedMotion = false, startsNewSegment = false, forceCommit = false)
        val dropped = window.tick(6_000L)
        assertTrue(dropped.committed.isEmpty())
        assertTrue(dropped.provisional.isEmpty())
        assertFalse(window.hasEntries())

        // Confirmed motion
        window.push(sample(10L, 31.23005, 121.4700), 10_000L, confirmedMotion = true, startsNewSegment = false, forceCommit = false)
        val committed = window.tick(15_000L)
        assertEquals(1, committed.committed.size)
        assertFalse(window.hasEntries())
    }

    @Test
    fun speedAdaptiveRtsPreservesHighSpeedCornerWithoutCutting() {
        val window = FixedLagTrajectoryWindow(FixedLagWindowOptions(maxLagMs = 4_000L))
        // Driving ~15 m/s east then sharp 90-degree turn north
        val pts = listOf(
            sample(0L, 31.23000, 121.47000, acc = 4.0, speed = 15.0),
            sample(1L, 31.23000, 121.47016, acc = 4.0, speed = 15.0),
            sample(2L, 31.23000, 121.47032, acc = 4.0, speed = 15.0), // corner vertex
            sample(3L, 31.23014, 121.47032, acc = 4.0, speed = 15.0),
            sample(4L, 31.23028, 121.47032, acc = 4.0, speed = 15.0),
        )
        window.seedAnchor(pts[0])
        val committed = mutableListOf<com.robining.games.trajectory.filter.WindowPoint>()
        for (i in 1 until pts.size) {
            committed += window.push(pts[i], pts[i].elapsedRealtimeMillis, confirmedMotion = true, startsNewSegment = false, forceCommit = false).committed
        }
        committed += window.flush(includeTentative = true).committed
        val cornerPoint = committed.minBy { GeoMath.distanceMeters(it.latitude, it.longitude, 31.23000, 121.47032) }
        val cornerError = GeoMath.distanceMeters(cornerPoint.latitude, cornerPoint.longitude, 31.23000, 121.47032)
        assertTrue("Expected adaptive RTS corner error < 6m, got $cornerError", cornerError < 6.0)
    }
}
