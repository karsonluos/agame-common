package com.robining.games.location.policy

import com.robining.games.trajectory.geom.GeoMath

/**
 * Platform-neutral location fix descriptor used by [LocationFixPolicy] so arbitration
 * rules can be tested cleanly on the JVM without Android framework stubs.
 */
public data class LocationFix(
    public val latitude: Double,
    public val longitude: Double,
    public val accuracyMeters: Float,
    public val timestampMs: Long,
    public val fromGps: Boolean,
    public val elapsedRealtimeMillis: Long? = null,
)

/**
 * Arbitration policy for incoming location callbacks:
 * - Rejects stale cached fixes older than [MAX_ACCEPT_AGE_MS];
 * - Rejects out-of-order fixes using monotonic [LocationFix.elapsedRealtimeMillis] when available;
 * - Prevents coarse non-GPS fixes from overriding a fresh trusted GPS fix;
 * - Suppresses stationary sub-second duplicate jitter callbacks.
 */
public object LocationFixPolicy {
    public const val MAX_ACCEPT_AGE_MS: Long = 60_000L
    public const val GPS_TRUST_WINDOW_MS: Long = 20_000L
    public const val GPS_ACCURACY_CEILING_METERS: Float = 100f
    private const val REPEAT_WINDOW_MS = 800L
    private const val REPEAT_DISTANCE_METERS = 0.5

    public fun shouldAccept(
        candidate: LocationFix,
        previous: LocationFix?,
        nowMs: Long,
        nowElapsedMillis: Long? = null,
    ): Boolean {
        fun age(fix: LocationFix): Long = if (nowElapsedMillis != null && fix.elapsedRealtimeMillis != null) {
            nowElapsedMillis - fix.elapsedRealtimeMillis
        } else {
            nowMs - fix.timestampMs
        }
        if (age(candidate) !in 0L..MAX_ACCEPT_AGE_MS) return false
        val before = previous ?: return true
        val interval = if (candidate.elapsedRealtimeMillis != null && before.elapsedRealtimeMillis != null) {
            candidate.elapsedRealtimeMillis - before.elapsedRealtimeMillis
        } else {
            candidate.timestampMs - before.timestampMs
        }
        if (interval < 0L) return false

        val candidateAccuracy = candidate.accuracyMeters
            .takeIf { it.isFinite() && it > 0f } ?: Float.MAX_VALUE
        val previousAccuracy = before.accuracyMeters
            .takeIf { it.isFinite() && it > 0f } ?: Float.MAX_VALUE

        if (!candidate.fromGps && before.fromGps) {
            val previousAge = age(before)
            val gpsStillTrusted = previousAge in 0L..GPS_TRUST_WINDOW_MS &&
                before.accuracyMeters.isFinite() &&
                before.accuracyMeters in 0f..GPS_ACCURACY_CEILING_METERS
            if (gpsStillTrusted && candidateAccuracy > previousAccuracy) return false
        }

        if (interval < REPEAT_WINDOW_MS &&
            distanceMeters(candidate, before) < REPEAT_DISTANCE_METERS
        ) {
            return false
        }
        return true
    }

    private fun distanceMeters(a: LocationFix, b: LocationFix): Double =
        GeoMath.distanceMeters(a.latitude, a.longitude, b.latitude, b.longitude)
}
