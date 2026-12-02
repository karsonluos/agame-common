package com.robining.games.sportui.map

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.NearMe
import androidx.compose.material.icons.filled.Navigation
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.outlined.NearMe
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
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
import com.robining.games.sportui.format.SportAltitudeUnit
import com.robining.games.sportui.format.SportCoordinateFormat
import com.robining.games.sportui.format.SportDistanceUnit
import com.robining.games.sportui.format.SportUnitFormatter
import com.robining.games.sportui.glass.glassSurface
import com.robining.games.sportui.theme.LocalSportPalette
import com.robining.games.sportui.tracks.SportTrackGeometry
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource
import java.text.DateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln

data class SportGuideTarget(
    val id: String,
    val name: String,
    val coordinate: MapCoordinate,
    val altitudeMeters: Double? = null,
)

data class SportGuideLocation(
    val coordinate: MapCoordinate,
    val altitudeMeters: Double? = null,
    val speedMetersPerSecond: Double? = null,
    val headingDegrees: Double? = null,
)

data class SportGuideMenuAction(
    val id: String,
    val label: String,
    val onClick: () -> Unit,
)

data class SportMarkerGuideConfig(
    val distanceUnit: SportDistanceUnit = SportDistanceUnit.KILOMETERS,
    val altitudeUnit: SportAltitudeUnit = SportAltitudeUnit.METERS,
    val coordinateFormat: SportCoordinateFormat = SportCoordinateFormat.DECIMAL,
    val showTrackingModeToggle: Boolean = true,
    val showAltitudeDiff: Boolean = true,
    val arrivedThresholdMeters: Double = 100.0,
    val movingAwayThresholdMeters: Double = 10.0,
    val guideLineColor: Color = Color(0xFF00D91A),
    val arrivedColor: Color = Color(0xFF21B950),
    val movingAwayColor: Color = Color(0xFFFF3B30),
    val initialPitchDegrees: Double = 30.0,
)

data class SportMarkerGuideLabels(
    val closeContentDescription: String = "Close",
    val shareContentDescription: String = "Share",
    val arrivalCaption: String = "Arrival",
    val directTimeCaption: String = "Direct Time",
    val altitudeDiffCaption: String = "Alt Diff",
    val followFree: String = "Free camera",
    val followPosition: String = "Follow position",
    val followHeading: String = "Follow heading",
)

/**
 * Configurable direct-line waypoint guidance screen with rotating compass arrow,
 * arrival / moving-away color feedback, 3-state camera tracking toggle, and
 * customizable top-right share / navigation menu actions.
 */
