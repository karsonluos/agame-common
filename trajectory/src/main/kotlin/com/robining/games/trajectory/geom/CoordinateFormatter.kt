package com.robining.games.trajectory.geom

import java.util.Locale
import kotlin.math.abs
import kotlin.math.round

/** Standard geographic coordinate display formats shared across Android and HarmonyOS. */
public enum class GeoCoordinateFormat {
    DECIMAL_DEGREES,
    DEGREES_MINUTES,
    DEGREES_MINUTES_SECONDS,
    UTM,
    MGRS,
}

/**
 * Pure Kotlin/JVM coordinate formatting utilities (aligned with `hgame-common:trajectory`
 * `CoordinateFormatter` and iOS `GPSUtils` / `ElevationViewController`).
 */
public object CoordinateFormatter {
    /**
     * Formats a single signed latitude or longitude value using DD / DDM / DMS truncation rules.
     * Non-finite inputs return [unavailable].
     */
    public fun formatSigned(
        value: Double,
        format: GeoCoordinateFormat,
        locale: Locale = Locale.getDefault(),
        unavailable: String = "--",
    ): String {
        if (!value.isFinite()) return unavailable
        if (format == GeoCoordinateFormat.DECIMAL_DEGREES) {
            return String.format(locale, "%.3f°", value)
        }
        val magnitude = abs(value)
        val degrees = magnitude.toInt()
        val minutes = (magnitude - degrees) * 60.0
        val sign = if (value < 0.0) "-" else ""
        return if (format == GeoCoordinateFormat.DEGREES_MINUTES) {
            "$sign$degrees°${String.format(locale, "%.3f", minutes)}'"
        } else {
            val wholeMinutes = minutes.toInt()
            val seconds = ((minutes - wholeMinutes) * 60.0).toInt()
            "$sign$degrees°$wholeMinutes'$seconds\""
        }
    }

    /**
     * Formats a `(latitude, longitude)` pair with northing/latitude first and easting/longitude
     * second (matching iOS `GPSUtils` and MyTracks).
     */
    public fun formatPair(
        latitude: Double,
        longitude: Double,
        format: GeoCoordinateFormat,
        locale: Locale = Locale.getDefault(),
        unavailable: String = "--",
    ): Pair<String, String> {
        if (format != GeoCoordinateFormat.UTM && format != GeoCoordinateFormat.MGRS) {
            return formatSigned(latitude, format, locale, unavailable) to
                formatSigned(longitude, format, locale, unavailable)
        }
        if (format == GeoCoordinateFormat.UTM) {
            val utm = UtmProjection.project(latitude, longitude) ?: return unavailable to unavailable
            return String.format(locale, "%.1f", utm.northing) to
                String.format(locale, "%.1f", utm.easting)
        }
        return MgrsProjection.formatPair(latitude, longitude, unavailable)
    }

    /**
     * Formats a single coordinate in DMS with hemisphere letter (`N`/`S`/`E`/`W`) and rounded
     * seconds with carry (`59.6"` -> `0"` and `+1'`), e.g. `37°20'22"N`.
     */
    public fun formatDmsWithHemisphere(
        value: Double,
        positiveHemisphere: Char,
        negativeHemisphere: Char,
        unavailable: String = "--",
    ): String {
        if (!value.isFinite()) return unavailable
        val magnitude = abs(value)
        var degrees = magnitude.toInt()
        val totalMinutes = (magnitude - degrees) * 60.0
        var minutes = totalMinutes.toInt()
        var seconds = round((totalMinutes - minutes) * 60.0).toInt()
        if (seconds == 60) {
            seconds = 0
            minutes += 1
        }
        if (minutes == 60) {
            minutes = 0
            degrees += 1
        }
        val hemisphere = if (value >= 0.0) positiveHemisphere else negativeHemisphere
        return "$degrees°$minutes'$seconds\"$hemisphere"
    }

    /**
     * Formats `(latitude, longitude)` as hemisphere-suffixed DMS pair (e.g. `37°20'22"N`, `121°59'17"W`).
     * Invalid values and `(0.0, 0.0)` return `(unavailable, unavailable)`.
     */
    public fun formatDmsPairWithHemisphere(
        latitude: Double,
        longitude: Double,
        unavailable: String = "--",
    ): Pair<String, String> {
        if (!latitude.isFinite() || !longitude.isFinite()) return unavailable to unavailable
        if (latitude == 0.0 && longitude == 0.0) return unavailable to unavailable
        return formatDmsWithHemisphere(latitude, 'N', 'S', unavailable) to
            formatDmsWithHemisphere(longitude, 'E', 'W', unavailable)
    }
}
