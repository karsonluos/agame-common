package com.robining.games.sportui.settings

import org.junit.Assert.*
import org.junit.Test

class SportNotificationStateTest {
    @Test fun runtimeVsSystemSettings() {
        val flags = listOf(false, true)
        for (runtime in flags) for (app in flags) for (channel in flags) {
            val state = SportNotificationState(runtime, app, channel)
            assertEquals(runtime && app && channel, state.ready)
            assertEquals(!runtime, state.status == SportPermissionUiStatus.OFF)
            assertEquals(runtime && (!app || !channel), state.status == SportPermissionUiStatus.NEEDS_SETTINGS)
            assertEquals(runtime && app && !channel, state.channelBlockedOnly)
        }
    }
}
