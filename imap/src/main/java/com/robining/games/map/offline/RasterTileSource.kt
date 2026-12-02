package com.robining.games.map.offline

import com.robining.games.map.MapCoordinateSystem
import java.util.concurrent.ConcurrentHashMap

/**
 * Describes an XYZ raster tile source that can be proxied by [MapTileServer] and optionally
 * downloaded into MBTiles packages by [OfflineMapDownloader].
 */
public data class RasterTileSource(
    public val key: String,
    public val name: String,
    public val tiles: List<String>,
    public val subdomains: String = "",
    public val minZoom: Int = 0,
    public val maxZoom: Int = 19,
    public val attribution: String = "",
    public val coordinateSystem: MapCoordinateSystem = MapCoordinateSystem.WGS84,
    public val supportsOffline: Boolean = true,
    /**
     * Pixel size of each raster tile: 256 for standard XYZ sources, 512 for `@2x` / `scale=2` sources.
     */
    public val tilePixelSize: Int = 256,
) {
    init {
        require(key.isNotBlank()) { "RasterTileSource.key must not be blank" }
        require(tiles.isNotEmpty()) { "RasterTileSource.tiles must not be empty" }
        require(minZoom in 0..maxZoom) { "Invalid zoom range: $minZoom..$maxZoom" }
        require(tilePixelSize > 0) { "tilePixelSize must be positive" }
    }

    public fun tileUrl(z: Int, x: Int, y: Int): String {
        val template = if (tiles.size == 1) {
            tiles.first()
        } else {
            tiles[Math.floorMod(x + y, tiles.size)]
        }
        val subdomain = subdomains.takeIf { it.isNotEmpty() }
            ?.let { it[Math.floorMod(x + y, it.length)] }
            ?.toString()
            .orEmpty()
        return template
            .replace("{s}", subdomain)
            .replace("{z}", z.toString())
            .replace("{x}", x.toString())
            .replace("{y}", y.toString())
    }
}

/**
 * Thread-safe registry of XYZ [RasterTileSource] definitions shared by [MapTileServer]
 * and [OfflineMapDownloader].
 */
public object RasterTileSourceRegistry {
    private val sources = ConcurrentHashMap<String, RasterTileSource>()

    public fun register(source: RasterTileSource) {
        sources[source.key] = source
    }

    public fun registerAll(items: Collection<RasterTileSource>) {
        items.forEach(::register)
    }

    public fun unregister(key: String) {
        sources.remove(key)
    }

    public fun byKey(key: String): RasterTileSource? = sources[key]

    public fun all(): List<RasterTileSource> = sources.values.sortedBy { it.key }

    public fun allOfflineCapable(): List<RasterTileSource> =
        sources.values.filter { it.supportsOffline }.sortedBy { it.key }

    public fun clear() {
        sources.clear()
    }
}
