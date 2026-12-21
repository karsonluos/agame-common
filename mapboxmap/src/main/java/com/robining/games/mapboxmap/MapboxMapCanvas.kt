package com.robining.games.mapboxmap

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.view.Gravity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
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
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.mapbox.android.gestures.MoveGestureDetector
import com.mapbox.android.gestures.RotateGestureDetector
import com.mapbox.android.gestures.ShoveGestureDetector
import com.mapbox.android.gestures.StandardScaleGestureDetector
import com.mapbox.bindgen.Value
import com.mapbox.geojson.Point
import com.mapbox.maps.CameraOptions
import com.mapbox.maps.EdgeInsets
import com.mapbox.maps.MapInitOptions
import com.mapbox.maps.MapView
import com.mapbox.maps.MapboxDelicateApi
import com.mapbox.maps.MapboxExperimental
import com.mapbox.maps.ScreenCoordinate
import com.mapbox.maps.Style
import com.mapbox.maps.extension.style.expressions.dsl.generated.eq
import com.mapbox.maps.extension.style.expressions.dsl.generated.get
import com.mapbox.maps.extension.style.expressions.dsl.generated.literal
import com.mapbox.maps.extension.style.layers.addLayer
import com.mapbox.maps.extension.style.layers.addLayerBelow
import com.mapbox.maps.extension.style.layers.generated.backgroundLayer
import com.mapbox.maps.extension.style.layers.generated.lineLayer
import com.mapbox.maps.extension.style.layers.properties.generated.IconAnchor
import com.mapbox.maps.extension.style.layers.properties.generated.IconRotationAlignment
import com.mapbox.maps.extension.style.layers.properties.generated.ProjectionName
import com.mapbox.maps.extension.style.projection.generated.projection
import com.mapbox.maps.extension.style.projection.generated.setProjection
import com.mapbox.maps.extension.style.sources.addSource
import com.mapbox.maps.extension.style.sources.generated.vectorSource
import com.mapbox.maps.plugin.animation.easeTo
import com.mapbox.maps.plugin.annotation.Annotation
import com.mapbox.maps.plugin.annotation.annotations
import com.mapbox.maps.plugin.annotation.generated.OnPointAnnotationDragListener
import com.mapbox.maps.plugin.annotation.generated.PointAnnotation
import com.mapbox.maps.plugin.annotation.generated.PointAnnotationManager
import com.mapbox.maps.plugin.annotation.generated.PointAnnotationOptions
import com.mapbox.maps.plugin.annotation.generated.createPointAnnotationManager
import com.mapbox.maps.plugin.attribution.attribution
import com.mapbox.maps.plugin.compass.compass
import com.mapbox.maps.plugin.gestures.OnMapClickListener
import com.mapbox.maps.plugin.gestures.OnMapLongClickListener
import com.mapbox.maps.plugin.gestures.OnMoveListener
import com.mapbox.maps.plugin.gestures.OnRotateListener
import com.mapbox.maps.plugin.gestures.OnScaleListener
import com.mapbox.maps.plugin.gestures.OnShoveListener
import com.mapbox.maps.plugin.gestures.gestures
import com.mapbox.maps.plugin.locationcomponent.location
import com.mapbox.maps.plugin.logo.logo
import com.mapbox.maps.plugin.scalebar.scalebar
import com.robining.games.map.AppMapController
import com.robining.games.map.MapAppearance
import com.robining.games.map.MapAttributionAlignment
import com.robining.games.map.MapAttributionPlacement
import com.robining.games.map.MapCamera
import com.robining.games.map.MapCameraUpdate
import com.robining.games.map.MapCoordinate
import com.robining.games.map.MapCoordinateSystem
import com.robining.games.map.MapEdgeInsets
import com.robining.games.map.MapMarker
import com.robining.games.map.MapMarkerIcon
import com.robining.games.map.MapPolygon
import com.robining.games.map.MapRoute
import com.robining.games.map.MapRouteArrowStyle
import com.robining.games.map.MapStyleSpec
import com.robining.games.map.PreparedMapRoute
import com.robining.games.map.screenRotationForBearing
import com.robining.games.map.unprojectFrom
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

internal class MapboxAppMapController(initialCamera: MapCamera) : AppMapController {
    private var mapView: MapView? = null
    private var requestedCamera: MapCamera = initialCamera
    private var datum: MapCoordinateSystem = MapCoordinateSystem.WGS84
    private var bearingState by mutableDoubleStateOf(normalize(initialCamera.bearing))
    private var userCameraMovedListener: (() -> Unit)? = null
    private val cameraListeners = mutableListOf<() -> Unit>()
    private var moveMarkerHandler: ((String, MapCoordinate, Float?) -> Unit)? = null

