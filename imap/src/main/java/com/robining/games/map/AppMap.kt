package com.robining.games.map

import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier

@Composable
public fun rememberAppMapController(
    initialCamera: MapCamera = MapCamera(),
    adapterId: String? = null,
): AppMapController {
    val adapter = MapModule.adapter(adapterId)
    return key(adapter.id) {
        adapter.rememberController(initialCamera)
    }
}

/** Full-featured vendor-neutral Compose map surface supporting multi-engine selection, styles, routes, markers, and polygons. */
@Composable
public fun AppMap(
    modifier: Modifier = Modifier,
    mapName: String = "",
    adapterId: String? = null,
    controller: AppMapController,
    style: MapStyleSpec,
    routes: List<MapRoute> = emptyList(),
    markers: List<MapMarker> = emptyList(),
    polygons: List<MapPolygon> = emptyList(),
    interactive: Boolean = true,
    trafficEnabled: Boolean = false,
    attributionPlacement: MapAttributionPlacement? = null,
    onMapClick: ((MapCoordinate) -> Boolean)? = null,
    onMapLongClick: ((MapCoordinate) -> Unit)? = null,
    onMarkerClick: ((String) -> Unit)? = null,
    onMarkerDragEnd: ((String, MapCoordinate) -> Unit)? = null,
) {
    val adapter = MapModule.adapter(adapterId)
    key(adapter.id) {
        adapter.MapCanvas(
            modifier = modifier,
            mapName = mapName,
            controller = controller,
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
}

/** Convenience overload for simple single-route maps using standard [MapAppearance]. */
@Composable
public fun AppMap(
    modifier: Modifier = Modifier,
    mapName: String = "",
    adapterId: String? = null,
    controller: AppMapController,
    appearance: MapAppearance,
    route: MapRoute? = null,
    markers: List<MapMarker> = emptyList(),
    polygons: List<MapPolygon> = emptyList(),
    interactive: Boolean = true,
    trafficEnabled: Boolean = false,
    attributionPlacement: MapAttributionPlacement? = null,
    onMapClick: ((MapCoordinate) -> Boolean)? = null,
    onMapLongClick: ((MapCoordinate) -> Unit)? = null,
    onMarkerClick: ((String) -> Unit)? = null,
    onMarkerDragEnd: ((String, MapCoordinate) -> Unit)? = null,
): Unit = AppMap(
    modifier = modifier,
    mapName = mapName,
    adapterId = adapterId,
    controller = controller,
    style = MapStyleSpec.Standard(appearance),
    routes = listOfNotNull(route),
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
