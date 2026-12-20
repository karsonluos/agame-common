package com.robining.games.trajectory.geom

import com.robining.games.trajectory.model.GeoPoint
import com.robining.games.trajectory.model.TrajectoryGap
import com.robining.games.trajectory.model.TrajectoryPoint
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt

public data class RouteCameraEstimate(
    public val latitude: Double,
    public val longitude: Double,
    public val zoom: Double,
)

public data class PreviewPoint(
    public val x: Double,
    public val y: Double,
)

public data class RouteDirectionArrow(
    public val point: GeoPoint,
    public val bearingDegrees: Double,
)

public data class RetraceProgress(
    public val nearestIndex: Int,
    public val gapMeters: Double,
    public val remainingMeters: Double,
    public val arrived: Boolean,
)

public data class RoutePlaybackProgress(
    public val completedSegments: Int,
    public val fraction: Double,
) {
    public fun fractionFor(segmentIndex: Int): Double = when {
        segmentIndex < completedSegments -> 1.0
        segmentIndex == completedSegments -> fraction.coerceIn(0.0, 1.0)
        else -> 0.0
    }
}

public data class RoutePlaybackCursor(
    public val point: GeoPoint,
    public val bearingDegrees: Double?,
    public val progress: RoutePlaybackProgress,
)

/**
 * Pure-Kotlin route geometry utilities: segmentation, gap chords, isolated spike removal,
 * Douglas-Peucker simplification, monotone Fritsch-Carlson Catmull-Rom resampling,
 * antimeridian-safe bounds, direction arrow sampling, and playback timeline helpers.
 */
public object RouteGeometry {
    public const val MAX_SMOOTHED_POINTS: Int = 24_000
    public const val DEFAULT_SIMPLIFY_TOLERANCE_METERS: Double = 2.0
    public const val DEFAULT_SAMPLE_SPACING_METERS: Double = 2.5
    private const val MIN_SMOOTH_LENGTH_METERS = 6.0
    public const val MAX_PLAYBACK_PAUSE_SECONDS: Double = 10.0
    private const val ARROW_MAX_COUNT = 36
    private const val ARROW_MIN_SPACING_PX = 64.0
    private const val ARROW_SKIP_TURN_DEGREES = 60.0

    public fun splitSegments(points: List<TrajectoryPoint>): List<List<TrajectoryPoint>> {
        val segments = mutableListOf<MutableList<TrajectoryPoint>>()
        var start = true
        points.forEach { point ->
            if (!point.hasValidCoordinate()) {
                start = true
            } else {
                if (start || point.startsSegment) segments.add(mutableListOf())
                segments.last().add(point)
                start = false
            }
        }
        return segments
    }

    /** Detects plausible display-only dashed chords between interrupted segments. */
    public fun displayGaps(points: List<TrajectoryPoint>): List<TrajectoryGap> =
        points.zipWithNext().mapNotNull { (from, to) ->
            if (!to.startsSegment || to.recordingGapBefore == false ||
                !from.hasValidCoordinate() || !to.hasValidCoordinate()
            ) return@mapNotNull null
            val elapsedMillis = to.timestampMillis - from.timestampMillis
            if (from.timestampMillis <= 0L || elapsedMillis !in 1L..7_200_000L) return@mapNotNull null
            val distance = GeoMath.distanceMeters(from.latitude, from.longitude, to.latitude, to.longitude)
            if (distance <= 0.0 || distance > minOf(100_000.0, elapsedMillis * 0.060 + 25.0)) {
                return@mapNotNull null
            }
            if (to.recordingGapBefore == null) {
                val a = from.accuracyMeters?.takeIf { it.isFinite() && it > 0f } ?: return@mapNotNull null
                val b = to.accuracyMeters?.takeIf { it.isFinite() && it > 0f } ?: return@mapNotNull null
                if (!(elapsedMillis <= 15_000L && distance <= 25.0) && maxOf(a, b) <= 20f) {
                    return@mapNotNull null
                }
            }
            TrajectoryGap(from, to)
        }

