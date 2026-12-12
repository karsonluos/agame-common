package com.robining.games.sportcore

import org.junit.Assert.assertEquals
import org.junit.Test

class PermissionPolicyTest {
    private val flags = listOf(false, true)

    @Test fun onlyIsolatedChannelDenialNavigatesToChannel() {
        for (runtime in flags) for (app in flags) for (channel in flags) {
            assertEquals(runtime && app && !channel,
                notificationDestination(runtime, app, channel) == NotificationDestination.CHANNEL)
        }
    }

    @Test fun stalePrerequisitesAndAlreadyGrantedRowsCannotLaunch() {
        for (granted in flags) for (settings in flags) for (confirm in flags) {
            assertEquals(PermissionRowAction.REFRESH, permissionRowAction(false, granted, settings, confirm))
            assertEquals(PermissionRowAction.REFRESH, permissionRowAction(true, true, settings, confirm))
        }
    }

    @Test fun confirmSettingsIsNotConsentToASystemPrompt() {
        assertEquals(PermissionRowAction.REQUEST_SYSTEM, permissionRowAction(true, false, false, false))
        assertEquals(PermissionRowAction.EXPLAIN_SETTINGS, permissionRowAction(true, false, true, false))
        assertEquals(PermissionRowAction.OPEN_SETTINGS, permissionRowAction(true, false, true, true))
        assertEquals(PermissionRowAction.REFRESH, permissionRowAction(true, false, false, true))
    }
}
