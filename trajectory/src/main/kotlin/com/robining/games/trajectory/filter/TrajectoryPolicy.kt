package com.robining.games.trajectory.filter

import com.robining.games.trajectory.geom.GeoMath
import com.robining.games.trajectory.model.TrajectorySample
import kotlin.math.sqrt

/**
 * Bounds for one trajectory-processing profile.
 * Accuracy and sampling limits are configurable for high-accuracy vs. low-power recording.
 */
public data class TrajectoryPolicy(
    public val maxAccuracyMeters: Float = 50f,
    public val maxSpeedMetersPerSecond: Double = 60.0,
    public val maxSpeedAccuracyMetersPerSecond: Float = 3f,
    public val minTrackPointDistanceMeters: Double = 2.0,
    public val maxAdaptiveTrackDistanceMeters: Double = 8.0,
    public val reacquireAfterNanos: Long = 8_000_000_000L,
    public val maxFilterPositionStdMeters: Double = 50.0,
) {
    public fun validPosition(latitude: Double, longitude: Double, accuracy: Float?): Boolean =
        latitude.isFinite() && longitude.isFinite() &&
            latitude in -90.0..90.0 && longitude in -180.0..180.0 &&
            (accuracy == null || accuracy in 0f..maxAccuracyMeters)

    public fun validSpeed(sample: TrajectorySample): Float? {
        val speed = sample.speedMetersPerSecond ?: return null
        val accuracy = sample.speedAccuracyMetersPerSecond
        return speed.takeIf {
            it.isFinite() && it >= 0f && it <= maxSpeedMetersPerSecond &&
                (accuracy == null ||
                    accuracy.isFinite() && accuracy in 0f..maxSpeedAccuracyMetersPerSecond)
        }
    }

    public fun uncertainty(first: Float?, second: Float?): Double {
        val a = first?.toDouble() ?: UNKNOWN_ACCURACY_METERS
        val b = second?.toDouble() ?: UNKNOWN_ACCURACY_METERS
        return 3.0 * sqrt(a * a + b * b)
    }

    /**
     * Converts reported 68% circular horizontal accuracy radius into per-axis 1σ (`σ ≈ 0.66r`).
     */
    public fun positionStdMeters(accuracyMeters: Float?): Double {
        val radius = accuracyMeters?.takeIf { it.isFinite() && it > 0f }?.toDouble()
            ?: UNKNOWN_ACCURACY_METERS
        return (radius * CIRCULAR_RADIUS_TO_AXIAL_SIGMA)
            .coerceIn(MIN_POSITION_STD_METERS, maxFilterPositionStdMeters)
    }

    public companion object {
        public const val UNKNOWN_ACCURACY_METERS: Double = 12.0
        public const val MIN_POSITION_STD_METERS: Double = 2.0

        /** 68% Rayleigh circular radius to per-axis 1σ conversion factor (`1 / 1.51`). */
        public const val CIRCULAR_RADIUS_TO_AXIAL_SIGMA: Double = 0.66

        /** Default profile tuned for walking, running, hiking and cycling. */
        public val OUTDOOR_DEFAULT: TrajectoryPolicy = TrajectoryPolicy()

        /** High-speed profile tuned for driving/rail speedometers (up to 150 m/s ≈ 540 km/h). */
        public val VEHICLE: TrajectoryPolicy = TrajectoryPolicy(
            maxAccuracyMeters = 35f,
            maxSpeedMetersPerSecond = 150.0,
            maxSpeedAccuracyMetersPerSecond = 3f,
            minTrackPointDistanceMeters = 5.0,
            maxAdaptiveTrackDistanceMeters = 20.0,
            reacquireAfterNanos = 15_000_000_000L,
        )

        public fun distance(aLat: Double, aLon: Double, bLat: Double, bLon: Double): Double =
            GeoMath.distanceMeters(aLat, aLon, bLat, bLon)
    }
}
