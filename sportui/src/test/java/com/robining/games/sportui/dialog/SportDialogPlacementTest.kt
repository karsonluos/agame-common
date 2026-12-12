package com.robining.games.sportui.dialog

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SportDialogPlacementTest {
    @Test fun screenAnchorNeverAddsStatusBarTwice() {
        assertEquals(152, SportDialogPlacement.Dropdown(52.dp).menuTopPx(48, 104))
        assertEquals(104, SportDialogPlacement.Popup(104).menuTopPx(48, 104))
        assertEquals(0, SportDialogPlacement.Popup(0).menuTopPx(48, 104))
    }

    @Test fun unanchoredMenusAndSheetsHaveNoTopOffset() {
        assertNull(SportDialogPlacement.Popup(null).menuTopPx(48, 104))
        assertNull(SportDialogPlacement.Popup(-1).menuTopPx(48, 104))
        assertNull(SportDialogPlacement.Bottom.menuTopPx(48, 104))
        assertNull(SportDialogPlacement.Center.menuTopPx(48, 104))
    }
}
