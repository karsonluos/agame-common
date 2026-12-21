package com.robining.games.map

import androidx.compose.ui.graphics.toArgb
import com.robining.games.trajectory.geom.GeoMath
import com.robining.games.trajectory.geom.RouteGeometry
import com.robining.games.trajectory.geom.RouteLineMeasure
import com.robining.games.trajectory.model.GeoPoint
import com.robining.games.trajectory.model.TrajectoryPoint
import com.robining.games.trajectory.style.RouteColorScale
import com.robining.games.trajectory.style.RouteGradientMode
import com.robining.games.trajectory.style.RouteStrokeSpan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin

public data class MapRouteGradientStop(
    public val progress: Double,
    public val colorArgb: Int,
)

public data class MapRouteGradientChunk(
    public val startIndex: Int,
    public val endIndex: Int,
    public val colorArgb: Int,
)

public data class MapRouteStrokeSpan(
    public val colorArgb: Int,
    public val segments: Double,
)

public data class MapRouteArrow(
    public val coordinate: MapCoordinate,
    public val bearingDegrees: Double,
)

public data class MapRoutePlaybackCursor(
    public val coordinate: MapCoordinate,
    public val bearingDegrees: Double?,
    public val progress: MapRoutePlaybackProgress,
)

/**
 * Computes the clockwise screen rotation (`[0.0, 360.0)`) for an upright icon representing
 * [trueNorthBearingDegrees] at [coordinate], accounting for 3D perspective when the camera is tilted.
 */
public fun AppMapController.screenRotationForBearing(
    coordinate: MapCoordinate,
    trueNorthBearingDegrees: Double,
): Double {
    val pose = camera
    val relative = GeoMath.normalizeBearingDegrees(trueNorthBearingDegrees - (pose?.bearing ?: bearing))
    if (pose == null || pose.pitch < 1.0) return relative

    val cosLat = cos(Math.toRadians(coordinate.latitude)).coerceAtLeast(0.01)
    val metersPerPixel = 156_543.03 * cosLat / 2.0.pow(pose.zoom.coerceIn(0.0, 22.0))
    val offsetMeters = (metersPerPixel * 24.0).coerceIn(0.5, 20_000.0)
    val radians = Math.toRadians(trueNorthBearingDegrees)
    val aheadLat = coordinate.latitude + cos(radians) * offsetMeters / 111_195.0
    val aheadLng = GeoMath.normalizeBearingDegrees(
        coordinate.longitude + sin(radians) * offsetMeters / (111_195.0 * cosLat) + 180.0,
    ) - 180.0
    if (aheadLat !in -90.0..90.0) return relative
    val originPx = project(coordinate) ?: return relative
    val aheadPx = project(MapCoordinate(aheadLat, aheadLng)) ?: return relative
    val dx = (aheadPx.x - originPx.x).toDouble()
    val dy = (aheadPx.y - originPx.y).toDouble()
    if (!dx.isFinite() || !dy.isFinite() || hypot(dx, dy) < 1.0) return relative
    return GeoMath.normalizeBearingDegrees(Math.toDegrees(atan2(dx, -dy)))
}

