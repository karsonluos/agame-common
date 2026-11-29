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
import com.mapbox.geojson.MultiPolygon
import com.mapbox.geojson.Point
import com.mapbox.geojson.Polygon
import com.mapbox.maps.LayerPosition
import com.mapbox.maps.MapboxExperimental
import com.mapbox.maps.Style
import com.mapbox.maps.extension.style.expressions.generated.Expression
import com.mapbox.maps.extension.style.layers.addLayer
import com.mapbox.maps.extension.style.layers.addLayerBelow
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
import com.robining.games.map.MapPolygonPlacement
import com.robining.games.map.MapRouteArrowStyle
import com.robining.games.map.MapRouteGradientStop
import com.robining.games.map.MapRoutePlaybackProgress
import com.robining.games.map.PreparedMapRoute
import com.robining.games.map.projectTo

internal const val AGAME_ROUTE_PREFIX = "agame-route-"
internal const val AGAME_POLY_PREFIX = "agame-poly-"
internal const val AGAME_POLY_BELOW_PREFIX = "agame-poly-below-"
internal const val AGAME_ARROW_SOURCE = "agame-route-arrows-source"
internal const val AGAME_ARROW_LAYER = "agame-route-arrows-layer"
internal const val AGAME_ARROW_IMAGE = "agame-route-arrow-img"
internal const val AGAME_LINE_ARROW_IMAGE = "agame-route-line-arrow-img"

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

            if (route.effectiveArrowStyle == MapRouteArrowStyle.CONTINUOUS) {
                val allLines = prepared.segments
                    .filter { it.coordinates.size >= 2 }
                    .map { seg -> seg.coordinates.map { it.toMapboxPoint(datum) } }
                if (allLines.isNotEmpty()) {
                    ensureLineArrowImage(style)
                    val arrowIds = layerIds("${AGAME_ROUTE_PREFIX}${route.id}-line-arrows")
                    val geometry = if (allLines.size == 1) {
                        LineString.fromLngLats(allLines.first())
                    } else {
                        MultiLineString.fromLngLats(allLines)
                    }
                    if (upsertLineArrowLayer(style, arrowIds, geometry)) {
                        keep += arrowIds
                    }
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
            if (prepared.route.effectiveArrowStyle != MapRouteArrowStyle.SAMPLED) emptyList()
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

    private data class PolygonBatchKey(
        val placement: MapPolygonPlacement,
        val zIndex: Float,
        val fillArgb: Int,
        val strokeArgb: Int,
        val strokeWidthDp: Float,
        val useSlot: Boolean,
    )

    private class PolygonBatch(
        val polygons: MutableList<Polygon> = mutableListOf(),
        val strokeRings: MutableList<List<Point>> = mutableListOf(),
    )

    fun syncPolygons(
        style: Style,
        polygons: List<MapPolygon>,
        datum: MapCoordinateSystem,
        useStandardSlot: Boolean = false,
    ) {
        val keep = mutableSetOf<LayerIds>()
        val batches = LinkedHashMap<PolygonBatchKey, PolygonBatch>()
        val hasStandardImports = useStandardSlot || runCatching { style.styleSlots.contains("middle") }.getOrDefault(false)

        polygons.forEach { polygon ->
            val outer = polygon.points.filter { it.isValid() }.map { it.toMapboxPoint(datum) }
            if (outer.size < 3) return@forEach
            // Mapbox GL expects clockwise outer rings and counter-clockwise holes.
            val closedOuter = normalizeRingWinding(outer, clockwise = true)
            val holeRings = polygon.holes.mapNotNull { hole ->
                val pts = hole.filter { it.isValid() }.map { it.toMapboxPoint(datum) }
                if (pts.size < 3) null else normalizeRingWinding(pts, clockwise = false)
            }
            val key = PolygonBatchKey(
                placement = polygon.placement,
                zIndex = polygon.zIndex,
                fillArgb = polygon.fillColor.toArgb(),
                strokeArgb = polygon.strokeColor.toArgb(),
                strokeWidthDp = polygon.strokeWidthDp,
                useSlot = polygon.placement == MapPolygonPlacement.BELOW_LABELS && hasStandardImports,
            )
            val batch = batches.getOrPut(key) { PolygonBatch() }
            batch.polygons += Polygon.fromLngLats(listOf(closedOuter) + holeRings)
            batch.strokeRings += closedOuter
            batch.strokeRings += holeRings
        }

        val firstSymbolLayerId = if (batches.keys.any { it.placement == MapPolygonPlacement.BELOW_LABELS && !it.useSlot }) {
            style.styleLayers.firstOrNull { it.type == "symbol" }?.id
        } else {
            null
        }

        batches.entries.forEachIndexed { batchIndex, (key, batch) ->
            val prefix = if (key.placement == MapPolygonPlacement.BELOW_LABELS) {
                AGAME_POLY_BELOW_PREFIX
            } else {
                AGAME_POLY_PREFIX
            }
            val slotTag = if (key.useSlot) "slot-" else ""
            val batchBase = "${prefix}${slotTag}b${batchIndex}-${key.hashCode().toUInt().toString(16)}"
            val fillGeometry: Geometry = if (batch.polygons.size == 1) {
                batch.polygons.first()
            } else {
                MultiPolygon.fromPolygons(batch.polygons)
            }
            val fillAlpha = ((key.fillArgb ushr 24) and 0xFF) / 255.0
            if (fillAlpha > 0.0) {
                val opaqueFill = key.fillArgb or 0xFF000000.toInt()
                val fillIds = layerIds("$batchBase-fill")
                val belowId = if (key.placement == MapPolygonPlacement.BELOW_LABELS && !key.useSlot) firstSymbolLayerId else null
                if (upsertFillLayer(style, fillIds, fillGeometry, slotName = if (key.useSlot) "middle" else null, belowLayerId = belowId) {
                        fillColor(opaqueFill)
                        fillOpacity(fillAlpha)
                        fillAntialias(true)
                        preserveAppColors()
                    }
                ) {
                    keep += fillIds
                }
            }

            val strokeAlpha = ((key.strokeArgb ushr 24) and 0xFF) / 255.0
            if (strokeAlpha > 0.0 && key.strokeWidthDp > 0f && batch.strokeRings.isNotEmpty()) {
                val strokeIds = layerIds("$batchBase-stroke")
                val strokeGeom: Geometry = if (batch.strokeRings.size == 1) {
                    LineString.fromLngLats(batch.strokeRings.first())
                } else {
                    MultiLineString.fromLngLats(batch.strokeRings)
                }
                val belowId = if (key.placement == MapPolygonPlacement.BELOW_LABELS && !key.useSlot) firstSymbolLayerId else null
                if (upsertLineLayer(
                        style = style,
                        ids = strokeIds,
                        geometry = strokeGeom,
                        lineMetrics = false,
                        slotName = if (key.useSlot) "middle" else null,
                        belowLayerId = belowId,
                    ) {
                        lineColor(key.strokeArgb or 0xFF000000.toInt())
                        lineOpacity(strokeAlpha)
                        lineWidth(key.strokeWidthDp.toDouble())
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

    private fun ensureLineArrowImage(style: Style) {
        if (style.hasStyleImage(AGAME_LINE_ARROW_IMAGE)) return
        val bitmap = Bitmap.createBitmap(24, 18, Bitmap.Config.ARGB_8888)
        val path = Path().apply {
            moveTo(23f, 9f)
            lineTo(3f, 1f)
            lineTo(6f, 9f)
            lineTo(3f, 17f)
            close()
        }
        Canvas(bitmap).drawPath(
            path,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                this.style = Paint.Style.FILL
            },
        )
        runCatching { style.addImage(AGAME_LINE_ARROW_IMAGE, bitmap) }
    }

    private fun upsertLineArrowLayer(
        style: Style,
        ids: LayerIds,
        geometry: Geometry,
    ): Boolean = runCatching {
        val source = style.getSourceAs<GeoJsonSource>(ids.source)
        val layer = style.getLayerAs<SymbolLayer>(ids.layer)
        if (source == null) {
            style.addSource(geoJsonSource(ids.source) { geometry(geometry) })
        } else {
            source.geometry(geometry)
        }
        if (layer == null) {
            style.addLayer(
                symbolLayer(ids.layer, ids.source) {
                    symbolPlacement(SymbolPlacement.LINE)
                    symbolSpacing(48.0)
                    iconImage(AGAME_LINE_ARROW_IMAGE)
                    iconSize(1.0)
                    iconRotationAlignment(IconRotationAlignment.MAP)
                    iconAllowOverlap(true)
                    iconIgnorePlacement(true)
                }.preserveAppColors(),
            )
        }
    }.isSuccess

    private fun layerIds(base: String) = LayerIds("$base-layer", "$base-source")

    private fun upsertLineLayer(
        style: Style,
        ids: LayerIds,
        geometry: Geometry,
        lineMetrics: Boolean,
        slotName: String? = null,
        belowLayerId: String? = null,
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
            val created = lineLayer(ids.layer, ids.source) {
                if (slotName != null) slot(slotName)
            }.apply(configure)
            if (belowLayerId != null && style.styleLayerExists(belowLayerId)) {
                style.addLayerBelow(created, belowLayerId)
            } else {
                style.addLayer(created)
            }
        } else {
            layer.configure()
        }
    }.isSuccess

    private fun upsertFillLayer(
        style: Style,
        ids: LayerIds,
        geometry: Geometry,
        slotName: String? = null,
        belowLayerId: String? = null,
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
            val created = fillLayer(ids.layer, ids.source) {
                if (slotName != null) slot(slotName)
            }.apply(configure)
            if (belowLayerId != null && style.styleLayerExists(belowLayerId)) {
                style.addLayerBelow(created, belowLayerId)
            } else {
                style.addLayer(created)
            }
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
        it.startsWith(AGAME_POLY_BELOW_PREFIX) ||
            it.startsWith(AGAME_POLY_PREFIX) ||
            it.startsWith(AGAME_ROUTE_PREFIX) ||
            it == AGAME_ARROW_LAYER ||
            (!it.contains("draglayer") && it.contains("pointAnnotation-layer"))
    } ?: return
    runCatching { moveStyleLayer(scrimId, LayerPosition(null, firstOverlay, null)) }
}

internal fun Style.sendRouteLayersBehindAnnotations() {
    sendScrimBelowOverlays()
    val ids = styleLayers.map { it.id }
    val firstMarker = ids.firstOrNull { !it.contains("draglayer") && it.contains("pointAnnotation-layer") } ?: return
    ids.filter {
        (it.startsWith(AGAME_POLY_PREFIX) && !it.startsWith("${AGAME_POLY_BELOW_PREFIX}slot-")) ||
            it.startsWith(AGAME_ROUTE_PREFIX) ||
            it == AGAME_ARROW_LAYER
    }.forEach { id ->
        runCatching { moveStyleLayer(id, LayerPosition(null, firstMarker, null)) }
    }
}

private fun normalizeRingWinding(points: List<Point>, clockwise: Boolean): List<Point> {
    val closed = if (points.first() == points.last()) points else points + points.first()
    var signedArea2 = 0.0
    for (i in 0 until closed.lastIndex) {
        val a = closed[i]
        val b = closed[i + 1]
        signedArea2 += (b.longitude() - a.longitude()) * (b.latitude() + a.latitude())
    }
    val isClockwise = signedArea2 > 0.0
    return if (isClockwise == clockwise) closed else closed.asReversed()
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
    runCatching { lineColorUseTheme("none") }
    runCatching { lineBorderColorUseTheme("none") }
    runCatching { lineEmissiveStrength(1.0) }
}

@OptIn(MapboxExperimental::class)
internal fun LineLayer.preserveGradientColors(): LineLayer = preserveAppColors().apply {
    runCatching { lineGradientUseTheme("none") }
}

@OptIn(MapboxExperimental::class)
internal fun FillLayer.preserveAppColors(): FillLayer = apply {
    runCatching { fillColorUseTheme("none") }
    runCatching { fillOutlineColorUseTheme("none") }
    runCatching { fillEmissiveStrength(1.0) }
}

@OptIn(MapboxExperimental::class)
internal fun SymbolLayer.preserveAppColors(): SymbolLayer = apply {
    runCatching { iconColorUseTheme("none") }
    runCatching { textColorUseTheme("none") }
    runCatching { iconEmissiveStrength(1.0) }
    runCatching { textEmissiveStrength(1.0) }
}
