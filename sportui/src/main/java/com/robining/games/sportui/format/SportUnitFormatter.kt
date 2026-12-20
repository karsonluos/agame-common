package com.robining.games.sportui.format

import com.robining.games.sportcore.SportUnits
import com.robining.games.sportcore.SportSpeedScale
import com.robining.games.map.MapCoordinate
import com.robining.games.trajectory.geom.UtmProjection
import com.robining.games.trajectory.geom.MgrsProjection
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

enum class SportSpeedUnit(val symbol: String, val ratioFromKmh: Double) {
    KMH(SportSpeedScale.KPH.symbol, SportSpeedScale.KPH.displayRatio),
    MPH(SportSpeedScale.MPH.symbol, SportSpeedScale.MPH.displayRatio),
    KNOTS(SportSpeedScale.KNOTS.symbol, SportSpeedScale.KNOTS.displayRatio),
    MPS(SportSpeedScale.MPS.symbol, SportSpeedScale.MPS.displayRatio),
}

enum class SportAltitudeUnit(val symbol: String, val ratioFromMeters: Double) {
    METERS("m", 1.0),
    FEET("ft", SportUnits.DISPLAY_FEET_PER_METER),
}

enum class SportDistanceUnit(val symbol: String, val metersPerUnit: Double) {
    KILOMETERS("km", 1000.0),
    MILES("mi", SportUnits.METERS_PER_MILE),
    NAUTICAL_MILES("nm", SportUnits.METERS_PER_NAUTICAL_MILE),
    METERS("m", 1.0),
    FEET("ft", SportUnits.METERS_PER_FOOT),
}

enum class SportCoordinateFormat {
    DMS,
    DDM,
    DECIMAL,
    UTM,
    MGRS,
}

/**
 * Pure Kotlin formatting, coordinate projection (DMS / DDM / Decimal / UTM / MGRS),
 * coordinate parsing, and unit conversion helpers shared across sport UI screens.
 */
object SportUnitFormatter {
    fun convertSpeed(kmh: Double, unit: SportSpeedUnit): Double =
        if (kmh.isFinite()) kmh * unit.ratioFromKmh else 0.0

    fun convertAltitude(meters: Double, unit: SportAltitudeUnit): Double =
        if (meters.isFinite()) meters * unit.ratioFromMeters else 0.0

    fun formatAltitude(
        meters: Double,
        unit: SportAltitudeUnit = SportAltitudeUnit.METERS,
        locale: Locale = Locale.US,
    ): String {
        if (!meters.isFinite()) return "--"
        val value = convertAltitude(meters, unit)
        val text = if (abs(value) >= 100.0) {
            value.roundToInt().toString()
        } else {
            String.format(locale, "%.1f", value)
        }
        return "$text ${unit.symbol}"
    }

    fun formatDistance(meters: Double, unit: SportDistanceUnit): Pair<String, String> {
        if (!meters.isFinite() || meters < 0.0) return "0" to unit.symbol
        return when (unit) {
            SportDistanceUnit.KILOMETERS -> if (meters < 1000.0) {
                String.format(Locale.US, "%.0f", meters) to "m"
            } else {
                String.format(Locale.US, "%.1f", meters / 1000.0) to "km"
            }
            SportDistanceUnit.MILES -> if (meters < SportUnits.METERS_PER_MILE) {
                String.format(Locale.US, "%.0f", meters / SportUnits.METERS_PER_FOOT) to "ft"
            } else {
                String.format(Locale.US, "%.1f", meters / SportUnits.METERS_PER_MILE) to "mi"
            }
            SportDistanceUnit.NAUTICAL_MILES -> String.format(Locale.US, "%.1f", meters / SportUnits.METERS_PER_NAUTICAL_MILE) to "nm"
            SportDistanceUnit.METERS -> String.format(Locale.US, "%.0f", meters) to "m"
            SportDistanceUnit.FEET -> String.format(Locale.US, "%.0f", meters / SportUnits.METERS_PER_FOOT) to "ft"
        }
    }

    fun formatDuration(totalSeconds: Long): String {
        val safe = totalSeconds.coerceAtLeast(0L)
        val h = safe / 3600L
        val m = (safe % 3600L) / 60L
        val s = safe % 60L
        return if (h > 0L) String.format(Locale.US, "%dh %02d'%02d\"", h, m, s)
        else String.format(Locale.US, "%02d'%02d\"", m, s)
    }

    fun formatPace(speedKmh: Double, metric: Boolean = true): String {
        val speedMps = speedKmh / SportUnits.KPH_PER_MPS
        if (!speedMps.isFinite() || speedMps <= 0.0) return "--"
        val metersPerUnit = if (metric) 1000.0 else SportUnits.METERS_PER_MILE
        val secondsPerUnit = (metersPerUnit / speedMps).roundToLong()
        return String.format(Locale.US, "%d:%02d", secondsPerUnit / 60L, secondsPerUnit % 60L)
    }

