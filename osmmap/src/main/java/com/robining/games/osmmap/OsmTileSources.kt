package com.robining.games.osmmap

import android.content.Context
import com.robining.games.map.MapCoordinateSystem
import com.robining.games.map.MapStyleSpec
import com.robining.games.map.offline.OfflineMapRuntime
import com.robining.games.map.offline.RasterTileSource
import com.robining.games.map.offline.RasterTileSourceRegistry
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Built-in OpenStreetMap raster tile source presets and Thunderforest factory helpers.
 *
 * No provider API keys are hardcoded; hosts using Thunderforest layers call
 * [registerThunderforest] with their own API key during app initialization.
 */
object OsmTileSources {
    const val KEY_OSM_STANDARD: String = "osm-standard"
    const val KEY_OSM_CYCLE: String = "osm-cycle"
    const val KEY_OSM_OUTDOORS: String = "osm-outdoors"
    const val KEY_OSM_TRANSPORT_DARK: String = "osm-transport-dark"
    const val KEY_OSM_OPEN_SEA: String = "osm-opensea"

    /**
     * Public OpenStreetMap standard raster tiles (browsing only; bulk offline downloading is
     * disabled per OSM Tile Usage Policy).
     */
    val OSM_STANDARD: RasterTileSource = RasterTileSource(
        key = KEY_OSM_STANDARD,
        name = "OpenStreetMap",
        tiles = listOf("https://tile.openstreetmap.org/{z}/{x}/{y}.png"),
        maxZoom = 19,
        attribution = "© OpenStreetMap contributors",
        coordinateSystem = MapCoordinateSystem.WGS84,
        supportsOffline = false,
        tilePixelSize = 256,
    )

    /** OpenSeaMap nautical seamark overlay/base tiles (keyless, offline-capable). */
    val OPEN_SEA_MAP: RasterTileSource = RasterTileSource(
        key = KEY_OSM_OPEN_SEA,
        name = "OpenSeaMap",
        tiles = listOf("https://tiles.openseamap.org/seamark/{z}/{x}/{y}.png"),
        maxZoom = 18,
        attribution = "© OpenStreetMap contributors © OpenSeaMap",
        coordinateSystem = MapCoordinateSystem.WGS84,
        supportsOffline = true,
        tilePixelSize = 256,
    )

    private val _defaultSourceKey = MutableStateFlow(KEY_OSM_STANDARD)
    val defaultSourceKeyFlow: StateFlow<String> = _defaultSourceKey.asStateFlow()

    /** Registers keyless built-in OSM sources into [RasterTileSourceRegistry]. */
    fun registerBuiltIns() {
        RasterTileSourceRegistry.registerAll(listOf(OSM_STANDARD, OPEN_SEA_MAP))
    }

    /**
     * Creates Thunderforest `@2x` (512px) offline-capable sources using the host-provided [apiKey].
     */
    fun thunderforestSources(apiKey: String): List<RasterTileSource> {
        require(apiKey.isNotBlank()) { "Thunderforest apiKey must not be blank" }
        return listOf(
            RasterTileSource(
                key = KEY_OSM_CYCLE,
                name = "OpenCycleMap",
                tiles = listOf("https://{s}.tile.thunderforest.com/cycle/{z}/{x}/{y}@2x.png?apikey=$apiKey"),
                subdomains = "ab",
                maxZoom = 19,
                attribution = "© OpenStreetMap contributors © Thunderforest",
                coordinateSystem = MapCoordinateSystem.WGS84,
                supportsOffline = true,
                tilePixelSize = 512,
            ),
            RasterTileSource(
                key = KEY_OSM_OUTDOORS,
                name = "Outdoor",
                tiles = listOf("https://{s}.tile.thunderforest.com/outdoors/{z}/{x}/{y}@2x.png?apikey=$apiKey"),
                subdomains = "ab",
                maxZoom = 19,
                attribution = "© OpenStreetMap contributors © Thunderforest",
                coordinateSystem = MapCoordinateSystem.WGS84,
                supportsOffline = true,
                tilePixelSize = 512,
            ),
            RasterTileSource(
                key = KEY_OSM_TRANSPORT_DARK,
                name = "Transport Dark",
                tiles = listOf("https://{s}.tile.thunderforest.com/transport-dark/{z}/{x}/{y}@2x.png?apikey=$apiKey"),
                subdomains = "ab",
                maxZoom = 19,
                attribution = "© OpenStreetMap contributors © Thunderforest",
                coordinateSystem = MapCoordinateSystem.WGS84,
                supportsOffline = true,
                tilePixelSize = 512,
            ),
        )
    }

    /**
     * Registers Thunderforest sources into [RasterTileSourceRegistry] and optionally selects
     * [KEY_OSM_CYCLE] as the default source for [OsmMapAdapter].
     */
    fun registerThunderforest(
        apiKey: String,
        selectCycleAsDefault: Boolean = true,
    ): List<RasterTileSource> {
        val sources = thunderforestSources(apiKey)
        RasterTileSourceRegistry.registerAll(sources)
        if (selectCycleAsDefault) {
            _defaultSourceKey.value = KEY_OSM_CYCLE
        }
        return sources
    }

    /** Selects which registered source [OsmMapAdapter] renders when given a `MapStyleSpec.Standard`. */
    fun selectDefaultSource(sourceKey: String) {
        require(sourceKey.isNotBlank()) { "sourceKey must not be blank" }
        _defaultSourceKey.value = sourceKey
    }

    /** Resolves the current default [RasterTileSource], falling back to [OSM_STANDARD]. */
    fun defaultSource(): RasterTileSource {
        registerBuiltIns()
        return RasterTileSourceRegistry.byKey(_defaultSourceKey.value) ?: OSM_STANDARD
    }

    /** Resets default source selection back to [KEY_OSM_STANDARD] (primarily for tests). */
    fun resetDefaultSource() {
        _defaultSourceKey.value = KEY_OSM_STANDARD
    }
}

/**
 * Helper for building offline-first [MapStyleSpec.CustomUri] instances backed by [OfflineMapRuntime].
 */
object OsmMapStyles {
    fun styleSpec(
        context: Context,
        source: RasterTileSource = OsmTileSources.defaultSource(),
        darkTheme: Boolean = false,
        darkScrimAlpha: Float = if (darkTheme) OfflineMapRuntime.DEFAULT_DARK_SCRIM_ALPHA else 0f,
    ): MapStyleSpec.CustomUri = OfflineMapRuntime.rasterStyleSpec(
        context = context,
        source = source,
        darkTheme = darkTheme,
        darkScrimAlpha = darkScrimAlpha,
    )

    fun styleSpec(
        context: Context,
        sourceKey: String,
        darkTheme: Boolean = false,
        darkScrimAlpha: Float = if (darkTheme) OfflineMapRuntime.DEFAULT_DARK_SCRIM_ALPHA else 0f,
    ): MapStyleSpec.CustomUri {
        OsmTileSources.registerBuiltIns()
        val source = RasterTileSourceRegistry.byKey(sourceKey)
            ?: error("Unknown OSM raster tile source '$sourceKey'. Register it via OsmTileSources or RasterTileSourceRegistry first.")
        return styleSpec(
            context = context,
            source = source,
            darkTheme = darkTheme,
            darkScrimAlpha = darkScrimAlpha,
        )
    }
}
