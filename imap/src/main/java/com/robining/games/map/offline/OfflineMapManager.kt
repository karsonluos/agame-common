package com.robining.games.map.offline

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.Closeable
import java.io.File
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.tan

public data class MapBounds(
    public val south: Double,
    public val west: Double,
    public val north: Double,
    public val east: Double,
) {
    public val isValid: Boolean
        get() = south.isFinite() && west.isFinite() && north.isFinite() && east.isFinite() &&
            south in -85.0511..85.0511 && north in -85.0511..85.0511 &&
            south < north && west < east

    public fun contains(latitude: Double, longitude: Double): Boolean =
        latitude in south..north && longitude in west..east
}

public data class OfflineMapPackage(
    public val id: String,
    public val name: String,
    public val sourceKey: String,
    public val bounds: MapBounds,
    public val minZoom: Int,
    public val maxZoom: Int,
    public val createdAt: Long = System.currentTimeMillis(),
    public val tileCount: Int = 0,
    public val bytes: Long = 0L,
    public val enabled: Boolean = true,
)

public data class TileCoordinate(
    public val z: Int,
    public val x: Int,
    public val y: Int,
)

public object TileMath {
    public const val MAX_TILE_COUNT: Int = 15_000

    public fun lonToTileX(longitude: Double, zoom: Int): Int {
        val count = 1 shl zoom
        return floor((longitude + 180.0) / 360.0 * count).toInt().coerceIn(0, count - 1)
    }

    public fun latToTileY(latitude: Double, zoom: Int): Int {
        val count = 1 shl zoom
        val clamped = latitude.coerceIn(-85.05112878, 85.05112878)
        val rad = Math.toRadians(clamped)
        return floor((1.0 - ln(tan(rad) + 1.0 / cos(rad)) / Math.PI) / 2.0 * count)
            .toInt()
            .coerceIn(0, count - 1)
    }

    public fun tileBounds(bounds: MapBounds, zoom: Int): IntArray {
        val north = latToTileY(bounds.north, zoom)
        val south = latToTileY(bounds.south, zoom)
        val west = lonToTileX(bounds.west, zoom)
        val east = lonToTileX(bounds.east, zoom)
        return intArrayOf(min(west, east), min(north, south), max(west, east), max(north, south))
    }

    public fun tileCount(bounds: MapBounds, minZoom: Int, maxZoom: Int): Int {
        if (!bounds.isValid) return 0
        var total = 0L
        for (zoom in minZoom.coerceIn(0, 22)..maxZoom.coerceIn(0, 22)) {
            val rect = tileBounds(bounds, zoom)
            total += (rect[2] - rect[0] + 1L) * (rect[3] - rect[1] + 1L)
            if (total > Int.MAX_VALUE) return Int.MAX_VALUE
        }
        return total.toInt()
    }

    public fun estimateBytes(bounds: MapBounds, minZoom: Int, maxZoom: Int): Long =
        tileCount(bounds, minZoom, maxZoom).toLong() * 24_000L

    public fun tiles(bounds: MapBounds, minZoom: Int, maxZoom: Int): Sequence<TileCoordinate> = sequence {
        if (!bounds.isValid) return@sequence
        for (zoom in minZoom..maxZoom) {
            val rect = tileBounds(bounds, zoom)
            for (x in rect[0]..rect[2]) {
                for (y in rect[1]..rect[3]) {
                    yield(TileCoordinate(zoom, x, y))
                }
            }
        }
    }

    public fun tmsY(xyzY: Int, zoom: Int): Int = (1 shl zoom) - 1 - xyzY
}

/**
 * Manages local MBTiles SQLite offline packages and their JSON index.
 */
