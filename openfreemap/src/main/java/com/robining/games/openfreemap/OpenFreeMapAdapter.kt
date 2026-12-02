package com.robining.games.openfreemap

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.robining.games.map.AppMapController
import com.robining.games.map.MapAdapter
import com.robining.games.map.MapAttributionPlacement
import com.robining.games.map.MapCamera
import com.robining.games.map.MapCoordinate
import com.robining.games.map.MapCoordinateSystem
import com.robining.games.map.MapMarker
import com.robining.games.map.MapPolygon
import com.robining.games.map.MapRoute
import com.robining.games.map.MapStyleSpec
import com.robining.games.mapboxmap.MapboxMapAdapter

/**
 * OpenFreeMap [MapAdapter] discovered via `ServiceLoader` (`adapterId = "openfreemap"`).
 *
 * Renders OpenFreeMap's keyless OpenMapTiles vector styles (`liberty` / `fiord`) through
 * `:mapboxmap`'s GL container while keeping the adapter ID decoupled from the underlying renderer.
 */
class OpenFreeMapAdapter : MapAdapter {
    private val delegate = MapboxMapAdapter()

    override val id: String = ID

    override val defaultCoordinateSystem: MapCoordinateSystem = MapCoordinateSystem.WGS84

    override fun initialize(context: Context) = delegate.initialize(context)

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
        delegate.MapCanvas(
            modifier = modifier,
            mapName = mapName,
            controller = controller,
            style = OpenFreeMapStyles.resolve(style),
            routes = routes,
            markers = markers,
            polygons = polygons,
            interactive = interactive,
            // OpenFreeMap does not expose Mapbox's proprietary traffic tiles.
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
        const val ID: String = "openfreemap"
    }
}
