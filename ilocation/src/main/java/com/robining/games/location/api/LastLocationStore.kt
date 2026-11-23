package com.robining.games.location.api

import android.content.Context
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

    public fun clear(context: Context) {
        context.applicationContext.getSharedPreferences(PREFERENCES, Context.MODE_PRIVATE).edit {
            clear()
        }
    }
}
