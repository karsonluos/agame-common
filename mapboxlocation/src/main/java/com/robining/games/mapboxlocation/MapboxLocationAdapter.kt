package com.robining.games.mapboxlocation

import android.content.Context
import com.robining.games.location.LocationAdapter
import com.robining.games.location.api.LocationDiagnosticSnapshot
import com.robining.games.location.api.LocationDiagnostics
import com.robining.games.location.api.LocationProvider
import com.robining.games.mapboxlocation.hybrid.MapboxHybridLocationProvider

/**
 * Optional SPI [LocationAdapter] combining Mapbox Common SDK's native Android provider
 * (`DeviceLocationProviderType.ANDROID`, falling back to Android `LocationManager`) with
 * Google Play Services Fused for field supplementation and outage fallback.
 */
public class MapboxLocationAdapter : LocationAdapter {
    override val id: String = ID

    override fun createProvider(context: Context): LocationProvider =
        MapboxHybridLocationProvider(context)

    override fun createDiagnostics(
        context: Context,
        onSnapshot: (LocationDiagnosticSnapshot) -> Unit,
    ): LocationDiagnostics? = null

    public companion object {
        public const val ID: String = "mapbox-android-fused-hybrid"
    }
}
