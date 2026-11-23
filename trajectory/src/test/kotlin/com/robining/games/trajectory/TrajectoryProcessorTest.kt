package com.robining.games.trajectory

import com.robining.games.trajectory.filter.TrajectoryPolicy
import com.robining.games.trajectory.filter.TrajectoryProcessor
import com.robining.games.trajectory.model.MotionState
import com.robining.games.trajectory.model.TrajectorySample
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrajectoryProcessorTest {

    private fun sample(
        sec: Long,
        lat: Double,
        lng: Double,
        accuracy: Float = 5f,
        speed: Float? = null,
        speedAccuracy: Float? = null,
    ): TrajectorySample = TrajectorySample(
        latitude = lat,
        longitude = lng,
        altitudeMeters = 50.0,
        accuracyMeters = accuracy,
        timestampMillis = 1_700_000_000_000L + sec * 1_000L,
        elapsedRealtimeNanos = sec * 1_000_000_000L,
        speedMetersPerSecond = speed,
        speedAccuracyMetersPerSecond = speedAccuracy,
        isPreciseSource = true,
    )

    @Test
    fun movingDopplerTransitionsToMovingAndRecordsPoints() {
        val processor = TrajectoryProcessor()
        var lat = 31.2300
        var recordedCount = 0
        for (s in 1L..8L) {
            lat += 0.00004 // ~4.4 m/s north
            val res = processor.add(sample(s, lat, 121.4700, accuracy = 4f, speed = 4.4f, speedAccuracy = 0.3f))
            assertTrue(res.positionAccepted)
            if (res.shouldRecordTrackPoint) recordedCount += res.trackPoints.size
        }
        assertEquals(MotionState.MOVING, processor.currentMotionState)
        assertTrue("Expected multiple recorded points, got $recordedCount", recordedCount >= 4)
    }

    @Test
    fun singleOutlierJumpIsRejectedWhileConfirmedRelocationStartsNewSegment() {
        val processor = TrajectoryProcessor()
        for (s in 1L..4L) {
            processor.add(sample(s, 31.2300 + s * 0.00002, 121.4700, accuracy = 5f, speed = 2.2f, speedAccuracy = 0.2f))
        }
        // Single huge spike 5 km away
        val spike = processor.add(sample(5L, 31.2800, 121.4700, accuracy = 5f, speed = 2.0f, speedAccuracy = 0.2f))
        assertFalse(spike.positionAccepted)

        // Stale gap (> 8s) + 3 consistent fixes at new location confirm relocation and start new segment
        val r1 = processor.add(sample(20L, 31.2500, 121.4700, accuracy = 5f, speed = 3.0f, speedAccuracy = 0.3f))
        val r2 = processor.add(sample(21L, 31.25003, 121.4700, accuracy = 5f, speed = 3.0f, speedAccuracy = 0.3f))
        val r3 = processor.add(sample(22L, 31.25006, 121.4700, accuracy = 5f, speed = 3.0f, speedAccuracy = 0.3f))
        assertFalse(r1.positionAccepted)
        assertFalse(r2.positionAccepted)
        assertTrue(r3.positionAccepted)
        assertTrue(r3.startsNewSegment)
        assertTrue(r3.trackPoints.isNotEmpty())
    }

    @Test
    fun coherentDisplacementOverridesBrokenZeroDoppler() {
        val processor = TrajectoryProcessor()
        var lat = 31.2300
        var recorded = 0
        for (s in 1L..16L) {
            lat += 0.000025 // ~2.8 m/s north
            val res = processor.add(sample(s, lat, 121.4700, accuracy = 4f, speed = 0.0f, speedAccuracy = 0.1f))
            if (res.shouldRecordTrackPoint) recorded += res.trackPoints.size
        }
        assertEquals(MotionState.MOVING, processor.currentMotionState)
        assertTrue("Expected displacement fallback to record points, got $recorded", recorded >= 3)
    }

    @Test
    fun resetRecordingBaselinePreservesWarmSpeedState() {
        val processor = TrajectoryProcessor()
        var lat = 31.2300
        for (s in 1L..6L) {
            lat += 0.00004
            processor.add(sample(s, lat, 121.4700, accuracy = 4f, speed = 4.4f, speedAccuracy = 0.2f))
        }
        assertEquals(MotionState.MOVING, processor.currentMotionState)
        processor.resetRecordingBaseline()
        assertEquals(MotionState.MOVING, processor.currentMotionState)
        val next = processor.add(sample(7L, lat + 0.00004, 121.4700, accuracy = 4f, speed = 4.4f, speedAccuracy = 0.2f))
        assertTrue(next.shouldRecordTrackPoint)
        assertTrue(next.displaySpeedMetersPerSecond > 2.0)
        assertNotNull(next.speedObservation)
    }

    @Test
    fun circularAccuracyConvertsToAxialSigma() {
        val policy = TrajectoryPolicy()
        assertEquals(6.6, policy.positionStdMeters(10f), 1e-6)
        assertEquals(TrajectoryPolicy.MIN_POSITION_STD_METERS, policy.positionStdMeters(1f), 1e-6)
    }
}
