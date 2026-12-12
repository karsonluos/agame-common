package com.robining.games.sportui.settings

import android.Manifest.permission.*
import org.junit.Assert.*
import org.junit.Test

class SportPermissionPlanTest {
    private val location = listOf(ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION)

    @Test fun emptyAndSatisfiedRequestsNeedNoHistory() {
        for (keys in listOf(emptyList(), location)) {
            val plan = resolvePermissionPlan(keys, false, { true }) { error("already granted") }
            assertTrue(plan.satisfied)
            assertFalse(plan.opensSettings)
            assertTrue(plan.runtimePermissions.isEmpty())
        }
    }

    @Test fun approximateGrantSufficesOnlyForOptedInPurposes() {
        val granted = { key: String -> key == ACCESS_COARSE_LOCATION }
        val approximate = resolvePermissionPlan(location, true, granted) { error("satisfied") }
        assertTrue(approximate.satisfied)
        assertTrue(approximate.runtimePermissions.isEmpty())
        val upgrade = resolvePermissionPlan(location, false, granted) { false }
        assertFalse(upgrade.satisfied)
        assertEquals(listOf(ACCESS_FINE_LOCATION), upgrade.missing)
        assertEquals(location, upgrade.runtimePermissions)
        val first = resolvePermissionPlan(location, false, granted) { true }
        assertTrue(first.upgradingPrecision)
        assertEquals(location, first.runtimePermissions)
        assertTrue(resolvePermissionPlan(location, false, granted, { true }) { true }.opensSettings)
        assertFalse(resolvePermissionPlan(location, false, granted, { true }) { false }.opensSettings)
    }

    @Test fun onlyBlockedMissingPermissionsNeedSettings() {
        val keys = listOf(CAMERA, POST_NOTIFICATIONS, CAMERA)
        val first = resolvePermissionPlan(keys, false, { false }) { it == CAMERA }
        assertFalse(first.opensSettings)
        assertEquals(listOf(POST_NOTIFICATIONS), first.runtimePermissions)
        val retry = resolvePermissionPlan(keys, false, { it == POST_NOTIFICATIONS }) { true }
        assertTrue(retry.opensSettings)
        assertTrue(retry.runtimePermissions.isEmpty())
    }

    @Test fun coarseNeverUpgradesAndFineKeepsCompanionAndOtherItems() {
        assertEquals(listOf(ACCESS_COARSE_LOCATION), sportRuntimePermissionBatch(listOf(ACCESS_COARSE_LOCATION)))
        assertEquals(location + CAMERA, sportRuntimePermissionBatch(listOf(CAMERA, ACCESS_FINE_LOCATION, CAMERA)))
    }

    @Test(expected = IllegalArgumentException::class)
    fun backgroundCannotBeBundledWithForegroundEvenIfAlreadyGranted() {
        resolvePermissionPlan(location + ACCESS_BACKGROUND_LOCATION, true, { true }) { false }
    }

    @Test fun onlyUnblockedRequestsUseTheRuntimeDialog() {
        for (granted in 0..3) for (blocked in 0..3) for (any in listOf(false, true)) {
            fun inMask(mask: Int, key: String) = (mask and (1 shl location.indexOf(key))) != 0
            val plan = resolvePermissionPlan(location, any, { inMask(granted, it) }, { true }, { inMask(blocked, it) })
            val ok = granted == 3 || (any && granted != 0)
            assertEquals(ok, plan.satisfied)
            assertEquals(!ok && (granted or blocked) == 3, plan.opensSettings)
            assertEquals(!ok && (granted or blocked) != 3, plan.runtimePermissions.isNotEmpty())
        }
    }
}
