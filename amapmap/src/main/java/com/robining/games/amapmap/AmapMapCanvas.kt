package com.robining.games.amapmap

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Point
import android.view.MotionEvent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.amap.api.maps.AMap
import com.amap.api.maps.AMapOptions
import com.amap.api.maps.CameraUpdateFactory
import com.amap.api.maps.TextureMapView
import com.amap.api.maps.model.BitmapDescriptor
import com.amap.api.maps.model.BitmapDescriptorFactory
import com.amap.api.maps.model.CameraPosition
import com.amap.api.maps.model.LatLng
import com.amap.api.maps.model.LatLngBounds
import com.amap.api.maps.model.Marker
import com.amap.api.maps.model.MarkerOptions
import com.amap.api.maps.model.Polygon
import com.amap.api.maps.model.PolygonHoleOptions
import com.amap.api.maps.model.PolygonOptions
import com.amap.api.maps.model.Polyline
import com.amap.api.maps.model.PolylineOptions
import com.robining.games.map.AppMapController
import com.robining.games.map.MapAppearance
import com.robining.games.map.MapAttributionAlignment
import com.robining.games.map.MapAttributionPlacement
import com.robining.games.map.MapCamera
import com.robining.games.map.MapCameraUpdate
import com.robining.games.map.MapCoordinate
import com.robining.games.map.MapEdgeInsets
import com.robining.games.map.MapMarker
import com.robining.games.map.MapMarkerIcon
import com.robining.games.map.MapPolygon
import com.robining.games.map.MapPolygonPlacement
import com.robining.games.map.MapRoute
import com.robining.games.map.MapRouteArrowStyle
import com.robining.games.map.MapStyleSpec
import com.robining.games.map.PreparedMapRoute
import com.robining.games.map.screenRotationForBearing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

internal class AmapMapController(initialCamera: MapCamera) : AppMapController {
    private var map: AMap? = null
    private var mapView: TextureMapView? = null
    private var requestedCamera = initialCamera
    private var bearingState by mutableDoubleStateOf(normalizeBearing(initialCamera.bearing))
    private var userCameraMovedListener: (() -> Unit)? = null
    private val cameraListeners = mutableListOf<() -> Unit>()
    private var moveMarkerHandler: ((String, MapCoordinate, Float?) -> Unit)? = null

    override val camera: MapCamera?
        get() {
            val pos = map?.cameraPosition ?: return null
            val wgs = AmapCoordinateTransform.gcj02ToWgs84(MapCoordinate(pos.target.latitude, pos.target.longitude))
            return MapCamera(
                center = wgs,
                zoom = pos.zoom.toDouble(),
                pitch = pos.tilt.toDouble(),
                bearing = normalizeBearing(pos.bearing.toDouble()),
            )
        }

    override val bearing: Double get() = bearingState

    override val viewportWidthPx: Int get() = mapView?.width ?: 0

    override val viewportHeightPx: Int get() = mapView?.height ?: 0

    fun attach(map: AMap, view: TextureMapView) {
        this.map = map
        this.mapView = view
        moveTo(requestedCamera, animate = false)
    }

    fun setMoveMarkerHandler(handler: ((String, MapCoordinate, Float?) -> Unit)?) {
        moveMarkerHandler = handler
    }

    fun detach() {
        map = null
        mapView = null
        moveMarkerHandler = null
    }

    override fun moveTo(camera: MapCamera, animate: Boolean) {
        requestedCamera = camera
        bearingState = normalizeBearing(camera.bearing)
        val aMap = map ?: return
        val target = camera.center?.let {
            val gcj = AmapCoordinateTransform.wgs84ToGcj02(it)
            LatLng(gcj.latitude, gcj.longitude)
        } ?: aMap.cameraPosition?.target ?: return
        val update = CameraUpdateFactory.newCameraPosition(
            CameraPosition(
                target,
                camera.zoom.toFloat(),
                camera.pitch.toFloat(),
                camera.bearing.toFloat(),
            ),
        )
        if (animate) aMap.animateCamera(update) else aMap.moveCamera(update)
    }

