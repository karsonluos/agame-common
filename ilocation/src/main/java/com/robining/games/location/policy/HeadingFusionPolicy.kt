package com.robining.games.location.policy

import kotlin.math.abs

/**
 * Resolves heading between GNSS course-over-ground and device compass:
 * - While moving at or above [minCourseSpeedMetersPerSecond] with a valid GNSS course,
 *   prefers course-over-ground (independent of phone mount orientation).
 * - While stationary or slow, falls back to device compass bearing.
 * - Applies angular deadband [emitDeltaDegrees] to avoid high-frequency UI churn.
 */
public class HeadingFusionPolicy(
    private val minCourseSpeedMetersPerSecond: Float = DEFAULT_MIN_COURSE_SPEED_METERS_PER_SECOND,
    private val emitDeltaDegrees: Double = DEFAULT_EMIT_DELTA_DEGREES,
) {
    private var latestSpeedMetersPerSecond: Float = 0f
    private var latestCourseBearingDegrees: Double? = null
    private var latestCompassDegrees: Double? = null
    private var lastEmittedDegrees: Double? = null

    /** Updates motion context from an incoming GNSS sample; returns a heading if it should be emitted. */
    @Synchronized
    public fun onLocation(
        speedMetersPerSecond: Float?,
        courseBearingDegrees: Double?,
    ): Double? {
        if (speedMetersPerSecond != null && speedMetersPerSecond.isFinite() && speedMetersPerSecond >= 0f) {
            latestSpeedMetersPerSecond = speedMetersPerSecond
        }
        if (courseBearingDegrees != null && courseBearingDegrees.isFinite()) {
            latestCourseBearingDegrees = normalizeDegrees(courseBearingDegrees)
        }
        val compass = latestCompassDegrees
        val resolved = if (compass != null) {
            resolve(compass)
        } else {
            latestCourseBearingDegrees?.takeIf {
                latestSpeedMetersPerSecond >= minCourseSpeedMetersPerSecond
            } ?: return null
        }
        return maybeEmit(resolved)
    }

    /** Updates compass azimuth; returns a heading if it crosses [emitDeltaDegrees]. */
    @Synchronized
    public fun onCompassBearing(compassDegrees: Double): Double? {
        if (!compassDegrees.isFinite()) return null
        val normalized = normalizeDegrees(compassDegrees)
        latestCompassDegrees = normalized
        return maybeEmit(resolve(normalized))
    }

    /** Resolves current heading without mutating emit deadband state. */
    @Synchronized
    public fun resolve(compassDegrees: Double): Double {
        val course = latestCourseBearingDegrees
        return if (latestSpeedMetersPerSecond >= minCourseSpeedMetersPerSecond && course != null) {
            course
        } else {
            normalizeDegrees(compassDegrees)
        }
    }

    @Synchronized
    public fun reset() {
        latestSpeedMetersPerSecond = 0f
        latestCourseBearingDegrees = null
        latestCompassDegrees = null
        lastEmittedDegrees = null
    }

    private fun maybeEmit(resolved: Double): Double? {
        val prev = lastEmittedDegrees
        if (prev == null || angularDeltaDegrees(prev, resolved) >= emitDeltaDegrees) {
            lastEmittedDegrees = resolved
            return resolved
        }
        return null
    }

    public companion object {
        public const val DEFAULT_MIN_COURSE_SPEED_METERS_PER_SECOND: Float = 1.0f
        public const val DEFAULT_EMIT_DELTA_DEGREES: Double = 1.5

        public fun normalizeDegrees(degrees: Double): Double =
            ((degrees % 360.0) + 360.0) % 360.0

        public fun angularDeltaDegrees(fromDegrees: Double, toDegrees: Double): Double =
            abs(((toDegrees - fromDegrees + 540.0) % 360.0) - 180.0)
    }
}
