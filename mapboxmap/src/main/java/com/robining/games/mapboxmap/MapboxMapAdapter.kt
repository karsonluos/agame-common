package com.robining.games.mapboxmap

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.mapbox.maps.MapboxMap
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

class MapboxMapAdapter : MapAdapter {
    override val id: String = ID

    override val defaultCoordinateSystem: MapCoordinateSystem = MapCoordinateSystem.WGS84

    override fun initialize(context: Context) = MapboxRuntime.initialize(context)

    override fun clearCache(context: Context, onComplete: (Boolean) -> Unit) {
        MapboxMap.clearData { result -> onComplete(!result.isError) }
    }

    @Composable
    override fun rememberController(initialCamera: MapCamera): AppMapController =
        remember { MapboxAppMapController(initialCamera) }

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
        val mapboxController = requireNotNull(controller as? MapboxAppMapController) {
            "Map controller was created by a different map adapter"
        }
        MapboxMapCanvas(
            modifier = modifier,
            mapName = mapName,
            controller = mapboxController,
            style = style,
            routes = routes,
            markers = markers,
            polygons = polygons,
            interactive = interactive,
            trafficEnabled = trafficEnabled,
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
    ) = MapboxSnapshotRenderer.renderRoute(context, points, width, height, onResult)

    companion object {
        const val ID: String = "mapbox"
    }
}
