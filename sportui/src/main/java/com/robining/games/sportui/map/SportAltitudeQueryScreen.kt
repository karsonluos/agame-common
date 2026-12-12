package com.robining.games.sportui.map

import com.robining.games.sportui.glass.GlassScene
import com.robining.games.sportui.glass.glassAppearance
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.robining.games.map.AppMap
import com.robining.games.map.MapAppearance
import com.robining.games.map.MapCamera
import com.robining.games.map.MapCameraUpdate
import com.robining.games.map.MapCoordinate
import com.robining.games.map.MapMarker
import com.robining.games.map.MapStyleSpec
import com.robining.games.map.rememberAppMapController
import com.robining.games.sportui.format.SportAltitudeUnit
import com.robining.games.sportui.format.SportCoordinateFormat
import com.robining.games.sportui.format.SportUnitFormatter
import com.robining.games.sportui.glass.mapGlassSurface
import com.robining.games.sportui.theme.LocalSportPalette
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import com.robining.games.sportcore.AltitudeQueryController
import com.robining.games.sportcore.AltitudeSource
import com.robining.games.sportui.dialog.SportGlassDialog
import kotlinx.coroutines.Job
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

data class SportAltitudeQueryConfig(
    val altitudeUnit: SportAltitudeUnit = SportAltitudeUnit.METERS,
    val coordinateFormat: SportCoordinateFormat = SportCoordinateFormat.DMS,
    val enableMapPick: Boolean = true,
    val enableCoordinateInput: Boolean = true,
    val enableCurrentLocation: Boolean = true,
    val autoQueryCurrentLocationOnStart: Boolean = true,
    val showUpgradeMenuItem: Boolean = false,
    val minZoom: Double = 13.5,
    val focusZoom: Double = 15.5,
)

data class SportAltitudeQueryLabels(
    val title: String = "Altitude Query",
    val altitudeLabel: String = "Elevation",
    val backContentDescription: String = "Back",
    val moreContentDescription: String = "More",
    val cancel: String = "Cancel",
    val sourceMapPick: String = "Pick on Map",
    val sourceInput: String = "Input Coordinates",
    val sourceCurrent: String = "Current Location",
    val upgradeAction: String = "Upgrade",
    val pickHint: String = "Tap anywhere on the map to query elevation",
    val initialHint: String = "Choose a location to query elevation",
    val loadingText: String = "Querying elevation...",
    val failedText: String = "Elevation query failed",
    val locatingText: String = "Waiting for current location...",
    val aboveSeaLevel: String = "Above sea level",
    val belowSeaLevel: String = "Below sea level",
    val latitudeLabel: String = "Latitude (-90 to 90)",
    val longitudeLabel: String = "Longitude (-180 to 180)",
    val invalidCoordinates: String = "Please enter valid latitude and longitude",
    val queryAction: String = "Query",
    val quotaExceededMessage: String = "Upgrade to Premium for unlimited elevation queries.",
)

/**
 * Configurable elevation lookup screen with map tap picking, manual coordinate input,
 * current-location auto-query, and pluggable elevation provider callback.
 */
