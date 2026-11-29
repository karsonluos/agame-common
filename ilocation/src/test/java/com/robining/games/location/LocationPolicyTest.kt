package com.robining.games.location

import com.robining.games.location.api.LocationSample
import com.robining.games.location.policy.FixSupplementFields
import com.robining.games.location.policy.FixSupplementPolicy
import com.robining.games.location.policy.LocationFix
import com.robining.games.location.policy.LocationFixPolicy
import com.robining.games.location.policy.LocationGeoMath
import com.robining.games.location.sensor.MotionTracer
import com.robining.games.location.sensor.StepCounterBatches
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LocationPolicyTest {

    @Test
    fun locationFixPolicyRejectsStaleOutOfOrderAndCoarseOverFreshGps() {
        val now = 100_000L
        val gps = LocationFix(31.23, 121.47, accuracyMeters = 6f, timestampMs = now - 1_000L, fromGps = true, elapsedRealtimeMillis = now - 1_000L)
        assertTrue(LocationFixPolicy.shouldAccept(gps, previous = null, nowMs = now, nowElapsedMillis = now))

        // Stale > 60s
        val stale = gps.copy(timestampMs = now - 65_000L, elapsedRealtimeMillis = now - 65_000L)
        assertFalse(LocationFixPolicy.shouldAccept(stale, previous = gps, nowMs = now, nowElapsedMillis = now))

        // Out-of-order monotonic timestamp
        val earlier = gps.copy(elapsedRealtimeMillis = now - 2_000L)
        assertFalse(LocationFixPolicy.shouldAccept(earlier, previous = gps, nowMs = now, nowElapsedMillis = now))

        // Coarse network fix must not override fresh GPS
        val coarseNetwork = LocationFix(31.2301, 121.4701, accuracyMeters = 45f, timestampMs = now, fromGps = false, elapsedRealtimeMillis = now)
        assertFalse(LocationFixPolicy.shouldAccept(coarseNetwork, previous = gps, nowMs = now, nowElapsedMillis = now))

        // Sub-second duplicate stationary jitter rejected
        val repeatJitter = gps.copy(timestampMs = now - 500L, elapsedRealtimeMillis = now - 500L)
        assertFalse(LocationFixPolicy.shouldAccept(repeatJitter, previous = gps, nowMs = now, nowElapsedMillis = now))
    }

    @Test
    fun fixSupplementPolicyBackfillsOnlyMissingFieldsWithinPairingWindow() {
        val native = FixSupplementFields(31.23, 121.47, 5f, null, null, null, elapsedRealtimeMs = 10_000L)
        val fused = FixSupplementFields(31.23001, 121.47, 8f, 2.5f, 0.3f, 15.0, elapsedRealtimeMs = 10_400L)
        val merged = FixSupplementPolicy.merge(native, fused)
        assertEquals(2.5f, merged.speedMetersPerSecond)
        assertEquals(0.3f, merged.speedAccuracyMetersPerSecond)
        assertEquals(15.0, merged.altitudeMeters!!, 1e-6)

        // Existing native speed is never overwritten
        val nativeWithSpeed = native.copy(speedMetersPerSecond = 1.8f, speedAccuracyMetersPerSecond = 0.2f)
        val kept = FixSupplementPolicy.merge(nativeWithSpeed, fused)
        assertEquals(1.8f, kept.speedMetersPerSecond)

        // Too far in time -> speed not adopted
        val staleFused = fused.copy(elapsedRealtimeMs = 12_000L)
        assertNull(FixSupplementPolicy.merge(native, staleFused).speedMetersPerSecond)
    }

    @Test
    fun stepCounterBatchesComputesDeltasAndRejectsResets() {
        val batches = StepCounterBatches()
        assertNull(batches.add(100f, 1_000_000_000L)) // baseline
        val batch = batches.add(105f, 3_000_000_000L)
        assertNotNull(batch)
        assertEquals(5, batch!!.count)
        assertEquals(1_000_000_000L, batch.startNanos)
        assertEquals(3_000_000_000L, batch.endNanos)
        assertNull(batches.add(10f, 4_000_000_000L)) // reset
    }

    @Test
    fun locationSampleAndGeoMathStaySelfContainedWithoutTrajectoryDependency() {
        val sample = LocationSample(
            latitude = 31.23,
            longitude = 121.47,
            altitudeMeters = 20.0,
            accuracyMeters = 4f,
            recordedAtMillis = 1_700_000_000_000L,
            elapsedRealtimeNanos = 5_000_000_000L,
            speedMetersPerSecond = 1.5f,
            speedAccuracyMetersPerSecond = 0.2f,
            bearingDegrees = 90.0,
            courseAccuracyDegrees = 5f,
            isPreciseSource = true,
            providerName = "gps",
        )
        assertTrue(sample.isPreciseSource)
        assertFalse(sample.isMock)
        assertTrue(sample.copy(isMock = true).isMock)

        val (gcjLat, gcjLon) = LocationGeoMath.wgs84ToGcj02(31.2304, 121.4737)
        assertFalse(gcjLat == 31.2304 && gcjLon == 121.4737)
        val (wgsLat, wgsLon) = LocationGeoMath.gcj02ToWgs84(gcjLat, gcjLon)
        assertEquals(31.2304, wgsLat, 1e-5)
        assertEquals(121.4737, wgsLon, 1e-5)

        val traced = mutableListOf<String>()
        val batches = StepCounterBatches(MotionTracer { tag, message -> traced += "$tag:${message()}" })
        batches.add(10f, 1_000_000_000L)
        assertTrue(traced.any { it.startsWith("STEP-COUNTER:") })
    }
}
