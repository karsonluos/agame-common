package com.robining.games.sportui.map

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import com.robining.games.map.AppMap
import com.robining.games.map.AppMapController
import com.robining.games.map.MapAttributionPlacement
import com.robining.games.map.MapCamera
import com.robining.games.map.MapCameraUpdate
import com.robining.games.map.MapCoordinate
import com.robining.games.map.MapMarker
import com.robining.games.map.MapPolygon
import com.robining.games.map.MapRoute
import com.robining.games.map.MapStyleSpec
import com.robining.games.map.rememberAppMapController
import com.robining.games.sportui.R
import com.robining.games.sportui.glass.LocalSportPopupAnchorBounds
import com.robining.games.sportui.glass.mapGlassSurface
import com.robining.games.sportui.glass.mapHeaderActionGlass
import com.robining.games.sportui.glass.mapStatusBarGlass
import com.robining.games.sportui.dialog.SportGlassPopupMenu
import com.robining.games.sportui.dialog.SportPopupAction
import com.robining.games.sportui.theme.LocalSportPalette
import com.robining.games.sportui.tracks.SportRecordActionLabels
import com.robining.games.sportui.tracks.SportTrackMarkers
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import kotlinx.coroutines.isActive
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

enum class SportMapFollowMode {
    FREE,
    CENTER,
    HEADING_UP,
}

data class SportMapMetric(
    val title: String,
    val value: String,
    val unit: String = "",
)

data class SportMapUiState(
    val currentCoordinate: MapCoordinate? = null,
    val headingDegrees: Float = 0f,
    val headingAvailable: Boolean = false,
    val accuracyMeters: Float? = null,
    val headingLabel: String = "---",
    val isRecording: Boolean = false,
    val isPaused: Boolean = false,
    val metrics: List<SportMapMetric> = emptyList(),
    val coordinateLabel: String = "---",
    val sunTimesLabel: String? = null,
)

/**
 * Full-screen composable map module with liquid-glass telemetry header, floating mini compass,
 * right-side glass controls (layer / center / 2D-3D / heading-up), and built-in recording sheet.
 */