    override fun updateCamera(update: MapCameraUpdate, animate: Boolean) {
        requestedCamera = requestedCamera.copy(
            center = update.center ?: requestedCamera.center,
            zoom = update.zoom ?: requestedCamera.zoom,
            pitch = update.pitch ?: requestedCamera.pitch,
            bearing = update.bearing ?: requestedCamera.bearing,
        )
        update.bearing?.let { bearingState = normalizeBearing(it) }
        val aMap = map ?: return
        val currentPos = aMap.cameraPosition ?: return
        val target = update.center?.let {
            val gcj = AmapCoordinateTransform.wgs84ToGcj02(it)
            LatLng(gcj.latitude, gcj.longitude)
        } ?: currentPos.target ?: return
        val cameraUpdate = CameraUpdateFactory.newCameraPosition(
            CameraPosition(
                target,
                (update.zoom ?: currentPos.zoom.toDouble()).toFloat(),
                (update.pitch ?: currentPos.tilt.toDouble()).toFloat(),
                (update.bearing ?: currentPos.bearing.toDouble()).toFloat(),
            ),
        )
        if (animate) aMap.animateCamera(cameraUpdate) else aMap.moveCamera(cameraUpdate)
    }

    override fun fitBounds(points: List<MapCoordinate>, insets: MapEdgeInsets, animate: Boolean): Boolean {
        val aMap = map ?: return false
        val view = mapView ?: return false
        val valid = points.filter { it.isValid() }
        if (valid.isEmpty() || view.width == 0 || view.height == 0) return false
        val first = valid.first()
        if (valid.all { it.latitude == first.latitude && it.longitude == first.longitude }) {
            moveTo(MapCamera(first, zoom = 16.0), animate = animate)
            return true
        }
        val builder = LatLngBounds.Builder()
        valid.forEach { pt ->
            val gcj = AmapCoordinateTransform.wgs84ToGcj02(pt)
            builder.include(LatLng(gcj.latitude, gcj.longitude))
        }
        val bounds = runCatching { builder.build() }.getOrNull() ?: return false
        val update = CameraUpdateFactory.newLatLngBoundsRect(
            bounds,
            insets.start.toInt().coerceAtLeast(0),
            insets.end.toInt().coerceAtLeast(0),
            insets.top.toInt().coerceAtLeast(0),
            insets.bottom.toInt().coerceAtLeast(0),
        )
        return runCatching {
            if (animate) aMap.animateCamera(update) else aMap.moveCamera(update)
            true
        }.getOrDefault(false)
    }

    override fun project(coordinate: MapCoordinate): Offset? {
        val aMap = map ?: return null
        val gcj = AmapCoordinateTransform.wgs84ToGcj02(coordinate)
        val pt = runCatching { aMap.projection.toScreenLocation(LatLng(gcj.latitude, gcj.longitude)) }.getOrNull()
            ?: return null
        return Offset(pt.x.toFloat(), pt.y.toFloat())
    }

    override fun unproject(offset: Offset): MapCoordinate? {
        val aMap = map ?: return null
        val latLng = runCatching {
            aMap.projection.fromScreenLocation(Point(offset.x.toInt(), offset.y.toInt()))
        }.getOrNull() ?: return null
        return AmapCoordinateTransform.gcj02ToWgs84(MapCoordinate(latLng.latitude, latLng.longitude))
    }

    override fun observeCamera(onChange: () -> Unit): AutoCloseable {
        cameraListeners += onChange
        return AutoCloseable { cameraListeners -= onChange }
    }

    override fun setOnUserCameraMoved(listener: (() -> Unit)?) {
        userCameraMovedListener = listener
    }

    override fun moveMarker(id: String, coordinate: MapCoordinate, rotationDegrees: Float?) {
        moveMarkerHandler?.invoke(id, coordinate, rotationDegrees)
    }

