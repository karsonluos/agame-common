package com.robining.games.map

import android.graphics.Bitmap
import androidx.annotation.DrawableRes
import androidx.compose.ui.graphics.Color
import com.robining.games.trajectory.geom.GeoCoordinateSystem
import com.robining.games.trajectory.geom.GeoMath
import com.robining.games.trajectory.geom.RouteGeometry
import com.robining.games.trajectory.model.GeoPoint

/**
 * Geographic coordinate in the WGS-84 datum.
 * All public `:imap` inputs and callbacks speak WGS-84; adapters project internally
 * according to the active map type's [MapCoordinateSystem].
 */
public data class MapCoordinate(
    public val latitude: Double,
    public val longitude: Double,
    public val altitudeMeters: Double? = null,
) {
    public fun isValid(): Boolean =
        latitude.isFinite() && longitude.isFinite() &&
            latitude in -90.0..90.0 && longitude in -180.0..180.0
}

/** Coordinate datum inherent to a map SDK or external tile/style source. */
public enum class MapCoordinateSystem {
    WGS84,
    GCJ02,
}

/** Projects a WGS-84 [MapCoordinate] into the map type's native [target] datum. */
public fun MapCoordinate.projectTo(target: MapCoordinateSystem): MapCoordinate {
    val converted = GeoMath.fromWgs84(
        latitude = latitude,
        longitude = longitude,
        target = when (target) {
            MapCoordinateSystem.WGS84 -> GeoCoordinateSystem.WGS84
            MapCoordinateSystem.GCJ02 -> GeoCoordinateSystem.GCJ02
        },
    )
    return copy(latitude = converted.latitude, longitude = converted.longitude)
}

/** Inverse-projects a coordinate from the map type's [source] datum back to WGS-84. */
public fun MapCoordinate.unprojectFrom(source: MapCoordinateSystem): MapCoordinate {
    val converted = GeoMath.toWgs84(
        latitude = latitude,
        longitude = longitude,
        source = when (source) {
            MapCoordinateSystem.WGS84 -> GeoCoordinateSystem.WGS84
            MapCoordinateSystem.GCJ02 -> GeoCoordinateSystem.GCJ02
        },
    )
    return copy(latitude = converted.latitude, longitude = converted.longitude)
}

public data class MapCamera(
    public val center: MapCoordinate? = null,
    public val zoom: Double = 16.5,
    public val pitch: Double = 0.0,
    public val bearing: Double = 0.0,
)

/**
 * Partial camera update where `null` fields preserve the underlying map's current pose
 * (for example, following location/bearing/pitch without overriding a user's pinch-zoom).
 */
public data class MapCameraUpdate(
    public val center: MapCoordinate? = null,
    public val zoom: Double? = null,
    public val pitch: Double? = null,
    public val bearing: Double? = null,
)

/** Pixel viewport insets reserved for overlaid chrome when fitting bounds. */
public data class MapEdgeInsets(
    public val top: Double = 0.0,
    public val start: Double = 0.0,
    public val bottom: Double = 0.0,
    public val end: Double = 0.0,
)

/** Horizontal alignment of provider attribution ornaments (logo / legal info icon). */
public enum class MapAttributionAlignment {
    BOTTOM_START,
    BOTTOM_CENTER,
    BOTTOM_END,
}

/**
 * Optional placement for native map provider attribution ornaments (e.g., Mapbox logo & info icon,
 * AMap logo) so overlaid bottom panels do not obscure legally required credits.
 *
 * Adapters whose SDKs do not expose independent ornament margins (such as Google Maps, where
 * `setPadding` also shifts the camera center) safely ignore this without moving the camera focus.
 */
public data class MapAttributionPlacement(
    public val alignment: MapAttributionAlignment = MapAttributionAlignment.BOTTOM_END,
    public val marginBottomPx: Int = 0,
    public val marginHorizontalPx: Int = 0,
    /** Horizontal separation between logo and info button in pixels; null uses the adapter default. */
    public val infoOffsetPx: Int? = null,
)