    /** Removes isolated GPS ping-pong spikes while preserving genuine switchbacks and out-and-back routes. */
    public fun removeIsolatedSpikes(points: List<TrajectoryPoint>): List<TrajectoryPoint> {
        if (points.size < 3) return points
        val remove = BooleanArray(points.size)
        for (index in 1 until points.lastIndex) {
            val previous = points[index - 1]
            val current = points[index]
            val next = points[index + 1]
            if (current.startsSegment || next.startsSegment) continue
            if (!previous.hasValidCoordinate() || !current.hasValidCoordinate() || !next.hasValidCoordinate()) continue

            val before = GeoMath.distanceMeters(previous.latitude, previous.longitude, current.latitude, current.longitude)
            val after = GeoMath.distanceMeters(current.latitude, current.longitude, next.latitude, next.longitude)
            val direct = GeoMath.distanceMeters(previous.latitude, previous.longitude, next.latitude, next.longitude)
            val longestLeg = max(before, after)
            if (longestLeg < 20.0 || direct >= longestLeg * 0.35) continue

            val detour = before + after - direct
            val spanMs = next.timestampMillis - previous.timestampMillis
            val timedSpike = spanMs in 1L..15_000L && detour > 30.0 &&
                (before + after) / (spanMs / 1_000.0) > 12.0
            val untimedLargeSpike = spanMs <= 0L && detour > 80.0
            if (timedSpike || untimedLargeSpike) remove[index] = true
        }
        return if (remove.none { it }) points else points.filterIndexed { index, _ -> !remove[index] }
    }

    /** Douglas-Peucker simplification in a local equirectangular metre plane. */
    public fun simplify(
        points: List<TrajectoryPoint>,
        toleranceMeters: Double = DEFAULT_SIMPLIFY_TOLERANCE_METERS,
    ): List<TrajectoryPoint> {
        if (points.size < 3 || toleranceMeters <= 0.0) return points
        val size = points.size
        val x = DoubleArray(size)
        val y = DoubleArray(size)
        val originLon = points[size / 2].longitude
        val cosLat = cos(Math.toRadians(points[size / 2].latitude)).coerceAtLeast(0.001)
        for (i in points.indices) {
            val deltaLon = ((points[i].longitude - originLon + 540.0) % 360.0) - 180.0
            x[i] = deltaLon * 111_320.0 * cosLat
            y[i] = points[i].latitude * 110_540.0
        }
        val keep = BooleanArray(size)
        keep[0] = true
        keep[size - 1] = true
        val stack = IntArray(size * 2)
        var top = 0
        stack[top++] = 0
        stack[top++] = size - 1
        while (top > 0) {
            val last = stack[--top]
            val first = stack[--top]
            if (last - first < 2) continue
            val dx = x[last] - x[first]
            val dy = y[last] - y[first]
            val span = hypot(dx, dy)
            var worstDistance = -1.0
            var worstIndex = -1
            for (i in first + 1 until last) {
                val distance = if (span == 0.0) {
                    hypot(x[i] - x[first], y[i] - y[first])
                } else {
                    abs(dy * x[i] - dx * y[i] + x[last] * y[first] - y[last] * x[first]) / span
                }
                if (distance > worstDistance) {
                    worstDistance = distance
                    worstIndex = i
                }
            }
            if (worstDistance > toleranceMeters && worstIndex > 0) {
                keep[worstIndex] = true
                stack[top++] = first
                stack[top++] = worstIndex
                stack[top++] = worstIndex
                stack[top++] = last
            }
        }
        return points.filterIndexed { index, _ -> keep[index] }
    }

