package com.robining.games.googlemap

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Point
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import com.google.android.gms.maps.CameraUpdateFactory
import com.google.android.gms.maps.GoogleMap
import com.google.android.gms.maps.MapView
import com.google.android.gms.maps.model.BitmapDescriptor
import com.google.android.gms.maps.model.BitmapDescriptorFactory
import com.google.android.gms.maps.model.CameraPosition
import com.google.android.gms.maps.model.Dash
import com.google.android.gms.maps.model.Gap
import com.google.android.gms.maps.model.JointType
import com.google.android.gms.maps.model.LatLng
import com.google.android.gms.maps.model.LatLngBounds
import com.google.android.gms.maps.model.MapStyleOptions
import com.google.android.gms.maps.model.Marker
import com.google.android.gms.maps.model.MarkerOptions
import com.google.android.gms.maps.model.Polygon
import com.google.android.gms.maps.model.PolygonOptions
import com.google.android.gms.maps.model.Polyline
import com.google.android.gms.maps.model.PolylineOptions
import com.google.android.gms.maps.model.RoundCap
import com.google.android.gms.maps.model.StyleSpan
import com.robining.games.map.AppMapController
import com.robining.games.map.MapCamera
import com.robining.games.map.MapCameraUpdate
import com.robining.games.map.MapCoordinate
import com.robining.games.map.MapCoordinateSystem
import com.robining.games.map.MapEdgeInsets
import com.robining.games.map.MapMarkerIcon
import com.robining.games.map.projectTo
import com.robining.games.map.unprojectFrom
import kotlin.math.roundToInt

/**
 * [AppMapController] backed by Google Maps SDK.
 *
 * All public methods accept and return WGS-84; projection to/from [MapCoordinateSystem.GCJ02]
 * happens strictly at this boundary (outside mainland China, GCJ-02 projection is an identity no-op).
 */
internal class GoogleAppMapController(initialCamera: MapCamera) : AppMapController {
    private var map: GoogleMap? = null
    private var view: MapView? = null
    private var appContext: Context? = null
    private var density: Float = 1f

    private var requestedCamera: MapCamera = initialCamera
    private var bearingState by mutableDoubleStateOf(normalize(initialCamera.bearing))
    private var userCameraMovedListener: (() -> Unit)? = null
    private val cameraListeners = mutableListOf<() -> Unit>()

    private var tapCallback: ((MapCoordinate) -> Boolean)? = null
    private var longPressCallback: ((MapCoordinate) -> Unit)? = null
    private var markerClickCallback: ((String) -> Unit)? = null
    private var markerDragEndCallback: ((String, MapCoordinate) -> Unit)? = null

    private val markers = mutableMapOf<String, Marker>()
    private val markerBitmapCache = mutableMapOf<String, Pair<Bitmap, BitmapDescriptor>>()
    private val markerResCache = mutableMapOf<Pair<Int, Int>, BitmapDescriptor>()
    private val polylines = mutableMapOf<String, Pair<Boolean, Polyline>>()
    private val polygons = mutableMapOf<String, Polygon>()

    private var gesturesEnabled: Boolean? = null
    private var appliedMapType: Int? = null
    private var appliedNight: Boolean? = null
    private var trafficEnabled: Boolean? = null

    override val camera: MapCamera?
        get() {
            val googleMap = map ?: return null
            val pos = runCatching { googleMap.cameraPosition }.getOrNull() ?: return null
            val device = MapCoordinate(pos.target.latitude, pos.target.longitude)
                .unprojectFrom(MapCoordinateSystem.GCJ02)
            return MapCamera(
                center = device,
                zoom = pos.zoom.toDouble(),
                pitch = pos.tilt.toDouble(),
                bearing = normalize(pos.bearing.toDouble()),
            )
        }

    override val bearing: Double get() = bearingState

    override val viewportWidthPx: Int get() = view?.width ?: 0

    override val viewportHeightPx: Int get() = view?.height ?: 0

