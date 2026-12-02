package com.robining.games.sportui.tracks

import com.robining.games.map.MapCoordinate
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

data class SportRetraceProgress(
    val nearestIndex: Int,
    val gapMeters: Double,
    val remainingMeters: Double,
    val arrived: Boolean,
)

data class SportGuidanceGeometry(
    val distanceMeters: Double,
    val bearingDegrees: Double?,
)

/**
 * Pure Kotlin geographic, retrace, guidance, and playback-timeline math helpers.
 */
object SportTrackGeometry {
    private const val EARTH_RADIUS_METERS = 6_371_008.8
    private const val MAX_PLAYBACK_PAUSE_SECONDS = 10.0

    fun geographicDistanceMeters(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val a1 = Math.toRadians(lat1)
        val a2 = Math.toRadians(lat2)
        val dLat = a2 - a1
        val dLng = Math.toRadians(lng2 - lng1)
        val hav = (sin(dLat / 2.0).pow(2) + cos(a1) * cos(a2) * sin(dLng / 2.0).pow(2)).coerceIn(0.0, 1.0)
        return 2.0 * EARTH_RADIUS_METERS * asin(sqrt(hav))
    }

    /** Great-circle distance and initial bearing (0..360°) in WGS-84. */
    fun guidanceGeometry(
        fromLat: Double,
        fromLng: Double,
        toLat: Double,
        toLng: Double,
    ): SportGuidanceGeometry? {
        if (!listOf(fromLat, fromLng, toLat, toLng).all(Double::isFinite) ||
            fromLat !in -90.0..90.0 || toLat !in -90.0..90.0 ||
            fromLng !in -180.0..180.0 || toLng !in -180.0..180.0
        ) return null
        val a = Math.toRadians(fromLat)
        val b = Math.toRadians(toLat)
        val dl = Math.toRadians(toLng - fromLng)
        val dLat = b - a
        val hav = (sin(dLat / 2.0).pow(2) + cos(a) * cos(b) * sin(dl / 2.0).pow(2)).coerceIn(0.0, 1.0)
        val distance = EARTH_RADIUS_METERS * 2.0 * atan2(sqrt(hav), sqrt(1.0 - hav))
        if (distance < 0.01) return SportGuidanceGeometry(distanceMeters = distance, bearingDegrees = null)
        val bearing = Math.toDegrees(atan2(sin(dl) * cos(b), cos(a) * sin(b) - sin(a) * cos(b) * cos(dl)))
        return SportGuidanceGeometry(distanceMeters = distance, bearingDegrees = (bearing + 360.0) % 360.0)
    }

    fun guidanceSeconds(distanceMeters: Double, speedMetersPerSecond: Double?): Long? {
        if (!distanceMeters.isFinite() || distanceMeters < 0.0 ||
            speedMetersPerSecond == null || !speedMetersPerSecond.isFinite() || speedMetersPerSecond <= 0.0
        ) return null
        val seconds = distanceMeters / speedMetersPerSecond
        return if (seconds.isFinite() && seconds <= 315_360_000.0) seconds.toLong() else null
    }

    fun isMovingAway(previousMeters: Double?, currentMeters: Double, thresholdMeters: Double = 10.0): Boolean =
        previousMeters != null && previousMeters.isFinite() && previousMeters > 0.0 &&
            currentMeters.isFinite() && currentMeters >= 100.0 &&
            currentMeters - previousMeters > thresholdMeters

    /**
     * Builds a real-time playback timeline (in seconds) for route points, capping
     * pause gaps between segments so 1× playback never stalls indefinitely.
     */
    fun playbackTimeline(
        timestampsMillis: List<Long>,
        segmentStarts: List<Boolean> = emptyList(),
        maxPauseSeconds: Double = MAX_PLAYBACK_PAUSE_SECONDS,
    ): DoubleArray {
        if (timestampsMillis.isEmpty()) return DoubleArray(0)
        val timeline = DoubleArray(timestampsMillis.size)
        for (index in 1 until timestampsMillis.size) {
            val raw = (timestampsMillis[index] - timestampsMillis[index - 1]) / 1_000.0
            val startsSegment = segmentStarts.getOrNull(index) == true
            val step = if (startsSegment) raw.coerceIn(0.0, maxPauseSeconds) else raw.coerceAtLeast(0.0)
            timeline[index] = timeline[index - 1] + step
        }
        return timeline
    }

    /** Maps elapsed playback seconds onto a floating-point sample index. */
    fun playbackIndexAt(timeline: DoubleArray, seconds: Double): Float {
        if (timeline.size < 2) return 0f
        val total = timeline.last()
        if (total <= 0.0) return 0f
        val target = seconds.coerceIn(0.0, total)
        var low = 0
        var high = timeline.lastIndex
        while (low < high) {
            val mid = (low + high) / 2
            if (timeline[mid] < target) low = mid + 1 else high = mid
        }
        val upper = low.coerceAtLeast(1)
        val span = timeline[upper] - timeline[upper - 1]
        val fraction = if (span <= 0.0) 0.0 else (target - timeline[upper - 1]) / span
        return (upper - 1 + fraction).toFloat().coerceIn(0f, timeline.lastIndex.toFloat())
    }

    /**
     * Computes nearest route point and remaining distance along the route for retrace navigation.
     */
    fun retraceProgress(
        points: List<MapCoordinate>,
        segmentStarts: List<Boolean>,
        currentLat: Double,
        currentLng: Double,
        toEnd: Boolean,
        arrivalAlongThresholdMeters: Double = 15.0,
        arrivalEndpointThresholdMeters: Double = 30.0,
    ): SportRetraceProgress? {
        if (points.isEmpty() || !currentLat.isFinite() || !currentLng.isFinite() ||
            currentLat !in -90.0..90.0 || currentLng !in -180.0..180.0
        ) return null
        var nearest = 0
        var gap = Double.POSITIVE_INFINITY
        val cumulative = DoubleArray(points.size)
        points.forEachIndexed { index, point ->
            val distance = geographicDistanceMeters(currentLat, currentLng, point.latitude, point.longitude)
            if (distance < gap) {
                gap = distance
                nearest = index
            }
            if (index > 0) {
                val prev = points[index - 1]
                val startsSeg = segmentStarts.getOrNull(index) == true
                cumulative[index] = cumulative[index - 1] + if (startsSeg) {
                    0.0
                } else {
                    geographicDistanceMeters(prev.latitude, prev.longitude, point.latitude, point.longitude)
                }
            }
        }
        val along = if (toEnd) cumulative.last() - cumulative[nearest] else cumulative[nearest]
        val target = if (toEnd) points.last() else points.first()
        val endpointDistance = geographicDistanceMeters(currentLat, currentLng, target.latitude, target.longitude)
        return SportRetraceProgress(
            nearestIndex = nearest,
            gapMeters = gap,
            remainingMeters = gap + along,
            arrived = along < arrivalAlongThresholdMeters && endpointDistance < arrivalEndpointThresholdMeters,
        )
    }
}
