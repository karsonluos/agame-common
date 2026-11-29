package com.robining.games.location.policy

import kotlin.math.abs
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** Self-contained geodesy and WGS-84 ↔ GCJ-02 helpers used by location adapters and policies. */
public object LocationGeoMath {
    private const val EARTH_RADIUS_METERS = 6_371_000.0
    private const val PI = Math.PI
    private const val KRASOVSKY_A = 6378245.0
    private const val KRASOVSKY_EE = 0.00669342162296594323

    public fun distanceMeters(
        lat1: Double,
        lon1: Double,
        lat2: Double,
        lon2: Double,
    ): Double {
        val a1 = Math.toRadians(lat1)
        val a2 = Math.toRadians(lat2)
        val dLat = a2 - a1
        val dLon = Math.toRadians(lon2 - lon1)
        val q = (sin(dLat / 2.0).pow(2) + cos(a1) * cos(a2) * sin(dLon / 2.0).pow(2)).coerceIn(0.0, 1.0)
        return EARTH_RADIUS_METERS * 2.0 * asin(sqrt(q))
    }

    public fun isOutsideChina(latitude: Double, longitude: Double): Boolean =
        longitude !in 72.004..137.8347 || latitude !in 0.8293..55.8271

    public fun wgs84ToGcj02(latitude: Double, longitude: Double): Pair<Double, Double> {
        if (isOutsideChina(latitude, longitude)) return latitude to longitude
        val dLat = transformLatitude(longitude - 105.0, latitude - 35.0)
        val dLon = transformLongitude(longitude - 105.0, latitude - 35.0)
        val radLat = latitude / 180.0 * PI
        val magic = 1.0 - KRASOVSKY_EE * sin(radLat) * sin(radLat)
        val sqrtMagic = sqrt(magic)
        val adjustedLat = dLat * 180.0 / ((KRASOVSKY_A * (1.0 - KRASOVSKY_EE)) / (magic * sqrtMagic) * PI)
        val adjustedLon = dLon * 180.0 / (KRASOVSKY_A / sqrtMagic * cos(radLat) * PI)
        return (latitude + adjustedLat) to (longitude + adjustedLon)
    }

    public fun gcj02ToWgs84(latitude: Double, longitude: Double): Pair<Double, Double> {
        if (isOutsideChina(latitude, longitude)) return latitude to longitude
        var estLat = latitude
        var estLon = longitude
        repeat(6) {
            val (convLat, convLon) = wgs84ToGcj02(estLat, estLon)
            estLat += latitude - convLat
            estLon += longitude - convLon
        }
        return estLat to estLon
    }

    private fun transformLatitude(x: Double, y: Double): Double {
        var value = -100.0 + 2.0 * x + 3.0 * y + 0.2 * y * y + 0.1 * x * y + 0.2 * sqrt(abs(x))
        value += (20.0 * sin(6.0 * x * PI) + 20.0 * sin(2.0 * x * PI)) * 2.0 / 3.0
        value += (20.0 * sin(y * PI) + 40.0 * sin(y / 3.0 * PI)) * 2.0 / 3.0
        value += (160.0 * sin(y / 12.0 * PI) + 320.0 * sin(y * PI / 30.0)) * 2.0 / 3.0
        return value
    }

    private fun transformLongitude(x: Double, y: Double): Double {
        var value = 300.0 + x + 2.0 * y + 0.1 * x * x + 0.1 * x * y + 0.1 * sqrt(abs(x))
        value += (20.0 * sin(6.0 * x * PI) + 20.0 * sin(2.0 * x * PI)) * 2.0 / 3.0
        value += (20.0 * sin(x * PI) + 40.0 * sin(x / 3.0 * PI)) * 2.0 / 3.0
        value += (150.0 * sin(x / 12.0 * PI) + 300.0 * sin(x / 30.0 * PI)) * 2.0 / 3.0
        return value
    }
}
