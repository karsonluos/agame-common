package com.robining.games.googlelocation.hybrid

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
import android.os.Looper
import android.os.SystemClock
import android.view.Surface
import android.view.WindowManager
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.location.CurrentLocationRequest
import com.google.android.gms.location.LocationAvailability
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import com.robining.games.googlelocation.GoogleLocationAdapter
import com.robining.games.googlelocation.R
import com.robining.games.location.api.LastLocationStore
import com.robining.games.location.api.LocationErrorCode
import com.robining.games.location.api.LocationPriority
import com.robining.games.location.api.LocationProvider
import com.robining.games.location.api.LocationRequestOptions
import com.robining.games.location.api.LocationTraceLog
import com.robining.games.location.policy.AndroidLocationMapper
import com.robining.games.location.policy.FixSupplementPolicy
import com.robining.games.location.policy.LocationFix
import com.robining.games.location.policy.LocationFixPolicy

/**
 * Hybrid location provider:
 * - In [LocationPriority.HIGH_ACCURACY]: native `GPS_PROVIDER` is primary (never uses Android
 *   `LocationManager.FUSED_PROVIDER`, which Chinese OEM ROMs may route through coarse network
 *   providers). Google Play Services Fused runs at a 5 s supplement cadence to backfill missing
 *   speed/altitude via [FixSupplementPolicy], and promotes to primary cadence when GPS is silent
 *   for >= 10 s, yielding immediately when GPS resumes.
 * - In [LocationPriority.BALANCED_POWER] / [LocationPriority.LOW_POWER]: uses Play Services Fused
 *   with native `NETWORK_PROVIDER` fallback.
 */
