package com.robining.games.trajectory.speed

import kotlin.math.max

public enum class LocationTier {
    PRECISE,
    NORMAL,
    WEAK,
    COARSE,
    APPROXIMATE,
    UNUSABLE,
}

public data class RoutedMapFix(
    public val latitude: Double,
    public val longitude: Double,
    public val accuracy: Double,
    public val measuredMs: Long,
    public val isNetwork: Boolean,
)

public data class FixRouteDecision(
    public val acceptTrack: Boolean,
    public val independentGnssSpeed: Boolean,
    public val allowPositionDiffSpeed: Boolean,
    public val mapUpdated: Boolean,
)

/**
 * Tiered location quality router separating map display fixes, track/distance fixes,
 * and coarse high-confidence independent GNSS Doppler speed fixes.
 */
public class LocationTierRouter {
    private var mapFix: RoutedMapFix? = null
    private var lastCoarseMs: Long = -1L
    private var lastTrackMs: Long = -1L
    private var lastIndependentSpeedMs: Long = -1L

    public fun reset() {
        mapFix = null
        lastCoarseMs = -1L
        lastTrackMs = -1L
        lastIndependentSpeedMs = -1L
    }

    public fun currentMapFix(nowMs: Long): RoutedMapFix? {
        val current = mapFix ?: return null
        return if (nowMs - current.measuredMs > MAP_TTL_MS) null else current
    }

    public fun acceptTrack(point: RoutedMapFix, nowMs: Long): Boolean {
        lastTrackMs = point.measuredMs
        return updateMap(point, nowMs)
    }

    public fun route(
        point: RoutedMapFix,
        network: Boolean,
        speedMps: Double,
        speedAccuracyMps: Double,
        nowMs: Long,
    ): FixRouteDecision {
        val tier = classify(point.accuracy)
        if (tier == LocationTier.UNUSABLE || point.measuredMs < 0L ||
            point.measuredMs > nowMs || nowMs - point.measuredMs >= 15_000L
        ) {
            return FixRouteDecision(
                acceptTrack = false,
                independentGnssSpeed = false,
                allowPositionDiffSpeed = false,
                mapUpdated = false,
            )
        }
        if (!network && tier.ordinal <= LocationTier.WEAK.ordinal) {
            return FixRouteDecision(
                acceptTrack = true,
                independentGnssSpeed = false,
                allowPositionDiffSpeed = tier.ordinal <= LocationTier.NORMAL.ordinal,
                mapUpdated = false,
            )
        }
        if (point.measuredMs <= lastCoarseMs) {
            return FixRouteDecision(
                acceptTrack = false,
                independentGnssSpeed = false,
                allowPositionDiffSpeed = false,
                mapUpdated = false,
            )
        }
        lastCoarseMs = point.measuredMs
        val mapUpdated = updateMap(point, nowMs)
        val independentSpeed = !network && tier == LocationTier.COARSE &&
            speedMps.isFinite() && speedMps in 0.0..150.0 &&
            speedAccuracyMps.isFinite() && speedAccuracyMps > 0.0 && speedAccuracyMps <= 1.0 &&
            nowMs - point.measuredMs <= 2000L
        if (independentSpeed) {
            lastIndependentSpeedMs = point.measuredMs
        }
        return FixRouteDecision(
            acceptTrack = false,
            independentGnssSpeed = independentSpeed,
            allowPositionDiffSpeed = false,
            mapUpdated = mapUpdated,
        )
    }

    public fun distanceThreshold(accuracy: Double, baseMinimum: Double): Double {
        if (accuracy <= 10.0) return baseMinimum
        return max(baseMinimum, accuracy * (if (accuracy <= 30.0) 0.5 else 0.8))
    }

    public fun trackFresh(nowMs: Long): Boolean =
        lastTrackMs >= 0L && (lastCoarseMs <= lastTrackMs || nowMs - lastTrackMs < 15_000L)

    public fun hasIndependentSpeed(nowMs: Long): Boolean =
        lastIndependentSpeedMs >= 0L && nowMs >= lastIndependentSpeedMs &&
            nowMs - lastIndependentSpeedMs <= SPEED_TTL_MS

    public fun lastTrackTime(): Long = lastTrackMs

    public fun lastIndependentSpeedTime(): Long = lastIndependentSpeedMs

    private fun updateMap(point: RoutedMapFix, nowMs: Long): Boolean {
        val current = currentMapFix(nowMs)
        val tier = classify(point.accuracy)
        if (tier == LocationTier.UNUSABLE || point.measuredMs > nowMs ||
            (current != null && point.measuredMs <= current.measuredMs)
        ) {
            return false
        }
        if (current == null || tier.ordinal <= classify(current.accuracy).ordinal ||
            nowMs - current.measuredMs > DOWNGRADE_HOLD_MS
        ) {
            mapFix = point
            return true
        }
        return false
    }

    public companion object {
        private const val MAP_TTL_MS = 30_000L
        private const val DOWNGRADE_HOLD_MS = 5_000L
        private const val SPEED_TTL_MS = 8_000L

        public fun classify(accuracy: Double): LocationTier {
            if (!accuracy.isFinite() || accuracy < 0.0 || accuracy > 1000.0) {
                return LocationTier.UNUSABLE
            }
            return when {
                accuracy <= 10.0 -> LocationTier.PRECISE
                accuracy <= 30.0 -> LocationTier.NORMAL
                accuracy <= 50.0 -> LocationTier.WEAK
                accuracy <= 200.0 -> LocationTier.COARSE
                else -> LocationTier.APPROXIMATE
            }
        }
    }
}
