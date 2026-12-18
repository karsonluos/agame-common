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
import com.google.android.gms.location.CurrentLocationRequest
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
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
    private var sessionGeneration = 0L
    private var warmFirstFixCts: CancellationTokenSource? = null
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
                    val maxAgeMs = if (lastPublishedFix == null) WARM_CACHE_MAX_AGE_MILLIS else MAX_ACCEPTED_LOCATION_AGE_MILLIS
                    if (ageMs > maxAgeMs) return@post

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
            val maxAgeMs = if (lastPublishedFix == null) WARM_CACHE_MAX_AGE_MILLIS else MAX_ACCEPTED_LOCATION_AGE_MILLIS
            if (location.ageMillis() > maxAgeMs) return
            val now = SystemClock.elapsedRealtime()
            latestFused = location
            latestFusedElapsedMs = now

            if (activeOptions.priority != LocationPriority.HIGH_ACCURACY) {
                publish(location, AndroidLocationMapper.PLAY_SERVICES_FUSED_PROVIDER, "fused")
                return
            }

            // 首定破冰：原生主源尚未出过点时，不强等 10s 也不因 60m 门槛丢弃室内 Wi-Fi 首定；
            // 一旦原生主源出点，mapboxObserver / GPS 回调会立刻把 Fused 降回 5s 补字段角色。
            if (lastNativeAtElapsedMillis == 0L) {
                val accOk = !location.hasAccuracy() ||
                    (location.accuracy.isFinite() && location.accuracy <= MAX_FIRST_FIX_ACCURACY_METERS)
                if (accOk) {
                    publish(location, AndroidLocationMapper.PLAY_SERVICES_FUSED_PROVIDER, "fused-first-fix")
                }
                return
            }

            if (!hasNativeSource() || nativeSilentForMs(now) >= PROMOTE_FUSED_AFTER_MILLIS) {
                val targetInterval = activeOptions.intervalMillis.coerceAtLeast(MIN_PROMOTED_INTERVAL_MILLIS)
                if (registeredFusedIntervalMs != targetInterval) {
                    requestFusedUpdates(activeOptions, targetInterval)
                }
                val accLimit = if (lastPublishedFix == null) MAX_FIRST_FIX_ACCURACY_METERS else MAX_PROMOTED_FUSED_ACCURACY_METERS
                if (location.hasAccuracy() && location.accuracy.isFinite() && location.accuracy <= accLimit) {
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
            } else {
                // 即使 Mapbox 原生源激活，也注册 NETWORK_PROVIDER 做冷启动/无 GMS 室内兜底；
                // 原生或 Fused 正常出点时会被 onLocationChanged 自动静默让位。
                startFallbackLocationManager(fine = false, options = options)
            }
        } else {
            startFallbackLocationManager(fine = false, options = options)
        }

        if (playServicesAvailable) {
            // 首定前按主源间隔请求 Fused 加速首帧落点；原生源首点到达后自动降频回 5s 补字段。
            val initialFusedInterval = options.intervalMillis.coerceAtLeast(MIN_PROMOTED_INTERVAL_MILLIS)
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

        val currentGeneration = ++sessionGeneration
        mainHandler.post { seedWarmFirstFix(options, currentGeneration) }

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
        sessionGeneration++
        warmFirstFixCts?.cancel()
        warmFirstFixCts = null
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

    @SuppressLint("MissingPermission")
    private fun seedWarmFirstFix(options: LocationRequestOptions, generation: Long) {
        if (!listening || generation != sessionGeneration || lastPublishedFix != null) return

        // 1. 同步检查系统 LocationManager 最近 60s 内的热缓存，冷启动/久放回前台立刻破冰
        locationManager?.let { mgr ->
            val candidates = buildList {
                if (finePermissionGranted) {
                    runCatching { mgr.getLastKnownLocation(LocationManager.GPS_PROVIDER) }.getOrNull()?.let(::add)
                }
                runCatching { mgr.getLastKnownLocation(LocationManager.NETWORK_PROVIDER) }.getOrNull()?.let(::add)
            }
                .filter { it.isValidWarmCandidate() }
                .sortedWith(compareBy<Location> { it.ageMillis() }.thenBy { if (it.hasAccuracy()) it.accuracy else Float.MAX_VALUE })
            candidates.firstOrNull()?.let { warm ->
                val providerTag = if (warm.provider == LocationManager.GPS_PROVIDER) {
                    LocationManager.GPS_PROVIDER
                } else {
                    LocationManager.NETWORK_PROVIDER
                }
                publish(warm, providerTag, "warm-cache:lm")
            }
        }

        // 2. 异步拉取 Mapbox 原生热缓存
        if (lastPublishedFix == null) {
            runCatching {
                nativeMapboxProvider?.getLastLocation { native ->
                    if (native == null) return@getLastLocation
                    mainHandler.post {
                        if (!listening || generation != sessionGeneration || lastPublishedFix != null) return@post
                        val nowNanos = SystemClock.elapsedRealtimeNanos()
                        val nowUtcMs = System.currentTimeMillis()
                        val fixNanos = AndroidLocationMapper.sampleElapsedRealtimeNanos(
                            sourceNanos = native.monotonicTimestamp?.takeIf { it > 0L },
                            timestampMillis = native.timestamp.takeIf { it > 0L } ?: nowUtcMs,
                            nowNanos = nowNanos,
                            nowUtcMillis = nowUtcMs,
                        )
                        val ageMs = ((nowNanos - fixNanos).coerceAtLeast(0L)) / 1_000_000L
                        if (ageMs <= WARM_CACHE_MAX_AGE_MILLIS) {
                            publish(toAndroidLocation(native, fixNanos, nowUtcMs), MAPBOX_ANDROID_PROVIDER, "warm-cache:mapbox")
                        }
                    }
                }
            }
        }

        // 3. 异步拉取 GMS Fused lastLocation + 主动触发一次 getCurrentLocation 唤醒 Doze 后的定位栈
        if (playServicesAvailable) {
            runCatching {
                fusedClient.lastLocation.addOnSuccessListener { loc ->
                    if (!listening || generation != sessionGeneration || lastPublishedFix != null) return@addOnSuccessListener
                    if (loc != null && loc.isValidWarmCandidate()) {
                        latestFused = loc
                        latestFusedElapsedMs = SystemClock.elapsedRealtime()
                        publish(loc, AndroidLocationMapper.PLAY_SERVICES_FUSED_PROVIDER, "warm-cache:fused")
                    }
                }
            }
            val cts = CancellationTokenSource()
            warmFirstFixCts?.cancel()
            warmFirstFixCts = cts
            val priority = when (options.priority) {
                LocationPriority.HIGH_ACCURACY -> Priority.PRIORITY_HIGH_ACCURACY
                LocationPriority.BALANCED_POWER -> Priority.PRIORITY_BALANCED_POWER_ACCURACY
                LocationPriority.LOW_POWER -> Priority.PRIORITY_LOW_POWER
            }
            val currentReq = CurrentLocationRequest.Builder()
                .setPriority(priority)
                .setMaxUpdateAgeMillis(WARM_CACHE_MAX_AGE_MILLIS)
                .setDurationMillis(WARM_CURRENT_LOCATION_TIMEOUT_MILLIS)
                .build()
            runCatching {
                fusedClient.getCurrentLocation(currentReq, cts.token).addOnSuccessListener { loc ->
                    if (!listening || generation != sessionGeneration) return@addOnSuccessListener
                    if (loc == null || !loc.isValidWarmCandidate()) return@addOnSuccessListener
                    latestFused = loc
                    latestFusedElapsedMs = SystemClock.elapsedRealtime()
                    if (lastNativeAtElapsedMillis == 0L) {
                        publish(loc, AndroidLocationMapper.PLAY_SERVICES_FUSED_PROVIDER, "fused-current")
                    }
                }
            }
        }
    }

    private fun Location.isValidWarmCandidate(): Boolean {
        if (!latitude.isFinite() || !longitude.isFinite()) return false
        if (latitude !in -90.0..90.0 || longitude !in -180.0..180.0) return false
        if (latitude == 0.0 && longitude == 0.0) return false
        if (ageMillis() > WARM_CACHE_MAX_AGE_MILLIS) return false
        if (hasAccuracy() && (!accuracy.isFinite() || accuracy < 0f || accuracy > MAX_FIRST_FIX_ACCURACY_METERS)) return false
        return true
    }

    override fun onLocationChanged(location: Location) {
        if (!listening) return
        val now = SystemClock.elapsedRealtime()
        val maxAgeMs = if (lastPublishedFix == null) WARM_CACHE_MAX_AGE_MILLIS else MAX_ACCEPTED_LOCATION_AGE_MILLIS
        if (location.ageMillis() > maxAgeMs) return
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
        val nativeFresh = hasFreshNativeFix(now, NATIVE_STALE_AFTER_MILLIS)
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

    private fun hasFreshNativeFix(nowElapsedMs: Long, windowMillis: Long): Boolean =
        lastNativeAtElapsedMillis > 0L && (nowElapsedMs - lastNativeAtElapsedMillis) <= windowMillis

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
        const val MAX_PROMOTED_FUSED_ACCURACY_METERS = 100f
        const val MAX_FIRST_FIX_ACCURACY_METERS = 200f
        const val MAX_ACCEPTED_LOCATION_AGE_MILLIS = 15_000L
        const val WARM_CACHE_MAX_AGE_MILLIS = 60_000L
        const val WARM_CURRENT_LOCATION_TIMEOUT_MILLIS = 8_000L
    }
}