/** Prepared render geometry for one continuous segment of a [MapRoute], always in WGS-84. */
public data class PreparedMapRouteSegment(
    public val coordinates: List<MapCoordinate>,
    public val gradientStops: List<MapRouteGradientStop>,
    public val gradientChunks: List<MapRouteGradientChunk>,
    public val strokeSpans: List<MapRouteStrokeSpan>,
    public val totalDistanceMeters: Double,
    public val rawPointCount: Int = coordinates.size,
    public val playbackStartIndex: Int = 0,
    internal val rawCumulativeDistances: DoubleArray = DoubleArray(0),
) {
    internal val lineMeasure: RouteLineMeasure by lazy {
        RouteLineMeasure(coordinates.map { GeoPoint(it.latitude, it.longitude) })
    }

    /** Computes played-prefix muted spans for [fraction] in `[0.0, 1.0]` without rebuilding geometry. */
    public fun strokeSpansForProgress(
        fraction: Double,
        playedColorArgb: Int = RouteColorScale.PLAYED_ROUTE_GRAY_ARGB,
    ): List<MapRouteStrokeSpan> {
        if (fraction <= 0.0 || strokeSpans.isEmpty()) return strokeSpans
        val edges = lineMeasure.edgePosition(fraction.coerceIn(0.0, 1.0))
        val converted = strokeSpans.map { RouteStrokeSpan(it.colorArgb, it.segments) }
        return RouteColorScale.grayPlayedPrefix(converted, edges, playedColorArgb)
            .map { MapRouteStrokeSpan(it.colorArgb, it.segments) }
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is PreparedMapRouteSegment) return false
        return coordinates == other.coordinates &&
            gradientStops == other.gradientStops &&
            gradientChunks == other.gradientChunks &&
            strokeSpans == other.strokeSpans &&
            totalDistanceMeters == other.totalDistanceMeters &&
            rawPointCount == other.rawPointCount &&
            playbackStartIndex == other.playbackStartIndex &&
            rawCumulativeDistances.contentEquals(other.rawCumulativeDistances)
    }

    override fun hashCode(): Int {
        var result = coordinates.hashCode()
        result = 31 * result + gradientStops.hashCode()
        result = 31 * result + gradientChunks.hashCode()
        result = 31 * result + strokeSpans.hashCode()
        result = 31 * result + totalDistanceMeters.hashCode()
        result = 31 * result + rawPointCount
        result = 31 * result + playbackStartIndex
        result = 31 * result + rawCumulativeDistances.contentHashCode()
        return result
    }
}

