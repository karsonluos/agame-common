package com.robining.games.sportcore

import org.junit.Assert.assertEquals
import org.junit.Test

class MapSurfaceTest {
    @Test fun explicitTilesOverrideAllNativeChoicesAndSwitchingBackRestoresThem() {
        for (theme in listOf(true, false)) for (style in listOf(null, true, false)) {
            val standard = if (style ?: theme) MapSurface.LIGHT else MapSurface.DARK
            assertEquals(standard, resolveMapSurface(theme, style))
            for (satellite in listOf(true, false)) for (hybrid in listOf(true, false)) {
                assertEquals(MapSurface.LIGHT, resolveMapSurface(theme, style, satellite, hybrid, true))
                assertEquals(MapSurface.DARK, resolveMapSurface(theme, style, satellite, hybrid, false))
                val native = if (hybrid) MapSurface.HYBRID else if (satellite) MapSurface.SATELLITE else standard
                assertEquals(native, resolveMapSurface(theme, style, satellite, hybrid))
            }
        }
    }
}
