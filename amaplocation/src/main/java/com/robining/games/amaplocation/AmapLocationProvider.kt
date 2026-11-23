package com.robining.games.amaplocation

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.os.SystemClock
import com.amap.api.location.AMapLocation
import com.amap.api.location.AMapLocationClient
import com.amap.api.location.AMapLocationClientOption
import com.robining.games.location.api.LastLocationStore
import com.robining.games.location.api.LocationErrorCode
import com.robining.games.location.api.LocationPriority
import com.robining.games.location.api.LocationProvider
import com.robining.games.location.api.LocationRequestOptions
import com.robining.games.location.api.LocationSample
import com.robining.games.location.api.LocationTraceLog
import com.robining.games.location.policy.AndroidLocationMapper
import kotlin.math.abs

class AmapLocationProvider(context: Context) : LocationProvider {
    private val appContext = context.applicationContext
    private var client: AMapLocationClient? = null
    private var listener: LocationProvider.Listener? = null
    private var activeOptions: LocationRequestOptions = LocationRequestOptions()

    override val id: String = AmapLocationAdapter.ID
    override val displayName: String = "AMap Location"

    @SuppressLint("MissingPermission")
    override fun start(
        listener: LocationProvider.Listener,
        options: LocationRequestOptions,
    ): Boolean {
        if (client != null) return true
        if (!AmapLocationPrivacy.isConsentGranted) {
            listener.onError(
                code = LocationErrorCode.PRIVACY_NOT_AGREED,
                message = "AMap location privacy consent has not been granted",
            )
            return false
        }
        val fine = appContext.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = appContext.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!fine && !coarse) {
            listener.onError(
                code = LocationErrorCode.PERMISSION_DENIED,
                message = "Location permission is not granted",
            )
            return false
        }
        this.listener = listener
        this.activeOptions = options
        return runCatching {
            val mode = when (options.priority) {
                LocationPriority.HIGH_ACCURACY -> AMapLocationClientOption.AMapLocationMode.Hight_Accuracy
                LocationPriority.BALANCED_POWER,
                LocationPriority.LOW_POWER -> AMapLocationClientOption.AMapLocationMode.Battery_Saving
            }
            AMapLocationClient(appContext).also { locationClient ->
                locationClient.setLocationOption(
                    AMapLocationClientOption().apply {
                        locationMode = mode
                        interval = options.intervalMillis
                        isOnceLocation = false
                        isNeedAddress = false
                        isLocationCacheEnable = false
                    },
                )
                locationClient.setLocationListener(::onLocation)
                locationClient.startLocation()
                client = locationClient
            }
            LocationTraceLog.info(
                appContext,
                "amap START priority=${options.priority} interval=${options.intervalMillis} bearing=${options.enableBearingUpdates}",
            )
            true
        }.getOrElse { error ->
            this.listener = null
            listener.onError(
                code = LocationErrorCode.SDK_ERROR,
                message = "AMap location failed to start: ${error.message}",
                cause = error,
            )
            false
        }
    }

    override fun stop() {
        client?.let { locationClient ->
            locationClient.stopLocation()
            locationClient.onDestroy()
        }
        client = null
        listener = null
        LocationTraceLog.info(appContext, "amap STOP")
    }

    private fun onLocation(location: AMapLocation?) {
        val value = location ?: return
        if (value.errorCode != AMapLocation.LOCATION_SUCCESS) {
            val message = "AMap location error ${value.errorCode}: ${value.errorInfo}"
            LocationTraceLog.warn(appContext, message)
            listener?.onError(LocationErrorCode.SDK_ERROR, message)
            return
        }
        if (!value.latitude.isFinite() || !value.longitude.isFinite() ||
            value.latitude !in -90.0..90.0 || value.longitude !in -180.0..180.0
        ) {
            return
        }
        // AMap returns GCJ-02 in mainland China. Convert only when coordType is not already WGS-84.
        val coordinate = if (value.coordType == AMapLocation.COORD_TYPE_WGS84) {
            value.latitude to value.longitude
        } else {
            AmapLocationCoordinateTransform.gcj02ToWgs84(value.latitude, value.longitude)
        }
        val nowUtcMillis = System.currentTimeMillis()
        val nowNanos = SystemClock.elapsedRealtimeNanos()
        val recordedAtMillis = value.time
            .takeIf { it > 0L && abs(it - nowUtcMillis) <= 5 * 60 * 1_000L }
            ?: nowUtcMillis
        val elapsedNanos = AndroidLocationMapper.sampleElapsedRealtimeNanos(
            sourceNanos = null,
            timestampMillis = recordedAtMillis,
            nowNanos = nowNanos,
            nowUtcMillis = nowUtcMillis,
        )
        val bearing = value.takeIf { it.hasBearing() && it.bearing.isFinite() }?.bearing?.toDouble()
        val sample = LocationSample(
            latitude = coordinate.first,
            longitude = coordinate.second,
            altitudeMeters = value.takeIf { it.hasAltitude() && it.altitude.isFinite() }?.altitude,
            accuracyMeters = value.takeIf { it.hasAccuracy() && it.accuracy.isFinite() && it.accuracy >= 0f }?.accuracy,
            recordedAtMillis = recordedAtMillis,
            elapsedRealtimeNanos = elapsedNanos,
            speedMetersPerSecond = value.takeIf { it.hasSpeed() && it.speed.isFinite() && it.speed >= 0f }?.speed,
            speedAccuracyMetersPerSecond = null,
            bearingDegrees = bearing,
            isPreciseSource = value.locationType == AMapLocation.LOCATION_TYPE_GPS,
            providerName = "amap:${value.locationType}",
        )
        LastLocationStore.save(appContext, sample.latitude, sample.longitude, sample.recordedAtMillis)
        LocationTraceLog.info(
            appContext,
            "amap SELECT type=${value.locationType} lat=${sample.latitude} lng=${sample.longitude} accuracy=${sample.accuracyMeters}",
        )
        listener?.onLocation(sample)
        if (activeOptions.enableBearingUpdates && bearing != null) {
            listener?.onBearing(bearing)
        }
    }
}
