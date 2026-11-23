package com.robining.games.trajectory

import com.robining.games.trajectory.speed.ImuSpeedFusion
import com.robining.games.trajectory.speed.LiveSpeedProcessor
import com.robining.games.trajectory.speed.SpeedObservation
import com.robining.games.trajectory.speed.SpeedObservationSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveSpeedProcessorTest {

    @Test
    fun liveSpeedRespondsToGnssAndLocksZeroOnStop() {
        val processor = LiveSpeedProcessor()
        var t = 1_000_000_000L
        processor.onLocation(
            SpeedObservation(5.0, 0.3, t, SpeedObservationSource.GNSS),
            nowNanos = t,
            recentDisplacementMeters = 5.0,
        )
        val moving = processor.speedForDisplay(t)
        assertNotNull(moving)
        assertTrue("Expected moving speed > 4.0, was $moving", moving!! > 4.0)

        // Two repeated precise zeros lock stationary
        t += 1_000_000_000L
        processor.onLocation(SpeedObservation(0.0, 0.1, t, SpeedObservationSource.GNSS), nowNanos = t, recentDisplacementMeters = 0.0)
        t += 1_000_000_000L
        processor.onLocation(SpeedObservation(0.0, 0.1, t, SpeedObservationSource.GNSS), nowNanos = t, recentDisplacementMeters = 0.0)
        assertTrue(processor.fusion.isStationaryLocked)
        assertEquals(0.0, processor.speedForDisplay(t)!!, 1e-6)
    }

    @Test
    fun cadenceAndStrideLearningProduceWalkingSpeedAndDecaysWhenStale() {
        val fusion = ImuSpeedFusion()
        // 2 steps per second
        for (i in 1..6) {
            fusion.onStep(i * 500_000_000L)
        }
        assertTrue(fusion.hasMotionEvidence)
        assertTrue(fusion.metersPerSecond > 0.8)

        // Far later without any GNSS or steps -> unavailable & decayed
        val late = 30_000_000_000L
        fusion.decayWithoutGnss(late)
        assertEquals(0.0, fusion.metersPerSecond, 1e-6)

        val live = LiveSpeedProcessor()
        live.onLocation(
            SpeedObservation(3.0, 0.2, 1_000_000_000L, SpeedObservationSource.GNSS),
            nowNanos = 1_000_000_000L,
        )
        assertNull(live.speedForDisplay(20_000_000_000L))
    }

    @Test
    fun liveSpeedHonorsCustomMaxSpeed() {
        val highSpeed = LiveSpeedProcessor(maxSpeedMetersPerSecond = 120.0)
        val t = 1_000_000_000L
        highSpeed.onLocation(
            SpeedObservation(85.0, 0.5, t, SpeedObservationSource.GNSS),
            nowNanos = t,
            recentDisplacementMeters = 85.0,
        )
        val display = highSpeed.speedForDisplay(t)
        assertNotNull(display)
        assertTrue("Expected custom max speed 85 m/s accepted, was $display", display!! > 80.0)
    }
}