    override fun captureSnapshot(onResult: (Bitmap?) -> Unit) {
        val aMap = map
        if (aMap == null) {
            onResult(null)
            return
        }
        aMap.getMapScreenShot(
            object : AMap.OnMapScreenShotListener {
                override fun onMapScreenShot(bitmap: Bitmap?) = onResult(bitmap)
                override fun onMapScreenShot(bitmap: Bitmap?, status: Int) = Unit
            },
        )
    }

    internal fun notifyUserCameraMoved() {
        userCameraMovedListener?.invoke()
    }

    internal fun notifyCameraChanged(bearingDegrees: Double) {
        val normalized = normalizeBearing(bearingDegrees)
        if (bearingState != normalized) bearingState = normalized
        cameraListeners.toList().forEach { it() }
    }

    private fun normalizeBearing(degrees: Double): Double = ((degrees % 360.0) + 360.0) % 360.0
}

@Composable
internal fun AmapMapCanvas(
    modifier: Modifier,
    controller: AmapMapController,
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
    val renderState = remember(controller) { AmapRenderState(controller) }
    val lifecycleOwner = LocalLifecycleOwner.current
    val density = LocalDensity.current.density
    val latestClick by rememberUpdatedState(onMapClick)
    val latestLongClick by rememberUpdatedState(onMapLongClick)
    val latestMarkerClick by rememberUpdatedState(onMarkerClick)
    val latestMarkerDragEnd by rememberUpdatedState(onMarkerDragEnd)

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

    var zoomBucket by remember(controller) { mutableIntStateOf(33) }
    var cameraPoseTick by remember(controller) { mutableIntStateOf(0) }
    DisposableEffect(controller) {
        val sub = controller.observeCamera {
            val cam = controller.camera ?: return@observeCamera
            val bucket = (cam.zoom * 2.0).roundToInt()
            if (zoomBucket != bucket) zoomBucket = bucket
            if (cam.pitch >= 1.0) cameraPoseTick += 1
        }
        onDispose { sub.close() }
    }

    val arrowBitmap = remember(density) { createAmapDirectionArrowBitmap(density) }
    val effectiveMarkers = remember(controller, markers, preparedRoutes, arrowBitmap, controller.bearing, zoomBucket, cameraPoseTick) {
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

    DisposableEffect(lifecycleOwner, renderState) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> renderState.onResume()
                Lifecycle.Event.ON_PAUSE -> renderState.onPause()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            renderState.destroy()
        }
    }

    val progressByRouteId = remember(routes) { routes.associate { it.id to it.playbackProgress } }

    AndroidView(
        modifier = modifier,
        factory = { context ->
            renderState.create(
                context = context,
                initiallyResumed = lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED),
            )
        },
        update = {
            renderState.render(
                style = style,
                preparedRoutes = preparedRoutes,
                progressByRouteId = progressByRouteId,
                markers = effectiveMarkers,
                polygons = polygons,
                interactive = interactive,
                trafficEnabled = trafficEnabled,
                attributionPlacement = attributionPlacement,
                onMapClick = latestClick,
                onMapLongClick = latestLongClick,
                onMarkerClick = latestMarkerClick,
                onMarkerDragEnd = latestMarkerDragEnd,
            )
        },
    )
}

private class AmapRenderState(private val controller: AmapMapController) {
    private var appContext: Context? = null
    private var density: Float = 1f
    private var mapView: TextureMapView? = null
    private var map: AMap? = null
    private var resumed: Boolean = false
    private var touchListener: AMap.OnMapTouchListener? = null
    private var cameraChangeListener: AMap.OnCameraChangeListener? = null
    private var currentMapClick: ((MapCoordinate) -> Boolean)? = null
    private var currentMapLongClick: ((MapCoordinate) -> Unit)? = null
    private var currentMarkerClick: ((String) -> Unit)? = null
    private var currentMarkerDragEnd: ((String, MapCoordinate) -> Unit)? = null
    private var currentInteractive: Boolean = true

    private var lastMapType: Int? = null
    private var lastTraffic: Boolean? = null
    private var lastInteractive: Boolean? = null
    private var lastAttributionPlacement: MapAttributionPlacement? = null
    private var lastRoutesSignature: Any? = null
    private var lastPolygons: List<MapPolygon>? = null

