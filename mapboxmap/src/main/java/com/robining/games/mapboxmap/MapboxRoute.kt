package com.robining.games.mapboxmap

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import androidx.compose.ui.graphics.toArgb
import com.mapbox.geojson.Feature
import com.mapbox.geojson.FeatureCollection
import com.mapbox.geojson.Geometry
import com.mapbox.geojson.LineString
import com.mapbox.geojson.MultiLineString
import com.mapbox.geojson.Point
import com.mapbox.geojson.Polygon
import com.mapbox.maps.LayerPosition
import com.mapbox.maps.MapboxExperimental
import com.mapbox.maps.Style
import com.mapbox.maps.extension.style.expressions.generated.Expression
import com.mapbox.maps.extension.style.layers.addLayer
import com.mapbox.maps.extension.style.layers.generated.FillLayer
import com.mapbox.maps.extension.style.layers.generated.LineLayer
import com.mapbox.maps.extension.style.layers.generated.SymbolLayer
import com.mapbox.maps.extension.style.layers.generated.fillLayer
import com.mapbox.maps.extension.style.layers.generated.lineLayer
import com.mapbox.maps.extension.style.layers.generated.symbolLayer
import com.mapbox.maps.extension.style.layers.getLayerAs
import com.mapbox.maps.extension.style.layers.properties.generated.IconRotationAlignment
import com.mapbox.maps.extension.style.layers.properties.generated.LineCap
import com.mapbox.maps.extension.style.layers.properties.generated.LineJoin
import com.mapbox.maps.extension.style.layers.properties.generated.SymbolPlacement
import com.mapbox.maps.extension.style.sources.addSource
import com.mapbox.maps.extension.style.sources.generated.GeoJsonSource
import com.mapbox.maps.extension.style.sources.generated.geoJsonSource
import com.mapbox.maps.extension.style.sources.getSourceAs
import com.robining.games.map.MapCoordinate
import com.robining.games.map.MapCoordinateSystem
import com.robining.games.map.MapPolygon
import com.robining.games.map.MapRouteGradientStop
import com.robining.games.map.MapRoutePlaybackProgress
import com.robining.games.map.PreparedMapRoute
import com.robining.games.map.projectTo

internal const val AGAME_ROUTE_PREFIX = "agame-route-"
internal const val AGAME_POLY_PREFIX = "agame-poly-"
internal const val AGAME_ARROW_SOURCE = "agame-route-arrows-source"
internal const val AGAME_ARROW_LAYER = "agame-route-arrows-layer"
internal const val AGAME_ARROW_IMAGE = "agame-route-arrow-img"

/**
 * In-place Mapbox Style painter for multi-route polylines (solid, speed/altitude gradient,
 * outline, dashed gaps, playback progress gray-out, direction arrows) and polygons with holes.
 */
internal class MapboxStyleOverlayPainter {
    private data class LayerIds(val layer: String, val source: String)
    private class SegmentStyle(val layerId: String, val baseExpression: Expression, var fraction: Double = 0.0)

    private val activeRouteLayers = mutableSetOf<LayerIds>()
    private val segmentStyles = mutableMapOf<String, List<SegmentStyle>>()
    private val activePolygonLayers = mutableSetOf<LayerIds>()

    fun clearTrackedState() {
        activeRouteLayers.clear()
        segmentStyles.clear()
        activePolygonLayers.clear()
    }

