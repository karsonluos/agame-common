package com.robining.games.sportui.settings

import com.robining.games.sportcore.PermissionRowAction
import android.Manifest.permission.*
import com.robining.games.sportui.settings.SportPermissionKind.*
import org.junit.Assert.*
import org.junit.Test

class SportPermissionChecklistTest {
    @Test fun onlyDisclosedCameraRowsUseTheBuiltInRequest() {
        val camera = SportPermissionItem(SportPermissionKind.CAMERA, "Camera", "Take marker photos")
        assertTrue(camera.requestsCameraFromRow())
        assertFalse(camera.copy(description = "  ").requestsCameraFromRow())
        assertFalse(camera.copy(onClick = {}).requestsCameraFromRow())
        assertFalse(camera.copy(kind = NOTIFICATION).requestsCameraFromRow())
    }

    @Test fun onlyTheVisibleDestinationCanLaunch() {
        assertEquals(PermissionRowAction.REQUEST_SYSTEM, checklistAction(true, false, false, false))
        assertEquals(PermissionRowAction.OPEN_SETTINGS, checklistAction(true, false, true, true))
        assertEquals(PermissionRowAction.REFRESH, checklistAction(true, false, true, false))
        assertEquals(PermissionRowAction.REFRESH, checklistAction(true, false, false, true))
        assertEquals(PermissionRowAction.REFRESH, checklistAction(false, false, true, true))
        assertEquals(PermissionRowAction.REFRESH, checklistAction(true, true, false, false))
    }

    private fun row(kind: SportPermissionKind) = SportPermissionCheck(kind, "title", "purpose")

    @Test fun locationIsPairedAndBackgroundNeverSharesTheBatch() {
        for (sdk in 23..37) {
            assertEquals(listOf(ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION), checklistPermissions(LOCATION, sdk))
            assertEquals(if (sdk < 29) emptyList() else listOf(ACCESS_BACKGROUND_LOCATION),
                checklistPermissions(BACKGROUND_LOCATION, sdk))
        }
    }

    @Test fun onlyRequestApplicableDangerousPermissions() {
        for (sdk in 23..37) {
            assertEquals(if (sdk < 33) emptyList() else listOf(POST_NOTIFICATIONS),
                checklistPermissions(NOTIFICATION, sdk))
            assertEquals(if (sdk < 29) emptyList() else listOf(android.Manifest.permission.ACTIVITY_RECOGNITION),
                checklistPermissions(SportPermissionKind.ACTIVITY_RECOGNITION, sdk))
            assertEquals(listOf(android.Manifest.permission.CAMERA), checklistPermissions(SportPermissionKind.CAMERA, sdk))
        }
    }

    @Test fun invalidConfigurationsAreRejected() {
        validateChecklist(listOf(row(LOCATION), row(BACKGROUND_LOCATION)))
        validateChecklist(listOf(row(NOTIFICATION), row(SportPermissionKind.ACTIVITY_RECOGNITION)))
        assertThrows(IllegalArgumentException::class.java) { validateChecklist(emptyList()) }
        assertThrows(IllegalArgumentException::class.java) { validateChecklist(listOf(row(BACKGROUND_LOCATION))) }
        assertThrows(IllegalArgumentException::class.java) { validateChecklist(listOf(row(LOCATION), row(LOCATION))) }
        assertThrows(IllegalArgumentException::class.java) { row(AUTO_START) }
        assertThrows(IllegalArgumentException::class.java) { SportPermissionCheck(LOCATION, "title", " ") }
    }
}
