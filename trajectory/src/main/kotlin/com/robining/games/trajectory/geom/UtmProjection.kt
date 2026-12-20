package com.robining.games.trajectory.geom

import java.util.Locale
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/** Projected WGS84 Universal Transverse Mercator (UTM) coordinate. */
public data class UtmCoordinate(
    val zone: Int,
    val band: Char,
    val easting: Double,
    val northing: Double,
    val southernHemisphere: Boolean,
)

/**
 * Pure Kotlin/JVM WGS84 UTM projection (aligned with `hgame-common:trajectory` `UtmProjection`).
 * Covers latitude `[-80, 84]` including Norway and Svalbard special zones.
 */
public object UtmProjection {
    private const val LATITUDE_BANDS = "CDEFGHJKLMNPQRSTUVWX"
    private const val WGS84_A = 6378137.0
    private const val WGS84_E2 = 0.0066943799901413165
    private const val WGS84_EP2 = WGS84_E2 / (1.0 - WGS84_E2)
    private const val K0 = 0.9996

    /** Projects WGS84 `(latitude, longitude)` into UTM, or returns `null` outside UTM coverage. */
    public fun project(latitude: Double, longitude: Double): UtmCoordinate? {
        if (!latitude.isFinite() || !longitude.isFinite() ||
            latitude !in -80.0..84.0 || longitude !in -180.0..180.0
        ) {
            return null
        }
        var zone = if (longitude == 180.0) 60 else floor((longitude + 180.0) / 6.0).toInt() + 1
        if (latitude >= 56.0 && latitude < 64.0 && longitude >= 3.0 && longitude < 12.0) {
            zone = 32
        }
        if (latitude >= 72.0 && latitude < 84.0) {
            zone = when {
                longitude >= 0.0 && longitude < 9.0 -> 31
                longitude >= 9.0 && longitude < 21.0 -> 33
                longitude >= 21.0 && longitude < 33.0 -> 35
                longitude >= 33.0 && longitude < 42.0 -> 37
                else -> zone
            }
        }
        val phi = Math.toRadians(latitude)
        val lambda = Math.toRadians(longitude)
        val origin = Math.toRadians((zone - 1) * 6.0 - 177.0)
        val sinPhi = sin(phi)
        val cosPhi = cos(phi)
        val tanPhi = tan(phi)
        val n = WGS84_A / sqrt(1.0 - WGS84_E2 * sinPhi * sinPhi)
        val t = tanPhi * tanPhi
        val c = WGS84_EP2 * cosPhi * cosPhi
        val a = cosPhi * (lambda - origin)
        val e2 = WGS84_E2
        val e4 = e2 * e2
        val e6 = e4 * e2
        val meridian = WGS84_A * (
            (1.0 - e2 / 4.0 - 3.0 * e4 / 64.0 - 5.0 * e6 / 256.0) * phi -
                (3.0 * e2 / 8.0 + 3.0 * e4 / 32.0 + 45.0 * e6 / 1024.0) * sin(2.0 * phi) +
                (15.0 * e4 / 256.0 + 45.0 * e6 / 1024.0) * sin(4.0 * phi) -
                (35.0 * e6 / 3072.0) * sin(6.0 * phi)
            )
        val easting = K0 * n * (
            a +
                (1.0 - t + c) * a.pow(3) / 6.0 +
                (5.0 - 18.0 * t + t * t + 72.0 * c - 58.0 * WGS84_EP2) * a.pow(5) / 120.0
            ) + 500_000.0
        val rawNorthing = K0 * (
            meridian + n * tanPhi * (
                a * a / 2.0 +
                    (5.0 - t + 9.0 * c + 4.0 * c * c) * a.pow(4) / 24.0 +
                    (61.0 - 58.0 * t + t * t + 600.0 * c - 330.0 * WGS84_EP2) * a.pow(6) / 720.0
                )
            )
        val southern = latitude < 0.0
        val northing = rawNorthing + if (southern) 10_000_000.0 else 0.0
        val bandIndex = floor((latitude + 80.0) / 8.0).toInt().coerceIn(0, LATITUDE_BANDS.lastIndex)
        return UtmCoordinate(
            zone = zone,
            band = LATITUDE_BANDS[bandIndex],
            easting = easting,
            northing = northing,
            southernHemisphere = southern,
        )
    }

    /** Formats a UTM string such as `UTM 38N 444140.5 3684706.4`. */
    public fun format(
        latitude: Double,
        longitude: Double,
        unavailable: String = "---",
    ): String {
        val u = project(latitude, longitude) ?: return unavailable
        val hemi = if (u.southernHemisphere) 'S' else 'N'
        return String.format(Locale.US, "UTM %d%c %.1f %.1f", u.zone, hemi, u.easting, u.northing)
    }
}
