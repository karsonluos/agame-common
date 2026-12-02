package com.robining.games.osmmap

import com.robining.games.map.MapCoordinateSystem
import com.robining.games.map.offline.RasterTileSourceRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OsmMapAdapterTest {

    @After
    fun tearDown() {
        OsmTileSources.resetDefaultSource()
        RasterTileSourceRegistry.clear()
    }

    @Test
    fun adapterIdentityAndDatum() {
        val adapter = OsmMapAdapter()
        assertEquals("osm", adapter.id)
        assertEquals(MapCoordinateSystem.WGS84, adapter.defaultCoordinateSystem)
    }

    @Test
    fun builtInSourcesRegisterWithoutKeys() {
        OsmTileSources.registerBuiltIns()
        val standard = RasterTileSourceRegistry.byKey(OsmTileSources.KEY_OSM_STANDARD)
        val openSea = RasterTileSourceRegistry.byKey(OsmTileSources.KEY_OSM_OPEN_SEA)
        assertNotNull(standard)
        assertNotNull(openSea)
        assertFalse(standard!!.supportsOffline)
        assertTrue(openSea!!.supportsOffline)
        assertEquals(OsmTileSources.KEY_OSM_STANDARD, OsmTileSources.defaultSource().key)
    }

    @Test
    fun thunderforestSourcesRegisterWithHostKeyAndSelectCycleDefault() {
        val registered = OsmTileSources.registerThunderforest(apiKey = "host-test-key")
        assertEquals(3, registered.size)
        assertEquals(OsmTileSources.KEY_OSM_CYCLE, OsmTileSources.defaultSource().key)

        val cycle = RasterTileSourceRegistry.byKey(OsmTileSources.KEY_OSM_CYCLE)!!
        assertTrue(cycle.supportsOffline)
        assertEquals(512, cycle.tilePixelSize)
        assertTrue(cycle.tileUrl(10, 1, 1).contains("apikey=host-test-key"))
    }
}
