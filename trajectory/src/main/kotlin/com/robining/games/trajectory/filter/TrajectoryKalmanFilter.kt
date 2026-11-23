package com.robining.games.trajectory.filter

import com.robining.games.trajectory.model.TrajectorySample
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sqrt

internal fun multiplyMatrix(
    a: DoubleArray,
    aRows: Int,
    aCols: Int,
    b: DoubleArray,
    bCols: Int,
): DoubleArray {
    val result = DoubleArray(aRows * bCols)
    for (i in 0 until aRows) {
        for (j in 0 until bCols) {
            var sum = 0.0
            for (k in 0 until aCols) sum += a[i * aCols + k] * b[k * bCols + j]
            result[i * bCols + j] = sum
        }
    }
    return result
}

internal fun multiplyMatrixByTransposed(
    a: DoubleArray,
    aRows: Int,
    aCols: Int,
    b: DoubleArray,
    bRows: Int,
): DoubleArray {
    val result = DoubleArray(aRows * bRows)
    for (i in 0 until aRows) {
        for (j in 0 until bRows) {
            var sum = 0.0
            for (k in 0 until aCols) sum += a[i * aCols + k] * b[j * aCols + k]
            result[i * bRows + j] = sum
        }
    }
    return result
}

internal fun transposeMatrix(matrix: DoubleArray, rows: Int, cols: Int): DoubleArray {
    val result = DoubleArray(rows * cols)
    for (i in 0 until rows) {
        for (j in 0 until cols) result[j * rows + i] = matrix[i * cols + j]
    }
    return result
}

/** 4x4 Gauss-Jordan inverse with partial pivoting. Returns null when singular. */
internal fun invertMatrix4(matrix: DoubleArray): DoubleArray? {
    val augmented = DoubleArray(32)
    for (i in 0 until 4) {
        for (j in 0 until 4) augmented[i * 8 + j] = matrix[i * 4 + j]
        augmented[i * 8 + 4 + i] = 1.0
    }
    for (col in 0 until 4) {
        var pivotRow = col
        for (row in col + 1 until 4) {
            if (abs(augmented[row * 8 + col]) > abs(augmented[pivotRow * 8 + col])) {
                pivotRow = row
            }
        }
        if (abs(augmented[pivotRow * 8 + col]) < 1e-12) return null
        if (pivotRow != col) {
            for (k in 0 until 8) {
                val tmp = augmented[col * 8 + k]
                augmented[col * 8 + k] = augmented[pivotRow * 8 + k]
                augmented[pivotRow * 8 + k] = tmp
            }
        }
        val pivot = augmented[col * 8 + col]
        for (k in 0 until 8) augmented[col * 8 + k] /= pivot
        for (row in 0 until 4) {
            if (row == col) continue
            val factor = augmented[row * 8 + col]
            if (factor == 0.0) continue
            for (k in 0 until 8) augmented[row * 8 + k] -= factor * augmented[col * 8 + k]
        }
    }
    return DoubleArray(16).also { result ->
        for (i in 0 until 4) {
            for (j in 0 until 4) result[i * 4 + j] = augmented[i * 8 + 4 + j]
        }
    }
}

internal fun cvTransition(dtSeconds: Double): DoubleArray = doubleArrayOf(
    1.0, 0.0, dtSeconds, 0.0,
    0.0, 1.0, 0.0, dtSeconds,
    0.0, 0.0, 1.0, 0.0,
    0.0, 0.0, 0.0, 1.0,
)

internal fun cvProcessNoise(dtSeconds: Double, accelerationSd: Double): DoubleArray {
    val dt2 = dtSeconds * dtSeconds
    val dt3 = dt2 * dtSeconds
    val dt4 = dt2 * dt2
    val sd2 = accelerationSd * accelerationSd
    val qPosition = sd2 * dt4 / 4.0
    val qCross = sd2 * dt3 / 2.0
    val qVelocity = sd2 * dt2
    return doubleArrayOf(
        qPosition, 0.0, qCross, 0.0,
        0.0, qPosition, 0.0, qCross,
        qCross, 0.0, qVelocity, 0.0,
        0.0, qCross, 0.0, qVelocity,
    )
}

