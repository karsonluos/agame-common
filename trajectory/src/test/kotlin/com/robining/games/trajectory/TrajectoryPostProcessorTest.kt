package com.robining.games.trajectory

import com.robining.games.trajectory.filter.TrajectoryPostProcessor
import com.robining.games.trajectory.model.TrajectoryPoint
import com.robining.games.trajectory.model.TrajectorySample
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class TrajectoryPostProcessorTest {

    @Test
    fun smoothAndSimplifyReducesLateralNoiseAndPreservesSegments() {
        val raw = mutableListOf<TrajectoryPoint>()
        // Segment 1: straight east with alternating +/-4m lateral noise
        for (i in 0 until 20) {
            val jitterLat = if (i == 0 || i == 19) 0.0 else if (i % 2 == 0) 0.000036 else -0.000036
            raw += TrajectoryPoint(
                latitude = 31.2300 + jitterLat,
                longitude = 121.4700 + i * 0.00010,
                altitudeMeters = 10.0 + i * 0.5,
                speedMetersPerSecond = 3.0,
                timestampMillis = 1_000_000L + i * 1_000L,
                accuracyMeters = 6f,
                startsSegment = i == 0,
            )
        }
        // Segment 2: 200m north
        for (i in 0 until 10) {
            raw += TrajectoryPoint(
                latitude = 31.2320,
                longitude = 121.4700 + i * 0.00010,
                altitudeMeters = 20.0,
                speedMetersPerSecond = 3.0,
                timestampMillis = 1_050_000L + i * 1_000L,
                accuracyMeters = 5f,
                startsSegment = i == 0,
            )
        }

        val processed = TrajectoryPostProcessor.smoothAndSimplify(raw)
        assertTrue(processed.size < raw.size)
        assertEquals(2, processed.count { it.startsSegment })
        val seg1MaxDev = processed.takeWhile { it.latitude < 31.2310 }
            .maxOf { abs(it.latitude - 31.2300) }
        assertTrue("RTS smoothing should attenuate +/-0.000036 jitter, was $seg1MaxDev", seg1MaxDev < 0.00003)

        val metrics = TrajectoryPostProcessor.recalculateMetrics(processed)
        assertTrue(metrics.distanceMeters > 200.0)
        assertTrue(metrics.totalAscentMeters > 0.0)
        assertEquals(0.0, metrics.points.first { it.latitude > 31.2315 }.distanceDeltaMeters, 1e-6)
    }

    @Test
    fun canJoinRecordingRecoveryChecksTimeDistanceAndAccuracy() {
        val prev = TrajectoryPoint(
            latitude = 31.2300,
            longitude = 121.4700,
            timestampMillis = 10_000L,
            accuracyMeters = 8f,
        )
        val closeNext = TrajectorySample(
            latitude = 31.23005,
            longitude = 121.4700,
            timestampMillis = 15_000L,
            elapsedRealtimeNanos = 15_000_000_000L,
            accuracyMeters = 10f,
        )
        val farNext = closeNext.copy(latitude = 31.2310)
        val coarseNext = closeNext.copy(accuracyMeters = 35f)
        assertTrue(TrajectoryPostProcessor.canJoinRecordingRecovery(prev, closeNext))
        assertFalse(TrajectoryPostProcessor.canJoinRecordingRecovery(prev, farNext))
        assertFalse(TrajectoryPostProcessor.canJoinRecordingRecovery(prev, coarseNext))
    }

    @Test
    fun smoothAndSimplifyHandlesAntimeridianAndFiltersInvalidCoordinates() {
        val points = listOf(
            TrajectoryPoint(10.0, 179.9980, timestampMillis = 1_000L, accuracyMeters = 4f),
            TrajectoryPoint(10.0, 179.9985, timestampMillis = 2_000L, accuracyMeters = 4f),
            TrajectoryPoint(10.0, 179.9990, timestampMillis = 3_000L, accuracyMeters = 4f),
            TrajectoryPoint(10.0, 179.9995, timestampMillis = 4_000L, accuracyMeters = 4f),
            TrajectoryPoint(10.0, -179.9995, timestampMillis = 5_000L, accuracyMeters = 4f),
            TrajectoryPoint(10.0, -179.9990, timestampMillis = 6_000L, accuracyMeters = 4f),
            TrajectoryPoint(Double.NaN, 120.0, timestampMillis = 7_000L, accuracyMeters = 4f),
            TrajectoryPoint(10.0, -179.9980, timestampMillis = 8_000L, accuracyMeters = 4f),
        )
        val processed = TrajectoryPostProcessor.smoothAndSimplify(points)
        assertTrue(processed.all { it.hasValidCoordinate() })
        assertTrue(processed.all { kotlin.math.abs(it.longitude) > 179.99 })
        assertTrue(processed.last().startsSegment)
    }
}
