package com.robining.games.trajectory.filter

import com.robining.games.trajectory.model.TrajectoryMetrics
import com.robining.games.trajectory.model.TrajectoryPoint
import com.robining.games.trajectory.model.TrajectorySample
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Post-processes a completed recording one segment at a time:
 * Rauch-Tung-Striebel (RTS) smoothing first, then Douglas-Peucker simplification.
 */
public object TrajectoryPostProcessor {
    private const val MIN_POINTS_FOR_SMOOTHING = 5
    private const val DEFAULT_SIMPLIFY_EPSILON_METERS = 3.0
    private const val EARTH_RADIUS_METERS = 6_371_000.0
    private const val STATE_SIZE = 4
    private const val MIN_DT_SECONDS = 0.5
    private const val MAX_DT_SECONDS = 30.0

    public fun smoothAndSimplify(
        points: List<TrajectoryPoint>,
        policy: TrajectoryPolicy = TrajectoryPolicy(),
        simplifyEpsilonMeters: Double = DEFAULT_SIMPLIFY_EPSILON_METERS,
    ): List<TrajectoryPoint> {
        if (points.size < 2) return points.filter { it.hasValidCoordinate() }
        val segments = mutableListOf<MutableList<TrajectoryPoint>>()
        var startNext = true
        points.forEach { point ->
            if (!point.hasValidCoordinate()) {
                startNext = true
            } else {
                if (startNext || point.startsSegment || segments.isEmpty()) {
                    segments.add(mutableListOf())
                }
                segments.last() += point.copy(startsSegment = segments.last().isEmpty() && (point.startsSegment || startNext))
                startNext = false
            }
        }
        return segments.flatMap { segment ->
            val smoothed = if (segment.size >= MIN_POINTS_FOR_SMOOTHING) {
                rtsSmooth(segment, policy)
            } else {
                segment
            }
            if (smoothed.size <= 2 || simplifyEpsilonMeters <= 0.0) {
                smoothed
            } else {
                douglasPeucker(smoothed, simplifyEpsilonMeters)
            }
        }
    }

    /**
     * Rebuilds point distance deltas and derived totals after smoothing/simplification.
     * Segment boundaries never contribute a joining distance.
     */
    public fun recalculateMetrics(points: List<TrajectoryPoint>): TrajectoryMetrics {
        if (points.isEmpty()) {
            return TrajectoryMetrics(
                points = emptyList(),
                distanceMeters = 0.0,
                maxSpeedMetersPerSecond = null,
                minSpeedMetersPerSecond = null,
                currentAltitudeMeters = null,
                maxAltitudeMeters = null,
                minAltitudeMeters = null,
                totalAscentMeters = 0.0,
                totalDescentMeters = 0.0,
            )
        }
        var totalDistance = 0.0
        var totalAscent = 0.0
        var totalDescent = 0.0
        var maxSpeed: Double? = null
        var minSpeed: Double? = null
        var maxAltitude: Double? = null
        var minAltitude: Double? = null
        var currentAltitude: Double? = null
        val rebuilt = ArrayList<TrajectoryPoint>(points.size)
        points.forEachIndexed { index, point ->
            val segmentStart = index == 0 || point.startsSegment
            val delta = if (index == 0 || segmentStart) {
                0.0
            } else {
                val previous = points[index - 1]
                TrajectoryPolicy.distance(previous.latitude, previous.longitude, point.latitude, point.longitude)
            }
            val currentAlt = point.altitudeMeters?.takeIf { it.isFinite() }
            val previousAlt = if (index > 0) points[index - 1].altitudeMeters?.takeIf { it.isFinite() } else null
            if (!segmentStart && currentAlt != null && previousAlt != null) {
                val altitudeDelta = currentAlt - previousAlt
                totalAscent += max(0.0, altitudeDelta)
                totalDescent += max(0.0, -altitudeDelta)
            }
            totalDistance += delta
            point.speedMetersPerSecond?.takeIf { it.isFinite() && it >= 0.0 }?.let { speed ->
                maxSpeed = maxSpeed?.let { max(it, speed) } ?: speed
                minSpeed = minSpeed?.let { min(it, speed) } ?: speed
            }
            if (currentAlt != null) {
                currentAltitude = currentAlt
                maxAltitude = maxAltitude?.let { max(it, currentAlt) } ?: currentAlt
                minAltitude = minAltitude?.let { min(it, currentAlt) } ?: currentAlt
            }
            rebuilt += point.copy(
                distanceDeltaMeters = delta,
                startsSegment = segmentStart,
            )
        }
        return TrajectoryMetrics(
            points = rebuilt,
            distanceMeters = totalDistance,
            maxSpeedMetersPerSecond = maxSpeed,
            minSpeedMetersPerSecond = minSpeed,
            currentAltitudeMeters = currentAltitude,
            maxAltitudeMeters = maxAltitude,
            minAltitudeMeters = minAltitude,
            totalAscentMeters = totalAscent,
            totalDescentMeters = totalDescent,
        )
    }