/**
 * Four-state constant-velocity Kalman filter in a local east/north metre plane.
 * Used for both online smoothing and offline RTS smoothing.
 */
internal class TrajectoryKalmanFilter(private val policy: TrajectoryPolicy) {
    private var originLatitude = 0.0
    private var originLongitude = 0.0
    private var originCosLatitude = 1.0
    private var initialized = false
    private var lastUpdateNanos = 0L
    private var lastMeasuredX: Double? = null
    private var lastMeasuredY: Double? = null

    private val state = DoubleArray(STATE_SIZE)
    private val covariance = DoubleArray(STATE_SIZE * STATE_SIZE)

    val isInitialized: Boolean get() = initialized
    val speedMetersPerSecond: Double get() = sqrt(state[2] * state[2] + state[3] * state[3])

    fun reset() {
        initialized = false
        lastUpdateNanos = 0L
        lastMeasuredX = null
        lastMeasuredY = null
        state.fill(0.0)
        covariance.fill(0.0)
    }

    fun feed(sample: TrajectorySample, stationary: Boolean) {
        if (!initialized) {
            initialize(sample.latitude, sample.longitude, sample.accuracyMeters)
            lastUpdateNanos = sample.elapsedRealtimeNanos
            return
        }
        val dtSeconds = ((sample.elapsedRealtimeNanos - lastUpdateNanos) / 1_000_000_000.0)
            .coerceIn(MIN_DT_SECONDS, MAX_DT_SECONDS)
        lastUpdateNanos = sample.elapsedRealtimeNanos
        val previousMeasuredX = lastMeasuredX
        val previousMeasuredY = lastMeasuredY

        predict(dtSeconds)
        updatePosition(
            sample.latitude,
            sample.longitude,
            policy.positionStdMeters(sample.accuracyMeters),
        )

        val doppler = policy.validSpeed(sample)
        if (doppler != null) {
            val value = doppler.toDouble()
            if (speedMetersPerSecond < MIN_SPEED_FOR_DIRECTION_METERS) {
                seedVelocityFromDoppler(value, previousMeasuredX, previousMeasuredY)
            } else {
                updateSpeed(value, dopplerSd(sample))
            }
        }
        if (stationary) forceStationary()
    }

    fun smoothed(sample: TrajectorySample): TrajectorySample = sample.copy(
        latitude = toLatitude(state[1]),
        longitude = toLongitude(state[0]),
        speedMetersPerSecond = speedMetersPerSecond.toFloat(),
    )

    fun initialize(latitude: Double, longitude: Double, accuracyMeters: Float?) {
        originLatitude = latitude
        originLongitude = longitude
        originCosLatitude = cos(Math.toRadians(latitude)).coerceAtLeast(0.001)
        initialized = true
        state.fill(0.0)
        val sigma = policy.positionStdMeters(accuracyMeters)
        covariance.fill(0.0)
        covariance[0] = sigma * sigma
        covariance[5] = sigma * sigma
        covariance[10] = INITIAL_VELOCITY_VARIANCE
        covariance[15] = INITIAL_VELOCITY_VARIANCE
        lastMeasuredX = 0.0
        lastMeasuredY = 0.0
    }

    fun predict(dtSeconds: Double) {
        val transition = cvTransition(dtSeconds)
        val newState = DoubleArray(STATE_SIZE)
        for (i in 0 until STATE_SIZE) {
            var sum = 0.0
            for (k in 0 until STATE_SIZE) sum += transition[i * STATE_SIZE + k] * state[k]
            newState[i] = sum
        }
        newState.copyInto(state)
        val fp = multiplyMatrix(transition, STATE_SIZE, STATE_SIZE, covariance, STATE_SIZE)
        val predicted = multiplyMatrixByTransposed(fp, STATE_SIZE, STATE_SIZE, transition, STATE_SIZE)
        val noise = cvProcessNoise(dtSeconds, ACCELERATION_SD_METERS)
        for (i in covariance.indices) covariance[i] = predicted[i] + noise[i]
    }

    fun stateSnapshot(): DoubleArray = state.copyOf()
    fun covarianceSnapshot(): DoubleArray = covariance.copyOf()

