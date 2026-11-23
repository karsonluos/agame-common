package com.robining.games.trajectory.model

import com.robining.games.trajectory.speed.SpeedObservation

/** Platform-neutral geographic coordinate in the WGS-84 datum. */
public data class GeoPoint(
    public val latitude: Double,
    public val longitude: Double,
) {
    public fun isValid(): Boolean =
        latitude.isFinite() && longitude.isFinite() &&
            latitude in -90.0..90.0 && longitude in -180.0..180.0
}

/**
 * Platform-neutral location fix fed into the online trajectory pipeline.
 *
 * [timestampMillis] is the UTC fix time persisted on recorded track points.
 * [elapsedRealtimeNanos] is a monotonic clock used for all interval checks.
 */
public data class TrajectorySample(
    public val latitude: Double,
    public val longitude: Double,
    public val altitudeMeters: Double? = null,
    public val accuracyMeters: Float? = null,
    public val timestampMillis: Long,
    public val elapsedRealtimeNanos: Long,
    public val speedMetersPerSecond: Float? = null,
    public val speedAccuracyMetersPerSecond: Float? = null,
    public val courseAccuracyDegrees: Float? = null,
    public val isPreciseSource: Boolean = true,
    public val isFusedSource: Boolean = false,
)

/**
 * Persisted or displayable trajectory vertex in SI units (meters, m/s, millis).
 *
 * Missing altitude or speed is represented by `null` rather than magic sentinel numbers.
 */
public data class TrajectoryPoint(
    public val latitude: Double,
    public val longitude: Double,
    public val altitudeMeters: Double? = null,
    public val speedMetersPerSecond: Double? = null,
    public val timestampMillis: Long = 0L,
    public val accuracyMeters: Float? = null,
    public val distanceDeltaMeters: Double = 0.0,
    public val startsSegment: Boolean = false,
    public val recordingGapBefore: Boolean? = null,
) {
    public fun hasValidCoordinate(): Boolean =
        latitude.isFinite() && longitude.isFinite() &&
            latitude in -90.0..90.0 && longitude in -180.0..180.0
}

/**
 * Three-state motion detector state machine.
 *
 * Explicit [UNCERTAIN] avoids forcing callers to either lock the dot during startup
 * or record drift immediately after stopping.
 */
public enum class MotionState {
    STATIONARY,
    UNCERTAIN,
    MOVING,
}

/** Output of one online step through [com.robining.games.trajectory.filter.TrajectoryProcessor]. */
public data class ProcessedTrajectoryLocation(
    public val latitude: Double,
    public val longitude: Double,
    public val displaySpeedMetersPerSecond: Double,
    public val motionState: MotionState,
    public val positionAvailable: Boolean,
    public val positionAccepted: Boolean,
    public val shouldRecordTrackPoint: Boolean,
    public val startsNewSegment: Boolean = false,
    public val trackPoints: List<TrajectorySample> = emptyList(),
    public val speedObservation: SpeedObservation? = null,
    public val displayAccuracyMeters: Float? = null,
)

/** Display-only dashed chord bridging two disconnected segments. */
public data class TrajectoryGap(
    public val from: TrajectoryPoint,
    public val to: TrajectoryPoint,
)

/** Recomputed distance, speed, and elevation totals for a trajectory. */
public data class TrajectoryMetrics(
    public val points: List<TrajectoryPoint>,
    public val distanceMeters: Double,
    public val maxSpeedMetersPerSecond: Double?,
    public val minSpeedMetersPerSecond: Double?,
    public val currentAltitudeMeters: Double?,
    public val maxAltitudeMeters: Double?,
    public val minAltitudeMeters: Double?,
    public val totalAscentMeters: Double,
    public val totalDescentMeters: Double,
)
