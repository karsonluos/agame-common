package com.robining.games.trajectory.geom

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

class GeodesyAndSolarTest {

    @Test
    fun utmMatchesProjReferenceAndSpecialZones() {
        val sample = requireNotNull(UtmProjection.project(33.3, 44.4))
        assertEquals(38, sample.zone)
        assertEquals(444140.54, sample.easting, 0.02)
        assertEquals(3684706.36, sample.northing, 0.02)
        assertEquals("UTM 38N 444140.5 3684706.4", UtmProjection.format(33.3, 44.4))

        assertEquals(60, requireNotNull(UtmProjection.project(0.0, 180.0)).zone)
        assertEquals(1, requireNotNull(UtmProjection.project(0.0, -180.0)).zone)
        assertEquals(32, requireNotNull(UtmProjection.project(60.0, 4.0)).zone)
        assertEquals(33, requireNotNull(UtmProjection.project(76.0, 12.0)).zone)
        assertEquals(35, requireNotNull(UtmProjection.project(76.0, 25.0)).zone)
        assertEquals(37, requireNotNull(UtmProjection.project(76.0, 35.0)).zone)
        assertNull(UtmProjection.project(85.0, 0.0))
        assertNull(UtmProjection.project(-81.0, 0.0))
    }

    @Test
    fun mgrsFormatsFullAndPairStrings() {
        assertEquals("MGRS 38SMB 44140 84706", MgrsProjection.format(33.3, 44.4))
        assertEquals("MGRS 32CMS 43247 28161", MgrsProjection.format(-79.9, 6.1))
        assertEquals("MGRS 31NEA 00000 00000", MgrsProjection.format(0.0, 3.0))
        assertEquals("A 00000" to "E 00000", MgrsProjection.formatPair(0.0, 3.0))
        assertEquals("F 00000" to "N 00000", MgrsProjection.formatPair(0.0, 9.0))
        assertEquals("--" to "--", MgrsProjection.formatPair(Double.NaN, 3.0))
    }

    @Test
    fun coordinateFormatterMatchesSignedAndHemisphereConventions() {
        assertEquals("-73°59'7\"", CoordinateFormatter.formatSigned(-73.9854, GeoCoordinateFormat.DEGREES_MINUTES_SECONDS, Locale.US))
        assertEquals("-73°59.124'", CoordinateFormatter.formatSigned(-73.9854, GeoCoordinateFormat.DEGREES_MINUTES, Locale.US))
        assertEquals("-73.985°", CoordinateFormatter.formatSigned(-73.9854, GeoCoordinateFormat.DECIMAL_DEGREES, Locale.US))
        assertEquals("37°20'22\"N" to "121°59'17\"W", CoordinateFormatter.formatDmsPairWithHemisphere(37.33944, -121.98805))
        assertEquals("--" to "--", CoordinateFormatter.formatDmsPairWithHemisphere(0.0, 0.0))
        val almostEleven = 10.0 + (59 * 60 + 59.7) / 3600.0
        assertEquals("11°0'0\"N" to "0°30'0\"E", CoordinateFormatter.formatDmsPairWithHemisphere(almostEleven, 0.5))
    }

    @Test
    fun solarTimesComputesSunriseSunsetTwilightAndAzimuth() {
        val ny = Calendar.getInstance(TimeZone.getTimeZone("America/New_York")).apply {
            set(2026, Calendar.JUNE, 21, 12, 0, 0)
        }
        assertEquals("5:25", SolarTimes.format(40.7128, -74.0060, ny, true, locale = Locale.US))
        assertEquals("20:31", SolarTimes.format(40.7128, -74.0060, ny, false, locale = Locale.US))

        val utc = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            set(2026, Calendar.JUNE, 21, 12, 0, 0)
        }
        assertNull(SolarTimes.format(89.0, 0.0, utc, true))

        val rises = SolarTwilightStandard.entries.map {
            requireNotNull(SolarTimes.calculateLocalMinutes(40.7128, -74.0060, ny.get(Calendar.DAY_OF_YEAR), -4.0, true, it))
        }
        assertTrue(rises.zipWithNext().all { (later, earlier) -> later > earlier })

        val eq = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
            set(2026, Calendar.MARCH, 20, 12, 0, 0)
        }
        assertEquals(270.0, requireNotNull(SolarTimes.sunsetAzimuth(0.0, eq)), 2.0)
        assertNull(SolarTimes.sunsetAzimuth(80.0, utc))
    }
}