    /** Checks Normalized Innovation Squared (NIS) against χ²(2, 99%) = 9.21. */
    fun positionIsConsistent(sample: TrajectorySample): Boolean {
        if (!initialized) return true
        val dt = (sample.elapsedRealtimeNanos - lastUpdateNanos) / 1_000_000_000.0
        if (dt <= 0.0) return false
        val dx = toLocalX(sample.longitude) - (state[0] + state[2] * dt)
        val dy = toLocalY(sample.latitude) - (state[1] + state[3] * dt)
        val varianceX = covariance[0] + dt * (covariance[2] + covariance[8]) + dt * dt * covariance[10]
        val varianceY = covariance[5] + dt * (covariance[7] + covariance[13]) + dt * dt * covariance[15]
        val sigma = policy.positionStdMeters(sample.accuracyMeters)
        val turnAllowance = maxOf(
            speedMetersPerSecond,
            policy.validSpeed(sample)?.toDouble() ?: 0.0,
        ) * dt
        val innovationX = (varianceX + sigma * sigma + turnAllowance * turnAllowance)
            .coerceAtLeast(MIN_INNOVATION_VARIANCE)
        val innovationY = (varianceY + sigma * sigma + turnAllowance * turnAllowance)
            .coerceAtLeast(MIN_INNOVATION_VARIANCE)
        val normalizedInnovation = dx * dx / innovationX + dy * dy / innovationY
        return normalizedInnovation <= NIS_THRESHOLD_2DOF_99
    }

    fun updatePosition(latitude: Double, longitude: Double, sigmaMeters: Double) {
        val measuredX = toLocalX(longitude)
        val measuredY = toLocalY(latitude)
        val variance = sigmaMeters * sigmaMeters
        val s00 = covariance[0] + variance
        val s01 = covariance[1]
        val s10 = covariance[4]
        val s11 = covariance[5] + variance
        val determinant = s00 * s11 - s01 * s10
        if (abs(determinant) < 1e-12) return
        val inverse00 = s11 / determinant
        val inverse01 = -s01 / determinant
        val inverse10 = -s10 / determinant
        val inverse11 = s00 / determinant

        val gain = DoubleArray(STATE_SIZE * 2)
        for (i in 0 until STATE_SIZE) {
            val p0 = covariance[i * 4]
            val p1 = covariance[i * 4 + 1]
            gain[i * 2] = p0 * inverse00 + p1 * inverse10
            gain[i * 2 + 1] = p0 * inverse01 + p1 * inverse11
        }
        val innovationX = measuredX - state[0]
        val innovationY = measuredY - state[1]
        for (i in 0 until STATE_SIZE) {
            state[i] += gain[i * 2] * innovationX + gain[i * 2 + 1] * innovationY
        }
        lastMeasuredX = state[0]
        lastMeasuredY = state[1]
        josephUpdate(gain, variance)
    }

    fun updateSpeed(speed: Double, speedSd: Double) {
        val vEast = state[2]
        val vNorth = state[3]
        val estimate = sqrt(vEast * vEast + vNorth * vNorth)
        if (estimate < MIN_SPEED_FOR_DIRECTION_METERS) return
        val hEast = vEast / estimate
        val hNorth = vNorth / estimate
        val innovation = speed - estimate
        val phEast = covariance[10] * hEast + covariance[11] * hNorth
        val phNorth = covariance[14] * hEast + covariance[15] * hNorth
        val innovationVariance = hEast * phEast + hNorth * phNorth + speedSd * speedSd
        if (innovationVariance <= 0.0) return

        val gain = DoubleArray(STATE_SIZE)
        for (i in 0 until STATE_SIZE) {
            gain[i] = (
                covariance[i * 4 + 2] * hEast +
                    covariance[i * 4 + 3] * hNorth
                ) / innovationVariance
            state[i] += gain[i] * innovation
        }
        val iMinusKh = DoubleArray(STATE_SIZE * STATE_SIZE)
        for (i in 0 until STATE_SIZE) {
            for (j in 0 until STATE_SIZE) {
                val hj = if (j == 2) hEast else if (j == 3) hNorth else 0.0
                iMinusKh[i * 4 + j] = (if (i == j) 1.0 else 0.0) - gain[i] * hj
            }
        }
        val a = multiplyMatrix(iMinusKh, STATE_SIZE, STATE_SIZE, covariance, STATE_SIZE)
        val left = multiplyMatrixByTransposed(a, STATE_SIZE, STATE_SIZE, iMinusKh, STATE_SIZE)
        for (i in 0 until STATE_SIZE) {
            for (j in 0 until STATE_SIZE) {
                covariance[i * 4 + j] = left[i * 4 + j] + gain[i] * gain[j] * speedSd * speedSd
            }
        }
    }

