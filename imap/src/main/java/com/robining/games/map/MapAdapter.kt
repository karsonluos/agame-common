package com.robining.games.map

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset

/**
 * Engine-agnostic map camera and fast-path imperative control surface.
 * All geographic coordinates are strictly WGS-84; adapters handle datum projection internally.
 */
public interface AppMapController {
    /** Current camera pose in WGS-84, or null before the underlying map view is ready. */
    public val camera: MapCamera?

    /** Current map camera bearing in degrees in the range `[0.0, 360.0)`. */
    public val bearing: Double

    /** Current map viewport width in pixels, or 0 before layout completes. */
    public val viewportWidthPx: Int get() = 0

    /** Current map viewport height in pixels, or 0 before layout completes. */
    public val viewportHeightPx: Int get() = 0

    public fun moveTo(camera: MapCamera, animate: Boolean = false)

    /**
     * Applies a partial camera update; any `null` field in [update] keeps the map's current value.
     */
    public fun updateCamera(update: MapCameraUpdate, animate: Boolean = false) {
        val current = camera ?: MapCamera()
        moveTo(
            MapCamera(
                center = update.center ?: current.center,
                zoom = update.zoom ?: current.zoom,
                pitch = update.pitch ?: current.pitch,
                bearing = update.bearing ?: current.bearing,
            ),
            animate = animate,
        )
    }

    /** Fits [points] into the visible viewport accounting for overlaid UI [insets]. */
    public fun fitBounds(
        points: List<MapCoordinate>,
        insets: MapEdgeInsets = MapEdgeInsets(),
        animate: Boolean = false,
    ): Boolean = false

    /** Projects a WGS-84 [coordinate] to viewport pixels, or null if map is not ready. */
    public fun project(coordinate: MapCoordinate): Offset? = null

    /** Unprojects viewport pixels to a WGS-84 [MapCoordinate], or null if map is not ready. */
    public fun unproject(offset: Offset): MapCoordinate? = null

    /** Subscribes to camera changes; close the returned [AutoCloseable] to unsubscribe. */
    public fun observeCamera(onChange: () -> Unit): AutoCloseable = AutoCloseable {}

    /** Invoked on the main thread when a user gesture begins moving the camera. */
    public fun setOnUserCameraMoved(listener: (() -> Unit)?)

    /**
     * Imperatively repositions an existing marker by [id] without triggering Compose recomposition.
     * Useful for high-frequency dragging or frame-by-frame playback cursors.
     */
    public fun moveMarker(
        id: String,
        coordinate: MapCoordinate,
        rotationDegrees: Float? = null,
    ): Unit = Unit

    /** Captures a live viewport snapshot bitmap when supported by the underlying map view. */
    public fun captureSnapshot(onResult: (Bitmap?) -> Unit): Unit = onResult(null)
}

/** Implemented by a concrete map SDK module and discovered via SPI or registered explicitly. */
public interface MapAdapter {
    public val id: String

    /** Inherent coordinate datum of this map SDK's built-in styles. */
    public val defaultCoordinateSystem: MapCoordinateSystem

    /**
     * Reports host-owned user privacy compliance state to the underlying map SDK.
     * Providers that require explicit privacy consent (such as AMap) must not fabricate
     * consent internally and rely on this call.
     */
    public fun updatePrivacyConsent(
        context: Context,
        privacyShown: Boolean,
        privacyAgreed: Boolean,
    ): Unit = Unit

    public fun initialize(context: Context)

    /** Clears cached map tiles/styles owned by this adapter when supported by the underlying SDK. */
    public fun clearCache(
        context: Context,
        onComplete: (Boolean) -> Unit = {},
    ): Unit = onComplete(true)

    @Composable
    public fun rememberController(initialCamera: MapCamera): AppMapController

    @Composable
    public fun MapCanvas(
        modifier: Modifier,
        mapName: String,
        controller: AppMapController,
        style: MapStyleSpec,
        routes: List<MapRoute>,
        markers: List<MapMarker>,
        polygons: List<MapPolygon>,
        interactive: Boolean,
        trafficEnabled: Boolean,
        attributionPlacement: MapAttributionPlacement? = null,
        onMapClick: ((MapCoordinate) -> Boolean)?,
        onMapLongClick: ((MapCoordinate) -> Unit)?,
        onMarkerClick: ((String) -> Unit)?,
        onMarkerDragEnd: ((String, MapCoordinate) -> Unit)?,
    )

    public fun renderRouteSnapshot(
        context: Context,
        points: List<MapCoordinate>,
        width: Int,
        height: Int,
        onResult: (Bitmap?) -> Unit,
    )
}
