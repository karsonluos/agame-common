package com.robining.games.googlemap

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.os.Bundle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.android.gms.maps.GoogleMap
import com.google.android.gms.maps.MapView
import com.google.android.gms.maps.model.StyleSpan
import com.robining.games.map.MapAppearance
import com.robining.games.map.MapAttributionPlacement
import com.robining.games.map.MapCoordinate
import com.robining.games.map.MapMarker
import com.robining.games.map.MapMarkerIcon
import com.robining.games.map.MapPolygon
import com.robining.games.map.MapPolygonPlacement
import com.robining.games.map.MapRoute
import com.robining.games.map.MapRouteArrowStyle
import com.robining.games.map.MapRoutePlaybackProgress
import com.robining.games.map.MapStyleSpec
import com.robining.games.map.PreparedMapRoute
import com.robining.games.map.screenRotationForBearing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

@Composable
internal fun GoogleMapCanvas(
    modifier: Modifier,
    controller: GoogleAppMapController,
    style: MapStyleSpec,
    routes: List<MapRoute>,
    markers: List<MapMarker>,
    polygons: List<MapPolygon>,
    interactive: Boolean,
    trafficEnabled: Boolean,
    @Suppress("UNUSED_PARAMETER")
    attributionPlacement: MapAttributionPlacement?,
    onMapClick: ((MapCoordinate) -> Boolean)?,
    onMapLongClick: ((MapCoordinate) -> Unit)?,
    onMarkerClick: ((String) -> Unit)?,
    onMarkerDragEnd: ((String, MapCoordinate) -> Unit)?,
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val density = LocalDensity.current.density
    val latestClick by rememberUpdatedState(onMapClick)
    val latestLongClick by rememberUpdatedState(onMapLongClick)
    val latestMarkerClick by rememberUpdatedState(onMarkerClick)
    val latestMarkerDragEnd by rememberUpdatedState(onMarkerDragEnd)
    val latestInteractive by rememberUpdatedState(interactive)

    var mapReady by remember(controller) { mutableStateOf(false) }
    var mapView by remember(controller) { mutableStateOf<MapView?>(null) }
    val appliedMarkers = remember(controller, mapReady) { mutableMapOf<String, MapMarker>() }
    val appliedPolygons = remember(controller, mapReady) { mutableMapOf<String, MapPolygon>() }

    val (mapType, nightMode) = resolveGoogleStyle(style)

    AndroidView(
        modifier = modifier,
        factory = { ctx ->
            MapView(ctx).apply {
                mapView = this
                onCreate(Bundle())
                getMapAsync { googleMap ->
                    if (mapView !== this) return@getMapAsync
                    controller.attach(googleMap, this)
                    controller.applyBaseMap(mapType, nightMode)
                    controller.setTrafficEnabled(trafficEnabled)
                    controller.setGesturesEnabled(interactive)
                    controller.updateCallbacks(
                        onMapClick = { if (latestInteractive) latestClick?.invoke(it) ?: false else false },
                        onMapLongClick = { if (latestInteractive) latestLongClick?.invoke(it) },
                        onMarkerClick = { latestMarkerClick?.invoke(it) },
                        onMarkerDragEnd = { id, pt ->
                            appliedMarkers.remove(id)
                            latestMarkerDragEnd?.invoke(id, pt)
                        },
                    )
                    mapReady = true
                }
            }
        },
        update = {
            if (mapReady) {
                controller.applyBaseMap(mapType, nightMode)
                controller.setTrafficEnabled(trafficEnabled)
                controller.setGesturesEnabled(interactive)
                controller.updateCallbacks(
                    onMapClick = { if (latestInteractive) latestClick?.invoke(it) ?: false else false },
                    onMapLongClick = { if (latestInteractive) latestLongClick?.invoke(it) },
                    onMarkerClick = { latestMarkerClick?.invoke(it) },
                    onMarkerDragEnd = { id, pt ->
                        appliedMarkers.remove(id)
                        latestMarkerDragEnd?.invoke(id, pt)
                    },
                )
            }
        },
        onRelease = { view ->
            mapReady = false
            controller.detach()
            mapView = null
            runCatching { view.onDestroy() }
        },
    )

    DisposableEffect(lifecycleOwner, mapView) {
        val view = mapView
        if (view == null) {
            onDispose { }
        } else {
            val observer = LifecycleEventObserver { _, event ->
                when (event) {
                    Lifecycle.Event.ON_START -> runCatching { view.onStart() }
                    Lifecycle.Event.ON_RESUME -> runCatching { view.onResume() }
                    Lifecycle.Event.ON_PAUSE -> runCatching { view.onPause() }
                    Lifecycle.Event.ON_STOP -> runCatching { view.onStop() }
                    else -> Unit
                }
            }
            lifecycleOwner.lifecycle.addObserver(observer)
            onDispose {
                val state = lifecycleOwner.lifecycle.currentState
                lifecycleOwner.lifecycle.removeObserver(observer)
                if (state.isAtLeast(Lifecycle.State.RESUMED)) runCatching { view.onPause() }
                if (state.isAtLeast(Lifecycle.State.STARTED)) runCatching { view.onStop() }
            }
        }
    }

    // Prepare route geometries with synchronous LRU cache lookup first
    val routeGeometryKeys = remember(routes) { routes.map { it.copy(playbackProgress = null) } }
    var preparedRoutes by remember {
        mutableStateOf(routeGeometryKeys.mapNotNull(PreparedMapRoute::getCached))
    }
    LaunchedEffect(routeGeometryKeys) {
        val cached = routeGeometryKeys.mapNotNull(PreparedMapRoute::getCached)
        if (cached.size == routeGeometryKeys.size) {
            preparedRoutes = cached
        } else {
            preparedRoutes = withContext(Dispatchers.Default) {
                routeGeometryKeys.map(PreparedMapRoute::prepare)
            }
        }
    }

    val progressByRouteId = remember(routes) { routes.associate { it.id to it.playbackProgress } }
    val appliedProgress = remember(controller, mapReady) { mutableMapOf<String, MapRoutePlaybackProgress?>() }
    LaunchedEffect(mapReady, preparedRoutes) {
        if (!mapReady) return@LaunchedEffect
        val usedIds = mutableSetOf<String>()
        preparedRoutes.forEach { prepared ->
            val route = prepared.route
            val colorArgb = route.color.toArgb()
            val routeProgress = progressByRouteId[route.id]
            prepared.segments.forEachIndexed { index, segment ->
                val outlineColor = route.outlineColor
                if (outlineColor != null && route.outlineWidthDp > 0f) {
                    val outlineId = "${route.id}-outline-$index"
                    usedIds += outlineId
                    controller.upsertPolyline(
                        id = outlineId,
                        points = segment.coordinates,
                        colorArgb = outlineColor.toArgb(),
                        widthDp = route.outlineWidthDp,
                        zIndex = route.zIndex - 0.05f,
                        round = true,
                    )
                }
                val mainId = "${route.id}-seg-$index"
                usedIds += mainId
                val spans = segment.strokeSpansForProgress(routeProgress?.fractionFor(index) ?: 0.0)
                    .filter { it.segments > 0.0 }
                    .map { StyleSpan(it.colorArgb, it.segments) }
                controller.upsertPolyline(
                    id = mainId,
                    points = segment.coordinates,
                    colorArgb = colorArgb,
                    widthDp = route.widthDp,
                    zIndex = route.zIndex,
                    round = true,
                    spans = spans,
                )
            }
            route.gaps.filter { it.from.isValid() && it.to.isValid() }.forEachIndexed { index, gap ->
                val gapId = "${route.id}-gap-$index"
                usedIds += gapId
                controller.upsertPolyline(
                    id = gapId,
                    points = listOf(gap.from, gap.to),
                    colorArgb = PreparedMapRoute.gapColorArgb(colorArgb),
                    widthDp = PreparedMapRoute.gapWidthDp(route.widthDp),
                    zIndex = route.zIndex - 0.1f,
                    round = false,
                    dashed = true,
                )
            }
            appliedProgress[route.id] = routeProgress
        }
        controller.removePolylines { it !in usedIds }
    }

    // Fast-path playback progress update: only touches StyleSpans without rebuilding geometry.
    LaunchedEffect(mapReady, progressByRouteId, preparedRoutes) {
        if (!mapReady) return@LaunchedEffect
        preparedRoutes.forEach { prepared ->
            val id = prepared.route.id
            val next = progressByRouteId[id]
            if (appliedProgress[id] == next) return@forEach
            prepared.segments.forEachIndexed { index, segment ->
                val spans = segment.strokeSpansForProgress(next?.fractionFor(index) ?: 0.0)
                    .filter { it.segments > 0.0 }
                    .map { StyleSpan(it.colorArgb, it.segments) }
                controller.updatePolylineSpans("$id-seg-$index", spans)
            }
            appliedProgress[id] = next
        }
    }

    var zoomBucket by remember(controller) { mutableIntStateOf(33) }
    var cameraPoseTick by remember(controller) { mutableIntStateOf(0) }
    DisposableEffect(controller, mapReady) {
        if (!mapReady) return@DisposableEffect onDispose { }
        val sub = controller.observeCamera {
            val cam = controller.camera ?: return@observeCamera
            val bucket = (cam.zoom * 2.0).roundToInt()
            if (zoomBucket != bucket) zoomBucket = bucket
            if (cam.pitch >= 1.0) cameraPoseTick += 1
        }
        onDispose { sub.close() }
    }

    // Direction arrows as lightweight markers when requested on any route
    val arrowBitmap = remember(density) { createDirectionArrowBitmap(density) }
    val allMarkers = remember(controller, markers, preparedRoutes, arrowBitmap, controller.bearing, zoomBucket, cameraPoseTick) {
        val arrows = preparedRoutes.flatMap { prepared ->
            if (prepared.route.effectiveArrowStyle == MapRouteArrowStyle.NONE) emptyList()
            else {
                val cam = controller.camera
                val center = cam?.center
                val visible = if (cam != null && center != null) {
                    prepared.arrowsForZoom(cam.zoom, center.latitude)
                } else {
                    prepared.directionArrows
                }
                visible.mapIndexed { idx, arrow ->
                    MapMarker(
                        id = "__arrow_${prepared.route.id}_$idx",
                        coordinate = arrow.coordinate,
                        icon = MapMarkerIcon.BitmapImage(arrowBitmap),
                        anchorX = 0.5f,
                        anchorY = 0.5f,
                        rotationDegrees = arrow.bearingDegrees,
                        flat = true,
                        zIndex = prepared.route.zIndex + 0.2f,
                    )
                }
            }
        }
        (arrows + markers).map { m ->
            val heading = m.mapBearingDegrees?.takeIf { it.isFinite() }
            if (heading != null) {
                m.copy(
                    rotationDegrees = controller.screenRotationForBearing(m.coordinate, heading),
                    flat = false,
                )
            } else {
                m
            }
        }
    }

    LaunchedEffect(mapReady, allMarkers) {
        if (!mapReady) return@LaunchedEffect
        val valid = allMarkers.filter { it.coordinate.isValid() }
        val wanted = valid.map { it.id }.toSet()
        controller.removeMarkersNotIn(wanted)
        appliedMarkers.keys.retainAll(wanted)
        valid.forEach { marker ->
            val prev = appliedMarkers[marker.id]
            if (prev == marker) return@forEach
            val onlyMoved = prev != null && prev.copy(
                coordinate = marker.coordinate,
                rotationDegrees = marker.rotationDegrees,
                mapBearingDegrees = marker.mapBearingDegrees,
            ) == marker
            if (onlyMoved) {
                controller.moveMarker(marker.id, marker.coordinate, marker.rotationDegrees.toFloat())
            } else {
                controller.upsertMarker(
                    id = marker.id,
                    coordinate = marker.coordinate,
                    icon = marker.icon,
                    size = marker.size,
                    anchorX = marker.anchorX,
                    anchorY = marker.anchorY,
                    rotationDegrees = marker.rotationDegrees.toFloat(),
                    flat = marker.flat,
                    zIndex = marker.zIndex,
                    draggable = marker.draggable,
                )
            }
            appliedMarkers[marker.id] = marker
        }
    }

    LaunchedEffect(mapReady, polygons) {
        if (!mapReady) return@LaunchedEffect
        val wanted = polygons.map { it.id }.toSet()
        controller.removePolygonsNotIn(wanted)
        appliedPolygons.keys.retainAll(wanted)
        polygons.forEach { polygon ->
            if (appliedPolygons[polygon.id] == polygon) return@forEach
            val effectiveZIndex = if (polygon.placement == MapPolygonPlacement.BELOW_LABELS && polygon.zIndex >= 0f) {
                polygon.zIndex - 10f
            } else {
                polygon.zIndex
            }
            controller.upsertPolygon(
                id = polygon.id,
                points = polygon.points,
                holes = polygon.holes,
                fillArgb = polygon.fillColor.toArgb(),
                strokeArgb = polygon.strokeColor.toArgb(),
                strokeWidthDp = polygon.strokeWidthDp,
                zIndex = effectiveZIndex,
            )
            appliedPolygons[polygon.id] = polygon
        }
    }
}