    fun forceStationary() {
        state[2] = 0.0
        state[3] = 0.0
    }

    private fun josephUpdate(gain: DoubleArray, variance: Double) {
        val iMinusKh = DoubleArray(STATE_SIZE * STATE_SIZE)
        for (i in 0 until STATE_SIZE) {
            for (j in 0 until STATE_SIZE) {
                var value = if (i == j) 1.0 else 0.0
                value -= gain[i * 2] * (if (j == 0) 1.0 else 0.0)
                value -= gain[i * 2 + 1] * (if (j == 1) 1.0 else 0.0)
                iMinusKh[i * 4 + j] = value
            }
        }
        val a = multiplyMatrix(iMinusKh, STATE_SIZE, STATE_SIZE, covariance, STATE_SIZE)
        val left = multiplyMatrixByTransposed(a, STATE_SIZE, STATE_SIZE, iMinusKh, STATE_SIZE)
        for (i in 0 until STATE_SIZE) {
            for (j in 0 until STATE_SIZE) {
                var value = left[i * 4 + j]
                value += variance * (gain[i * 2] * gain[j * 2] + gain[i * 2 + 1] * gain[j * 2 + 1])
                covariance[i * 4 + j] = value
            }
        }
    }

    private fun dopplerSd(sample: TrajectorySample): Double =
        sample.speedAccuracyMetersPerSecond?.toDouble()
            ?.takeIf { it.isFinite() && it >= 0.0 }
            ?.coerceAtLeast(0.1)
            ?: DEFAULT_SPEED_SD_METERS

    private fun seedVelocityFromDoppler(
        doppler: Double,
        previousX: Double?,
        previousY: Double?,
    ) {
        if (doppler < MIN_SEED_SPEED_METERS) return
        val dx = state[0] - (previousX ?: return)
        val dy = state[1] - (previousY ?: return)
        val distance = sqrt(dx * dx + dy * dy)
        if (distance < MIN_SEED_DISTANCE_METERS) return
        state[2] = doppler * dx / distance
        state[3] = doppler * dy / distance
    }

    private fun toLatitude(y: Double): Double =
        (originLatitude + Math.toDegrees(y / EARTH_RADIUS_METERS)).coerceIn(-90.0, 90.0)

    private fun toLongitude(x: Double): Double =
        ((originLongitude + Math.toDegrees(x / (EARTH_RADIUS_METERS * originCosLatitude)) + 540.0) % 360.0) - 180.0

    private fun toLocalX(longitude: Double): Double {
        val deltaLon = ((longitude - originLongitude + 540.0) % 360.0) - 180.0
        return Math.toRadians(deltaLon) * EARTH_RADIUS_METERS * originCosLatitude
    }

    private fun toLocalY(latitude: Double): Double =
        Math.toRadians(latitude - originLatitude) * EARTH_RADIUS_METERS

    private companion object {
        const val STATE_SIZE = 4
        const val EARTH_RADIUS_METERS = 6_371_000.0
        const val MIN_DT_SECONDS = 0.05
        const val MAX_DT_SECONDS = 30.0
        const val DEFAULT_SPEED_SD_METERS = 1.0
        const val MIN_SPEED_FOR_DIRECTION_METERS = 0.3
        const val MIN_SEED_SPEED_METERS = 0.5
        const val MIN_SEED_DISTANCE_METERS = 0.5
        const val INITIAL_VELOCITY_VARIANCE = 25.0
        const val ACCELERATION_SD_METERS = 0.5
        const val NIS_THRESHOLD_2DOF_99 = 9.21
        const val MIN_INNOVATION_VARIANCE = 4.0
    }
}