    fun syncRoutes(
        style: Style,
        preparedRoutes: List<PreparedMapRoute>,
        progressByRouteId: Map<String, MapRoutePlaybackProgress?>,
        datum: MapCoordinateSystem,
    ) {
        val keep = mutableSetOf<LayerIds>()
        segmentStyles.clear()

        preparedRoutes.forEach { prepared ->
            val route = prepared.route
            val colorArgb = route.color.toArgb()
            val progress = progressByRouteId[route.id]
            val stylesForRoute = mutableListOf<SegmentStyle>()

            prepared.segments.forEachIndexed { index, segment ->
                if (segment.coordinates.size < 2) return@forEachIndexed
                val points = segment.coordinates.map { it.toMapboxPoint(datum) }
                val lineGeometry = LineString.fromLngLats(points)

                val outlineColor = route.outlineColor
                if (outlineColor != null && route.outlineWidthDp > 0f) {
                    val outlineIds = layerIds("${AGAME_ROUTE_PREFIX}${route.id}-outline-$index")
                    if (upsertLineLayer(style, outlineIds, lineGeometry, lineMetrics = false) {
                            lineColor(outlineColor.toArgb())
                            lineWidth(route.outlineWidthDp.toDouble())
                            lineCap(LineCap.ROUND)
                            lineJoin(LineJoin.ROUND)
                            preserveAppColors()
                        }
                    ) {
                        keep += outlineIds
                    }
                }

                val mainIds = layerIds("${AGAME_ROUTE_PREFIX}${route.id}-seg-$index")
                val baseExpression = if (prepared.effectiveGradientActive && segment.gradientStops.size >= 2) {
                    gradientExpression(segment.gradientStops)
                } else {
                    solidGradient(colorArgb)
                }
                val fraction = progress?.fractionFor(index) ?: 0.0
                val effectiveExpression = applyPlaybackFraction(baseExpression, fraction)

                val ok = upsertLineLayer(style, mainIds, lineGeometry, lineMetrics = true) {
                    lineGradient(effectiveExpression)
                    lineWidth(route.widthDp.toDouble())
                    lineCap(LineCap.ROUND)
                    lineJoin(LineJoin.ROUND)
                    preserveGradientColors()
                }
                if (ok) {
                    keep += mainIds
                    stylesForRoute += SegmentStyle(mainIds.layer, baseExpression, fraction)
                }
            }

            val validGaps = route.gaps.filter { it.from.isValid() && it.to.isValid() }
            if (validGaps.isNotEmpty()) {
                val gapLines = validGaps.map { gap ->
                    listOf(gap.from.toMapboxPoint(datum), gap.to.toMapboxPoint(datum))
                }
                val gapIds = layerIds("${AGAME_ROUTE_PREFIX}${route.id}-gaps")
                if (upsertLineLayer(style, gapIds, MultiLineString.fromLngLats(gapLines), lineMetrics = false) {
                        lineColor(PreparedMapRoute.gapColorArgb(colorArgb))
                        lineWidth(PreparedMapRoute.gapWidthDp(route.widthDp).toDouble())
                        lineDasharray(listOf(2.0, 1.5))
                        preserveAppColors()
                    }
                ) {
                    keep += gapIds
                }
            }

            segmentStyles[route.id] = stylesForRoute
        }

        (activeRouteLayers - keep).forEach { stale ->
            runCatching { style.removeStyleLayer(stale.layer) }
            runCatching { style.removeStyleSource(stale.source) }
        }
        activeRouteLayers.clear()
        activeRouteLayers += keep
        style.sendRouteLayersBehindAnnotations()
    }

    fun updatePlaybackProgress(
        style: Style,
        progressByRouteId: Map<String, MapRoutePlaybackProgress?>,
    ) {
        segmentStyles.forEach { (routeId, segments) ->
            val progress = progressByRouteId[routeId]
            segments.forEachIndexed { index, seg ->
                val next = progress?.fractionFor(index) ?: 0.0
                if (seg.fraction == next) return@forEachIndexed
                val layer = style.getLayerAs<LineLayer>(seg.layerId) ?: return@forEachIndexed
                layer.lineGradient(applyPlaybackFraction(seg.baseExpression, next))
                seg.fraction = next
            }
        }
    }

