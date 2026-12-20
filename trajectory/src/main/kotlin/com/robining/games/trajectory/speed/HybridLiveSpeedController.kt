package com.robining.games.trajectory.speed

import com.robining.games.trajectory.diagnostics.TrajectoryTracer
import com.robining.games.trajectory.geom.GeoMath
import kotlin.math.max

/**
 * Hybrid live-speed controller designed for multi-accuracy / pedometer-assisted track apps
 * (such as MyTracksAndroid):
 * - Primary GNSS + IMU display speed uses [CoreSpeedProcessor] + [LocationTierRouter] + [PositionSpeedEstimator]
 *   (high-dynamics braking/accel, stationary multipath spike rejection, coarse high-conf GNSS Doppler,
 *   no-Doppler 2–3s centroid red-light stop + straight slow-creep protection);
 * - Retains [LiveSpeedProcessor] for hardware pedometer cadence/step motion evidence (`hasMotionEvidence`)
 *   and indoor walking-speed fallback when GNSS is unavailable;
 * - Zero algorithm glue required on the app side.
 */
public class HybridLiveSpeedController(
    maxSpeedMetersPerSecond: Double = 150.0,
    tracer: TrajectoryTracer = TrajectoryTracer.NONE,
) {
    public val liveSpeed: LiveSpeedProcessor = LiveSpeedProcessor(maxSpeedMetersPerSecond, tracer)
    public val coreSpeed: CoreSpeedProcessor = CoreSpeedProcessor(maxSpeedMetersPerSecond)
    public val tierRouter: LocationTierRouter = LocationTierRouter()
    public val positionSpeed: PositionSpeedEstimator = PositionSpeedEstimator(maxSpeedMetersPerSecond)

    private var recentDisplacementMeters: Double? = null
    private var lastCoreFixLat: Double = Double.NaN
    private var lastCoreFixLng: Double = Double.NaN
    private var lastCoreFixMonoMs: Long = -1L

    public val fusion: ImuSpeedFusion
        get() = liveSpeed.fusion

    public var pedestrianMode: Boolean
        get() = liveSpeed.fusion.pedestrianMode
        set(value) {
            liveSpeed.fusion.pedestrianMode = value
        }

    public val hasMotionEvidence: Boolean
        get() = liveSpeed.fusion.hasMotionEvidence

    public fun onMotion(
        elapsedRealtimeNanos: Long,
        along: Double?,
        magnitude: Double?,
        recentDisplacementOverrideMeters: Double? = null,
    ) {
        val disp = recentDisplacementOverrideMeters ?: recentDisplacementMeters
        liveSpeed.onMotion(elapsedRealtimeNanos, along, magnitude, disp)
        coreSpeed.onMotion(elapsedRealtimeNanos / 1_000_000L, along, magnitude, disp)
    }

    public fun onStep(elapsedRealtimeNanos: Long) {
        liveSpeed.onStep(elapsedRealtimeNanos)
    }

    public fun onStepBatch(count: Int, startNanos: Long, endNanos: Long) {
        liveSpeed.onStepBatch(count, startNanos, endNanos)
    }

    public fun onLocationFix(
        latitude: Double,
        longitude: Double,
        accuracyMeters: Double,
        speedMetersPerSecond: Double?,
        speedAccuracyMetersPerSecond: Double?,
        measuredNanos: Long,
        nowNanos: Long,
        isNetworkOrFused: Boolean,
        fallbackObservation: SpeedObservation? = null,
        recentDisplacementOverrideMeters: Double? = null,
    ) {
        val nowMs = nowNanos / 1_000_000L
        val fixMonoMs = minOf(measuredNanos / 1_000_000L, nowMs)
        val rawSpeed = speedMetersPerSecond?.takeIf { it.isFinite() && it >= 0.0 } ?: -1.0
        val speedAcc = speedAccuracyMetersPerSecond?.takeIf { it.isFinite() && it > 0.0 } ?: -1.0

        val route = tierRouter.route(
            RoutedMapFix(latitude, longitude, accuracyMeters, fixMonoMs, isNetworkOrFused),
            isNetworkOrFused,
            rawSpeed,
            speedAcc,
            nowMs,
        )

        if (route.acceptTrack) {
            val gapMs = if (lastCoreFixMonoMs >= 0L) fixMonoMs - lastCoreFixMonoMs else -1L
            val isFreshTime = lastCoreFixMonoMs < 0L || gapMs > 0L
            val stepDisp = if (lastCoreFixLat.isFinite() && gapMs in 1L..MAX_POSITION_DIFF_GAP_MS) {
                GeoMath.distanceMeters(lastCoreFixLat, lastCoreFixLng, latitude, longitude)
            } else {
                null
            }
            if (isFreshTime) {
                recentDisplacementMeters = stepDisp
                if (rawSpeed >= 0.0 && (speedAcc < 0.0 || speedAcc <= 3.0)) {
                    positionSpeed.reset()
                    val obs = SpeedObservation(
                        metersPerSecond = rawSpeed,
                        standardDeviation = if (speedAcc >= 0.0) max(0.2, speedAcc) else 1.0,
                        elapsedRealtimeNanos = fixMonoMs * 1_000_000L,
                        source = SpeedObservationSource.GNSS,
                    )
                    coreSpeed.onLocation(obs, nowMs, stepDisp)
                    liveSpeed.onLocation(fallbackObservation ?: obs, nowNanos, recentDisplacementOverrideMeters ?: stepDisp)
                } else if (route.allowPositionDiffSpeed && stepDisp != null && lastCoreFixMonoMs >= 0L) {
                    val est = positionSpeed.evaluate(
                        lastCoreFixLat, lastCoreFixLng, lastCoreFixMonoMs,
                        latitude, longitude, fixMonoMs, accuracyMeters, stepDisp,
                    )
                    if (est.observation != null) {
                        coreSpeed.onLocation(est.observation, nowMs, est.displacementMeters)
                    }
                    if (fallbackObservation != null) {
                        liveSpeed.onLocation(fallbackObservation, nowNanos, recentDisplacementOverrideMeters ?: stepDisp)
                    }
                } else {
                    positionSpeed.reset()
                    if (fallbackObservation != null) {
                        liveSpeed.onLocation(fallbackObservation, nowNanos, recentDisplacementOverrideMeters ?: stepDisp)
                    }
                }
                tierRouter.acceptTrack(
                    RoutedMapFix(latitude, longitude, accuracyMeters, fixMonoMs, false),
                    nowMs,
                )
                lastCoreFixLat = latitude
                lastCoreFixLng = longitude
                lastCoreFixMonoMs = fixMonoMs
            }
        } else if (route.independentGnssSpeed && rawSpeed >= 0.0 && speedAcc > 0.0) {
            positionSpeed.reset()
            val obs = SpeedObservation(
                metersPerSecond = rawSpeed,
                standardDeviation = max(0.2, speedAcc),
                elapsedRealtimeNanos = fixMonoMs * 1_000_000L,
                source = SpeedObservationSource.GNSS,
            )
            coreSpeed.onLocation(obs, nowMs, null)
            liveSpeed.onLocation(obs, nowNanos, null)
        } else if (fallbackObservation != null) {
            liveSpeed.onLocation(fallbackObservation, nowNanos, recentDisplacementOverrideMeters)
        }
    }

    public fun speedForDisplay(nowNanos: Long): Double? {
        val core = coreSpeed.speedForDisplay(nowNanos / 1_000_000L)
        if (core != null && core.isFinite()) return core
        return liveSpeed.speedForDisplay(nowNanos)
    }

    public fun invalidateGnss() {
        coreSpeed.reset()
        tierRouter.reset()
        positionSpeed.reset()
        recentDisplacementMeters = null
        lastCoreFixLat = Double.NaN
        lastCoreFixLng = Double.NaN
        lastCoreFixMonoMs = -1L
    }

    public fun reset() {
        invalidateGnss()
        liveSpeed.reset()
    }

    private companion object {
        private const val MAX_POSITION_DIFF_GAP_MS = 3500L
    }
}
