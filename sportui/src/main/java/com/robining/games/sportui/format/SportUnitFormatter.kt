package com.robining.games.sportui.format

import com.robining.games.map.MapCoordinate
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

enum class SportSpeedUnit(val symbol: String, val ratioFromKmh: Double) {
    KMH("km/h", 1.0),
    MPH("mph", 0.621371),
    KNOTS("kn", 0.539957),
    MPS("m/s", 1.0 / 3.6),
}

enum class SportAltitudeUnit(val symbol: String, val ratioFromMeters: Double) {
    METERS("m", 1.0),
    FEET("ft", 3.2808399),
}

enum class SportDistanceUnit(val symbol: String, val metersPerUnit: Double) {
    KILOMETERS("km", 1000.0),
    MILES("mi", 1609.344),
    NAUTICAL_MILES("nm", 1852.0),
    METERS("m", 1.0),
    FEET("ft", 0.3048),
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
            SportDistanceUnit.MILES -> if (meters < 1609.344) {
                String.format(Locale.US, "%.0f", meters / 0.3048) to "ft"
            } else {
                String.format(Locale.US, "%.1f", meters / 1609.344) to "mi"
            }
            SportDistanceUnit.NAUTICAL_MILES -> String.format(Locale.US, "%.1f", meters / 1852.0) to "nm"
            SportDistanceUnit.METERS -> String.format(Locale.US, "%.0f", meters) to "m"
            SportDistanceUnit.FEET -> String.format(Locale.US, "%.0f", meters / 0.3048) to "ft"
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
        val speedMps = speedKmh / 3.6
        if (!speedMps.isFinite() || speedMps <= 0.0) return "--"
        val metersPerUnit = if (metric) 1000.0 else 1609.344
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
                val utm = projectUtm(latitude, longitude) ?: return "---" to "---"
                val hemi = if (latitude >= 0.0) "N" else "S"
                String.format(locale, "%d%s N %.1f", utm.zone, hemi, utm.northing) to
                    String.format(locale, "E %.1f", utm.easting)
            }
            SportCoordinateFormat.MGRS -> {
                val utm = projectUtm(latitude, longitude) ?: return "---" to "---"
                val columns = arrayOf("ABCDEFGH", "JKLMNPQR", "STUVWXYZ")[(utm.zone - 1) % 3]
                val col = floor(utm.easting / 100_000.0).toInt() - 1
                if (col !in columns.indices) return "---" to "---"
                val row = (floor(utm.northing / 100_000.0).toInt() + if (utm.zone % 2 == 0) 5 else 0) % 20
                val north = floor(utm.northing % 100_000.0).toInt()
                val east = floor(utm.easting % 100_000.0).toInt()
                String.format(Locale.US, "%c %05d", "ABCDEFGHJKLMNPQRSTUV"[row], north) to
                    String.format(Locale.US, "%c %05d", columns[col], east)
            }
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

    private data class UtmProjection(val zone: Int, val easting: Double, val northing: Double)

    /** WGS84 transverse Mercator, including Norway and Svalbard special zones. */
    private fun projectUtm(latitude: Double, longitude: Double): UtmProjection? {
        if (!latitude.isFinite() || !longitude.isFinite() ||
            latitude !in -80.0..84.0 || longitude !in -180.0..180.0
        ) return null
        var zone = if (longitude == 180.0) 60 else floor((longitude + 180.0) / 6.0).toInt() + 1
        if (latitude >= 56.0 && latitude < 64.0 && longitude >= 3.0 && longitude < 12.0) zone = 32
        if (latitude >= 72.0 && latitude < 84.0) {
            zone = when {
                longitude >= 0.0 && longitude < 9.0 -> 31
                longitude >= 9.0 && longitude < 21.0 -> 33
                longitude >= 21.0 && longitude < 33.0 -> 35
                longitude >= 33.0 && longitude < 42.0 -> 37
                else -> zone
            }
        }
        val lat = Math.toRadians(latitude)
        val lon = Math.toRadians(longitude)
        val central = Math.toRadians((zone - 1) * 6.0 - 177.0)
        val e2 = 0.0066943799901413165
        val ep2 = e2 / (1.0 - e2)
        val sinLat = sin(lat)
        val cosLat = cos(lat)
        val tanLat = tan(lat)
        val n = 6378137.0 / sqrt(1.0 - e2 * sinLat * sinLat)
        val t = tanLat * tanLat
        val c = ep2 * cosLat * cosLat
        val a = cosLat * (lon - central)
        val a2 = a * a
        val e4 = e2 * e2
        val e6 = e4 * e2
        val m = 6378137.0 * (
            (1.0 - e2 / 4.0 - 3.0 * e4 / 64.0 - 5.0 * e6 / 256.0) * lat -
                (3.0 * e2 / 8.0 + 3.0 * e4 / 32.0 + 45.0 * e6 / 1024.0) * sin(2.0 * lat) +
                (15.0 * e4 / 256.0 + 45.0 * e6 / 1024.0) * sin(4.0 * lat) -
                (35.0 * e6 / 3072.0) * sin(6.0 * lat)
            )
        val east = 500_000.0 + 0.9996 * n * (
            a + (1.0 - t + c) * a * a2 / 6.0 +
                (5.0 - 18.0 * t + t * t + 72.0 * c - 58.0 * ep2) * a * a2 * a2 / 120.0
            )
        var north = 0.9996 * (
            m + n * tanLat * (
                a2 / 2.0 + (5.0 - t + 9.0 * c + 4.0 * c * c) * a2 * a2 / 24.0 +
                    (61.0 - 58.0 * t + t * t + 600.0 * c - 330.0 * ep2) * a2 * a2 * a2 / 720.0
                )
            )
        if (latitude < 0.0) north += 10_000_000.0
        return UtmProjection(zone = zone, easting = east, northing = north)
    }
}
