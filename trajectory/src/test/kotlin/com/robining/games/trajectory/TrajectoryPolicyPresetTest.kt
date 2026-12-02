package com.robining.games.trajectory

import com.robining.games.trajectory.filter.TrajectoryPolicy
import com.robining.games.trajectory.model.TrajectorySample
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class TrajectoryPolicyPresetTest {
    @Test
    fun vehiclePresetAcceptsHighwaySpeedsRejectedByOutdoorDefault() {
        val highSpeedSample = TrajectorySample(
            latitude = 31.23,
            longitude = 121.47,
            altitudeMeters = 10.0,
            accuracyMeters = 8f,
            timestampMillis = 1_000L,
            elapsedRealtimeNanos = 1_000_000_000L,
            speedMetersPerSecond = 80f, // 288 km/h
            speedAccuracyMetersPerSecond = 1f,
        )
        assertNull(TrajectoryPolicy.OUTDOOR_DEFAULT.validSpeed(highSpeedSample))
        assertNotNull(TrajectoryPolicy.VEHICLE.validSpeed(highSpeedSample))
        assertEquals(80f, TrajectoryPolicy.VEHICLE.validSpeed(highSpeedSample)!!, 0.001f)
    }
}
