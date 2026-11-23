package com.robining.games.trajectory.speed

import com.robining.games.trajectory.diagnostics.TrajectoryTracer
import java.util.Locale
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sqrt

/**
 * Short-horizon speed prediction fusing GNSS Doppler, position-derived speed,
 * IMU acceleration, and cadence/stride estimation with zero-velocity updates (ZUPT).
 * All timestamps use monotonic `elapsedRealtimeNanos` at acquisition time.
 */
public class ImuSpeedFusion(
    private val maxSpeedMetersPerSecond: Double = 60.0,
    private val tracer: TrajectoryTracer = TrajectoryTracer.NONE,
) {
    public var metersPerSecond: Double = 0.0
        private set

    public val speedStandardDeviation: Double
        get() = sqrt(speedVariance)

    public var hasMotionEvidence: Boolean = false
        private set

    private var speedVariance = INITIAL_SPEED_VARIANCE
    private var accelerationBias = 0.0
    private var lastPredictNanos = 0L
    private var lastSpeedObservationNanos = 0L
    private var lastGnssNanos = Long.MIN_VALUE
    private var lastGnssSd = Double.POSITIVE_INFINITY
    private var lastGnssIsFused = false
    private var lastPositionNanos = Long.MIN_VALUE
    private var lastDecayNanos = 0L
    private var stepFreshnessSeconds = CADENCE_ACTIVE_SECONDS
    private var stepsAreBatched = false
    private var pendingStartDelta = 0.0
    private data class AccelerationInterval(val start: Long, val end: Long, val acceleration: Double)
    private val accelerationHistory = ArrayDeque<AccelerationInterval>()

    private var lastStepNanos = 0L
    private var cadenceStepsPerSecond = 0.0
    private var strideMeters = DEFAULT_STRIDE_METERS
    private var strideSamples = 0
    private val pedestrianMotion = PedestrianMotionDetector()
    private var lastInertialGaitNanos = 0L
    private var lastInertialCorrectionNanos = 0L
    private var pedestrianStopLocked = false

    /** Explicit activity context prevents vehicle vibration from becoming a walking estimate. */
    public var pedestrianMode: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            pedestrianMotion.reset()
            lastInertialGaitNanos = 0L
            lastInertialCorrectionNanos = 0L
            pedestrianStopLocked = false
        }

    private var smoothedAcceleration = 0.0
    private var accelerationOnsetNanos = 0L
    private var lastGnssObservedSpeed = 0.0
    private var quietSinceNanos = 0L
    private var stationaryLocked = false
    private var lockReleaseStreak = 0
    private var lastDisplacementMeters: Double? = null
    private var previousGnssSpeed = 0.0
    private var traceFrame = 0
    private var lastStillnessTraceNanos = 0L
    private var lastStillnessTraceReason: String? = null

    private fun fmt(value: Double, digits: Int = 2): String =
        String.format(Locale.US, "%." + digits + "f", value)

    public fun predict(
        elapsedRealtimeNanos: Long,
        alongMotionMetersPerSecondSquared: Double?,
        horizontalMagnitudeMetersPerSecondSquared: Double? = null,
        recentDisplacementMeters: Double? = null,
    ) {
        tracer.trace("IMU-INPUT") {
            "sampleNs=$elapsedRealtimeNanos along=$alongMotionMetersPerSecondSquared " +
                "mag=$horizontalMagnitudeMetersPerSecondSquared disp=$recentDisplacementMeters"
        }
        val last = lastPredictNanos
        if (last <= 0L) {
            lastPredictNanos = elapsedRealtimeNanos
            if (lastSpeedObservationNanos <= 0L) lastSpeedObservationNanos = elapsedRealtimeNanos
            return
        }
        val dt = (elapsedRealtimeNanos - last) / 1_000_000_000.0
        if (dt <= 0.0) return
        lastPredictNanos = elapsedRealtimeNanos
        val along = alongMotionMetersPerSecondSquared?.takeIf { it.isFinite() && abs(it) <= 25.0 }
        if (dt > MAX_PREDICT_GAP_SECONDS) {
            speedVariance += LOST_INTEGRATION_VARIANCE
            accelerationHistory.clear()
            pedestrianMotion.reset()
            return
        }

        if (pedestrianMode) updatePedestrianMotion(elapsedRealtimeNanos, horizontalMagnitudeMetersPerSecondSquared)

        if (++traceFrame % 10 == 0) {
            tracer.trace("IMU") {
                "sampleNs=$elapsedRealtimeNanos v=${fmt(metersPerSecond)} sd=${fmt(speedStandardDeviation)} " +
                    "bias=${fmt(accelerationBias, 3)} along=${alongMotionMetersPerSecondSquared?.let { fmt(it, 3) } ?: "-"} " +
                    "mag=${horizontalMagnitudeMetersPerSecondSquared?.let { fmt(it, 3) } ?: "-"} " +
                    "cad=${fmt(cadenceStepsPerSecond)} motion=$hasMotionEvidence quiet=$isQuietTiming " +
                    "locked=$stationaryLocked gnss=${fmt(lastGnssObservedSpeed)}"
            }
        }
        val acceleration = along?.minus(accelerationBias)
        val integrates = acceleration != null && !pedestrianMode && !isCadenceActive(elapsedRealtimeNanos)
        accelerationHistory.addLast(
            AccelerationInterval(last, elapsedRealtimeNanos, if (integrates) acceleration else 0.0),
        )
        while (accelerationHistory.isNotEmpty() &&
            elapsedRealtimeNanos - accelerationHistory.first().end > 3_000_000_000L
        ) accelerationHistory.removeFirst()

        if (stationaryLocked) {
            metersPerSecond = 0.0
            speedVariance = STATIONARY_SPEED_VARIANCE
            lastDisplacementMeters = recentDisplacementMeters
            if (acceleration != null) {
                if (!pedestrianMode) {
                    if (abs(acceleration) > 0.25) pendingStartDelta += acceleration * dt
                    else pendingStartDelta = 0.0
                    detectMotionOnset(elapsedRealtimeNanos, acceleration, dt)
                }
                if (hasMotionEvidence) {
                    releaseStationaryLock(elapsedRealtimeNanos, "sustained_acceleration")
                    metersPerSecond = pendingStartDelta.coerceIn(0.0, maxSpeedMetersPerSecond)
                    pendingStartDelta = 0.0
                } else if (abs(acceleration) <= 0.25 &&
                    horizontalMagnitudeMetersPerSecondSquared != null &&
                    horizontalMagnitudeMetersPerSecondSquared <= STILL_ACCELERATION_MAGNITUDE
                ) {
                    accelerationBias += (1.0 - exp(-dt / 0.75)) * acceleration
                }
            }
            return
        }
        if (integrates) {
            metersPerSecond = (metersPerSecond + acceleration * dt).coerceIn(0.0, maxSpeedMetersPerSecond)
            detectMotionOnset(elapsedRealtimeNanos, acceleration, dt)
        }
        lastDisplacementMeters = recentDisplacementMeters
        updateStillness(elapsedRealtimeNanos, horizontalMagnitudeMetersPerSecondSquared, recentDisplacementMeters)
        val processNoise = if (metersPerSecond < LOW_SPEED_NOISE_BOOST_BELOW) {
            ACCELERATION_NOISE * LOW_SPEED_NOISE_BOOST
        } else {
            ACCELERATION_NOISE
        }
        speedVariance += processNoise * processNoise * dt
    }

    public fun correctSpeed(
        elapsedRealtimeNanos: Long,
        metersPerSecond: Double,
        standardDeviation: Double = DEFAULT_OBSERVATION_SD_METERS,
        recentDisplacementMeters: Double? = lastDisplacementMeters,
        isFusedProvider: Boolean = false,
    ) {
        if (!metersPerSecond.isFinite() || metersPerSecond !in 0.0..maxSpeedMetersPerSecond ||
            !standardDeviation.isFinite() || standardDeviation !in 0.0..3.0 ||
            elapsedRealtimeNanos <= lastGnssNanos ||
            lastPredictNanos - elapsedRealtimeNanos > 2_000_000_000L
        ) return
        lastDisplacementMeters = recentDisplacementMeters?.takeIf { it.isFinite() && it >= 0.0 }
        val previousGnssTime = lastGnssNanos
        val repeatedPreciseZero = metersPerSecond <= 0.05 && standardDeviation <= 0.3 &&
            lastGnssObservedSpeed <= 0.05 && lastGnssSd <= 0.3 &&
            previousGnssTime != Long.MIN_VALUE &&
            elapsedRealtimeNanos - previousGnssTime in 1..2_000_000_000L
        if (previousGnssTime != Long.MIN_VALUE) {
            val unpredictedSeconds = ((elapsedRealtimeNanos - maxOf(previousGnssTime, lastPredictNanos)) / 1e9)
                .coerceIn(0.0, 2.0)
            speedVariance += ACCELERATION_NOISE * ACCELERATION_NOISE * unpredictedSeconds
        }
        val measured = metersPerSecond
        lastGnssObservedSpeed = measured
        lastGnssNanos = elapsedRealtimeNanos
        lastGnssSd = standardDeviation
        lastGnssIsFused = isFusedProvider
        val motionTime = maxOf(elapsedRealtimeNanos, lastPredictNanos)
        val walkingEstimate = when {
            isCadenceActive(motionTime) -> cadenceStepsPerSecond * strideMeters
            else -> inertialWalkingSpeed(motionTime)
        }
        if (isFusedProvider && walkingEstimate != null && measured < walkingEstimate * 0.6) {
            tracer.trace("GNSS-CORR") {
                "sampleNs=$elapsedRealtimeNanos meas=$measured ignored=true reason=fused_speed_lags_walking"
            }
            return
        }
        if (measured <= STILL_SPEED_METERS_PER_SECOND && isCadenceActive(elapsedRealtimeNanos)) {
            tracer.trace("GNSS-CORR") {
                "sampleNs=$elapsedRealtimeNanos meas=$measured sd=$standardDeviation ignored=true reason=active_cadence"
            }
            return
        }
        if (measured > FAST_MOVING_GNSS_SPEED) cadenceStepsPerSecond = 0.0
        if (repeatedPreciseZero && abs(accelerationSince(elapsedRealtimeNanos)) <= 0.1) {
            lastSpeedObservationNanos = maxOf(lastSpeedObservationNanos, elapsedRealtimeNanos)
            markStationary(elapsedRealtimeNanos, null, "repeated_precise_zero")
            lastPredictNanos = maxOf(lastPredictNanos, elapsedRealtimeNanos)
            return
        }

        if (stationaryLocked) {
            if (pedestrianMode && pedestrianStopLocked && isFusedProvider &&
                measured <= CADENCE_STOP_MAX_GNSS_SPEED && walkingEstimate == null &&
                pedestrianMotion.hasRecentInput(motionTime) && pedestrianMotion.lastQuietNanos > 0L &&
                motionTime - pedestrianMotion.lastQuietNanos in 0..3_000_000_000L
            ) {
                if (measured + 2.0 * standardDeviation <= 0.55 ||
                    (pedestrianMotion.hasRecentInput(motionTime) && pedestrianMotion.quietSinceNanos > 0L)
                ) lastSpeedObservationNanos = maxOf(lastSpeedObservationNanos, elapsedRealtimeNanos)
                return
            }
            val clearlyMoving = measured - 2.0 * standardDeviation >= 0.15
            lockReleaseStreak = if (clearlyMoving) lockReleaseStreak + 1 else 0
            val positionEvidence = (lastDisplacementMeters ?: 0.0) > 0.4
            val release = (measured > SNAP_MIN_SPEED_METERS_PER_SECOND && clearlyMoving) ||
                (lockReleaseStreak >= 2 && positionEvidence) ||
                (clearlyMoving && hasMotionEvidence)
            if (!release) {
                if (measured + 2.0 * standardDeviation <= 0.55 ||
                    (lastDisplacementMeters?.let { it <= 0.4 } == true)
                ) lastSpeedObservationNanos = maxOf(lastSpeedObservationNanos, elapsedRealtimeNanos)
                tracer.trace("GNSS-CORR") {
                    "sampleNs=$elapsedRealtimeNanos meas=${fmt(measured)} sd=${fmt(standardDeviation)} " +
                        "locked=true ignored=true reason=insufficient_start_evidence streak=$lockReleaseStreak"
                }
                return
            }
            releaseStationaryLock(elapsedRealtimeNanos, "gnss_motion")
        }

        if (standardDeviation <= 0.5 && isCadenceActive(elapsedRealtimeNanos) && measured <= 3.5) {
            learnStride(measured)
        }
        val compensated = (measured + accelerationSince(elapsedRealtimeNanos))
            .coerceIn(0.0, maxSpeedMetersPerSecond)
        lastPredictNanos = maxOf(lastPredictNanos, elapsedRealtimeNanos)
        val observationVariance = standardDeviation.coerceAtLeast(MIN_OBSERVATION_SD_METERS).let { it * it }
        val innovation = compensated - this.metersPerSecond

        val steadySlow = measured >= SLOW_SNAP_MIN_SPEED && previousGnssSpeed >= SLOW_SNAP_MIN_SPEED
        previousGnssSpeed = measured
        val movingByPosition = (lastDisplacementMeters ?: 0.0) > SNAP_MIN_DISPLACEMENT_METERS

        val trustworthy = observationVariance <= SNAP_MAX_OBSERVATION_VARIANCE &&
            measured > STILL_SPEED_METERS_PER_SECOND
        val shouldSnap = trustworthy && (
            measured > SNAP_MIN_SPEED_METERS_PER_SECOND ||
                steadySlow ||
                (hasMotionEvidence && abs(innovation) > SNAP_INNOVATION_METERS_PER_SECOND) ||
                (movingByPosition && abs(innovation) > SNAP_MIN_DISPLACEMENT_METERS)
            )
        tracer.trace("GNSS-CORR") {
            "sampleNs=$elapsedRealtimeNanos meas=${fmt(measured)} sd=${fmt(standardDeviation)} " +
                "innov=${fmt(innovation)} snap=$shouldSnap fused=${fmt(this.metersPerSecond)} locked=$stationaryLocked"
        }
        if (shouldSnap) {
            this.metersPerSecond = compensated
            speedVariance = observationVariance
            lastSpeedObservationNanos = maxOf(lastSpeedObservationNanos, elapsedRealtimeNanos)
            hasMotionEvidence = true
            return
        }

        val gain = speedVariance / (speedVariance + observationVariance)
        this.metersPerSecond = (this.metersPerSecond + gain * innovation).coerceIn(0.0, maxSpeedMetersPerSecond)
        speedVariance *= (1.0 - gain)
        lastSpeedObservationNanos = maxOf(lastSpeedObservationNanos, elapsedRealtimeNanos)
        if (measured > STILL_SPEED_METERS_PER_SECOND) hasMotionEvidence = true
    }

    public fun noteObservedSpeed(metersPerSecond: Double, elapsedRealtimeNanos: Long = lastPredictNanos) {
        if (!metersPerSecond.isFinite() || metersPerSecond !in 0.0..maxSpeedMetersPerSecond ||
            elapsedRealtimeNanos < lastGnssNanos
        ) return
        lastGnssObservedSpeed = metersPerSecond
        lastGnssNanos = elapsedRealtimeNanos
        lastGnssSd = Double.POSITIVE_INFINITY
    }

    public fun correctPositionSpeed(time: Long, speed: Double, sd: Double) {
        if (!speed.isFinite() || speed !in 0.0..maxSpeedMetersPerSecond ||
            !sd.isFinite() || sd !in 0.0..3.0 || time <= lastPositionNanos ||
            (time < lastGnssNanos && lastGnssSd <= 0.7) ||
            lastPredictNanos - time > 2_000_000_000L
        ) return
        lastPositionNanos = time
        if (freshGnss(time) && lastGnssObservedSpeed > STILL_SPEED_METERS_PER_SECOND && lastGnssSd <= 0.5) return
        if (speed > STILL_SPEED_METERS_PER_SECOND) {
            hasMotionEvidence = true
            releaseStationaryLock(time, "position_motion")
        }
        updateSecondarySpeed((speed + accelerationSince(time)).coerceIn(0.0, maxSpeedMetersPerSecond), sd.coerceAtLeast(0.8))
        lastSpeedObservationNanos = maxOf(lastSpeedObservationNanos, time)
        lastPredictNanos = maxOf(lastPredictNanos, time)
    }

    public fun onStep(elapsedRealtimeNanos: Long) {
        val rejection = when {
            elapsedRealtimeNanos <= lastStepNanos -> "non_increasing_step_time"
            elapsedRealtimeNanos < lastGnssNanos && lastGnssSd <= 0.7 -> "older_than_precise_gnss"
            else -> null
        }
        traceStep("detector", elapsedRealtimeNanos, rejection ?: "accepted")
        if (rejection != null) return
        val last = lastStepNanos
        lastStepNanos = elapsedRealtimeNanos
        stepsAreBatched = false
        stepFreshnessSeconds = CADENCE_ACTIVE_SECONDS
        if (stationaryLocked) releaseStationaryLock(elapsedRealtimeNanos, "step_detector")
        if (last <= 0L) {
            traceCadence(elapsedRealtimeNanos, 0.0, "first_step_waiting_for_interval")
            return
        }
        val gap = (elapsedRealtimeNanos - last) / 1e9
        if (gap <= 0.0 || gap > MAX_STEP_GAP_SECONDS) {
            cadenceStepsPerSecond = 0.0
            traceCadence(elapsedRealtimeNanos, 0.0, "step_gap_reset")
            return
        }
        if (gap < 1.0 / MAX_CADENCE_STEPS_PER_SECOND) {
            stepsAreBatched = true
            traceCadence(elapsedRealtimeNanos, 0.0, "clustered_step_timestamp")
            return
        }
        observeCadence(1.0 / gap, elapsedRealtimeNanos)
    }

    public fun onStepBatch(count: Int, startNanos: Long, endNanos: Long) {
        val seconds = (endNanos - startNanos) / 1e9
        val rejection = when {
            count !in 1..64 -> "invalid_batch_count"
            seconds !in 0.25..12.0 -> "invalid_batch_interval"
            endNanos <= lastStepNanos -> "non_increasing_step_time"
            endNanos < lastGnssNanos && lastGnssSd <= 0.7 -> "older_than_precise_gnss"
            else -> null
        }
        traceStep("batch", endNanos, rejection ?: "accepted", count, startNanos)
        if (rejection != null) return
        lastStepNanos = endNanos
        stepsAreBatched = true
        stepFreshnessSeconds = (seconds + 1.0).coerceIn(CADENCE_ACTIVE_SECONDS, 12.0)
        observeCadence(count / seconds, endNanos)
    }

    public fun hasRecentSteps(time: Long): Boolean = isCadenceActive(time)

    public fun isAvailable(time: Long): Boolean {
        val hasObservation = lastGnssNanos != Long.MIN_VALUE || lastPositionNanos != Long.MIN_VALUE || hasMotionEvidence
        return hasObservation && time >= lastSpeedObservationNanos &&
            (time - lastSpeedObservationNanos <= 8_000_000_000L || isCadenceActive(time))
    }

    public fun markStationary(
        elapsedRealtimeNanos: Long,
        alongMotionMetersPerSecondSquared: Double?,
        reason: String = "explicit_stop",
    ) {
        if (reason == "pedestrian_stop") {
            cadenceStepsPerSecond = 0.0
            lastSpeedObservationNanos = maxOf(lastSpeedObservationNanos, elapsedRealtimeNanos)
        }
        metersPerSecond = 0.0
        speedVariance = STATIONARY_SPEED_VARIANCE
        hasMotionEvidence = false
        if (alongMotionMetersPerSecondSquared != null &&
            alongMotionMetersPerSecondSquared.isFinite() &&
            abs(alongMotionMetersPerSecondSquared - accelerationBias) <= 0.25
        ) {
            accelerationBias += ZUPT_BIAS_GAIN * (alongMotionMetersPerSecondSquared - accelerationBias)
        }
        enterStationaryLock(elapsedRealtimeNanos, reason)
    }

    public val biasMetersPerSecondSquared: Double get() = accelerationBias
    public val cadence: Double get() = cadenceStepsPerSecond
    public val lastStepElapsedNanos: Long get() = lastStepNanos
    public val isQuietTiming: Boolean get() = quietSinceNanos != 0L
    public val isStationaryLocked: Boolean get() = stationaryLocked
    public val observedGnssSpeed: Double get() = lastGnssObservedSpeed
    public val observedDisplacementMeters: Double? get() = lastDisplacementMeters
    public val bias: Double get() = accelerationBias

    public fun decayWithoutGnss(elapsedRealtimeNanos: Long) {
        if (elapsedRealtimeNanos <= lastDecayNanos) return
        val previous = lastDecayNanos
        lastDecayNanos = elapsedRealtimeNanos
        if (lastSpeedObservationNanos <= 0L || isCadenceActive(elapsedRealtimeNanos)) return
        val onset = lastSpeedObservationNanos + (GNSS_STALE_SECONDS * 1e9).toLong()
        if (elapsedRealtimeNanos <= onset) return
        val dt = (elapsedRealtimeNanos - maxOf(previous, onset)) / 1e9
        metersPerSecond *= exp(-dt / 2.0)
        if (elapsedRealtimeNanos - onset >= (GNSS_DECAY_SECONDS * 1e9).toLong()) {
            metersPerSecond = 0.0
            hasMotionEvidence = false
        }
    }

    public fun reset() {
        metersPerSecond = 0.0
        speedVariance = INITIAL_SPEED_VARIANCE
        accelerationBias = 0.0
        lastPredictNanos = 0L
        lastSpeedObservationNanos = 0L
        lastGnssNanos = Long.MIN_VALUE
        lastGnssSd = Double.POSITIVE_INFINITY
        lastGnssIsFused = false
        lastPositionNanos = Long.MIN_VALUE
        lastDecayNanos = 0L
        accelerationHistory.clear()
        lastDisplacementMeters = null
        previousGnssSpeed = 0.0
        pendingStartDelta = 0.0
        stepsAreBatched = false
        stepFreshnessSeconds = CADENCE_ACTIVE_SECONDS
        lastStepNanos = 0L
        cadenceStepsPerSecond = 0.0
        strideSamples = 0
        strideMeters = DEFAULT_STRIDE_METERS
        hasMotionEvidence = false
        smoothedAcceleration = 0.0
        accelerationOnsetNanos = 0L
        lastGnssObservedSpeed = 0.0
        quietSinceNanos = 0L
        stationaryLocked = false
        lockReleaseStreak = 0
        lastStillnessTraceNanos = 0L
        lastStillnessTraceReason = null
        pedestrianMotion.reset()
        lastInertialGaitNanos = 0L
        lastInertialCorrectionNanos = 0L
        pedestrianStopLocked = false
    }

    private fun learnStride(measured: Double) {
        if (cadenceStepsPerSecond < MIN_CADENCE_FOR_STRIDE) return
        if (measured <= STILL_SPEED_METERS_PER_SECOND) return
        val observedStride = measured / cadenceStepsPerSecond
        if (!observedStride.isFinite() || observedStride !in MIN_STRIDE_METERS..MAX_STRIDE_METERS) return
        strideSamples += 1
        val weight = if (strideSamples <= 5) 0.4 else 0.05
        strideMeters += weight * (observedStride - strideMeters)
    }

    private fun accelerationSince(time: Long): Double = accelerationHistory.sumOf {
        val start = maxOf(time, it.start)
        if (it.end > start) it.acceleration * ((it.end - start) / 1e9) else 0.0
    }

    private fun observeCadence(cadence: Double, time: Long) {
        if (cadence !in MIN_CADENCE_FOR_SPEED..MAX_CADENCE_STEPS_PER_SECOND) {
            traceCadence(time, cadence, "cadence_out_of_range")
            return
        }
        if (freshGnss(time) && lastGnssObservedSpeed > FAST_MOVING_GNSS_SPEED) {
            traceCadence(time, cadence, "vehicle_speed")
            return
        }
        cadenceStepsPerSecond = if (cadenceStepsPerSecond <= 0.0) cadence else
            cadenceStepsPerSecond + CADENCE_SMOOTHING * (cadence - cadenceStepsPerSecond)
        hasMotionEvidence = true
        if (stationaryLocked) releaseStationaryLock(time, "cadence")
        if (freshGnss(time) && lastGnssObservedSpeed > STILL_SPEED_METERS_PER_SECOND && lastGnssSd <= 0.7 &&
            !(lastGnssIsFused && lastGnssObservedSpeed < cadenceStepsPerSecond * strideMeters * 0.6)
        ) {
            traceCadence(time, cadence, "gnss_speed_preferred")
            return
        }
        updateSecondarySpeed(cadenceStepsPerSecond * strideMeters, STEP_SPEED_SD_METERS)
        lastSpeedObservationNanos = maxOf(lastSpeedObservationNanos, time)
        traceCadence(time, cadence, "speed_updated")
    }

    private fun traceStep(kind: String, time: Long, reason: String, count: Int = 1, start: Long? = null) {
        tracer.trace("STEP-FUSION") {
            "kind=$kind sampleNs=$time count=$count startNs=$start reason=$reason " +
                "previousStepNs=$lastStepNanos gnssNs=$lastGnssNanos gnss=$lastGnssObservedSpeed " +
                "gnssSd=$lastGnssSd locked=$stationaryLocked v=$metersPerSecond"
        }
    }

    private fun traceCadence(time: Long, observed: Double, reason: String) {
        tracer.trace("CADENCE") {
            "sampleNs=$time observed=$observed cadence=$cadenceStepsPerSecond stride=$strideMeters " +
                "freshnessSec=$stepFreshnessSeconds reason=$reason v=$metersPerSecond locked=$stationaryLocked"
        }
    }

    private fun inertialWalkingSpeed(time: Long): Double? = if (pedestrianMode &&
        lastGnssObservedSpeed <= FAST_MOVING_GNSS_SPEED
    ) pedestrianMotion.cadence(time)?.let { (it * strideMeters).coerceIn(0.4, 2.0) } else null

    private fun updatePedestrianMotion(time: Long, magnitude: Double?) {
        pedestrianMotion.add(time, magnitude)
        val estimate = inertialWalkingSpeed(time) ?: return
        lastInertialGaitNanos = time
        if (time - lastInertialCorrectionNanos < 200_000_000L || isCadenceActive(time)) return
        if (freshGnss(time) && lastGnssSd <= 0.7 &&
            (!lastGnssIsFused || lastGnssObservedSpeed >= estimate * 0.6)
        ) return
        lastInertialCorrectionNanos = time
        hasMotionEvidence = true
        if (stationaryLocked) releaseStationaryLock(time, "inertial_gait")
        updateSecondarySpeed(estimate, STEP_SPEED_SD_METERS)
        lastSpeedObservationNanos = maxOf(lastSpeedObservationNanos, time)
        tracer.trace("GAIT") {
            "sampleNs=$time source=imu method=${pedestrianMotion.evidence} " +
                "cadence=${pedestrianMotion.cadence(time)} estimate=$estimate fused=$metersPerSecond"
        }
    }

    private fun updateSecondarySpeed(measured: Double, sd: Double) {
        val variance = sd * sd
        val gain = speedVariance / (speedVariance + variance)
        metersPerSecond = (metersPerSecond + gain * (measured - metersPerSecond)).coerceIn(0.0, maxSpeedMetersPerSecond)
        speedVariance *= 1.0 - gain
    }

    private fun freshGnss(time: Long): Boolean =
        lastGnssNanos != Long.MIN_VALUE && time - lastGnssNanos in 0..2_000_000_000L

    private fun detectMotionOnset(elapsedRealtimeNanos: Long, acceleration: Double, dt: Double) {
        smoothedAcceleration += (1.0 - exp(-dt / 0.08)) * (acceleration - smoothedAcceleration)
        if (abs(smoothedAcceleration) < MOTION_ACCELERATION_THRESHOLD) {
            accelerationOnsetNanos = 0L
            return
        }
        val since = accelerationOnsetNanos
        if (since == 0L) {
            accelerationOnsetNanos = elapsedRealtimeNanos
        } else if (elapsedRealtimeNanos - since >= MOTION_CONFIRM_NANOS) {
            hasMotionEvidence = true
        }
    }

    private fun isCadenceActive(elapsedRealtimeNanos: Long): Boolean {
        if (lastStepNanos <= 0L) return false
        val sinceStepSeconds = (elapsedRealtimeNanos - lastStepNanos) / 1_000_000_000.0
        if (sinceStepSeconds < 0.0 || sinceStepSeconds > stepFreshnessSeconds) return false
        return cadenceStepsPerSecond >= MIN_CADENCE_FOR_SPEED
    }

    private fun updateStillness(
        elapsedRealtimeNanos: Long,
        magnitude: Double?,
        displacementMeters: Double?,
    ) {
        if (stationaryLocked) return
        val quietSince = pedestrianMotion.quietSinceNanos
        val recentWalking = (lastStepNanos > 0L && !stepsAreBatched &&
            elapsedRealtimeNanos - lastStepNanos in 1_000_000_000L..CADENCE_STOP_WINDOW_NANOS) ||
            (lastInertialGaitNanos > 0L && elapsedRealtimeNanos - lastInertialGaitNanos in 0L..CADENCE_STOP_WINDOW_NANOS)
        if (pedestrianMode && recentWalking && pedestrianMotion.hasRecentInput(elapsedRealtimeNanos) &&
            quietSince > 0L && elapsedRealtimeNanos - quietSince >= 400_000_000L &&
            (lastStepNanos == 0L || elapsedRealtimeNanos - lastStepNanos >= 1_000_000_000L) &&
            lastGnssObservedSpeed <= CADENCE_STOP_MAX_GNSS_SPEED && inertialWalkingSpeed(elapsedRealtimeNanos) == null
        ) {
            markStationary(elapsedRealtimeNanos, null, "pedestrian_stop")
            return
        }
        val cadenceActive = isCadenceActive(elapsedRealtimeNanos)
        if (cadenceActive || inertialWalkingSpeed(elapsedRealtimeNanos) != null) {
            traceStillness(elapsedRealtimeNanos, "active_cadence", magnitude, displacementMeters)
            quietSinceNanos = 0L
            return
        }
        if (magnitude == null || !magnitude.isFinite()) {
            traceStillness(elapsedRealtimeNanos, "magnitude_unavailable", magnitude, displacementMeters)
            quietSinceNanos = 0L
            return
        }
        if (magnitude > STILL_ACCELERATION_MAGNITUDE) {
            traceStillness(elapsedRealtimeNanos, "acceleration_above_threshold", magnitude, displacementMeters)
            quietSinceNanos = 0L
            return
        }
        if (lastGnssObservedSpeed > FAST_MOVING_GNSS_SPEED) {
            traceStillness(elapsedRealtimeNanos, "vehicle_speed", magnitude, displacementMeters)
            quietSinceNanos = 0L
            return
        }

        val sinceLastStep = if (lastStepNanos > 0L) elapsedRealtimeNanos - lastStepNanos else Long.MAX_VALUE
        val justStoppedWalking = !stepsAreBatched &&
            sinceLastStep in CADENCE_STOP_CONFIRM_NANOS..CADENCE_STOP_WINDOW_NANOS &&
            lastGnssObservedSpeed <= CADENCE_STOP_MAX_GNSS_SPEED

        val gnssStillMoving = freshGnss(elapsedRealtimeNanos) && lastGnssSd <= 1.0 &&
            (lastGnssObservedSpeed >= MOVING_GNSS_SPEED || lastGnssObservedSpeed - 2.0 * lastGnssSd >= 0.15)
        val positionAdvancing = (displacementMeters ?: 0.0) > SNAP_MIN_DISPLACEMENT_METERS
        val continueWalking = gnssStillMoving || positionAdvancing
        val stoppedByCadence = justStoppedWalking && !continueWalking
        val stoppedByGnss = freshGnss(elapsedRealtimeNanos) && lastGnssObservedSpeed <= STILL_SPEED_METERS_PER_SECOND
        val stoppedByPosition = freshGnss(elapsedRealtimeNanos) && displacementMeters != null &&
            displacementMeters <= STILL_DISPLACEMENT_METERS &&
            lastGnssObservedSpeed <= MOVING_GNSS_SPEED
        val confirmed = !gnssStillMoving && (
            stoppedByCadence || (stoppedByGnss && !positionAdvancing) || stoppedByPosition
            )
        if (!confirmed) {
            traceStillness(
                elapsedRealtimeNanos,
                when {
                    gnssStillMoving -> "gnss_moving"
                    positionAdvancing -> "position_advancing"
                    else -> "insufficient_stop_evidence"
                },
                magnitude,
                displacementMeters,
            )
            quietSinceNanos = 0L
            return
        }

        val since = quietSinceNanos
        if (since == 0L) {
            quietSinceNanos = elapsedRealtimeNanos
            traceStillness(elapsedRealtimeNanos, "quiet_started", magnitude, displacementMeters)
            return
        }
        if (elapsedRealtimeNanos - since < STILL_CONFIRM_NANOS) {
            traceStillness(elapsedRealtimeNanos, "quiet_pending", magnitude, displacementMeters)
            return
        }
        traceStillness(elapsedRealtimeNanos, "confirmed", magnitude, displacementMeters)
        metersPerSecond = 0.0
        speedVariance = STATIONARY_SPEED_VARIANCE
        hasMotionEvidence = false
        enterStationaryLock(elapsedRealtimeNanos, "imu_stillness")
    }

    private fun traceStillness(time: Long, reason: String, magnitude: Double?, displacement: Double?) {
        if (reason == lastStillnessTraceReason && time - lastStillnessTraceNanos < 1_000_000_000L) return
        lastStillnessTraceNanos = time
        lastStillnessTraceReason = reason
        tracer.trace("STILLNESS") {
            "sampleNs=$time reason=$reason quietSinceNs=$quietSinceNanos mag=$magnitude disp=$displacement " +
                "stepNs=$lastStepNanos batched=$stepsAreBatched gnssNs=$lastGnssNanos " +
                "gnss=$lastGnssObservedSpeed gnssSd=$lastGnssSd"
        }
    }

    private fun enterStationaryLock(time: Long, reason: String) {
        if (!stationaryLocked) traceLock(time, "enter", reason)
        stationaryLocked = true
        pedestrianStopLocked = pedestrianStopLocked || reason == "pedestrian_stop"
        lockReleaseStreak = 0
        quietSinceNanos = 0L
        previousGnssSpeed = 0.0
        pendingStartDelta = 0.0
        smoothedAcceleration = 0.0
        accelerationOnsetNanos = 0L
    }

    private fun releaseStationaryLock(time: Long, reason: String) {
        if (stationaryLocked) traceLock(time, "release", reason)
        stationaryLocked = false
        pedestrianStopLocked = false
        lockReleaseStreak = 0
        quietSinceNanos = 0L
        speedVariance = INITIAL_SPEED_VARIANCE
    }

    private fun traceLock(time: Long, event: String, reason: String) {
        tracer.trace("LOCK") {
            "sampleNs=$time event=$event reason=$reason v=$metersPerSecond " +
                "stepNs=$lastStepNanos cadence=$cadenceStepsPerSecond gnssNs=$lastGnssNanos " +
                "gnss=$lastGnssObservedSpeed gnssSd=$lastGnssSd disp=$lastDisplacementMeters"
        }
    }

    private companion object {
        const val ACCELERATION_NOISE = 0.35
        const val LOW_SPEED_NOISE_BOOST_BELOW = 2.5
        const val LOW_SPEED_NOISE_BOOST = 2.0
        const val INITIAL_SPEED_VARIANCE = 4.0
        const val STATIONARY_SPEED_VARIANCE = 0.01
        const val LOST_INTEGRATION_VARIANCE = 25.0
        const val DEFAULT_OBSERVATION_SD_METERS = 1.0
        const val MIN_OBSERVATION_SD_METERS = 0.15
        const val STEP_SPEED_SD_METERS = 0.6
        const val SNAP_INNOVATION_METERS_PER_SECOND = 1.0
        const val SNAP_MAX_OBSERVATION_VARIANCE = 1.0
        const val SNAP_MIN_SPEED_METERS_PER_SECOND = 2.0
        const val SNAP_MIN_DISPLACEMENT_METERS = 1.2
        const val SLOW_SNAP_MIN_SPEED = 0.55
        const val STILL_SPEED_METERS_PER_SECOND = 0.3
        const val MAX_PREDICT_GAP_SECONDS = 2.0
        const val MAX_STEP_GAP_SECONDS = 3.0
        const val MAX_CADENCE_STEPS_PER_SECOND = 4.0
        const val MIN_CADENCE_FOR_SPEED = 0.6
        const val MIN_CADENCE_FOR_STRIDE = 1.2
        const val CADENCE_SMOOTHING = 0.3
        const val DEFAULT_STRIDE_METERS = 0.72
        const val MIN_STRIDE_METERS = 0.35
        const val MAX_STRIDE_METERS = 2.5
        const val ZUPT_BIAS_GAIN = 0.08
        const val MOTION_ACCELERATION_THRESHOLD = 0.4
        const val MOTION_CONFIRM_NANOS = 200_000_000L
        const val STILL_ACCELERATION_MAGNITUDE = 0.35
        const val STILL_CONFIRM_NANOS = 600_000_000L
        const val CADENCE_STOP_CONFIRM_NANOS = 1_500_000_000L
        const val CADENCE_STOP_WINDOW_NANOS = 6_000_000_000L
        const val CADENCE_STOP_MAX_GNSS_SPEED = 2.0
        const val FAST_MOVING_GNSS_SPEED = 3.0
        const val MOVING_GNSS_SPEED = 0.6
        const val STILL_DISPLACEMENT_METERS = 0.4
        const val CADENCE_ACTIVE_SECONDS = 2.5
        const val GNSS_STALE_SECONDS = 8.0
        const val GNSS_DECAY_SECONDS = 6.0
    }
}
