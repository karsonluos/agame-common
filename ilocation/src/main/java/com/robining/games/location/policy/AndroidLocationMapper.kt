package com.robining.games.location.policy

import android.location.Location
import android.location.LocationManager
import android.os.Build
import android.os.SystemClock
import com.robining.games.location.api.LocationSample
import kotlin.math.abs

/**
 * Converts Android [Location] objects into validated [LocationSample] and [LocationFix] models
 * with wall-clock skew protection and monotonic clock fallback.
 */
public object AndroidLocationMapper {
    /** Sentinel provider tag assigned strictly to Play Services Fused callbacks (never vendor LocationManager fused). */
    public const val PLAY_SERVICES_FUSED_PROVIDER: String = "agame.play_services_fused"
    private const val MAX_FIX_CLOCK_SKEW_MILLIS = 5 * 60 * 1_000L

    public fun sampleElapsedRealtimeNanos(
        sourceNanos: Long?,
        timestampMillis: Long,
        nowNanos: Long,
        nowUtcMillis: Long,
    ): Long = sourceNanos?.takeIf { it > 0L }
        ?: (
            nowNanos -
                (nowUtcMillis - timestampMillis)
                    .coerceIn(0L, nowNanos / 1_000_000L) * 1_000_000L
            )

    public fun isPreciseProvider(provider: String?): Boolean =
        provider == LocationManager.GPS_PROVIDER || provider == PLAY_SERVICES_FUSED_PROVIDER

    public fun toLocationSample(
        location: Location,
        providerOverride: String? = null,
        nowNanos: Long = SystemClock.elapsedRealtimeNanos(),
        nowUtcMillis: Long = System.currentTimeMillis(),
    ): LocationSample {
        val provider = providerOverride ?: location.provider
        val fixTime = location.time.takeIf { it > 0L && abs(it - nowUtcMillis) <= MAX_FIX_CLOCK_SKEW_MILLIS }
            ?: nowUtcMillis
        val speedAccuracy = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            location.hasSpeedAccuracy() &&
            location.speedAccuracyMetersPerSecond.isFinite() &&
            location.speedAccuracyMetersPerSecond >= 0f
        ) {
            location.speedAccuracyMetersPerSecond
        } else {
            null
        }
        val courseAccuracy = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            location.hasBearingAccuracy() &&
            location.bearingAccuracyDegrees.isFinite() &&
            location.bearingAccuracyDegrees >= 0f
        ) {
            location.bearingAccuracyDegrees
        } else {
            null
        }
        val verticalAccuracy = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            location.hasVerticalAccuracy() &&
            location.verticalAccuracyMeters.isFinite() &&
            location.verticalAccuracyMeters >= 0f
        ) {
            location.verticalAccuracyMeters
        } else {
            null
        }
        val isMockLocation = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            location.isMock
        } else {
            @Suppress("DEPRECATION")
            location.isFromMockProvider
        }
        return LocationSample(
            latitude = location.latitude,
            longitude = location.longitude,
            altitudeMeters = location.altitude.takeIf { location.hasAltitude() && it.isFinite() },
            accuracyMeters = location.accuracy.takeIf { location.hasAccuracy() && it.isFinite() && it >= 0f },
            recordedAtMillis = fixTime,
            elapsedRealtimeNanos = sampleElapsedRealtimeNanos(
                sourceNanos = location.elapsedRealtimeNanos.takeIf { it > 0L },
                timestampMillis = fixTime,
                nowNanos = nowNanos,
                nowUtcMillis = nowUtcMillis,
            ),
            speedMetersPerSecond = location.speed.takeIf { location.hasSpeed() && it.isFinite() && it >= 0f },
            speedAccuracyMetersPerSecond = speedAccuracy,
            bearingDegrees = location.bearing.takeIf { location.hasBearing() && it.isFinite() }?.toDouble(),
            courseAccuracyDegrees = courseAccuracy,
            isPreciseSource = isPreciseProvider(provider),
            providerName = provider,
            isMock = isMockLocation,
            verticalAccuracyMeters = verticalAccuracy,
        )
    }

    public fun toLocationFix(
        location: Location,
        nowUtcMillis: Long = System.currentTimeMillis(),
    ): LocationFix = LocationFix(
        latitude = location.latitude,
        longitude = location.longitude,
        accuracyMeters = if (location.hasAccuracy() && location.accuracy.isFinite() && location.accuracy > 0f) {
            location.accuracy
        } else {
            Float.NaN
        },
        timestampMs = location.time.takeIf { it > 0L } ?: nowUtcMillis,
        fromGps = location.provider == LocationManager.GPS_PROVIDER,
        elapsedRealtimeMillis = location.elapsedRealtimeNanos.takeIf { it > 0L }?.div(1_000_000L),
    )

    public fun toSupplementFields(
        location: Location,
        nowNanos: Long = SystemClock.elapsedRealtimeNanos(),
        nowUtcMillis: Long = System.currentTimeMillis(),
    ): FixSupplementFields {
        val fixTime = location.time.takeIf { it > 0L && abs(it - nowUtcMillis) <= MAX_FIX_CLOCK_SKEW_MILLIS }
            ?: nowUtcMillis
        val elapsedNanos = sampleElapsedRealtimeNanos(
            sourceNanos = location.elapsedRealtimeNanos.takeIf { it > 0L },
            timestampMillis = fixTime,
            nowNanos = nowNanos,
            nowUtcMillis = nowUtcMillis,
        )
        return FixSupplementFields(
            latitude = location.latitude,
            longitude = location.longitude,
            accuracyMeters = location.accuracy.takeIf { location.hasAccuracy() && it.isFinite() && it > 0f },
            speedMetersPerSecond = location.speed.takeIf { location.hasSpeed() && it.isFinite() && it >= 0f },
            speedAccuracyMetersPerSecond = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                location.hasSpeedAccuracy() &&
                location.speedAccuracyMetersPerSecond.isFinite() &&
                location.speedAccuracyMetersPerSecond >= 0f
            ) {
                location.speedAccuracyMetersPerSecond
            } else {
                null
            },
            altitudeMeters = location.altitude.takeIf { location.hasAltitude() && it.isFinite() },
            elapsedRealtimeMs = elapsedNanos / 1_000_000L,
            verticalAccuracyMeters = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                location.hasVerticalAccuracy() &&
                location.verticalAccuracyMeters.isFinite() &&
                location.verticalAccuracyMeters >= 0f
            ) {
                location.verticalAccuracyMeters
            } else {
                null
            },
        )
    }
}
