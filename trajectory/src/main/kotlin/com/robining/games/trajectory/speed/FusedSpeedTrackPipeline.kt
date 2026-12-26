package com.robining.games.trajectory.speed

import com.robining.games.trajectory.filter.TrajectoryKalmanFilter
import com.robining.games.trajectory.filter.TrajectoryPolicy
import com.robining.games.trajectory.geom.GeoMath
import com.robining.games.trajectory.model.TrajectorySample
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min

public data class FusedRawFix(
    public val latitude: Double,
    public val longitude: Double,
    public val altitudeMeters: Double = Double.NaN,
    public val accuracyMeters: Double,
    public val speedMetersPerSecond: Double = -1.0,
    public val speedAccuracyMetersPerSecond: Double = -1.0,
    public val bearingDegrees: Double = -1.0,
    public val bearingAccuracyDegrees: Double = -1.0,
    public val verticalAccuracyMeters: Double = -1.0,
    public val measuredMonoMs: Long,
    public val receivedMonoMs: Long,
    public val wallTimeMs: Long = 0L,
    public val isNetworkSource: Boolean = false,
)

public data class FusedTrackFix(
    public val timestampMillis: Long,
    public val measuredMonoMs: Long,
    public val latitude: Double,
    public val longitude: Double,
    public val altitudeMeters: Double,
    public val speedMetersPerSecond: Double,
    public val distanceDeltaMeters: Double,
    public val startsSegment: Boolean,
    public val bearingDegrees: Double,
    public val hasDirectionFix: Boolean,
    public val horizontalAccuracyMeters: Double,
    public val verticalAccuracyMeters: Double,
    public val speedAccuracyMetersPerSecond: Double,
    public val tier: LocationTier,
    public val confirmedOutdoorStart: Boolean,
    public val suggestedTravelDirectionRadians: Double? = null,
    /** 通过网络位置连续性验证的点，不具备 GNSS 航向或多普勒速度。 */
    public val isNetworkSource: Boolean = false,
    /** 有几何推进但由步态负责计程时也可画线。 */
    public val networkPathAdvanced: Boolean = false,
    /** (30m, 40m] 弱网络步行点，信号等级应封顶为弱信号且不得独立落为起点。 */
    public val weakNetworkSignal: Boolean = false,
    /** 步态接管期平滑 GNSS 推进的几何点（不重复计程）。 */
    public val walkingPathAdvanced: Boolean = false,
)

public data class FusedMapFix(
    public val latitude: Double,
    public val longitude: Double,
    public val bearingDegrees: Double,
    public val horizontalAccuracyMeters: Double,
    public val isNetworkSource: Boolean,
    public val tier: LocationTier,
)

public data class FusedFixResult(
    public val trackFix: FusedTrackFix? = null,
    public val mapFix: FusedMapFix? = null,
    public val displaySpeedMps: Double? = null,
    public val speedAvailable: Boolean = false,
    public val speedAvailabilityChanged: Boolean = false,
    public val independentSpeedMps: Double? = null,
    public val walkingDistanceDeltaMeters: Double = 0.0,
    public val isNetworkSpeedEstimate: Boolean = false,
)

public data class FusedMotionResult(
    public val displaySpeedMps: Double? = null,
    public val speedAvailable: Boolean = false,
    public val speedAvailabilityChanged: Boolean = false,
    public val walkingDistanceDeltaMeters: Double = 0.0,
    public val isNetworkSpeedEstimate: Boolean = false,
)

public data class FusedInvalidationResult(
    public val invalidated: Boolean,
    public val keepLiveSpeed: Boolean,
    public val speedAvailabilityChanged: Boolean,
    public val walkingDistanceDeltaMeters: Double,
    public val displaySpeedMps: Double? = null,
    public val isNetworkSpeedEstimate: Boolean = false,
)

/**
 * Pure Kotlin/JVM end-to-end fused speed, gait, Kalman, red-light stop, adaptive distance,
 * spatial >25m segment break, and 2-frame outdoor start confirmation pipeline.
 *
 * Zero `android.*` dependencies — directly testable in pure JVM on all 78+ real datasets and
 * wrapped by `agame-common:ilocation` [FusedSpeedTracker] on Android.
 */
