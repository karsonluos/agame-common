package com.robining.games.openfreemap

import com.robining.games.map.MapAppearance
import com.robining.games.map.MapCoordinateSystem
import com.robining.games.map.MapStyleSpec
import org.junit.Assert.assertEquals
import org.junit.Test

class OpenFreeMapAdapterTest {

    @Test
    fun adapterIdentityAndDatum() {
        val adapter = OpenFreeMapAdapter()
        assertEquals("openfreemap", adapter.id)
        assertEquals(MapCoordinateSystem.WGS84, adapter.defaultCoordinateSystem)
    }

    @Test
    fun resolvesStandardLightAndDarkToLibertyAndFiord() {
        val light = OpenFreeMapStyles.resolve(MapStyleSpec.Standard(MapAppearance.LIGHT)) as MapStyleSpec.CustomUri
        assertEquals(OpenFreeMapStyles.LIGHT_STYLE_URI, light.styleUri)
        assertEquals(MapCoordinateSystem.WGS84, light.coordinateSystem)

        val dark = OpenFreeMapStyles.resolve(MapStyleSpec.Standard(MapAppearance.DARK)) as MapStyleSpec.CustomUri
        assertEquals(OpenFreeMapStyles.DARK_STYLE_URI, dark.styleUri)
        assertEquals(MapCoordinateSystem.WGS84, dark.coordinateSystem)

        val lightWithDarkFlag = OpenFreeMapStyles.resolve(
            MapStyleSpec.Standard(MapAppearance.LIGHT, darkTheme = true),
        ) as MapStyleSpec.CustomUri
        assertEquals(OpenFreeMapStyles.DARK_STYLE_URI, lightWithDarkFlag.styleUri)
    }

    @Test
    fun preservesExplicitCustomUri() {
        val custom = MapStyleSpec.CustomUri("https://tiles.openfreemap.org/styles/positron")
        assertEquals(custom, OpenFreeMapStyles.resolve(custom))
    }
}
