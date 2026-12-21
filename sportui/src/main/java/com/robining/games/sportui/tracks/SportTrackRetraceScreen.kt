package com.robining.games.sportui.tracks

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.robining.games.map.AppMap
import com.robining.games.map.MapAppearance
import com.robining.games.map.MapCamera
import com.robining.games.map.MapCameraUpdate
import com.robining.games.map.MapCoordinate
import com.robining.games.map.MapMarker
import com.robining.games.map.MapRoute
import com.robining.games.map.MapRoutePoint
import com.robining.games.map.MapStyleSpec
import com.robining.games.map.rememberAppMapController
import com.robining.games.sportui.format.SportDistanceUnit
import com.robining.games.sportui.format.SportSpeedUnit
import com.robining.games.sportui.format.SportUnitFormatter
import com.robining.games.sportui.glass.glassSurface
import com.robining.games.sportui.theme.LocalSportPalette
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import kotlinx.coroutines.delay
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs

data class SportRetracePoint(
    val coordinate: MapCoordinate,
    val timestampMillis: Long = 0L,
    val startsSegment: Boolean = false,
)

data class SportRetraceLocation(
    val coordinate: MapCoordinate,
    val speedMetersPerSecond: Double? = null,
    val timestampMillis: Long = System.currentTimeMillis(),
)

internal fun SportRetraceLocation.liveSpeedMps(): Double? =
    speedMetersPerSecond?.takeIf { it.isFinite() && it >= 0.0 }

// Historical speed can estimate travel time, but is never a current speed reading.
internal fun retraceSecondsLeft(remainingMeters: Double?, liveSpeedMps: Double?, averageSpeedMps: Double?): Long? {
    val estimate = liveSpeedMps?.takeIf { it >= 0.3 } ?: averageSpeedMps ?: return null
    if (remainingMeters == null || !estimate.isFinite() || estimate <= 0.05) return null
    return (remainingMeters / estimate).toLong().coerceAtMost(7L * 24L * 3600L).takeIf { it > 0L }
}

data class SportTrackRetraceConfig(
    val allowDirectionSwitch: Boolean = true,
    val initialToEnd: Boolean = true,
    val distanceUnit: SportDistanceUnit = SportDistanceUnit.KILOMETERS,
    val speedUnit: SportSpeedUnit = SportSpeedUnit.KMH,
    val showArrivedBanner: Boolean = true,
    val followDeviceCamera: Boolean = true,
    val initialZoom: Double = 15.0,
    val baseRouteColor: Color = Color(0xFF808080),
    val remainingRouteColor: Color = Color(0xFF007AFF),
    val toStartColor: Color = Color(0xFF00C943),
    val toEndColor: Color = Color(0xFFFF3B30),
    val arrivedColor: Color = Color(0xFF00C943),
    val locationFreshnessWindowMillis: Long = 120_000L,
)

data class SportTrackRetraceLabels(
    val closeContentDescription: String = "Close",
    val toStart: String = "To Start",
    val toEnd: String = "To End",
    val arrived: String = "Arrived",
    val waitingForLocation: String = "Waiting for location...",
    val distanceLeft: String = "Distance Left",
    val eta: String = "ETA",
    val timeLeft: String = "Time Left",
    val speed: String = "Speed",
)

/**
 * Configurable route retrace navigation screen that guides the user along a recorded
 * track either back to the start or forward to the end, displaying remaining distance,
 * ETA, time left, and live speed.
 */
