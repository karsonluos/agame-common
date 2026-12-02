package com.robining.games.location.api

/** Power vs. accuracy trade-off requested from a [LocationProvider]. */
public enum class LocationPriority {
    HIGH_ACCURACY,
    BALANCED_POWER,
    LOW_POWER,
}

/**
 * Provider-neutral configuration for starting location updates.
 * Bearing/compass sensor updates are disabled by default so callers that only need
 * coordinates (such as one-shot lookups or weather) avoid unnecessary sensor drain.
 */
public data class LocationRequestOptions(
    public val priority: LocationPriority = LocationPriority.HIGH_ACCURACY,
    public val intervalMillis: Long = 1_000L,
    public val minUpdateIntervalMillis: Long = 500L,
    public val enableBearingUpdates: Boolean = false,
    /** Enables barometer-calibrated altitude (or rate-clamped GNSS EMA when no barometer exists) and pressureKpa output. */
    public val enableBarometerAltitude: Boolean = false,
    /** When set (e.g. `1.0f`), prefers GNSS course-over-ground over compass bearing whenever speed >= threshold (m/s). */
    public val preferCourseBearingMinSpeedMps: Float? = null,
) {
    init {
        require(intervalMillis > 0L) { "intervalMillis must be positive, was $intervalMillis" }
        require(minUpdateIntervalMillis > 0L) { "minUpdateIntervalMillis must be positive, was $minUpdateIntervalMillis" }
        preferCourseBearingMinSpeedMps?.let {
            require(it.isFinite() && it >= 0f) { "preferCourseBearingMinSpeedMps must be non-negative and finite, was $it" }
        }
    }
}

/** Structured error categories reported through [LocationProvider.Listener.onError]. */
public enum class LocationErrorCode {
    PERMISSION_DENIED,
    PRIVACY_NOT_AGREED,
    LOCATION_DISABLED,
    PROVIDER_UNAVAILABLE,
    SDK_ERROR,
}

/** Vendor-neutral location source used by application features. */
public interface LocationProvider {
    public val id: String
    public val displayName: String

    /** Returns true only when a device location subscription was requested. */
    public fun start(
        listener: Listener,
        options: LocationRequestOptions = LocationRequestOptions(),
    ): Boolean

    public fun stop()

    public interface Listener {
        public fun onLocation(sample: LocationSample)
        public fun onBearing(degrees: Double): Unit = Unit
        public fun onError(
            code: LocationErrorCode,
            message: String,
            cause: Throwable? = null,
        )
    }
}

/**
 * SDK-neutral location sample in the WGS-84 datum.
 * Adapters whose underlying SDKs report another datum (for example GCJ-02 in mainland China)
 * convert to WGS-84 at the adapter boundary.
 */
public data class LocationSample(
    public val latitude: Double,
    public val longitude: Double,
    public val altitudeMeters: Double?,
    public val accuracyMeters: Float?,
    public val recordedAtMillis: Long,
    public val elapsedRealtimeNanos: Long,
    public val speedMetersPerSecond: Float?,
    public val speedAccuracyMetersPerSecond: Float?,
    public val bearingDegrees: Double? = null,
    public val courseAccuracyDegrees: Float? = null,
    public val isPreciseSource: Boolean = false,
    public val providerName: String? = null,
    public val isMock: Boolean = false,
    public val verticalAccuracyMeters: Float? = null,
    public val pressureKpa: Float? = null,
    public val rawAltitudeMeters: Double? = null,
)