    /** Rejoin an automatic interruption only when both observed endpoints are close and precise. */
    public fun canJoinRecordingRecovery(
        previous: TrajectoryPoint,
        next: TrajectorySample,
        distanceMeters: Double = TrajectoryPolicy.distance(
            previous.latitude,
            previous.longitude,
            next.latitude,
            next.longitude,
        ),
    ): Boolean =
        previous.timestampMillis > 0L &&
            next.timestampMillis - previous.timestampMillis in 1L..15_000L &&
            previous.accuracyMeters?.let { it > 0f && it <= 20f } == true &&
            next.accuracyMeters?.let { it > 0f && it <= 20f } == true &&
            distanceMeters in 0.0..25.0

    private fun rtsSmooth(
        points: List<TrajectoryPoint>,
        policy: TrajectoryPolicy,
    ): List<TrajectoryPoint> {
        val count = points.size
        val originLatitude = points.first().latitude
        val originLongitude = points.first().longitude
        val cosOrigin = cos(Math.toRadians(originLatitude)).coerceAtLeast(0.001)
        fun toLatitude(y: Double): Double =
            (originLatitude + Math.toDegrees(y / EARTH_RADIUS_METERS)).coerceIn(-90.0, 90.0)
        fun toLongitude(x: Double): Double =
            ((originLongitude + Math.toDegrees(x / (EARTH_RADIUS_METERS * cosOrigin)) + 540.0) % 360.0) - 180.0

        val filter = TrajectoryKalmanFilter(policy)
        filter.initialize(originLatitude, originLongitude, points.first().accuracyMeters)
        val filteredStates = Array(count) { filter.stateSnapshot() }
        val filteredCovariances = Array(count) { filter.covarianceSnapshot() }
        val predictedStates = Array(count) { filter.stateSnapshot() }
        val predictedCovariances = Array(count) { filter.covarianceSnapshot() }
        val transitions = Array(count) { DoubleArray(STATE_SIZE * STATE_SIZE) }

        for (i in 1 until count) {
            val dt = ((points[i].timestampMillis - points[i - 1].timestampMillis).coerceAtLeast(1L)) / 1_000.0
            val bounded = dt.coerceIn(MIN_DT_SECONDS, MAX_DT_SECONDS)
            transitions[i] = cvTransition(bounded)
            filter.predict(bounded)
            predictedStates[i] = filter.stateSnapshot()
            predictedCovariances[i] = filter.covarianceSnapshot()
            filter.updatePosition(
                points[i].latitude,
                points[i].longitude,
                policy.positionStdMeters(points[i].accuracyMeters),
            )
            filteredStates[i] = filter.stateSnapshot()
            filteredCovariances[i] = filter.covarianceSnapshot()
        }

        for (i in count - 2 downTo 0) {
            val transitionTranspose = transposeMatrix(transitions[i + 1], STATE_SIZE, STATE_SIZE)
            val gain = multiplyMatrix(
                filteredCovariances[i],
                STATE_SIZE,
                STATE_SIZE,
                transitionTranspose,
                STATE_SIZE,
            )
            val inverse = invertMatrix4(predictedCovariances[i + 1]) ?: continue
            val correctionGain = multiplyMatrix(gain, STATE_SIZE, STATE_SIZE, inverse, STATE_SIZE)
            for (row in 0 until STATE_SIZE) {
                var correction = 0.0
                for (column in 0 until STATE_SIZE) {
                    correction += correctionGain[row * STATE_SIZE + column] *
                        (filteredStates[i + 1][column] - predictedStates[i + 1][column])
                }
                filteredStates[i][row] += correction
            }
            val cpc = multiplyMatrix(
                correctionGain,
                STATE_SIZE,
                STATE_SIZE,
                predictedCovariances[i + 1],
                STATE_SIZE,
            )
            val cpcct = multiplyMatrixByTransposed(cpc, STATE_SIZE, STATE_SIZE, correctionGain, STATE_SIZE)
            val cfs = multiplyMatrix(
                correctionGain,
                STATE_SIZE,
                STATE_SIZE,
                filteredCovariances[i + 1],
                STATE_SIZE,
            )
            val cfsct = multiplyMatrixByTransposed(cfs, STATE_SIZE, STATE_SIZE, correctionGain, STATE_SIZE)
            for (row in 0 until STATE_SIZE) {
                for (column in 0 until STATE_SIZE) {
                    filteredCovariances[i][row * STATE_SIZE + column] =
                        filteredCovariances[i][row * STATE_SIZE + column] +
                        cfsct[row * STATE_SIZE + column] -
                        cpcct[row * STATE_SIZE + column]
                }
            }
        }

        return points.mapIndexed { index, point ->
            point.copy(
                latitude = toLatitude(filteredStates[index][1]),
                longitude = toLongitude(filteredStates[index][0]),
            )
        }
    }

