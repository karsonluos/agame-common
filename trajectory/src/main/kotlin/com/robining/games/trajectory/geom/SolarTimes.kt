package com.robining.games.trajectory.geom

import java.util.Calendar
import java.util.Locale
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.tan

/** Solar zenith standards for sunrise, sunset, and twilight calculations. */
public enum class SolarTwilightStandard(public val zenithDegrees: Double) {
    OFFICIAL(90.833),
    CIVIL(96.0),
    NAUTICAL(102.0),
    ASTRONOMICAL(108.0),
}

/**
 * Pure Kotlin/JVM NOAA/Almanac sunrise, sunset, and sunset azimuth calculator
 * (aligned with `hgame-common:trajectory` `SolarTimes` and iOS solar calculations).
 */
public object SolarTimes {
    /** Approximate compass azimuth (degrees `[0, 360)`) of sunset, or `null` in polar day/night. */
    public fun sunsetAzimuth(latitude: Double, dayOfYear: Int): Double? {
        if (!latitude.isFinite() || abs(latitude) >= 89.5) return null
        val rad = Math.PI / 180.0
        val declination = 23.44 * sin(rad * (360.0 / 365.0) * (284 + dayOfYear))
        val cosHour = -tan(rad * latitude) * tan(rad * declination)
        if (cosHour !in -1.0..1.0) return null
        val cosine = (sin(rad * declination) / cos(rad * latitude)).coerceIn(-1.0, 1.0)
        return 360.0 - Math.toDegrees(acos(cosine))
    }

    /** Convenience overload reading [Calendar.DAY_OF_YEAR] from [calendar]. */
    public fun sunsetAzimuth(latitude: Double, calendar: Calendar): Double? =
        sunsetAzimuth(latitude, calendar.get(Calendar.DAY_OF_YEAR))

    /**
     * Computes local minutes since midnight (`[0, 1439]`) for sunrise (`rising = true`) or sunset
     * (`rising = false`), or returns `null` during polar day/night or invalid coordinates.
     */
    public fun calculateLocalMinutes(
        latitude: Double,
        longitude: Double,
        dayOfYear: Int,
        utcOffsetHours: Double,
        rising: Boolean,
        standard: SolarTwilightStandard = SolarTwilightStandard.OFFICIAL,
    ): Int? {
        if (!latitude.isFinite() || !longitude.isFinite() || !utcOffsetHours.isFinite() ||
            latitude !in -90.0..90.0 || longitude !in -180.0..180.0
        ) {
            return null
        }
        fun sinDeg(x: Double): Double = sin(Math.toRadians(x))
        fun cosDeg(x: Double): Double = cos(Math.toRadians(x))
        fun norm(x: Double, max: Double): Double = ((x % max) + max) % max

        val day = dayOfYear.toDouble()
        val longitudeHours = longitude / 15.0
        val t = day + ((if (rising) 6.0 else 18.0) - longitudeHours) / 24.0
        val meanAnomaly = 0.9856 * t - 3.289
        val sunLongitude = norm(
            meanAnomaly + 1.916 * sinDeg(meanAnomaly) + 0.020 * sinDeg(2.0 * meanAnomaly) + 282.634,
            360.0,
        )
        var ascension = norm(Math.toDegrees(atan(0.91764 * tan(Math.toRadians(sunLongitude)))), 360.0)
        ascension = (ascension + floor(sunLongitude / 90.0) * 90.0 - floor(ascension / 90.0) * 90.0) / 15.0
        val sinDeclination = 0.39782 * sinDeg(sunLongitude)
        val cosDeclination = cos(asin(sinDeclination))
        val cosineHour = (cosDeg(standard.zenithDegrees) - sinDeclination * sinDeg(latitude)) /
            (cosDeclination * cosDeg(latitude))
        if (!cosineHour.isFinite() || cosineHour !in -1.0..1.0) return null
        val angle = Math.toDegrees(acos(cosineHour))
        val hour = (if (rising) 360.0 - angle else angle) / 15.0
        val utc = norm(hour + ascension - 0.06571 * t - 6.622 - longitudeHours, 24.0)
        return (norm(utc + utcOffsetHours, 24.0) * 60.0).roundToInt() % (24 * 60)
    }

    /** Formats local sunrise/sunset time as `H:mm` (e.g. `5:25`, `20:31`), or `null` if unavailable. */
    public fun format(
        latitude: Double,
        longitude: Double,
        calendar: Calendar,
        rising: Boolean,
        standard: SolarTwilightStandard = SolarTwilightStandard.OFFICIAL,
        locale: Locale = Locale.getDefault(),
    ): String? {
        val offsetHours = calendar.timeZone.getOffset(calendar.timeInMillis) / 3_600_000.0
        val localMinutes = calculateLocalMinutes(
            latitude = latitude,
            longitude = longitude,
            dayOfYear = calendar.get(Calendar.DAY_OF_YEAR),
            utcOffsetHours = offsetHours,
            rising = rising,
            standard = standard,
        ) ?: return null
        return String.format(locale, "%d:%02d", localMinutes / 60, localMinutes % 60)
    }
}