    fun syncDirectionArrows(
        style: Style,
        preparedRoutes: List<PreparedMapRoute>,
        zoom: Double?,
        centerLatitude: Double?,
        datum: MapCoordinateSystem,
    ) {
        val features = preparedRoutes.flatMap { prepared ->
            if (!prepared.route.showDirectionArrows) emptyList()
            else {
                val arrows = if (zoom != null && centerLatitude != null) {
                    prepared.arrowsForZoom(zoom, centerLatitude)
                } else {
                    prepared.directionArrows
                }
                arrows.map { arrow ->
                    Feature.fromGeometry(arrow.coordinate.toMapboxPoint(datum)).apply {
                        addNumberProperty("bearing", arrow.bearingDegrees)
                    }
                }
            }
        }
        if (features.isEmpty()) {
            if (style.styleLayerExists(AGAME_ARROW_LAYER)) runCatching { style.removeStyleLayer(AGAME_ARROW_LAYER) }
            if (style.styleSourceExists(AGAME_ARROW_SOURCE)) runCatching { style.removeStyleSource(AGAME_ARROW_SOURCE) }
            return
        }
        if (!style.hasStyleImage(AGAME_ARROW_IMAGE)) {
            val bitmap = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            canvas.scale(16f / 12f, 16f / 12f)
            val arrow = Path().apply {
                moveTo(6f, 1.2f)
                lineTo(10.6f, 10.8f)
                lineTo(6f, 8.2f)
                lineTo(1.4f, 10.8f)
                close()
            }
            canvas.drawPath(arrow, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE })
            runCatching { style.addImage(AGAME_ARROW_IMAGE, bitmap) }
        }
        val collection = FeatureCollection.fromFeatures(features)
        val existingSource = runCatching { style.getSourceAs<GeoJsonSource>(AGAME_ARROW_SOURCE) }.getOrNull()
        if (existingSource != null) {
            existingSource.featureCollection(collection)
        } else {
            runCatching {
                style.addSource(geoJsonSource(AGAME_ARROW_SOURCE) { featureCollection(collection) })
                style.addLayer(
                    symbolLayer(AGAME_ARROW_LAYER, AGAME_ARROW_SOURCE) {
                        symbolPlacement(SymbolPlacement.POINT)
                        iconImage(AGAME_ARROW_IMAGE)
                        iconRotate(Expression.get("bearing"))
                        iconRotationAlignment(IconRotationAlignment.MAP)
                        iconAllowOverlap(true)
                        iconIgnorePlacement(true)
                    }.preserveAppColors(),
                )
            }
        }
        style.sendRouteLayersBehindAnnotations()
    }

    fun syncPolygons(
        style: Style,
        polygons: List<MapPolygon>,
        datum: MapCoordinateSystem,
    ) {
        val keep = mutableSetOf<LayerIds>()
        polygons.forEach { polygon ->
            val outer = polygon.points.filter { it.isValid() }.map { it.toMapboxPoint(datum) }
            if (outer.size < 3) return@forEach
            val closedOuter = if (outer.first() == outer.last()) outer else outer + outer.first()
            val holeRings = polygon.holes.mapNotNull { hole ->
                val pts = hole.filter { it.isValid() }.map { it.toMapboxPoint(datum) }
                if (pts.size < 3) null else if (pts.first() == pts.last()) pts else pts + pts.first()
            }
            val geometry = Polygon.fromLngLats(listOf(closedOuter) + holeRings)
            val fillArgb = polygon.fillColor.toArgb()
            val fillAlpha = ((fillArgb ushr 24) and 0xFF) / 255.0
            val opaqueFill = fillArgb or 0xFF000000.toInt()
            val fillIds = layerIds("${AGAME_POLY_PREFIX}${polygon.id}-fill")
            if (upsertFillLayer(style, fillIds, geometry) {
                    fillColor(opaqueFill)
                    fillOpacity(fillAlpha)
                    preserveAppColors()
                }
            ) {
                keep += fillIds
            }

            val strokeArgb = polygon.strokeColor.toArgb()
            val strokeAlpha = ((strokeArgb ushr 24) and 0xFF) / 255.0
            if (strokeAlpha > 0.0 && polygon.strokeWidthDp > 0f) {
                val strokeIds = layerIds("${AGAME_POLY_PREFIX}${polygon.id}-stroke")
                val strokeGeom = if (holeRings.isEmpty()) {
                    LineString.fromLngLats(closedOuter)
                } else {
                    MultiLineString.fromLngLats(listOf(closedOuter) + holeRings)
                }
                if (upsertLineLayer(style, strokeIds, strokeGeom, lineMetrics = false) {
                        lineColor(strokeArgb or 0xFF000000.toInt())
                        lineOpacity(strokeAlpha)
                        lineWidth(polygon.strokeWidthDp.toDouble())
                        lineJoin(LineJoin.ROUND)
                        preserveAppColors()
                    }
                ) {
                    keep += strokeIds
                }
            }
        }

        (activePolygonLayers - keep).forEach { stale ->
            runCatching { style.removeStyleLayer(stale.layer) }
            runCatching { style.removeStyleSource(stale.source) }
        }
        activePolygonLayers.clear()
        activePolygonLayers += keep
        style.sendRouteLayersBehindAnnotations()
    }

    private fun layerIds(base: String) = LayerIds("$base-layer", "$base-source")

    private fun upsertLineLayer(
        style: Style,
        ids: LayerIds,
        geometry: Geometry,
        lineMetrics: Boolean,
        configure: LineLayer.() -> Unit,
    ): Boolean = runCatching {
        val source = style.getSourceAs<GeoJsonSource>(ids.source)
        val layer = style.getLayerAs<LineLayer>(ids.layer)
        if (source == null) {
            style.addSource(
                geoJsonSource(ids.source) {
                    geometry(geometry)
                    if (lineMetrics) lineMetrics(true)
                },
            )
        } else {
            source.geometry(geometry)
        }
        if (layer == null) {
            style.addLayer(lineLayer(ids.layer, ids.source) {}.apply(configure))
        } else {
            layer.configure()
        }
    }.isSuccess

    private fun upsertFillLayer(
        style: Style,
        ids: LayerIds,
        geometry: Geometry,
        configure: FillLayer.() -> Unit,
    ): Boolean = runCatching {
        val source = style.getSourceAs<GeoJsonSource>(ids.source)
        val layer = style.getLayerAs<FillLayer>(ids.layer)
        if (source == null) {
            style.addSource(geoJsonSource(ids.source) { geometry(geometry) })
        } else {
            source.geometry(geometry)
        }
        if (layer == null) {
            style.addLayer(fillLayer(ids.layer, ids.source) {}.apply(configure))
        } else {
            layer.configure()
        }
    }.isSuccess
}