    private val routePolylines = mutableListOf<Polyline>()
    private val renderedMarkers = mutableMapOf<String, Marker>()
    private val appliedMarkers = mutableMapOf<String, MapMarker>()
    private val renderedPolygons = mutableMapOf<String, Polygon>()
    private val resIconCache = mutableMapOf<Pair<Int, Int>, BitmapDescriptor>()
    private val bitmapIconCache = mutableMapOf<String, Pair<Bitmap, BitmapDescriptor>>()

    fun create(context: Context, initiallyResumed: Boolean = false): TextureMapView = TextureMapView(context).also { view ->
        appContext = context.applicationContext
        density = context.resources.displayMetrics.density
        view.onCreate(null)
        mapView = view
        if (initiallyResumed) onResume()
        map = view.map.also { aMap ->
            controller.attach(aMap, view)
            controller.setMoveMarkerHandler { id, coord, rot ->
                val marker = renderedMarkers[id] ?: return@setMoveMarkerHandler
                marker.position = AmapCoordinateTransform.wgs84ToGcj02(coord).toLatLng()
                if (rot != null) marker.rotateAngle = toAmapRotateAngle(rot)
            }
            aMap.uiSettings.isZoomControlsEnabled = false
            aMap.uiSettings.isCompassEnabled = false
            aMap.uiSettings.isScaleControlsEnabled = false

            touchListener = AMap.OnMapTouchListener { event ->
                if (event.actionMasked == MotionEvent.ACTION_MOVE) controller.notifyUserCameraMoved()
            }
            aMap.addOnMapTouchListener(touchListener)

            cameraChangeListener = object : AMap.OnCameraChangeListener {
                override fun onCameraChange(position: CameraPosition?) {
                    position?.let { controller.notifyCameraChanged(it.bearing.toDouble()) }
                }

                override fun onCameraChangeFinish(position: CameraPosition?) {
                    position?.let { controller.notifyCameraChanged(it.bearing.toDouble()) }
                }
            }
            aMap.setOnCameraChangeListener(cameraChangeListener)
            aMap.setOnMapClickListener { pos ->
                if (!currentInteractive) return@setOnMapClickListener
                currentMapClick?.invoke(
                    AmapCoordinateTransform.gcj02ToWgs84(MapCoordinate(pos.latitude, pos.longitude)),
                )
            }
            aMap.setOnMapLongClickListener { pos ->
                if (!currentInteractive) return@setOnMapLongClickListener
                currentMapLongClick?.invoke(
                    AmapCoordinateTransform.gcj02ToWgs84(MapCoordinate(pos.latitude, pos.longitude)),
                )
            }
            aMap.setOnMarkerClickListener { marker ->
                val id = marker.`object` as? String
                if (id == null || id.startsWith(AMAP_INTERNAL_ARROW_PREFIX)) return@setOnMarkerClickListener false
                currentMarkerClick?.invoke(id)
                !marker.isDraggable
            }
            aMap.setOnMarkerDragListener(
                object : AMap.OnMarkerDragListener {
                    override fun onMarkerDragStart(marker: Marker?) = Unit
                    override fun onMarkerDrag(marker: Marker?) = Unit
                    override fun onMarkerDragEnd(marker: Marker?) {
                        val m = marker ?: return
                        val id = m.`object` as? String ?: return
                        appliedMarkers.remove(id)
                        val pos = m.position ?: return
                        currentMarkerDragEnd?.invoke(
                            id,
                            AmapCoordinateTransform.gcj02ToWgs84(MapCoordinate(pos.latitude, pos.longitude)),
                        )
                    }
                },
            )
        }
    }

