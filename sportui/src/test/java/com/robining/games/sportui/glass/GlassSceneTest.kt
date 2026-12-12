package com.robining.games.sportui.glass

import androidx.compose.ui.graphics.Color
import org.junit.Assert.*
import org.junit.Test

class GlassSceneTest {
    @Test fun leavingMapRestoresThemeContrast() {
        for (theme in listOf(true, false)) {
            assertEquals(theme, overlayLight(theme))
            assertEquals(!theme, overlayLight(theme, !theme))
            assertEquals(theme, overlayLight(theme, null))
        }
    }

    @Test fun mapFollowsActualLayer() {
        assertTrue(resolveMapGlassLight(true))
        assertFalse(resolveMapGlassLight(false))
        assertTrue(resolveMapGlassLight(false, styleLight = true))
        assertFalse(resolveMapGlassLight(true, styleLight = false))
        assertFalse(resolveMapGlassLight(true, styleLight = true, satellite = true))
        assertTrue(resolveMapGlassLight(false, satellite = true, tilesLight = true))
        assertFalse(resolveMapGlassLight(true, tilesLight = false))
    }

    @Test fun mapAndPageKeepDistinctDarkSurfaces() {
        assertEquals(Color(0xFF294765), glassAppearance(GlassScene.FULLSCREEN_MAP, false).surfaceColor)
        assertEquals(Color(0xFF23252A), glassAppearance(GlassScene.PAGE, false).surfaceColor)
        assertEquals(Color(0xFF151519), glassAppearance(GlassScene.FULLSCREEN_MAP, true).contentColor)
        assertTrue(GlassRole.PANEL.isPanel)
        assertTrue(GlassRole.BANNER.isPanel)
        assertFalse(GlassRole.NAVIGATION.isPanel)
        assertFalse(GlassRole.CONTROL.isPanel)
    }
}