@Composable
fun SportAltitudeQueryScreen(
    currentLocation: MapCoordinate?,
    onQueryAltitude: suspend (MapCoordinate) -> Double?,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    adapterId: String? = null,
    mapStyle: MapStyleSpec? = null,
    lightMap: Boolean = LocalSportPalette.current.isLight,
    config: SportAltitudeQueryConfig = SportAltitudeQueryConfig(),
    labels: SportAltitudeQueryLabels = com.robining.games.sportui.i18n.sportAltitudeQueryLabels(),
    canQuery: () -> Boolean = { true },
    onQuotaExceeded: (() -> Unit)? = null,
    onUpgradeClick: (() -> Unit)? = null,
    markerForPoint: ((MapCoordinate) -> MapMarker?)? = null,
    initialPoint: MapCoordinate? = null,
    initialAltitudeMeters: Double? = null,
    quickAction: Boolean = false,
    onAltitudeResolved: ((MapCoordinate, Double) -> Unit)? = null,
) {
    val palette = LocalSportPalette.current
    val haze = remember { HazeState() }
    val scope = rememberCoroutineScope()
    val queries = remember { AltitudeQueryController() }

    var selectedPoint by remember { mutableStateOf(initialPoint) }
    var selectedSource by remember { mutableStateOf<String?>(null) }
    var altitudeMeters by remember {
        mutableStateOf(initialAltitudeMeters?.takeIf { it.isFinite() })
    }
    var loading by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var pickMode by remember { mutableStateOf(false) }
    var showTools by remember { mutableStateOf(false) }
    var showCoordinateInput by remember { mutableStateOf(false) }
    var limitOpen by remember { mutableStateOf(false) }
    var job by remember { mutableStateOf<Job?>(null) }
    var autoLoaded by remember { mutableStateOf(false) }

    fun startManualSelection() {
        autoLoaded = true
        job?.cancel()
        queries.invalidate()
        if (loading) statusMessage = null
        loading = false
    }

    BackHandler {
        if (pickMode) pickMode = false else onBack()
    }

    val controller = rememberAppMapController(
        MapCamera(
            center = initialPoint ?: currentLocation ?: MapCoordinate(30.0, 0.0),
            zoom = if (initialPoint != null) config.focusZoom else config.minZoom,
        ),
        adapterId = adapterId,
    )

    fun showLimit(source: AltitudeSource) {
        startManualSelection()
        statusMessage = labels.quotaExceededMessage
        if (source.promptOnLimit) {
            if (onQuotaExceeded != null) onQuotaExceeded()
            else limitOpen = onUpgradeClick != null
        }
    }

    fun runQuery(
        target: MapCoordinate,
        sourceName: String,
        source: AltitudeSource,
    ) {
        pickMode = false
        autoLoaded = true
        job?.cancel()
        if (!AltitudeQueryController.validPoint(target.latitude, target.longitude)) {
            queries.invalidate()
            loading = false
            statusMessage = labels.invalidCoordinates
            return
        }
        if (!canQuery()) {
            showLimit(source)
            return
        }
        selectedPoint = target
        selectedSource = sourceName
        altitudeMeters = null
        statusMessage = labels.loadingText
        loading = true
        source.zoom(config.minZoom, config.focusZoom)?.let { zoom ->
            controller.updateCamera(MapCameraUpdate(center = target, zoom = zoom), animate = true)
        }
        val request = queries.begin()
        job = scope.launch {
            val meters = try {
                onQueryAltitude(target)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            ensureActive()
            queries.complete(request, meters) { result ->
                loading = false
                altitudeMeters = result
                statusMessage = when {
                    result == null -> labels.failedText
                    result < 0.0 -> "$sourceName · ${labels.belowSeaLevel}"
                    else -> "$sourceName · ${labels.aboveSeaLevel}"
                }
                if (result != null) onAltitudeResolved?.invoke(target, result)
            }
        }
    }

    LaunchedEffect(initialPoint, initialAltitudeMeters, quickAction, currentLocation, config.autoQueryCurrentLocationOnStart, labels.locatingText) {
        if (!autoLoaded && initialPoint != null) {
            autoLoaded = true
            selectedPoint = initialPoint
            controller.updateCamera(MapCameraUpdate(center = initialPoint, zoom = config.focusZoom), animate = false)
            if (initialAltitudeMeters != null && initialAltitudeMeters.isFinite()) {
                altitudeMeters = initialAltitudeMeters
                statusMessage = if (initialAltitudeMeters < 0.0) labels.belowSeaLevel else labels.aboveSeaLevel
            } else if (quickAction) {
                runQuery(
                    target = initialPoint,
                    sourceName = labels.altitudeLabel,
                    source = AltitudeSource.MARKER,
                )
            }
        } else if (initialPoint == null && config.autoQueryCurrentLocationOnStart && !autoLoaded) {
            if (currentLocation != null) {
                autoLoaded = true
                runQuery(
                    target = currentLocation,
                    sourceName = labels.sourceCurrent,
                    source = AltitudeSource.AUTOMATIC,
                )
            } else {
                statusMessage = labels.locatingText
            }
        }
    }

    val pin = rememberAltitudePin()
    val markers = remember(selectedPoint, markerForPoint, pin) {
        listOfNotNull(selectedPoint?.let { point ->
            if (markerForPoint != null) markerForPoint(point)
            else MapMarker(
                id = "altitude-query-pin", coordinate = point, icon = pin,
                anchorX = 0.5f, anchorY = 0.9f, size = 1.0, zIndex = 3f,
            )
        })
    }
    val resolvedStyle = mapStyle ?: MapStyleSpec.Standard(
        if (lightMap) MapAppearance.LIGHT else MapAppearance.DARK,
    )
    val appearance = glassAppearance(GlassScene.FULLSCREEN_MAP, lightMap)
    val mapContentColor = appearance.contentColor
    val mapSecondaryColor = if (lightMap) Color(0xFF626267) else Color(0xFFC2CDDB)
    val mapButtonSurface = appearance.surfaceColor
    val mapMenuSurface = if (lightMap) Color.White else Color(0xFF232730)

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(if (lightMap) Color(0xFFF2F2F7) else Color(0xFF101923)),
    ) {
        AppMap(
            modifier = Modifier
                .fillMaxSize()
                .hazeSource(haze),
            mapName = "sport-altitude-query",
            adapterId = adapterId,
            controller = controller,
            style = resolvedStyle,
            markers = markers,
            onMapClick = { coord ->
                if (pickMode && coord.latitude.isFinite() && coord.longitude.isFinite()) {
                    runQuery(
                        target = coord,
                        sourceName = labels.sourceMapPick,
                        source = AltitudeSource.MAP,
                    )
                    true
                } else {
                    false
                }
            },
        )

        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            com.robining.games.sportui.glass.GlassCircleButton(
                onClick = onBack,
                hazeState = haze,
                surfaceColor = mapButtonSurface,
            ) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, labels.backContentDescription, tint = mapContentColor, modifier = Modifier.size(22.dp))
            }
            Text(
                text = labels.title,
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 12.dp),
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                color = mapContentColor,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Box {
                com.robining.games.sportui.glass.GlassCircleButton(
                    onClick = { if (pickMode) pickMode = false else showTools = true },
                    hazeState = haze,
                    surfaceColor = mapButtonSurface,
                ) {
                    Icon(
                        imageVector = if (pickMode) Icons.Default.Close else Icons.Default.MoreHoriz,
                        contentDescription = if (pickMode) labels.cancel else labels.moreContentDescription,
                        tint = mapContentColor,
                        modifier = Modifier.size(22.dp),
                    )
                }
                com.robining.games.sportui.glass.GlassDropdownMenu(
                    expanded = showTools,
                    onDismissRequest = { showTools = false },
                    surfaceColor = mapMenuSurface,
                ) {
                    if (config.enableMapPick) {
                        DropdownMenuItem(
                            text = { Text(labels.sourceMapPick, color = mapContentColor) },
                            leadingIcon = { Icon(Icons.Default.TouchApp, null, tint = mapContentColor) },
                            onClick = { showTools = false; startManualSelection(); pickMode = true },
                        )
                    }
                    if (config.enableCoordinateInput) {
                        DropdownMenuItem(
                            text = { Text(labels.sourceInput, color = mapContentColor) },
                            leadingIcon = { Icon(Icons.Default.Keyboard, null, tint = mapContentColor) },
                            onClick = { showTools = false; startManualSelection(); showCoordinateInput = true },
                        )
                    }
                    if (config.enableCurrentLocation) {
                        DropdownMenuItem(
                            text = { Text(labels.sourceCurrent, color = mapContentColor) },
                            leadingIcon = { Icon(Icons.Default.MyLocation, null, tint = mapContentColor) },
                            onClick = {
                                showTools = false
                                val loc = currentLocation
                                if (loc != null) {
                                    runQuery(loc, labels.sourceCurrent, AltitudeSource.CURRENT)
                                } else {
                                    if (!canQuery()) showLimit(AltitudeSource.CURRENT)
                                    else statusMessage = labels.locatingText
                                }
                            },
                        )
                    }
                    if (config.showUpgradeMenuItem && onUpgradeClick != null) {
                        DropdownMenuItem(
                            text = { Text(labels.upgradeAction, color = mapContentColor) },
                            leadingIcon = { Icon(Icons.Default.Lock, null, tint = mapSecondaryColor) },
                            onClick = { showTools = false; onUpgradeClick() },
                        )
                    }
                }
            }
        }

        if (pickMode) {
            Text(
                text = labels.pickHint,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 68.dp)
                    .mapGlassSurface(RoundedCornerShape(20.dp), hazeState = haze, light = lightMap)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                fontSize = 13.sp,
                color = mapContentColor,
            )
        }

        if (!pickMode) {
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(16.dp)
                    .mapGlassSurface(RoundedCornerShape(28.dp), hazeState = haze, light = lightMap, panel = true)
                    .padding(horizontal = 22.dp, vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(labels.altitudeLabel, color = mapSecondaryColor, fontSize = 14.sp)
                Spacer(Modifier.height(4.dp))
                if (loading) {
                    CircularProgressIndicator(Modifier.size(42.dp), color = palette.accent, strokeWidth = 3.dp)
                    Spacer(Modifier.height(8.dp))
                } else {
                    Text(
                        text = altitudeMeters?.let { SportUnitFormatter.formatAltitude(it, config.altitudeUnit) } ?: "--",
                        color = mapContentColor,
                        fontSize = 44.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
                selectedPoint?.let { pt ->
                    val (first, second) = SportUnitFormatter.formatCoordinatePair(
                        pt.latitude,
                        pt.longitude,
                        config.coordinateFormat,
                    )
                    Text(
                        text = "$first  $second",
                        color = mapSecondaryColor,
                        fontSize = 13.sp,
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = statusMessage ?: labels.initialHint,
                    color = mapSecondaryColor,
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }

    if (limitOpen && config.showUpgradeMenuItem && onUpgradeClick != null) {
        SportGlassDialog(
            onDismissRequest = { limitOpen = false },
            title = labels.title,
            message = labels.quotaExceededMessage,
            confirmLabel = labels.upgradeAction,
            dismissLabel = labels.cancel,
            onConfirm = { limitOpen = false; onUpgradeClick() },
        )
    }

    if (showCoordinateInput) {
        SportCoordinateInputDialog(
            labels = labels,
            lightMap = lightMap,
            onDismiss = { showCoordinateInput = false },
            onConfirm = { lat, lng ->
                showCoordinateInput = false
                runQuery(
                    target = MapCoordinate(lat, lng),
                    sourceName = labels.sourceInput,
                    source = AltitudeSource.INPUT,
                )
            },
        )
    }
}

@Composable
private fun SportCoordinateInputDialog(
    labels: SportAltitudeQueryLabels,
    lightMap: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (Double, Double) -> Unit,
) {
    val dialogSurface = if (lightMap) Color.White else Color(0xFF232730)
    val dialogContent = if (lightMap) Color(0xFF151519) else Color.White
    var latText by remember { mutableStateOf("") }
    var lngText by remember { mutableStateOf("") }
    var invalid by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = dialogSurface,
        title = { Text(labels.sourceInput, color = dialogContent) },
        text = {
            Column(Modifier.fillMaxWidth()) {
                OutlinedTextField(
                    value = latText,
                    onValueChange = { latText = it; invalid = false },
                    label = { Text(labels.latitudeLabel) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(
                    value = lngText,
                    onValueChange = { lngText = it; invalid = false },
                    label = { Text(labels.longitudeLabel) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (invalid) {
                    Text(
                        labels.invalidCoordinates,
                        color = Color(0xFFFF453A),
                        fontSize = 12.sp,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val lat = AltitudeQueryController.parseCoordinate(latText)
                    val lng = AltitudeQueryController.parseCoordinate(lngText)
                    if (lat == null || lng == null || !AltitudeQueryController.validPoint(lat, lng)) {
                        invalid = true
                    } else {
                        onConfirm(lat, lng)
                    }
                },
            ) {
                Text(labels.queryAction)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(labels.cancel) }
        },
    )
}
