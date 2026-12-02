package com.robining.games.location.policy

import kotlin.math.abs
import kotlin.math.sqrt

/** Field view used by [FixSupplementPolicy] to backfill missing motion/altitude fields on native fixes. */
public data class FixSupplementFields(
    public val latitude: Double,
    public val longitude: Double,
    public val accuracyMeters: Float?,
    public val speedMetersPerSecond: Float?,
    public val speedAccuracyMetersPerSecond: Float?,
    public val altitudeMeters: Double?,
    public val elapsedRealtimeMs: Long,
    public val verticalAccuracyMeters: Float? = null,
)

/**
 * Rules for supplementing a primary native GNSS fix with a secondary fused fix:
 * - Never overwrites an already present native Doppler speed or altitude;
 * - Adopts fused speed only when timestamps match within [MAX_PAIRING_GAP_MS] and
 *   spatial separation lies within the 3σ combined horizontal uncertainty envelope.
 */
public object FixSupplementPolicy {
    public const val MAX_PAIRING_GAP_MS: Long = 1_000L
    private const val UNCERTAINTY_SIGMAS = 3.0
    private const val UNKNOWN_ACCURACY_METERS = 12.0

    public fun merge(
        native: FixSupplementFields,
        fused: FixSupplementFields?,
    ): FixSupplementFields {
        val withAltitude = native.copy(
            altitudeMeters = native.altitudeMeters ?: fused?.altitudeMeters,
            verticalAccuracyMeters = native.verticalAccuracyMeters ?: fused?.verticalAccuracyMeters,
        )
        if (native.speedMetersPerSecond != null || fused == null) return withAltitude
        if (abs(native.elapsedRealtimeMs - fused.elapsedRealtimeMs) > MAX_PAIRING_GAP_MS) {
            return withAltitude
        }
        if (distanceMeters(native, fused) > uncertainty(native.accuracyMeters, fused.accuracyMeters)) {
            return withAltitude
        }
        return withAltitude.copy(
            speedMetersPerSecond = fused.speedMetersPerSecond,
            speedAccuracyMetersPerSecond = fused.speedAccuracyMetersPerSecond,
        )
    }

    private fun uncertainty(first: Float?, second: Float?): Double {
        val a = first?.takeIf { it.isFinite() && it > 0f }?.toDouble() ?: UNKNOWN_ACCURACY_METERS
        val b = second?.takeIf { it.isFinite() && it > 0f }?.toDouble() ?: UNKNOWN_ACCURACY_METERS
        return UNCERTAINTY_SIGMAS * sqrt(a * a + b * b)
    }

    private fun distanceMeters(first: FixSupplementFields, second: FixSupplementFields): Double =
        LocationGeoMath.distanceMeters(first.latitude, first.longitude, second.latitude, second.longitude)
}