    override val camera: MapCamera?
        get() {
            val view = mapView ?: return null
            val state = runCatching { view.mapboxMap.cameraState }.getOrNull() ?: return null
            val wgs = MapCoordinate(state.center.latitude(), state.center.longitude()).unprojectFrom(datum)
            return MapCamera(
                center = wgs,
                zoom = state.zoom,
                pitch = state.pitch,
                bearing = normalize(state.bearing),
            )
        }

    override val bearing: Double get() = bearingState

    override val viewportWidthPx: Int get() = mapView?.width ?: 0

    override val viewportHeightPx: Int get() = mapView?.height ?: 0

    fun attach(view: MapView, activeDatum: MapCoordinateSystem) {
        mapView = view
        datum = activeDatum
        moveTo(requestedCamera, animate = false)
    }

    fun updateDatum(activeDatum: MapCoordinateSystem) {
        if (datum == activeDatum) return
        val currentWgsCamera = if (mapView != null) camera else null
        datum = activeDatum
        if (currentWgsCamera != null) {
            moveTo(currentWgsCamera, animate = false)
        }
    }

    fun setMoveMarkerHandler(handler: ((String, MapCoordinate, Float?) -> Unit)?) {
        moveMarkerHandler = handler
    }

    fun detach() {
        mapView = null
        moveMarkerHandler = null
    }

    internal fun updateBearing(degrees: Double) {
        val normalized = normalize(degrees)
        if (bearingState != normalized) bearingState = normalized
        cameraListeners.toList().forEach { it() }
    }

    internal fun notifyUserCameraMoved() {
        userCameraMovedListener?.invoke()
    }

    override fun moveTo(camera: MapCamera, animate: Boolean) {
        requestedCamera = camera
        bearingState = normalize(camera.bearing)
        val view = mapView ?: return
        val options = CameraOptions.Builder().apply {
            camera.center?.let { center(it.toMapboxPoint(datum)) }
            zoom(camera.zoom)
            pitch(camera.pitch)
            bearing(camera.bearing)
        }.build()
        if (animate) view.mapboxMap.easeTo(options) else view.mapboxMap.setCamera(options)
    }

    override fun updateCamera(update: MapCameraUpdate, animate: Boolean) {
        requestedCamera = requestedCamera.copy(
            center = update.center ?: requestedCamera.center,
            zoom = update.zoom ?: requestedCamera.zoom,
            pitch = update.pitch ?: requestedCamera.pitch,
            bearing = update.bearing ?: requestedCamera.bearing,
        )
        update.bearing?.let { bearingState = normalize(it) }
        val view = mapView ?: return
        val options = CameraOptions.Builder().apply {
            update.center?.let { center(it.toMapboxPoint(datum)) }
            update.zoom?.let { zoom(it) }
            update.pitch?.let { pitch(it) }
            update.bearing?.let { bearing(it) }
        }.build()
        if (animate) view.mapboxMap.easeTo(options) else view.mapboxMap.setCamera(options)
    }

    @OptIn(MapboxDelicateApi::class)
    override fun fitBounds(points: List<MapCoordinate>, insets: MapEdgeInsets, animate: Boolean): Boolean {
        val view = mapView ?: return false
        val valid = points.filter { it.isValid() }
        if (valid.isEmpty()) return false
        val first = valid.first()
        if (valid.all { it.latitude == first.latitude && it.longitude == first.longitude }) {
            moveTo(MapCamera(first, zoom = 16.0), animate = animate)
            return true
        }
        val options = runCatching {
            view.mapboxMap.cameraForCoordinates(
                coordinates = valid.map { it.toMapboxPoint(datum) },
                camera = CameraOptions.Builder().bearing(0.0).pitch(0.0).build(),
                coordinatesPadding = EdgeInsets(insets.top, insets.start, insets.bottom, insets.end),
                maxZoom = null,
                offset = null,
            )
        }.getOrNull() ?: return false
        val zoom = options.zoom ?: return false
        if (!zoom.isFinite()) return false
        if (animate) view.mapboxMap.easeTo(options) else view.mapboxMap.setCamera(options)
        return true
    }