public enum class MapAppearance {
    LIGHT,
    DARK,
    SATELLITE,
    HYBRID,
    TERRAIN,
}

/**
 * Declares the base map style to render.
 * - [Standard]: built-in vector/satellite style supported by all map adapters.
 * - [CustomUri]: external style JSON or local tile-proxy style URI (e.g., OpenFreeMap,
 *   OSM raster proxy), declaring the [coordinateSystem] inherent to that tile source.
 */
public sealed interface MapStyleSpec {
    public data class Standard(
        public val appearance: MapAppearance,
        public val darkTheme: Boolean = appearance == MapAppearance.DARK,
    ) : MapStyleSpec

    public data class CustomUri(
        public val styleUri: String,
        public val coordinateSystem: MapCoordinateSystem = MapCoordinateSystem.WGS84,
        public val darkScrimAlpha: Float = 0f,
        public val importProperties: Map<String, Map<String, String>> = emptyMap(),
    ) : MapStyleSpec
}

/** Icon source for a [MapMarker]: either a drawable resource or an in-memory [Bitmap]. */
public sealed interface MapMarkerIcon {
    public data class Resource(
        @param:DrawableRes public val resId: Int,
    ) : MapMarkerIcon

    public data class BitmapImage(
        public val bitmap: Bitmap,
    ) : MapMarkerIcon
}

public data class MapMarker(
    public val id: String,
    public val coordinate: MapCoordinate,
    public val icon: MapMarkerIcon,
    public val anchorX: Float = 0.5f,
    public val anchorY: Float = 0.5f,
    public val size: Double = 1.0,
    public val rotationDegrees: Double = 0.0,
    /** Optional true-north heading; when set, upright icons rotate automatically with map bearing. */
    public val mapBearingDegrees: Double? = null,
    public val flat: Boolean = false,
    public val zIndex: Float = 0f,
    public val draggable: Boolean = false,
) {
    public companion object {
        public fun fromResource(
            id: String,
            coordinate: MapCoordinate,
            @DrawableRes iconResourceId: Int,
            size: Double = 0.55,
            rotationDegrees: Double = 0.0,
            anchorX: Float = 0.5f,
            anchorY: Float = 0.5f,
            zIndex: Float = 0f,
            draggable: Boolean = false,
        ): MapMarker = MapMarker(
            id = id,
            coordinate = coordinate,
            icon = MapMarkerIcon.Resource(iconResourceId),
            anchorX = anchorX,
            anchorY = anchorY,
            size = size,
            rotationDegrees = rotationDegrees,
            zIndex = zIndex,
            draggable = draggable,
        )
    }
}

public data class MapRoutePoint(
    public val coordinate: MapCoordinate,
    public val recordedAtMillis: Long = 0L,
    public val speedMetersPerSecond: Double? = null,
)

/** Rendering mode for a [MapRoute]. */
public enum class MapRouteStyle {
    /** Draws the route using solid [MapRoute.color]. */
    SOLID,
    /** Colors segments by speed (measured [MapRoutePoint.speedMetersPerSecond] or estimated from timestamps). */
    SPEED_GRADIENT,
    /** Colors segments by [MapCoordinate.altitudeMeters]. */
    ALTITUDE_GRADIENT,
}

/** Display-only dashed bridge connecting two disconnected route segments. */
public data class MapRouteGap(
    public val from: MapCoordinate,
    public val to: MapCoordinate,
)

/** Playback highlight state: segments before [completedSegments] and prefix [fraction] are muted gray. */
public data class MapRoutePlaybackProgress(
    public val completedSegments: Int,
    public val fraction: Double,
) {
    public fun fractionFor(segmentIndex: Int): Double = when {
        segmentIndex < completedSegments -> 1.0
        segmentIndex == completedSegments -> fraction.coerceIn(0.0, 1.0)
        else -> 0.0
    }
}

