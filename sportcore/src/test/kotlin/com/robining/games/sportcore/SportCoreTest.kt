package com.robining.games.sportcore

import org.junit.Assert.*
import org.junit.Test

class SportCoreTest {
    @Test fun permissionRoutingRequiresEvidenceBeforeUsingSettings() {
        assertFalse(needsPermissionSettings(false, false))
        assertFalse(needsPermissionSettings(true, true))
        assertTrue(needsPermissionSettings(true, false))
        assertEquals(PermissionRequestAction.COMPLETE, decidePermissionRequestAction(true, 0, true))
        assertEquals(PermissionRequestAction.REQUEST_SYSTEM, decidePermissionRequestAction(false, 1, false))
        assertEquals(PermissionRequestAction.OPEN_SETTINGS, decidePermissionRequestAction(false, 0, false))
        assertEquals(PermissionRequestAction.OPEN_SETTINGS, decidePermissionRequestAction(false, 1, true))
    }

    @Test fun navigationUsesNativeIdsAfterReordering() {
        val profile = SportProfile(listOf("b", "c", "a"), "c", 1L, AltitudeAccess.HOST)
        val nav = SportNavigation(profile, listOf("a", "b", "c", "hidden"), "b")
        assertEquals(listOf(1, 2, 0), nav.tabOrder)
        assertTrue(nav.isMap(1))
        assertFalse(nav.isMap(0))
        assertEquals(2, nav.launchTab())
        assertEquals(0, nav.launchTab(0, 1))
        assertEquals(0, nav.launchTab(-1, 0))
        assertEquals(2, nav.launchTab(3, 99))
        assertFalse(nav.shouldSwitch(1, 1))
        assertFalse(nav.shouldSwitch(0, 3))
        assertTrue(nav.shouldSwitch(0, 2))
    }

    @Test fun navigationValidatesNativeRegistration() {
        val profile = SportProfile(listOf("a"), "a", 1L, AltitudeAccess.HOST)
        assertFalse(SportNavigation(profile, listOf("a")).isMap(-1))
        assertTrue(runCatching { SportNavigation(profile, listOf("a"), "b") }.isFailure)
        assertTrue(runCatching { SportNavigation(profile, listOf("a", "b", "b")) }.isFailure)
    }

    @Test fun coordinateInputUsesFiniteDecimalDegrees() {
        assertEquals(-0.25, AltitudeQueryController.parseCoordinate(" -.25 "))
        assertEquals(180.0, AltitudeQueryController.parseCoordinate("+1.8e2"))
        for (text in listOf("", " ", "1d", "0x1.0p0", "NaN", "1e999", "Infinity", "12,34")) {
            assertNull(text, AltitudeQueryController.parseCoordinate(text))
        }
    }

    @Test fun routesAreStableAndValidated() {
        val routes = mutableListOf("history", "map")
        val profile = SportProfile(routes, "map", 3, AltitudeAccess.BALANCE_OR_PREMIUM)
        routes.clear()
        assertEquals(1, profile.startIndex)
        assertEquals(listOf(2, 0), profile.tabOrder(listOf("map", "other", "history")))
        assertTrue(runCatching { profile.tabOrder(listOf("map")) }.isFailure)
        assertTrue(runCatching { profile.tabOrder(listOf("history", "map", "map")) }.isFailure)
        for (tabs in listOf(emptyList(), listOf("a", "a"), listOf("a", ""), listOf("b"))) {
            assertTrue(runCatching { SportProfile(tabs, "a", 1, AltitudeAccess.HOST) }.isFailure)
        }
    }

    @Test fun accessIsSeparateFromCounterStorage() {
        for (access in AltitudeAccess.entries) {
            val profile = SportProfile(listOf("map"), "map", 2, access)
            assertTrue(profile.canRecord(false, 1))
            assertFalse(profile.canRecord(false, 2))
            assertTrue(profile.canRecord(true, 10))
            assertTrue(profile.canQueryAltitude(true))
            assertEquals(access != AltitudeAccess.PREMIUM, profile.canQueryAltitude(false, 1))
            assertEquals(access == AltitudeAccess.HOST, profile.canQueryAltitude(false))
        }
        assertFalse(withinFreeLimit(false, 0, 0))
        assertFalse(withinFreeLimit(false, -1, 2))
    }

    @Test fun supersededSelectionCannotSpendQuota() {
        val queries = AltitudeQueryController()
        val auto = queries.begin()
        queries.invalidate()
        assertFalse(queries.complete(auto, 12.0) { fail() })
        val manual = queries.begin()
        assertTrue(queries.complete(manual, -1.0) { assertEquals(-1.0, it!!, 0.0) })
        assertFalse(queries.complete(manual, -1.0) { fail() })
    }

    @Test fun cameraAndUpgradeDependOnSelectionSource() {
        assertNull(AltitudeSource.MAP.zoom())
        assertEquals(13.5, AltitudeSource.AUTOMATIC.zoom()!!, 0.0)
        assertFalse(AltitudeSource.AUTOMATIC.promptOnLimit)
        for (source in listOf(AltitudeSource.INPUT, AltitudeSource.CURRENT, AltitudeSource.MARKER)) {
            assertTrue(source.promptOnLimit)
            assertEquals(15.5, source.zoom()!!, 0.0)
        }
        assertTrue(AltitudeSource.MAP.promptOnLimit)
    }

    @Test fun onlyNewestResultCommitsOnce() {
        val queries = AltitudeQueryController()
        val old = queries.begin()
        val latest = queries.begin()
        val accepted = mutableListOf<Double?>()
        assertFalse(queries.complete(old, 12.0) { fail() })
        assertTrue(queries.complete(latest, 0.0) { accepted.add(it) })
        assertFalse(queries.complete(latest, 3.0) { fail() })
        for (value in listOf(-12.0, null, Double.NaN, Double.POSITIVE_INFINITY)) {
            queries.complete(queries.begin(), value) { accepted.add(it) }
        }
        assertEquals(listOf(0.0, -12.0, null, null, null), accepted)
        val pending = queries.begin()
        queries.invalidate()
        assertFalse(queries.complete(pending, 2.0) { fail() })
        assertTrue(AltitudeQueryController.validPoint(-90.0, 180.0))
        assertFalse(AltitudeQueryController.validPoint(Double.NaN, 0.0))
    }

    @Test fun ownershipTracksVisibilityAndRecorder() {
        assertEquals(WorkoutUiLocationSource.NONE, workoutUiLocationSource(false, true, true, true))
        assertEquals(WorkoutUiLocationSource.NONE, workoutUiLocationSource(true, true, false, false))
        assertEquals(WorkoutUiLocationSource.PREVIEW, workoutUiLocationSource(true, true, true, false))
        assertEquals(WorkoutUiLocationSource.TRACKING_SERVICE, workoutUiLocationSource(true, true, false, true))
    }
}
