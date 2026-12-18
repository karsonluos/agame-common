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

    @Test
    fun indoorSparseWifiWithPedometerRecordsCorridorWalkWithoutPendingStall() {
        val processor = TrajectoryProcessor()
        // Start at desk (t=0s, no Doppler, acc=15m)
        val s0 = processor.add(sample(0L, 31.23000, 121.47000, accuracy = 15f, speed = null), independentlyMoving = false)
        assertTrue(s0.positionAccepted)
        assertTrue(s0.shouldRecordTrackPoint)

        // Walk 12m north, sparse Wi-Fi callback arrives 18s later with pedometer confirming walking
        val s1 = processor.add(sample(18L, 31.23011, 121.47000, accuracy = 15f, speed = null), independentlyMoving = true)
        assertTrue("Sparse indoor walking fix should be accepted immediately", s1.positionAccepted)
        assertEquals(MotionState.MOVING, s1.motionState)
        assertTrue("12m indoor walk with pedometer should record immediately", s1.shouldRecordTrackPoint)

        // Walk 10m east, arrives 20s later
        val s2 = processor.add(sample(38L, 31.23011, 121.47010, accuracy = 15f, speed = null), independentlyMoving = true)
        assertTrue(s2.positionAccepted)
        assertTrue(s2.shouldRecordTrackPoint)
    }

    @Test
    fun retroactiveSparsePointConnectsWhenPedometerWakesUp() {
        val processor = TrajectoryProcessor()
        // Desk anchor
        processor.add(sample(0L, 31.23000, 121.47000, accuracy = 15f, speed = null), independentlyMoving = false)
        // User stands up and walks 10m, Wi-Fi arrives while hardware pedometer is still buffering (imu=false)
        val unconfirmed = processor.add(sample(15L, 31.23009, 121.47000, accuracy = 15f, speed = null), independentlyMoving = false)
        assertTrue(unconfirmed.positionAccepted)
        assertFalse(unconfirmed.shouldRecordTrackPoint)

        // 3s later pedometer flushes first steps -> retroactively connect pending 10m fix
        val retro = processor.confirmPendingSparsePointIfWalking(18_000_000_000L)
        assertNotNull("Expected pending 10m indoor fix to connect retroactively", retro)
        assertEquals(MotionState.MOVING, processor.currentMotionState)
    }

    @Test
    fun elevatorExitColdStartMultipathBounceDoesNotGlueToIndoorWifi() {
        val processor = TrajectoryProcessor()
        // Indoor Wi-Fi at t=0
        processor.add(sample(0L, 31.23000, 121.47000, accuracy = 20f, speed = null), independentlyMoving = true)
        // 30s later: exits elevator with cold-start GNSS jumping 150m away and bouncing 28m/s with high sAcc
        val jump1 = processor.add(sample(30L, 31.23135, 121.47000, accuracy = 25f, speed = 1.2f, speedAccuracy = 2.4f), independentlyMoving = true)
        val bounce2 = processor.add(sample(31L, 31.23110, 121.47000, accuracy = 22f, speed = 1.1f, speedAccuracy = 2.2f), independentlyMoving = true)
        val bounce3 = processor.add(sample(32L, 31.23134, 121.47000, accuracy = 22f, speed = 1.0f, speedAccuracy = 2.1f), independentlyMoving = true)
        assertFalse(jump1.positionAccepted)
        assertFalse(bounce2.positionAccepted)
        assertFalse("Cold-start 28m/s multipath bounce must not confirm reacquisition", bounce3.positionAccepted)

        // Now GNSS settles outdoors 60m away after 45s elevator ride: 3 consistent walking fixes confirm cleanly
        val ok1 = processor.add(sample(45L, 31.23055, 121.47000, accuracy = 8f, speed = 1.3f, speedAccuracy = 0.5f), independentlyMoving = true)
        val ok2 = processor.add(sample(46L, 31.230563, 121.47000, accuracy = 7f, speed = 1.3f, speedAccuracy = 0.4f), independentlyMoving = true)
        val ok3 = processor.add(sample(47L, 31.230576, 121.47000, accuracy = 6f, speed = 1.3f, speedAccuracy = 0.4f), independentlyMoving = true)
        assertFalse(ok1.positionAccepted)
        assertFalse(ok2.positionAccepted)
        assertTrue(ok3.positionAccepted)
        assertTrue(ok3.startsNewSegment)
    }
}