    override fun project(coordinate: MapCoordinate): Offset? {
        val view = mapView ?: return null
        val pixel = runCatching { view.mapboxMap.pixelForCoordinate(coordinate.toMapboxPoint(datum)) }.getOrNull()
            ?: return null
        return Offset(pixel.x.toFloat(), pixel.y.toFloat())
    }

    override fun unproject(offset: Offset): MapCoordinate? {
        val view = mapView ?: return null
        val pt = runCatching {
            view.mapboxMap.coordinateForPixel(ScreenCoordinate(offset.x.toDouble(), offset.y.toDouble()))
        }.getOrNull() ?: return null
        return MapCoordinate(pt.latitude(), pt.longitude()).unprojectFrom(datum)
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
        val view = mapView
        if (view == null) {
            onResult(null)
            return
        }
        view.snapshot { bitmap -> onResult(bitmap) }
    }

    private fun normalize(degrees: Double): Double = (degrees % 360.0 + 360.0) % 360.0
}

private data class ResolvedMapboxStyle(
    val styleUri: String,
    val datum: MapCoordinateSystem,
    val darkScrimAlpha: Float,
    val importProperties: Map<String, Map<String, String>>,
)

private fun resolveMapboxStyle(style: MapStyleSpec): ResolvedMapboxStyle = when (style) {
    is MapStyleSpec.Standard -> when (style.appearance) {
        MapAppearance.SATELLITE -> ResolvedMapboxStyle(
            styleUri = Style.SATELLITE,
            datum = MapCoordinateSystem.WGS84,
            darkScrimAlpha = 0f,
            importProperties = emptyMap(),
        )
        MapAppearance.HYBRID -> ResolvedMapboxStyle(
            styleUri = Style.STANDARD_SATELLITE,
            datum = MapCoordinateSystem.WGS84,
            darkScrimAlpha = 0f,
            importProperties = emptyMap(),
        )
        MapAppearance.TERRAIN -> ResolvedMapboxStyle(
            styleUri = Style.OUTDOORS,
            datum = MapCoordinateSystem.WGS84,
            darkScrimAlpha = 0f,
            importProperties = emptyMap(),
        )
        MapAppearance.LIGHT, MapAppearance.DARK -> ResolvedMapboxStyle(
            styleUri = Style.STANDARD,
            datum = MapCoordinateSystem.WGS84,
            darkScrimAlpha = 0f,
            importProperties = mapOf(
                "basemap" to mapOf("lightPreset" to if (style.darkTheme) "night" else "day"),
            ),
        )
    }
    is MapStyleSpec.CustomUri -> ResolvedMapboxStyle(
        styleUri = style.styleUri,
        datum = style.coordinateSystem,
        darkScrimAlpha = style.darkScrimAlpha.coerceIn(0f, 0.85f),
        importProperties = style.importProperties,
    )
}