internal fun MapCoordinate.toMapboxPoint(datum: MapCoordinateSystem): Point {
    val projected = projectTo(datum)
    return Point.fromLngLat(projected.longitude, projected.latitude)
}

internal fun Style.sendScrimBelowOverlays() {
    val scrimId = "agame-dark-scrim-layer"
    if (!styleLayerExists(scrimId)) return
    val firstOverlay = styleLayers.map { it.id }.firstOrNull {
        it.startsWith(AGAME_POLY_PREFIX) || it.startsWith(AGAME_ROUTE_PREFIX) ||
            it == AGAME_ARROW_LAYER || (!it.contains("draglayer") && it.contains("pointAnnotation-layer"))
    } ?: return
    runCatching { moveStyleLayer(scrimId, LayerPosition(null, firstOverlay, null)) }
}

internal fun Style.sendRouteLayersBehindAnnotations() {
    sendScrimBelowOverlays()
    val ids = styleLayers.map { it.id }
    val firstMarker = ids.firstOrNull { !it.contains("draglayer") && it.contains("pointAnnotation-layer") } ?: return
    ids.filter {
        it.startsWith(AGAME_POLY_PREFIX) || it.startsWith(AGAME_ROUTE_PREFIX) || it == AGAME_ARROW_LAYER
    }.forEach { id ->
        runCatching { moveStyleLayer(id, LayerPosition(null, firstMarker, null)) }
    }
}

private fun solidGradient(colorArgb: Int): Expression = Expression.interpolate(
    Expression.linear(),
    Expression.lineProgress(),
    Expression.literal(0.0),
    Expression.color(colorArgb),
    Expression.literal(1.0),
    Expression.color(colorArgb),
)

private fun gradientExpression(stops: List<MapRouteGradientStop>): Expression {
    val args = ArrayList<Expression>(stops.size * 2 + 2)
    var previous = -1.0
    stops.forEach { stop ->
        val progress = stop.progress.coerceIn(0.0, 1.0)
        if (progress <= previous) return@forEach
        previous = progress
        args += Expression.literal(progress)
        args += Expression.color(stop.colorArgb)
    }
    if (args.isEmpty()) return solidGradient(Color.BLUE)
    if (args.size == 2) {
        args += Expression.literal(1.0)
        args += args[1]
    }
    return Expression.interpolate(Expression.linear(), Expression.lineProgress(), *args.toTypedArray())
}

private fun applyPlaybackFraction(base: Expression, fraction: Double): Expression = when {
    fraction <= 0.0 -> base
    fraction >= 1.0 -> solidGradient(PreparedMapRoute.PLAYED_ROUTE_GRAY_ARGB)
    else -> Expression.switchCase(
        Expression.lt(Expression.lineProgress(), Expression.literal(fraction)),
        Expression.color(PreparedMapRoute.PLAYED_ROUTE_GRAY_ARGB),
        base,
    )
}

@OptIn(MapboxExperimental::class)
internal fun LineLayer.preserveAppColors(): LineLayer = apply {
    lineColorUseTheme("none")
    lineBorderColorUseTheme("none")
    lineEmissiveStrength(1.0)
}

@OptIn(MapboxExperimental::class)
internal fun LineLayer.preserveGradientColors(): LineLayer = preserveAppColors().apply {
    lineGradientUseTheme("none")
}

@OptIn(MapboxExperimental::class)
internal fun FillLayer.preserveAppColors(): FillLayer = apply {
    fillColorUseTheme("none")
    fillOutlineColorUseTheme("none")
    fillEmissiveStrength(1.0)
}

@OptIn(MapboxExperimental::class)
internal fun SymbolLayer.preserveAppColors(): SymbolLayer = apply {
    iconColorUseTheme("none")
    textColorUseTheme("none")
    iconEmissiveStrength(1.0)
    textEmissiveStrength(1.0)
}
