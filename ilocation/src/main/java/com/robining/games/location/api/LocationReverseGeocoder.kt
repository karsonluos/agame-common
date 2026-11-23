package com.robining.games.location.api

import android.content.Context
import android.location.Geocoder
import android.os.Build
import com.robining.games.location.LocationModule
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Vendor-neutral reverse-geocoding boundary (WGS-84 input).
 * Delegates to the selected [com.robining.games.location.LocationAdapter] when it provides
 * a custom implementation, falling back to Android's system [Geocoder].
 */
public object LocationReverseGeocoder {
    public suspend fun reverse(context: Context, latitude: Double, longitude: Double): String? {
        if (!latitude.isFinite() || !longitude.isFinite() ||
            latitude !in -90.0..90.0 || longitude !in -180.0..180.0
        ) return null
        val appContext = context.applicationContext
        val adapterResult = runCatching {
            LocationModule.selectedAdapterOrNull?.reverseGeocode(appContext, latitude, longitude)
        }.getOrNull()
        if (!adapterResult.isNullOrBlank()) return adapterResult

        return withContext(Dispatchers.IO) {
            if (!Geocoder.isPresent()) return@withContext null
            val config = appContext.resources.configuration
            val locale = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                config.locales.takeUnless { it.isEmpty }?.get(0) ?: Locale.getDefault()
            } else {
                @Suppress("DEPRECATION")
                config.locale ?: Locale.getDefault()
            }
            @Suppress("DEPRECATION")
            runCatching {
                val address = Geocoder(appContext, locale).getFromLocation(latitude, longitude, 1)
                    ?.firstOrNull() ?: return@runCatching null
                address.getAddressLine(0)?.takeIf(String::isNotBlank) ?: listOfNotNull(
                    address.thoroughfare,
                    address.subLocality,
                    address.locality,
                    address.adminArea,
                    address.countryName,
                ).filter(String::isNotBlank).distinct().joinToString(", ").takeIf(String::isNotBlank)
            }.getOrNull()
        }
    }
}
