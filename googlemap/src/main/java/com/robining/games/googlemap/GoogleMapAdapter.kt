package com.robining.games.googlemap

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.google.android.gms.maps.MapsInitializer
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

/**
 * Google Maps SDK [MapAdapter] discovered via `ServiceLoader`.
 *
 * Google Maps uses GCJ-02 in mainland China (and WGS-84 outside China, where GCJ-02
 * projection is a no-op), so [defaultCoordinateSystem] is inherently [MapCoordinateSystem.GCJ02].
 */
class GoogleMapAdapter : MapAdapter {
    override val id: String = ID

    override val defaultCoordinateSystem: MapCoordinateSystem = MapCoordinateSystem.GCJ02

    override fun initialize(context: Context) {
        runCatching { MapsInitializer.initialize(context.applicationContext) }
    }

    @Composable
    override fun rememberController(initialCamera: MapCamera): AppMapController =
        remember { GoogleAppMapController(initialCamera) }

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
        val googleController = requireNotNull(controller as? GoogleAppMapController) {
            "Map controller was created by a different map adapter"
        }
        GoogleMapCanvas(
            modifier = modifier,
            controller = googleController,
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
    ) = onResult(GoogleRouteSnapshotRenderer.render(points, width, height))

    companion object {
        const val ID: String = "google"
    }
}
