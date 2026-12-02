package com.robining.games.sportui.tracks

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddLocationAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.robining.games.map.AppMap
import com.robining.games.map.MapAppearance
import com.robining.games.map.MapCamera
import com.robining.games.map.MapCameraUpdate
import com.robining.games.map.MapCoordinate
import com.robining.games.map.MapEdgeInsets
import com.robining.games.map.MapMarker
import com.robining.games.map.MapRoute
import com.robining.games.map.MapRoutePoint
import com.robining.games.map.MapRouteStyle
import com.robining.games.map.MapStyleSpec
import com.robining.games.map.rememberAppMapController
import com.robining.games.sportui.glass.glassSurface
import com.robining.games.sportui.theme.LocalSportPalette
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.roundToInt

enum class SportReplayMode {
    PLAY,
    BROWSE,
    CHART,
}

enum class SportReplayChartMetric {
    SPEED,
    ALTITUDE,
    PRESSURE,
}

data class SportReplaySample(
    val coordinate: MapCoordinate,
    val timestampMillis: Long = 0L,
    val speedMetersPerSecond: Double? = null,
    val speedLabel: String = "--",
    val distanceLabel: String = "--",
    val altitudeLabel: String = "--",
    val durationLabel: String = "--",
    val altitudeMeters: Double? = null,
    val pressureKpa: Double? = null,
    val distanceMeters: Double = 0.0,
    val startsSegment: Boolean = false,
    val coordinateLabel: String = "",
    val timestampLabel: String = "",
)

data class SportTrackReplayConfig(
    val enabledModes: List<SportReplayMode> = listOf(
        SportReplayMode.PLAY,
        SportReplayMode.BROWSE,
        SportReplayMode.CHART,
    ),
    val initialMode: SportReplayMode = SportReplayMode.BROWSE,
    val speedMultipliers: List<Int> = listOf(1, 2, 4, 8),
    val chartMetrics: List<SportReplayChartMetric> = listOf(
        SportReplayChartMetric.SPEED,
        SportReplayChartMetric.ALTITUDE,
        SportReplayChartMetric.PRESSURE,
    ),
    val showLayerSwitcher: Boolean = true,
    val show3DToggle: Boolean = true,
    val showRouteStyleToggle: Boolean = true,
    val showGradientLegend: Boolean = true,
    val showSharePreviewToggle: Boolean = true,
    val dimPlayedSegmentInPlayMode: Boolean = true,
    val followCursorDuringPlayback: Boolean = false,
)

data class SportTrackReplayLabels(
    val speedUnit: String = "KM/H",
    val distanceUnit: String = "KM",
    val altitudeUnit: String = "M",
    val durationUnit: String = "TIME",
    val pressureUnit: String = "kPa",
    val standardLayer: String = "Standard",
    val satelliteLayer: String = "Satellite",
    val hybridLayer: String = "Hybrid",
    val noPoints: String = "No route points",
    val playMode: String = "Replay",
    val browseMode: String = "Browse",
    val chartMode: String = "Chart",
    val speedChartTitle: String = "Speed",
    val altitudeChartTitle: String = "Altitude",
    val pressureChartTitle: String = "Pressure",
    val addMarker: String = "Add Marker",
    val sharePreviewTitle: String = "Share Preview",
    val exitPreview: String = "Exit",
    val legendLow: String = "Low",
    val legendHigh: String = "High",
)