    fun attach(googleMap: GoogleMap, mapView: MapView) {
        map = googleMap
        view = mapView
        appContext = mapView.context.applicationContext
        density = mapView.resources.displayMetrics.density

        googleMap.uiSettings.apply {
            isCompassEnabled = false
            isZoomControlsEnabled = false
            isMapToolbarEnabled = false
            isMyLocationButtonEnabled = false
            isIndoorLevelPickerEnabled = false
            // Rotate/tilt gestures compete with pinch-to-zoom on Google Maps SDK.
            isRotateGesturesEnabled = false
            isTiltGesturesEnabled = false
        }
        googleMap.setOnCameraMoveListener {
            runCatching { googleMap.cameraPosition }.getOrNull()?.let { pos ->
                val normalized = normalize(pos.bearing.toDouble())
                if (bearingState != normalized) bearingState = normalized
            }
            cameraListeners.toList().forEach { it() }
        }
        googleMap.setOnCameraMoveStartedListener { reason ->
            if (reason == GoogleMap.OnCameraMoveStartedListener.REASON_GESTURE) {
                userCameraMovedListener?.invoke()
            }
        }
        googleMap.setOnMapClickListener { latLng ->
            val wgs = MapCoordinate(latLng.latitude, latLng.longitude).unprojectFrom(MapCoordinateSystem.GCJ02)
            tapCallback?.invoke(wgs)
        }
        googleMap.setOnMapLongClickListener { latLng ->
            val wgs = MapCoordinate(latLng.latitude, latLng.longitude).unprojectFrom(MapCoordinateSystem.GCJ02)
            longPressCallback?.invoke(wgs)
        }
        googleMap.setOnMarkerClickListener { marker ->
            val id = marker.tag as? String
            if (id == null || id.startsWith(INTERNAL_ARROW_PREFIX)) return@setOnMarkerClickListener false
            markerClickCallback?.invoke(id)
            // Do not consume clicks on draggable markers so drag gestures can upgrade.
            !marker.isDraggable
        }
        googleMap.setOnMarkerDragListener(object : GoogleMap.OnMarkerDragListener {
            override fun onMarkerDragStart(marker: Marker) = Unit
            override fun onMarkerDrag(marker: Marker) = Unit
            override fun onMarkerDragEnd(marker: Marker) {
                val id = marker.tag as? String ?: return
                val wgs = MapCoordinate(marker.position.latitude, marker.position.longitude)
                    .unprojectFrom(MapCoordinateSystem.GCJ02)
                markerDragEndCallback?.invoke(id, wgs)
            }
        })

        moveTo(requestedCamera, animate = false)
    }

    fun detach() {
        clearAll()
        map = null
        view = null
        appContext = null
        tapCallback = null
        longPressCallback = null
        markerClickCallback = null
        markerDragEndCallback = null
        gesturesEnabled = null
        appliedMapType = null
        appliedNight = null
        trafficEnabled = null
        markerResCache.clear()
        markerBitmapCache.clear()
    }

    fun updateCallbacks(
        onMapClick: ((MapCoordinate) -> Boolean)?,
        onMapLongClick: ((MapCoordinate) -> Unit)?,
        onMarkerClick: ((String) -> Unit)?,
        onMarkerDragEnd: ((String, MapCoordinate) -> Unit)?,
    ) {
        tapCallback = onMapClick
        longPressCallback = onMapLongClick
        markerClickCallback = onMarkerClick
        markerDragEndCallback = onMarkerDragEnd
    }

    fun applyBaseMap(mapType: Int, nightMode: Boolean) {
        val googleMap = map ?: return
        val typeChanged = appliedMapType != mapType
        if (typeChanged) {
            googleMap.mapType = mapType
            appliedMapType = mapType
        }
        if (typeChanged || appliedNight != nightMode) {
            appliedNight = nightMode
            val styleable = mapType == GoogleMap.MAP_TYPE_NORMAL || mapType == GoogleMap.MAP_TYPE_TERRAIN
            val style = if (nightMode && styleable) {
                appContext?.let { ctx ->
                    runCatching { MapStyleOptions.loadRawResourceStyle(ctx, R.raw.agame_google_map_night) }.getOrNull()
                }
            } else {
                null
            }
            googleMap.setMapStyle(style)
        }
    }

