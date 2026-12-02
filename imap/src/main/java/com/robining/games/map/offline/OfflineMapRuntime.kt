package com.robining.games.map.offline

import android.content.Context
import com.robining.games.map.MapCoordinateSystem
import com.robining.games.map.MapStyleSpec
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Process-wide runtime for MBTiles offline storage, XYZ tile downloading, and the
 * local loopback raster tile proxy.
 */
public object OfflineMapRuntime {
    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var _manager: OfflineMapManager? = null

    @Volatile
    private var _downloader: OfflineMapDownloader? = null

    @Volatile
    private var _server: MapTileServer? = null

    public val isInstalled: Boolean
        get() = appContext != null

    public val manager: OfflineMapManager
        get() = _manager ?: error("OfflineMapRuntime is not installed. Call OfflineMapRuntime.install(context) first.")

    public val downloader: OfflineMapDownloader
        get() = _downloader ?: error("OfflineMapRuntime is not installed. Call OfflineMapRuntime.install(context) first.")

    public val server: MapTileServer
        get() = _server ?: error("OfflineMapRuntime is not installed. Call OfflineMapRuntime.install(context) first.")

    /**
     * Installs the shared offline map manager, downloader, and loopback tile proxy.
     * Safe to call multiple times; subsequent calls are no-ops unless [shutdown] was invoked.
     */
    @Synchronized
    public fun install(
        context: Context,
        userAgent: String = DEFAULT_USER_AGENT,
        preferredPort: Int = MapTileServer.DEFAULT_TILE_PORT,
        directoryName: String = OfflineMapManager.DEFAULT_DIRECTORY_NAME,
    ) {
        if (appContext != null) return
        val ctx = context.applicationContext
        val offlineManager = OfflineMapManager(ctx, directoryName = directoryName)
        val offlineDownloader = OfflineMapDownloader(offlineManager, userAgent = userAgent)
        val tileServer = runCatching {
            MapTileServer(offlineManager, requestedPort = preferredPort, userAgent = userAgent)
        }.getOrElse {
            MapTileServer(offlineManager, requestedPort = 0, userAgent = userAgent)
        }
        appContext = ctx
        _manager = offlineManager
        _downloader = offlineDownloader
        _server = tileServer
    }

    /**
     * Generates (or reuses) a Mapbox Style Spec v8 JSON file backed by the local loopback tile proxy.
     * Automatically registers [source] in [RasterTileSourceRegistry] and installs the runtime if needed.
     */
    public fun rasterStyleUri(
        context: Context,
        source: RasterTileSource,
        darkTheme: Boolean = false,
    ): String {
        if (!isInstalled) install(context)
        RasterTileSourceRegistry.register(source)
        val ctx = appContext ?: context.applicationContext
        val activeServer = server
        val dir = File(ctx.filesDir, "map_styles").apply { mkdirs() }
        val suffix = if (source.coordinateSystem == MapCoordinateSystem.GCJ02) "gcj" else "wgs"
        val file = File(dir, "${source.key}-${if (darkTheme) "dark" else "light"}-$suffix.json")
        val background = if (darkTheme) "#18212a" else "#f2efe9"
        val json = JSONObject().apply {
            put("version", 8)
            put("name", source.name)
            put(
                "sources",
                JSONObject().put(
                    "base",
                    JSONObject().apply {
                        put("type", "raster")
                        put("tiles", JSONArray().put(activeServer.tileUrl(source.key)))
                        put("tileSize", source.tilePixelSize)
                        put("minzoom", source.minZoom)
                        put("maxzoom", source.maxZoom)
                        put("attribution", source.attribution)
                    },
                ),
            )
            put(
                "layers",
                JSONArray().apply {
                    put(
                        JSONObject().apply {
                            put("id", "background")
                            put("type", "background")
                            put("paint", JSONObject().put("background-color", background))
                        },
                    )
                    put(
                        JSONObject().apply {
                            put("id", "base")
                            put("type", "raster")
                            put("source", "base")
                        },
                    )
                },
            )
        }
        val content = json.toString()
        if (!file.isFile || file.readText() != content) {
            file.writeText(content)
        }
        return "file://${file.absolutePath}"
    }

    /**
     * Convenience helper that builds a [MapStyleSpec.CustomUri] ready to pass into `AppMap`.
     */
    public fun rasterStyleSpec(
        context: Context,
        source: RasterTileSource,
        darkTheme: Boolean = false,
        darkScrimAlpha: Float = if (darkTheme) DEFAULT_DARK_SCRIM_ALPHA else 0f,
    ): MapStyleSpec.CustomUri = MapStyleSpec.CustomUri(
        styleUri = rasterStyleUri(context, source, darkTheme),
        coordinateSystem = source.coordinateSystem,
        darkScrimAlpha = darkScrimAlpha,
    )

    @Synchronized
    public fun shutdown() {
        runCatching { _downloader?.close() }
        runCatching { _server?.close() }
        runCatching { _manager?.close() }
        _downloader = null
        _server = null
        _manager = null
        appContext = null
    }

    public const val DEFAULT_DARK_SCRIM_ALPHA: Float = 0.68f
    public const val DEFAULT_USER_AGENT: String = "agame-common-offline-map/1.0"
}