    fun render(
        style: MapStyleSpec,
        preparedRoutes: List<PreparedMapRoute>,
        progressByRouteId: Map<String, com.robining.games.map.MapRoutePlaybackProgress?>,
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
        val activeMap = map ?: return
        currentMapClick = onMapClick
        currentMapLongClick = onMapLongClick
        currentMarkerClick = onMarkerClick
        currentMarkerDragEnd = onMarkerDragEnd
        currentInteractive = interactive

        val targetMapType = when (style) {
            is MapStyleSpec.Standard -> when (style.appearance) {
                MapAppearance.SATELLITE, MapAppearance.HYBRID -> AMap.MAP_TYPE_SATELLITE
                MapAppearance.TERRAIN -> AMap.MAP_TYPE_NORMAL
                MapAppearance.LIGHT, MapAppearance.DARK ->
                    if (style.darkTheme) AMap.MAP_TYPE_NIGHT else AMap.MAP_TYPE_NORMAL
            }
            is MapStyleSpec.CustomUri -> if (style.darkScrimAlpha > 0f) AMap.MAP_TYPE_NIGHT else AMap.MAP_TYPE_NORMAL
        }
        if (lastMapType != targetMapType) {
            lastMapType = targetMapType
            activeMap.mapType = targetMapType
        }
        if (lastTraffic != trafficEnabled) {
            lastTraffic = trafficEnabled
            activeMap.isTrafficEnabled = trafficEnabled
        }
        if (lastInteractive != interactive) {
            lastInteractive = interactive
            activeMap.uiSettings.setAllGesturesEnabled(interactive)
        }
        if (lastAttributionPlacement != attributionPlacement) {
            lastAttributionPlacement = attributionPlacement
            if (attributionPlacement != null) {
                activeMap.uiSettings.logoPosition = when (attributionPlacement.alignment) {
                    MapAttributionAlignment.BOTTOM_START -> AMapOptions.LOGO_POSITION_BOTTOM_LEFT
                    MapAttributionAlignment.BOTTOM_CENTER -> AMapOptions.LOGO_POSITION_BOTTOM_CENTER
                    MapAttributionAlignment.BOTTOM_END -> AMapOptions.LOGO_POSITION_BOTTOM_RIGHT
                }
                if (attributionPlacement.marginBottomPx >= 0) {
                    runCatching { activeMap.uiSettings.setLogoBottomMargin(attributionPlacement.marginBottomPx) }
                }
            }
        }

        val routeSig = preparedRoutes to progressByRouteId
        if (lastRoutesSignature != routeSig) {
            lastRoutesSignature = routeSig
            routePolylines.forEach(Polyline::remove)
            routePolylines.clear()
            preparedRoutes.forEach { prepared ->
                val route = prepared.route
                val colorArgb = route.color.toArgb()
                val progress = progressByRouteId[route.id]
                prepared.segments.forEachIndexed { segIdx, segment ->
                    if (segment.coordinates.size < 2) return@forEachIndexed
                    val latLngs = segment.coordinates.map { AmapCoordinateTransform.wgs84ToGcj02(it).toLatLng() }
                    val outlineColor = route.outlineColor
                    if (outlineColor != null && route.outlineWidthDp > 0f) {
                        routePolylines += activeMap.addPolyline(
                            PolylineOptions()
                                .addAll(latLngs)
                                .width(route.outlineWidthDp * density)
                                .color(outlineColor.toArgb())
                                .zIndex(route.zIndex - 0.05f),
                        )
                    }
                    val fraction = progress?.fractionFor(segIdx) ?: 0.0
                    val spans = segment.strokeSpansForProgress(fraction)
                    if (spans.size <= 1) {
                        val color = spans.firstOrNull()?.colorArgb ?: colorArgb
                        routePolylines += activeMap.addPolyline(
                            PolylineOptions()
                                .addAll(latLngs)
                                .width(route.widthDp * density)
                                .color(color)
                                .zIndex(route.zIndex),
                        )
                    } else {
                        // Map each edge i -> (i+1) to its span color using rounded non-overlapping boundaries
                        val colors = IntArray(latLngs.size - 1) { colorArgb }
                        var cursor = 0.0
                        spans.forEach { span ->
                            if (span.segments <= 0.0) return@forEach
                            val startEdge = cursor.roundToInt().coerceAtLeast(0)
                            val nextCursor = cursor + span.segments
                            val endEdge = nextCursor.roundToInt().coerceAtMost(colors.size)
                            if (startEdge < colors.size && endEdge > startEdge) {
                                for (e in startEdge until endEdge) colors[e] = span.colorArgb
                            }
                            cursor = nextCursor
                        }
                        routePolylines += activeMap.addPolyline(
                            PolylineOptions()
                                .addAll(latLngs)
                                .width(route.widthDp * density)
                                .colorValues(colors.toList())
                                .useGradient(true)
                                .zIndex(route.zIndex),
                        )
                    }
                }
                route.gaps.filter { it.from.isValid() && it.to.isValid() }.forEach { gap ->
                    routePolylines += activeMap.addPolyline(
                        PolylineOptions()
                            .add(
                                AmapCoordinateTransform.wgs84ToGcj02(gap.from).toLatLng(),
                                AmapCoordinateTransform.wgs84ToGcj02(gap.to).toLatLng(),
                            )
                            .width(PreparedMapRoute.gapWidthDp(route.widthDp) * density)
                            .color(PreparedMapRoute.gapColorArgb(colorArgb))
                            .setDottedLine(true)
                            .zIndex(route.zIndex - 0.1f),
                    )
                }
            }
        }

        val validMarkers = markers.filter { it.coordinate.isValid() }
        val wantedMarkerIds = validMarkers.map { it.id }.toSet()
        renderedMarkers.keys.filterNot { it in wantedMarkerIds }.forEach { stale ->
            renderedMarkers.remove(stale)?.remove()
            appliedMarkers.remove(stale)
            bitmapIconCache.remove(stale)
        }
        validMarkers.forEach { marker ->
            val prev = appliedMarkers[marker.id]
            if (prev == marker) return@forEach
            val existing = renderedMarkers[marker.id]
            val onlyMoved = existing != null && prev != null && prev.copy(
                coordinate = marker.coordinate,
                rotationDegrees = marker.rotationDegrees,
                mapBearingDegrees = marker.mapBearingDegrees,
            ) == marker
            if (onlyMoved) {
                existing.position = AmapCoordinateTransform.wgs84ToGcj02(marker.coordinate).toLatLng()
                existing.rotateAngle = toAmapRotateAngle(marker.rotationDegrees.toFloat())
            } else {
                existing?.remove()
                val option = MarkerOptions()
                    .position(AmapCoordinateTransform.wgs84ToGcj02(marker.coordinate).toLatLng())
                    .anchor(marker.anchorX, marker.anchorY)
                    .rotateAngle(toAmapRotateAngle(marker.rotationDegrees.toFloat()))
                    .setFlat(marker.flat)
                    .zIndex(marker.zIndex)
                    .draggable(marker.draggable)
                resolveMarkerIcon(marker.id, marker.icon, marker.size)?.let(option::icon)
                val added = activeMap.addMarker(option)
                if (added != null) {
                    added.`object` = marker.id
                    renderedMarkers[marker.id] = added
                }
            }
            appliedMarkers[marker.id] = marker
        }

        if (lastPolygons != polygons) {
            lastPolygons = polygons.toList()
            val wantedPolyIds = polygons.map { it.id }.toSet()
            renderedPolygons.keys.filterNot { it in wantedPolyIds }.forEach { stale ->
                renderedPolygons.remove(stale)?.remove()
            }
            polygons.forEach { polygon ->
                val outer = polygon.points.filter { it.isValid() }
                renderedPolygons.remove(polygon.id)?.remove()
                if (outer.size < 3) return@forEach
                val effectiveZIndex = if (polygon.placement == MapPolygonPlacement.BELOW_LABELS && polygon.zIndex >= 0f) {
                    -1f
                } else {
                    polygon.zIndex
                }
                val options = PolygonOptions()
                    .addAll(outer.map { AmapCoordinateTransform.wgs84ToGcj02(it).toLatLng() })
                    .fillColor(polygon.fillColor.toArgb())
                    .strokeColor(polygon.strokeColor.toArgb())
                    .strokeWidth(polygon.strokeWidthDp * density)
                    .zIndex(effectiveZIndex)
                val holes = polygon.holes.mapNotNull { hole ->
                    val validHole = hole.filter { it.isValid() }
                    if (validHole.size < 3) null
                    else PolygonHoleOptions().addAll(validHole.map { AmapCoordinateTransform.wgs84ToGcj02(it).toLatLng() })
                }
                if (holes.isNotEmpty()) options.addHoles(holes)
                runCatching { activeMap.addPolygon(options) }.getOrNull()?.let { renderedPolygons[polygon.id] = it }
            }
        }
    }

