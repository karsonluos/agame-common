package com.robining.games.trajectory.filter

import com.robining.games.trajectory.diagnostics.TrajectoryTracer
import com.robining.games.trajectory.model.MotionState
import com.robining.games.trajectory.model.ProcessedTrajectoryLocation
import com.robining.games.trajectory.model.TrajectorySample
import com.robining.games.trajectory.speed.SpeedObservation
import com.robining.games.trajectory.speed.SpeedObservationSource
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Shared online location pipeline for trajectory recording and display.
 *
 * Doppler speed and its uncertainty are preferred; multi-second displacement is the fallback.
 * State transitions require continuous evidence, suspicious jumps wait in a confirmation queue,
 * and confirmed fixes feed a 4-state CV-KF.
 */
public class TrajectoryProcessor(
    private val policy: TrajectoryPolicy = TrajectoryPolicy(),
    private val tracer: TrajectoryTracer = TrajectoryTracer.NONE,
) {
    private enum class Evidence { MOVING, STATIONARY, AMBIGUOUS }

    private data class Observation(val evidence: Evidence, val speedMetersPerSecond: Double?)

    private var motionState = MotionState.UNCERTAIN
    private var movingEvidenceSinceNanos: Long? = null
    private var stationaryEvidenceSinceNanos: Long? = null
    private var lastTimestampNanos: Long? = null
    private var lastPlausiblePosition: TrajectorySample? = null
    private var displayPosition: TrajectorySample? = null
    private var recordedPosition: TrajectorySample? = null
    private var stillAnchor: TrajectorySample? = null
    private var initialDisplayAnchor: TrajectorySample? = null
    private var initialDisplayStartedNanos: Long? = null
    private var initialDisplaySettled = false
    private val positionWindow = ArrayDeque<TrajectorySample>()
    private val trackFilter = TrajectoryKalmanFilter(policy)
    private var stationaryDopplerStreak = 0
    private val pendingPositions = ArrayDeque<TrajectorySample>()
    private var liveSpeedMetersPerSecond = 0.0
    private var liveEvidence = Evidence.AMBIGUOUS

    public val currentMotionState: MotionState
        @Synchronized get() = motionState

    @Synchronized
    public fun reset() {
        motionState = MotionState.UNCERTAIN
        movingEvidenceSinceNanos = null
        stationaryEvidenceSinceNanos = null
        lastTimestampNanos = null
        lastPlausiblePosition = null
        displayPosition = null
        recordedPosition = null
        stillAnchor = null
        initialDisplayAnchor = null
        initialDisplayStartedNanos = null
        initialDisplaySettled = false
        positionWindow.clear()
        stationaryDopplerStreak = 0
        pendingPositions.clear()
        liveSpeedMetersPerSecond = 0.0
        liveEvidence = Evidence.AMBIGUOUS
        trackFilter.reset()
    }

    /** Clears only the recording point baseline without resetting warm speed/filter state. */
    @Synchronized
    public fun resetRecordingBaseline() {
        recordedPosition = null
        pendingPositions.clear()
    }

    /** Seeds the committed recording anchor while keeping warm motion/filter state. */
    @Synchronized
    public fun seedRecordedPosition(sample: TrajectorySample) {
        recordedPosition = sample
        pendingPositions.clear()
        if (lastPlausiblePosition == null) {
            lastTimestampNanos = sample.elapsedRealtimeNanos
            lastPlausiblePosition = sample
            addPositionToWindow(sample)
        }
        if (!trackFilter.isInitialized) {
            trackFilter.feed(sample, stationary = false)
        }
    }

    /** Returns true when recent fixes are arriving at a consistent sparse interval (e.g. indoor Wi-Fi / low-power). */
    @Synchronized
    public fun isSparseSampling(): Boolean {
        if (sparseIntervalNanos() > 0L) return true
        val count = positionWindow.size
        if (count >= 2) {
            val prev = positionWindow.elementAt(count - 2)
            val latest = positionWindow.last()
            if (latest.elapsedRealtimeNanos - prev.elapsedRealtimeNanos > policy.reacquireAfterNanos) {
                return true
            }
        }
        return false
    }

    /** Returns the current gap limit (nanoseconds), dynamically adapting to consistent sparse sampling. */
    @Synchronized
    public fun currentConfirmedGapLimitNanos(): Long = confirmedGapLimitNanos()

    /**
     * Retroactively confirms a recent pending indoor sparse fix when the hardware pedometer finishes
     * its startup buffer and confirms walking, preventing a 15-20s lag before the first indoor line connects.
     * Stationary jitter never triggers this method.
     */
    @Synchronized
    public fun confirmPendingSparsePointIfWalking(nowNanos: Long): TrajectorySample? {
        val recorded = recordedPosition ?: return null
        val plausible = lastPlausiblePosition ?: return null
        if (plausible === recorded || pendingPositions.isNotEmpty()) return null
        val ageNanos = nowNanos - plausible.elapsedRealtimeNanos
        if (ageNanos < 0L || ageNanos > RETRO_SPARSE_MAX_AGE_NANOS) return null
        val dist = TrajectoryPolicy.distance(
            recorded.latitude, recorded.longitude,
            plausible.latitude, plausible.longitude,
        )
        if (!dist.isFinite() || dist < SPARSE_IMU_CONFIRM_STEP_METERS || dist > SPARSE_IMU_MAX_STEP_METERS) {
            return null
        }
        motionState = MotionState.MOVING
        stillAnchor = null
        movingEvidenceSinceNanos = null
        stationaryEvidenceSinceNanos = null
        recordedPosition = plausible
        return plausible
    }

    @Synchronized
    public fun add(
        sample: TrajectorySample,
        movementSpeedPriorMetersPerSecond: Double = DEFAULT_MOVEMENT_SPEED_PRIOR_METERS_PER_SECOND,
        independentlyMoving: Boolean = false,
    ): ProcessedTrajectoryLocation {
        if (lastTimestampNanos?.let { sample.elapsedRealtimeNanos <= it } == true) {
            return current(positionAccepted = false)
        }
        val cleanSample = validatedSpeedSample(sample)
        val result = addPosition(cleanSample, movementSpeedPriorMetersPerSecond, independentlyMoving)
        return if (result.positionAccepted) result else result.copy(
            speedObservation = gnssSpeedObservation(cleanSample),
        )
    }

    /**
     * Net displacement over exactly [seconds], interpolating the boundary between fixes.
     * Returns null when the window does not span [seconds] or the latest fix is stale.
     */
    @Synchronized
    public fun recentDisplacementMeters(seconds: Double = 1.8, nowNanos: Long? = null): Double? {
        if (!seconds.isFinite() || seconds <= 0.0) return null
        val latest = positionWindow.lastOrNull() ?: return null
        if (nowNanos != null && nowNanos - latest.elapsedRealtimeNanos !in 0..RECENT_FIX_MAX_AGE_NANOS) return null
        val cutoff = latest.elapsedRealtimeNanos - (seconds * 1e9).toLong()
        val before = positionWindow.lastOrNull { it.elapsedRealtimeNanos <= cutoff } ?: return null
        val after = positionWindow.firstOrNull { it.elapsedRealtimeNanos >= cutoff } ?: return null
        val gap = after.elapsedRealtimeNanos - before.elapsedRealtimeNanos
        if (gap > RECENT_INTERPOLATION_MAX_GAP_NANOS) return null
        val fraction = if (gap == 0L) 0.0 else (cutoff - before.elapsedRealtimeNanos).toDouble() / gap
        val latitude = before.latitude + (after.latitude - before.latitude) * fraction
        val longitudeDelta = (after.longitude - before.longitude + 540.0) % 360.0 - 180.0
        val longitude = (before.longitude + longitudeDelta * fraction + 540.0) % 360.0 - 180.0
        return TrajectoryPolicy.distance(latitude, longitude, latest.latitude, latest.longitude)
    }

    private fun gnssSpeedObservation(sample: TrajectorySample): SpeedObservation? {
        if (!sample.isPreciseSource || !sample.latitude.isFinite() || !sample.longitude.isFinite() ||
            sample.latitude !in -90.0..90.0 || sample.longitude !in -180.0..180.0
        ) return null
        val speed = policy.validSpeed(sample)?.toDouble() ?: return null
        return SpeedObservation(
            metersPerSecond = speed,
            standardDeviation = sample.speedAccuracyMetersPerSecond?.toDouble() ?: 1.0,
            elapsedRealtimeNanos = sample.elapsedRealtimeNanos,
            source = if (sample.isFusedSource) SpeedObservationSource.FUSED else SpeedObservationSource.GNSS,
        )
    }

    private fun addPosition(
        sample: TrajectorySample,
        movementSpeedPriorMetersPerSecond: Double,
        independentlyMoving: Boolean,
    ): ProcessedTrajectoryLocation {
        val now = sample.elapsedRealtimeNanos
        val lastTimestamp = lastTimestampNanos
        if (lastTimestamp != null && now <= lastTimestamp) {
            return current(positionAccepted = false)
        }
        lastTimestampNanos = now
        if (!policy.validPosition(sample.latitude, sample.longitude, sample.accuracyMeters)) {
            pendingPositions.clear()
            return current(positionAccepted = false)
        }

        val previous = lastPlausiblePosition
        val gapLimit = confirmedGapLimitNanos()
        val dtPrevNanos = previous?.let { now - it.elapsedRealtimeNanos } ?: -1L
        val rawStale = previous != null && dtPrevNanos > gapLimit
        var stale = rawStale
        val walkingSpeedOrNoDoppler = sample.speedMetersPerSecond == null || sample.speedMetersPerSecond <= 3.5f
        if (rawStale && dtPrevNanos > 0L) {
            val dtSec = dtPrevNanos / 1_000_000_000.0
            val prevAcc = previous.accuracyMeters?.toDouble()?.takeIf { it > 0.0 }
                ?: TrajectoryPolicy.UNKNOWN_ACCURACY_METERS
            val currAcc = sample.accuracyMeters?.toDouble()?.takeIf { it > 0.0 }
                ?: TrajectoryPolicy.UNKNOWN_ACCURACY_METERS
            val stepUncertainty = sqrt(square(prevAcc) + square(currAcc))
            val distPrev = TrajectoryPolicy.distance(
                previous.latitude, previous.longitude, sample.latitude, sample.longitude,
            )
            val stationaryIndoorSparse = sample.speedMetersPerSecond == null &&
                dtPrevNanos <= MAX_SPARSE_GAP_NANOS && distPrev <= stepUncertainty
            val walkingIndoorSparse = independentlyMoving && walkingSpeedOrNoDoppler &&
                dtPrevNanos <= MAX_SPARSE_GAP_NANOS &&
                distPrev <= min(SPARSE_IMU_MAX_STEP_METERS, 4.0 * dtSec + stepUncertainty)
            val deadZoneRoomReentry = independentlyMoving && walkingSpeedOrNoDoppler &&
                dtPrevNanos <= DEAD_ZONE_REENTRY_MAX_NANOS &&
                distPrev <= max(DEAD_ZONE_REENTRY_MAX_METERS, stepUncertainty * 1.2)
            if (stationaryIndoorSparse || walkingIndoorSparse || deadZoneRoomReentry) {
                stale = false
            }
        }
        val speedPrior = movementSpeedPriorMetersPerSecond
            .takeIf { it.isFinite() && it > 0.0 }
            ?.coerceAtMost(policy.maxSpeedMetersPerSecond)
            ?: DEFAULT_MOVEMENT_SPEED_PRIOR_METERS_PER_SECOND
        val suspicious = previous != null && (
            stale ||
                !positionIsPlausible(previous, sample, speedPrior) ||
                !trackFilter.positionIsConsistent(sample)
            )
        if (!suspicious) {
            pendingPositions.clear()
            return accept(sample, independentlyMoving)
        }

        val pending = pendingPositions.lastOrNull()
        val pendingLimit = if (stale) {
            maxOf(MAX_SPARSE_GAP_NANOS, policy.reacquireAfterNanos)
        } else {
            maxOf(MAX_PENDING_GAP_NANOS, policy.reacquireAfterNanos)
        }
        if (pending != null && (
                now - pending.elapsedRealtimeNanos > pendingLimit ||
                    !pendingStepIsPlausible(pending, sample, speedPrior)
                )
        ) {
            pendingPositions.clear()
        }
        pendingPositions.addLast(sample)
        while (pendingPositions.size > MAX_PENDING_POINTS) pendingPositions.removeFirst()
        if (stale && pendingPositions.size == CONFIRM_POSITION_COUNT) {
            val firstGap = pendingPositions.elementAt(1).elapsedRealtimeNanos - pendingPositions.first().elapsedRealtimeNanos
            val lastGap = now - pendingPositions.elementAt(1).elapsedRealtimeNanos
            if (maxOf(firstGap, lastGap) > policy.reacquireAfterNanos && sparseIntervalNanos(pendingPositions) == 0L) {
                val dropCount = if (lastGap > policy.reacquireAfterNanos) 2 else 1
                repeat(dropCount) { if (pendingPositions.isNotEmpty()) pendingPositions.removeFirst() }
            }
        }
        val first = pendingPositions.first()
        if (pendingPositions.size < CONFIRM_POSITION_COUNT ||
            now - first.elapsedRealtimeNanos < CONFIRM_POSITION_NANOS ||
            (!stale && !positionIsPlausible(previous, first, policy.maxSpeedMetersPerSecond))
        ) {
            return current(positionAccepted = false)
        }

        val confirmed = pendingPositions.toList()
        pendingPositions.clear()
        if (stale) resetTransientMotion() else trackFilter.reset()
        val points = mutableListOf<TrajectorySample>()
        var result = current(positionAccepted = false)
        confirmed.forEach {
            result = accept(it, independentlyMoving)
            points += result.trackPoints
        }
        return result.copy(
            shouldRecordTrackPoint = points.isNotEmpty(),
            startsNewSegment = points.isNotEmpty(),
            trackPoints = points,
        )
    }

    private fun accept(sample: TrajectorySample, independentlyMoving: Boolean): ProcessedTrajectoryLocation {
        val now = sample.elapsedRealtimeNanos
        lastPlausiblePosition = sample
        addPositionToWindow(sample)
        val doppler = dopplerObservation(sample)
        val fallback = displacementObservation(sample)
        val coherentDisplacement = displacementIsCoherent()
        val displacementSaysMoving = fallback?.evidence == Evidence.MOVING && coherentDisplacement
        val coherentDisplacementOverridesStationary = doppler?.evidence == Evidence.STATIONARY &&
            displacementSaysMoving
        val useFallback = doppler == null || doppler.evidence == Evidence.AMBIGUOUS ||
            coherentDisplacementOverridesStationary
        val observation = when {
            useFallback && fallback != null -> fallback
            else -> doppler
        } ?: Observation(Evidence.AMBIGUOUS, null)

        val previousState = motionState
        val sparse = sparseIntervalNanos() > 0L
        if (sparse && displacementSaysMoving && positionWindow.size >= 2) {
            movingEvidenceSinceNanos = positionWindow.elementAt(positionWindow.size - 2).elapsedRealtimeNanos
        }
        if (sparse && motionState == MotionState.MOVING && observation.evidence != Evidence.MOVING &&
            !(independentlyMoving && observation.evidence != Evidence.STATIONARY)
        ) {
            motionState = MotionState.UNCERTAIN
        }
        updateMotionState(observation.evidence, now, independentlyMoving)
        val dopplerIsStationary = doppler != null && doppler.evidence == Evidence.STATIONARY
        if (useFallback || !dopplerIsStationary) {
            stationaryDopplerStreak = 0
        } else {
            stationaryDopplerStreak += 1
        }

        val dopplerSpeedMetersPerSecond = doppler?.speedMetersPerSecond?.takeIf { speed ->
            !(displacementSaysMoving && speed < MIN_TRUSTED_DOPPLER_SPEED_METERS)
        }
        val filterSample = if (dopplerSpeedMetersPerSecond != null) {
            sample
        } else {
            sample.copy(speedMetersPerSecond = null, speedAccuracyMetersPerSecond = null)
        }
        trackFilter.feed(
            filterSample,
            stationary = motionState == MotionState.STATIONARY && observation.evidence != Evidence.MOVING,
        )
        if (stationaryDopplerStreak >= STATIONARY_DISPLAY_STREAK) {
            trackFilter.forceStationary()
        }
        val smoothed = if (trackFilter.isInitialized) trackFilter.smoothed(sample) else sample

        liveEvidence = observation.evidence
        liveSpeedMetersPerSecond = when {
            observation.evidence == Evidence.MOVING ->
                dopplerSpeedMetersPerSecond ?: trackFilter.speedMetersPerSecond
            observation.evidence == Evidence.STATIONARY -> 0.0
            motionState == MotionState.MOVING -> trackFilter.speedMetersPerSecond
            else -> 0.0
        }.coerceIn(0.0, policy.maxSpeedMetersPerSecond)

        displayPosition = updateStillAnchor(updateInitialDisplay(sample, smoothed, independentlyMoving))

        val shouldRecord = shouldRecord(smoothed, previousState, independentlyMoving)
        if (shouldRecord) recordedPosition = smoothed
        return current(positionAccepted = true, shouldRecord = shouldRecord).copy(
            trackPoints = if (shouldRecord) listOf(smoothed) else emptyList(),
            speedObservation = when {
                dopplerSpeedMetersPerSecond != null -> gnssSpeedObservation(sample)
                observation.evidence == Evidence.MOVING && trackFilter.isInitialized -> SpeedObservation(
                    metersPerSecond = trackFilter.speedMetersPerSecond,
                    standardDeviation = positionSpeedStandardDeviation(),
                    elapsedRealtimeNanos = sample.elapsedRealtimeNanos,
                    source = SpeedObservationSource.POSITION,
                )
                else -> null
            },
        )
    }

    private fun updateInitialDisplay(
        sample: TrajectorySample,
        smoothed: TrajectorySample,
        independentlyMoving: Boolean,
    ): TrajectorySample {
        if (initialDisplaySettled) return smoothed
        val start = initialDisplayStartedNanos ?: sample.elapsedRealtimeNanos.also {
            initialDisplayStartedNanos = it
        }
        if (motionState != MotionState.UNCERTAIN || liveEvidence == Evidence.MOVING ||
            independentlyMoving || sample.elapsedRealtimeNanos - start >= INITIAL_DISPLAY_WINDOW_NANOS
        ) {
            initialDisplaySettled = true
            initialDisplayAnchor = null
            return smoothed
        }
        val anchor = initialDisplayAnchor ?: sample.also { initialDisplayAnchor = it }
        fun accuracy(fix: TrajectorySample): Double =
            fix.accuracyMeters?.toDouble()?.takeIf { it > 0 } ?: TrajectoryPolicy.UNKNOWN_ACCURACY_METERS
        val anchorAccuracy = accuracy(anchor)
        val newAccuracy = accuracy(sample)
        if (sample.accuracyMeters != null && sample.accuracyMeters > 0 && newAccuracy <= anchorAccuracy * 0.65) {
            initialDisplayAnchor = sample
            return smoothed.copy(latitude = sample.latitude, longitude = sample.longitude)
        }
        val displacement = TrajectoryPolicy.distance(
            anchor.latitude, anchor.longitude, smoothed.latitude, smoothed.longitude,
        )
        if (displacement > sqrt(square(anchorAccuracy) + square(newAccuracy))) {
            initialDisplaySettled = true
            initialDisplayAnchor = null
            return smoothed
        }
        return smoothed.copy(
            latitude = anchor.latitude,
            longitude = anchor.longitude,
            accuracyMeters = maxOf(anchorAccuracy, newAccuracy).toFloat(),
        )
    }

    private fun updateStillAnchor(smoothed: TrajectorySample): TrajectorySample {
        if (motionState != MotionState.STATIONARY || liveEvidence == Evidence.MOVING) {
            stillAnchor = null
            return smoothed
        }
        val anchor = stillAnchor ?: run {
            val centroid = weightedCentroid() ?: smoothed
            stillAnchor = centroid
            centroid
        }
        val drift = TrajectoryPolicy.distance(
            anchor.latitude, anchor.longitude, smoothed.latitude, smoothed.longitude,
        )
        if (drift > ANCHOR_RELEASE_METERS) {
            stillAnchor = null
            return smoothed
        }
        return smoothed.copy(latitude = anchor.latitude, longitude = anchor.longitude)
    }

    private fun positionSpeedStandardDeviation(): Double {
        val first = positionWindow.firstOrNull() ?: return 3.0
        val last = positionWindow.lastOrNull() ?: return 3.0
        val dt = (last.elapsedRealtimeNanos - first.elapsedRealtimeNanos) / 1e9
        if (dt <= 0.0) return 3.0
        return (
            sqrt(
                square(policy.positionStdMeters(first.accuracyMeters)) +
                    square(policy.positionStdMeters(last.accuracyMeters)),
            ) / dt
            ).coerceIn(0.8, 3.0)
    }

    private fun weightedCentroid(): TrajectorySample? {
        if (positionWindow.isEmpty()) return null
        val refLon = positionWindow.last().longitude
        var latitudeSum = 0.0
        var longitudeDeltaSum = 0.0
        var weightSum = 0.0
        var latest: TrajectorySample? = null
        val cutoff = positionWindow.last().elapsedRealtimeNanos - STOP_CONFIRM_NANOS
        for (sample in positionWindow) {
            if (sample.elapsedRealtimeNanos < cutoff) continue
            val sigma = policy.positionStdMeters(sample.accuracyMeters)
            val weight = 1.0 / (sigma * sigma)
            val deltaLon = ((sample.longitude - refLon + 540.0) % 360.0) - 180.0
            latitudeSum += sample.latitude * weight
            longitudeDeltaSum += deltaLon * weight
            weightSum += weight
            latest = sample
        }
        if (weightSum <= 0.0) return null
        val reference = latest ?: return null
        val avgLon = ((refLon + longitudeDeltaSum / weightSum + 540.0) % 360.0) - 180.0
        return reference.copy(
            latitude = (latitudeSum / weightSum).coerceIn(-90.0, 90.0),
            longitude = avgLon,
        )
    }

    private fun dopplerObservation(sample: TrajectorySample): Observation? {
        val speed = policy.validSpeed(sample)?.toDouble() ?: return null
        val accuracy = sample.speedAccuracyMetersPerSecond?.toDouble()
        if (accuracy != null && accuracy.isFinite() && accuracy >= 0.0 && accuracy <= policy.maxSpeedAccuracyMetersPerSecond) {
            val lowerBound = (speed - CONFIDENCE_MULTIPLIER * accuracy).coerceAtLeast(0.0)
            val upperBound = speed + CONFIDENCE_MULTIPLIER * accuracy
            val evidence = when {
                lowerBound >= MOVING_CONFIDENCE_SPEED -> Evidence.MOVING
                upperBound <= STATIONARY_CONFIDENCE_SPEED -> Evidence.STATIONARY
                else -> Evidence.AMBIGUOUS
            }
            return Observation(evidence, speed)
        }
        val evidence = when {
            speed >= SPEED_WITHOUT_ACCURACY_MOVING -> Evidence.MOVING
            speed <= SPEED_WITHOUT_ACCURACY_STATIONARY -> Evidence.STATIONARY
            else -> Evidence.AMBIGUOUS
        }
        return Observation(evidence, speed)
    }

    private fun displacementIsCoherent(): Boolean {
        if (positionWindow.size < 3) return false
        val sparse = sparseIntervalNanos() > 0L
        if (!sparse && (recentDisplacementMeters(seconds = 3.0) ?: return false) < 1.0) return false
        val latest = positionWindow.last()
        val previousFix = positionWindow.elementAt(positionWindow.size - 2)
        val minStep = maxOf(0.25, 0.2 * (latest.elapsedRealtimeNanos - previousFix.elapsedRealtimeNanos) / 1e9)
        if (TrajectoryPolicy.distance(
                previousFix.latitude, previousFix.longitude,
                latest.latitude, latest.longitude,
            ) < minStep
        ) return false
        var pathMeters = 0.0
        var previous = positionWindow.first()
        for (index in 1 until positionWindow.size) {
            val current = positionWindow.elementAt(index)
            val step = TrajectoryPolicy.distance(
                previous.latitude, previous.longitude,
                current.latitude, current.longitude,
            )
            if (sparse && step < minStep) return false
            pathMeters += step
            previous = current
        }
        if (pathMeters <= 0.0) return false
        val netMeters = TrajectoryPolicy.distance(
            positionWindow.first().latitude, positionWindow.first().longitude,
            positionWindow.last().latitude, positionWindow.last().longitude,
        )
        return netMeters / pathMeters >= 0.60
    }

    private fun displacementObservation(sample: TrajectorySample): Observation? {
        val first = positionWindow.firstOrNull() ?: return null
        val elapsedSeconds = (sample.elapsedRealtimeNanos - first.elapsedRealtimeNanos) / 1_000_000_000.0
        if (elapsedSeconds < POSITION_WINDOW_MIN_SECONDS) return null
        val distance = TrajectoryPolicy.distance(
            first.latitude, first.longitude, sample.latitude, sample.longitude,
        )
        val combinedUncertainty = sqrt(
            square(first.accuracyMeters?.toDouble() ?: TrajectoryPolicy.UNKNOWN_ACCURACY_METERS) +
                square(sample.accuracyMeters?.toDouble() ?: TrajectoryPolicy.UNKNOWN_ACCURACY_METERS),
        )
        var speed = (distance - combinedUncertainty).coerceAtLeast(0.0) / elapsedSeconds
        val coherent = displacementIsCoherent()
        val sparseCoherentMoving = sparseIntervalNanos() > 0L && coherent &&
            distance >= max(SPARSE_COHERENT_MIN_DIST_METERS, combinedUncertainty) &&
            (distance / elapsedSeconds) >= SPARSE_COHERENT_MIN_SPEED_MPS
        val evidence = when {
            recentPositionsAreStable(sample) -> Evidence.STATIONARY
            (speed >= FALLBACK_MOVING_SPEED && coherent) || sparseCoherentMoving -> {
                if (sparseCoherentMoving && speed < FALLBACK_MOVING_SPEED) {
                    speed = distance / elapsedSeconds
                }
                Evidence.MOVING
            }
            else -> Evidence.AMBIGUOUS
        }
        return Observation(evidence, speed)
    }

    private fun recentPositionsAreStable(latest: TrajectorySample): Boolean {
        val cutoff = latest.elapsedRealtimeNanos - STOP_CONFIRM_NANOS
        val recent = positionWindow.filter { it.elapsedRealtimeNanos >= cutoff }
        if (recent.size < 3 || latest.elapsedRealtimeNanos - recent.first().elapsedRealtimeNanos < STOP_CONFIRM_NANOS) {
            return false
        }
        return recent.all {
            (it.accuracyMeters ?: Float.MAX_VALUE) <= 20f &&
                TrajectoryPolicy.distance(it.latitude, it.longitude, latest.latitude, latest.longitude) <= 1.0
        }
    }

    private fun updateMotionState(evidence: Evidence, now: Long, independentlyMoving: Boolean) {
        val startConfirmNanos = if (independentlyMoving) IMU_START_CONFIRM_NANOS else START_CONFIRM_NANOS
        when (motionState) {
            MotionState.UNCERTAIN -> when (evidence) {
                Evidence.MOVING -> {
                    stationaryEvidenceSinceNanos = null
                    val since = movingEvidenceSinceNanos
                    if (since == null) {
                        movingEvidenceSinceNanos = now
                    } else if (now - since >= startConfirmNanos) {
                        motionState = MotionState.MOVING
                        movingEvidenceSinceNanos = null
                    }
                }
                Evidence.AMBIGUOUS -> {
                    stationaryEvidenceSinceNanos = null
                    if (!independentlyMoving) {
                        movingEvidenceSinceNanos = null
                    } else if (hasSparseImuMotionStep()) {
                        motionState = MotionState.MOVING
                        movingEvidenceSinceNanos = null
                    } else {
                        val since = movingEvidenceSinceNanos
                        if (since == null) {
                            movingEvidenceSinceNanos = now
                        } else if (now - since >= startConfirmNanos && hasRecentMotionStep()) {
                            motionState = MotionState.MOVING
                            movingEvidenceSinceNanos = null
                        }
                    }
                }
                Evidence.STATIONARY -> {
                    movingEvidenceSinceNanos = null
                    val since = stationaryEvidenceSinceNanos
                    if (since == null) {
                        stationaryEvidenceSinceNanos = now
                    } else if (now - since >= STOP_CONFIRM_NANOS) {
                        motionState = MotionState.STATIONARY
                        stationaryEvidenceSinceNanos = null
                    }
                }
            }
            MotionState.STATIONARY -> when (evidence) {
                Evidence.MOVING -> {
                    stationaryEvidenceSinceNanos = null
                    val since = movingEvidenceSinceNanos
                    if (since == null) {
                        movingEvidenceSinceNanos = now
                    } else if (now - since >= startConfirmNanos) {
                        motionState = MotionState.MOVING
                        movingEvidenceSinceNanos = null
                    }
                }
                Evidence.AMBIGUOUS -> if (independentlyMoving) {
                    if (hasSparseImuMotionStep()) {
                        motionState = MotionState.MOVING
                        movingEvidenceSinceNanos = null
                    } else {
                        val since = movingEvidenceSinceNanos
                        if (since == null) {
                            movingEvidenceSinceNanos = now
                        } else if (now - since >= startConfirmNanos && hasRecentMotionStep()) {
                            motionState = MotionState.MOVING
                            movingEvidenceSinceNanos = null
                        }
                    }
                } else {
                    movingEvidenceSinceNanos = null
                }
                Evidence.STATIONARY -> movingEvidenceSinceNanos = null
            }
            MotionState.MOVING -> when (evidence) {
                Evidence.STATIONARY -> {
                    movingEvidenceSinceNanos = null
                    val since = stationaryEvidenceSinceNanos
                    if (since == null) {
                        stationaryEvidenceSinceNanos = now
                    } else if (now - since >= STOP_CONFIRM_NANOS) {
                        motionState = MotionState.STATIONARY
                        stationaryEvidenceSinceNanos = null
                    }
                }
                Evidence.MOVING, Evidence.AMBIGUOUS -> stationaryEvidenceSinceNanos = null
            }
        }
    }

    private fun hasRecentMotionStep(): Boolean {
        if (positionWindow.size < 2) return false
        val latest = positionWindow.last()
        val prev = positionWindow.elementAt(positionWindow.size - 2)
        return TrajectoryPolicy.distance(
            prev.latitude, prev.longitude, latest.latitude, latest.longitude,
        ) >= TENTATIVE_MIN_STEP_METERS
    }

    private fun hasSparseImuMotionStep(): Boolean {
        if (positionWindow.size < 2) return false
        val latest = positionWindow.last()
        val prev = positionWindow.elementAt(positionWindow.size - 2)
        val dtNanos = latest.elapsedRealtimeNanos - prev.elapsedRealtimeNanos
        if (dtNanos <= policy.reacquireAfterNanos || dtNanos > DEAD_ZONE_REENTRY_MAX_NANOS) return false
        val distPrev = TrajectoryPolicy.distance(
            prev.latitude, prev.longitude, latest.latitude, latest.longitude,
        )
        val distRecorded = recordedPosition?.let {
            TrajectoryPolicy.distance(it.latitude, it.longitude, latest.latitude, latest.longitude)
        } ?: 0.0
        return max(distPrev, distRecorded) >= SPARSE_IMU_CONFIRM_STEP_METERS
    }

    private fun sparseIntervalNanos(samples: ArrayDeque<TrajectorySample> = positionWindow): Long {
        val n = samples.size
        if (n < 3) return 0L
        val a = samples.elementAt(n - 2).elapsedRealtimeNanos - samples.elementAt(n - 3).elapsedRealtimeNanos
        val b = samples.elementAt(n - 1).elapsedRealtimeNanos - samples.elementAt(n - 2).elapsedRealtimeNanos
        val minGap = min(a, b)
        val maxGap = max(a, b)
        if (minGap <= policy.reacquireAfterNanos || maxGap > MAX_SPARSE_GAP_NANOS || maxGap > minGap * 1.8) {
            return 0L
        }
        return maxGap
    }

    private fun confirmedGapLimitNanos(): Long =
        maxOf(policy.reacquireAfterNanos, minOf(MAX_SPARSE_GAP_NANOS, (sparseIntervalNanos() * 1.25).toLong()))

    private fun addPositionToWindow(sample: TrajectorySample) {
        positionWindow.addLast(sample)
        val minCount = if (sparseIntervalNanos() > 0L) 3 else 2
        while (
            positionWindow.size > minCount &&
            sample.elapsedRealtimeNanos - positionWindow.first().elapsedRealtimeNanos > POSITION_WINDOW_MAX_NANOS
        ) {
            positionWindow.removeFirst()
        }
    }

    private fun pendingStepIsPlausible(
        previous: TrajectorySample,
        current: TrajectorySample,
        speedPrior: Double,
    ): Boolean {
        val dtSec = (current.elapsedRealtimeNanos - previous.elapsedRealtimeNanos) / 1_000_000_000.0
        if (!dtSec.isFinite() || dtSec <= 0.0) return false
        val a = previous.accuracyMeters?.toDouble()?.takeIf { it > 0.0 } ?: TrajectoryPolicy.UNKNOWN_ACCURACY_METERS
        val b = current.accuracyMeters?.toDouble()?.takeIf { it > 0.0 } ?: TrajectoryPolicy.UNKNOWN_ACCURACY_METERS
        val pairSigma = sqrt(square(a) + square(b))
        val dist = TrajectoryPolicy.distance(
            previous.latitude, previous.longitude, current.latitude, current.longitude,
        )
        val prevHasDoppler = previous.speedMetersPerSecond != null
        val currHasDoppler = current.speedMetersPerSecond != null
        // Never glue an indoor network/Wi-Fi fix (no Doppler) to an outdoor cold-start GNSS teleport.
        if (!prevHasDoppler && currHasDoppler && dist > max(40.0, 1.25 * pairSigma)) {
            return false
        }
        if (prevHasDoppler && currHasDoppler) {
            val hasSAcc = previous.speedAccuracyMetersPerSecond != null || current.speedAccuracyMetersPerSecond != null
            if (hasSAcc) {
                val dopplerUpper = max(
                    3.5,
                    max(pendingUpperSpeed(previous), pendingUpperSpeed(current)),
                ).coerceIn(0.0, policy.maxSpeedMetersPerSecond)
                val tightMargin = min(12.0, 0.6 * pairSigma)
                return dist <= dopplerUpper * dtSec + tightMargin
            }
            return positionIsPlausible(previous, current, speedPrior)
        }
        val speedBound = if (currHasDoppler) speedPrior else policy.maxSpeedMetersPerSecond
        return positionIsPlausible(previous, current, speedBound)
    }

    private fun pendingUpperSpeed(point: TrajectorySample): Double {
        val accuracy = point.speedAccuracyMetersPerSecond?.toDouble() ?: return 0.0
        val speed = policy.validSpeed(point)?.toDouble() ?: return 0.0
        val cappedSAcc = min(1.5, accuracy)
        return speed + 1.5 * cappedSAcc + 1.5
    }

    private fun positionIsPlausible(
        previous: TrajectorySample,
        sample: TrajectorySample,
        maximumMetersPerSecond: Double,
    ): Boolean {
        val elapsedSeconds = (sample.elapsedRealtimeNanos - previous.elapsedRealtimeNanos) / 1_000_000_000.0
        if (elapsedSeconds <= 0.0) return false
        fun reliableUpperSpeed(point: TrajectorySample): Double {
            val accuracy = point.speedAccuracyMetersPerSecond ?: return 0.0
            val speed = policy.validSpeed(point) ?: return 0.0
            return speed + 3.0 * accuracy + 2.0
        }
        val speedEnvelope = max(
            maximumMetersPerSecond,
            max(reliableUpperSpeed(previous), reliableUpperSpeed(sample)),
        ).coerceIn(0.0, policy.maxSpeedMetersPerSecond)
        val uncertaintyMargin = policy.uncertainty(previous.accuracyMeters, sample.accuracyMeters)
        return TrajectoryPolicy.distance(
            previous.latitude, previous.longitude, sample.latitude, sample.longitude,
        ) <= speedEnvelope * elapsedSeconds + uncertaintyMargin
    }

    private fun validatedSpeedSample(sample: TrajectorySample): TrajectorySample {
        var speed = policy.validSpeed(sample)
        val previous = lastPlausiblePosition
        if (speed != null && previous != null) {
            val dt = (sample.elapsedRealtimeNanos - previous.elapsedRealtimeNanos) / 1_000_000_000.0
            if (dt > 0.0 && dt <= policy.reacquireAfterNanos / 1_000_000_000.0 &&
                speed * dt > TrajectoryPolicy.distance(
                    previous.latitude, previous.longitude, sample.latitude, sample.longitude,
                ) + policy.uncertainty(previous.accuracyMeters, sample.accuracyMeters) + 4.0 * dt * dt
            ) {
                speed = null
            }
        }
        return sample.copy(
            speedMetersPerSecond = speed,
            speedAccuracyMetersPerSecond = sample.speedAccuracyMetersPerSecond.takeIf { speed != null },
        )
    }

    private fun shouldRecord(
        sample: TrajectorySample,
        previousState: MotionState,
        independentlyMoving: Boolean,
    ): Boolean {
        val previous = recordedPosition ?: return true
        val distance = TrajectoryPolicy.distance(
            previous.latitude, previous.longitude, sample.latitude, sample.longitude,
        )
        val accuracyThreshold = max(
            policy.minTrackPointDistanceMeters,
            min(
                min(
                    previous.accuracyMeters?.toDouble() ?: policy.minTrackPointDistanceMeters,
                    sample.accuracyMeters?.toDouble() ?: policy.minTrackPointDistanceMeters,
                ),
                policy.maxAdaptiveTrackDistanceMeters,
            ),
        )
        val count = positionWindow.size
        if (count >= 2 && motionState != MotionState.MOVING &&
            positionWindow.last().elapsedRealtimeNanos - positionWindow.elementAt(count - 2).elapsedRealtimeNanos >
            policy.reacquireAfterNanos
        ) {
            return false
        }
        if (distance >= maxOf(accuracyThreshold, MOTION_STATE_OVERRIDE_METERS)) return true
        if (motionState != MotionState.MOVING && previousState != MotionState.MOVING) {
            return false
        }
        val effectiveThreshold = if (independentlyMoving && motionState == MotionState.MOVING) {
            min(accuracyThreshold, SPARSE_IMU_CONFIRM_STEP_METERS)
        } else {
            accuracyThreshold
        }
        return distance >= effectiveThreshold
    }

    private fun current(
        positionAccepted: Boolean,
        shouldRecord: Boolean = false,
    ): ProcessedTrajectoryLocation {
        val position = displayPosition ?: lastPlausiblePosition
        val stale = lastPlausiblePosition?.let {
            (lastTimestampNanos ?: it.elapsedRealtimeNanos) - it.elapsedRealtimeNanos > policy.reacquireAfterNanos
        } ?: true
        val speed = when {
            stale || !trackFilter.isInitialized -> 0.0
            stationaryDopplerStreak >= STATIONARY_DISPLAY_STREAK -> 0.0
            motionState == MotionState.MOVING -> trackFilter.speedMetersPerSecond
            liveEvidence == Evidence.MOVING -> liveSpeedMetersPerSecond
            else -> 0.0
        }
        tracer.trace("PROC") {
            "accepted=$positionAccepted shouldRecord=$shouldRecord state=$motionState " +
                "liveEvidence=$liveEvidence liveSpeed=$liveSpeedMetersPerSecond " +
                "filterSpeed=${trackFilter.speedMetersPerSecond} filterInit=${trackFilter.isInitialized} " +
                "stale=$stale win=${positionWindow.size} pend=${pendingPositions.size} " +
                "anchor=${stillAnchor != null} stationaryStreak=$stationaryDopplerStreak"
        }
        return ProcessedTrajectoryLocation(
            latitude = position?.latitude ?: 0.0,
            longitude = position?.longitude ?: 0.0,
            displaySpeedMetersPerSecond = speed,
            motionState = motionState,
            positionAvailable = position != null,
            positionAccepted = positionAccepted,
            shouldRecordTrackPoint = shouldRecord,
            displayAccuracyMeters = position?.accuracyMeters,
        )
    }

    private fun resetTransientMotion() {
        motionState = MotionState.UNCERTAIN
        stillAnchor = null
        movingEvidenceSinceNanos = null
        stationaryEvidenceSinceNanos = null
        positionWindow.clear()
        stationaryDopplerStreak = 0
        liveSpeedMetersPerSecond = 0.0
        liveEvidence = Evidence.AMBIGUOUS
        trackFilter.reset()
    }

    private fun square(value: Double): Double = value * value

    private companion object {
        const val CONFIDENCE_MULTIPLIER = 2.0
        const val INITIAL_DISPLAY_WINDOW_NANOS = 5_000_000_000L
        const val MOVING_CONFIDENCE_SPEED = 0.30
        const val STATIONARY_CONFIDENCE_SPEED = 0.55
        const val SPEED_WITHOUT_ACCURACY_MOVING = 0.80
        const val SPEED_WITHOUT_ACCURACY_STATIONARY = 0.25
        const val FALLBACK_MOVING_SPEED = 0.35
        const val MIN_TRUSTED_DOPPLER_SPEED_METERS = 0.30
        const val POSITION_WINDOW_MIN_SECONDS = 4.0
        const val POSITION_WINDOW_MAX_SECONDS = 20.0
        const val RECENT_FIX_MAX_AGE_NANOS = 2_000_000_000L
        const val RECENT_INTERPOLATION_MAX_GAP_NANOS = 3_000_000_000L
        const val START_CONFIRM_SECONDS = 2.0
        const val IMU_START_CONFIRM_SECONDS = 1.0
        const val STOP_CONFIRM_SECONDS = 4.0
        const val CONFIRM_POSITION_COUNT = 3
        const val CONFIRM_POSITION_NANOS = 1_000_000_000L
        const val MAX_PENDING_POINTS = 8
        const val MAX_PENDING_GAP_NANOS = 6_000_000_000L
        const val MAX_SPARSE_GAP_NANOS = 35_000_000_000L
        const val DEAD_ZONE_REENTRY_MAX_NANOS = 120_000_000_000L
        const val DEAD_ZONE_REENTRY_MAX_METERS = 40.0
        const val RETRO_SPARSE_MAX_AGE_NANOS = 25_000_000_000L
        const val TENTATIVE_MIN_STEP_METERS = 0.8
        const val SPARSE_IMU_CONFIRM_STEP_METERS = 4.0
        const val SPARSE_IMU_MAX_STEP_METERS = 80.0
        const val SPARSE_COHERENT_MIN_DIST_METERS = 35.0
        const val SPARSE_COHERENT_MIN_SPEED_MPS = 0.70
        const val STATIONARY_DISPLAY_STREAK = 2
        const val MOTION_STATE_OVERRIDE_METERS = 20.0
        const val ANCHOR_RELEASE_METERS = 4.0
        const val DEFAULT_MOVEMENT_SPEED_PRIOR_METERS_PER_SECOND = 12.0
        val POSITION_WINDOW_MAX_NANOS = (POSITION_WINDOW_MAX_SECONDS * 1_000_000_000L).toLong()
        val START_CONFIRM_NANOS = (START_CONFIRM_SECONDS * 1_000_000_000L).toLong()
        val IMU_START_CONFIRM_NANOS = (IMU_START_CONFIRM_SECONDS * 1_000_000_000L).toLong()
        val STOP_CONFIRM_NANOS = (STOP_CONFIRM_SECONDS * 1_000_000_000L).toLong()
    }
}
