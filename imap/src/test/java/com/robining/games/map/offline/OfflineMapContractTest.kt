package com.robining.games.map.offline

import com.robining.games.map.MapCoordinateSystem
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OfflineMapContractTest {

    @After
    fun tearDown() {
        RasterTileSourceRegistry.clear()
    }

    @Test
    fun tileMathCalculatesBoundsCountAndTmsY() {
        val bounds = MapBounds(
            south = 39.90,
            west = 116.38,
            north = 39.92,
            east = 116.41,
        )
        assertTrue(bounds.isValid)
        assertTrue(bounds.contains(39.91, 116.40))
        assertFalse(bounds.contains(40.0, 116.40))

        val count = TileMath.tileCount(bounds, minZoom = 12, maxZoom = 13)
        assertTrue(count > 0)
        assertEquals(count, TileMath.tiles(bounds, 12, 13).count())
        assertEquals(count.toLong() * 24_000L, TileMath.estimateBytes(bounds, 12, 13))
        assertEquals(15, TileMath.tmsY(xyzY = 0, zoom = 4))
    }

    @Test
    fun invalidBoundsYieldZeroTiles() {
        val inverted = MapBounds(south = 40.0, west = 116.0, north = 39.0, east = 117.0)
        assertFalse(inverted.isValid)
        assertEquals(0, TileMath.tileCount(inverted, 10, 12))
        assertEquals(0, TileMath.tiles(inverted, 10, 12).count())
    }

    @Test
    fun rasterTileSourceResolvesTemplateAndRegistryFiltersOfflineCapable() {
        val offlineSource = RasterTileSource(
            key = "osm-test-offline",
            name = "Test Offline",
            tiles = listOf("https://{s}.tiles.test/{z}/{x}/{y}.png"),
            subdomains = "ab",
            supportsOffline = true,
            coordinateSystem = MapCoordinateSystem.WGS84,
            tilePixelSize = 512,
        )
        val onlineOnlySource = RasterTileSource(
            key = "osm-test-online",
            name = "Test Online",
            tiles = listOf("https://tiles.test/{z}/{x}/{y}.png"),
            supportsOffline = false,
        )

        assertEquals("https://a.tiles.test/10/1/1.png", offlineSource.tileUrl(10, 1, 1))
        assertEquals("https://b.tiles.test/10/1/2.png", offlineSource.tileUrl(10, 1, 2))

        RasterTileSourceRegistry.registerAll(listOf(offlineSource, onlineOnlySource))
        assertNotNull(RasterTileSourceRegistry.byKey("osm-test-offline"))
        assertEquals(listOf(offlineSource), RasterTileSourceRegistry.allOfflineCapable())

        RasterTileSourceRegistry.unregister("osm-test-offline")
        assertNull(RasterTileSourceRegistry.byKey("osm-test-offline"))
    }
}
