package com.robining.games.mapboxmap

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.os.Looper
import android.util.Log
import com.mapbox.common.Cancelable
import com.mapbox.common.TelemetryLocationProvider
import com.mapbox.common.TelemetryUtils
import com.mapbox.common.location.DeviceLocationProvider
import com.mapbox.common.location.GetLocationCallback
import com.mapbox.common.location.LocationObserver

/** Host-configurable options for the Mapbox map provider. */
object MapboxConfig {
    /**
     * When `true` (default), [MapRuntime.initialize] disables Mapbox telemetry event
     * collection and replaces the telemetry location provider with a no-op implementation.
     * Set to `false` before `MapRuntime.initialize(context)` to keep Mapbox defaults.
     */
    @Volatile
    var disableTelemetry: Boolean = true
}

/** Map provider bootstrap kept out of the application module. */
internal object MapboxRuntime {
    @SuppressLint("RestrictedApi")
    fun initialize(context: Context) {
        val appContext = context.applicationContext
        runCatching {
            val initializer = androidx.startup.AppInitializer.getInstance(appContext)
            initializer.initializeComponent(com.mapbox.common.MapboxSDKCommonInitializer::class.java)
            initializer.initializeComponent(com.mapbox.maps.loader.MapboxMapsInitializer::class.java)
        }.onFailure {
            Log.w(TAG, "Mapbox startup initializer skipped", it)
        }
        if (!MapboxConfig.disableTelemetry) {
            Log.i(TAG, "Map telemetry kept at Mapbox default by host configuration")
            return
        }
        runCatching {
            TelemetryLocationProvider.setDeviceLocationProvider(NoOpTelemetryLocationProvider)
            TelemetryUtils.setEventsCollectionState(false, null)
        }.onSuccess {
            Log.i(TAG, "Map telemetry collection disabled")
        }.onFailure {
            Log.e(TAG, "Unable to disable map telemetry collection", it)
        }
    }

    private const val TAG = "MapModule"

    private object NoOpTelemetryLocationProvider : DeviceLocationProvider {
        override fun addLocationObserver(observer: LocationObserver) = Unit
        override fun addLocationObserver(observer: LocationObserver, looper: Looper) = Unit
        override fun removeLocationObserver(observer: LocationObserver) = Unit
        override fun getLastLocation(callback: GetLocationCallback): Cancelable = Cancelable { }
        override fun requestLocationUpdates(pendingIntent: PendingIntent) = Unit
        override fun removeLocationUpdates(pendingIntent: PendingIntent) = Unit
        override fun getName(): String = "disabled-map-telemetry-location"
    }
}