public class FusedSpeedTrackPipeline(
    private val maxSpeedMetersPerSecond: Double = DEFAULT_MAX_SPEED_MPS,
    private val maxMapAccuracyMeters: Double = DEFAULT_MAX_MAP_ACCURACY_METERS,
    private val fixTimeoutMs: Long = DEFAULT_FIX_TIMEOUT_MS,
    enableVerticalGait: Boolean = true,
    enableNetworkTracking: Boolean = false,
    private val allowNetworkStartPreview: () -> Boolean = { false },
) {
    private data class RawCandidate(
        val latitude: Double,
        val longitude: Double,
        val monoMs: Long,
    )

    public val fusion: SpeedFusionEngine = SpeedFusionEngine(maxSpeedMetersPerSecond, enableVerticalGait)
    private val positionSpeed: PositionSpeedEstimator = PositionSpeedEstimator(maxSpeedMetersPerSecond)
    private val kalman: TrajectoryKalmanFilter = TrajectoryKalmanFilter(
        TrajectoryPolicy(
            maxAccuracyMeters = 50f,
            maxSpeedMetersPerSecond = maxSpeedMetersPerSecond,
            maxSpeedAccuracyMetersPerSecond = 3f,
            minTrackPointDistanceMeters = MIN_DISTANCE_STEP_METERS,
            maxAdaptiveTrackDistanceMeters = MAX_ADAPTIVE_DISTANCE_METERS,
            reacquireAfterNanos = REACQUIRE_AFTER_MS * 1_000_000L,
            maxFilterPositionStdMeters = 50.0,
        ),
    )

    private val networkFilter: NetworkTrackFilter? = if (enableNetworkTracking) NetworkTrackFilter() else null
    private var networkActive: Boolean = false
    private var networkSpeedMps: Double = 0.0
    private var lastGnssPoint: RoutedMapFix? = null

    private var hasValidFix: Boolean = false
    private var speedAvailable: Boolean = false
    private var lastAcceptedLat: Double = Double.NaN
    private var lastAcceptedLng: Double = Double.NaN
    private var lastRawLat: Double = Double.NaN
    private var lastRawLng: Double = Double.NaN
    private var lastAcceptedMonoMs: Long = -1L
    private var lastReliableTravelMs: Long = -1L
    private var lastPreciseGnssMs: Long = -1L
    private var lastEstimatedMs: Long = -1L
    private var stationarySinceMs: Long = -1L
    private var stationaryAnchorLat: Double = Double.NaN
    private var stationaryAnchorLng: Double = Double.NaN
    private var lastDistanceAnchorLat: Double = Double.NaN
    private var lastDistanceAnchorLng: Double = Double.NaN
    private var lastTrackPointLat: Double = Double.NaN
    private var lastTrackPointLng: Double = Double.NaN
    private var outdoorConfirmCandidate: RawCandidate? = null
    private var recentDisplacementMeters: Double? = null
    private var kalmanRejectStreak: Int = 0
    private var walkDispStreak: Int = 0
    private var lastSpeedPublishMonoMs: Long = -1L
    private var lastEmittedSpeedMps: Double = 0.0

    public val isEstimatingWalk: Boolean
        get() = lastEstimatedMs >= 0L

    public val isSpeedAvailable: Boolean
        get() = speedAvailable

    public val isFixValid: Boolean
        get() = hasValidFix

    public val currentDisplaySpeedMps: Double
        get() = if (hasValidFix || speedAvailable) lastEmittedSpeedMps else 0.0

    public fun setWalkingGaitEnabled(enabled: Boolean, nowMs: Long): Double {
        if (fusion.gait.isEnabled() == enabled) return 0.0
        val settled = flushWalkingDistance(nowMs, force = true)
        networkFilter?.resetDistance()
        fusion.gait.setEnabled(enabled)
        lastEstimatedMs = -1L
        return settled
    }

    public fun reset() {
        fusion.reset()
        positionSpeed.reset()
        kalman.reset()
        networkFilter?.reset()
        networkActive = false
        networkSpeedMps = 0.0
        lastGnssPoint = null
        hasValidFix = false
        speedAvailable = false
        lastAcceptedLat = Double.NaN
        lastAcceptedLng = Double.NaN
        lastRawLat = Double.NaN
        lastRawLng = Double.NaN
        lastAcceptedMonoMs = -1L
        lastReliableTravelMs = -1L
        lastPreciseGnssMs = -1L
        lastEstimatedMs = -1L
        stationarySinceMs = -1L
        stationaryAnchorLat = Double.NaN
        stationaryAnchorLng = Double.NaN
        lastDistanceAnchorLat = Double.NaN
        lastDistanceAnchorLng = Double.NaN
        lastTrackPointLat = Double.NaN
        lastTrackPointLng = Double.NaN
        outdoorConfirmCandidate = null
        recentDisplacementMeters = null
        kalmanRejectStreak = 0
        walkDispStreak = 0
        lastSpeedPublishMonoMs = -1L
        lastEmittedSpeedMps = 0.0
    }

    public fun resetDistanceAnchor(waitForFix: Boolean = false) {
        outdoorConfirmCandidate = null
        if (waitForFix || !networkActive) {
            networkFilter?.reset()
        } else {
            networkFilter?.resetDistance()
        }
        if (waitForFix || isEstimatingWalk || !lastAcceptedLat.isFinite()) {
            lastDistanceAnchorLat = Double.NaN
            lastDistanceAnchorLng = Double.NaN
            if (waitForFix) {
                lastTrackPointLat = Double.NaN
                lastTrackPointLng = Double.NaN
            }
        } else {
            lastDistanceAnchorLat = lastAcceptedLat
            lastDistanceAnchorLng = lastAcceptedLng
        }
    }

    public fun resetStartConfirmation() {
        networkFilter?.reset()
        outdoorConfirmCandidate = null
    }

    public fun settleWalkingDistance(nowMs: Long): Double = flushWalkingDistance(nowMs, force = true)

    public fun onRotation(nowMs: Long, x: Double, y: Double, z: Double, w: Double) {
        fusion.onRotation(nowMs, x, y, z, w)
    }

    public fun onLinear(nowMs: Long, x: Double, y: Double, z: Double) {
        fusion.onLinear(nowMs, x, y, z)
    }

    public fun onMotion(nowMs: Long, along: Double?, magnitude: Double?): FusedMotionResult {
        fusion.onMotion(nowMs, along, magnitude, recentDisplacementMeters)
        val walkDelta = flushWalkingDistance(nowMs, force = false)
        val displayable = hasValidFix || fusion.canDisplaySpeed(nowMs)
        val availChanged = updateSpeedAvailable(displayable)
        var emittedSpeed: Double? = null
        var isNetEstimate = false
        if (displayable && (lastSpeedPublishMonoMs < 0L || nowMs - lastSpeedPublishMonoMs >= SPEED_PUBLISH_INTERVAL_MS)) {
            lastSpeedPublishMonoMs = nowMs
            val network = networkActive && !fusion.router.hasIndependentSpeed(nowMs)
            val fused = if (network) networkDisplaySpeed(nowMs) else fusion.speedForDisplay(nowMs)
            if (fused != null && fused.isFinite()) {
                lastEmittedSpeedMps = fused
                emittedSpeed = fused
                isNetEstimate = network
            }
        } else if (availChanged && !displayable) {
            emittedSpeed = 0.0
        }
        return FusedMotionResult(
            displaySpeedMps = emittedSpeed,
            speedAvailable = speedAvailable,
            speedAvailabilityChanged = availChanged,
            walkingDistanceDeltaMeters = walkDelta,
            isNetworkSpeedEstimate = isNetEstimate,
        )
    }

    public fun checkFreshness(nowMs: Long): FusedInvalidationResult {
        val timeout = if (networkActive) NETWORK_FIX_TIMEOUT_MS else REACQUIRE_AFTER_MS
        if (hasValidFix && lastAcceptedMonoMs >= 0L && nowMs - lastAcceptedMonoMs > timeout) {
            return invalidateFix(nowMs, keepWalkAnchor = networkActive)
        }
        if (networkActive && !fusion.router.hasIndependentSpeed(nowMs) &&
            lastEmittedSpeedMps > 0.0 && networkDisplaySpeed(nowMs) == 0.0
        ) {
            lastEmittedSpeedMps = 0.0
            return FusedInvalidationResult(
                invalidated = false,
                keepLiveSpeed = speedAvailable,
                speedAvailabilityChanged = false,
                walkingDistanceDeltaMeters = 0.0,
                displaySpeedMps = 0.0,
                isNetworkSpeedEstimate = true,
            )
        }
        if (!hasValidFix && speedAvailable && !fusion.canDisplaySpeed(nowMs)) {
            val changed = updateSpeedAvailable(false)
            return FusedInvalidationResult(
                invalidated = false,
                keepLiveSpeed = false,
                speedAvailabilityChanged = changed,
                walkingDistanceDeltaMeters = 0.0,
            )
        }
        return FusedInvalidationResult(
            invalidated = false,
            keepLiveSpeed = speedAvailable,
            speedAvailabilityChanged = false,
            walkingDistanceDeltaMeters = 0.0,
        )
    }

    public fun invalidateFix(nowMs: Long): FusedInvalidationResult =
        invalidateFix(nowMs, keepWalkAnchor = false)

    private fun invalidateFix(nowMs: Long, keepWalkAnchor: Boolean): FusedInvalidationResult {
        hasValidFix = false
        if (keepWalkAnchor) {
            networkFilter?.expirePosition()
        } else {
            networkFilter?.reset()
        }
        networkActive = false
        networkSpeedMps = 0.0
        val settled = flushWalkingDistance(nowMs, force = true)
        val keepLiveSpeed = fusion.invalidateGnss(nowMs)
        kalman.reset()
        kalmanRejectStreak = 0
        walkDispStreak = 0
        lastAcceptedLat = Double.NaN
        lastAcceptedLng = Double.NaN
        lastRawLat = Double.NaN
        lastRawLng = Double.NaN
        positionSpeed.reset()
        lastReliableTravelMs = -1L
        lastPreciseGnssMs = -1L
        lastDistanceAnchorLat = Double.NaN
        lastDistanceAnchorLng = Double.NaN
        stationarySinceMs = -1L
        stationaryAnchorLat = Double.NaN
        stationaryAnchorLng = Double.NaN
        outdoorConfirmCandidate = null
        recentDisplacementMeters = null
        val changed = updateSpeedAvailable(keepLiveSpeed)
        return FusedInvalidationResult(
            invalidated = true,
            keepLiveSpeed = keepLiveSpeed,
            speedAvailabilityChanged = changed,
            walkingDistanceDeltaMeters = settled,
        )
    }

    public fun processFix(fix: FusedRawFix): FusedFixResult {
        val previousCandidate = outdoorConfirmCandidate
        outdoorConfirmCandidate = null

        val now = fix.receivedMonoMs
        if (!fix.latitude.isFinite() || !fix.longitude.isFinite() ||
            abs(fix.latitude) > 90.0 || abs(fix.longitude) > 180.0
        ) {
            return FusedFixResult(speedAvailable = speedAvailable)
        }
        val acc = fix.accuracyMeters
        if (!acc.isFinite() || acc < 0.0 || acc > maxMapAccuracyMeters) {
            return FusedFixResult(speedAvailable = speedAvailable)
        }
        val measuredAt = fix.measuredMonoMs
        if (measuredAt < 0L || measuredAt > now || now - measuredAt >= fixTimeoutMs) {
            return FusedFixResult(speedAvailable = speedAvailable)
        }

        val isNetwork = fix.isNetworkSource
        val rawSpeed = if (fix.speedMetersPerSecond.isFinite() && fix.speedMetersPerSecond in 0.0..maxSpeedMetersPerSecond) {
            fix.speedMetersPerSecond
        } else {
            -1.0
        }
        val speedAccuracy = if (!isNetwork && fix.speedAccuracyMetersPerSecond.isFinite() && fix.speedAccuracyMetersPerSecond > 0.0) {
            fix.speedAccuracyMetersPerSecond
        } else {
            -1.0
        }

        val rawFix = RoutedMapFix(fix.latitude, fix.longitude, acc, measuredAt, isNetwork)
        val routeOutcome = fusion.routeFix(
            rawFix,
            isNetwork,
            rawSpeed,
            speedAccuracy,
            now,
        )
        if (!routeOutcome.acceptTrack) {
            val mapFix = if (routeOutcome.mapUpdated && routeOutcome.mapFix != null) {
                val mf = routeOutcome.mapFix
                FusedMapFix(
                    latitude = mf.latitude,
                    longitude = mf.longitude,
                    bearingDegrees = if (!mf.isNetwork) fix.bearingDegrees else -1.0,
                    horizontalAccuracyMeters = mf.accuracy,
                    isNetworkSource = mf.isNetwork,
                    tier = LocationTierRouter.classify(mf.accuracy),
                )
            } else {
                null
            }
            if (isNetwork) {
                val accepted = acceptNetwork(fix, rawFix, mapFix, now)
                if (accepted != null) return accepted
            }
            var availChanged = false
            var emittedSpeed: Double? = null
            var indSpeed: Double? = null
            if (routeOutcome.independentSpeedUpdated) {
                networkFilter?.reset()
                availChanged = updateSpeedAvailable(true)
                val fused = fusion.speedForDisplay(now)
                if (fused != null && fused.isFinite()) {
                    lastEmittedSpeedMps = fused
                    emittedSpeed = fused
                    indSpeed = fused
                }
            }
            return FusedFixResult(
                mapFix = mapFix,
                displaySpeedMps = emittedSpeed,
                speedAvailable = speedAvailable,
                speedAvailabilityChanged = availChanged,
                independentSpeedMps = indSpeed,
            )
        }

        if (lastAcceptedMonoMs >= 0L && measuredAt <= lastAcceptedMonoMs) {
            return FusedFixResult(speedAvailable = speedAvailable)
        }
        networkFilter?.reset()
        if (networkActive) {
            networkActive = false
            networkSpeedMps = 0.0
            lastEmittedSpeedMps = 0.0
            lastDistanceAnchorLat = Double.NaN
            lastDistanceAnchorLng = Double.NaN
            if (fusion.walkingEstimate(now) == null) fusion.core.reset()
        }
        if (lastAcceptedMonoMs >= 0L && measuredAt - lastAcceptedMonoMs > REACQUIRE_AFTER_MS) {
            kalman.reset()
            kalmanRejectStreak = 0
            lastDistanceAnchorLat = Double.NaN
            lastDistanceAnchorLng = Double.NaN
            lastAcceptedLat = Double.NaN
            lastAcceptedLng = Double.NaN
            lastRawLat = Double.NaN
            lastRawLng = Double.NaN
            positionSpeed.reset()
            stationarySinceMs = -1L
            stationaryAnchorLat = Double.NaN
            stationaryAnchorLng = Double.NaN
        }

        val sample = TrajectorySample(
            latitude = fix.latitude,
            longitude = fix.longitude,
            altitudeMeters = fix.altitudeMeters.takeIf { it.isFinite() },
            accuracyMeters = acc.toFloat(),
            timestampMillis = if (fix.wallTimeMs > 0L) fix.wallTimeMs else measuredAt,
            elapsedRealtimeNanos = measuredAt * 1_000_000L,
            speedMetersPerSecond = rawSpeed.takeIf { it >= 0.0 }?.toFloat(),
            speedAccuracyMetersPerSecond = speedAccuracy.takeIf { it > 0.0 }?.toFloat(),
            isPreciseSource = !isNetwork,
            isFusedSource = isNetwork,
        )

        val prevRawLat = if (lastRawLat.isFinite()) lastRawLat else lastAcceptedLat
        val prevRawLng = if (lastRawLng.isFinite()) lastRawLng else lastAcceptedLng
        val preStepDist = if (prevRawLat.isFinite()) {
            GeoMath.distanceMeters(prevRawLat, prevRawLng, fix.latitude, fix.longitude)
        } else {
            null
        }

        if (kalman.isInitialized && !kalman.positionIsConsistent(sample)) {
            val dtPreSec = if (lastAcceptedMonoMs >= 0L) (measuredAt - lastAcceptedMonoMs) / 1000.0 else 0.0
            val impliedPreSpd = if (preStepDist != null && dtPreSec >= 0.4) preStepDist / dtPreSec else -1.0
            val prevSpd = lastEmittedSpeedMps
            val dopplerMatchesStep = impliedPreSpd in 0.0..maxSpeedMetersPerSecond &&
                dtPreSec in 0.4..3.0 &&
                rawSpeed >= 2.0 && (speedAccuracy < 0.0 || speedAccuracy <= 1.5) &&
                abs(impliedPreSpd - rawSpeed) <= max(8.0, (acc * 1.5) / dtPreSec + rawSpeed * 0.25)
            val posContinuousHighSpeed = impliedPreSpd in 0.0..maxSpeedMetersPerSecond &&
                dtPreSec in 0.4..3.0 &&
                rawSpeed < 0.0 && acc <= 15.0 && prevSpd >= 8.0 &&
                abs(impliedPreSpd - prevSpd) <= max(12.0, (acc * 1.5) / dtPreSec + prevSpd * 0.25)
            if (dopplerMatchesStep || posContinuousHighSpeed) {
                kalman.reset()
                kalmanRejectStreak = 0
            } else {
                kalmanRejectStreak++
                if (kalmanRejectStreak < 2) {
                    return FusedFixResult(speedAvailable = speedAvailable)
                }
                kalman.reset()
                kalmanRejectStreak = 0
                if (preStepDist != null && preStepDist > max(50.0, acc * 2.0)) {
                    lastDistanceAnchorLat = Double.NaN
                    lastDistanceAnchorLng = Double.NaN
                }
            }
        } else {
            kalmanRejectStreak = 0
        }

        if (preStepDist != null) {
            recentDisplacementMeters = preStepDist
        }

        if (rawSpeed >= 0.0 && (speedAccuracy < 0.0 || speedAccuracy <= 3.0)) {
            var walkDispObs: SpeedObservation? = null
            var walkDispMeters: Double? = recentDisplacementMeters
            if (fusion.isStationary() && rawSpeed >= 0.08 && rawSpeed < 0.55 && acc <= 12.5 &&
                (speedAccuracy < 0.0 || speedAccuracy <= 0.75) &&
                prevRawLat.isFinite() && lastAcceptedMonoMs >= 0L && preStepDist != null &&
                preStepDist in 0.65..4.5
            ) {
                walkDispStreak++
                val est = positionSpeed.evaluate(
                    prevRawLat, prevRawLng, lastAcceptedMonoMs,
                    fix.latitude, fix.longitude, measuredAt, acc, preStepDist,
                )
                val estObs = est.observation
                if (walkDispStreak >= 3 && est.steadyCreep && estObs != null &&
                    estObs.metersPerSecond in 0.85..2.4 &&
                    est.displacementMeters >= max(4.0, acc * 0.60) &&
                    !fusion.core.isQuiet(now)
                ) {
                    walkDispObs = SpeedObservation(
                        metersPerSecond = estObs.metersPerSecond,
                        standardDeviation = max(0.45, estObs.standardDeviation),
                        elapsedRealtimeNanos = measuredAt * 1_000_000L,
                        source = SpeedObservationSource.GNSS,
                    )
                    walkDispMeters = est.displacementMeters
                }
            } else {
                walkDispStreak = 0
                positionSpeed.reset()
            }
            val missingSdWithMovement = !isNetwork && acc <= PRECISE_OUTDOOR_GNSS_MAX_ACC_METERS &&
                preStepDist != null && preStepDist >= 0.60
            val defaultMissingSd = if (missingSdWithMovement) 0.45 else 1.0
            val obs = walkDispObs ?: SpeedObservation(
                metersPerSecond = rawSpeed,
                standardDeviation = if (speedAccuracy >= 0.0) max(0.2, speedAccuracy) else defaultMissingSd,
                elapsedRealtimeNanos = measuredAt * 1_000_000L,
                source = SpeedObservationSource.GNSS,
            )
            fusion.onLocation(obs, now, walkDispMeters, acc)
        } else if (routeOutcome.allowPositionDiffSpeed && prevRawLat.isFinite() &&
            lastAcceptedMonoMs >= 0L && preStepDist != null
        ) {
            val est = positionSpeed.evaluate(
                prevRawLat, prevRawLng, lastAcceptedMonoMs,
                fix.latitude, fix.longitude, measuredAt, acc, preStepDist,
            )
            if (est.observation != null) {
                fusion.onLocation(est.observation, now, est.displacementMeters, acc)
            }
        } else if (rawSpeed < 0.0 && prevRawLat.isFinite() &&
            lastAcceptedMonoMs >= 0L && preStepDist != null
        ) {
            positionSpeed.reset()
            val dtSec = (measuredAt - lastAcceptedMonoMs) / 1000.0
            if (dtSec in 0.5..2.5 && preStepDist > max(18.0, acc * 0.8)) {
                val roughSpeed = preStepDist / dtSec
                if (roughSpeed in 8.0..maxSpeedMetersPerSecond) {
                    fusion.gait.onReliableGnss(now, roughSpeed, 0.5)
                }
            }
        } else {
            positionSpeed.reset()
        }

        kalman.feed(sample, fusion.isStationary())
        val smoothed = kalman.smoothed(sample)
        val lat = smoothed.latitude
        val lng = smoothed.longitude

        val fusedSpeed = fusion.speedForDisplay(now)
        val fallbackSpeed = if (now - measuredAt <= 2000L && rawSpeed >= 0.0) rawSpeed else lastEmittedSpeedMps
        val speedMps = if (fusion.isStationary()) {
            0.0
        } else if (fusedSpeed != null && fusedSpeed.isFinite()) {
            fusedSpeed
        } else {
            fallbackSpeed
        }

        var suggestedTravelDirRad: Double? = null
        if (fix.bearingDegrees.isFinite() && fix.bearingDegrees in 0.0..360.0 &&
            rawSpeed >= 1.5 && (speedAccuracy < 0.0 || speedAccuracy <= 1.0)
        ) {
            suggestedTravelDirRad = Math.toRadians(fix.bearingDegrees)
        } else if (!fusion.isStationary() && speedMps >= 1.0 && lastAcceptedLat.isFinite()) {
            val dist = GeoMath.distanceMeters(lastAcceptedLat, lastAcceptedLng, lat, lng)
            if (dist >= MIN_DIRECTION_UPDATE_METERS) {
                val dN = (lat - lastAcceptedLat) * METERS_PER_LAT_DEGREE
                val dE = (lng - lastAcceptedLng) * METERS_PER_LAT_DEGREE * cos(Math.toRadians(lastAcceptedLat))
                suggestedTravelDirRad = atan2(dE, dN)
            }
        }

        val reliableDopplerTravel = rawSpeed >= 0.5 &&
            ((acc <= 10.0 && speedAccuracy > 0.0 && speedAccuracy <= 0.35) ||
                (acc <= 8.0 && (speedAccuracy < 0.0 || speedAccuracy <= 0.65) &&
                    (preStepDist == null || preStepDist >= 0.60)))
        val reliablePosTravel = rawSpeed < 0.0 && acc <= 10.0 &&
            preStepDist != null && preStepDist >= 2.5 && speedMps >= 1.2
        val reliableTravel = now - measuredAt <= 2_000L && (reliableDopplerTravel || reliablePosTravel)
        val preciseOutdoorGnss = !isNetwork &&
            acc <= PRECISE_OUTDOOR_GNSS_MAX_ACC_METERS &&
            now - measuredAt <= 2_000L &&
            rawSpeed >= 0.20 &&
            (speedAccuracy < 0.0 || speedAccuracy <= 0.65)
        if (preciseOutdoorGnss) {
            lastPreciseGnssMs = measuredAt
        }

        var settledWalkDelta = 0.0
        if (isEstimatingWalk && (reliableTravel || preciseOutdoorGnss ||
                (fusion.walkingEstimate(now) == null && now - lastEstimatedMs > DISTANCE_SOURCE_HOLD_MS))
        ) {
            settledWalkDelta = flushWalkingDistance(now, force = true)
            lastEstimatedMs = -1L
            val gaitGap = if (lastTrackPointLat.isFinite()) {
                GeoMath.distanceMeters(lastTrackPointLat, lastTrackPointLng, lat, lng)
            } else {
                999_999.0
            }
            if (gaitGap > SPATIAL_SEGMENT_BREAK_METERS) {
                lastDistanceAnchorLat = Double.NaN
                lastDistanceAnchorLng = Double.NaN
            } else {
                lastDistanceAnchorLat = lat
                lastDistanceAnchorLng = lng
            }
        }
        if (reliableTravel) {
            lastReliableTravelMs = measuredAt
        }

        var startsSegment = false
        if (!isEstimatingWalk && !lastDistanceAnchorLat.isFinite()) {
            val gapDist = if (lastTrackPointLat.isFinite()) {
                GeoMath.distanceMeters(lastTrackPointLat, lastTrackPointLng, lat, lng)
            } else {
                999_999.0
            }
            if (lastTrackPointLat.isFinite() && gapDist <= SPATIAL_SEGMENT_BREAK_METERS) {
                lastDistanceAnchorLat = lat
                lastDistanceAnchorLng = lng
                lastTrackPointLat = lat
                lastTrackPointLng = lng
            } else {
                startsSegment = true
            }
        }
        var distanceDelta = 0.0
        var walkingPathAdvanced = false
        if (isEstimatingWalk) {
            lastDistanceAnchorLat = Double.NaN
            lastDistanceAnchorLng = Double.NaN
            stationarySinceMs = -1L
            stationaryAnchorLat = Double.NaN
            stationaryAnchorLng = Double.NaN
            if (!fusion.isStationary() && acc <= 15.0 && now - measuredAt <= 2000L &&
                rawSpeed >= 0.20 && speedAccuracy > 0.0 && speedAccuracy <= 0.65 &&
                lastTrackPointLat.isFinite()
            ) {
                val walkGnssDist = GeoMath.distanceMeters(lastTrackPointLat, lastTrackPointLng, lat, lng)
                val minWalkGnssStep = max(6.0, acc * 0.6)
                if (walkGnssDist >= minWalkGnssStep && walkGnssDist <= SPATIAL_SEGMENT_BREAK_METERS) {
                    lastTrackPointLat = lat
                    lastTrackPointLng = lng
                    walkingPathAdvanced = true
                }
            }
        } else if (!lastDistanceAnchorLat.isFinite()) {
            lastDistanceAnchorLat = lat
            lastDistanceAnchorLng = lng
            lastTrackPointLat = lat
            lastTrackPointLng = lng
            if (fusion.isStationary()) {
                stationarySinceMs = measuredAt
                stationaryAnchorLat = lat
                stationaryAnchorLng = lng
            } else {
                stationarySinceMs = -1L
                stationaryAnchorLat = Double.NaN
                stationaryAnchorLng = Double.NaN
            }
        } else if (fusion.isStationary()) {
            if (stationarySinceMs < 0L) {
                stationarySinceMs = measuredAt
                stationaryAnchorLat = lat
                stationaryAnchorLng = lng
            }
            val drift = GeoMath.distanceMeters(lastDistanceAnchorLat, lastDistanceAnchorLng, lat, lng)
            val baseMin = max(MIN_DISTANCE_STEP_METERS, min(acc, MAX_ADAPTIVE_DISTANCE_METERS))
            val minStep = fusion.distanceThreshold(acc, baseMin)
            val stationaryDriftBomb = drift >= max(minStep * 1.5, 10.0) &&
                (preStepDist == null || preStepDist < 2.5)
            if (stationaryDriftBomb) {
                lastDistanceAnchorLat = lat
                lastDistanceAnchorLng = lng
            }
        } else if (!fusion.core.isSpeculativeLaunch() && speedMps >= MIN_MOVING_SPEED_MPS) {
            var blockedByStillAnchor = false
            if (stationaryAnchorLat.isFinite() && stationarySinceMs >= 0L &&
                measuredAt - stationarySinceMs >= STILL_ANCHOR_ARM_MS
            ) {
                val fromStill = GeoMath.distanceMeters(stationaryAnchorLat, stationaryAnchorLng, lat, lng)
                val breakoutMeters = max(
                    STILL_ANCHOR_MIN_BREAKOUT_METERS,
                    min(acc * 0.6, STILL_ANCHOR_MAX_BREAKOUT_METERS),
                )
                if (speedMps < STILL_ANCHOR_BYPASS_SPEED_MPS && fromStill < breakoutMeters) {
                    blockedByStillAnchor = true
                } else {
                    stationarySinceMs = -1L
                    stationaryAnchorLat = Double.NaN
                    stationaryAnchorLng = Double.NaN
                }
            } else {
                stationarySinceMs = -1L
                stationaryAnchorLat = Double.NaN
                stationaryAnchorLng = Double.NaN
            }
            if (!blockedByStillAnchor) {
                val dist = GeoMath.distanceMeters(lastDistanceAnchorLat, lastDistanceAnchorLng, lat, lng)
                val baseMin = max(MIN_DISTANCE_STEP_METERS, min(acc, MAX_ADAPTIVE_DISTANCE_METERS))
                val minStep = fusion.distanceThreshold(acc, baseMin)
                if (dist >= minStep) {
                    distanceDelta = dist
                    lastDistanceAnchorLat = lat
                    lastDistanceAnchorLng = lng
                    lastTrackPointLat = lat
                    lastTrackPointLng = lng
                }
            }
        }

        var confirmedOutdoorStart = false
        if (acc <= OUTDOOR_START_MAX_ACCURACY_METERS &&
            speedAccuracy > 0.0 && speedAccuracy <= OUTDOOR_START_MAX_SPEED_ACCURACY_MPS
        ) {
            if (previousCandidate != null &&
                measuredAt - previousCandidate.monoMs in 1L..OUTDOOR_START_MAX_PAIR_GAP_MS &&
                GeoMath.distanceMeters(previousCandidate.latitude, previousCandidate.longitude, lat, lng) <=
                OUTDOOR_START_MAX_PAIR_DISTANCE_METERS
            ) {
                confirmedOutdoorStart = true
            }
            outdoorConfirmCandidate = RawCandidate(lat, lng, measuredAt)
        }

        if (networkFilter != null) lastGnssPoint = rawFix
        fusion.acceptTrack(RoutedMapFix(lat, lng, acc, measuredAt, false), now)
        lastAcceptedLat = lat
        lastAcceptedLng = lng
        lastRawLat = fix.latitude
        lastRawLng = fix.longitude
        lastAcceptedMonoMs = measuredAt
        hasValidFix = true
        val availChanged = updateSpeedAvailable(true)
        lastEmittedSpeedMps = speedMps

        val hasDirFix = !isNetwork && speedMps >= 0.5 &&
            fix.bearingDegrees.isFinite() && fix.bearingDegrees in 0.0..360.0 &&
            (!fix.bearingAccuracyDegrees.isFinite() || fix.bearingAccuracyDegrees <= 0.0 || fix.bearingAccuracyDegrees > 0.0)
        val tier = LocationTierRouter.classify(acc)
        val mapFix = FusedMapFix(
            latitude = lat,
            longitude = lng,
            bearingDegrees = fix.bearingDegrees,
            horizontalAccuracyMeters = acc,
            isNetworkSource = false,
            tier = tier,
        )
        val trackFix = FusedTrackFix(
            timestampMillis = if (fix.wallTimeMs > 0L) fix.wallTimeMs else measuredAt,
            measuredMonoMs = measuredAt,
            latitude = lat,
            longitude = lng,
            altitudeMeters = fix.altitudeMeters,
            speedMetersPerSecond = speedMps,
            distanceDeltaMeters = distanceDelta,
            startsSegment = startsSegment,
            bearingDegrees = fix.bearingDegrees,
            hasDirectionFix = hasDirFix,
            horizontalAccuracyMeters = acc,
            verticalAccuracyMeters = fix.verticalAccuracyMeters,
            speedAccuracyMetersPerSecond = speedAccuracy,
            tier = tier,
            confirmedOutdoorStart = confirmedOutdoorStart,
            suggestedTravelDirectionRadians = suggestedTravelDirRad,
            walkingPathAdvanced = walkingPathAdvanced,
        )
        return FusedFixResult(
            trackFix = trackFix,
            mapFix = mapFix,
            displaySpeedMps = speedMps,
            speedAvailable = speedAvailable,
            speedAvailabilityChanged = availChanged,
            walkingDistanceDeltaMeters = settledWalkDelta,
        )
    }

    private fun networkDisplaySpeed(nowMs: Long): Double {
        val gait = fusion.walkingEstimate(nowMs)
        if (gait != null) return gait
        if (isEstimatingWalk || fusion.core.isQuiet(nowMs) ||
            nowMs - lastAcceptedMonoMs >= NETWORK_SPEED_TTL_MS
        ) {
            return 0.0
        }
        return networkSpeedMps
    }

    private fun acceptNetwork(
        fix: FusedRawFix,
        raw: RoutedMapFix,
        mapFix: FusedMapFix?,
        nowMs: Long,
    ): FusedFixResult? {
        val filter = networkFilter ?: return null
        if (raw.measuredMs <= lastAcceptedMonoMs ||
            nowMs - raw.measuredMs > GNSS_PRIORITY_MS ||
            raw.accuracy <= 0.0 ||
            raw.accuracy > MAX_WEAK_NETWORK_ACCURACY_METERS ||
            fusion.router.hasIndependentSpeed(nowMs)
        ) {
            return null
        }
        val gnss = lastGnssPoint
        if (gnss != null) {
            val gap = raw.measuredMs - gnss.measuredMs
            if (gap < GNSS_PRIORITY_MS ||
                GeoMath.distanceMeters(gnss.latitude, gnss.longitude, raw.latitude, raw.longitude) >
                maxSpeedMetersPerSecond * gap / 1000.0 + gnss.accuracy + raw.accuracy
            ) {
                return null
            }
        }
        var walkDelta = 0.0
        val gait = fusion.walkingEstimate(nowMs)
        if (gait != null || isEstimatingWalk) {
            walkDelta += flushWalkingDistance(nowMs, force = true)
        }
        val preview = !hasValidFix &&
            (gnss == null || raw.measuredMs - gnss.measuredMs >= NETWORK_FIX_TIMEOUT_MS) &&
            allowNetworkStartPreview()
        val walkReanchor = gnss != null && raw.measuredMs - gnss.measuredMs >= NETWORK_FIX_TIMEOUT_MS &&
            (gait != null || isEstimatingWalk) && !fusion.core.isQuiet(nowMs)
        val update = filter.evaluate(
            point = raw,
            quiet = gait == null && fusion.core.isQuiet(nowMs),
            maxSpeed = maxSpeedMetersPerSecond,
            allowStartPreview = preview,
            allowWalkReanchor = walkReanchor,
        ) ?: return if (walkDelta > 0.0) {
            FusedFixResult(
                mapFix = mapFix,
                speedAvailable = speedAvailable,
                walkingDistanceDeltaMeters = walkDelta,
            )
        } else {
            null
        }
        val point = update.point
        val walkingPoint = update.walkingPathAdvanced
        val switchingFromGnss = !networkActive && gnss != null && !walkingPoint
        if (!networkActive) {
            if (gnss != null && raw.measuredMs - gnss.measuredMs < NETWORK_FIX_TIMEOUT_MS &&
                update.speedMps == 0.0
            ) {
                return if (walkDelta > 0.0) {
                    FusedFixResult(
                        mapFix = mapFix,
                        speedAvailable = speedAvailable,
                        walkingDistanceDeltaMeters = walkDelta,
                    )
                } else {
                    null
                }
            }
            kalman.reset()
            kalmanRejectStreak = 0
            walkDispStreak = 0
            positionSpeed.reset()
            lastRawLat = Double.NaN
            lastRawLng = Double.NaN
            lastAcceptedLat = Double.NaN
            lastAcceptedLng = Double.NaN
            recentDisplacementMeters = null
            lastDistanceAnchorLat = Double.NaN
            lastDistanceAnchorLng = Double.NaN
            stationarySinceMs = -1L
            stationaryAnchorLat = Double.NaN
            stationaryAnchorLng = Double.NaN
            networkActive = true
        }
        val leavingGait = isEstimatingWalk && gait == null &&
            nowMs - lastEstimatedMs > DISTANCE_SOURCE_HOLD_MS
        if (leavingGait) {
            walkDelta += flushWalkingDistance(nowMs, force = true)
            lastEstimatedMs = -1L
        }
        if (switchingFromGnss || leavingGait) {
            filter.resetDistance()
        }
        val advanced = walkingPoint || (!switchingFromGnss && update.advanceMeters > 0.0)
        val distance = if (advanced && !leavingGait && !isEstimatingWalk && gait == null) {
            update.advanceMeters
        } else {
            0.0
        }
        val startsSegment = (switchingFromGnss || update.reanchored) && (
            !lastTrackPointLat.isFinite() ||
                GeoMath.distanceMeters(lastTrackPointLat, lastTrackPointLng, point.latitude, point.longitude) >
                SPATIAL_SEGMENT_BREAK_METERS
            )
        if (switchingFromGnss || update.reanchored || advanced) {
            lastTrackPointLat = point.latitude
            lastTrackPointLng = point.longitude
        }
        lastAcceptedMonoMs = point.measuredMs
        hasValidFix = true
        networkSpeedMps = update.speedMps
        val speed = networkDisplaySpeed(nowMs)
        lastEmittedSpeedMps = speed
        val availChanged = updateSpeedAvailable(true)
        val trackFix = FusedTrackFix(
            timestampMillis = if (fix.wallTimeMs > 0L) fix.wallTimeMs else point.measuredMs,
            measuredMonoMs = point.measuredMs,
            latitude = point.latitude,
            longitude = point.longitude,
            altitudeMeters = Double.NaN,
            speedMetersPerSecond = speed,
            distanceDeltaMeters = distance,
            startsSegment = startsSegment,
            bearingDegrees = -1.0,
            hasDirectionFix = false,
            horizontalAccuracyMeters = point.accuracy,
            verticalAccuracyMeters = -1.0,
            speedAccuracyMetersPerSecond = -1.0,
            tier = LocationTierRouter.classify(point.accuracy),
            confirmedOutdoorStart = false,
            isNetworkSource = true,
            networkPathAdvanced = advanced,
            weakNetworkSignal = point.accuracy > MAX_NORMAL_NETWORK_ACCURACY_METERS,
        )
        return FusedFixResult(
            trackFix = trackFix,
            mapFix = mapFix,
            displaySpeedMps = speed,
            speedAvailable = speedAvailable,
            speedAvailabilityChanged = availChanged,
            walkingDistanceDeltaMeters = walkDelta,
            isNetworkSpeedEstimate = true,
        )
    }

    private fun updateSpeedAvailable(available: Boolean): Boolean {
        if (speedAvailable == available) return false
        speedAvailable = available
        if (!available) lastEmittedSpeedMps = 0.0
        return true
    }

    private fun flushWalkingDistance(nowMs: Long, force: Boolean): Double {
        val pending = fusion.peekWalkingMeters()
        if (pending <= 0.0) return 0.0
        val outdoorGnssOwnsDistance =
            (lastReliableTravelMs >= 0L && nowMs - lastReliableTravelMs <= DISTANCE_SOURCE_HOLD_MS) ||
                (lastPreciseGnssMs >= 0L && nowMs - lastPreciseGnssMs <= PRECISE_OUTDOOR_HOLD_MS)
        if (outdoorGnssOwnsDistance) {
            fusion.takeWalkingMeters()
            return 0.0
        }
        if (!isEstimatingWalk) {
            lastDistanceAnchorLat = Double.NaN
            lastDistanceAnchorLng = Double.NaN
        }
        lastEstimatedMs = nowMs
        val walkingNow = fusion.walkingEstimate(nowMs) != null
        if (!force && walkingNow && pending < WALKING_DISTANCE_FLUSH_METERS) {
            return 0.0
        }
        val delta = fusion.takeWalkingMeters()
        if (delta.isFinite() && delta > 0.0) {
            networkFilter?.addWalkingDistance(delta)
            return delta
        }
        return 0.0
    }

    private companion object {
        private const val DEFAULT_MAX_SPEED_MPS = 150.0
        private const val DEFAULT_MAX_MAP_ACCURACY_METERS = 1000.0
        private const val DEFAULT_FIX_TIMEOUT_MS = 15_000L
        private const val GNSS_PRIORITY_MS = 5_000L
        private const val NETWORK_SPEED_TTL_MS = 4_000L
        private const val NETWORK_FIX_TIMEOUT_MS = 30_000L
        private const val MAX_NORMAL_NETWORK_ACCURACY_METERS = 30.0
        private const val MAX_WEAK_NETWORK_ACCURACY_METERS = 40.0
        private const val REACQUIRE_AFTER_MS = 10_000L
        private const val SPEED_PUBLISH_INTERVAL_MS = 100L
        private const val DISTANCE_SOURCE_HOLD_MS = 2_500L
        private const val PRECISE_OUTDOOR_GNSS_MAX_ACC_METERS = 10.0
        private const val PRECISE_OUTDOOR_HOLD_MS = 6_000L
        private const val STILL_ANCHOR_ARM_MS = 10_000L
        private const val STILL_ANCHOR_MIN_BREAKOUT_METERS = 3.5
        private const val STILL_ANCHOR_MAX_BREAKOUT_METERS = 6.0
        private const val STILL_ANCHOR_BYPASS_SPEED_MPS = 1.5
        private const val WALKING_DISTANCE_FLUSH_METERS = 1.0
        private const val MIN_DISTANCE_STEP_METERS = 3.0
        private const val MAX_ADAPTIVE_DISTANCE_METERS = 8.0
        private const val MIN_MOVING_SPEED_MPS = 0.30
        private const val MIN_DIRECTION_UPDATE_METERS = 1.5
        private const val SPATIAL_SEGMENT_BREAK_METERS = 35.0
        private const val OUTDOOR_START_MAX_ACCURACY_METERS = 15.0
        private const val OUTDOOR_START_MAX_SPEED_ACCURACY_MPS = 0.35
        private const val OUTDOOR_START_MAX_PAIR_DISTANCE_METERS = 25.0
        private const val OUTDOOR_START_MAX_PAIR_GAP_MS = 5_000L
        private const val METERS_PER_LAT_DEGREE = 111_320.0
    }
}
