package com.robining.games.sportui.settings

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import com.robining.games.sportui.theme.SportDarkPalette
import com.robining.games.sportui.theme.SportLightPalette
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SportSettingsHeaderTest {
    @Test fun textIsLegibleOnBothPagePalettesAndTheFieldStaysDistinct() {
        for (palette in listOf(SportLightPalette, SportDarkPalette)) {
            assertNotEquals(palette.settingsCard, palette.settingsField)
            val text = palette.onSurface.luminance()
            for (color in listOf(palette.background, palette.settingsCard, palette.settingsField, palette.glassSurface)) {
                val background = color.luminance()
                assertTrue((maxOf(background, text) + .05f) / (minOf(background, text) + .05f) >= 4.5f)
            }
        }
    }

    @Test fun editingDefersWritesAndFocusLossDoesNotDoubleCommitOnExit() {
        val draft = NumberSettingDraft()
        val saved = mutableListOf<String>()
        draft.finish { saved += it }
        draft.edit("1")
        draft.edit("12")
        draft.edit("12x")
        assertEquals("12", draft.text)
        assertTrue(saved.isEmpty())
        draft.finish { saved += it }
        draft.finish { saved += it }
        assertEquals(listOf("12"), saved)
        draft.edit("")
        draft.finish { saved += it }
        assertEquals(listOf("12", ""), saved)
    }

    @Test fun hostPaletteOverridesAreRespected() {
        val custom = SportLightPalette.copy(surface = Color.Green, surfaceAlt = Color.Red, background = Color.Blue)
        assertEquals(Color.Green, custom.settingsCard)
        assertEquals(Color.Blue, custom.settingsField)
        assertEquals(Color.Red, custom.copy(isLight = false).settingsCard)
        assertEquals(Color.Green, custom.copy(isLight = false).settingsField)
    }
}
