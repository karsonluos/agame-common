package com.robining.games.location.api

public data class DiagnosticLocation(
    public val provider: String,
    public val latitude: Double,
    public val longitude: Double,
    public val accuracyMeters: Float?,
    public val altitudeMeters: Double?,
    public val verticalAccuracyMeters: Float?,
    public val ageMillis: Long,
)

/** Fields are intentionally provider-neutral so any adapter can report its own diagnostics. */
public data class LocationDiagnosticSnapshot(
    public val sessionId: String = "--",
    public val running: Boolean = false,
    public val providerStatus: String = "--",
    public val providerPackage: String = "--",
    public val permissions: String = "--",
    public val systemLocation: String = "--",
    public val requestSettings: String = "--",
    public val registration: String = "--",
    public val availability: String = "--",
    public val updateCount: Int = 0,
    public val startedAtUptimeMillis: Long? = null,
    public val locationMode: String = "--",
    public val liveLocation: DiagnosticLocation? = null,
    public val currentLocation: DiagnosticLocation? = null,
    public val lastLocation: DiagnosticLocation? = null,
    public val nativeGpsLocation: DiagnosticLocation? = null,
    public val nativeNetworkLocation: DiagnosticLocation? = null,
    public val satelliteStatus: String = "--",
    public val events: List<String> = emptyList(),
)

public interface LocationDiagnostics {
    public fun start()
    public fun stop()
    public fun logPath(): String
}