public class OfflineMapManager(
    context: Context,
    directoryName: String = DEFAULT_DIRECTORY_NAME,
) : Closeable {
    private val root = File(context.applicationContext.filesDir, directoryName).apply { mkdirs() }
    private val indexFile = File(root, "index.json")
    private val indexLock = Any()
    private val dbLocks = ConcurrentHashMap<String, Any>()
    private val connections = ConcurrentHashMap<String, SQLiteDatabase>()
    private val _packages = MutableStateFlow(loadPackages())
    public val packages: StateFlow<List<OfflineMapPackage>> = _packages.asStateFlow()

    public fun createPackage(
        name: String,
        sourceKey: String,
        bounds: MapBounds,
        minZoom: Int,
        maxZoom: Int,
    ): OfflineMapPackage {
        require(bounds.isValid) { "invalid bounds" }
        require(minZoom in 0..maxZoom) { "invalid zoom range" }
        val id = UUID.randomUUID().toString()
        val item = OfflineMapPackage(
            id = id,
            name = name.ifBlank { "Offline Area" },
            sourceKey = sourceKey,
            bounds = bounds,
            minZoom = minZoom,
            maxZoom = maxZoom,
        )
        synchronized(lockFor(item.id)) {
            val db = dbFor(item)
            db.execSQL("CREATE TABLE IF NOT EXISTS metadata (name TEXT, value TEXT)")
            db.execSQL("CREATE TABLE IF NOT EXISTS tiles (zoom_level INTEGER, tile_column INTEGER, tile_row INTEGER, tile_data BLOB, PRIMARY KEY (zoom_level, tile_column, tile_row))")
            db.execSQL("CREATE INDEX IF NOT EXISTS tile_index ON tiles (zoom_level, tile_column, tile_row)")
            db.execSQL("INSERT INTO metadata(name,value) VALUES('name',?)", arrayOf(item.name))
            db.execSQL("INSERT INTO metadata(name,value) VALUES('format','png')")
        }
        synchronized(indexLock) {
            _packages.value = _packages.value + item
            saveIndex()
        }
        return item
    }

    public fun deletePackage(item: OfflineMapPackage) {
        synchronized(lockFor(item.id)) {
            closePackage(item)
            val file = dbFile(item)
            if (!file.delete()) file.deleteOnExit()
            listOf("-journal", "-wal", "-shm").forEach { suffix ->
                val sidecar = File(root, "${item.id}.mbtiles$suffix")
                if (!sidecar.delete()) sidecar.deleteOnExit()
            }
        }
        synchronized(indexLock) {
            _packages.value = _packages.value.filterNot { it.id == item.id }
            saveIndex()
        }
    }

    public fun setEnabled(item: OfflineMapPackage, enabled: Boolean) {
        synchronized(indexLock) {
            _packages.value = _packages.value.map { if (it.id == item.id) it.copy(enabled = enabled) else it }
            saveIndex()
        }
    }

    public fun refresh(item: OfflineMapPackage): OfflineMapPackage {
        val refreshed = synchronized(lockFor(item.id)) {
            try {
                val db = dbFor(item)
                val count = db.rawQuery("SELECT COUNT(*) FROM tiles", null).use { cursor ->
                    if (cursor.moveToFirst()) cursor.getInt(0) else 0
                }
                item.copy(tileCount = count, bytes = dbFile(item).length())
            } catch (_: Exception) {
                item.copy(bytes = dbFile(item).length())
            }
        }
        synchronized(indexLock) {
            _packages.value = _packages.value.map { if (it.id == item.id) refreshed else it }
            saveIndex()
        }
        return refreshed
    }

    public fun totalBytes(): Long = _packages.value.sumOf { it.bytes }

    public fun tile(sourceKey: String, z: Int, x: Int, y: Int): ByteArray? {
        val candidates = _packages.value.filter {
            it.enabled && it.sourceKey == sourceKey && z in it.minZoom..it.maxZoom
        }
        if (candidates.isEmpty()) return null
        val tmsY = TileMath.tmsY(y, z)
        for (item in candidates) {
            try {
                synchronized(lockFor(item.id)) {
                    val db = dbFor(item)
                    db.rawQuery(
                        "SELECT tile_data FROM tiles WHERE zoom_level=? AND tile_column=? AND tile_row=? LIMIT 1",
                        arrayOf(z.toString(), x.toString(), tmsY.toString()),
                    ).use { cursor ->
                        if (cursor.moveToFirst()) return cursor.getBlob(0)
                    }
                }
            } catch (_: Exception) {
                // A damaged package must not break live online tiles.
            }
        }
        return null
    }

    public fun insertTiles(item: OfflineMapPackage, tiles: List<Pair<TileCoordinate, ByteArray>>) {
        if (tiles.isEmpty()) return
        synchronized(lockFor(item.id)) {
            val db = dbFor(item)
            db.beginTransaction()
            try {
                tiles.forEach { (tile, data) ->
                    db.execSQL(
                        "INSERT OR REPLACE INTO tiles(zoom_level,tile_column,tile_row,tile_data) VALUES(?,?,?,?)",
                        arrayOf(tile.z, tile.x, TileMath.tmsY(tile.y, tile.z), data),
                    )
                }
                db.setTransactionSuccessful()
            } finally {
                db.endTransaction()
            }
        }
    }

    public fun finish(item: OfflineMapPackage): OfflineMapPackage = refresh(item)

    public override fun close() {
        connections.keys.toList().forEach { id ->
            synchronized(lockFor(id)) {
                runCatching {
                    val handle = connections.remove(id)
                    if (handle?.isOpen == true) handle.close()
                }
            }
        }
    }

    private fun lockFor(packageId: String): Any = dbLocks.getOrPut(packageId) { Any() }

    private fun closePackage(item: OfflineMapPackage) {
        runCatching {
            val handle = connections.remove(item.id)
            if (handle?.isOpen == true) handle.close()
        }
    }

    private fun dbFile(item: OfflineMapPackage): File = File(root, "${item.id}.mbtiles")

    private fun dbFor(item: OfflineMapPackage): SQLiteDatabase {
        val existing = connections[item.id]
        if (existing != null && existing.isOpen) return existing
        val opened = SQLiteDatabase.openOrCreateDatabase(dbFile(item), null).apply {
            rawQuery("PRAGMA journal_mode=DELETE", null)?.close()
        }
        connections[item.id] = opened
        return opened
    }

    private fun loadPackages(): List<OfflineMapPackage> {
        if (!indexFile.isFile) return emptyList()
        return runCatching {
            val array = JSONArray(indexFile.readText())
            buildList {
                for (i in 0 until array.length()) {
                    val json = array.getJSONObject(i)
                    val bounds = json.getJSONObject("bounds")
                    add(
                        OfflineMapPackage(
                            id = json.getString("id"),
                            name = json.getString("name"),
                            sourceKey = json.getString("sourceKey"),
                            bounds = MapBounds(
                                south = bounds.getDouble("south"),
                                west = bounds.getDouble("west"),
                                north = bounds.getDouble("north"),
                                east = bounds.getDouble("east"),
                            ),
                            minZoom = json.getInt("minZoom"),
                            maxZoom = json.getInt("maxZoom"),
                            createdAt = json.optLong("createdAt"),
                            tileCount = json.optInt("tileCount"),
                            bytes = json.optLong("bytes"),
                            enabled = json.optBoolean("enabled", true),
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    @Synchronized
    private fun saveIndex() {
        val array = JSONArray()
        _packages.value.forEach { item ->
            array.put(
                JSONObject().apply {
                    put("id", item.id)
                    put("name", item.name)
                    put("sourceKey", item.sourceKey)
                    put(
                        "bounds",
                        JSONObject().apply {
                            put("south", item.bounds.south)
                            put("west", item.bounds.west)
                            put("north", item.bounds.north)
                            put("east", item.bounds.east)
                        },
                    )
                    put("minZoom", item.minZoom)
                    put("maxZoom", item.maxZoom)
                    put("createdAt", item.createdAt)
                    put("tileCount", item.tileCount)
                    put("bytes", item.bytes)
                    put("enabled", item.enabled)
                },
            )
        }
        val temp = File(root, "index.json.tmp")
        temp.writeText(array.toString())
        if (!temp.renameTo(indexFile)) {
            indexFile.writeText(array.toString())
            temp.delete()
        }
    }

    public companion object {
        public const val DEFAULT_DIRECTORY_NAME: String = "offline_maps"
    }
}
