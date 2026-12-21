package com.robining.games.sportui

import com.robining.games.map.MapCoordinate
import com.robining.games.sportui.about.SportAboutConfig
import com.robining.games.sportui.format.SportAltitudeUnit
import com.robining.games.sportui.format.SportCoordinateFormat
import com.robining.games.sportui.format.SportDistanceUnit
import com.robining.games.sportui.format.SportSpeedUnit
import com.robining.games.sportui.format.SportUnitFormatter
import com.robining.games.sportui.map.SportAltitudeQueryConfig
import com.robining.games.sportui.map.SportMapEngineOption
import com.robining.games.sportui.map.SportMapSearchConfig
import com.robining.games.sportui.map.SportMarkerGuideConfig
import com.robining.games.sportui.map.SportMarkersConfig
import com.robining.games.sportui.map.smoothHeadingBearing
import com.robining.games.sportui.settings.SportPermissionGroup
import com.robining.games.sportui.settings.SportPermissionItem
import com.robining.games.sportui.settings.SportPermissionKind
import com.robining.games.sportui.theme.SportDarkPalette
import com.robining.games.sportui.theme.SportLightPalette
import com.robining.games.sportui.tracks.SportExportFormatOption
import com.robining.games.sportui.tracks.SportReplayMode
import com.robining.games.sportui.tracks.SportTrackGeometry
import com.robining.games.sportui.tracks.SportRetraceLocation
import com.robining.games.sportui.tracks.liveSpeedMps
import com.robining.games.sportui.tracks.retraceSecondsLeft
import com.robining.games.sportui.tracks.SportTrackReplayConfig
import com.robining.games.sportui.tracks.SportTrackRetraceConfig
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SportUiModelsTest {

    @Test
    fun retraceUsesLiveSpeedAndRecomputesTimeInEachDirection() {
        val route = listOf(0.0, 0.001, 0.004).map { MapCoordinate(it, 1.0) }
        val fix = SportRetraceLocation(route[1], 0.0)
        fun seconds(toEnd: Boolean, location: SportRetraceLocation): Long? {
            val progress = SportTrackGeometry.retraceProgress(route, listOf(true, false, false), 0.001, 1.0, toEnd)
            return retraceSecondsLeft(progress?.remainingMeters, location.liveSpeedMps(), 1.0)
        }
        assertEquals(0.0, fix.liveSpeedMps()!!, 0.0)
        assertEquals(111L, seconds(false, fix))
        assertEquals(333L, seconds(true, fix))
        assertEquals(166L, seconds(true, fix.copy(speedMetersPerSecond = 2.0)))
        assertNull(fix.copy(speedMetersPerSecond = Double.NaN).liveSpeedMps())
        assertNull(retraceSecondsLeft(100.0, 0.0, null))
        assertNull(retraceSecondsLeft(null, 2.0, 1.0))
    }

    @Test
    fun darkAndLightPalettesExposeExpectedPolarity() {
        assertFalse(SportDarkPalette.isLight)
        assertTrue(SportLightPalette.isLight)
    }

    @Test
    fun smoothHeadingBearingWrapsAcrossNorthShortestPath() {
        val next = smoothHeadingBearing(current = 355.0, target = 5.0, dtSeconds = 0.05)
        assertTrue("Expected wrap toward 5° from 355°, got $next", next > 355.0 || next < 5.0)
    }

    @Test
    fun configurablePermissionMapAndScreenConfigsHoldHostOptions() {
        val group = SportPermissionGroup(
            title = "Location",
            items = listOf(
                SportPermissionItem(
                    kind = SportPermissionKind.LOCATION,
                    title = "Location",
                    description = "Track speed and route",
                ),
            ),
        )
        assertEquals(1, group.items.size)
        assertEquals(SportPermissionKind.LOCATION, group.items.first().kind)

        val engines = listOf(
            SportMapEngineOption(id = "mapbox", title = "Mapbox"),
            SportMapEngineOption(id = "osm", title = "OpenStreetMap", locked = true),
            SportMapEngineOption(id = "openfreemap", title = "OpenFreeMap"),
        )
        assertEquals(listOf("mapbox", "osm", "openfreemap"), engines.map { it.id })

        val about = SportAboutConfig(appName = "Sport Demo", versionLabel = "v1.0.0")
        assertEquals("Sport Demo", about.appName)

        val replayConfig = SportTrackReplayConfig(
            enabledModes = listOf(SportReplayMode.PLAY, SportReplayMode.CHART),
            speedMultipliers = listOf(1, 4, 8),
        )
        assertEquals(2, replayConfig.enabledModes.size)
        assertEquals(listOf(1, 4, 8), replayConfig.speedMultipliers)

        assertTrue(SportTrackRetraceConfig().allowDirectionSwitch)
        assertTrue(SportMarkerGuideConfig().showTrackingModeToggle)
        assertTrue(SportAltitudeQueryConfig().enableMapPick)
        assertTrue(SportMapSearchConfig().enableCoordinateParsing)
        assertTrue(SportMarkersConfig().enableCategoryChips)

        val exportOption = SportExportFormatOption(id = "gpx", title = "GPX", fileExtension = "gpx", locked = false)
        assertEquals("gpx", exportOption.fileExtension)
    }

    @Test
    fun unitFormatterConvertsSpeedDistanceDurationPaceAltitudeAndAllCoordinateFormats() {
        assertEquals(10.0, SportUnitFormatter.convertSpeed(36.0, SportSpeedUnit.MPS), 0.001)
        assertEquals(328.084, SportUnitFormatter.convertAltitude(100.0, SportAltitudeUnit.FEET), 0.01)
        assertEquals("45.6 m", SportUnitFormatter.formatAltitude(45.64, SportAltitudeUnit.METERS))
        assertEquals("125 m", SportUnitFormatter.formatAltitude(125.4, SportAltitudeUnit.METERS))
        assertEquals("850" to "m", SportUnitFormatter.formatDistance(850.0, SportDistanceUnit.KILOMETERS))
        assertEquals("2.5" to "km", SportUnitFormatter.formatDistance(2500.0, SportDistanceUnit.KILOMETERS))
        assertEquals("05'23\"", SportUnitFormatter.formatDuration(323L))
        assertEquals("1h 05'23\"", SportUnitFormatter.formatDuration(3923L))
        assertEquals("5:00", SportUnitFormatter.formatPace(12.0, metric = true))
        assertEquals("--", SportUnitFormatter.formatPace(0.0, metric = true))

        assertTrue(SportUnitFormatter.formatCoordinate(39.908823, 116.397470, SportCoordinateFormat.DMS).contains("N"))
        val utm = SportUnitFormatter.formatCoordinatePair(39.908823, 116.397470, SportCoordinateFormat.UTM)
        assertTrue("Expected zone 50N in UTM northing, got ${utm.first}", utm.first.startsWith("50N"))
        assertTrue("Expected E prefix in UTM easting, got ${utm.second}", utm.second.startsWith("E "))

        val mgrs = SportUnitFormatter.formatCoordinatePair(39.908823, 116.397470, SportCoordinateFormat.MGRS)
        assertFalse(mgrs.first == "---")
        assertFalse(mgrs.second == "---")

        assertEquals("---", SportUnitFormatter.formatCoordinate(Double.NaN, 116.0))
    }

    @Test
    fun parseCoordinateAcceptsDecimalAndHemisphereInputs() {
        val plain = SportUnitFormatter.parseCoordinate("39.9088, 116.3975")
        assertNotNull(plain)
        assertEquals(39.9088, plain!!.latitude, 1e-6)
        assertEquals(116.3975, plain.longitude, 1e-6)

        val swapped = SportUnitFormatter.parseCoordinate("116.3975E 39.9088N")
        assertNotNull(swapped)
        assertEquals(39.9088, swapped!!.latitude, 1e-6)
        assertEquals(116.3975, swapped.longitude, 1e-6)

        val southern = SportUnitFormatter.parseCoordinate("33.8688S, 151.2093E")
        assertNotNull(southern)
        assertEquals(-33.8688, southern!!.latitude, 1e-6)
        assertEquals(151.2093, southern.longitude, 1e-6)

        assertNull(SportUnitFormatter.parseCoordinate("Beijing"))
        assertNull(SportUnitFormatter.parseCoordinate("95.0, 116.0"))
    }

    @Test
    fun trackGeometryComputesPlaybackTimelineRetraceAndGuidance() {
        val timeline = SportTrackGeometry.playbackTimeline(
            timestampsMillis = listOf(0L, 10_000L, 120_000L, 130_000L),
            segmentStarts = listOf(true, false, true, false),
            maxPauseSeconds = 10.0,
        )
        assertEquals(0.0, timeline[0], 1e-6)
        assertEquals(10.0, timeline[1], 1e-6)
        assertEquals(20.0, timeline[2], 1e-6) // capped at 10s across segment gap
        assertEquals(30.0, timeline[3], 1e-6)
        assertEquals(1.5f, SportTrackGeometry.playbackIndexAt(timeline, 15.0), 1e-4f)

        val route = listOf(
            MapCoordinate(39.9000, 116.4000),
            MapCoordinate(39.9010, 116.4000),
            MapCoordinate(39.9020, 116.4000),
        )
        val retraceToEnd = SportTrackGeometry.retraceProgress(
            points = route,
            segmentStarts = listOf(true, false, false),
            currentLat = 39.9010,
            currentLng = 116.4000,
            toEnd = true,
        )
        assertNotNull(retraceToEnd)
        assertEquals(1, retraceToEnd!!.nearestIndex)
        assertFalse(retraceToEnd.arrived)
        assertTrue(retraceToEnd.remainingMeters > 90.0)

        val guidance = SportTrackGeometry.guidanceGeometry(39.9000, 116.4000, 39.9010, 116.4000)
        assertNotNull(guidance)
        assertTrue(guidance!!.distanceMeters in 100.0..120.0)
        assertEquals(0.0, guidance.bearingDegrees!!, 0.5)
        assertTrue(SportTrackGeometry.isMovingAway(previousMeters = 120.0, currentMeters = 140.0))
        assertFalse(SportTrackGeometry.isMovingAway(previousMeters = 120.0, currentMeters = 125.0))
    }

    @Test
    fun dateWheelDaysInMonthHandlesLeapYearsAndBuiltInCheckInBackgrounds() {
        assertEquals(29, com.robining.games.sportui.picker.daysInMonth(2024, 2))
        assertEquals(28, com.robining.games.sportui.picker.daysInMonth(2026, 2))
        assertEquals(30, com.robining.games.sportui.picker.daysInMonth(2026, 4))
        assertEquals(31, com.robining.games.sportui.picker.daysInMonth(2026, 12))
        assertEquals(4, com.robining.games.sportui.checkin.SportCheckInDefaults.builtInBackgrounds.size)
        assertTrue(com.robining.games.sportui.map.SportMapEngineDefaults.previewResFor("mapbox") != 0)
        assertTrue(com.robining.games.sportui.map.SportMapEngineDefaults.previewResFor("openfreemap") != 0)
        assertTrue(com.robining.games.sportui.map.SportMapEngineDefaults.previewResFor("osm") != 0)
        assertTrue(com.robining.games.sportui.map.SportMapEngineDefaults.previewResFor("google") != 0)
    }
}
