package com.robining.games.sportui.tracks

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.Route
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.robining.games.map.AppMap
import com.robining.games.map.MapAppearance
import com.robining.games.map.MapCamera
import com.robining.games.map.MapCoordinate
import com.robining.games.map.MapEdgeInsets
import com.robining.games.map.MapMarker
import com.robining.games.map.MapRoute
import com.robining.games.map.MapRoutePoint
import com.robining.games.map.MapStyleSpec
import com.robining.games.map.rememberAppMapController
import com.robining.games.sportui.glass.GlassCircleButton
import com.robining.games.sportui.glass.glassSurface
import com.robining.games.sportui.theme.LocalSportPalette
import java.util.Locale

data class SportTrackMetricItem(
    val title: String,
    val value: String,
    val unit: String = "",
)

data class SportTrackChartSection(
    val samples: List<Float>,
    val lineColor: Color,
    val rows: List<SportTrackMetricItem>,
)

data class SportTrackDetailState(
    val id: Long,
    val headerTitle: String,
    val name: String,
    val relativeTimeLabel: String,
    val typeIcon: ImageVector = Icons.Default.Route,
    val routePoints: List<MapRoutePoint> = emptyList(),
    val markers: List<MapMarker> = emptyList(),
    val primaryGridTop: List<SportTrackMetricItem> = emptyList(),
    val primaryGridBottom: List<SportTrackMetricItem> = emptyList(),
    val startLabel: String = "Start",
    val startValue: String = "--",
    val endLabel: String = "End",
    val endValue: String = "--",
    val totalTimeLabel: String = "Total Time",
    val totalTimeValue: String = "--",
    val journeySectionTitle: String = "Journey",
    val chartSections: List<SportTrackChartSection> = emptyList(),
)

data class SportTrackDetailLabels(
    val mapReplay: String = "Map Replay",
    val export: String = "Export",
    val delete: String = "Delete",
    val noRoutePoints: String = "No route points",
)

/**
 * Full trip detail screen featuring an embedded `AppMap` route card, 2x3 metric grid,
 * editable start/end location rows, and speed/altitude line charts.
 */
