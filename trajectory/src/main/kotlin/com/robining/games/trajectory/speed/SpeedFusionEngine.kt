package com.robining.games.trajectory.speed

import kotlin.math.max
import kotlin.math.min

public data class RouteFixOutcome(
    public val acceptTrack: Boolean,
    public val independentSpeedUpdated: Boolean,
    public val allowPositionDiffSpeed: Boolean,
    public val mapUpdated: Boolean,
    public val mapFix: RoutedMapFix?,
)

/**
 * Composable speed fusion engine combining [CoreSpeedProcessor], [LocationTierRouter],
 * and [VerticalGaitDetector] (1:1 aligned with HarmonyOS `@miaozhi/trajectory` v1.24.0).
 */
public class SpeedFusionEngine(
    maxSpeedMetersPerSecond: Double = 150.0,
    enableVerticalGait: Boolean = true,
) {
    public val core: CoreSpeedProcessor = CoreSpeedProcessor(maxSpeedMetersPerSecond)
    public val router: LocationTierRouter = LocationTierRouter()
    public val gait: VerticalGaitDetector = VerticalGaitDetector().apply { setEnabled(enableVerticalGait) }

    private var lastMotionTick: Long = -1L
    private var lastWalkingMs: Long = -1L
    private var wasWalking: Boolean = false
    private var reanchor: Boolean = false
    private var pendingWalkingMeters: Double = 0.0

    public fun reset() {
        core.reset()
        router.reset()
        gait.reset()
        lastMotionTick = -1L
        lastWalkingMs = -1L
        wasWalking = false
        reanchor = false
        pendingWalkingMeters = 0.0
    }

    public fun invalidateGnss(nowMs: Long): Boolean {
        if (canDisplaySpeed(nowMs)) return true
        core.reset()
        router.reset()
        lastWalkingMs = -1L
        wasWalking = false
        reanchor = false
        return false
    }

    public fun isStationary(): Boolean = core.isStationary()

    public fun currentMapFix(nowMs: Long): RoutedMapFix? = router.currentMapFix(nowMs)

    public fun currentMapTier(nowMs: Long): LocationTier? =
        router.currentMapFix(nowMs)?.let { LocationTierRouter.classify(it.accuracy) }

    public fun acceptTrack(point: RoutedMapFix, nowMs: Long): Boolean = router.acceptTrack(point, nowMs)

    public fun routeFix(
        point: RoutedMapFix,
        network: Boolean,
        speedMps: Double,
        speedAccuracyMps: Double,
        nowMs: Long,
    ): RouteFixOutcome {
        val decision = router.route(point, network, speedMps, speedAccuracyMps, nowMs)
        if (decision.acceptTrack) {
            return RouteFixOutcome(
                acceptTrack = true,
                independentSpeedUpdated = false,
                allowPositionDiffSpeed = decision.allowPositionDiffSpeed,
                mapUpdated = false,
                mapFix = null,
            )
        }
        if (decision.independentGnssSpeed) {
            onLocation(
                SpeedObservation(
                    metersPerSecond = speedMps,
                    standardDeviation = speedAccuracyMps,
                    elapsedRealtimeNanos = point.measuredMs * 1_000_000L,
                    source = SpeedObservationSource.GNSS,
                ),
                nowMs,
                null,
            )
        }
        return RouteFixOutcome(
            acceptTrack = false,
            independentSpeedUpdated = decision.independentGnssSpeed,
            allowPositionDiffSpeed = false,
            mapUpdated = decision.mapUpdated,
            mapFix = if (decision.mapUpdated) router.currentMapFix(nowMs) else null,
        )
    }

    public fun onRotation(nowMs: Long, x: Double, y: Double, z: Double, w: Double) {
        gait.onRotation(nowMs, x, y, z, w)
    }

    public fun onLinear(nowMs: Long, x: Double, y: Double, z: Double) {
        gait.onLinear(nowMs, x, y, z)
    }

    public fun onMotion(nowMs: Long, along: Double?, magnitude: Double?, displacement: Double? = null) {
        if (nowMs < 0L || nowMs <= lastMotionTick) return
        val previous = lastMotionTick
        val dt = nowMs - previous
        lastMotionTick = nowMs

        val walkSpeed = gait.walkingSpeedMps(nowMs)
        if (walkSpeed != null) {
            core.applyExternalSpeed(nowMs, walkSpeed)
            if (previous >= 0L && dt <= 250L && lastWalkingMs == previous) {
                pendingWalkingMeters += walkSpeed * dt / 1000.0
            }
            lastWalkingMs = nowMs
            wasWalking = true
            reanchor = true
            return
        }

        if (wasWalking) {
            if (!gait.isSuppressed(nowMs)) {
                core.applyExternalSpeed(nowMs, 0.0)
            }
            wasWalking = false
        }
        val latestFixMs = max(router.lastIndependentSpeedTime(), router.lastTrackTime())
        val waitingForFix = reanchor && latestFixMs <= lastWalkingMs
        core.onMotion(nowMs, if (waitingForFix) null else along, magnitude, displacement)
    }

    public fun onLocation(
        obs: SpeedObservation?,
        nowMs: Long,
        displacement: Double? = null,
        accuracyMeters: Double = -1.0,
    ) {
        if (obs != null) {
            val obsMonoMs = obs.elapsedRealtimeNanos / 1_000_000L
            if (obsMonoMs <= nowMs && nowMs - obsMonoMs <= 2000L &&
                obs.metersPerSecond >= 0.0 && obs.standardDeviation in 0.0..3.0
            ) {
                if (obs.source == SpeedObservationSource.GNSS) {
                    gait.onReliableGnss(nowMs, obs.metersPerSecond, obs.standardDeviation, accuracyMeters, displacement)
                } else if (obs.source == SpeedObservationSource.POSITION &&
                    obs.metersPerSecond >= 4.0 && displacement != null && displacement >= 6.0
                ) {
                    gait.onReliableGnss(
                        nowMs,
                        obs.metersPerSecond,
                        min(obs.standardDeviation, 0.6),
                        accuracyMeters,
                        displacement,
                    )
                }
            }
        }
        if (gait.walkingSpeedMps(nowMs) == null) {
            core.onLocation(obs, nowMs, displacement, accuracyMeters)
        }
    }

    public fun speedForDisplay(nowMs: Long): Double? = core.speedForDisplay(nowMs)

    public fun walkingEstimate(nowMs: Long): Double? = gait.walkingSpeedMps(nowMs)

    public fun peekWalkingMeters(): Double = pendingWalkingMeters

    public fun takeWalkingMeters(): Double {
        val meters = pendingWalkingMeters
        pendingWalkingMeters = 0.0
        return meters
    }

    public fun needsNewAnchor(nowMs: Long): Boolean {
        if (lastWalkingMs >= 0L && nowMs - lastWalkingMs < 1000L) return true
        val result = reanchor
        reanchor = false
        return result
    }

    public fun distanceThreshold(accuracy: Double, minimum: Double): Double =
        router.distanceThreshold(accuracy, minimum)

    public fun trackAvailable(nowMs: Long): Boolean = router.trackFresh(nowMs)

    public fun canDisplaySpeed(nowMs: Long): Boolean {
        val walking = lastWalkingMs >= 0L && nowMs >= lastWalkingMs &&
            nowMs - lastWalkingMs <= SPEED_TTL_MS &&
            (core.isStationary() || gait.walkingSpeedMps(nowMs) != null)
        return walking || router.hasIndependentSpeed(nowMs)
    }

    private companion object {
        private const val SPEED_TTL_MS = 8000L
    }
}