/**
 * Configurable multi-mode trajectory replay workstation supporting:
 * - Real-time timeline playback with configurable speed multipliers (1× / 2× / 4× / 8×)
 * - Point-by-point browser with long-press auto-repeat stepping and optional marker dropping
 * - Interactive synchronized Speed / Altitude / Pressure profile charts with touch scrubbing
 * - Layer switcher, 2D/3D pitch toggle, solid/gradient route styling with legend, and clean share preview HUD
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SportTrackReplayScreen(
    trackId: Long,
    samples: List<SportReplaySample>,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    title: String = "",
    adapterId: String? = null,
    baseMapStyle: MapStyleSpec? = null,
    routeColor: Color = Color(0xFF007AFF),
    playedRouteColor: Color = Color(0xFF8E8E93),
    config: SportTrackReplayConfig = SportTrackReplayConfig(),
    labels: SportTrackReplayLabels = com.robining.games.sportui.i18n.sportTrackReplayLabels(),
    extraMarkers: List<MapMarker> = emptyList(),
    markerForSample: ((SportReplaySample) -> MapMarker?)? = null,
    onAddMarkerAtSample: ((SportReplaySample) -> Unit)? = null,
    onShare: (() -> Unit)? = null,
) {
    val palette = LocalSportPalette.current
    val light = palette.isLight
    val modes = remember(config.enabledModes) {
        config.enabledModes.ifEmpty { listOf(SportReplayMode.BROWSE) }
    }
    var activeMode by rememberSaveable(trackId) {
        mutableStateOf(if (config.initialMode in modes) config.initialMode else modes.first())
    }
    var sampleIndex by rememberSaveable(trackId) { mutableIntStateOf(0) }
    var playbackFloatIndex by remember(trackId) { mutableFloatStateOf(0f) }
    var isPlaying by remember(trackId) { mutableStateOf(false) }
    var speedMultiplierIndex by rememberSaveable(trackId) { mutableIntStateOf(0) }
    var sharePreview by rememberSaveable(trackId) { mutableStateOf(false) }
    var pitch3d by rememberSaveable(trackId) { mutableStateOf(false) }
    var layerMode by rememberSaveable(trackId) { mutableIntStateOf(0) }
    var routeStyle by rememberSaveable(trackId) { mutableStateOf(MapRouteStyle.SOLID) }
    var showLayers by remember { mutableStateOf(false) }

    BackHandler {
        if (sharePreview) sharePreview = false else onClose()
    }

    val speedMultipliers = remember(config.speedMultipliers) {
        config.speedMultipliers.filter { it > 0 }.ifEmpty { listOf(1, 2, 4, 8) }
    }
    val currentMultiplier = speedMultipliers[speedMultiplierIndex % speedMultipliers.size]

    val timeline = remember(samples) {
        SportTrackGeometry.playbackTimeline(
            timestampsMillis = samples.map { it.timestampMillis },
            segmentStarts = samples.map { it.startsSegment },
        )
    }

    LaunchedEffect(isPlaying, activeMode, currentMultiplier, timeline) {
        if (!isPlaying || activeMode != SportReplayMode.PLAY || samples.size < 2) return@LaunchedEffect
        val totalSeconds = timeline.lastOrNull() ?: 0.0
        val useRealTimeline = totalSeconds > 0.0
        var elapsedSeconds = if (useRealTimeline) {
            timeline[sampleIndex.coerceIn(0, timeline.lastIndex)]
        } else {
            sampleIndex.toDouble()
        }
        if (sampleIndex >= samples.lastIndex) {
            elapsedSeconds = 0.0
            sampleIndex = 0
            playbackFloatIndex = 0f
        }
        var lastFrameNanos = 0L
        while (isActive && isPlaying) {
            withFrameNanos { frameNanos ->
                if (lastFrameNanos != 0L) {
                    val dt = ((frameNanos - lastFrameNanos) / 1_000_000_000.0).coerceIn(0.0, 0.25)
                    if (useRealTimeline) {
                        elapsedSeconds += dt * currentMultiplier
                        val nextFloat = SportTrackGeometry.playbackIndexAt(timeline, elapsedSeconds)
                        playbackFloatIndex = nextFloat
                        sampleIndex = nextFloat.roundToInt().coerceIn(0, samples.lastIndex)
                        if (elapsedSeconds >= totalSeconds) {
                            sampleIndex = samples.lastIndex
                            playbackFloatIndex = samples.lastIndex.toFloat()
                            isPlaying = false
                        }
                    } else {
                        elapsedSeconds += dt * currentMultiplier * 4.0
                        val nextFloat = elapsedSeconds.toFloat().coerceIn(0f, samples.lastIndex.toFloat())
                        playbackFloatIndex = nextFloat
                        sampleIndex = nextFloat.roundToInt().coerceIn(0, samples.lastIndex)
                        if (sampleIndex >= samples.lastIndex) {
                            isPlaying = false
                        }
                    }
                }
                lastFrameNanos = frameNanos
            }
        }
    }

    val currentIndex = sampleIndex.coerceIn(0, samples.lastIndex.coerceAtLeast(0))
    val currentSample = samples.getOrNull(currentIndex)
    val isSatellite = layerMode != 0
    val panelSurface = if (light && !isSatellite) Color.White else Color(0xFF242428)
    val panelTint = if (light && !isSatellite) Color.Black else Color.White
    val haze = remember { HazeState() }

    val routePoints = remember(samples) {
        samples.map {
            MapRoutePoint(
                coordinate = it.coordinate,
                recordedAtMillis = it.timestampMillis,
                speedMetersPerSecond = it.speedMetersPerSecond,
            )
        }
    }

    val routes = remember(
        routePoints,
        routeStyle,
        trackId,
        routeColor,
        playedRouteColor,
        activeMode,
        currentIndex,
        config.dimPlayedSegmentInPlayMode,
    ) {
        if (routePoints.size <= 1) {
            emptyList()
        } else if (activeMode == SportReplayMode.PLAY && config.dimPlayedSegmentInPlayMode && currentIndex in 1 until routePoints.lastIndex) {
            val played = routePoints.take(currentIndex + 1)
            val remaining = routePoints.drop(currentIndex)
            buildList {
                if (played.size > 1) {
                    add(
                        MapRoute.singleSegment(
                            id = "sport-replay-played-$trackId",
                            points = played,
                            color = playedRouteColor.copy(alpha = 0.7f),
                            style = MapRouteStyle.SOLID,
                            zIndex = 1f,
                        ),
                    )
                }
                if (remaining.size > 1) {
                    add(
                        MapRoute.singleSegment(
                            id = "sport-replay-remaining-$trackId",
                            points = remaining,
                            color = routeColor,
                            style = routeStyle,
                            zIndex = 2f,
                        ),
                    )
                }
            }
        } else {
            listOf(
                MapRoute.singleSegment(
                    id = "sport-replay-$trackId",
                    points = routePoints,
                    color = routeColor,
                    style = routeStyle,
                ),
            )
        }
    }

    val controller = rememberAppMapController(MapCamera(zoom = 14.0), adapterId = adapterId)
    LaunchedEffect(routePoints) {
        val coords = routePoints.map(MapRoutePoint::coordinate)
        if (coords.isNotEmpty()) {
            controller.fitBounds(
                points = coords,
                insets = MapEdgeInsets(top = 120.0, start = 64.0, bottom = 270.0, end = 64.0),
                animate = false,
            )
        }
    }

    LaunchedEffect(currentIndex, isPlaying, config.followCursorDuringPlayback) {
        if (isPlaying && config.followCursorDuringPlayback && currentSample != null) {
            controller.updateCamera(MapCameraUpdate(center = currentSample.coordinate), animate = false)
        }
    }

    val resolvedStyle = when (layerMode) {
        1 -> MapStyleSpec.Standard(MapAppearance.SATELLITE)
        2 -> MapStyleSpec.Standard(MapAppearance.HYBRID)
        else -> baseMapStyle ?: MapStyleSpec.Standard(if (light) MapAppearance.LIGHT else MapAppearance.DARK)
    }

    val markers = remember(currentSample, markerForSample, extraMarkers) {
        extraMarkers + listOfNotNull(currentSample?.let { markerForSample?.invoke(it) })
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(palette.background),
    ) {
        AppMap(
            modifier = Modifier
                .fillMaxSize()
                .hazeSource(haze),
            mapName = "sport-replay-$trackId",
            adapterId = adapterId,
            controller = controller,
            style = resolvedStyle,
            routes = routes,
            markers = markers,
        )

        if (sharePreview) {
            SharePreviewOverlay(
                title = title.ifBlank { labels.sharePreviewTitle },
                sample = currentSample,
                labels = labels,
                panelSurface = panelSurface,
                panelTint = panelTint,
                haze = haze,
                onShare = onShare,
                onExit = { sharePreview = false },
            )
        } else {
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ReplayIconButton(Icons.Default.Close, "Close", panelSurface, panelTint, haze, onClose)

                if (modes.size > 1) {
                    Row(
                        modifier = Modifier
                            .glassSurface(CircleShape, hazeState = haze, surfaceColor = panelSurface)
                            .padding(horizontal = 4.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        modes.forEach { mode ->
                            val selected = mode == activeMode
                            val label = when (mode) {
                                SportReplayMode.PLAY -> labels.playMode
                                SportReplayMode.BROWSE -> labels.browseMode
                                SportReplayMode.CHART -> labels.chartMode
                            }
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(if (selected) palette.accent else Color.Transparent)
                                    .clickable {
                                        if (mode != SportReplayMode.PLAY) isPlaying = false
                                        activeMode = mode
                                    }
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                            ) {
                                Text(
                                    text = label,
                                    color = if (selected) palette.onAccent else panelTint,
                                    fontSize = 12.sp,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    maxLines = 1,
                                )
                            }
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (config.showSharePreviewToggle) {
                        ReplayIconButton(Icons.Default.PhotoCamera, labels.sharePreviewTitle, panelSurface, panelTint, haze) {
                            isPlaying = false
                            sharePreview = true
                        }
                    }
                    if (onShare != null) {
                        ReplayIconButton(Icons.Default.Share, "Share", panelSurface, panelTint, haze, onShare)
                    }
                }
            }

            if (config.showGradientLegend && routeStyle != MapRouteStyle.SOLID) {
                GradientLegendPill(
                    style = routeStyle,
                    labels = labels,
                    panelSurface = panelSurface,
                    panelTint = panelTint,
                    haze = haze,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .statusBarsPadding()
                        .padding(start = 16.dp, top = 66.dp),
                )
            }

            Column(
                modifier = Modifier
                    .align(BiasAlignment(1f, -0.18f))
                    .padding(end = 16.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (config.showLayerSwitcher) {
                    Box {
                        ReplayIconButton(Icons.Default.Layers, "Layers", panelSurface, panelTint, haze) {
                            showLayers = true
                        }
                        com.robining.games.sportui.glass.GlassDropdownMenu(
                            expanded = showLayers,
                            onDismissRequest = { showLayers = false },
                            surfaceColor = panelSurface,
                        ) {
                            DropdownMenuItem(
                                text = { Text(labels.standardLayer, color = panelTint) },
                                onClick = { layerMode = 0; showLayers = false },
                            )
                            DropdownMenuItem(
                                text = { Text(labels.satelliteLayer, color = panelTint) },
                                onClick = { layerMode = 1; showLayers = false },
                            )
                            DropdownMenuItem(
                                text = { Text(labels.hybridLayer, color = panelTint) },
                                onClick = { layerMode = 2; showLayers = false },
                            )
                        }
                    }
                }
                ReplayIconButton(Icons.Default.MyLocation, "Center", panelSurface, panelTint, haze) {
                    currentSample?.let { controller.updateCamera(MapCameraUpdate(center = it.coordinate), animate = true) }
                }
                if (config.show3DToggle) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .glassSurface(CircleShape, hazeState = haze, surfaceColor = panelSurface)
                            .clickable {
                                pitch3d = !pitch3d
                                controller.updateCamera(MapCameraUpdate(pitch = if (pitch3d) 50.0 else 0.0), animate = true)
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(if (pitch3d) "2D" else "3D", color = panelTint, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    }
                }
                if (config.showRouteStyleToggle) {
                    ReplayIconButton(Icons.Default.Palette, "Route Style", panelSurface, panelTint, haze) {
                        routeStyle = when (routeStyle) {
                            MapRouteStyle.SOLID -> MapRouteStyle.SPEED_GRADIENT
                            MapRouteStyle.SPEED_GRADIENT -> MapRouteStyle.ALTITUDE_GRADIENT
                            MapRouteStyle.ALTITUDE_GRADIENT -> MapRouteStyle.SOLID
                        }
                    }
                }
            }

            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(start = 10.dp, end = 10.dp, bottom = 18.dp)
                    .glassSurface(RoundedCornerShape(26.dp), hazeState = haze, surfaceColor = panelSurface, panel = true)
                    .padding(horizontal = 12.dp, vertical = 12.dp),
            ) {
                if (currentSample == null) {
                    Text(labels.noPoints, color = panelTint, modifier = Modifier.padding(8.dp))
                } else {
                    when (activeMode) {
                        SportReplayMode.PLAY -> {
                            ReplayMetricsRow(currentSample, labels, panelTint)
                            Spacer(Modifier.height(6.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .clip(CircleShape)
                                        .background(palette.accent)
                                        .clickable { isPlaying = !isPlaying },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                                        contentDescription = if (isPlaying) "Pause" else "Play",
                                        tint = palette.onAccent,
                                        modifier = Modifier.size(22.dp),
                                    )
                                }
                                ReplayScrubberSlider(
                                    value = if (isPlaying) playbackFloatIndex else currentIndex.toFloat(),
                                    maxIndex = samples.lastIndex.coerceAtLeast(1),
                                    enabled = samples.size > 1,
                                    accent = palette.accent,
                                    tint = panelTint,
                                    modifier = Modifier.weight(1f),
                                ) { target ->
                                    isPlaying = false
                                    sampleIndex = target.roundToInt().coerceIn(0, samples.lastIndex)
                                    playbackFloatIndex = sampleIndex.toFloat()
                                }
                                Box(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(panelTint.copy(alpha = 0.12f))
                                        .clickable { speedMultiplierIndex = (speedMultiplierIndex + 1) % speedMultipliers.size }
                                        .padding(horizontal = 10.dp, vertical = 7.dp),
                                ) {
                                    Text("${currentMultiplier}×", color = panelTint, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }

                        SportReplayMode.BROWSE -> {
                            if (currentSample.coordinateLabel.isNotBlank() || currentSample.timestampLabel.isNotBlank() || onAddMarkerAtSample != null) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 4.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        if (currentSample.coordinateLabel.isNotBlank()) {
                                            Text(
                                                currentSample.coordinateLabel,
                                                color = panelTint,
                                                fontSize = 12.sp,
                                                fontWeight = FontWeight.Medium,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        }
                                        if (currentSample.timestampLabel.isNotBlank()) {
                                            Text(
                                                currentSample.timestampLabel,
                                                color = panelTint.copy(alpha = 0.65f),
                                                fontSize = 11.sp,
                                                maxLines = 1,
                                            )
                                        }
                                    }
                                    if (onAddMarkerAtSample != null) {
                                        Row(
                                            modifier = Modifier
                                                .clip(CircleShape)
                                                .background(palette.accent.copy(alpha = 0.16f))
                                                .clickable { onAddMarkerAtSample(currentSample) }
                                                .padding(horizontal = 10.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        ) {
                                            Icon(Icons.Default.AddLocationAlt, null, tint = palette.accent, modifier = Modifier.size(15.dp))
                                            Text(labels.addMarker, color = palette.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                        }
                                    }
                                }
                                Spacer(Modifier.height(4.dp))
                            }
                            ReplayMetricsRow(currentSample, labels, panelTint)
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                RepeatableStepButton("−", panelTint, currentIndex > 0) {
                                    sampleIndex = (sampleIndex - 1).coerceAtLeast(0)
                                    playbackFloatIndex = sampleIndex.toFloat()
                                }
                                ReplayScrubberSlider(
                                    value = currentIndex.toFloat(),
                                    maxIndex = samples.lastIndex.coerceAtLeast(1),
                                    enabled = samples.size > 1,
                                    accent = palette.accent,
                                    tint = panelTint,
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(horizontal = 8.dp),
                                ) { target ->
                                    sampleIndex = target.roundToInt().coerceIn(0, samples.lastIndex)
                                    playbackFloatIndex = sampleIndex.toFloat()
                                }
                                RepeatableStepButton("+", panelTint, currentIndex < samples.lastIndex) {
                                    sampleIndex = (sampleIndex + 1).coerceAtMost(samples.lastIndex)
                                    playbackFloatIndex = sampleIndex.toFloat()
                                }
                            }
                        }

                        SportReplayMode.CHART -> {
                            InteractiveReplayChartPanel(
                                samples = samples,
                                selectedIndex = currentIndex,
                                metrics = config.chartMetrics,
                                labels = labels,
                                tint = panelTint,
                                accent = palette.accent,
                                onSelectIndex = { idx ->
                                    sampleIndex = idx.coerceIn(0, samples.lastIndex)
                                    playbackFloatIndex = sampleIndex.toFloat()
                                },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReplayMetricsRow(
    sample: SportReplaySample,
    labels: SportTrackReplayLabels,
    tint: Color,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 78.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ReplayMetricCol(sample.speedLabel, labels.speedUnit, tint, Modifier.weight(1f))
        VerticalDivider(Modifier.height(48.dp), color = tint.copy(alpha = 0.16f))
        ReplayMetricCol(sample.distanceLabel, labels.distanceUnit, tint, Modifier.weight(1f))
        VerticalDivider(Modifier.height(48.dp), color = tint.copy(alpha = 0.16f))
        ReplayMetricCol(sample.altitudeLabel, labels.altitudeUnit, tint, Modifier.weight(1f))
        VerticalDivider(Modifier.height(48.dp), color = tint.copy(alpha = 0.16f))
        ReplayMetricCol(sample.durationLabel, labels.durationUnit, tint, Modifier.weight(1f))
    }
}

@Composable
private fun InteractiveReplayChartPanel(
    samples: List<SportReplaySample>,
    selectedIndex: Int,
    metrics: List<SportReplayChartMetric>,
    labels: SportTrackReplayLabels,
    tint: Color,
    accent: Color,
    onSelectIndex: (Int) -> Unit,
) {
    val activeMetrics = remember(samples, metrics) {
        metrics.filter { metric ->
            when (metric) {
                SportReplayChartMetric.SPEED -> samples.any { it.speedMetersPerSecond != null }
                SportReplayChartMetric.ALTITUDE -> samples.any { it.altitudeMeters != null }
                SportReplayChartMetric.PRESSURE -> samples.any { it.pressureKpa != null }
            }
        }.ifEmpty { listOf(SportReplayChartMetric.SPEED) }
    }
    var selectedMetric by remember(activeMetrics) { mutableStateOf(activeMetrics.first()) }
    val current = samples.getOrNull(selectedIndex)

    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                activeMetrics.forEach { metric ->
                    val isSelected = metric == selectedMetric
                    val metricLabel = when (metric) {
                        SportReplayChartMetric.SPEED -> labels.speedChartTitle
                        SportReplayChartMetric.ALTITUDE -> labels.altitudeChartTitle
                        SportReplayChartMetric.PRESSURE -> labels.pressureChartTitle
                    }
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(if (isSelected) accent else tint.copy(alpha = 0.10f))
                            .clickable { selectedMetric = metric }
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                    ) {
                        Text(
                            metricLabel,
                            color = if (isSelected) Color.White else tint,
                            fontSize = 12.sp,
                            fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                        )
                    }
                }
            }
            if (current != null) {
                val readout = when (selectedMetric) {
                    SportReplayChartMetric.SPEED -> "${current.speedLabel} ${labels.speedUnit}"
                    SportReplayChartMetric.ALTITUDE -> "${current.altitudeLabel} ${labels.altitudeUnit}"
                    SportReplayChartMetric.PRESSURE -> current.pressureKpa?.let {
                        String.format(Locale.US, "%.1f %s", it, labels.pressureUnit)
                    } ?: "--"
                }
                Text(readout, color = tint, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            }
        }
        Spacer(Modifier.height(8.dp))
        val seriesValues = remember(samples, selectedMetric) {
            samples.map { sample ->
                when (selectedMetric) {
                    SportReplayChartMetric.SPEED -> (sample.speedMetersPerSecond ?: 0.0).toFloat()
                    SportReplayChartMetric.ALTITUDE -> (sample.altitudeMeters ?: 0.0).toFloat()
                    SportReplayChartMetric.PRESSURE -> (sample.pressureKpa ?: 0.0).toFloat()
                }
            }
        }
        val lineColor = when (selectedMetric) {
            SportReplayChartMetric.SPEED -> Color(0xFFFF3B30)
            SportReplayChartMetric.ALTITUDE -> Color(0xFF34C759)
            SportReplayChartMetric.PRESSURE -> Color(0xFF007AFF)
        }
        val minVal = seriesValues.minOrNull() ?: 0f
        val maxVal = (seriesValues.maxOrNull() ?: 1f).coerceAtLeast(minVal + 1e-3f)
        val range = (maxVal - minVal).coerceAtLeast(1e-3f)

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(112.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(tint.copy(alpha = 0.06f))
                .pointerInput(samples.size) {
                    detectTapGestures { offset ->
                        if (samples.size > 1 && size.width > 0) {
                            val fraction = (offset.x / size.width).coerceIn(0f, 1f)
                            onSelectIndex((fraction * samples.lastIndex).roundToInt())
                        }
                    }
                }
                .pointerInput(samples.size) {
                    detectHorizontalDragGestures { change, _ ->
                        if (samples.size > 1 && size.width > 0) {
                            val fraction = (change.position.x / size.width).coerceIn(0f, 1f)
                            onSelectIndex((fraction * samples.lastIndex).roundToInt())
                        }
                    }
                },
        ) {
            Canvas(
                Modifier
                    .fillMaxSize()
                    .padding(horizontal = 10.dp, vertical = 12.dp),
            ) {
                if (seriesValues.size < 2) return@Canvas
                val path = Path()
                seriesValues.forEachIndexed { index, value ->
                    val x = size.width * index / seriesValues.lastIndex
                    val y = size.height * (1f - ((value - minVal) / range).coerceIn(0f, 1f))
                    if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                val area = Path().apply {
                    addPath(path)
                    lineTo(size.width, size.height)
                    lineTo(0f, size.height)
                    close()
                }
                drawPath(
                    path = area,
                    brush = Brush.verticalGradient(listOf(lineColor.copy(alpha = 0.32f), Color.Transparent)),
                )
                drawPath(
                    path = path,
                    color = lineColor,
                    style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round),
                )
                val safeIdx = selectedIndex.coerceIn(0, seriesValues.lastIndex)
                val cx = size.width * safeIdx / seriesValues.lastIndex
                val cy = size.height * (1f - ((seriesValues[safeIdx] - minVal) / range).coerceIn(0f, 1f))
                drawLine(
                    color = tint.copy(alpha = 0.45f),
                    start = Offset(cx, 0f),
                    end = Offset(cx, size.height),
                    strokeWidth = 1.dp.toPx(),
                )
                drawCircle(lineColor.copy(alpha = 0.25f), 7.dp.toPx(), Offset(cx, cy))
                drawCircle(lineColor, 3.5.dp.toPx(), Offset(cx, cy))
            }
        }
    }
}

@Composable
private fun GradientLegendPill(
    style: MapRouteStyle,
    labels: SportTrackReplayLabels,
    panelSurface: Color,
    panelTint: Color,
    haze: HazeState,
    modifier: Modifier = Modifier,
) {
    val gradient = if (style == MapRouteStyle.SPEED_GRADIENT) {
        listOf(Color(0xFF34C759), Color(0xFFFFCC00), Color(0xFFFF3B30))
    } else {
        listOf(Color(0xFF007AFF), Color(0xFF34C759), Color(0xFFFF9500))
    }
    Row(
        modifier = modifier
            .glassSurface(CircleShape, hazeState = haze, surfaceColor = panelSurface)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(labels.legendLow, color = panelTint.copy(alpha = 0.75f), fontSize = 11.sp)
        Box(
            modifier = Modifier
                .width(72.dp)
                .height(6.dp)
                .clip(CircleShape)
                .background(Brush.horizontalGradient(gradient)),
        )
        Text(labels.legendHigh, color = panelTint.copy(alpha = 0.75f), fontSize = 11.sp)
    }
}

@Composable
private fun SharePreviewOverlay(
    title: String,
    sample: SportReplaySample?,
    labels: SportTrackReplayLabels,
    panelSurface: Color,
    panelTint: Color,
    haze: HazeState,
    onShare: (() -> Unit)?,
    onExit: () -> Unit,
) {
    Box(Modifier.fillMaxSize()) {
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .glassSurface(CircleShape, hazeState = haze, surfaceColor = panelSurface)
                    .clickable(onClick = onExit)
                    .padding(horizontal = 14.dp, vertical = 9.dp),
            ) {
                Text(labels.exitPreview, color = panelTint, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
            if (onShare != null) {
                ReplayIconButton(Icons.Default.Share, "Share", panelSurface, panelTint, haze, onShare)
            }
        }
        if (sample != null) {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(16.dp)
                    .glassSurface(RoundedCornerShape(24.dp), hazeState = haze, surfaceColor = panelSurface, panel = true)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
            ) {
                if (title.isNotBlank()) {
                    Text(title, color = panelTint, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    Spacer(Modifier.height(6.dp))
                }
                ReplayMetricsRow(sample, labels, panelTint)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ReplayScrubberSlider(
    value: Float,
    maxIndex: Int,
    enabled: Boolean,
    accent: Color,
    tint: Color,
    modifier: Modifier = Modifier,
    onValueChange: (Float) -> Unit,
) {
    Slider(
        value = value.coerceIn(0f, maxIndex.toFloat()),
        onValueChange = onValueChange,
        valueRange = 0f..maxIndex.toFloat(),
        enabled = enabled,
        modifier = modifier,
        thumb = {
            Box(
                Modifier
                    .size(width = 32.dp, height = 20.dp)
                    .shadow(4.dp, CircleShape)
                    .background(Color.White, CircleShape)
                    .border(0.5.dp, Color.Black.copy(alpha = 0.08f), CircleShape),
            )
        },
        track = { sliderState ->
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(CircleShape)
                    .background(tint.copy(alpha = 0.18f)),
            ) {
                val fraction = sliderState.value / maxIndex.coerceAtLeast(1)
                Box(
                    Modifier
                        .fillMaxWidth(fraction.coerceIn(0f, 1f))
                        .height(6.dp)
                        .background(accent),
                )
            }
        },
        colors = SliderDefaults.colors(
            thumbColor = Color.White,
            activeTrackColor = accent,
            inactiveTrackColor = tint.copy(alpha = 0.17f),
        ),
    )
}

@Composable
private fun ReplayIconButton(
    icon: ImageVector,
    description: String,
    surface: Color,
    tint: Color,
    haze: HazeState,
    onClick: () -> Unit,
) {
    Box(
        modifier = Modifier
            .size(44.dp)
            .glassSurface(CircleShape, hazeState = haze, surfaceColor = surface)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = description, modifier = Modifier.size(22.dp), tint = tint)
    }
}

@Composable
private fun ReplayMetricCol(value: String, unit: String, tint: Color, modifier: Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, color = tint, fontSize = 19.sp, fontWeight = FontWeight.Black, maxLines = 1)
        Spacer(Modifier.height(4.dp))
        Text(unit.uppercase(Locale.getDefault()), color = tint.copy(alpha = 0.65f), fontSize = 11.sp, maxLines = 1)
    }
}

@Composable
private fun RepeatableStepButton(symbol: String, tint: Color, enabled: Boolean, onStep: () -> Unit) {
    val scope = rememberCoroutineScope()
    Box(
        modifier = Modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(tint.copy(alpha = 0.1f))
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectTapGestures(
                    onPress = {
                        onStep()
                        val job = scope.launch {
                            delay(350)
                            while (isActive) {
                                onStep()
                                delay(75)
                            }
                        }
                        tryAwaitRelease()
                        job.cancel()
                    },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(symbol, color = tint.copy(alpha = if (enabled) 1f else 0.35f), fontSize = 20.sp)
    }
}