@Composable
internal fun MapboxMapCanvas(
    modifier: Modifier,
    mapName: String,
    controller: MapboxAppMapController,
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
    val density = LocalDensity.current
    val resolvedStyle = remember(style) { resolveMapboxStyle(style) }
    val latestClick by rememberUpdatedState(onMapClick)
    val latestLongClick by rememberUpdatedState(onMapLongClick)
    val latestMarkerClick by rememberUpdatedState(onMarkerClick)
    val latestMarkerDragEnd by rememberUpdatedState(onMarkerDragEnd)
    val latestInteractive by rememberUpdatedState(interactive)
    val latestResolvedStyle by rememberUpdatedState(resolvedStyle)
    val latestDatum by rememberUpdatedState(resolvedStyle.datum)

    var mapView by remember(controller) { mutableStateOf<MapView?>(null) }
    var loadedStyleUri by remember(controller) { mutableStateOf<String?>(null) }
    var pendingStyleUri by remember(controller) { mutableStateOf<String?>(null) }
    var activeStyle by remember(controller) { mutableStateOf<Style?>(null) }
    var styleVersion by remember(controller) { mutableIntStateOf(0) }
    var lastInteractive by remember(controller) { mutableStateOf<Boolean?>(null) }
    var zoomBucket by remember(controller) { mutableIntStateOf(33) }
    var cameraPoseTick by remember(controller) { mutableIntStateOf(0) }
    var pointManager by remember(controller) { mutableStateOf<PointAnnotationManager?>(null) }
    val overlayPainter = remember(controller) { MapboxStyleOverlayPainter() }

    val annotationsById = remember(controller) { mutableMapOf<String, PointAnnotation>() }
    val appliedMarkers = remember(controller) { mutableMapOf<String, MapMarker>() }
    val appliedMarkerDatums = remember(controller) { mutableMapOf<String, MapCoordinateSystem>() }
    val iconKeyById = remember(controller) { mutableMapOf<String, Any>() }
    val decodedResCache = remember(controller) { mutableMapOf<Int, Bitmap>() }

    LaunchedEffect(controller, resolvedStyle.datum) {
        controller.updateDatum(resolvedStyle.datum)
    }

    Box(modifier = modifier) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                val initOptions = MapInitOptions(
                    context = ctx,
                    textureView = true,
                    styleUri = resolvedStyle.styleUri,
                    mapName = mapName,
                )
                MapView(ctx, initOptions).also { view ->
                    view.compass.enabled = false
                    view.scalebar.enabled = false
                    view.location.updateSettings { enabled = false }
                    view.gestures.addOnMapClickListener(
                        OnMapClickListener { point ->
                            if (!latestInteractive) return@OnMapClickListener false
                            val wgs = MapCoordinate(point.latitude(), point.longitude()).unprojectFrom(latestDatum)
                            latestClick?.invoke(wgs) ?: false
                        },
                    )
                    view.gestures.addOnMapLongClickListener(
                        OnMapLongClickListener { point ->
                            if (!latestInteractive) return@OnMapLongClickListener false
                            val wgs = MapCoordinate(point.latitude(), point.longitude()).unprojectFrom(latestDatum)
                            latestLongClick?.invoke(wgs)
                            true
                        },
                    )
                    view.gestures.addOnMoveListener(
                        object : OnMoveListener {
                            override fun onMoveBegin(detector: MoveGestureDetector) = controller.notifyUserCameraMoved()
                            override fun onMove(detector: MoveGestureDetector): Boolean = false
                            override fun onMoveEnd(detector: MoveGestureDetector) = Unit
                        },
                    )
                    view.gestures.addOnScaleListener(
                        object : OnScaleListener {
                            override fun onScaleBegin(detector: StandardScaleGestureDetector) = controller.notifyUserCameraMoved()
                            override fun onScale(detector: StandardScaleGestureDetector) = Unit
                            override fun onScaleEnd(detector: StandardScaleGestureDetector) = Unit
                        },
                    )
                    view.gestures.addOnRotateListener(
                        object : OnRotateListener {
                            override fun onRotateBegin(detector: RotateGestureDetector) = controller.notifyUserCameraMoved()
                            override fun onRotate(detector: RotateGestureDetector) = Unit
                            override fun onRotateEnd(detector: RotateGestureDetector) = Unit
                        },
                    )
                    view.gestures.addOnShoveListener(
                        object : OnShoveListener {
                            override fun onShoveBegin(detector: ShoveGestureDetector) = controller.notifyUserCameraMoved()
                            override fun onShove(detector: ShoveGestureDetector) = Unit
                            override fun onShoveEnd(detector: ShoveGestureDetector) = Unit
                        },
                    )

                    loadedStyleUri = resolvedStyle.styleUri
                    controller.attach(view, resolvedStyle.datum)
                    controller.setMoveMarkerHandler { id, coord, rot ->
                        val annotation = annotationsById[id] ?: return@setMoveMarkerHandler
                        annotation.point = coord.toMapboxPoint(latestDatum)
                        if (rot != null) annotation.iconRotate = rot.toDouble()
                        runCatching { pointManager?.update(annotation) }
                    }
                    mapView = view
                    view.mapboxMap.getStyle { styleObj ->
                        val currentStyle = latestResolvedStyle
                        if (mapView !== view || loadedStyleUri != currentStyle.styleUri) return@getStyle
                        applyMapboxTheme(styleObj, currentStyle)
                        activeStyle = styleObj
                        styleVersion += 1
                    }
                }
            },
            update = { view ->
                if (lastInteractive != interactive) {
                    lastInteractive = interactive
                    view.gestures.updateSettings {
                        scrollEnabled = interactive
                        pinchToZoomEnabled = interactive
                        rotateEnabled = interactive
                        pitchEnabled = interactive
                        doubleTapToZoomInEnabled = interactive
                        quickZoomEnabled = interactive
                    }
                }
            },
            onRelease = { view ->
                pointManager?.let { mgr -> runCatching { view.annotations.removeAnnotationManager(mgr) } }
                controller.detach()
                overlayPainter.clearTrackedState()
                annotationsById.clear()
                appliedMarkers.clear()
                appliedMarkerDatums.clear()
                iconKeyById.clear()
                decodedResCache.clear()
                pointManager = null
                activeStyle = null
                loadedStyleUri = null
                lastInteractive = null
                mapView = null
            },
        )
    }

    // Track camera bearing, zoom bucket & tilt changes
    DisposableEffect(mapView) {
        val view = mapView ?: return@DisposableEffect onDispose { }
        val cancelable = view.mapboxMap.subscribeCameraChanged {
            runCatching { view.mapboxMap.cameraState }.getOrNull()?.let { state ->
                val bucket = (state.zoom * 2.0).roundToInt()
                if (zoomBucket != bucket) zoomBucket = bucket
                if (state.pitch >= 1.0) cameraPoseTick += 1
                controller.updateBearing(state.bearing)
            }
        }
        onDispose { cancelable.cancel() }
    }

    // Handle style URI changes, import properties & dark scrim
    LaunchedEffect(mapView, resolvedStyle.styleUri, resolvedStyle.importProperties, resolvedStyle.darkScrimAlpha) {
        val view = mapView ?: return@LaunchedEffect
        if (loadedStyleUri == resolvedStyle.styleUri && pendingStyleUri == null) {
            view.mapboxMap.getStyle { styleObj ->
                if (mapView !== view || loadedStyleUri != resolvedStyle.styleUri) return@getStyle
                applyMapboxTheme(styleObj, latestResolvedStyle)
                activeStyle = styleObj
                if (pointManager == null) styleVersion += 1
            }
        } else if (pendingStyleUri != resolvedStyle.styleUri) {
            val targetUri = resolvedStyle.styleUri
            pendingStyleUri = targetUri
            overlayPainter.clearTrackedState()
            pointManager?.let { mgr -> runCatching { view.annotations.removeAnnotationManager(mgr) } }
            annotationsById.clear()
            appliedMarkers.clear()
            appliedMarkerDatums.clear()
            iconKeyById.clear()
            pointManager = null
            view.mapboxMap.loadStyle(targetUri) { styleObj ->
                if (pendingStyleUri != targetUri || mapView !== view) return@loadStyle
                loadedStyleUri = targetUri
                pendingStyleUri = null
                applyMapboxTheme(styleObj, latestResolvedStyle)
                activeStyle = styleObj
                styleVersion += 1
            }
        }
    }

    // Create PointAnnotationManager once per loaded style (not on lightPreset / scrim tweaks)
    LaunchedEffect(mapView, styleVersion, activeStyle) {
        val view = mapView ?: return@LaunchedEffect
        if (activeStyle == null || pendingStyleUri != null) return@LaunchedEffect
        pointManager?.let { mgr -> runCatching { view.annotations.removeAnnotationManager(mgr) } }
        annotationsById.clear()
        appliedMarkers.clear()
        appliedMarkerDatums.clear()
        iconKeyById.clear()
        val manager = runCatching {
            view.annotations.createPointAnnotationManager()
        }.getOrNull() ?: return@LaunchedEffect
        runCatching { manager.iconRotationAlignment = IconRotationAlignment.VIEWPORT }
        runCatching { manager.iconAllowOverlap = true }
        runCatching { manager.iconIgnorePlacement = true }
        manager.preserveAppColors()
        manager.addClickListener { annotation ->
            val id = annotationsById.entries.firstOrNull { it.value === annotation }?.key
            if (id != null) latestMarkerClick?.invoke(id)
            true
        }
        manager.addDragListener(
            object : OnPointAnnotationDragListener {
                override fun onAnnotationDragStarted(annotation: Annotation<*>) = Unit
                override fun onAnnotationDrag(annotation: Annotation<*>) = Unit
                override fun onAnnotationDragFinished(annotation: Annotation<*>) {
                    val dragged = annotation as? PointAnnotation ?: return
                    val id = annotationsById.entries.firstOrNull { it.value === dragged }?.key ?: return
                    appliedMarkers.remove(id)
                    val pt = dragged.point
                    latestMarkerDragEnd?.invoke(
                        id,
                        MapCoordinate(pt.latitude(), pt.longitude()).unprojectFrom(latestDatum),
                    )
                }
            },
        )
        pointManager = manager
    }

    // Prepare routes with synchronous LRU cache lookup first to avoid 1-frame empty flash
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

    LaunchedEffect(activeStyle, styleVersion, preparedRoutes, resolvedStyle.datum) {
        val styleObj = activeStyle ?: return@LaunchedEffect
        overlayPainter.syncRoutes(styleObj, preparedRoutes, progressByRouteId, resolvedStyle.datum)
        val cam = controller.camera
        overlayPainter.syncDirectionArrows(
            style = styleObj,
            preparedRoutes = preparedRoutes,
            zoom = cam?.zoom,
            centerLatitude = cam?.center?.latitude,
            datum = resolvedStyle.datum,
        )
    }

    LaunchedEffect(mapView, attributionPlacement) {
        val view = mapView ?: return@LaunchedEffect
        val placement = attributionPlacement ?: return@LaunchedEffect
        val defaultInfoOffsetPx = with(density) { 96.dp.roundToPx() }
        val infoOffsetPx = (placement.infoOffsetPx ?: defaultInfoOffsetPx).coerceAtLeast(0)
        val bottomPx = placement.marginBottomPx.coerceAtLeast(0).toFloat()
        val horizontalPx = placement.marginHorizontalPx.coerceAtLeast(0).toFloat()
        when (placement.alignment) {
            MapAttributionAlignment.BOTTOM_END -> {
                view.logo.updateSettings {
                    enabled = true
                    position = Gravity.BOTTOM or Gravity.END
                    marginLeft = 0f
                    marginRight = horizontalPx
                    marginBottom = bottomPx
                }
                view.attribution.updateSettings {
                    enabled = true
                    position = Gravity.BOTTOM or Gravity.END
                    marginLeft = 0f
                    marginRight = horizontalPx + infoOffsetPx
                    marginBottom = bottomPx
                }
            }
            MapAttributionAlignment.BOTTOM_CENTER -> {
                // Mapbox 词标约 88dp、信息图标约 24dp、间距 6dp（组合宽 118dp），
                // 用 CENTER_HORIZONTAL 配合左右对称偏移让「mapbox (i)」整体严格水平居中且不重叠。
                val logoShiftLeftPx = with(density) { 15.dp.toPx() }
                val infoShiftRightPx = with(density) { 47.dp.toPx() }
                view.logo.updateSettings {
                    enabled = true
                    position = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                    marginLeft = 0f
                    marginRight = logoShiftLeftPx
                    marginBottom = bottomPx
                }
                view.attribution.updateSettings {
                    enabled = true
                    position = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                    marginLeft = infoShiftRightPx
                    marginRight = 0f
                    marginBottom = bottomPx
                }
            }
            MapAttributionAlignment.BOTTOM_START -> {
                view.logo.updateSettings {
                    enabled = true
                    position = Gravity.BOTTOM or Gravity.START
                    marginLeft = horizontalPx
                    marginRight = 0f
                    marginBottom = bottomPx
                }
                view.attribution.updateSettings {
                    enabled = true
                    position = Gravity.BOTTOM or Gravity.START
                    marginLeft = horizontalPx + infoOffsetPx
                    marginRight = 0f
                    marginBottom = bottomPx
                }
            }
        }
    }

    LaunchedEffect(activeStyle, styleVersion, zoomBucket, preparedRoutes, resolvedStyle.datum) {
        val styleObj = activeStyle ?: return@LaunchedEffect
        if (preparedRoutes.none { it.route.effectiveArrowStyle == MapRouteArrowStyle.SAMPLED }) return@LaunchedEffect
        val cam = controller.camera
        overlayPainter.syncDirectionArrows(
            style = styleObj,
            preparedRoutes = preparedRoutes,
            zoom = cam?.zoom,
            centerLatitude = cam?.center?.latitude,
            datum = resolvedStyle.datum,
        )
    }

    LaunchedEffect(activeStyle, styleVersion, progressByRouteId) {
        val styleObj = activeStyle ?: return@LaunchedEffect
        overlayPainter.updatePlaybackProgress(styleObj, progressByRouteId)
    }

    LaunchedEffect(activeStyle, styleVersion, trafficEnabled) {
        val styleObj = activeStyle ?: return@LaunchedEffect
        applyMapboxTrafficLayer(styleObj, trafficEnabled)
    }

    LaunchedEffect(activeStyle, styleVersion, polygons, resolvedStyle.datum, resolvedStyle.importProperties, resolvedStyle.styleUri) {
        val styleObj = activeStyle ?: return@LaunchedEffect
        val useStandardSlot = resolvedStyle.importProperties.isNotEmpty() ||
            resolvedStyle.styleUri.contains("standard", ignoreCase = true)
        overlayPainter.syncPolygons(styleObj, polygons, resolvedStyle.datum, useStandardSlot = useStandardSlot)
    }

    // Sync markers incrementally by id (with 3D-tilt-aware bearing compensation)
    val effectiveMarkers = remember(controller, markers, controller.bearing, cameraPoseTick) {
        markers.map { m ->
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

    LaunchedEffect(pointManager, effectiveMarkers, resolvedStyle.datum) {
        val manager = pointManager ?: return@LaunchedEffect
        val context = mapView?.context ?: return@LaunchedEffect
        val valid = effectiveMarkers.filter { it.coordinate.isValid() }
        val wanted = valid.map { it.id }.toSet()
        annotationsById.keys.filterNot { it in wanted }.forEach { stale ->
            annotationsById.remove(stale)?.let { runCatching { manager.delete(it) } }
            appliedMarkers.remove(stale)
            appliedMarkerDatums.remove(stale)
            iconKeyById.remove(stale)
        }
        valid.forEach { marker ->
            if (appliedMarkers[marker.id] == marker &&
                appliedMarkerDatums[marker.id] == resolvedStyle.datum &&
                annotationsById.containsKey(marker.id)
            ) {
                return@forEach
            }
            val point = marker.coordinate.toMapboxPoint(resolvedStyle.datum)
            val iconBitmap = resolveMarkerBitmap(context, marker.icon, decodedResCache) ?: return@forEach
            val iconKey: Any = when (val ic = marker.icon) {
                is MapMarkerIcon.Resource -> ic.resId
                is MapMarkerIcon.BitmapImage -> ic.bitmap
            }
            val existing = annotationsById[marker.id]
            if (existing != null && iconKeyById[marker.id] == iconKey) {
                runCatching {
                    existing.point = point
                    existing.iconAnchor = iconAnchorFor(marker.anchorX, marker.anchorY)
                    existing.iconRotate = marker.rotationDegrees
                    existing.iconSize = marker.size
                    existing.symbolSortKey = marker.zIndex.toDouble()
                    existing.isDraggable = marker.draggable
                    manager.update(existing)
                }
                appliedMarkers[marker.id] = marker
                appliedMarkerDatums[marker.id] = resolvedStyle.datum
                return@forEach
            }
            existing?.let {
                runCatching { manager.delete(it) }
                annotationsById.remove(marker.id)
            }
            val options = PointAnnotationOptions()
                .withPoint(point)
                .withIconImage(iconBitmap)
                .withIconAnchor(iconAnchorFor(marker.anchorX, marker.anchorY))
                .withIconRotate(marker.rotationDegrees)
                .withIconSize(marker.size)
                .withSymbolSortKey(marker.zIndex.toDouble())
                .withDraggable(marker.draggable)
                .preserveAppColors()
            runCatching { manager.create(options) }.getOrNull()?.let { created ->
                annotationsById[marker.id] = created
                iconKeyById[marker.id] = iconKey
                appliedMarkers[marker.id] = marker
                appliedMarkerDatums[marker.id] = resolvedStyle.datum
            }
        }
        activeStyle?.sendRouteLayersBehindAnnotations()
    }
}

@OptIn(MapboxExperimental::class)
private fun PointAnnotationManager.preserveAppColors(): PointAnnotationManager = apply {
    runCatching { iconColorUseTheme = "none" }
    runCatching { iconHaloColorUseTheme = "none" }
    runCatching { textColorUseTheme = "none" }
    runCatching { textHaloColorUseTheme = "none" }
    runCatching { iconEmissiveStrength = 1.0 }
    runCatching { textEmissiveStrength = 1.0 }
}

private fun PointAnnotationOptions.preserveAppColors(): PointAnnotationOptions = apply {
    iconColorUseTheme = "none"
    iconHaloColorUseTheme = "none"
    textColorUseTheme = "none"
    textHaloColorUseTheme = "none"
    iconEmissiveStrength = 1.0
    textEmissiveStrength = 1.0
}

private const val AGAME_DARK_SCRIM_LAYER = "agame-dark-scrim-layer"
private const val AGAME_TRAFFIC_SOURCE = "agame-mapbox-traffic"
private val TRAFFIC_LEVEL_COLORS = listOf(
    "low" to 0xFF38B567.toInt(),
    "moderate" to 0xFFF6BD32.toInt(),
    "heavy" to 0xFFF17728.toInt(),
    "severe" to 0xFFE73939.toInt(),
)

private fun applyMapboxTrafficLayer(style: Style, enabled: Boolean) {
    TRAFFIC_LEVEL_COLORS.forEach { (level, _) ->
        val layerId = "$AGAME_TRAFFIC_SOURCE-$level"
        if (style.styleLayerExists(layerId)) runCatching { style.removeStyleLayer(layerId) }
    }
    if (style.styleSourceExists(AGAME_TRAFFIC_SOURCE)) {
        runCatching { style.removeStyleSource(AGAME_TRAFFIC_SOURCE) }
    }
    if (!enabled) return
    runCatching {
        style.addSource(vectorSource(AGAME_TRAFFIC_SOURCE) { url("mapbox://mapbox.mapbox-traffic-v1") })
        val hasMiddleSlot = runCatching { style.styleSlots.contains("middle") }.getOrDefault(false)
        val labelLayer = if (hasMiddleSlot) null else listOf("road-label", "road-label-simple", "settlement-label")
            .firstOrNull(style::styleLayerExists)
        TRAFFIC_LEVEL_COLORS.forEach { (level, colorArgb) ->
            val layer = lineLayer("$AGAME_TRAFFIC_SOURCE-$level", AGAME_TRAFFIC_SOURCE) {
                sourceLayer("traffic")
                if (hasMiddleSlot) slot("middle")
                minZoom(7.0)
                lineColor(colorArgb)
                lineWidth(3.5)
                lineOffset(1.5)
                lineOpacity(0.92)
                filter(eq { get { literal("congestion") }; literal(level) })
            }.preserveAppColors()
            if (labelLayer != null) style.addLayerBelow(layer, labelLayer) else style.addLayer(layer)
        }
        style.sendRouteLayersBehindAnnotations()
    }
}

private fun applyMapboxTheme(style: Style, resolved: ResolvedMapboxStyle) {
    runCatching { style.setProjection(projection(ProjectionName.MERCATOR)) }
    resolved.importProperties.forEach { (importId, props) ->
        props.forEach { (key, value) ->
            runCatching { style.setStyleImportConfigProperty(importId, key, Value.valueOf(value)) }
        }
    }
    if (style.styleLayerExists(AGAME_DARK_SCRIM_LAYER)) {
        runCatching { style.removeStyleLayer(AGAME_DARK_SCRIM_LAYER) }
    }
    if (resolved.darkScrimAlpha > 0f) {
        runCatching {
            style.addLayer(
                backgroundLayer(AGAME_DARK_SCRIM_LAYER) {
                    backgroundColor("#000000")
                    backgroundOpacity(resolved.darkScrimAlpha.toDouble())
                },
            )
            style.sendScrimBelowOverlays()
        }
    }
}

private fun resolveMarkerBitmap(
    context: Context,
    icon: MapMarkerIcon,
    cache: MutableMap<Int, Bitmap>,
): Bitmap? = when (icon) {
    is MapMarkerIcon.BitmapImage -> icon.bitmap.takeUnless { it.isRecycled }
    is MapMarkerIcon.Resource -> {
        if (icon.resId == 0) null
        else cache.getOrPut(icon.resId) {
            decodeDrawableToBitmap(context, icon.resId) ?: return null
        }
    }
}

private fun decodeDrawableToBitmap(context: Context, resId: Int): Bitmap? {
    BitmapFactory.decodeResource(context.resources, resId)?.let { return it }
    val drawable = context.getDrawable(resId) ?: return null
    if (drawable is BitmapDrawable && drawable.bitmap != null) {
        return drawable.bitmap
    }
    val width = drawable.intrinsicWidth.takeIf { it > 0 }
        ?: (48 * context.resources.displayMetrics.density).toInt().coerceAtLeast(1)
    val height = drawable.intrinsicHeight.takeIf { it > 0 }
        ?: (48 * context.resources.displayMetrics.density).toInt().coerceAtLeast(1)
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    drawable.setBounds(0, 0, canvas.width, canvas.height)
    drawable.draw(canvas)
    return bitmap
}

private fun iconAnchorFor(x: Float, y: Float): IconAnchor = when {
    x <= 0.25f && y <= 0.25f -> IconAnchor.TOP_LEFT
    x >= 0.75f && y <= 0.25f -> IconAnchor.TOP_RIGHT
    x <= 0.25f && y >= 0.75f -> IconAnchor.BOTTOM_LEFT
    x >= 0.75f && y >= 0.75f -> IconAnchor.BOTTOM_RIGHT
    x <= 0.25f -> IconAnchor.LEFT
    x >= 0.75f -> IconAnchor.RIGHT
    y <= 0.25f -> IconAnchor.TOP
    y >= 0.75f -> IconAnchor.BOTTOM
    else -> IconAnchor.CENTER
}
