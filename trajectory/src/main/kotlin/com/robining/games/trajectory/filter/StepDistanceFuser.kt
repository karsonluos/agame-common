package com.robining.games.trajectory.filter

import kotlin.math.max
import kotlin.math.min

/**
 * Configuration for [StepDistanceFuser].
 */
public data class StepDistanceFuserOptions(
    /** Initial fixed stride in meters (default 0.7055m = 170cm * 0.415). */
    public val initialStrideMeters: Double = StepDistanceFuser.DEFAULT_STRIDE_METERS,
    /** Strong outdoor GNSS horizontal accuracy ceiling in meters (default 15.0m). */
    public val strongGnssMaxAccuracyMeters: Double = 15.0,
    /** Vehicle bump suppression speed threshold in m/s (default 4.0 m/s). */
    public val vehicleSpeedSuppressMps: Double = 4.0,
    /** Vehicle speed suppression hold duration in ms (default 5000ms). */
    public val vehicleHoldMs: Long = 5_000L,
    /** Consecutive steps required to confirm walking and reject hand jitter (default 3). */
    public val jitterConfirmSteps: Int = 3,
    /** Time window in ms to accumulate jitter confirmation steps (default 4000ms). */
    public val jitterWindowMs: Long = 4_000L,
    /** Lower bound for stride clamping in meters (default 0.45m). */
    public val minStrideMeters: Double = 0.45,
    /** Upper bound for stride clamping in meters (default 1.40m). */
    public val maxStrideMeters: Double = 1.40,
)

/**
 * Segmented step-counter + GNSS complementary distance accumulator (pure Kotlin/JVM).
 *
 * 1. Under strong 1 Hz outdoor GNSS (accuracy <= 15m) with continuous GNSS progress, GPS distance
 *    is authoritative and step estimates do not inflate totals.
 * 2. Under weak signal, sparse indoor Wi-Fi (~20s/fix), dead zones, or pacing in small circles,
 *    steps smoothly advance distance using fixed industry-standard height-based stride
 *    (walk: `heightCm * 0.415%`, fallback 170cm -> 0.7055m; run: `heightCm * 0.60%`, fallback 1.02m)
 *    with no online EMA calibration drift.
 * 3. When a sparse GNSS/Wi-Fi fix commits `gpsDeltaMeters`, only the positive excess
 *    `max(0, gpsDeltaMeters - intervalStepCreditMeters)` is added, guaranteeing strict monotonicity
 *    and zero double-counting.
 * 4. Batched screen-off pedometer bursts deduct GNSS distance already counted during the silent interval.
 * 5. Anti-jitter (>= 3 steps) and vehicle speed (> 4.0 m/s) suppression prevent false step distance.
 */
