package com.robining.games.mapboxlocation.hybrid

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Surface
import android.view.WindowManager
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.mapbox.common.location.AccuracyLevel
import com.mapbox.common.location.DeviceLocationProvider
import com.mapbox.common.location.DeviceLocationProviderType
import com.mapbox.common.location.IntervalSettings
import com.mapbox.common.location.Location as MapboxLocation
import com.mapbox.common.location.LocationObserver
import com.mapbox.common.location.LocationProviderRequest
import com.mapbox.common.location.LocationServiceFactory
import com.robining.games.location.api.LastLocationStore
import com.robining.games.location.api.LocationErrorCode
import com.robining.games.location.api.LocationPriority
import com.robining.games.location.api.LocationProvider
import com.robining.games.location.api.LocationRequestOptions
import com.robining.games.location.api.LocationTraceLog
import com.robining.games.location.policy.AndroidLocationMapper
import com.robining.games.location.policy.FixSupplementFields
import com.robining.games.location.policy.FixSupplementPolicy
import com.robining.games.location.policy.LocationFix
import com.robining.games.location.policy.LocationFixPolicy
import com.robining.games.mapboxlocation.MapboxLocationAdapter
import com.robining.games.mapboxlocation.R

/**
 * Hybrid location provider:
 * - Primary source in [LocationPriority.HIGH_ACCURACY]: Mapbox Common SDK's native Android
 *   provider ([DeviceLocationProviderType.ANDROID]), falling back to Android [LocationManager]
 *   (`GPS_PROVIDER` / `NETWORK_PROVIDER`) if Mapbox provider creation fails.
 * - Secondary source: Google Play Services Fused runs at a 5 s supplement cadence to backfill
 *   missing altitude, vertical accuracy, and speed via [FixSupplementPolicy], promoting to
 *   primary cadence when the native source is silent for >= 10 s and yielding immediately on resume.
 * - Barometer-calibrated altitude and speed-gated heading fusion are applied uniformly by
 *   [com.robining.games.location.LocationModule] when enabled in [LocationRequestOptions].
 */