class GoogleHybridLocationProvider(context: Context) :
    LocationProvider,
    LocationListener,
    SensorEventListener {

    private val appContext = context.applicationContext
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
    private val registeredNativeProviders = linkedSetOf<String>()
    private var listener: LocationProvider.Listener? = null
    private var activeOptions: LocationRequestOptions = LocationRequestOptions()
    private var listening = false
    private var sessionGeneration = 0L
    private var warmFirstFixCts: CancellationTokenSource? = null
    private var finePermissionGranted = false
    private val mainHandler = android.os.Handler(Looper.getMainLooper())
    private var fusedRequested = false
    private var registeredFusedIntervalMs = 0L
    private var latestFused: Location? = null
    private var latestFusedElapsedMs = 0L
    private var startedAtElapsedMillis = 0L
    private var lastGpsAtElapsedMillis = 0L
    private var lastPublishedFix: LocationFix? = null
    private var lastSuppressedLogAtElapsedMillis = 0L

    override val id: String = GoogleLocationAdapter.ID
    override val displayName: String = appContext.getString(R.string.location_provider_name)

    private val fusedCallback = object : LocationCallback() {
        override fun onLocationAvailability(availability: LocationAvailability) {
            LocationTraceLog.info(appContext, "hybrid Fused availability=${availability.isLocationAvailable}")
        }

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

            if (lastGpsAtElapsedMillis == 0L) {
                val accOk = !location.hasAccuracy() ||
                    (location.accuracy.isFinite() && location.accuracy <= MAX_FIRST_FIX_ACCURACY_METERS)
                if (accOk) {
                    publish(location, AndroidLocationMapper.PLAY_SERVICES_FUSED_PROVIDER, "fused-first-fix")
                }
                return
            }

            if (gpsSilentForMs(now) >= PROMOTE_FUSED_AFTER_MILLIS) {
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
                message = appContext.getString(R.string.location_permission_missing),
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
                message = appContext.getString(R.string.location_provider_unavailable),
            )
            this.listener = null
            return false
        }

        resetSession()
        // Explicitly select only native GPS / Network (never LocationManager.FUSED_PROVIDER).
        val desiredNativeProviders = when (options.priority) {
            LocationPriority.HIGH_ACCURACY -> buildList {
                if (fine) add(LocationManager.GPS_PROVIDER)
                add(LocationManager.NETWORK_PROVIDER)
            }
            LocationPriority.BALANCED_POWER,
            LocationPriority.LOW_POWER -> listOf(LocationManager.NETWORK_PROVIDER)
        }
        manager?.let { mgr ->
            val enabled = runCatching { mgr.getProviders(true).toSet() }.getOrDefault(emptySet())
            val declared = runCatching { mgr.allProviders.toSet() }.getOrDefault(emptySet())
            desiredNativeProviders
                .filter { it in enabled || it in declared }
                .forEach { requestNativeProvider(it, options.intervalMillis) }
        }

        if (playServicesAvailable) {
            val initialFusedInterval = options.intervalMillis.coerceAtLeast(MIN_PROMOTED_INTERVAL_MILLIS)
            requestFusedUpdates(options, initialFusedInterval)
        }

        listening = fusedRequested || registeredNativeProviders.isNotEmpty()
        if (!listening) {
            listener.onError(
                code = LocationErrorCode.PROVIDER_UNAVAILABLE,
                message = appContext.getString(R.string.location_provider_unavailable),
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
            "hybrid START priority=${options.priority} interval=${options.intervalMillis} bearing=${options.enableBearingUpdates} gms=$playServicesAvailable fused=$fusedRequested native=$registeredNativeProviders",
        )
        return true
    }

    override fun stop() {
        sessionGeneration++
        warmFirstFixCts?.cancel()
        warmFirstFixCts = null
        mainHandler.removeCallbacksAndMessages(null)
        if (fusedRequested) runCatching { fusedClient.removeLocationUpdates(fusedCallback) }
        if (listening || registeredNativeProviders.isNotEmpty()) locationManager?.removeUpdates(this)
        sensorManager?.unregisterListener(this)
        listening = false
        finePermissionGranted = false
        fusedRequested = false
        registeredFusedIntervalMs = 0L
        registeredNativeProviders.clear()
        listener = null
        latestFused = null
        latestFusedElapsedMs = 0L
        startedAtElapsedMillis = 0L
        lastGpsAtElapsedMillis = 0L
        lastPublishedFix = null
        LocationTraceLog.info(appContext, "hybrid STOP")
    }

    private fun resetSession() {
        registeredNativeProviders.clear()
        registeredFusedIntervalMs = 0L
        latestFused = null
        latestFusedElapsedMs = 0L
        startedAtElapsedMillis = SystemClock.elapsedRealtime()
        lastGpsAtElapsedMillis = 0L
        lastPublishedFix = null
        lastSuppressedLogAtElapsedMillis = 0L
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
                .addOnFailureListener { error ->
                    LocationTraceLog.warn(appContext, "hybrid Fused registration failed: ${error.message}")
                }
            registeredFusedIntervalMs = intervalMillis
        }.onFailure {
            registeredFusedIntervalMs = 0L
        }.isSuccess
    }

    @SuppressLint("MissingPermission")
    private fun requestNativeProvider(provider: String, intervalMillis: Long) {
        if (provider in registeredNativeProviders) return
        val manager = locationManager ?: return
        runCatching {
            manager.requestLocationUpdates(provider, intervalMillis, 0f, this, Looper.getMainLooper())
        }.onSuccess {
            registeredNativeProviders += provider
        }.onFailure {
            LocationTraceLog.warn(appContext, "hybrid native registration failed provider=$provider: ${it.message}")
        }
    }

    @SuppressLint("MissingPermission")
    private fun seedWarmFirstFix(options: LocationRequestOptions, generation: Long) {
        if (!listening || generation != sessionGeneration || lastPublishedFix != null) return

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
                    if (lastGpsAtElapsedMillis == 0L) {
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
        val now = SystemClock.elapsedRealtime()
        val maxAgeMs = if (lastPublishedFix == null) WARM_CACHE_MAX_AGE_MILLIS else MAX_ACCEPTED_LOCATION_AGE_MILLIS
        if (location.ageMillis() > maxAgeMs) return

        if (location.provider == LocationManager.GPS_PROVIDER) {
            lastGpsAtElapsedMillis = now
            if (activeOptions.priority == LocationPriority.HIGH_ACCURACY &&
                fusedRequested && registeredFusedIntervalMs != SUPPLEMENT_INTERVAL_MILLIS
            ) {
                requestFusedUpdates(activeOptions, SUPPLEMENT_INTERVAL_MILLIS)
            }
            val supplemented = supplementFromFused(location, now)
            publish(supplemented, LocationManager.GPS_PROVIDER, "native:gps")
            return
        }

        val gpsFresh = lastGpsAtElapsedMillis > 0L && (now - lastGpsAtElapsedMillis) <= GPS_STALE_AFTER_MILLIS
        val fusedFresh = latestFusedElapsedMs != 0L && now - latestFusedElapsedMs <= FUSED_STALE_AFTER_MILLIS
        val selected = location.provider == LocationManager.NETWORK_PROVIDER && !gpsFresh && !fusedFresh
        if (selected) {
            publish(location, LocationManager.NETWORK_PROVIDER, "native:network")
        } else if (now - lastSuppressedLogAtElapsedMillis >= SUPPRESSED_LOG_INTERVAL_MILLIS) {
            lastSuppressedLogAtElapsedMillis = now
            LocationTraceLog.info(appContext, "hybrid native standby provider=${location.provider}")
        }
    }

    private fun supplementFromFused(native: Location, nowElapsedMs: Long): Location {
        val fused = latestFused?.takeIf { nowElapsedMs - latestFusedElapsedMs <= FUSED_FRESHNESS_MILLIS }
            ?: return native
        val nativeFields = AndroidLocationMapper.toSupplementFields(native)
        val merged = FixSupplementPolicy.merge(nativeFields, AndroidLocationMapper.toSupplementFields(fused))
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
                val mergedVerticalAccuracy = merged.verticalAccuracyMeters
                if (mergedVerticalAccuracy != null && mergedVerticalAccuracy.isFinite() && mergedVerticalAccuracy >= 0f) {
                    verticalAccuracyMeters = mergedVerticalAccuracy
                }
            }
        }
    }

    private fun publish(location: Location, providerTag: String, source: String) {
        val nowMs = System.currentTimeMillis()
        val nowElapsedMs = SystemClock.elapsedRealtime()
        val candidateFix = AndroidLocationMapper.toLocationFix(location, nowMs)
        if (!LocationFixPolicy.shouldAccept(candidateFix, lastPublishedFix, nowMs, nowElapsedMs)) {
            return
        }
        lastPublishedFix = candidateFix
        val sample = AndroidLocationMapper.toLocationSample(
            location = location,
            providerOverride = providerTag,
            nowNanos = SystemClock.elapsedRealtimeNanos(),
            nowUtcMillis = nowMs,
        )
        LastLocationStore.save(appContext, sample.latitude, sample.longitude, sample.recordedAtMillis)
        LocationTraceLog.info(
            appContext,
            "hybrid SELECT source=$source lat=${sample.latitude} lng=${sample.longitude} accuracy=${sample.accuracyMeters}",
        )
        listener?.onLocation(sample)
    }

    override fun onProviderEnabled(provider: String) {
        if (!listening) return
        val allowed = when (activeOptions.priority) {
            LocationPriority.HIGH_ACCURACY -> setOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER)
            LocationPriority.BALANCED_POWER,
            LocationPriority.LOW_POWER -> setOf(LocationManager.NETWORK_PROVIDER)
        }
        if (provider in allowed) {
            requestNativeProvider(provider, activeOptions.intervalMillis)
        }
    }

    override fun onProviderDisabled(provider: String) = Unit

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

    private fun gpsSilentForMs(nowElapsedMs: Long): Long {
        val reference = maxOf(lastGpsAtElapsedMillis, startedAtElapsedMillis)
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
        const val SUPPLEMENT_INTERVAL_MILLIS = 5_000L
        const val MIN_PROMOTED_INTERVAL_MILLIS = 1_000L
        const val PROMOTE_FUSED_AFTER_MILLIS = 10_000L
        const val FUSED_FRESHNESS_MILLIS = 30_000L
        const val FUSED_STALE_AFTER_MILLIS = 3_500L
        const val GPS_STALE_AFTER_MILLIS = 5_000L
        const val MAX_PROMOTED_FUSED_ACCURACY_METERS = 100f
        const val MAX_FIRST_FIX_ACCURACY_METERS = 200f
        const val MAX_ACCEPTED_LOCATION_AGE_MILLIS = 15_000L
        const val WARM_CACHE_MAX_AGE_MILLIS = 60_000L
        const val WARM_CURRENT_LOCATION_TIMEOUT_MILLIS = 8_000L
        const val SUPPRESSED_LOG_INTERVAL_MILLIS = 10_000L
    }
}