    fun setTrafficEnabled(enabled: Boolean) {
        val googleMap = map ?: return
        if (trafficEnabled == enabled) return
        trafficEnabled = enabled
        googleMap.isTrafficEnabled = enabled
    }

    fun setGesturesEnabled(enabled: Boolean) {
        val googleMap = map ?: return
        if (gesturesEnabled == enabled) return
        gesturesEnabled = enabled
        googleMap.uiSettings.isScrollGesturesEnabled = enabled
        googleMap.uiSettings.isZoomGesturesEnabled = enabled
        googleMap.uiSettings.isRotateGesturesEnabled = false
        googleMap.uiSettings.isTiltGesturesEnabled = false
    }

    override fun moveTo(camera: MapCamera, animate: Boolean) {
        requestedCamera = camera
        bearingState = normalize(camera.bearing)
        val googleMap = map ?: return
        val target = camera.center?.let(::toGoogleLatLng)
            ?: runCatching { googleMap.cameraPosition.target }.getOrNull()
            ?: return
        val update = CameraUpdateFactory.newCameraPosition(
            CameraPosition.Builder()
                .target(target)
                .zoom(camera.zoom.coerceIn(2.0, 21.5).toFloat())
                .bearing(normalize(camera.bearing).toFloat())
                .tilt(camera.pitch.coerceIn(0.0, 65.0).toFloat())
                .build(),
        )
        if (animate) googleMap.animateCamera(update) else googleMap.moveCamera(update)
    }

    override fun updateCamera(update: MapCameraUpdate, animate: Boolean) {
        requestedCamera = requestedCamera.copy(
            center = update.center ?: requestedCamera.center,
            zoom = update.zoom ?: requestedCamera.zoom,
            pitch = update.pitch ?: requestedCamera.pitch,
            bearing = update.bearing ?: requestedCamera.bearing,
        )
        update.bearing?.let { bearingState = normalize(it) }
        val googleMap = map ?: return
        val currentPos = runCatching { googleMap.cameraPosition }.getOrNull() ?: return
        val builder = CameraPosition.Builder(currentPos)
        update.center?.let { builder.target(toGoogleLatLng(it)) }
        update.zoom?.let { builder.zoom(it.coerceIn(2.0, 21.5).toFloat()) }
        update.bearing?.let { builder.bearing(normalize(it).toFloat()) }
        update.pitch?.let { builder.tilt(it.coerceIn(0.0, 65.0).toFloat()) }
        val cameraUpdate = CameraUpdateFactory.newCameraPosition(builder.build())
        if (animate) googleMap.animateCamera(cameraUpdate) else googleMap.moveCamera(cameraUpdate)
    }

    override fun fitBounds(points: List<MapCoordinate>, insets: MapEdgeInsets, animate: Boolean): Boolean {
        val googleMap = map ?: return false
        val mapView = view ?: return false
        val valid = points.filter { it.isValid() }
        if (valid.isEmpty() || mapView.width == 0 || mapView.height == 0) return false
        val first = valid.first()
        if (valid.all { it.latitude == first.latitude && it.longitude == first.longitude }) {
            moveTo(MapCamera(first, zoom = 16.0), animate = animate)
            return true
        }
        val bounds = LatLngBounds.Builder().apply {
            valid.forEach { include(toGoogleLatLng(it)) }
        }.build()
        googleMap.setPadding(insets.start.toInt(), insets.top.toInt(), insets.end.toInt(), insets.bottom.toInt())
        return try {
            val update = CameraUpdateFactory.newLatLngBounds(bounds, 0)
            if (animate) googleMap.animateCamera(update) else googleMap.moveCamera(update)
            true
        } catch (_: Exception) {
            false
        } finally {
            googleMap.setPadding(0, 0, 0, 0)
        }
    }

    override fun project(coordinate: MapCoordinate): Offset? {
        val googleMap = map ?: return null
        val pt = runCatching { googleMap.projection.toScreenLocation(toGoogleLatLng(coordinate)) }.getOrNull()
            ?: return null
        return Offset(pt.x.toFloat(), pt.y.toFloat())
    }