/** Prepared render bundle shared across all map adapters (`:mapboxmap`, `:googlemap`, `:amapmap`). */
public data class PreparedMapRoute(
    public val route: MapRoute,
    public val segments: List<PreparedMapRouteSegment>,
    public val directionArrows: List<MapRouteArrow>,
    public val effectiveGradientActive: Boolean,
    public val totalLengthMeters: Double,
    public val totalRawPoints: Int = segments.sumOf { it.rawPointCount },
) {
    /** Filters [directionArrows] for the current viewport zoom so arrows never overlap into a solid bar. */
    public fun arrowsForZoom(zoom: Double, latitude: Double): List<MapRouteArrow> {
        if (directionArrows.isEmpty()) return emptyList()
        val raw = directionArrows.map {
            com.robining.games.trajectory.geom.RouteDirectionArrow(
                GeoPoint(it.coordinate.latitude, it.coordinate.longitude),
                it.bearingDegrees,
            )
        }
        return RouteGeometry.arrowsForScreen(raw, zoom, latitude, totalLengthMeters)
            .map { MapRouteArrow(MapCoordinate(it.point.latitude, it.point.longitude), it.bearingDegrees) }
    }

    /**
     * Maps a fractional raw-point index (`[0, totalRawPoints - 1]`) onto the prepared smoothed
     * curve, returning the exact curve-locked cursor coordinate, tangent bearing, and [MapRoutePlaybackProgress].
     */
    public fun playbackCursor(pointPosition: Float): MapRoutePlaybackCursor? {
        if (segments.isEmpty() || totalRawPoints <= 0) return null
        val clamped = pointPosition.coerceIn(0f, (totalRawPoints - 1).coerceAtLeast(0).toFloat()).toDouble()
        val pointIndex = floor(clamped).toInt()
        val search = segments.binarySearchBy(pointIndex) { it.playbackStartIndex }
        val segIndex = (if (search >= 0) search else -search - 2).coerceIn(0, segments.lastIndex)
        val segment = segments[segIndex]
        if (segment.coordinates.isEmpty()) return null
        val rawLastIndex = (segment.rawPointCount - 1).coerceAtLeast(1)
        val offset = (clamped - segment.playbackStartIndex).coerceIn(0.0, rawLastIndex.toDouble())
        val fraction = if (segment.rawCumulativeDistances.size >= 2 && segment.rawCumulativeDistances.last() > 0.0) {
            val idx = offset.toInt().coerceIn(0, segment.rawCumulativeDistances.lastIndex)
            val startDist = segment.rawCumulativeDistances[idx]
            val endDist = segment.rawCumulativeDistances[(idx + 1).coerceAtMost(segment.rawCumulativeDistances.lastIndex)]
            (startDist + (endDist - startDist) * (offset - idx)) / segment.rawCumulativeDistances.last()
        } else {
            offset / rawLastIndex.toDouble()
        }.coerceIn(0.0, 1.0)
        val edge = segment.lineMeasure.edgePosition(fraction)
        val pt = segment.lineMeasure.pointAt(edge)
        return MapRoutePlaybackCursor(
            coordinate = MapCoordinate(pt.latitude, pt.longitude),
            bearingDegrees = segment.lineMeasure.bearingAt(edge),
            progress = MapRoutePlaybackProgress(segIndex, fraction),
        )
    }

    public companion object {
        public const val PLAYED_ROUTE_GRAY_ARGB: Int = RouteColorScale.PLAYED_ROUTE_GRAY_ARGB
        private const val MAX_CACHE_ENTRIES = 8
        private val cache = object : LinkedHashMap<MapRoute, PreparedMapRoute>(MAX_CACHE_ENTRIES, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<MapRoute, PreparedMapRoute>?): Boolean =
                size > MAX_CACHE_ENTRIES
        }

        @Synchronized
        public fun getCached(route: MapRoute): PreparedMapRoute? =
            cache[route.copy(playbackProgress = null)]

        @Synchronized
        private fun putCached(key: MapRoute, prepared: PreparedMapRoute) {
            cache[key] = prepared
        }

        public fun gapColorArgb(routeColorArgb: Int): Int =
            (routeColorArgb and 0x00FFFFFF) or 0xD9000000.toInt()

        public fun gapWidthDp(routeWidthDp: Float): Float =
            (routeWidthDp * 0.8f).coerceAtLeast(2.5f)

        public fun prepare(route: MapRoute): PreparedMapRoute {
            val cacheKey = route.copy(playbackProgress = null)
            getCached(cacheKey)?.let { return it }
            val validSegments = route.segments
                .map { seg -> seg.filter { it.coordinate.isValid() } }
                .filter { it.size >= 2 }
            if (validSegments.isEmpty()) {
                return PreparedMapRoute(
                    route = route,
                    segments = emptyList(),
                    directionArrows = emptyList(),
                    effectiveGradientActive = false,
                    totalLengthMeters = 0.0,
                    totalRawPoints = 0,
                )
            }
            val mode = when (route.style) {
                MapRouteStyle.SOLID -> RouteGradientMode.NONE
                MapRouteStyle.SPEED_GRADIENT -> RouteGradientMode.SPEED
                MapRouteStyle.ALTITUDE_GRADIENT -> RouteGradientMode.ALTITUDE
            }
            val trajectorySegments = validSegments.map { toTrajectoryPoints(it) }
            val allPoints = trajectorySegments.flatten()
            val metricRange = RouteColorScale.metricRange(allPoints, mode)
            val gradientActive = mode != RouteGradientMode.NONE && metricRange != null
            val pointBudget = (RouteGeometry.MAX_SMOOTHED_POINTS / validSegments.size.coerceAtLeast(1))
                .coerceAtLeast(2)
            val solidColorArgb = route.color.toArgb()

            var playbackCursorIndex = 0
            val preparedSegments = trajectorySegments.map { segPoints ->
                val startIndex = playbackCursorIndex
                playbackCursorIndex += segPoints.size
                val rawDistances = cumulativeRawDistances(segPoints)
                val geoPoints = if (route.smooth) {
                    RouteGeometry.smoothCoordinates(segPoints, maxPoints = pointBudget)
                } else {
                    segPoints.map { GeoPoint(it.latitude, it.longitude) }
                }
                val coords = geoPoints.map { MapCoordinate(it.latitude, it.longitude) }
                val dist = totalDistance(geoPoints)
                if (metricRange == null) {
                    val solidSpan = MapRouteStrokeSpan(solidColorArgb, coords.lastIndex.toDouble())
                    PreparedMapRouteSegment(
                        coordinates = coords,
                        gradientStops = emptyList(),
                        gradientChunks = listOf(MapRouteGradientChunk(0, coords.lastIndex, solidColorArgb)),
                        strokeSpans = listOf(solidSpan),
                        totalDistanceMeters = dist,
                        rawPointCount = segPoints.size,
                        playbackStartIndex = startIndex,
                        rawCumulativeDistances = rawDistances,
                    )
                } else {
                    val samples = RouteColorScale.gradientSamples(segPoints, mode)
                    val stops = buildList {
                        var previous = -1.0
                        for (sample in samples) {
                            val p = sample.progress.coerceIn(0.0, 1.0)
                            if (p <= previous) continue
                            previous = p
                            add(
                                MapRouteGradientStop(
                                    progress = p,
                                    colorArgb = RouteColorScale.gradientColorArgb(
                                        mode, sample.metricValue, metricRange.low, metricRange.span,
                                    ),
                                ),
                            )
                        }
                    }
                    val chunks = RouteColorScale.gradientChunks(
                        coordinates = geoPoints,
                        samples = samples,
                        mode = mode,
                        low = metricRange.low,
                        span = metricRange.span,
                    ).map { MapRouteGradientChunk(it.startIndex, it.endIndex, it.colorArgb) }
                    val spans = chunks.map {
                        MapRouteStrokeSpan(it.colorArgb, (it.endIndex - it.startIndex).toDouble())
                    }
                    PreparedMapRouteSegment(
                        coordinates = coords,
                        gradientStops = stops,
                        gradientChunks = chunks,
                        strokeSpans = spans,
                        totalDistanceMeters = dist,
                        rawPointCount = segPoints.size,
                        playbackStartIndex = startIndex,
                        rawCumulativeDistances = rawDistances,
                    )
                }
            }

            val totalLength = preparedSegments.sumOf { it.totalDistanceMeters }
            val arrows = if (route.effectiveArrowStyle != MapRouteArrowStyle.NONE) {
                RouteGeometry.buildDirectionArrows(
                    preparedSegments.map { seg -> seg.coordinates.map { GeoPoint(it.latitude, it.longitude) } },
                ).map { MapRouteArrow(MapCoordinate(it.point.latitude, it.point.longitude), it.bearingDegrees) }
            } else {
                emptyList()
            }

            return PreparedMapRoute(
                route = cacheKey,
                segments = preparedSegments,
                directionArrows = arrows,
                effectiveGradientActive = gradientActive,
                totalLengthMeters = totalLength,
                totalRawPoints = playbackCursorIndex,
            ).also { putCached(cacheKey, it) }
        }

        private fun toTrajectoryPoints(segment: List<MapRoutePoint>): List<TrajectoryPoint> {
            return segment.mapIndexed { index, item ->
                val explicitSpeed = item.speedMetersPerSecond?.takeIf { it.isFinite() && it >= 0.0 }
                val estimatedSpeed = explicitSpeed ?: estimateSpeedFromNeighbors(segment, index)
                TrajectoryPoint(
                    latitude = item.coordinate.latitude,
                    longitude = item.coordinate.longitude,
                    altitudeMeters = item.coordinate.altitudeMeters?.takeIf { it.isFinite() },
                    speedMetersPerSecond = estimatedSpeed,
                    timestampMillis = item.recordedAtMillis,
                    startsSegment = index == 0,
                )
            }
        }

        private fun estimateSpeedFromNeighbors(segment: List<MapRoutePoint>, index: Int): Double? {
            if (segment.size < 2) return null
            val prev = segment[(index - 1).coerceAtLeast(0)]
            val next = segment[(index + 1).coerceAtMost(segment.lastIndex)]
            val dtMs = next.recordedAtMillis - prev.recordedAtMillis
            if (dtMs <= 0L) return null
            val meters = GeoMath.distanceMeters(
                prev.coordinate.latitude, prev.coordinate.longitude,
                next.coordinate.latitude, next.coordinate.longitude,
            )
            val mps = meters / (dtMs / 1_000.0)
            return mps.takeIf { it.isFinite() && it in 0.0..60.0 }
        }

        private fun cumulativeRawDistances(points: List<TrajectoryPoint>): DoubleArray {
            val distances = DoubleArray(points.size)
            for (i in 1 until points.size) {
                distances[i] = distances[i - 1] + GeoMath.distanceMeters(
                    points[i - 1].latitude, points[i - 1].longitude,
                    points[i].latitude, points[i].longitude,
                )
            }
            return distances
        }

        private fun totalDistance(points: List<GeoPoint>): Double {
            var sum = 0.0
            for (i in 1 until points.size) {
                sum += GeoMath.distanceMeters(
                    points[i - 1].latitude, points[i - 1].longitude,
                    points[i].latitude, points[i].longitude,
                )
            }
            return sum
        }
    }
}