public class MapboxHybridLocationProvider(context: Context) :
    LocationProvider,
    LocationListener,
    SensorEventListener {

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val playServicesAvailable: Boolean by lazy {
        runCatching {
            GoogleApiAvailability.getInstance()
                .isGooglePlayServicesAvailable(appContext) == ConnectionResult.SUCCESS
        }.getOrDefault(false)
    }
    private val fusedClient by lazy { LocationServices.getFusedLocationProviderClient(appContext) }
    private val locationManager: LocationManager? = appContext.getSystemService(LocationManager::class.java)
    private val sensorManager: SensorManager? = appContext.getSystemService(SensorManager::class.java)
    private val windowManager: WindowManager? = appContext.getSystemService(WindowManager::class.java)

    private var nativeMapboxProvider: DeviceLocationProvider? = null
    private var mapboxNativeActive = false
    private val registeredFallbackNativeProviders = linkedSetOf<String>()
    private var listener: LocationProvider.Listener? = null
    private var activeOptions: LocationRequestOptions = LocationRequestOptions()
    private var listening = false
    private var finePermissionGranted = false
    private var fusedRequested = false
    private var registeredFusedIntervalMs = 0L
    private var latestFused: Location? = null
    private var latestFusedElapsedMs = 0L
    private var startedAtElapsedMillis = 0L
    private var lastNativeAtElapsedMillis = 0L
    private var lastPublishedFix: LocationFix? = null

    override val id: String = MapboxLocationAdapter.ID
    override val displayName: String = appContext.getString(R.string.mapbox_location_provider_name)

    private val mapboxObserver = object : LocationObserver {
        override fun onLocationUpdateReceived(locations: List<MapboxLocation>) {
            locations.forEach { native ->
                mainHandler.post {
                    if (!listening) return@post
                    val nowElapsedMs = SystemClock.elapsedRealtime()
                    val nowNanos = SystemClock.elapsedRealtimeNanos()
                    val nowUtcMs = System.currentTimeMillis()
                    val fixNanos = AndroidLocationMapper.sampleElapsedRealtimeNanos(
                        sourceNanos = native.monotonicTimestamp?.takeIf { it > 0L },
                        timestampMillis = native.timestamp.takeIf { it > 0L } ?: nowUtcMs,
                        nowNanos = nowNanos,
                        nowUtcMillis = nowUtcMs,
                    )
                    val ageMs = ((nowNanos - fixNanos).coerceAtLeast(0L)) / 1_000_000L
                    if (ageMs > MAX_ACCEPTED_LOCATION_AGE_MILLIS) return@post

                    lastNativeAtElapsedMillis = nowElapsedMs
                    if (activeOptions.priority == LocationPriority.HIGH_ACCURACY &&
                        fusedRequested && registeredFusedIntervalMs != SUPPLEMENT_INTERVAL_MILLIS
                    ) {
                        requestFusedUpdates(activeOptions, SUPPLEMENT_INTERVAL_MILLIS)
                    }

                    val androidLoc = toAndroidLocation(native, fixNanos, nowUtcMs)
                    val supplemented = supplementFromFused(androidLoc, nowElapsedMs)
                    publish(supplemented, MAPBOX_ANDROID_PROVIDER, "mapbox:android")
                }
            }
        }
    }

    private val fusedCallback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            val location = result.lastLocation ?: return
            if (location.ageMillis() > MAX_ACCEPTED_LOCATION_AGE_MILLIS) return
            val now = SystemClock.elapsedRealtime()
            latestFused = location
            latestFusedElapsedMs = now

            if (activeOptions.priority != LocationPriority.HIGH_ACCURACY) {
                publish(location, AndroidLocationMapper.PLAY_SERVICES_FUSED_PROVIDER, "fused")
                return
            }

            if (!hasNativeSource() || nativeSilentForMs(now) >= PROMOTE_FUSED_AFTER_MILLIS) {
                val targetInterval = activeOptions.intervalMillis.coerceAtLeast(MIN_PROMOTED_INTERVAL_MILLIS)
                if (registeredFusedIntervalMs != targetInterval) {
                    requestFusedUpdates(activeOptions, targetInterval)
                }
                if (location.hasAccuracy() && location.accuracy.isFinite() && location.accuracy <= MAX_PROMOTED_FUSED_ACCURACY_METERS) {
                    publish(location, AndroidLocationMapper.PLAY_SERVICES_FUSED_PROVIDER, "fused-promoted")
                }
            } else if (registeredFusedIntervalMs != SUPPLEMENT_INTERVAL_MILLIS) {
                requestFusedUpdates(activeOptions, SUPPLEMENT_INTERVAL_MILLIS)
            }
        }
    }

    @SuppressLint("MissingPermission")
    override fun start(
        listener: LocationProvider.Listener,
        options: LocationRequestOptions,
    ): Boolean {
        if (listening) return true
        this.listener = listener
        this.activeOptions = options
        val fine = appContext.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = appContext.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        finePermissionGranted = fine
        if (!fine && !coarse) {
            listener.onError(
                code = LocationErrorCode.PERMISSION_DENIED,
                message = appContext.getString(R.string.mapbox_location_permission_missing),
            )
            this.listener = null
            return false
        }
        val manager = locationManager
        val locationEnabled = if (manager == null) {
            false
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            manager.isLocationEnabled
        } else {
            runCatching { manager.isProviderEnabled(LocationManager.GPS_PROVIDER) }.getOrDefault(false) ||
                runCatching { manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER) }.getOrDefault(false)
        }
        if (!locationEnabled) {
            listener.onError(
                code = LocationErrorCode.LOCATION_DISABLED,
                message = appContext.getString(R.string.mapbox_location_provider_unavailable),
            )
            this.listener = null
            return false
        }

        resetSession()

        if (options.priority == LocationPriority.HIGH_ACCURACY) {
            startMapboxNative(options)
            if (!mapboxNativeActive) {
                startFallbackLocationManager(fine, options)
            }
        } else {
            startFallbackLocationManager(fine = false, options = options)
        }

        if (playServicesAvailable) {
            val initialFusedInterval = if (options.priority == LocationPriority.HIGH_ACCURACY && hasNativeSource()) {
                SUPPLEMENT_INTERVAL_MILLIS
            } else {
                options.intervalMillis
            }
            requestFusedUpdates(options, initialFusedInterval)
        }

        listening = mapboxNativeActive || registeredFallbackNativeProviders.isNotEmpty() || fusedRequested
        if (!listening) {
            listener.onError(
                code = LocationErrorCode.PROVIDER_UNAVAILABLE,
                message = appContext.getString(R.string.mapbox_location_provider_unavailable),
            )
            this.listener = null
            return false
        }

        if (options.enableBearingUpdates) {
            sensorManager?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)?.let {
                sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_UI)
            }
        }
        LocationTraceLog.info(
            appContext,
            "mapbox-hybrid START priority=${options.priority} mapboxNative=$mapboxNativeActive fallbackNative=$registeredFallbackNativeProviders fused=$fusedRequested",
        )
        return true
    }

    override fun stop() {
        mainHandler.removeCallbacksAndMessages(null)
        nativeMapboxProvider?.removeLocationObserver(mapboxObserver)
        nativeMapboxProvider = null
        mapboxNativeActive = false
        if (fusedRequested) runCatching { fusedClient.removeLocationUpdates(fusedCallback) }
        if (registeredFallbackNativeProviders.isNotEmpty()) {
            runCatching { locationManager?.removeUpdates(this) }
        }
        sensorManager?.unregisterListener(this)
        listening = false
        finePermissionGranted = false
        fusedRequested = false
        registeredFusedIntervalMs = 0L
        registeredFallbackNativeProviders.clear()
        listener = null
        latestFused = null
        latestFusedElapsedMs = 0L
        startedAtElapsedMillis = 0L
        lastNativeAtElapsedMillis = 0L
        lastPublishedFix = null
        LocationTraceLog.info(appContext, "mapbox-hybrid STOP")
    }

    private fun startMapboxNative(options: LocationRequestOptions) {
        val expected = runCatching {
            val service = LocationServiceFactory.getOrCreate()
            service.getDeviceLocationProvider(
                DeviceLocationProviderType.ANDROID,
                LocationProviderRequest.Builder()
                    .accuracy(AccuracyLevel.HIGH)
                    .displacement(0f)
                    .interval(
                        IntervalSettings.Builder()
                            .interval(options.intervalMillis)
                            .minimumInterval(options.minUpdateIntervalMillis.coerceAtMost(options.intervalMillis))
                            .build(),
                    )
                    .build(),
                false,
            )
        }.getOrNull()
        val provider = if (expected != null && expected.isValue) expected.value else null
        if (provider != null) {
            nativeMapboxProvider = provider
            provider.addLocationObserver(mapboxObserver)
            mapboxNativeActive = true
        }
    }

    @SuppressLint("MissingPermission")
    private fun startFallbackLocationManager(fine: Boolean, options: LocationRequestOptions) {
        val mgr = locationManager ?: return
        val desired = buildList {
            if (fine && options.priority == LocationPriority.HIGH_ACCURACY) add(LocationManager.GPS_PROVIDER)
            add(LocationManager.NETWORK_PROVIDER)
        }
        val enabled = runCatching { mgr.getProviders(true).toSet() }.getOrDefault(emptySet())
        val declared = runCatching { mgr.allProviders.toSet() }.getOrDefault(emptySet())
        desired.filter { it in enabled || it in declared }.forEach { provider ->
            runCatching {
                mgr.requestLocationUpdates(provider, options.intervalMillis, 0f, this, Looper.getMainLooper())
            }.onSuccess {
                registeredFallbackNativeProviders += provider
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun requestFusedUpdates(options: LocationRequestOptions, intervalMillis: Long) {
        if (!playServicesAvailable) return
        if (fusedRequested && registeredFusedIntervalMs == intervalMillis) return
        if (fusedRequested) {
            runCatching { fusedClient.removeLocationUpdates(fusedCallback) }
        }
        val priority = when (options.priority) {
            LocationPriority.HIGH_ACCURACY -> Priority.PRIORITY_HIGH_ACCURACY
            LocationPriority.BALANCED_POWER -> Priority.PRIORITY_BALANCED_POWER_ACCURACY
            LocationPriority.LOW_POWER -> Priority.PRIORITY_LOW_POWER
        }
        val minInterval = options.minUpdateIntervalMillis.coerceAtMost(intervalMillis)
        val request = LocationRequest.Builder(priority, intervalMillis)
            .setMinUpdateIntervalMillis(minInterval)
            .setWaitForAccurateLocation(false)
            .build()
        fusedRequested = runCatching {
            fusedClient.requestLocationUpdates(request, fusedCallback, Looper.getMainLooper())
            registeredFusedIntervalMs = intervalMillis
        }.onFailure {
            registeredFusedIntervalMs = 0L
        }.isSuccess
    }

    override fun onLocationChanged(location: Location) {
        if (!listening) return
        val now = SystemClock.elapsedRealtime()
        if (location.ageMillis() > MAX_ACCEPTED_LOCATION_AGE_MILLIS) return
        if (location.provider == LocationManager.GPS_PROVIDER) {
            lastNativeAtElapsedMillis = now
            if (activeOptions.priority == LocationPriority.HIGH_ACCURACY &&
                fusedRequested && registeredFusedIntervalMs != SUPPLEMENT_INTERVAL_MILLIS
            ) {
                requestFusedUpdates(activeOptions, SUPPLEMENT_INTERVAL_MILLIS)
            }
            val supplemented = supplementFromFused(location, now)
            publish(supplemented, LocationManager.GPS_PROVIDER, "fallback:gps")
            return
        }
        val nativeFresh = nativeSilentForMs(now) <= NATIVE_STALE_AFTER_MILLIS
        val fusedFresh = latestFusedElapsedMs != 0L && now - latestFusedElapsedMs <= FUSED_STALE_AFTER_MILLIS
        if (location.provider == LocationManager.NETWORK_PROVIDER && !nativeFresh && !fusedFresh) {
            publish(location, LocationManager.NETWORK_PROVIDER, "fallback:network")
        }
    }

    override fun onSensorChanged(event: SensorEvent) {
        if (!listening || !activeOptions.enableBearingUpdates || event.sensor.type != Sensor.TYPE_ROTATION_VECTOR) return
        val rotation = FloatArray(9)
        val adjusted = FloatArray(9)
        SensorManager.getRotationMatrixFromVector(rotation, event.values)
        @Suppress("DEPRECATION")
        val displayRotation = windowManager?.defaultDisplay?.rotation ?: Surface.ROTATION_0
        val (axisX, axisY) = when (displayRotation) {
            Surface.ROTATION_90 -> SensorManager.AXIS_Y to SensorManager.AXIS_MINUS_X
            Surface.ROTATION_180 -> SensorManager.AXIS_MINUS_X to SensorManager.AXIS_MINUS_Y
            Surface.ROTATION_270 -> SensorManager.AXIS_MINUS_Y to SensorManager.AXIS_X
            else -> SensorManager.AXIS_X to SensorManager.AXIS_Y
        }
        SensorManager.remapCoordinateSystem(rotation, axisX, axisY, adjusted)
        val orientation = FloatArray(3)
        SensorManager.getOrientation(adjusted, orientation)
        listener?.onBearing((Math.toDegrees(orientation[0].toDouble()) + 360.0) % 360.0)
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun toAndroidLocation(
        native: MapboxLocation,
        fixNanos: Long,
        nowUtcMs: Long,
    ): Location = Location(LocationManager.GPS_PROVIDER).apply {
        latitude = native.latitude
        longitude = native.longitude
        time = native.timestamp.takeIf { it > 0L } ?: nowUtcMs
        elapsedRealtimeNanos = fixNanos
        native.altitude?.takeIf { it.isFinite() }?.let { altitude = it }
        native.horizontalAccuracy?.takeIf { it.isFinite() && it >= 0.0 }?.let { accuracy = it.toFloat() }
        native.speed?.takeIf { it.isFinite() && it >= 0.0 }?.let { speed = it.toFloat() }
        native.bearing?.takeIf { it.isFinite() }?.let { bearing = it.toFloat() }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            native.speedAccuracy?.takeIf { it.isFinite() && it >= 0.0 }?.let {
                speedAccuracyMetersPerSecond = it.toFloat()
            }
            native.verticalAccuracy?.takeIf { it.isFinite() && it >= 0.0 }?.let {
                verticalAccuracyMeters = it.toFloat()
            }
            native.bearingAccuracy?.takeIf { it.isFinite() && it >= 0.0 }?.let {
                bearingAccuracyDegrees = it.toFloat()
            }
        }
    }

    private fun supplementFromFused(native: Location, nowElapsedMs: Long): Location {
        val fused = latestFused?.takeIf { nowElapsedMs - latestFusedElapsedMs <= FUSED_FRESHNESS_MILLIS }
            ?: return native
        val nativeFields = AndroidLocationMapper.toSupplementFields(native)
        val merged: FixSupplementFields = FixSupplementPolicy.merge(
            nativeFields,
            AndroidLocationMapper.toSupplementFields(fused),
        )
        if (merged == nativeFields) return native
        return Location(native).apply {
            val mergedSpeed = merged.speedMetersPerSecond
            if (mergedSpeed != null && mergedSpeed.isFinite() && mergedSpeed >= 0f) {
                speed = mergedSpeed
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    val mergedAccuracy = merged.speedAccuracyMetersPerSecond
                    if (mergedAccuracy != null && mergedAccuracy.isFinite() && mergedAccuracy >= 0f) {
                        speedAccuracyMetersPerSecond = mergedAccuracy
                    }
                }
            }
            val mergedAltitude = merged.altitudeMeters
            if (!hasAltitude() && mergedAltitude != null) altitude = mergedAltitude
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !hasVerticalAccuracy()) {
                val mergedVertical = merged.verticalAccuracyMeters
                if (mergedVertical != null && mergedVertical.isFinite() && mergedVertical >= 0f) {
                    verticalAccuracyMeters = mergedVertical
                }
            }
        }
    }

    private fun publish(location: Location, providerTag: String, source: String) {
        val nowMs = System.currentTimeMillis()
        val nowElapsedMs = SystemClock.elapsedRealtime()
        val candidateFix: LocationFix = AndroidLocationMapper.toLocationFix(location, nowMs)
        if (!LocationFixPolicy.shouldAccept(candidateFix, lastPublishedFix, nowMs, nowElapsedMs)) {
            return
        }
        lastPublishedFix = candidateFix
        val rawSample = AndroidLocationMapper.toLocationSample(
            location = location,
            providerOverride = providerTag,
            nowNanos = SystemClock.elapsedRealtimeNanos(),
            nowUtcMillis = nowMs,
        )
        val sample = if (providerTag == MAPBOX_ANDROID_PROVIDER) {
            rawSample.copy(isPreciseSource = finePermissionGranted)
        } else {
            rawSample
        }
        LastLocationStore.save(appContext, sample.latitude, sample.longitude, sample.recordedAtMillis)
        LocationTraceLog.info(
            appContext,
            "mapbox-hybrid SELECT source=$source lat=${sample.latitude} lng=${sample.longitude} accuracy=${sample.accuracyMeters}",
        )
        listener?.onLocation(sample)
    }

    private fun resetSession() {
        mapboxNativeActive = false
        registeredFallbackNativeProviders.clear()
        registeredFusedIntervalMs = 0L
        latestFused = null
        latestFusedElapsedMs = 0L
        startedAtElapsedMillis = SystemClock.elapsedRealtime()
        lastNativeAtElapsedMillis = 0L
        lastPublishedFix = null
    }

    private fun hasNativeSource(): Boolean =
        mapboxNativeActive || LocationManager.GPS_PROVIDER in registeredFallbackNativeProviders

    private fun nativeSilentForMs(nowElapsedMs: Long): Long {
        val reference = maxOf(lastNativeAtElapsedMillis, startedAtElapsedMillis)
        if (reference <= 0L) return Long.MAX_VALUE
        return (nowElapsedMs - reference).coerceAtLeast(0L)
    }

    private fun Location.ageMillis(): Long {
        val nowNanos = SystemClock.elapsedRealtimeNanos()
        val nowUtc = System.currentTimeMillis()
        val fixNanos = AndroidLocationMapper.sampleElapsedRealtimeNanos(
            sourceNanos = elapsedRealtimeNanos.takeIf { it > 0L },
            timestampMillis = time.takeIf { it > 0L } ?: nowUtc,
            nowNanos = nowNanos,
            nowUtcMillis = nowUtc,
        )
        return (nowNanos - fixNanos).coerceAtLeast(0L) / 1_000_000L
    }

    private companion object {
        const val MAPBOX_ANDROID_PROVIDER = "agame.mapbox_android"
        const val SUPPLEMENT_INTERVAL_MILLIS = 5_000L
        const val MIN_PROMOTED_INTERVAL_MILLIS = 1_000L
        const val PROMOTE_FUSED_AFTER_MILLIS = 10_000L
        const val FUSED_FRESHNESS_MILLIS = 30_000L
        const val FUSED_STALE_AFTER_MILLIS = 3_500L
        const val NATIVE_STALE_AFTER_MILLIS = 5_000L
        const val MAX_PROMOTED_FUSED_ACCURACY_METERS = 60f
        const val MAX_ACCEPTED_LOCATION_AGE_MILLIS = 15_000L
    }
}
