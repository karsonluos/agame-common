package com.robining.games.trajectory.geom

import com.robining.games.trajectory.model.GeoPoint
import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** Coordinate datum used by a map renderer or tile source. */
public enum class GeoCoordinateSystem {
    WGS84,
    GCJ02,
}

/** Pure-Kotlin spherical geodesy and WGS-84 ↔ GCJ-02 datum conversions. */
public object GeoMath {
    private const val EARTH_RADIUS_METERS = 6_371_000.0
    private const val PI = Math.PI
    private const val KRASOVSKY_A = 6378245.0
    private const val KRASOVSKY_EE = 0.00669342162296594323

    public fun distanceMeters(
        lat1: Double,
        lon1: Double,
        lat2: Double,
        lon2: Double,
    ): Double {
        val a1 = Math.toRadians(lat1)
        val a2 = Math.toRadians(lat2)
        val dLat = a2 - a1
        val dLon = Math.toRadians(lon2 - lon1)
        val q = (sin(dLat / 2.0).pow(2) + cos(a1) * cos(a2) * sin(dLon / 2.0).pow(2)).coerceIn(0.0, 1.0)
        return EARTH_RADIUS_METERS * 2.0 * asin(sqrt(q))
    }

    public fun normalizeBearingDegrees(degrees: Double): Double =
        (degrees % 360.0 + 360.0) % 360.0

    public fun bearingDifferenceDegrees(a: Double, b: Double): Double =
        abs(normalizeBearingDegrees(a - b + 180.0) - 180.0)

    /** True-north, clockwise heading in `[0.0, 360.0)`. */
    public fun forwardBearingDegrees(
        lat1: Double,
        lon1: Double,
        lat2: Double,
        lon2: Double,
    ): Double {
        val a = Math.toRadians(lat1)
        val b = Math.toRadians(lat2)
        val dLon = Math.toRadians(lon2 - lon1)
        return normalizeBearingDegrees(
            Math.toDegrees(
                atan2(
                    sin(dLon) * cos(b),
                    cos(a) * sin(b) - sin(a) * cos(b) * cos(dLon),
                ),
            ),
        )
    }

    public fun isOutsideChina(latitude: Double, longitude: Double): Boolean =
        longitude !in 72.004..137.8347 || latitude !in 0.8293..55.8271

    /** Projects WGS-84 to [target]. For [GeoCoordinateSystem.GCJ02], points outside China are returned unchanged. */
    public fun fromWgs84(
        latitude: Double,
        longitude: Double,
        target: GeoCoordinateSystem,
    ): GeoPoint = when (target) {
        GeoCoordinateSystem.WGS84 -> GeoPoint(latitude, longitude)
        GeoCoordinateSystem.GCJ02 -> wgs84ToGcj02(latitude, longitude)
    }

    /** Inverse-projects from [source] back to WGS-84. */
    public fun toWgs84(
        latitude: Double,
        longitude: Double,
        source: GeoCoordinateSystem,
    ): GeoPoint = when (source) {
        GeoCoordinateSystem.WGS84 -> GeoPoint(latitude, longitude)
        GeoCoordinateSystem.GCJ02 -> gcj02ToWgs84(latitude, longitude)
    }

    public fun wgs84ToGcj02(latitude: Double, longitude: Double): GeoPoint {
        if (isOutsideChina(latitude, longitude)) return GeoPoint(latitude, longitude)
        val dLat = transformLatitude(longitude - 105.0, latitude - 35.0)
        val dLon = transformLongitude(longitude - 105.0, latitude - 35.0)
        val radLat = latitude / 180.0 * PI
        val magic = 1.0 - KRASOVSKY_EE * sin(radLat) * sin(radLat)
        val sqrtMagic = sqrt(magic)
        val adjustedLat = dLat * 180.0 / ((KRASOVSKY_A * (1.0 - KRASOVSKY_EE)) / (magic * sqrtMagic) * PI)
        val adjustedLon = dLon * 180.0 / (KRASOVSKY_A / sqrtMagic * cos(radLat) * PI)
        return GeoPoint(latitude + adjustedLat, longitude + adjustedLon)
    }

    public fun gcj02ToWgs84(latitude: Double, longitude: Double): GeoPoint {
        if (isOutsideChina(latitude, longitude)) return GeoPoint(latitude, longitude)
        var estLat = latitude
        var estLon = longitude
        repeat(6) {
            val converted = wgs84ToGcj02(estLat, estLon)
            estLat += latitude - converted.latitude
            estLon += longitude - converted.longitude
        }
        return GeoPoint(estLat, estLon)
    }