public class StepDistanceFuser(
    options: StepDistanceFuserOptions = StepDistanceFuserOptions(),
) {
    private val strongGnssMaxAcc: Double = options.strongGnssMaxAccuracyMeters
    private val vehicleSpeedMps: Double = options.vehicleSpeedSuppressMps
    private val vehicleHoldMs: Long = options.vehicleHoldMs
    private val jitterConfirmSteps: Int = options.jitterConfirmSteps
    private val jitterWindowMs: Long = options.jitterWindowMs
    private val minStride: Double = options.minStrideMeters
    private val maxStride: Double = options.maxStrideMeters

    private var totalDistanceMeters: Double = 0.0
    private var strideMeters: Double = clampStride(options.initialStrideMeters)
    private var stepEnabled: Boolean = true

    /** Step-estimated meters already credited since the previous GNSS reconciliation. */
    private var intervalStepCreditMeters: Double = 0.0
    /** Net GNSS meters added since the previous pedometer event (preserved across segment boundaries to deduplicate screen-off step bursts). */
    private var gnssMetersSinceLastStep: Double = 0.0
    /** Cumulative strong outdoor GNSS coverage duration (ms) since the previous pedometer event. */
    private var strongGnssCoveredSinceLastStepMs: Long = 0L
    private var lastStepMonoMs: Long = -1L
    private var lastGnssCommitMonoMs: Long = -1L
    private var lastStrongGnssMonoMs: Long = -1L
    private var lastStrongGnssCommitMonoMs: Long = -1L
    private var lastHighSpeedGnssMonoMs: Long = -1L

    private var pendingJitterSteps: Int = 0
    private var pendingJitterStartMs: Long = -1L
    private var walkingConfirmedUntilMs: Long = -1L

    /** Enables or disables step complement (disable for explicit non-pedestrian sports like cycling/driving). */
    @Synchronized
    public fun setStepComplementEnabled(enabled: Boolean) {
        stepEnabled = enabled
        if (!enabled) {
            pendingJitterSteps = 0
            pendingJitterStartMs = -1L
        }
    }

    /** Resets all state for a brand new recording session. */
    @Synchronized
    public fun reset(initialStrideMeters: Double? = null) {
        totalDistanceMeters = 0.0
        if (initialStrideMeters != null && initialStrideMeters.isFinite() && initialStrideMeters > 0.0) {
            strideMeters = clampStride(initialStrideMeters)
        }
        resetIntervalState()
        gnssMetersSinceLastStep = 0.0
        strongGnssCoveredSinceLastStepMs = 0L
        lastStepMonoMs = -1L
        lastStrongGnssMonoMs = -1L
        lastStrongGnssCommitMonoMs = -1L
        lastHighSpeedGnssMonoMs = -1L
    }

    /** Seeds existing cumulative distance when resuming or recovering a track. */
    @Synchronized
    public fun seedDistance(distanceMeters: Double, initialStrideMeters: Double? = null) {
        reset(initialStrideMeters)
        if (distanceMeters.isFinite() && distanceMeters > 0.0) {
            totalDistanceMeters = distanceMeters
        }
    }

    /** Clears cross-segment step/GNSS reconciliation credits at pause or segment boundaries. */
    @Synchronized
    public fun onSegmentBoundary() {
        resetIntervalState()
    }

    /** Feeds per-fix metadata (even if the fix does not commit a track point) for strong-GNSS and vehicle detection. */
    @Synchronized
    public fun onGnssFixMeta(
        monoMs: Long,
        accuracyMeters: Double,
        speedMps: Double,
        isNetworkSource: Boolean,
    ) {
        if (monoMs < 0L) return
        if (!isNetworkSource && speedMps.isFinite() && speedMps > vehicleSpeedMps) {
            lastHighSpeedGnssMonoMs = monoMs
            pendingJitterSteps = 0
            pendingJitterStartMs = -1L
            walkingConfirmedUntilMs = -1L
        }
        if (!isNetworkSource && accuracyMeters.isFinite() && accuracyMeters > 0.0 && accuracyMeters <= strongGnssMaxAcc) {
            if (lastStrongGnssMonoMs >= 0L && monoMs > lastStrongGnssMonoMs) {
                val dtMs = monoMs - lastStrongGnssMonoMs
                if (dtMs <= STRONG_GNSS_FRESH_MS) {
                    strongGnssCoveredSinceLastStepMs += dtMs
                }
            }
            lastStrongGnssMonoMs = monoMs
        }
    }

    /**
     * Feeds a pedometer step delta and returns the net distance increment (meters, >= 0) to add to total distance.
     */
    @Synchronized
    public fun onSteps(deltaSteps: Int, monoMs: Long): Double {
        if (!stepEnabled || deltaSteps <= 0 || deltaSteps > MAX_PLAUSIBLE_STEP_DELTA || monoMs < 0L) {
            return 0.0
        }
        if (lastHighSpeedGnssMonoMs >= 0L &&
            monoMs >= lastHighSpeedGnssMonoMs &&
            monoMs - lastHighSpeedGnssMonoMs <= vehicleHoldMs
        ) {
            lastStepMonoMs = monoMs
            gnssMetersSinceLastStep = 0.0
            strongGnssCoveredSinceLastStepMs = 0L
            return 0.0
        }

        val silentSincePrevStepMs = if (lastStepMonoMs >= 0L) monoMs - lastStepMonoMs else 0L
        val isBatchedBurst = deltaSteps >= BATCHED_STEP_MIN_DELTA &&
            (lastStepMonoMs < 0L || silentSincePrevStepMs >= BATCHED_STEP_MIN_SILENT_MS)

        val effectiveSteps: Int
        val activelyWalking = walkingConfirmedUntilMs >= 0L && monoMs <= walkingConfirmedUntilMs
        if (activelyWalking || deltaSteps >= jitterConfirmSteps) {
            effectiveSteps = pendingJitterSteps + deltaSteps
            pendingJitterSteps = 0
            pendingJitterStartMs = -1L
            walkingConfirmedUntilMs = monoMs + WALKING_HOLD_MS
        } else {
            if (pendingJitterSteps == 0 || pendingJitterStartMs < 0L ||
                monoMs - pendingJitterStartMs > jitterWindowMs
            ) {
                pendingJitterSteps = 0
                pendingJitterStartMs = monoMs
            }
            pendingJitterSteps += deltaSteps
            if (pendingJitterSteps >= jitterConfirmSteps) {
                effectiveSteps = pendingJitterSteps
                pendingJitterSteps = 0
                pendingJitterStartMs = -1L
                walkingConfirmedUntilMs = monoMs + WALKING_HOLD_MS
            } else {
                return 0.0
            }
        }

        val gnssDuringSilence = gnssMetersSinceLastStep
        val strongCoveredDuringSilenceMs = strongGnssCoveredSinceLastStepMs
        gnssMetersSinceLastStep = 0.0
        strongGnssCoveredSinceLastStepMs = 0L
        lastStepMonoMs = monoMs

        val strongGnssFresh = lastStrongGnssMonoMs >= 0L &&
            monoMs - lastStrongGnssMonoMs <= STRONG_GNSS_FRESH_MS
        val strongGnssAdvancing = lastStrongGnssCommitMonoMs >= 0L &&
            monoMs - lastStrongGnssCommitMonoMs <= STRONG_GNSS_ACTIVE_COMMIT_MS
        if (strongGnssFresh && strongGnssAdvancing && !isBatchedBurst) {
            return 0.0
        }

        if (isBatchedBurst && silentSincePrevStepMs > 0L && gnssDuringSilence > 0.0 &&
            strongCoveredDuringSilenceMs >= (silentSincePrevStepMs * BATCHED_STRONG_GNSS_COVERAGE_RATIO).toLong()
        ) {
            return 0.0
        }

        val rawStepMeters = effectiveSteps * strideMeters
        val addedMeters = if (isBatchedBurst) {
            max(0.0, rawStepMeters - gnssDuringSilence)
        } else {
            rawStepMeters
        }

        if (addedMeters > 0.0) {
            intervalStepCreditMeters += addedMeters
            totalDistanceMeters += addedMeters
        }
        return addedMeters
    }

    /**
     * Reconciles a committed GNSS/network distance delta against step credits and returns the net increment (meters, >= 0).
     */
    @Synchronized
    public fun onGnssDistance(
        gpsDeltaMeters: Double,
        monoMs: Long,
        accuracyMeters: Double,
        isNetworkSource: Boolean,
    ): Double {
        if (!gpsDeltaMeters.isFinite() || gpsDeltaMeters <= 0.0) {
            return 0.0
        }
        val dtSinceLastCommitMs = if (lastGnssCommitMonoMs >= 0L && monoMs >= lastGnssCommitMonoMs) {
            monoMs - lastGnssCommitMonoMs
        } else {
            SPARSE_GNSS_GAP_MS + 1L
        }
        lastGnssCommitMonoMs = monoMs

        val strongFix = !isNetworkSource && accuracyMeters.isFinite() &&
            accuracyMeters > 0.0 && accuracyMeters <= strongGnssMaxAcc
        if (strongFix) {
            lastStrongGnssMonoMs = monoMs
            lastStrongGnssCommitMonoMs = monoMs
        }

        val netAdd = max(0.0, gpsDeltaMeters - intervalStepCreditMeters)
        intervalStepCreditMeters = if (isNetworkSource || dtSinceLastCommitMs > SPARSE_GNSS_GAP_MS) {
            0.0
        } else {
            max(0.0, intervalStepCreditMeters - gpsDeltaMeters)
        }
        gnssMetersSinceLastStep += netAdd
        totalDistanceMeters += netAdd
        return netAdd
    }

    @Synchronized
    public fun getDistanceMeters(): Double = totalDistanceMeters

    @Synchronized
    public fun getStrideMeters(): Double = strideMeters

    @Synchronized
    public fun getIntervalStepCreditMeters(): Double = intervalStepCreditMeters

    private fun resetIntervalState() {
        intervalStepCreditMeters = 0.0
        lastGnssCommitMonoMs = -1L
        pendingJitterSteps = 0
        pendingJitterStartMs = -1L
        walkingConfirmedUntilMs = -1L
    }

    private fun clampStride(stride: Double): Double {
        if (!stride.isFinite() || stride <= 0.0) return DEFAULT_STRIDE_METERS
        return max(minStride, min(maxStride, stride))
    }

    public companion object {
        private const val DEFAULT_HEIGHT_CM: Double = 170.0
        private const val WALK_STRIDE_HEIGHT_RATIO: Double = 0.00415
        private const val RUN_STRIDE_HEIGHT_RATIO: Double = 0.0060
        public const val DEFAULT_STRIDE_METERS: Double = DEFAULT_HEIGHT_CM * WALK_STRIDE_HEIGHT_RATIO
        private const val WALKING_HOLD_MS: Long = 6_000L
        private const val STRONG_GNSS_FRESH_MS: Long = 3_500L
        private const val STRONG_GNSS_ACTIVE_COMMIT_MS: Long = 5_000L
        private const val SPARSE_GNSS_GAP_MS: Long = 5_000L
        private const val BATCHED_STEP_MIN_DELTA: Int = 20
        private const val BATCHED_STEP_MIN_SILENT_MS: Long = 15_000L
        private const val BATCHED_STRONG_GNSS_COVERAGE_RATIO: Double = 0.70
        private const val MAX_PLAUSIBLE_STEP_DELTA: Int = 5_000

        /**
         * Industry-standard height-based fixed stride estimation:
         * - Walking: `heightCm * 0.00415` (fallback 170cm -> 0.7055m, clamped to `[0.45, 1.05]m`)
         * - Running: `heightCm * 0.0060` (fallback 170cm -> 1.02m, clamped to `[0.65, 1.40]m`)
         */
        public fun strideFromHeight(heightCm: Double?, isRunning: Boolean = false): Double {
            val effectiveHeight = if (heightCm == null || !heightCm.isFinite() || heightCm < 100.0 || heightCm > 230.0) {
                DEFAULT_HEIGHT_CM
            } else {
                heightCm
            }
            return if (isRunning) {
                (effectiveHeight * RUN_STRIDE_HEIGHT_RATIO).coerceIn(0.65, 1.40)
            } else {
                (effectiveHeight * WALK_STRIDE_HEIGHT_RATIO).coerceIn(0.45, 1.05)
            }
        }
    }
}