/** Controls how directional arrows are rendered along a [MapRoute]. */
public enum class MapRouteArrowStyle {
    /** No directional arrows. */
    NONE,
    /** Zoom-adaptive discrete arrows placed at regular screen intervals (e.g. recorded tracks). */
    SAMPLED,
    /** Continuous tightly spaced arrows along the polyline (e.g. navigation guide lines). */
    CONTINUOUS,
}

public data class MapRoute(
    public val id: String,
    public val segments: List<List<MapRoutePoint>>,
    public val color: Color,
    public val style: MapRouteStyle = MapRouteStyle.SOLID,
    public val widthDp: Float = 5f,
    public val outlineColor: Color? = null,
    public val outlineWidthDp: Float = 0f,
    public val smooth: Boolean = true,
    public val gaps: List<MapRouteGap> = emptyList(),
    public val showDirectionArrows: Boolean = true,
    public val arrowStyle: MapRouteArrowStyle = MapRouteArrowStyle.NONE,
    public val playbackProgress: MapRoutePlaybackProgress? = null,
    public val zIndex: Float = 0f,
) {
    /** Resolved arrow rendering mode, honoring [arrowStyle] and legacy [showDirectionArrows]. */
    public val effectiveArrowStyle: MapRouteArrowStyle
        get() = when {
            arrowStyle != MapRouteArrowStyle.NONE -> arrowStyle
            showDirectionArrows -> MapRouteArrowStyle.SAMPLED
            else -> MapRouteArrowStyle.NONE
        }

    public companion object {
        public fun singleSegment(
            id: String,
            points: List<MapRoutePoint>,
            color: Color,
            style: MapRouteStyle = MapRouteStyle.SOLID,
            widthDp: Float = 5f,
            outlineColor: Color? = null,
            outlineWidthDp: Float = 0f,
            smooth: Boolean = true,
            showDirectionArrows: Boolean = true,
            arrowStyle: MapRouteArrowStyle = MapRouteArrowStyle.NONE,
            playbackProgress: MapRoutePlaybackProgress? = null,
            zIndex: Float = 0f,
        ): MapRoute = MapRoute(
            id = id,
            segments = if (points.isEmpty()) emptyList() else listOf(points),
            color = color,
            style = style,
            widthDp = widthDp,
            outlineColor = outlineColor,
            outlineWidthDp = outlineWidthDp,
            smooth = smooth,
            showDirectionArrows = showDirectionArrows,
            arrowStyle = arrowStyle,
            playbackProgress = playbackProgress,
            zIndex = zIndex,
        )
    }
}

/** Controls vertical placement of a [MapPolygon] relative to base-map labels. */
public enum class MapPolygonPlacement {
    /** Standard overlay layer above base map layers and below routes and markers. */
    ABOVE_BASE_MAP,
    /** Above roads/buildings but underneath base-map place labels (e.g. Mapbox Standard `middle` slot). */
    BELOW_LABELS,
}

/** Filled/stroked geographic polygon with optional interior holes (all coordinates WGS-84). */
public data class MapPolygon(
    public val id: String,
    public val points: List<MapCoordinate>,
    public val fillColor: Color,
    public val strokeColor: Color = Color.Transparent,
    public val strokeWidthDp: Float = 2f,
    public val holes: List<List<MapCoordinate>> = emptyList(),
    public val zIndex: Float = 0f,
    public val placement: MapPolygonPlacement = MapPolygonPlacement.ABOVE_BASE_MAP,
)

/** Computes an antimeridian-safe camera framing all valid [points]. */
public fun cameraForRoute(points: List<MapRoutePoint>): MapCamera {
    val estimate = RouteGeometry.cameraForPoints(
        points.map { GeoPoint(it.coordinate.latitude, it.coordinate.longitude) },
    ) ?: return MapCamera()
    return MapCamera(
        center = MapCoordinate(estimate.latitude, estimate.longitude),
        zoom = estimate.zoom,
    )
}
