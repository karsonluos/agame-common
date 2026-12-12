package com.robining.games.sportui.glass

import androidx.compose.ui.graphics.Color
import org.junit.Assert.*
import org.junit.Test

class GlassSceneTest {
    @Test fun mapAppearanceAndOverlayReadTheSameVisibleLayer() {
        assertEquals(com.robining.games.map.MapAppearance.HYBRID, resolveMapAppearance(true, hybrid = true))
        assertEquals(com.robining.games.map.MapAppearance.SATELLITE, resolveMapAppearance(true, satellite = true))
        for (light in listOf(true, false)) {
            val appearance = resolveMapAppearance(!light, !light, hybrid = true, tilesLight = light)
            assertEquals(light, appearance == com.robining.games.map.MapAppearance.LIGHT)
            assertEquals(light, resolveMapGlassLight(!light, !light, satellite = true, tilesLight = light))
        }
    }

    @Test fun permissionDialogsAreReadableOverTheScrimInEitherScene() {
        assertTrue(GlassRole.DIALOG.isPanel)
        for (light in listOf(true, false)) {
            val map = dialogGlassAppearance(GlassScene.FULLSCREEN_MAP, light)
            val page = dialogGlassAppearance(GlassScene.PAGE, light)
            assertNotEquals(map.surfaceColor, page.surfaceColor)
            assertTrue(requireNotNull(map.fillAlpha) >= 0.9f)
            assertTrue(requireNotNull(page.fillAlpha) >= 0.9f)
            assertEquals(map.contentColor, page.contentColor)
            assertEquals(!light, map.contentColor == Color.White)
            assertNull(glassAppearance(GlassScene.PAGE, light).fillAlpha)
        }
    }

    @Test fun headerAndNavigationRestoreIndependentlyAfterDismissal() {
        val layers = SystemBarLayers()
        val page = Any()
        val overlay = Any()
        layers.set(page, false, true)
        assertEquals(BarBackgrounds(false, true), layers.foreground)
        layers.set(overlay, false)
        layers.set(page, true, false)
        assertEquals(BarBackgrounds(false, false), layers.foreground)
        layers.remove(overlay)
        assertEquals(BarBackgrounds(true, false), layers.foreground)
    }

    @Test fun coveredMapKeepsItsPlaceWhenThemeChanges() {
        val layers = SystemBarLayers()
        val page = Any()
        val map = Any()
        val viewer = Any()
        layers.set(page, true)
        layers.set(map, false)
        layers.set(page, false)
        layers.set(page, true)
        assertEquals(BarBackgrounds(false, false), layers.foreground)
        layers.set(viewer, false)
        layers.set(map, true)
        assertEquals(BarBackgrounds(false, false), layers.foreground)
        layers.remove(viewer)
        assertEquals(BarBackgrounds(true, true), layers.foreground)
        layers.set(page, false)
        assertEquals(BarBackgrounds(true, true), layers.foreground)
        layers.remove(map)
        assertEquals(BarBackgrounds(false, false), layers.foreground)
        layers.remove(page)
        assertNull(layers.foreground)
    }

    @Test fun disposingOldPageCannotOverwriteTheNewPage() {
        val firstWindow = SystemBarLayers()
        val secondWindow = SystemBarLayers()
        val old = Any()
        val current = Any()
        firstWindow.set(old, false)
        firstWindow.set(current, true)
        secondWindow.set(current, false)
        firstWindow.remove(old)
        firstWindow.remove(old)
        assertEquals(BarBackgrounds(true, true), firstWindow.foreground)
        assertEquals(BarBackgrounds(false, false), secondWindow.foreground)
        firstWindow.remove(current)
        assertNull(firstWindow.foreground)
    }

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
