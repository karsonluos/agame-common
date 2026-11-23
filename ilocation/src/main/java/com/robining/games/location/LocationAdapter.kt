package com.robining.games.location

import android.content.Context
import com.robining.games.location.api.LocationDiagnosticSnapshot
import com.robining.games.location.api.LocationDiagnostics
import com.robining.games.location.api.LocationProvider

/** Implemented by a concrete location-source module and discovered at runtime. */
public interface LocationAdapter {
    public val id: String

    /**
     * Reports host-owned user privacy compliance state to the underlying location SDK.
     * Providers that require explicit privacy consent (such as AMap) must not fabricate
     * consent internally and should rely on this call.
     */
    public fun updatePrivacyConsent(
        context: Context,
        privacyShown: Boolean,
        privacyAgreed: Boolean,
    ): Unit = Unit

    public fun createProvider(context: Context): LocationProvider

    public fun createDiagnostics(
        context: Context,
        onSnapshot: (LocationDiagnosticSnapshot) -> Unit,
    ): LocationDiagnostics?

    /**
     * Optional provider-specific reverse geocoding (inputs are WGS-84).
     * Returning `null` falls back to Android's system [android.location.Geocoder].
     */
    public suspend fun reverseGeocode(
        context: Context,
        latitude: Double,
        longitude: Double,
    ): String? = null
}