@Composable
fun SportMarkerGuideScreen(
    target: SportGuideTarget,
    currentLocation: SportGuideLocation?,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    adapterId: String? = null,
    mapStyle: MapStyleSpec? = null,
    config: SportMarkerGuideConfig = SportMarkerGuideConfig(),
    labels: SportMarkerGuideLabels = com.robining.games.sportui.i18n.sportMarkerGuideLabels(),
    menuActions: List<SportGuideMenuAction> = emptyList(),
    extraMarkers: List<MapMarker> = emptyList(),
) {
    BackHandler(onBack = onBack)
    val palette = LocalSportPalette.current
    val haze = remember { HazeState() }
    var trackingMode by remember { mutableIntStateOf(0) }
    var menuExpanded by remember { mutableStateOf(false) }
    var initiallyCentered by remember { mutableStateOf(false) }

    val geometry = remember(currentLocation?.coordinate, target.coordinate) {
        currentLocation?.let { loc ->
            SportTrackGeometry.guidanceGeometry(
                fromLat = loc.coordinate.latitude,
                fromLng = loc.coordinate.longitude,
                toLat = target.coordinate.latitude,
                toLng = target.coordinate.longitude,
            )
        }
    }

    var previousDistance by remember(target.id, target.coordinate) { mutableStateOf<Double?>(null) }
    var movingAway by remember(target.id, target.coordinate) { mutableStateOf(false) }
    LaunchedEffect(geometry?.distanceMeters, target.id) {
        val distance = geometry?.distanceMeters
        movingAway = distance != null && SportTrackGeometry.isMovingAway(
            previousMeters = previousDistance,
            currentMeters = distance,
            thresholdMeters = config.movingAwayThresholdMeters,
        )
        previousDistance = distance
    }

    val seconds = geometry?.let {
        SportTrackGeometry.guidanceSeconds(it.distanceMeters, currentLocation?.speedMetersPerSecond)
    }
    val arrivalText = seconds?.takeIf { it > 0L }?.let {
        DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(System.currentTimeMillis() + it * 1_000L))
    } ?: "..."
    val altDiff = if (target.altitudeMeters != null && currentLocation?.altitudeMeters != null) {
        target.altitudeMeters - currentLocation.altitudeMeters
    } else {
        null
    }

    val controller = rememberAppMapController(
        MapCamera(center = target.coordinate, zoom = 15.0, pitch = config.initialPitchDegrees),
        adapterId = adapterId,
    )

    LaunchedEffect(currentLocation?.coordinate, target.coordinate) {
        if (initiallyCentered) return@LaunchedEffect
        val loc = currentLocation ?: return@LaunchedEffect
        val midLat = (loc.coordinate.latitude + target.coordinate.latitude) / 2.0
        val diffLon = ((target.coordinate.longitude - loc.coordinate.longitude + 540.0) % 360.0) - 180.0
        val midLon = ((loc.coordinate.longitude + diffLon / 2.0 + 540.0) % 360.0) - 180.0
        val span = maxOf(abs(target.coordinate.latitude - loc.coordinate.latitude), abs(diffLon) * cos(Math.toRadians(midLat)), 0.002)
        val zoom = (ln(360.0 / span) / ln(2.0) - 2.0).coerceIn(2.0, 16.0)
        controller.updateCamera(
            MapCameraUpdate(
                center = MapCoordinate(midLat, midLon),
                zoom = zoom,
                pitch = config.initialPitchDegrees,
            ),
            animate = false,
        )
        initiallyCentered = true
    }

    LaunchedEffect(trackingMode, currentLocation?.coordinate, currentLocation?.headingDegrees) {
        val loc = currentLocation
        val bearing = if (trackingMode == 2) loc?.headingDegrees ?: 0.0 else 0.0
        if (trackingMode != 0 && loc != null) {
            controller.updateCamera(
                MapCameraUpdate(center = loc.coordinate, bearing = bearing),
                animate = true,
            )
        } else if (trackingMode == 0 && initiallyCentered) {
            controller.updateCamera(MapCameraUpdate(bearing = 0.0), animate = true)
        }
    }

    val routes = remember(currentLocation?.coordinate, target.coordinate, config.guideLineColor) {
        val loc = currentLocation ?: return@remember emptyList()
        listOf(
            MapRoute.singleSegment(
                id = "sport-guide-line-${target.id}",
                points = listOf(
                    MapRoutePoint(loc.coordinate),
                    MapRoutePoint(target.coordinate),
                ),
                color = config.guideLineColor,
                widthDp = 6f,
                smooth = false,
                arrowStyle = com.robining.games.map.MapRouteArrowStyle.CONTINUOUS,
                zIndex = 2f,
            ),
        )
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
            mapName = "sport-guide-${target.id}",
            adapterId = adapterId,
            controller = controller,
            style = resolvedStyle,
            routes = routes,
            markers = extraMarkers,
        )

        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                GuideCircleButton(Icons.Default.Close, labels.closeContentDescription, haze, onBack)
                if (menuActions.isNotEmpty()) {
                    Box {
                        GuideCircleButton(Icons.Default.Share, labels.shareContentDescription, haze) {
                            menuExpanded = true
                        }
                        com.robining.games.sportui.glass.GlassDropdownMenu(
                            expanded = menuExpanded,
                            onDismissRequest = { menuExpanded = false },
                        ) {
                            menuActions.forEach { action ->
                                DropdownMenuItem(
                                    text = { Text(action.label, color = palette.onSurface) },
                                    onClick = {
                                        menuExpanded = false
                                        action.onClick()
                                    },
                                )
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(92.dp)
                    .glassSurface(RoundedCornerShape(26.dp), hazeState = haze, panel = true)
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val heading = currentLocation?.headingDegrees
                val bearing = geometry?.bearingDegrees
                Icon(
                    imageVector = Icons.Default.Navigation,
                    contentDescription = null,
                    tint = palette.accent,
                    modifier = Modifier
                        .size(38.dp)
                        .graphicsLayer {
                            rotationZ = if (heading != null && bearing != null) (bearing - heading).toFloat() else 0f
                            alpha = if (heading != null && bearing != null) 1f else 0.45f
                        },
                )
                Spacer(Modifier.width(14.dp))
                Column {
                    val distance = geometry?.distanceMeters
                    val distanceLabel = if (distance == null) {
                        "..."
                    } else {
                        val (value, unit) = SportUnitFormatter.formatDistance(distance, config.distanceUnit)
                        "$value $unit"
                    }
                    val distanceColor = when {
                        distance != null && distance < config.arrivedThresholdMeters -> config.arrivedColor
                        movingAway -> config.movingAwayColor
                        else -> palette.onSurface
                    }
                    Text(
                        text = distanceLabel,
                        fontSize = 28.sp,
                        fontWeight = FontWeight.Bold,
                        color = distanceColor,
                        maxLines = 1,
                    )
                    val coordText = SportUnitFormatter.formatCoordinate(
                        target.coordinate.latitude,
                        target.coordinate.longitude,
                        config.coordinateFormat,
                    )
                    val subtitle = if (target.name.isBlank()) coordText else "${target.name} · $coordText"
                    Text(
                        text = subtitle,
                        fontSize = 14.sp,
                        color = palette.onSurfaceSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalAlignment = Alignment.End,
        ) {
            if (config.showTrackingModeToggle) {
                val (trackingIcon, trackingLabel) = when (trackingMode) {
                    1 -> Icons.Filled.NearMe to labels.followPosition
                    2 -> Icons.Filled.Navigation to labels.followHeading
                    else -> Icons.Outlined.NearMe to labels.followFree
                }
                GuideCircleButton(trackingIcon, trackingLabel, haze) {
                    trackingMode = (trackingMode + 1) % 3
                }
                Spacer(Modifier.height(12.dp))
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(86.dp)
                    .glassSurface(RoundedCornerShape(26.dp), hazeState = haze, panel = true)
                    .padding(horizontal = 12.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                GuideStatColumn(arrivalText, labels.arrivalCaption, Modifier.weight(1f))
                GuideStatColumn(
                    seconds?.let(SportUnitFormatter::formatDuration) ?: "...",
                    labels.directTimeCaption,
                    Modifier.weight(1f),
                )
                if (config.showAltitudeDiff) {
                    val altDiffText = altDiff?.let { diff ->
                        val converted = SportUnitFormatter.convertAltitude(diff, config.altitudeUnit)
                        if (abs(converted) < 1.0) {
                            "≈0 ${config.altitudeUnit.symbol}"
                        } else {
                            String.format(
                                Locale.getDefault(),
                                "%s%.0f %s",
                                if (diff > 0) "↑" else "↓",
                                abs(converted),
                                config.altitudeUnit.symbol,
                            )
                        }
                    } ?: "..."
                    GuideStatColumn(altDiffText, labels.altitudeDiffCaption, Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun GuideCircleButton(
    icon: ImageVector,
    description: String,
    haze: HazeState,
    onClick: () -> Unit,
) {
    val palette = LocalSportPalette.current
    com.robining.games.sportui.glass.GlassCircleButton(
        onClick = onClick,
        hazeState = haze,
    ) {
        Icon(icon, contentDescription = description, tint = palette.onSurface, modifier = Modifier.size(22.dp))
    }
}

@Composable
private fun GuideStatColumn(value: String, caption: String, modifier: Modifier) {
    val palette = LocalSportPalette.current
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, color = palette.onSurface, maxLines = 1)
        Text(caption, fontSize = 12.sp, color = palette.onSurfaceSecondary, maxLines = 1)
    }
}