    private fun douglasPeucker(
        points: List<TrajectoryPoint>,
        epsilonMeters: Double,
    ): List<TrajectoryPoint> {
        val count = points.size
        if (count <= 2) return points
        val originLatitude = points.first().latitude
        val originLongitude = points.first().longitude
        val cosOrigin = cos(Math.toRadians(originLatitude)).coerceAtLeast(0.001)
        fun localX(longitude: Double): Double {
            val deltaLon = ((longitude - originLongitude + 540.0) % 360.0) - 180.0
            return Math.toRadians(deltaLon) * EARTH_RADIUS_METERS * cosOrigin
        }
        fun localY(latitude: Double): Double =
            Math.toRadians(latitude - originLatitude) * EARTH_RADIUS_METERS

        val local = points.map { doubleArrayOf(localX(it.longitude), localY(it.latitude)) }
        val keep = BooleanArray(count)
        keep[0] = true
        keep[count - 1] = true
        val stack = ArrayDeque<Pair<Int, Int>>()
        stack.addLast(0 to count - 1)
        while (stack.isNotEmpty()) {
            val (start, end) = stack.removeLast()
            if (end - start < 2) continue
            var maxDistance = 0.0
            var maxIndex = -1
            for (i in start + 1 until end) {
                val distance = pointToSegmentDistance(local[i], local[start], local[end])
                if (distance > maxDistance) {
                    maxDistance = distance
                    maxIndex = i
                }
            }
            if (maxDistance > epsilonMeters && maxIndex > 0) {
                keep[maxIndex] = true
                stack.addLast(start to maxIndex)
                stack.addLast(maxIndex to end)
            }
        }
        return points.filterIndexed { index, _ -> keep[index] }
    }

    private fun pointToSegmentDistance(
        point: DoubleArray,
        segmentStart: DoubleArray,
        segmentEnd: DoubleArray,
    ): Double {
        val dx = segmentEnd[0] - segmentStart[0]
        val dy = segmentEnd[1] - segmentStart[1]
        val lengthSquared = dx * dx + dy * dy
        if (lengthSquared <= 0.0) {
            val ex = point[0] - segmentStart[0]
            val ey = point[1] - segmentStart[1]
            return sqrt(ex * ex + ey * ey)
        }
        val t = (
            ((point[0] - segmentStart[0]) * dx + (point[1] - segmentStart[1]) * dy) /
                lengthSquared
            ).coerceIn(0.0, 1.0)
        val ex = point[0] - (segmentStart[0] + t * dx)
        val ey = point[1] - (segmentStart[1] + t * dy)
        return sqrt(ex * ex + ey * ey)
    }
}