    private fun transformLatitude(x: Double, y: Double): Double {
        var value = -100.0 + 2.0 * x + 3.0 * y + 0.2 * y * y + 0.1 * x * y + 0.2 * sqrt(abs(x))
        value += (20.0 * sin(6.0 * x * PI) + 20.0 * sin(2.0 * x * PI)) * 2.0 / 3.0
        value += (20.0 * sin(y * PI) + 40.0 * sin(y / 3.0 * PI)) * 2.0 / 3.0
        value += (160.0 * sin(y / 12.0 * PI) + 320.0 * sin(y * PI / 30.0)) * 2.0 / 3.0
        return value
    }

    private fun transformLongitude(x: Double, y: Double): Double {
        var value = 300.0 + x + 2.0 * y + 0.1 * x * x + 0.1 * x * y + 0.1 * sqrt(abs(x))
        value += (20.0 * sin(6.0 * x * PI) + 20.0 * sin(2.0 * x * PI)) * 2.0 / 3.0
        value += (20.0 * sin(x * PI) + 40.0 * sin(x / 3.0 * PI)) * 2.0 / 3.0
        value += (150.0 * sin(x / 12.0 * PI) + 300.0 * sin(x / 30.0 * PI)) * 2.0 / 3.0
        return value
    }
}

public data class CoursePosition(
    public val latitude: Double,
    public val longitude: Double,
    public val accuracyMeters: Float?,
    public val timeNanos: Long,
)

/** Estimates true-north travel course from accepted positions with reversal protection. */
public class TravelCourse {
    private val positions = ArrayDeque<CoursePosition>()
    private var latestNanos: Long = Long.MIN_VALUE

    public fun hasFreshFix(nowNanos: Long): Boolean =
        latestNanos != Long.MIN_VALUE && nowNanos - latestNanos in 0L..3_000_000_000L

    public fun reset() {
        positions.clear()
        latestNanos = Long.MIN_VALUE
    }

    public fun update(
        position: CoursePosition,
        receiverBearing: Double?,
        discontinuity: Boolean,
    ): Double? {
        if (position.timeNanos <= latestNanos) return null
        if (discontinuity || !hasFreshFix(position.timeNanos)) positions.clear()
        latestNanos = position.timeNanos
        val accuracy = position.accuracyMeters?.takeIf { it > 0f && it <= 20f }
        if (accuracy == null) {
            positions.clear()
            return receiverBearing
        }
        positions.addLast(position)
        while (position.timeNanos - positions.first().timeNanos > 6_000_000_000L || positions.size > 24) {
            positions.removeFirst()
        }
        if (positions.size < 2) return receiverBearing
        val lastStep = positions[positions.lastIndex - 1]
        val lastStepMeters = distance(lastStep, position)
        if (lastStepMeters < 0.15) return receiverBearing
        val recentBearing = if (lastStepMeters >= maxOf(0.75, accuracy * 0.2)) {
            bearing(lastStep, position)
        } else {
            null
        }
        var pathLength = 0.0
        var after = position
        for (i in positions.lastIndex - 1 downTo 0) {
            val before = positions[i]
            pathLength += distance(before, after)
            after = before
            val displacement = distance(before, position)
            val minimum = maxOf(1.5, 0.5 * hypot(before.accuracyMeters!!.toDouble(), accuracy.toDouble()))
            if (position.timeNanos - before.timeNanos < 500_000_000L ||
                displacement < minimum || displacement < pathLength * 0.7
            ) continue
            val course = bearing(before, position)
            if (recentBearing != null && GeoMath.bearingDifferenceDegrees(recentBearing, course) >= 90.0) continue
            return course
        }
        return receiverBearing?.takeIf {
            recentBearing == null || GeoMath.bearingDifferenceDegrees(recentBearing, it) < 90.0
        }
    }

    private fun bearing(from: CoursePosition, to: CoursePosition): Double =
        GeoMath.forwardBearingDegrees(from.latitude, from.longitude, to.latitude, to.longitude)

    private fun distance(from: CoursePosition, to: CoursePosition): Double =
        GeoMath.distanceMeters(from.latitude, from.longitude, to.latitude, to.longitude)
}