    /**
     * Spike removal + Douglas-Peucker simplification + monotone Fritsch-Carlson Catmull-Rom
     * arc-length cubic resampling bounded by [maxPoints].
     */
    public fun smoothCoordinates(
        points: List<TrajectoryPoint>,
        maxPoints: Int = MAX_SMOOTHED_POINTS,
        simplifyToleranceMeters: Double = DEFAULT_SIMPLIFY_TOLERANCE_METERS,
        sampleSpacingMeters: Double = DEFAULT_SAMPLE_SPACING_METERS,
    ): List<GeoPoint> {
        require(maxPoints >= 2) { "maxPoints must be >= 2, was $maxPoints" }
        val filtered = removeIsolatedSpikes(points.filter { it.hasValidCoordinate() })
        if (filtered.size < 2) return filtered.map { GeoPoint(it.latitude, it.longitude) }
        val simplified = simplify(filtered, simplifyToleranceMeters)
        val source = if (hasSmoothableLength(simplified)) {
            val rounded = if (simplified.size >= 3) chaikinSmooth(simplified, iterations = 2) else simplified
            val smooth = resampleMonotoneCubic(rounded, sampleSpacingMeters, maxPoints)
            if (smooth.size < 2) rounded else smooth
        } else {
            simplified
        }
        val kept = if (source.size <= maxPoints) source else decimate(source, maxPoints)
        val result = ArrayList<GeoPoint>(kept.size)
        var lastLng = Double.NaN
        var lastLat = Double.NaN
        for (index in kept.indices) {
            val lng = kept[index].longitude
            val lat = kept[index].latitude
            if (index == 0 || index == kept.lastIndex || lng != lastLng || lat != lastLat) {
                result += GeoPoint(lat, lng)
                lastLng = lng
                lastLat = lat
            }
        }
        result[result.lastIndex] = GeoPoint(simplified.last().latitude, simplified.last().longitude)
        return result
    }

    /** Fits the shortest longitudinal arc, including tracks crossing the ±180° antimeridian. */
    public fun cameraForPoints(points: List<GeoPoint>): RouteCameraEstimate? {
        val valid = points.filter { it.isValid() }
        if (valid.isEmpty()) return null
        val minLat = valid.minOf { it.latitude }
        val maxLat = valid.maxOf { it.latitude }
        val lat = (minLat + maxLat) / 2.0
        val longitudes = valid.map { (it.longitude + 360.0) % 360.0 }.sorted()
        var largestGap = -1.0
        var arcStart = longitudes.first()
        for (index in longitudes.indices) {
            val next = if (index == longitudes.lastIndex) longitudes.first() + 360.0 else longitudes[index + 1]
            val gap = next - longitudes[index]
            if (gap > largestGap) {
                largestGap = gap
                arcStart = next % 360.0
            }
        }
        val lonSpan = 360.0 - largestGap
        val center = (arcStart + lonSpan / 2.0 + 180.0) % 360.0 - 180.0
        val span = maxOf(maxLat - minLat, lonSpan * cos(Math.toRadians(lat)).coerceAtLeast(0.001), 0.002)
        val zoom = (ln(360.0 / span) / ln(2.0) - 1.5).coerceIn(2.0, 16.0)
        return RouteCameraEstimate(lat, center, zoom)
    }

    /** Fits valid segments into a normalized `[0, 1] x [0, 1]` square preserving aspect ratio and dateline continuity. */
    public fun routePreview(points: List<TrajectoryPoint>): List<List<PreviewPoint>> {
        val segments = splitSegments(points)
        val valid = segments.flatten()
        val camera = cameraForPoints(valid.map { GeoPoint(it.latitude, it.longitude) }) ?: return emptyList()
        val latitudeScale = cos(Math.toRadians(camera.latitude)).coerceAtLeast(0.001)
        fun longitudeOffset(lng: Double): Double = ((lng - camera.longitude + 540.0) % 360.0) - 180.0
        val xs = valid.map { longitudeOffset(it.longitude) * latitudeScale }
        val ys = valid.map { it.latitude }
        val minX = xs.minOrNull() ?: return emptyList()
        val maxX = xs.maxOrNull() ?: return emptyList()
        val minY = ys.minOrNull() ?: return emptyList()
        val maxY = ys.maxOrNull() ?: return emptyList()
        val size = maxOf(maxX - minX, maxY - minY, 0.000001)
        val middleX = (minX + maxX) / 2.0
        val middleY = (minY + maxY) / 2.0
        return segments.map { segment ->
            segment.map { point ->
                PreviewPoint(
                    x = 0.5 + (longitudeOffset(point.longitude) * latitudeScale - middleX) / size,
                    y = 0.5 - (point.latitude - middleY) / size,
                )
            }
        }
    }