    override fun unproject(offset: Offset): MapCoordinate? {
        val googleMap = map ?: return null
        val latLng = runCatching {
            googleMap.projection.fromScreenLocation(Point(offset.x.toInt(), offset.y.toInt()))
        }.getOrNull() ?: return null
        return MapCoordinate(latLng.latitude, latLng.longitude).unprojectFrom(MapCoordinateSystem.GCJ02)
    }

    override fun observeCamera(onChange: () -> Unit): AutoCloseable {
        cameraListeners += onChange
        return AutoCloseable { cameraListeners -= onChange }
    }

    override fun setOnUserCameraMoved(listener: (() -> Unit)?) {
        userCameraMovedListener = listener
    }

    override fun moveMarker(id: String, coordinate: MapCoordinate, rotationDegrees: Float?) {
        val marker = markers[id] ?: return
        marker.position = toGoogleLatLng(coordinate)
        if (rotationDegrees != null) marker.rotation = rotationDegrees
    }

    override fun captureSnapshot(onResult: (Bitmap?) -> Unit) {
        val googleMap = map
        if (googleMap == null) {
            onResult(null)
            return
        }
        googleMap.snapshot { bitmap -> onResult(bitmap) }
    }

    // ── Markers ──────────────────────────────────────────────────────────────

    fun upsertMarker(
        id: String,
        coordinate: MapCoordinate,
        icon: MapMarkerIcon,
        size: Double,
        anchorX: Float,
        anchorY: Float,
        rotationDegrees: Float,
        flat: Boolean,
        zIndex: Float,
        draggable: Boolean,
    ) {
        val googleMap = map ?: return
        val descriptor = resolveDescriptor(id, icon, size)
        val pos = toGoogleLatLng(coordinate)
        val existing = markers[id]
        if (existing != null) {
            existing.position = pos
            if (descriptor != null) existing.setIcon(descriptor)
            existing.setAnchor(anchorX, anchorY)
            existing.rotation = rotationDegrees
            existing.isFlat = flat
            existing.zIndex = zIndex
            existing.isDraggable = draggable
        } else {
            val options = MarkerOptions()
                .position(pos)
                .anchor(anchorX, anchorY)
                .rotation(rotationDegrees)
                .flat(flat)
                .zIndex(zIndex)
                .draggable(draggable)
            if (descriptor != null) options.icon(descriptor)
            val created = googleMap.addMarker(options) ?: return
            created.tag = id
            markers[id] = created
        }
    }

    fun removeMarker(id: String) {
        markerBitmapCache.remove(id)
        markers.remove(id)?.remove()
    }

    fun removeMarkersNotIn(wanted: Set<String>) {
        markers.keys.filterNot { it in wanted }.forEach(::removeMarker)
    }

    // ── Polylines ────────────────────────────────────────────────────────────

    fun upsertPolyline(
        id: String,
        points: List<MapCoordinate>,
        colorArgb: Int,
        widthDp: Float,
        zIndex: Float = 0f,
        round: Boolean = true,
        dashed: Boolean = false,
        spans: List<StyleSpan> = emptyList(),
    ) {
        val googleMap = map ?: return
        if (points.size < 2) {
            removePolyline(id)
            return
        }
        val latLngs = points.map(::toGoogleLatLng)
        val dashPattern = if (dashed) listOf(Dash(7f * density), Gap(5f * density)) else null
        val existing = polylines[id]
        if (existing != null && existing.first == round) {
            existing.second.apply {
                this.points = latLngs
                color = colorArgb
                width = widthDp * density
                this.zIndex = zIndex
                pattern = dashPattern
                this.spans = spans
            }
            return
        }
        if (existing != null) removePolyline(id)
        val options = PolylineOptions()
            .addAll(latLngs)
            .color(colorArgb)
            .width(widthDp * density)
            .zIndex(zIndex)
            .geodesic(true)
            .clickable(false)
            .pattern(dashPattern)
            .addAllSpans(spans)
        if (round) {
            options.jointType(JointType.ROUND)
            options.startCap(RoundCap())
            options.endCap(RoundCap())
        }
        polylines[id] = Pair(round, googleMap.addPolyline(options))
    }

    fun updatePolylineSpans(id: String, spans: List<StyleSpan>) {
        polylines[id]?.second?.spans = spans
    }

