package com.robining.games.location

import com.robining.games.location.policy.AltitudeFusionFilter
import com.robining.games.location.policy.FixSupplementFields
import com.robining.games.location.policy.FixSupplementPolicy
import com.robining.games.location.policy.HeadingFusionPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AltitudeAndHeadingPolicyTest {
    @Test
    fun barometerAltitudeCalibratesToGpsAndTracksPressureDelta() {
        val filter = AltitudeFusionFilter()
        filter.onBarometerPressure(1013.25f) // ~0 m standard
        val initial = filter.resolveAltitude(rawGpsAltitudeMeters = 120.0, timestampMillis = 1_000L)
        assertNotNull(initial)
        assertEquals(120.0, initial!!, 0.01)

        // Pressure drops (~1.2 hPa ≈ +10 m climb), GPS stays noisy at 120 m
        filter.onBarometerPressure(1012.05f)
        val climbed = filter.resolveAltitude(rawGpsAltitudeMeters = 120.0, timestampMillis = 2_000L)
        assertNotNull(climbed)
        assertTrue("Expected baro climb above 128m, was $climbed", climbed!! > 128.0)

        val pressureKpa = filter.resolvePressureKpa(climbed)
        assertNotNull(pressureKpa)
        assertEquals(101.205f, pressureKpa!!, 0.01f)
    }

    @Test
    fun gpsOnlyAltitudeAppliesEmaAndRateClampAndReanchors() {
        val filter = AltitudeFusionFilter()
        val first = filter.resolveAltitude(rawGpsAltitudeMeters = 100.0, timestampMillis = 1_000L)
        assertEquals(100.0, first!!, 0.001)

        // Huge spike +50 m in 1 second should be rate-clamped to <= +2.0 m
        val spiked = filter.resolveAltitude(rawGpsAltitudeMeters = 150.0, timestampMillis = 2_000L)
        assertEquals(102.0, spiked!!, 0.001)

        // After > 30 s gap, re-anchors directly
        val reanchored = filter.resolveAltitude(rawGpsAltitudeMeters = 250.0, timestampMillis = 40_000L)
        assertEquals(250.0, reanchored!!, 0.001)

        val estimatedKpa = filter.resolvePressureKpa(250.0)
        assertNotNull(estimatedKpa)
        assertTrue("Expected estimated sea-level-ish pressure < 101.325 kPa, was $estimatedKpa", estimatedKpa!! < 101.325f)
    }

    @Test
    fun headingFusionPrefersGpsCourseAboveThresholdAndAppliesDeadband() {
        val policy = HeadingFusionPolicy(minCourseSpeedMetersPerSecond = 1.0f, emitDeltaDegrees = 1.5)
        assertEquals(90.0, policy.onCompassBearing(90.0)!!, 0.001)
        // Small jitter below deadband is suppressed
        assertNull(policy.onCompassBearing(91.0))
        // Stationary GPS course does not override compass
        policy.onLocation(speedMetersPerSecond = 0.4f, courseBearingDegrees = 200.0)
        assertEquals(90.0, policy.resolve(90.0), 0.001)
        // Moving above threshold switches to GPS course
        val emitted = policy.onLocation(speedMetersPerSecond = 3.0f, courseBearingDegrees = 200.0)
        assertEquals(200.0, emitted!!, 0.001)
        assertEquals(200.0, policy.resolve(90.0), 0.001)
    }

    @Test
    fun fixSupplementPolicyBackfillsVerticalAccuracy() {
        val native = FixSupplementFields(
            latitude = 31.23,
            longitude = 121.47,
            accuracyMeters = 5f,
            speedMetersPerSecond = 2f,
            speedAccuracyMetersPerSecond = 0.5f,
            altitudeMeters = null,
            elapsedRealtimeMs = 10_000L,
            verticalAccuracyMeters = null,
        )
        val fused = native.copy(altitudeMeters = 42.5, verticalAccuracyMeters = 3.2f)
        val merged = FixSupplementPolicy.merge(native, fused)
        assertEquals(42.5, merged.altitudeMeters!!, 0.001)
        assertEquals(3.2f, merged.verticalAccuracyMeters!!, 0.001f)
    }
}
