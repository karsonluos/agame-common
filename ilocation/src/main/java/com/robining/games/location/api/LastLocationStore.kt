package com.robining.games.location.api

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.LocationManager
import androidx.core.content.ContextCompat
import androidx.core.content.edit

public data class CachedLocation(
    public val latitude: Double,
    public val longitude: Double,
    public val recordedAtMillis: Long,
)

public object LastLocationStore {
    private const val PREFERENCES = "last_location_cache"
    private const val KEY_LATITUDE = "latitude"
    private const val KEY_LONGITUDE = "longitude"
    private const val KEY_RECORDED_AT = "recorded_at"
    public const val DEFAULT_MAX_AGE_MILLIS: Long = 7L * 24 * 60 * 60 * 1_000L

    @Volatile
    public var isEnabled: Boolean = true

    public fun save(context: Context, latitude: Double, longitude: Double, recordedAtMillis: Long) {
        if (!isEnabled) return
        if (!latitude.isFinite() || !longitude.isFinite() ||
            latitude !in -90.0..90.0 || longitude !in -180.0..180.0 ||
            recordedAtMillis <= 0L
        ) return
        context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit {
            putLong(KEY_LATITUDE, latitude.toBits())
            putLong(KEY_LONGITUDE, longitude.toBits())
            putLong(KEY_RECORDED_AT, recordedAtMillis)
        }
    }

    public fun latest(context: Context, maxAgeMillis: Long, nowMillis: Long = System.currentTimeMillis()): CachedLocation? {
        if (!isEnabled || maxAgeMillis < 0L) return null
        val preferences = context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE)
        val recordedAt = preferences.getLong(KEY_RECORDED_AT, 0L)
        if (recordedAt <= 0L || nowMillis - recordedAt !in 0..maxAgeMillis) return null
        val lat = Double.fromBits(preferences.getLong(KEY_LATITUDE, 0L))
        val lng = Double.fromBits(preferences.getLong(KEY_LONGITUDE, 0L))
        if (!lat.isFinite() || !lng.isFinite() || lat !in -90.0..90.0 || lng !in -180.0..180.0) return null
        return CachedLocation(
            latitude = lat,
            longitude = lng,
            recordedAtMillis = recordedAt,
        )
    }

    /**
     * Synchronously resolves the most recent valid location for instant first-frame map display:
     * 1. App-local [latest] cache written by `:ilocation` providers.
     * 2. Android system `LocationManager.getLastKnownLocation` across GPS / Network / Passive
     *    providers when location permission is granted.
     */
    @SuppressLint("MissingPermission")
    public fun resolve(
        context: Context,
        maxAgeMillis: Long = DEFAULT_MAX_AGE_MILLIS,
        nowMillis: Long = System.currentTimeMillis(),
    ): CachedLocation? {
        latest(context, maxAgeMillis, nowMillis)?.let { return it }

        val hasFine = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
        val hasCoarse = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasFine && !hasCoarse) return null

        val manager = context.applicationContext.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
            ?: return null
        val providers = buildList {
            if (hasFine) add(LocationManager.GPS_PROVIDER)
            add(LocationManager.NETWORK_PROVIDER)
            if (hasFine) add(LocationManager.PASSIVE_PROVIDER)
        }
        val best = providers
            .mapNotNull { provider -> runCatching { manager.getLastKnownLocation(provider) }.getOrNull() }
            .filter { loc ->
                loc.latitude.isFinite() && loc.longitude.isFinite() &&
                    loc.latitude in -90.0..90.0 && loc.longitude in -180.0..180.0 &&
                    !(loc.latitude == 0.0 && loc.longitude == 0.0)
            }
            .maxByOrNull { it.time }
            ?: return null

        return CachedLocation(
            latitude = best.latitude,
            longitude = best.longitude,
            recordedAtMillis = best.time.takeIf { it > 0L } ?: nowMillis,
        )
    }

    public fun clear(context: Context) {
        context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit {
            clear()
        }
    }
}