    /** Computes evenly spaced tangent direction arrows across all route segments, skipping sharp kinks. */
    public fun buildDirectionArrows(
        segments: List<List<GeoPoint>>,
        maxArrows: Int = ARROW_MAX_COUNT,
    ): List<RouteDirectionArrow> {
        if (maxArrows <= 0) return emptyList()
        val paths = segments.map { SampledPath.of(it) }.filter { it.length > 1.0 }
        val total = paths.sumOf { it.length }
        if (total <= 0.0) return emptyList()
        val spacing = (total / maxArrows).coerceAtLeast(12.0)
        val result = ArrayList<RouteDirectionArrow>()
        for (path in paths) {
            if (result.size >= maxArrows) break
            if (path.length < spacing * 0.55) {
                if (path.length > 6.0) sampleArrowAlong(path, path.length / 2.0, spacing)?.let(result::add)
                continue
            }
            var travelled = spacing / 2.0
            while (travelled < path.length) {
                sampleArrowAlong(path, travelled, spacing)?.let(result::add)
                if (result.size >= maxArrows) return result
                travelled += spacing
            }
        }
        return result
    }

    /** Sub-samples [arrows] for the current screen zoom so adjacent arrows stay at least [minSpacingPx] apart. */
    public fun arrowsForScreen(
        arrows: List<RouteDirectionArrow>,
        zoom: Double,
        latitude: Double,
        lengthMeters: Double,
        minSpacingPx: Double = ARROW_MIN_SPACING_PX,
    ): List<RouteDirectionArrow> {
        if (arrows.size <= 1 || lengthMeters <= 0.0 || !zoom.isFinite() || minSpacingPx <= 0.0) return arrows
        val metersPerPixel = 156_543.0 * cos(Math.toRadians(latitude)).coerceAtLeast(0.001) /
            2.0.pow(zoom.coerceIn(0.0, 22.0))
        val minSpacingMeters = metersPerPixel * minSpacingPx
        val limit = (lengthMeters / minSpacingMeters).roundToInt().coerceIn(1, arrows.size)
        if (limit >= arrows.size) return arrows
        val step = arrows.size.toDouble() / limit
        return List(limit) { index ->
            arrows[((index + 0.5) * step).toInt().coerceIn(0, arrows.lastIndex)]
        }
    }

    /** Builds a real-time playback timeline (seconds per point), capping inter-segment pauses. */
    public fun playbackTimelineSeconds(
        points: List<TrajectoryPoint>,
        maxSegmentPauseSeconds: Double = MAX_PLAYBACK_PAUSE_SECONDS,
    ): DoubleArray = playbackTimelineSeconds(
        points.size, { points[it].timestampMillis }, { points[it].startsSegment }, maxSegmentPauseSeconds,
    )

    /** Indexed access supports both native point lists and parallel timestamp/segment arrays. */
    public fun playbackTimelineSeconds(
        size: Int,
        timestampMillis: (Int) -> Long,
        startsSegment: (Int) -> Boolean,
        maxSegmentPauseSeconds: Double = MAX_PLAYBACK_PAUSE_SECONDS,
    ): DoubleArray {
        val timeline = DoubleArray(size)
        for (index in 1 until size) {
            val raw = (timestampMillis(index) - timestampMillis(index - 1)) / 1_000.0
            val step = if (startsSegment(index)) {
                raw.coerceIn(0.0, maxSegmentPauseSeconds)
            } else {
                raw.coerceAtLeast(0.0)
            }
            timeline[index] = timeline[index - 1] + step
        }
        return timeline
    }

    /** Prefix distances for a replay or a segment. The caller chooses the distance model and gaps. */
    public fun <T> cumulativeDistances(
        points: List<T>,
        distance: (previous: T, next: T) -> Double,
    ): DoubleArray {
        val result = DoubleArray(points.size)
        for (index in 1 until points.size) {
            result[index] = result[index - 1] + distance(points[index - 1], points[index])
        }
        return result
    }

    /** Rescale elapsed seconds for preview, distributing equal timestamps evenly when all are zero. */
    public fun scalePlaybackTimeline(timeline: DoubleArray, durationSeconds: Double): DoubleArray {
        require(durationSeconds.isFinite() && durationSeconds >= 0)
        if (timeline.size < 2) return DoubleArray(timeline.size)
        val total = timeline.last()
        if (total > 0.0) {
            val scale = durationSeconds / total
            return DoubleArray(timeline.size) { timeline[it] * scale }
        }
        return DoubleArray(timeline.size) { it / timeline.lastIndex.toDouble() * durationSeconds }
    }