@Composable
fun SportTrackRetraceScreen(
    points: List<SportRetracePoint>,
    currentLocation: SportRetraceLocation?,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    adapterId: String? = null,
    mapStyle: MapStyleSpec? = null,
    config: SportTrackRetraceConfig = SportTrackRetraceConfig(),
    labels: SportTrackRetraceLabels = com.robining.games.sportui.i18n.sportTrackRetraceLabels(),
    extraMarkers: List<MapMarker> = emptyList(),
) {
    BackHandler(onBack = onClose)
    val palette = LocalSportPalette.current
    val haze = remember { HazeState() }
    var toEnd by rememberSaveable { mutableStateOf(config.initialToEnd) }
    var arrived by remember { mutableStateOf(false) }
    var initiallyCentered by remember { mutableStateOf(false) }
    var nowMillis by remember { mutableLongStateOf(System.currentTimeMillis()) }

    LaunchedEffect(Unit) {
        while (true) {
            nowMillis = System.currentTimeMillis()
            delay(1_000L)
        }
    }

    val coordinates = remember(points) { points.map { it.coordinate } }
    val segmentStarts = remember(points) { points.map { it.startsSegment } }

    val freshFix = currentLocation?.takeIf { fix ->
        fix.coordinate.latitude.isFinite() && fix.coordinate.longitude.isFinite() &&
            (fix.timestampMillis <= 0L || (nowMillis - fix.timestampMillis) in -5_000L..config.locationFreshnessWindowMillis)
    }

    val progress = remember(coordinates, segmentStarts, freshFix, toEnd) {
        freshFix?.let { fix ->
            SportTrackGeometry.retraceProgress(
                points = coordinates,
                segmentStarts = segmentStarts,
                currentLat = fix.coordinate.latitude,
                currentLng = fix.coordinate.longitude,
                toEnd = toEnd,
            )
        }
    }

    LaunchedEffect(progress, toEnd) {
        arrived = when {
            progress == null -> false
            arrived -> progress.remainingMeters - progress.gapMeters < 15.0 && progress.gapMeters <= 60.0
            else -> progress.arrived
        }
    }

    val averageSpeedMps = remember(points) {
        var totalMeters = 0.0
        for (i in 1 until points.size) {
            if (!points[i].startsSegment) {
                totalMeters += SportTrackGeometry.geographicDistanceMeters(
                    points[i - 1].coordinate.latitude,
                    points[i - 1].coordinate.longitude,
                    points[i].coordinate.latitude,
                    points[i].coordinate.longitude,
                )
            }
        }
        val durationSec = abs((points.lastOrNull()?.timestampMillis ?: 0L) - (points.firstOrNull()?.timestampMillis ?: 0L)) / 1_000.0
        (totalMeters / durationSec).takeIf { durationSec > 0.0 && it.isFinite() && it > 0.05 }
    }

    val speedMps = freshFix?.liveSpeedMps()
    val remainingSeconds = retraceSecondsLeft(progress?.remainingMeters, speedMps, averageSpeedMps)
    val etaText = remainingSeconds?.let {
        DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(nowMillis + it * 1_000L))
    } ?: "—"

    val routes = remember(points, progress?.nearestIndex, toEnd, config.baseRouteColor, config.remainingRouteColor) {
        val baseSegments = splitRetraceSegments(points)
        val remainingSlice = when (val idx = progress?.nearestIndex) {
            null -> points
            else -> if (toEnd) points.drop(idx.coerceIn(0, points.size)) else points.take((idx + 1).coerceIn(0, points.size))
        }
        val remainingSegments = splitRetraceSegments(remainingSlice)
        buildList {
            if (baseSegments.isNotEmpty()) {
                add(
                    MapRoute(
                        id = "sport-retrace-base",
                        segments = baseSegments,
                        color = config.baseRouteColor.copy(alpha = 0.65f),
                        widthDp = 5f,
                        zIndex = 1f,
                    ),
                )
            }
            if (remainingSegments.isNotEmpty()) {
                add(
                    MapRoute(
                        id = "sport-retrace-remaining",
                        segments = remainingSegments,
                        color = config.remainingRouteColor,
                        widthDp = 6f,
                        zIndex = 2f,
                    ),
                )
            }
        }
    }

    val initialCenter = freshFix?.coordinate ?: coordinates.firstOrNull() ?: MapCoordinate(0.0, 0.0)
    val controller = rememberAppMapController(
        MapCamera(center = initialCenter, zoom = config.initialZoom),
        adapterId = adapterId,
    )

    LaunchedEffect(freshFix?.coordinate, config.followDeviceCamera) {
        if (!config.followDeviceCamera) return@LaunchedEffect
        val fix = freshFix ?: return@LaunchedEffect
        controller.updateCamera(
            MapCameraUpdate(
                center = fix.coordinate,
                zoom = if (initiallyCentered) null else config.initialZoom,
            ),
            animate = initiallyCentered,
        )
        initiallyCentered = true
    }

    val resolvedStyle = mapStyle ?: MapStyleSpec.Standard(
        if (palette.isLight) MapAppearance.LIGHT else MapAppearance.DARK,
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(palette.background),
    ) {
        AppMap(
            modifier = Modifier
                .fillMaxSize()
                .hazeSource(haze),
            mapName = "sport-retrace",
            adapterId = adapterId,
            controller = controller,
            style = resolvedStyle,
            routes = routes,
            markers = extraMarkers,
        )

        com.robining.games.sportui.glass.GlassCircleButton(
            onClick = onClose,
            hazeState = haze,
            modifier = Modifier
                .align(Alignment.TopStart)
                .statusBarsPadding()
                .padding(16.dp)
                .size(44.dp),
        ) {
            Icon(Icons.Default.Close, contentDescription = labels.closeContentDescription, tint = palette.onSurface, modifier = Modifier.size(22.dp))
        }

        if (config.showArrivedBanner && arrived) {
            Text(
                text = labels.arrived,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 20.dp)
                    .glassSurface(CircleShape, hazeState = haze)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                color = config.arrivedColor,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp,
            )
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(16.dp)
                .fillMaxWidth()
                .glassSurface(RoundedCornerShape(24.dp), hazeState = haze, panel = true)
                .padding(12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (config.allowDirectionSwitch) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    RetraceDirectionButton(
                        label = labels.toStart,
                        color = config.toStartColor,
                        selected = !toEnd,
                        inactiveColor = palette.onSurfaceSecondary,
                    ) {
                        if (toEnd) {
                            arrived = false
                            toEnd = false
                        }
                    }
                    RetraceDirectionButton(
                        label = labels.toEnd,
                        color = config.toEndColor,
                        selected = toEnd,
                        inactiveColor = palette.onSurfaceSecondary,
                    ) {
                        if (!toEnd) {
                            arrived = false
                            toEnd = true
                        }
                    }
                }
            }
            if (freshFix == null) {
                Text(labels.waitingForLocation, color = palette.onSurfaceSecondary, fontSize = 12.sp)
                Spacer(Modifier.height(4.dp))
            }
            val distanceText = progress?.let {
                val (value, unit) = SportUnitFormatter.formatDistance(it.remainingMeters, config.distanceUnit)
                "$value $unit"
            } ?: "—"
            val speedText = speedMps?.let {
                val converted = SportUnitFormatter.convertSpeed(it * 3.6, config.speedUnit)
                String.format(Locale.getDefault(), "%.1f %s", converted, config.speedUnit.symbol)
            } ?: "—"

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                RetraceMetricColumn(labels.distanceLeft, distanceText, Modifier.weight(1f))
                RetraceMetricColumn(labels.eta, etaText, Modifier.weight(1f))
                RetraceMetricColumn(
                    labels.timeLeft,
                    remainingSeconds?.let(SportUnitFormatter::formatDuration) ?: "—",
                    Modifier.weight(1f),
                )
                RetraceMetricColumn(labels.speed, speedText, Modifier.weight(1f))
            }
        }
    }
}

