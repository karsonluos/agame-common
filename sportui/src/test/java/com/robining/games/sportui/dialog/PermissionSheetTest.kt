package com.robining.games.sportui.dialog

import org.junit.Assert.*
import org.junit.Test

class PermissionSheetTest {
    @Test fun requiredItemsAndBusyStateControlContinuation() {
        assertFalse(canContinuePermissions(emptyList(), false))
        assertFalse(canContinuePermissions(listOf(true to false, false to true), false))
        assertFalse(canContinuePermissions(listOf(true to true), true))
        assertTrue(canContinuePermissions(listOf(true to true, false to false), false))
    }
}