@Composable
fun SportTrackDetailScreen(
    state: SportTrackDetailState,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    adapterId: String? = null,
    mapStyle: MapStyleSpec? = null,
    routeColor: Color = Color(0xFF007AFF),
    labels: SportTrackDetailLabels = com.robining.games.sportui.i18n.sportTrackDetailLabels(),
    bottomBannerPadding: Dp = 0.dp,
    onShareClick: (() -> Unit)? = null,
    onMapClick: (() -> Unit)? = null,
    onTypeClick: (() -> Unit)? = null,
    onNameClick: (() -> Unit)? = null,
    onEditStartClick: (() -> Unit)? = null,
    onEditEndClick: (() -> Unit)? = null,
    onExportClick: (() -> Unit)? = null,
    onDeleteClick: (() -> Unit)? = null,
) {
    BackHandler(onBack = onBack)
    val palette = LocalSportPalette.current
    val cardColor = if (palette.isLight) palette.surface else palette.surfaceAlt
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val resolvedMapStyle = mapStyle ?: MapStyleSpec.Standard(
        if (palette.isLight) MapAppearance.LIGHT else MapAppearance.DARK,
    )
    var showMoreMenu by remember { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(palette.background)
            .statusBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GlassCircleButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = palette.onSurface, modifier = Modifier.size(22.dp))
            }
            Spacer(Modifier.weight(1f))
            if (onShareClick != null || onExportClick != null || onDeleteClick != null || onMapClick != null) {
                Row(
                    modifier = Modifier.glassSurface(
                        RoundedCornerShape(24.dp),
                        surfaceColor = if (palette.isLight) Color.White else palette.surfaceAlt,
                    ),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (onShareClick != null) {
                        Box(
                            modifier = Modifier
                                .width(52.dp)
                                .height(44.dp)
                                .clip(CircleShape)
                                .clickable(onClick = onShareClick),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(Icons.Default.Share, contentDescription = "Share", tint = palette.onSurface, modifier = Modifier.size(21.dp))
                        }
                    }
                    if (onMapClick != null || onExportClick != null || onDeleteClick != null) {
                        Box {
                            Box(
                                modifier = Modifier
                                    .width(52.dp)
                                    .height(44.dp)
                                    .clip(CircleShape)
                                    .clickable { showMoreMenu = true },
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(Icons.Default.MoreHoriz, contentDescription = "More", tint = palette.onSurface, modifier = Modifier.size(22.dp))
                            }
                            com.robining.games.sportui.glass.GlassDropdownMenu(
                                expanded = showMoreMenu,
                                onDismissRequest = { showMoreMenu = false },
                                surfaceColor = cardColor,
                            ) {
                                if (onMapClick != null) {
                                    DropdownMenuItem(
                                        text = { Text(labels.mapReplay, color = palette.onSurface) },
                                        onClick = { showMoreMenu = false; onMapClick() },
                                    )
                                }
                                if (onExportClick != null) {
                                    DropdownMenuItem(
                                        text = { Text(labels.export, color = palette.onSurface) },
                                        onClick = { showMoreMenu = false; onExportClick() },
                                    )
                                }
                                if (onDeleteClick != null) {
                                    HorizontalDivider(color = palette.divider)
                                    DropdownMenuItem(
                                        text = { Text(labels.delete, color = palette.danger) },
                                        onClick = { showMoreMenu = false; onDeleteClick() },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(
                    start = 20.dp,
                    end = 20.dp,
                    top = 6.dp,
                    bottom = 24.dp + maxOf(bottomBannerPadding, navBottom),
                ),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text(
                text = state.headerTitle,
                color = palette.onSurface,
                fontSize = 30.sp,
                fontWeight = FontWeight.Bold,
            )

            // Map & 2x3 primary metric card
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(28.dp))
                    .background(cardColor),
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f)
                        .then(if (onMapClick != null) Modifier.clickable(onClick = onMapClick) else Modifier),
                ) {
                    if (state.routePoints.isNotEmpty()) {
                        val controller = rememberAppMapController(MapCamera(zoom = 14.0), adapterId = adapterId)
                        LaunchedEffect(state.routePoints) {
                            val coords = state.routePoints.map(MapRoutePoint::coordinate)
                            if (coords.isNotEmpty()) {
                                controller.fitBounds(
                                    points = coords,
                                    insets = MapEdgeInsets(top = 48.0, start = 48.0, bottom = 120.0, end = 48.0),
                                    animate = false,
                                )
                            }
                        }
                        AppMap(
                            modifier = Modifier.fillMaxSize(),
                            mapName = "sport-track-detail-${state.id}",
                            adapterId = adapterId,
                            controller = controller,
                            style = resolvedMapStyle,
                            routes = if (state.routePoints.size > 1) {
                                listOf(
                                    MapRoute.singleSegment(
                                        id = "sport-track-${state.id}",
                                        points = state.routePoints,
                                        color = routeColor,
                                    ),
                                )
                            } else {
                                emptyList()
                            },
                            markers = state.markers,
                            interactive = false,
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(if (palette.isLight) Color(0xFFE5E5EA) else Color(0xFF222226)),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(labels.noRoutePoints, color = palette.onSurfaceSecondary)
                        }
                    }

                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(96.dp)
                            .align(Alignment.BottomCenter)
                            .background(Brush.verticalGradient(listOf(cardColor.copy(alpha = 0f), cardColor))),
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.BottomStart)
                            .padding(start = 15.dp, end = 15.dp, bottom = 24.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box(
                            modifier = Modifier
                                .width(64.dp)
                                .height(50.dp)
                                .clip(CircleShape)
                                .background(palette.accent)
                                .then(if (onTypeClick != null) Modifier.clickable(onClick = onTypeClick) else Modifier),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(state.typeIcon, contentDescription = null, tint = Color.White, modifier = Modifier.size(26.dp))
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .then(if (onNameClick != null) Modifier.clickable(onClick = onNameClick) else Modifier),
                        ) {
                            Text(
                                text = state.name,
                                color = palette.onSurface,
                                fontSize = 22.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(text = state.relativeTimeLabel, color = palette.onSurfaceSecondary, fontSize = 14.sp)
                        }
                    }
                }

                if (state.primaryGridTop.isNotEmpty()) {
                    TrackMetricGridRow(state.primaryGridTop)
                }
                if (state.primaryGridBottom.isNotEmpty()) {
                    HorizontalDivider(Modifier.padding(horizontal = 16.dp), color = palette.divider, thickness = 0.5.dp)
                    TrackMetricGridRow(state.primaryGridBottom)
                }
            }

            // Journey start / end / total time card
            Text(
                text = state.journeySectionTitle,
                modifier = Modifier.padding(start = 12.dp, top = 8.dp),
                color = palette.onSurfaceSecondary,
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(24.dp))
                    .background(cardColor),
            ) {
                EndpointRow(state.startLabel, state.startValue, onEditStartClick)
                HorizontalDivider(color = palette.divider, thickness = 0.5.dp, modifier = Modifier.padding(horizontal = 16.dp))
                EndpointRow(state.endLabel, state.endValue, onEditEndClick)
                HorizontalDivider(color = palette.divider, thickness = 0.5.dp, modifier = Modifier.padding(horizontal = 16.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 15.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(state.totalTimeLabel, color = palette.onSurface, fontSize = 15.sp, modifier = Modifier.weight(1f))
                    Text(state.totalTimeValue, color = palette.onSurface, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                }
            }

            // Chart sections (speed / altitude / heart-rate, etc.)
            state.chartSections.forEach { section ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(cardColor),
                ) {
                    SportLineChart(
                        data = section.samples,
                        lineColor = section.lineColor,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(130.dp)
                            .padding(horizontal = 10.dp, vertical = 10.dp),
                    )
                    section.rows.forEach { row ->
                        HorizontalDivider(color = palette.divider, thickness = 0.5.dp, modifier = Modifier.padding(horizontal = 14.dp))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(row.title, color = palette.onSurface, fontSize = 15.sp, modifier = Modifier.weight(1f))
                            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(row.value, color = palette.onSurface, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                                if (row.unit.isNotBlank()) {
                                    Text(row.unit, color = palette.onSurfaceSecondary, fontSize = 14.sp)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TrackMetricGridRow(items: List<SportTrackMetricItem>) {
    val palette = LocalSportPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 74.dp)
            .padding(horizontal = 16.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items.forEachIndexed { index, item ->
            if (index > 0) {
                VerticalDivider(color = palette.divider, modifier = Modifier.height(54.dp), thickness = 0.5.dp)
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 6.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(item.title, color = palette.onSurfaceSecondary, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(item.value, color = palette.onSurface, fontSize = 20.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                    if (item.unit.isNotBlank()) {
                        Text(item.unit, color = palette.onSurfaceSecondary, fontSize = 12.sp, modifier = Modifier.padding(bottom = 2.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun EndpointRow(title: String, value: String, onEdit: (() -> Unit)?) {
    val palette = LocalSportPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 68.dp)
            .then(if (onEdit != null) Modifier.clickable(onClick = onEdit) else Modifier)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, color = palette.onSurface, fontSize = 16.sp)
            Text(value, color = palette.onSurfaceSecondary, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (onEdit != null) {
            Icon(Icons.Default.Edit, contentDescription = "Edit", tint = palette.onSurfaceSecondary, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
fun SportLineChart(
    data: List<Float>,
    lineColor: Color,
    modifier: Modifier = Modifier,
) {
    val palette = LocalSportPalette.current
    Canvas(modifier = modifier) {
        if (data.isEmpty()) return@Canvas
        val w = size.width
        val h = size.height
        val padLeft = 34.dp.toPx()
        val padRight = 8.dp.toPx()
        val padTop = 8.dp.toPx()
        val padBottom = 18.dp.toPx()
        val plotW = (w - padLeft - padRight).coerceAtLeast(1f)
        val plotH = (h - padTop - padBottom).coerceAtLeast(1f)
        val minVal = data.minOrNull() ?: 0f
        val maxVal = data.maxOrNull() ?: 1f
        val range = (maxVal - minVal).coerceAtLeast(1e-4f)
        val stepX = plotW / (data.size - 1).coerceAtLeast(1)
        val baseY = padTop + plotH
        val points = data.mapIndexed { index, v ->
            Offset(padLeft + index * stepX, baseY - ((v - minVal) / range) * plotH)
        }

        val axisArgb = if (palette.isLight) android.graphics.Color.argb(153, 28, 28, 30)
        else android.graphics.Color.argb(153, 255, 255, 255)
        val axisPaint = android.graphics.Paint().apply {
            color = axisArgb
            textSize = 10.sp.toPx()
            isAntiAlias = true
            textAlign = android.graphics.Paint.Align.RIGHT
        }
        for (k in 0..2) {
            val value = minVal + range * k / 2f
            val y = baseY - plotH * k / 2f
            drawLine(palette.divider, Offset(padLeft, y), Offset(w - padRight, y), strokeWidth = 1f)
            drawContext.canvas.nativeCanvas.drawText(
                String.format(Locale.US, "%.0f", value),
                padLeft - 4.dp.toPx(),
                y + 3.dp.toPx(),
                axisPaint,
            )
        }

        if (points.size >= 2) {
            val fillPath = Path().apply {
                moveTo(points.first().x, baseY)
                points.forEach { lineTo(it.x, it.y) }
                lineTo(points.last().x, baseY)
                close()
            }
            drawPath(
                path = fillPath,
                brush = Brush.verticalGradient(
                    listOf(lineColor.copy(alpha = 0.22f), Color.Transparent),
                    startY = padTop,
                    endY = baseY,
                ),
            )
            val linePath = Path().apply {
                moveTo(points.first().x, points.first().y)
                for (i in 1 until points.size) lineTo(points[i].x, points[i].y)
            }
            drawPath(
                path = linePath,
                color = lineColor,
                style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round),
            )
            val last = points.last()
            drawCircle(color = lineColor.copy(alpha = 0.22f), radius = 6.dp.toPx(), center = last)
            drawCircle(color = lineColor, radius = 3.dp.toPx(), center = last)
        }
    }
}