    fun removePolyline(id: String) {
        polylines.remove(id)?.second?.remove()
    }

    fun removePolylines(predicate: (String) -> Boolean) {
        polylines.keys.filter(predicate).forEach { polylines.remove(it)?.second?.remove() }
    }

    // ── Polygons ─────────────────────────────────────────────────────────────

    fun upsertPolygon(
        id: String,
        points: List<MapCoordinate>,
        holes: List<List<MapCoordinate>>,
        fillArgb: Int,
        strokeArgb: Int = Color.TRANSPARENT,
        strokeWidthDp: Float = 2f,
        zIndex: Float = 0f,
    ) {
        val googleMap = map ?: return
        val ring = points.filter { it.isValid() }
        if (ring.size < 3) {
            removePolygon(id)
            return
        }
        polygons.remove(id)?.remove()
        val options = PolygonOptions()
            .addAll(ring.map(::toGoogleLatLng))
            .fillColor(fillArgb)
            .strokeColor(strokeArgb)
            .strokeWidth(strokeWidthDp * density)
            .zIndex(zIndex)
        holes.forEach { hole ->
            val validHole = hole.filter { it.isValid() }
            if (validHole.size >= 3) options.addHole(validHole.map(::toGoogleLatLng))
        }
        runCatching { googleMap.addPolygon(options) }.getOrNull()?.let { polygons[id] = it }
    }

    fun removePolygon(id: String) {
        polygons.remove(id)?.remove()
    }

    fun removePolygonsNotIn(wanted: Set<String>) {
        polygons.keys.filterNot { it in wanted }.forEach(::removePolygon)
    }

    fun clearAll() {
        markers.values.forEach(Marker::remove)
        markers.clear()
        polylines.values.forEach { it.second.remove() }
        polylines.clear()
        polygons.values.forEach(Polygon::remove)
        polygons.clear()
    }

    private fun resolveDescriptor(id: String, icon: MapMarkerIcon, size: Double): BitmapDescriptor? = when (icon) {
        is MapMarkerIcon.BitmapImage -> {
            if (icon.bitmap.isRecycled) return null
            val cached = markerBitmapCache[id]
            if (cached != null && cached.first === icon.bitmap) {
                cached.second
            } else {
                BitmapDescriptorFactory.fromBitmap(icon.bitmap).also {
                    markerBitmapCache[id] = icon.bitmap to it
                }
            }
        }
        is MapMarkerIcon.Resource -> {
            if (icon.resId == 0) return null
            val scalePercent = (size * 100.0).roundToInt().coerceIn(10, 400)
            val key = icon.resId to scalePercent
            markerResCache[key]?.let { return it }
            val ctx = appContext
            val descriptor = if (ctx == null) {
                BitmapDescriptorFactory.fromResource(icon.resId)
            } else {
                runCatching {
                    val drawable = ContextCompat.getDrawable(ctx, icon.resId) ?: return@runCatching null
                    val baseW = drawable.intrinsicWidth.takeIf { it > 0 } ?: (48 * density).roundToInt()
                    val baseH = drawable.intrinsicHeight.takeIf { it > 0 } ?: (48 * density).roundToInt()
                    val w = (baseW * scalePercent / 100f).roundToInt().coerceAtLeast(1)
                    val h = (baseH * scalePercent / 100f).roundToInt().coerceAtLeast(1)
                    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    val canvas = Canvas(bmp)
                    drawable.setBounds(0, 0, w, h)
                    drawable.draw(canvas)
                    BitmapDescriptorFactory.fromBitmap(bmp)
                }.getOrNull() ?: BitmapDescriptorFactory.fromResource(icon.resId)
            }
            markerResCache[key] = descriptor
            descriptor
        }
    }

    private fun toGoogleLatLng(coordinate: MapCoordinate): LatLng {
        val projected = coordinate.projectTo(MapCoordinateSystem.GCJ02)
        return LatLng(projected.latitude, projected.longitude)
    }

    private fun normalize(degrees: Double): Double = (degrees % 360.0 + 360.0) % 360.0

    internal companion object {
        const val INTERNAL_ARROW_PREFIX: String = "__arrow_"
    }
}