@Composable
fun SportMapScreen(
    state: SportMapUiState,
    style: MapStyleSpec,
    modifier: Modifier = Modifier,
    adapterId: String? = null,
    mapName: String = "sport-map",
    controller: AppMapController = rememberAppMapController(MapCamera(zoom = 16.0), adapterId = adapterId),
    routes: List<MapRoute> = emptyList(),
    markers: List<MapMarker> = emptyList(),
    polygons: List<MapPolygon> = emptyList(),
    showUserLocationPuck: Boolean = true,
    showRouteEndpoints: Boolean = true,
    trafficEnabled: Boolean = false,
    is3D: Boolean? = null,
    onIs3DChange: ((Boolean) -> Unit)? = null,
    followMode: SportMapFollowMode? = null,
    onFollowModeChange: ((SportMapFollowMode) -> Unit)? = null,
    attributionPlacement: MapAttributionPlacement? = null,
    hazeState: HazeState? = remember { HazeState() },
    lightMap: Boolean = LocalSportPalette.current.isLight,
    bottomStatusPadding: Dp = 104.dp,
    startLabel: String = androidx.compose.ui.res.stringResource(com.robining.games.sportui.R.string.sportui_start),
    stopLabel: String = androidx.compose.ui.res.stringResource(com.robining.games.sportui.R.string.sportui_stop),
    resumeLabel: String = androidx.compose.ui.res.stringResource(com.robining.games.sportui.R.string.sportui_resume),
    recordSheetLabels: SportRecordActionLabels = com.robining.games.sportui.i18n.sportRecordActionLabels(),
    onStartRecording: () -> Unit = {},
    onPauseRecording: () -> Unit = {},
    onResumeRecording: () -> Unit = {},
    onStopRecording: () -> Unit = {},
    onOpenTracks: (() -> Unit)? = null,
    onOpenSettings: (() -> Unit)? = null,
    onLayerClick: (() -> Unit)? = null,
    layerPopup: (@Composable BoxScope.() -> Unit)? = null,
    onToggleTraffic: (() -> Unit)? = null,
    extraRightButton: (@Composable () -> Unit)? = null,
    showTelemetryHeader: Boolean = true,
    showMiniCompass: Boolean = true,
    showBottomStatus: Boolean = true,
    autoCenterInitialFix: Boolean = true,
    rightControlsAlignment: Alignment = Alignment.CenterEnd,
    onMapClick: ((MapCoordinate) -> Boolean)? = null,
    onMapLongClick: ((MapCoordinate) -> Unit)? = null,
    onMarkerClick: ((String) -> Unit)? = null,
    onMarkerDragEnd: ((String, MapCoordinate) -> Unit)? = null,
    overlayContent: (@Composable BoxScope.() -> Unit)? = null,
) {
    val palette = LocalSportPalette.current
    val isLight = lightMap
    val contentColor = if (isLight) Color(0xFF151519) else Color.White
    val labelColor = if (isLight) Color(0xFF626267) else Color(0xFFC2CDDB)

    var showRecordSheet by remember { mutableStateOf(false) }
    var recordButtonBounds by remember { mutableStateOf<IntRect?>(null) }
    var layerButtonBounds by remember { mutableStateOf<IntRect?>(null) }
    var internalIs3D by rememberSaveable { mutableStateOf(false) }
    var internalFollowMode by rememberSaveable { mutableStateOf(SportMapFollowMode.FREE) }
    val currentIs3D = is3D ?: internalIs3D
    val currentFollowMode = followMode ?: internalFollowMode
    val updateIs3D: (Boolean) -> Unit = { next ->
        internalIs3D = next
        onIs3DChange?.invoke(next)
    }
    val updateFollowMode: (SportMapFollowMode) -> Unit = { next ->
        internalFollowMode = next
        onFollowModeChange?.invoke(next)
    }
    var hasInitializedCamera by remember { mutableStateOf(!autoCenterInitialFix) }
    val isFollowHeading = currentFollowMode == SportMapFollowMode.HEADING_UP

    LaunchedEffect(state.currentCoordinate, currentFollowMode, currentIs3D, state.headingAvailable) {
        val point = state.currentCoordinate ?: return@LaunchedEffect
        if (currentFollowMode == SportMapFollowMode.FREE && hasInitializedCamera) return@LaunchedEffect
        if (isFollowHeading && state.headingAvailable) return@LaunchedEffect
        hasInitializedCamera = true
        controller.updateCamera(
            MapCameraUpdate(
                center = point,
                pitch = if (currentIs3D) 50.0 else 0.0,
                bearing = controller.bearing,
            ),
        )
    }

    val latestCoord by rememberUpdatedState(state.currentCoordinate)
    val latestHeading by rememberUpdatedState(state.headingDegrees.toDouble())
    LaunchedEffect(currentFollowMode, state.headingAvailable, currentIs3D) {
        if (!isFollowHeading || !state.headingAvailable) return@LaunchedEffect
        var bearing = controller.bearing
        var lastFrame = 0L
        var lastPoint: MapCoordinate? = null
        while (isActive) {
            withFrameNanos { frame ->
                val dt = if (lastFrame == 0L) 0.016 else {
                    ((frame - lastFrame) / 1_000_000_000.0).coerceIn(0.001, 0.1)
                }
                lastFrame = frame
                val point = latestCoord ?: return@withFrameNanos
                val next = smoothHeadingBearing(bearing, latestHeading, dt)
                if (next != bearing || point != lastPoint) {
                    bearing = next
                    lastPoint = point
                    hasInitializedCamera = true
                    controller.updateCamera(
                        MapCameraUpdate(
                            center = point,
                            pitch = if (currentIs3D) 50.0 else 0.0,
                            bearing = bearing,
                        ),
                    )
                }
            }
        }
    }

    DisposableEffect(controller) {
        controller.setOnUserCameraMoved { updateFollowMode(SportMapFollowMode.FREE) }
        onDispose { controller.setOnUserCameraMoved(null) }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(palette.background),
    ) {
        val context = LocalContext.current
        val cameraBearing = controller.bearing
        val hasCustomPuck = remember(markers) {
            markers.any { it.id == "puck" || it.id == SportLocationPuck.ID_PUCK }
        }
        val allMarkers = remember(
            context,
            showUserLocationPuck,
            showRouteEndpoints,
            hasCustomPuck,
            routes,
            state.isRecording,
            state.currentCoordinate,
            state.headingDegrees,
            state.headingAvailable,
            state.accuracyMeters,
            cameraBearing,
            currentIs3D,
            markers,
        ) {
            buildList {
                if (showRouteEndpoints && routes.isNotEmpty()) {
                    val hasCustomEndpoints = markers.any {
                        it.id.contains("start", ignoreCase = true) || it.id == SportTrackMarkers.ID_START
                    }
                    if (!hasCustomEndpoints) {
                        routes.forEach { r ->
                            val pts = r.segments.flatten().map { it.coordinate }
                            if (pts.isNotEmpty()) {
                                addAll(
                                    SportTrackMarkers.routeEndpoints(
                                        context = context,
                                        coordinates = pts,
                                        includeEnd = !state.isRecording,
                                        idPrefix = "sportui-route-${r.id}",
                                        zIndex = 1.5f,
                                    ),
                                )
                            }
                        }
                    }
                }
                val coord = state.currentCoordinate
                if (showUserLocationPuck && !hasCustomPuck && coord != null) {
                    addAll(
                        SportLocationPuck.markers(
                            context = context,
                            coordinate = coord,
                            headingDegrees = state.headingDegrees.toDouble(),
                            headingAvailable = state.headingAvailable,
                            cameraBearing = cameraBearing,
                            accuracyMeters = state.accuracyMeters,
                            pitchDegrees = if (currentIs3D) 50.0 else 0.0,
                        ),
                    )
                }
                addAll(markers)
            }
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(if (hazeState != null) Modifier.hazeSource(hazeState) else Modifier),
        ) {
            AppMap(
                modifier = Modifier.fillMaxSize(),
                mapName = mapName,
                adapterId = adapterId,
                controller = controller,
                style = style,
                routes = routes,
                markers = allMarkers,
                polygons = polygons,
                trafficEnabled = trafficEnabled,
                attributionPlacement = attributionPlacement,
                onMapClick = onMapClick,
                onMapLongClick = onMapLongClick,
                onMarkerClick = onMarkerClick,
                onMarkerDragEnd = onMarkerDragEnd,
            )
        }

        val topInset = WindowInsets.safeDrawing.asPaddingValues().calculateTopPadding()
        var headerHeight by remember { mutableIntStateOf(0) }
        val headerHeightDp = with(LocalDensity.current) { headerHeight.toDp() }
        val panelTop = topInset + 4.dp

        if (showTelemetryHeader && topInset > 0.dp) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(topInset + 18.dp)
                    .align(Alignment.TopCenter)
                    .mapStatusBarGlass(hazeState, isLight),
            )
        }

        if (showTelemetryHeader) Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .padding(top = panelTop)
                .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
                .padding(horizontal = 13.dp)
                .onSizeChanged { headerHeight = it.height }
                .mapGlassSurface(RoundedCornerShape(28.dp), hazeState, isLight, panel = true)
                .padding(start = 10.dp, end = 10.dp, top = 10.dp, bottom = 18.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val recordColor = when {
                    state.isPaused -> palette.warning
                    state.isRecording -> palette.danger
                    else -> contentColor
                }
                val pillLabel = when {
                    state.isPaused -> resumeLabel
                    state.isRecording -> stopLabel
                    else -> startLabel
                }
                Row(
                    modifier = Modifier
                        .onGloballyPositioned { coords ->
                            val pos = coords.positionInWindow()
                            recordButtonBounds = IntRect(
                                left = pos.x.toInt(),
                                top = pos.y.toInt(),
                                right = pos.x.toInt() + coords.size.width,
                                bottom = pos.y.toInt() + coords.size.height,
                            )
                        }
                        .heightIn(min = 48.dp)
                        .mapGlassSurface(CircleShape, null, isLight)
                        .clickable {
                            if (state.isRecording) showRecordSheet = true else onStartRecording()
                        }
                        .padding(horizontal = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(
                        imageVector = if (state.isRecording && !state.isPaused) Icons.Default.Stop else Icons.Default.PlayArrow,
                        contentDescription = pillLabel,
                        tint = recordColor,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(pillLabel, color = recordColor, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                }

                if (onOpenTracks != null || onOpenSettings != null) {
                    Row(
                        modifier = Modifier
                            .mapHeaderActionGlass(isLight)
                            .padding(horizontal = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (onOpenTracks != null) {
                            MapHeaderButton(isLight, onOpenTracks) {
                                Icon(Icons.Default.History, contentDescription = "Tracks", tint = contentColor, modifier = Modifier.size(22.dp))
                            }
                        }
                        if (onOpenTracks != null && onOpenSettings != null) {
                            Box(
                                Modifier
                                    .size(width = 1.dp, height = 20.dp)
                                    .background(contentColor.copy(alpha = 0.16f)),
                            )
                        }
                        if (onOpenSettings != null) {
                            MapHeaderButton(isLight, onOpenSettings) {
                                Icon(Icons.Default.Settings, contentDescription = "Settings", tint = contentColor, modifier = Modifier.size(22.dp))
                            }
                        }
                    }
                }
            }

            if (state.metrics.isNotEmpty()) {
                Spacer(Modifier.height(18.dp))
                Row(Modifier.fillMaxWidth()) {
                    state.metrics.forEach { metric ->
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(horizontal = 2.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = metric.title,
                                color = labelColor,
                                fontSize = 11.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center,
                            )
                            Text(
                                text = buildAnnotatedString {
                                    append(metric.value)
                                    if (metric.unit.isNotEmpty() && metric.value != "—") {
                                        withStyle(SpanStyle(color = labelColor, fontSize = 0.55.em)) {
                                            append(" ")
                                            append(metric.unit)
                                        }
                                    }
                                },
                                color = contentColor,
                                fontSize = 20.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center,
                            )
                        }
                    }
                }
            }
        }

        // Bottom coordinates & sunrise/sunset bar
        if (showBottomStatus) Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(
                    start = 12.dp,
                    end = 12.dp,
                    bottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding() + bottomStatusPadding,
                ),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val statusColor = if (isLight) Color(0xFF1C1C1E) else Color.White
            Text("◎ ${state.coordinateLabel}", color = statusColor, fontSize = 10.sp, maxLines = 1)
            if (!state.sunTimesLabel.isNullOrBlank()) {
                Text(state.sunTimesLabel, color = statusColor, fontSize = 10.sp, maxLines = 1)
            }
        }

        // Top-left floating mini compass
        val miniCompassTop = panelTop + headerHeightDp + 14.dp
        if (showMiniCompass) Box(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = 16.dp, top = miniCompassTop)
                .size(62.dp)
                .mapGlassSurface(CircleShape, hazeState, isLight)
                .clickable {
                    updateFollowMode(SportMapFollowMode.CENTER)
                    state.currentCoordinate?.let { pt ->
                        controller.updateCamera(
                            MapCameraUpdate(center = pt, pitch = if (currentIs3D) 50.0 else 0.0, bearing = 0.0),
                        )
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            val tickNormalColor = if (isLight) Color(0xFF1C1C1E).copy(alpha = 0.6f) else Color.White.copy(alpha = 0.7f)
            Canvas(Modifier.fillMaxSize()) {
                val cx = size.width / 2f
                val cy = size.height / 2f
                val radius = size.minDimension / 2f - 4.dp.toPx()
                for (i in 0 until 360 step 30) {
                    val rad = Math.toRadians((i - state.headingDegrees - 90).toDouble())
                    val tickLen = if (i % 90 == 0) 5.dp.toPx() else 3.dp.toPx()
                    drawLine(
                        color = if (i == 0) palette.danger else tickNormalColor,
                        start = Offset(cx + (radius - tickLen) * cos(rad).toFloat(), cy + (radius - tickLen) * sin(rad).toFloat()),
                        end = Offset(cx + radius * cos(rad).toFloat(), cy + radius * sin(rad).toFloat()),
                        strokeWidth = 1.5.dp.toPx(),
                    )
                }
            }
            Text(
                text = if (state.headingAvailable) state.headingLabel else "---",
                color = contentColor,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
            )
        }

        // Right-side floating glass controls
        SportMapRightControls(
            lightMap = isLight,
            hazeState = hazeState,
            is3D = currentIs3D,
            followMode = currentFollowMode,
            onLayerClick = onLayerClick,
            layerPopup = null,
            onLayerButtonBounds = { layerButtonBounds = it },
            onLocateClick = {
                val next = when (currentFollowMode) {
                    SportMapFollowMode.FREE -> SportMapFollowMode.CENTER
                    SportMapFollowMode.CENTER -> SportMapFollowMode.HEADING_UP
                    SportMapFollowMode.HEADING_UP -> SportMapFollowMode.FREE
                }
                updateFollowMode(next)
                val targetBearing = if (next == SportMapFollowMode.HEADING_UP && state.headingAvailable) {
                    state.headingDegrees.toDouble()
                } else {
                    0.0
                }
                controller.updateCamera(
                    MapCameraUpdate(
                        center = if (next != SportMapFollowMode.FREE) state.currentCoordinate else null,
                        pitch = if (currentIs3D) 50.0 else 0.0,
                        bearing = targetBearing,
                    ),
                )
            },
            onToggle3D = {
                val next3D = !currentIs3D
                updateIs3D(next3D)
                controller.updateCamera(
                    MapCameraUpdate(pitch = if (next3D) 50.0 else 0.0, bearing = controller.bearing),
                )
            },
            extraButton = extraRightButton ?: if (onToggleTraffic != null) {
                {
                    SportMapControlGlassButton(isLight, hazeState, onClick = onToggleTraffic) {
                        Icon(
                            imageVector = Icons.Default.DirectionsCar,
                            contentDescription = "Traffic",
                            tint = if (trafficEnabled) palette.danger else contentColor,
                            modifier = Modifier.size(23.dp),
                        )
                    }
                }
            } else {
                null
            },
            modifier = Modifier
                .align(rightControlsAlignment)
                .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
                .padding(end = 16.dp),
        )

        overlayContent?.invoke(this)

        if (layerPopup != null) {
            CompositionLocalProvider(LocalSportPopupAnchorBounds provides layerButtonBounds) {
                layerPopup.invoke(this)
            }
        }

        SportGlassPopupMenu(
            expanded = showRecordSheet && state.isRecording,
            onDismissRequest = { showRecordSheet = false },
            hazeState = hazeState,
            inWindowOverlay = true,
            anchorBounds = recordButtonBounds,
            alignEnd = false,
            surfaceColor = if (isLight) Color(0xFFFFFCF5) else Color(0xFF23252A),
            items = listOf(
                SportPopupAction(
                    id = if (state.isPaused) "resume" else "pause",
                    title = if (state.isPaused) recordSheetLabels.resume else recordSheetLabels.pause,
                    icon = if (state.isPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
                    onClick = if (state.isPaused) onResumeRecording else onPauseRecording,
                ),
                SportPopupAction(
                    id = "stop",
                    title = recordSheetLabels.stop,
                    icon = Icons.Default.Stop,
                    destructive = true,
                    onClick = onStopRecording,
                ),
            ),
        )
    }
}

/**
 * Reusable right-side floating glass map control stack (Layer / Locate / 2D-3D + optional 4th button).
 * Shared between live map and fullscreen track replay screens.
 */
@Composable
fun SportMapRightControls(
    lightMap: Boolean,
    hazeState: HazeState?,
    is3D: Boolean,
    followMode: SportMapFollowMode = SportMapFollowMode.FREE,
    onLayerClick: (() -> Unit)? = null,
    layerPopup: (@Composable BoxScope.() -> Unit)? = null,
    onLocateClick: () -> Unit,
    onToggle3D: () -> Unit,
    extraButton: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier,
    onLayerButtonBounds: ((IntRect) -> Unit)? = null,
) {
    val palette = LocalSportPalette.current
    val contentColor = if (lightMap) Color(0xFF151519) else Color.White
    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        if (onLayerClick != null) {
            Box(
                modifier = if (onLayerButtonBounds != null) {
                    Modifier.onGloballyPositioned { coords ->
                        val pos = coords.positionInWindow()
                        onLayerButtonBounds(
                            IntRect(
                                left = pos.x.toInt(),
                                top = pos.y.toInt(),
                                right = pos.x.toInt() + coords.size.width,
                                bottom = pos.y.toInt() + coords.size.height,
                            ),
                        )
                    }
                } else {
                    Modifier
                },
            ) {
                SportMapControlGlassButton(lightMap, hazeState, onLayerClick) {
                    Icon(Icons.Default.Layers, contentDescription = "Layers", tint = contentColor, modifier = Modifier.size(23.dp))
                }
                layerPopup?.invoke(this)
            }
        }
        SportMapControlGlassButton(lightMap, hazeState, onClick = onLocateClick) {
            val (locateIconRes, locateTint) = when (followMode) {
                SportMapFollowMode.FREE -> R.drawable.sportui_ic_location to contentColor
                SportMapFollowMode.CENTER -> R.drawable.sportui_ic_location_fill to palette.accent
                SportMapFollowMode.HEADING_UP -> R.drawable.sportui_ic_location_north_line_fill to palette.accent
            }
            Icon(
                painter = painterResource(locateIconRes),
                contentDescription = "Locate",
                tint = locateTint,
                modifier = Modifier.size(23.dp),
            )
        }
        SportMapControlGlassButton(lightMap, hazeState, onClick = onToggle3D) {
            Text(if (is3D) "2D" else "3D", color = contentColor, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        }
        extraButton?.invoke()
    }
}

@Composable
private fun MapHeaderButton(light: Boolean, onClick: () -> Unit, content: @Composable BoxScope.() -> Unit) {
    Box(Modifier.size(48.dp).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .mapHeaderActionGlass(light, button = true),
            contentAlignment = Alignment.Center,
            content = content,
        )
    }
}

@Composable
fun SportMapControlGlassButton(
    light: Boolean,
    hazeState: HazeState?,
    onClick: () -> Unit,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        modifier = Modifier
            .size(48.dp)
            .mapGlassSurface(CircleShape, hazeState, light)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
        content = content,
    )
}

internal fun smoothHeadingBearing(current: Double, target: Double, dtSeconds: Double): Double {
    val normCurrent = ((current % 360.0) + 360.0) % 360.0
    val normTarget = ((target % 360.0) + 360.0) % 360.0
    val delta = (((normTarget - normCurrent + 540.0) % 360.0) + 360.0) % 360.0 - 180.0
    if (abs(delta) < 0.05) return normCurrent
    val step = delta * (1.0 - exp(-dtSeconds / 0.25))
    return ((normCurrent + step) % 360.0 + 360.0) % 360.0
}