private fun splitRetraceSegments(points: List<SportRetracePoint>): List<List<MapRoutePoint>> {
    if (points.isEmpty()) return emptyList()
    val segments = mutableListOf<MutableList<MapRoutePoint>>()
    points.forEach { pt ->
        if (segments.isEmpty() || pt.startsSegment) {
            segments.add(mutableListOf())
        }
        segments.last().add(MapRoutePoint(coordinate = pt.coordinate, recordedAtMillis = pt.timestampMillis))
    }
    return segments.filter { it.size > 1 }
}

@Composable
private fun RetraceDirectionButton(
    label: String,
    color: Color,
    selected: Boolean,
    inactiveColor: Color,
    onClick: () -> Unit,
) {
    TextButton(
        onClick = onClick,
        modifier = Modifier.semantics { this.selected = selected },
        colors = ButtonDefaults.textButtonColors(
            contentColor = if (selected) color else inactiveColor,
            containerColor = if (selected) color.copy(alpha = 0.15f) else Color.Transparent,
        ),
    ) {
        Text(if (selected) "●  " else "○  ", color = color.copy(alpha = if (selected) 1f else 0.6f))
        Text(label, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
    }
}

@Composable
private fun RetraceMetricColumn(title: String, value: String, modifier: Modifier) {
    val palette = LocalSportPalette.current
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(title, color = palette.onSurfaceSecondary, fontSize = 10.sp, maxLines = 1)
        Text(value, color = palette.onSurface, fontSize = 12.sp, maxLines = 1, fontWeight = FontWeight.SemiBold)
    }
}