    fun formatCoordinatePair(
        latitude: Double,
        longitude: Double,
        format: SportCoordinateFormat = SportCoordinateFormat.DMS,
        locale: Locale = Locale.US,
    ): Pair<String, String> {
        if (!latitude.isFinite() || !longitude.isFinite() ||
            latitude !in -90.0..90.0 || longitude !in -180.0..180.0
        ) return "---" to "---"
        return when (format) {
            SportCoordinateFormat.DECIMAL ->
                String.format(locale, "%.6f°", latitude) to String.format(locale, "%.6f°", longitude)
            SportCoordinateFormat.DMS ->
                dms(latitude, 'N', 'S') to dms(longitude, 'E', 'W')
            SportCoordinateFormat.DDM ->
                ddm(latitude, 'N', 'S') to ddm(longitude, 'E', 'W')
            SportCoordinateFormat.UTM -> {
                val utm = UtmProjection.project(latitude, longitude) ?: return "---" to "---"
                val hemi = if (latitude >= 0.0) "N" else "S"
                String.format(locale, "%d%s N %.1f", utm.zone, hemi, utm.northing) to
                    String.format(locale, "E %.1f", utm.easting)
            }
            SportCoordinateFormat.MGRS -> MgrsProjection.formatPair(latitude, longitude, "---")
        }
    }

    fun formatCoordinate(
        latitude: Double,
        longitude: Double,
        format: SportCoordinateFormat = SportCoordinateFormat.DMS,
        locale: Locale = Locale.US,
    ): String {
        if (!latitude.isFinite() || !longitude.isFinite() ||
            latitude !in -90.0..90.0 || longitude !in -180.0..180.0
        ) return "---"
        val (first, second) = formatCoordinatePair(latitude, longitude, format, locale)
        if (first == "---" || second == "---") return "---"
        return "$first, $second"
    }

    /**
     * Parses decimal coordinate text entered in search bars or coordinate inputs, e.g.:
     * `39.9088, 116.3975`, `39.9088N 116.3975E`, `116.3975E, 39.9088N`.
     */
    fun parseCoordinate(input: String): MapCoordinate? {
        val pieces = input.trim().split(Regex("[,;，；\\s]+"))
        if (pieces.size != 2) return null
        fun number(part: String): Double? {
            val match = Regex("^([+-]?(?:\\d+(?:\\.\\d*)?|\\.\\d+))([NSEWnsew]?)$").matchEntire(part) ?: return null
            val raw = match.groupValues[1].toDoubleOrNull() ?: return null
            val suffix = match.groupValues[2].uppercase(Locale.US)
            if (raw < 0 && suffix in listOf("N", "E")) return null
            return if (suffix == "S" || suffix == "W") -abs(raw) else raw
        }
        val a = number(pieces[0]) ?: return null
        val b = number(pieces[1]) ?: return null
        val firstSuffix = pieces[0].lastOrNull()?.uppercaseChar()
        val secondSuffix = pieces[1].lastOrNull()?.uppercaseChar()
        val swap = (firstSuffix == 'E' || firstSuffix == 'W') ||
            (secondSuffix == 'N' || secondSuffix == 'S') ||
            (abs(a) > 90.0 && abs(b) <= 90.0)
        val lat = if (swap) b else a
        val lon = if (swap) a else b
        val latSuffix = if (swap) secondSuffix else firstSuffix
        val lonSuffix = if (swap) firstSuffix else secondSuffix
        if (latSuffix == 'E' || latSuffix == 'W' || lonSuffix == 'N' || lonSuffix == 'S') return null
        if (!lat.isFinite() || !lon.isFinite() || lat !in -90.0..90.0 || lon !in -180.0..180.0) return null
        return MapCoordinate(latitude = lat, longitude = lon)
    }

    private fun dms(value: Double, pos: Char, neg: Char): String {
        val ticks = (abs(value) * 360_000.0).roundToLong()
        val deg = ticks / 360_000L
        val min = (ticks % 360_000L) / 6_000L
        val sec = (ticks % 6_000L) / 100.0
        return String.format(Locale.US, "%d°%02d′%05.2f″%c", deg, min, sec, if (value >= 0) pos else neg)
    }

    private fun ddm(value: Double, pos: Char, neg: Char): String {
        val ticks = (abs(value) * 6_000_000.0).roundToLong()
        val deg = ticks / 6_000_000L
        val min = (ticks % 6_000_000L) / 100_000.0
        return String.format(Locale.US, "%d°%08.5f′%c", deg, min, if (value >= 0) pos else neg)
    }
}