    private fun resolveMarkerIcon(id: String, icon: MapMarkerIcon, size: Double): BitmapDescriptor? = when (icon) {
        is MapMarkerIcon.BitmapImage -> {
            if (icon.bitmap.isRecycled) return null
            val cached = bitmapIconCache[id]
            if (cached != null && cached.first === icon.bitmap) {
                cached.second
            } else {
                BitmapDescriptorFactory.fromBitmap(icon.bitmap)?.also {
                    bitmapIconCache[id] = icon.bitmap to it
                }
            }
        }
        is MapMarkerIcon.Resource -> {
            if (icon.resId == 0) return null
            val scalePercent = (size * 100.0).roundToInt().coerceIn(10, 400)
            val key = icon.resId to scalePercent
            resIconCache[key]?.let { return it }
            val context = appContext ?: return BitmapDescriptorFactory.fromResource(icon.resId)
            val descriptor = runCatching {
                val drawable = ContextCompat.getDrawable(context, icon.resId) ?: return@runCatching null
                val baseW = drawable.intrinsicWidth.takeIf { it > 0 } ?: (48 * density).roundToInt()
                val baseH = drawable.intrinsicHeight.takeIf { it > 0 } ?: (48 * density).roundToInt()
                val targetWidth = (baseW * scalePercent / 100f).roundToInt().coerceAtLeast(1)
                val targetHeight = (baseH * scalePercent / 100f).roundToInt().coerceAtLeast(1)
                val bmp = Bitmap.createBitmap(targetWidth, targetHeight, Bitmap.Config.ARGB_8888)
                val canvas = Canvas(bmp)
                drawable.setBounds(0, 0, targetWidth, targetHeight)
                drawable.draw(canvas)
                BitmapDescriptorFactory.fromBitmap(bmp)
            }.getOrNull() ?: BitmapDescriptorFactory.fromResource(icon.resId)
            if (descriptor != null) resIconCache[key] = descriptor
            descriptor
        }
    }