    /** Binary-searches a [timeline] for the fractional point index at [seconds]. */
    public fun playbackIndexAt(timeline: DoubleArray, seconds: Double): Float {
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

    /** Nearest route point and along-route remaining distance; segment gaps never count as travelled distance. */
    public fun retraceProgress(
        points: List<TrajectoryPoint>,
        latitude: Double,
        longitude: Double,
        toEnd: Boolean = true,
    ): RetraceProgress? {
        if (!latitude.isFinite() || !longitude.isFinite() || latitude !in -90.0..90.0 || longitude !in -180.0..180.0) {
            return null
        }
        val valid = splitSegments(points).flatMap { segment ->
            segment.mapIndexed { index, point -> point.copy(startsSegment = index == 0) }
        }
        if (valid.isEmpty()) return null
        var nearest = 0
        var gap = Double.POSITIVE_INFINITY
        val cumulative = DoubleArray(valid.size)
        valid.forEachIndexed { index, point ->
            val distance = GeoMath.distanceMeters(latitude, longitude, point.latitude, point.longitude)
            if (distance < gap) {
                gap = distance
                nearest = index
            }
            if (index > 0) {
                val previous = valid[index - 1]
                cumulative[index] = cumulative[index - 1] + if (point.startsSegment) {
                    0.0
                } else {
                    GeoMath.distanceMeters(previous.latitude, previous.longitude, point.latitude, point.longitude)
                }
            }
        }
        val along = if (toEnd) cumulative.last() - cumulative[nearest] else cumulative[nearest]
        val target = if (toEnd) valid.last() else valid.first()
        val endpointDistance = GeoMath.distanceMeters(latitude, longitude, target.latitude, target.longitude)
        return RetraceProgress(nearest, gap, gap + along, along < 15.0 && endpointDistance < 30.0)
    }

    public fun retraceRemainingSegments(
        points: List<TrajectoryPoint>,
        index: Int?,
        toEnd: Boolean = true,
    ): List<List<TrajectoryPoint>> {
        val remaining = when {
            index == null -> points
            toEnd -> points.drop(index.coerceIn(0, points.size))
            else -> points.take((index + 1).coerceIn(0, points.size))
        }
        return splitSegments(remaining).filter { it.size > 1 }
    }

    private fun hasSmoothableLength(points: List<TrajectoryPoint>): Boolean {
        if (points.size < 2) return false
        var total = 0.0
        for (i in 1 until points.size) {
            total += GeoMath.distanceMeters(
                points[i - 1].latitude, points[i - 1].longitude,
                points[i].latitude, points[i].longitude,
            )
            if (total >= MIN_SMOOTH_LENGTH_METERS) return true
        }
        return false
    }

    /**
     * Endpoint-preserving Chaikin corner cutting in a local antimeridian-safe plane.
     * Converges to a quadratic B-spline strictly inside the polyline's convex hull (zero overshoot),
     * softening sharp GPS kinks and right-angle corners before cubic arc-length resampling.
     */
    private fun chaikinSmooth(
        points: List<TrajectoryPoint>,
        iterations: Int,
    ): List<TrajectoryPoint> {
        if (points.size < 3 || iterations <= 0) return points
        var current = points
        val originLon = points[points.size / 2].longitude
        repeat(iterations) {
            if (current.size < 3) return current
            val next = ArrayList<TrajectoryPoint>(current.size * 2)
            next += current.first()
            for (i in 0 until current.lastIndex) {
                val a = current[i]
                val b = current[i + 1]
                val aLon = ((a.longitude - originLon + 540.0) % 360.0) - 180.0
                val bLon = ((b.longitude - originLon + 540.0) % 360.0) - 180.0
                val dLon = ((bLon - aLon + 540.0) % 360.0) - 180.0
                if (i > 0) {
                    next += TrajectoryPoint(
                        latitude = (a.latitude * 0.75 + b.latitude * 0.25).coerceIn(-90.0, 90.0),
                        longitude = ((originLon + aLon + dLon * 0.25 + 540.0) % 360.0) - 180.0,
                        altitudeMeters = lerpNullable(a.altitudeMeters, b.altitudeMeters, 0.25),
                        speedMetersPerSecond = lerpNullable(a.speedMetersPerSecond, b.speedMetersPerSecond, 0.25),
                        timestampMillis = a.timestampMillis + ((b.timestampMillis - a.timestampMillis) * 0.25).toLong(),
                        accuracyMeters = lerpNullableFloat(a.accuracyMeters, b.accuracyMeters, 0.25),
                        startsSegment = false,
                    )
                }
                if (i < current.lastIndex - 1) {
                    next += TrajectoryPoint(
                        latitude = (a.latitude * 0.25 + b.latitude * 0.75).coerceIn(-90.0, 90.0),
                        longitude = ((originLon + aLon + dLon * 0.75 + 540.0) % 360.0) - 180.0,
                        altitudeMeters = lerpNullable(a.altitudeMeters, b.altitudeMeters, 0.75),
                        speedMetersPerSecond = lerpNullable(a.speedMetersPerSecond, b.speedMetersPerSecond, 0.75),
                        timestampMillis = a.timestampMillis + ((b.timestampMillis - a.timestampMillis) * 0.75).toLong(),
                        accuracyMeters = lerpNullableFloat(a.accuracyMeters, b.accuracyMeters, 0.75),
                        startsSegment = false,
                    )
                }
            }
            next += current.last().copy(startsSegment = false)
            current = next
        }
        return current
    }

    private fun resampleMonotoneCubic(
        points: List<TrajectoryPoint>,
        spacingMeters: Double,
        maxPoints: Int,
    ): List<TrajectoryPoint> {
        val size = points.size
        val originLon = points[size / 2].longitude
        val cosLat = cos(Math.toRadians(points[size / 2].latitude)).coerceAtLeast(0.001)
        val x = DoubleArray(size) {
            val deltaLon = ((points[it].longitude - originLon + 540.0) % 360.0) - 180.0
            deltaLon * 111_320.0 * cosLat
        }
        val y = DoubleArray(size) { points[it].latitude * 110_540.0 }
        val dxds = DoubleArray(size)
        val dyds = DoubleArray(size)
        for (i in 1 until size - 1) {
            val before = hypot(x[i] - x[i - 1], y[i] - y[i - 1])
            val after = hypot(x[i + 1] - x[i], y[i + 1] - y[i])
            if (before <= 0.0 || after <= 0.0) continue
            val enterX = (x[i] - x[i - 1]) / before
            val enterY = (y[i] - y[i - 1]) / before
            val leaveX = (x[i + 1] - x[i]) / after
            val leaveY = (y[i + 1] - y[i]) / after
            if (enterX * leaveX + enterY * leaveY <= 0.0) continue
            dxds[i] = (x[i + 1] - x[i - 1]) / (before + after)
            dyds[i] = (y[i + 1] - y[i - 1]) / (before + after)
        }
        val segmentLengths = DoubleArray(size - 1)
        var totalLength = 0.0
        for (i in 0 until size - 1) {
            segmentLengths[i] = hypot(x[i + 1] - x[i], y[i + 1] - y[i])
            totalLength += segmentLengths[i]
        }
        if (segmentLengths[0] > 0.0) {
            dxds[0] = (x[1] - x[0]) / segmentLengths[0]
            dyds[0] = (y[1] - y[0]) / segmentLengths[0]
        }
        val lastIndex = size - 1
        if (segmentLengths[lastIndex - 1] > 0.0) {
            dxds[lastIndex] = (x[lastIndex] - x[lastIndex - 1]) / segmentLengths[lastIndex - 1]
            dyds[lastIndex] = (y[lastIndex] - y[lastIndex - 1]) / segmentLengths[lastIndex - 1]
        }
        val effectiveSpacing = maxOf(
            spacingMeters,
            totalLength / (maxPoints - 1).coerceAtLeast(1),
        )
        val output = ArrayList<TrajectoryPoint>(minOf(maxPoints + size, maxPoints + 1024))
        output += points.first()
        var previousX = x[0]
        var previousY = y[0]
        for (i in 0 until size - 1) {
            val segmentLength = segmentLengths[i]
            if (segmentLength < 0.5) continue
            val steps = maxOf(1, ceil(segmentLength / effectiveSpacing).toInt())
            val startTangentX = dxds[i] * segmentLength
            val startTangentY = dyds[i] * segmentLength
            val endTangentX = dxds[i + 1] * segmentLength
            val endTangentY = dyds[i + 1] * segmentLength
            for (step in 1..steps) {
                val t = step.toDouble() / steps
                var px = hermite(x[i], x[i + 1], startTangentX, endTangentX, t)
                var py = hermite(y[i], y[i + 1], startTangentY, endTangentY, t)
                if (hypot(px - x[i], py - y[i]) > segmentLength * 2.0) {
                    px = x[i] + (x[i + 1] - x[i]) * t
                    py = y[i] + (y[i + 1] - y[i]) * t
                }
                if (hypot(px - previousX, py - previousY) < 0.35) continue
                previousX = px
                previousY = py
                val start = points[i]
                val end = points[i + 1]
                output += TrajectoryPoint(
                    latitude = (py / 110_540.0).coerceIn(-90.0, 90.0),
                    longitude = ((originLon + px / (111_320.0 * cosLat) + 540.0) % 360.0) - 180.0,
                    altitudeMeters = lerpNullable(start.altitudeMeters, end.altitudeMeters, t),
                    speedMetersPerSecond = lerpNullable(start.speedMetersPerSecond, end.speedMetersPerSecond, t),
                    timestampMillis = start.timestampMillis + ((end.timestampMillis - start.timestampMillis) * t).toLong(),
                    accuracyMeters = lerpNullableFloat(start.accuracyMeters, end.accuracyMeters, t),
                    startsSegment = false,
                )
            }
        }
        output += points.last().copy(startsSegment = false)
        return output
    }

    private fun hermite(a: Double, b: Double, tangentA: Double, tangentB: Double, t: Double): Double {
        val t2 = t * t
        val t3 = t2 * t
        return (2.0 * t3 - 3.0 * t2 + 1.0) * a + (t3 - 2.0 * t2 + t) * tangentA +
            (-2.0 * t3 + 3.0 * t2) * b + (t3 - t2) * tangentB
    }

    private fun lerpNullable(a: Double?, b: Double?, t: Double): Double? = when {
        a == null -> b
        b == null -> a
        else -> a + (b - a) * t
    }

    private fun lerpNullableFloat(a: Float?, b: Float?, t: Double): Float? = when {
        a == null -> b
        b == null -> a
        else -> a + ((b - a) * t).toFloat()
    }

    private fun decimate(points: List<TrajectoryPoint>, limit: Int): List<TrajectoryPoint> {
        val stride = ceil(points.size.toDouble() / limit).toInt().coerceAtLeast(1)
        val result = ArrayList<TrajectoryPoint>(limit + 2)
        for (index in points.indices step stride) result += points[index]
        if (result.last() !== points.last()) result += points.last()
        return result
    }

    private fun sampleArrowAlong(path: SampledPath, target: Double, spacing: Double): RouteDirectionArrow? {
        val span = (spacing * 0.35).coerceIn(1.5, 20.0)
        val d = target.coerceIn(0.0, path.length)
        val center = path.pointAt(d)
        val back = path.pointAt(d - 0.5)
        val ahead = path.pointAt(d + 0.5)
        if (back == ahead) return null
        val bearing = GeoMath.forwardBearingDegrees(back.latitude, back.longitude, ahead.latitude, ahead.longitude)
        val enterFrom = path.pointAt(d - span * 0.6)
        val leaveTo = path.pointAt(d + span * 0.6)
        val enter = GeoMath.forwardBearingDegrees(enterFrom.latitude, enterFrom.longitude, center.latitude, center.longitude)
        val leave = GeoMath.forwardBearingDegrees(center.latitude, center.longitude, leaveTo.latitude, leaveTo.longitude)
        if (GeoMath.bearingDifferenceDegrees(enter, leave) > ARROW_SKIP_TURN_DEGREES) return null
        return RouteDirectionArrow(center, bearing)
    }

    private class SampledPath(
        private val points: List<GeoPoint>,
        private val cumulative: DoubleArray,
    ) {
        val length: Double get() = if (cumulative.isEmpty()) 0.0 else cumulative[cumulative.lastIndex]

        fun pointAt(distance: Double): GeoPoint {
            val d = distance.coerceIn(0.0, length)
            var low = 0
            var high = cumulative.lastIndex
            while (low < high) {
                val mid = (low + high) / 2
                if (cumulative[mid] < d) low = mid + 1 else high = mid
            }
            val index = low.coerceAtLeast(1)
            val start = cumulative[index - 1]
            val segLen = cumulative[index] - start
            val t = if (segLen <= 0.0) 0.0 else ((d - start) / segLen).coerceIn(0.0, 1.0)
            val a = points[index - 1]
            val b = points[index]
            val deltaLon = ((b.longitude - a.longitude + 540.0) % 360.0) - 180.0
            return GeoPoint(
                latitude = a.latitude + (b.latitude - a.latitude) * t,
                longitude = ((a.longitude + deltaLon * t + 540.0) % 360.0) - 180.0,
            )
        }

        companion object {
            fun of(points: List<GeoPoint>): SampledPath {
                val cumulative = DoubleArray(points.size)
                for (i in 1 until points.size) {
                    cumulative[i] = cumulative[i - 1] + GeoMath.distanceMeters(
                        points[i - 1].latitude, points[i - 1].longitude,
                        points[i].latitude, points[i].longitude,
                    )
                }
                return SampledPath(points, cumulative)
            }
        }
    }
}

/** Distance-based arc measure over a smoothed polyline supporting fractional vertex lookup for playback spans. */
public class RouteLineMeasure(private val points: List<GeoPoint>) {
    private val distances = DoubleArray(points.size).apply {
        for (i in 1 until size) {
            this[i] = this[i - 1] + GeoMath.distanceMeters(
                points[i - 1].latitude, points[i - 1].longitude,
                points[i].latitude, points[i].longitude,
            )
        }
    }

