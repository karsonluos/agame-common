package com.robining.games.osmmap

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.robining.games.map.AppMapController
import com.robining.games.map.MapAdapter
import com.robining.games.map.MapAppearance
import com.robining.games.map.MapAttributionPlacement
import com.robining.games.map.MapCamera
import com.robining.games.map.MapCoordinate
import com.robining.games.map.MapCoordinateSystem
import com.robining.games.map.MapMarker
import com.robining.games.map.MapPolygon
import com.robining.games.map.MapRoute
import com.robining.games.map.MapStyleSpec
import com.robining.games.map.offline.OfflineMapRuntime
import com.robining.games.mapboxmap.MapboxMapAdapter

/**
 * OpenStreetMap raster [MapAdapter] discovered via `ServiceLoader` (`adapterId = "osm"`).
 *
 * Uses `:imap`'s [OfflineMapRuntime] loopback proxy (MBTiles offline package -> upstream XYZ)
 * and renders via `:mapboxmap`'s GL container.
 */
class OsmMapAdapter : MapAdapter {
    private val delegate = MapboxMapAdapter()

    override val id: String = ID

    override val defaultCoordinateSystem: MapCoordinateSystem = MapCoordinateSystem.WGS84

    override fun initialize(context: Context) {
        val appContext = context.applicationContext
        OsmTileSources.registerBuiltIns()
        if (!OfflineMapRuntime.isInstalled) {
            OfflineMapRuntime.install(appContext)
        }
        delegate.initialize(appContext)
    }

    override fun clearCache(context: Context, onComplete: (Boolean) -> Unit) =
        delegate.clearCache(context, onComplete)

    @Composable
    override fun rememberController(initialCamera: MapCamera): AppMapController =
        delegate.rememberController(initialCamera)

    @Composable
    override fun MapCanvas(
        modifier: Modifier,
        mapName: String,
        controller: AppMapController,
        style: MapStyleSpec,
        routes: List<MapRoute>,
        markers: List<MapMarker>,
        polygons: List<MapPolygon>,
        interactive: Boolean,
        trafficEnabled: Boolean,
        attributionPlacement: MapAttributionPlacement?,
        onMapClick: ((MapCoordinate) -> Boolean)?,
        onMapLongClick: ((MapCoordinate) -> Unit)?,
        onMarkerClick: ((String) -> Unit)?,
        onMarkerDragEnd: ((String, MapCoordinate) -> Unit)?,
    ) {
        val context = LocalContext.current
        val defaultSourceKey by OsmTileSources.defaultSourceKeyFlow.collectAsState()
        val resolvedStyle = remember(style, defaultSourceKey, context) {
            when (style) {
                is MapStyleSpec.CustomUri -> style
                is MapStyleSpec.Standard -> {
                    val darkTheme = style.darkTheme || style.appearance == MapAppearance.DARK
                    OsmMapStyles.styleSpec(
                        context = context,
                        source = OsmTileSources.defaultSource(),
                        darkTheme = darkTheme,
                    )
                }
            }
        }
        delegate.MapCanvas(
            modifier = modifier,
            mapName = mapName,
            controller = controller,
            style = resolvedStyle,
            routes = routes,
            markers = markers,
            polygons = polygons,
            interactive = interactive,
            // OSM raster tiles do not provide a built-in live traffic overlay.
            trafficEnabled = false,
            attributionPlacement = attributionPlacement,
            onMapClick = onMapClick,
            onMapLongClick = onMapLongClick,
            onMarkerClick = onMarkerClick,
            onMarkerDragEnd = onMarkerDragEnd,
        )
    }

    override fun renderRouteSnapshot(
        context: Context,
        points: List<MapCoordinate>,
        width: Int,
        height: Int,
        onResult: (Bitmap?) -> Unit,
    ) = delegate.renderRouteSnapshot(context, points, width, height, onResult)

    companion object {
        const val ID: String = "osm"
    }
}