private fun resolveGoogleStyle(style: MapStyleSpec): Pair<Int, Boolean> = when (style) {
    is MapStyleSpec.Standard -> {
        val type = when (style.appearance) {
            MapAppearance.SATELLITE -> GoogleMap.MAP_TYPE_SATELLITE
            MapAppearance.HYBRID -> GoogleMap.MAP_TYPE_HYBRID
            MapAppearance.TERRAIN -> GoogleMap.MAP_TYPE_TERRAIN
            MapAppearance.LIGHT, MapAppearance.DARK -> GoogleMap.MAP_TYPE_NORMAL
        }
        type to style.darkTheme
    }
    is MapStyleSpec.CustomUri -> GoogleMap.MAP_TYPE_NORMAL to (style.darkScrimAlpha > 0f)
}

private fun createDirectionArrowBitmap(density: Float): Bitmap {
    val side = (9f * density).roundToInt().coerceAtLeast(12)
    val bitmap = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    canvas.scale(side / 12f, side / 12f)
    val arrow = Path().apply {
        moveTo(6f, 1.2f)
        lineTo(10.6f, 10.8f)
        lineTo(6f, 8.2f)
        lineTo(1.4f, 10.8f)
        close()
    }
    canvas.drawPath(arrow, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE })
    return bitmap
}