    fun onResume() {
        val view = mapView ?: return
        if (resumed) return
        resumed = true
        runCatching { view.onResume() }
    }

    fun onPause() {
        val view = mapView ?: return
        if (!resumed) return
        resumed = false
        runCatching { view.onPause() }
    }

    fun destroy() {
        onPause()
        touchListener?.let { listener -> map?.removeOnMapTouchListener(listener) }
        touchListener = null
        map?.setOnCameraChangeListener(null)
        cameraChangeListener = null
        currentMapClick = null
        currentMapLongClick = null
        currentMarkerClick = null
        currentMarkerDragEnd = null
        lastMapType = null
        lastTraffic = null
        lastInteractive = null
        lastAttributionPlacement = null
        lastRoutesSignature = null
        lastPolygons = null
        resIconCache.clear()
        bitmapIconCache.clear()
        renderedMarkers.clear()
        appliedMarkers.clear()
        renderedPolygons.clear()
        routePolylines.clear()
        controller.detach()
        mapView?.onDestroy()
        map = null
        mapView = null
        appContext = null
    }

    private fun MapCoordinate.toLatLng() = LatLng(latitude, longitude)
}

private const val AMAP_INTERNAL_ARROW_PREFIX = "__arrow_"

/** AMap `MarkerOptions.rotateAngle` rotates counter-clockwise from north; `:imap` uses clockwise degrees. */
private fun toAmapRotateAngle(clockwiseDegrees: Float): Float =
    ((360f - ((clockwiseDegrees % 360f + 360f) % 360f)) % 360f)

private fun createAmapDirectionArrowBitmap(density: Float): Bitmap {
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