    public val totalDistanceMeters: Double
        get() = if (distances.isEmpty()) 0.0 else distances.last()

    public fun edgePosition(fraction: Double): Double {
        if (fraction <= 0.0 || points.size < 2) return 0.0
        if (fraction >= 1.0) return points.lastIndex.toDouble()
        val total = distances.last()
        if (total <= 0.0) return fraction * points.lastIndex
        val target = fraction * total
        val found = distances.binarySearch(target)
        if (found >= 0) return found.toDouble()
        val next = -found - 1
        if (next <= 0) return 0.0
        val span = distances[next] - distances[next - 1]
        if (span <= 0.0) return (next - 1).toDouble()
        return next - 1 + (target - distances[next - 1]) / span
    }

    public fun pointAt(position: Double): GeoPoint {
        require(points.isNotEmpty()) { "RouteLineMeasure requires at least one point" }
        val index = position.toInt().coerceIn(0, points.lastIndex)
        val a = points[index]
        val b = points[(index + 1).coerceAtMost(points.lastIndex)]
        val fraction = position - index
        if (fraction == 0.0) return a
        val longitudeDelta = (b.longitude - a.longitude + 540.0) % 360.0 - 180.0
        return GeoPoint(
            latitude = a.latitude + (b.latitude - a.latitude) * fraction,
            longitude = (a.longitude + longitudeDelta * fraction + 540.0) % 360.0 - 180.0,
        )
    }

    public fun bearingAt(position: Double): Double? {
        if (points.size < 2) return null
        val index = position.toInt().coerceIn(0, points.lastIndex - 1)
        val a = points[index]
        val b = points[index + 1]
        return if (a == b) null else GeoMath.forwardBearingDegrees(a.latitude, a.longitude, b.latitude, b.longitude)
    }

    /** Maps a fractional raw-segment index onto the prepared smoothed line. */
    public fun cursorForSegmentFraction(
        segmentIndex: Int,
        fraction: Double,
    ): RoutePlaybackCursor {
        val clamped = fraction.coerceIn(0.0, 1.0)
        val edge = edgePosition(clamped)
        return RoutePlaybackCursor(
            point = pointAt(edge),
            bearingDegrees = bearingAt(edge),
            progress = RoutePlaybackProgress(segmentIndex, clamped),
        )
    }
}
