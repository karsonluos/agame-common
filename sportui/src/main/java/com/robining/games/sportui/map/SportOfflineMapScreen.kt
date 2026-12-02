package com.robining.games.sportui.map

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.robining.games.map.AppMap
import com.robining.games.map.MapAttributionAlignment
import com.robining.games.map.MapAttributionPlacement
import com.robining.games.map.MapCamera
import com.robining.games.map.MapCoordinate
import com.robining.games.map.MapStyleSpec
import com.robining.games.map.offline.MapBounds
import com.robining.games.map.offline.OfflineMapDownloader
import com.robining.games.map.offline.OfflineMapManager
import com.robining.games.map.offline.OfflineMapRuntime
import com.robining.games.map.offline.RasterTileSource
import com.robining.games.map.offline.TileMath
import com.robining.games.map.rememberAppMapController
import com.robining.games.sportui.glass.GlassCircleButton
import com.robining.games.sportui.theme.LocalSportPalette
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class SportOfflineMapLabels(
    val title: String = "Offline Maps",
    val defaultRegionPrefix: String = "Offline Area",
    val nameRow: String = "Name",
    val minZoomRow: String = "Min Zoom",
    val maxZoomRow: String = "Max Zoom",
    val estimateRow: String = "Estimated Size",
    val downloadButton: String = "Download",
    val cancelButton: String = "Cancel",
    val unavailable: String = "Unavailable",
    val switchSourceButton: String = "Switch Map Source",
    val sourceUnsupportedMessage: String = "Current map source does not support offline downloads.",
    val emptyAreaMessage: String = "Move map to select an area.",
    val tooLargeMessage: String = "Selected area is too large.",
    val hint: String = "Pan and zoom the map inside the frame, then tap Download.",
    val ok: String = "OK",
    val done: String = "Done",
)

/**
 * Full-screen offline map region selector & MBTiles downloader directly wired to `:imap`'s
 * [OfflineMapManager] and [OfflineMapDownloader].
 */
@Composable
fun SportOfflineMapScreen(
    style: MapStyleSpec,
    source: RasterTileSource?,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    adapterId: String? = null,
    initialCenter: MapCoordinate? = null,
    manager: OfflineMapManager = OfflineMapRuntime.manager,
    downloader: OfflineMapDownloader = OfflineMapRuntime.downloader,
    concurrency: Int = OfflineMapDownloader.DEFAULT_CONCURRENCY,
    labels: SportOfflineMapLabels = com.robining.games.sportui.i18n.sportOfflineMapLabels(),
    onSwitchSourceClick: (() -> Unit)? = null,
    onDownloadFinished: (() -> Unit)? = null,
) {
    BackHandler(onBack = onBack)
    val palette = LocalSportPalette.current
    val density = LocalDensity.current
    val packages by manager.packages.collectAsState()
    val progress by downloader.progress.collectAsState()

    val sourceBlocked = source == null || !source.supportsOffline
    val controller = rememberAppMapController(
        initialCamera = MapCamera(center = initialCenter ?: MapCoordinate(30.0, 0.0), zoom = 12.0),
        adapterId = adapterId,
    )

    var selectionBounds by remember { mutableStateOf<MapBounds?>(null) }
    var minZoom by remember { mutableIntStateOf(10) }
    var maxZoom by remember { mutableIntStateOf(14) }
    val defaultName = remember(labels.defaultRegionPrefix) {
        val date = SimpleDateFormat("yyyy-MM-dd", Locale.getDefault()).format(Date())
        "${labels.defaultRegionPrefix} $date"
    }
    var name by remember { mutableStateOf(defaultName) }
    var showNameDialog by remember { mutableStateOf(false) }
    var showMinZoom by remember { mutableStateOf(false) }
    var showMaxZoom by remember { mutableStateOf(false) }
    var showPackages by remember { mutableStateOf(false) }
    var showSourceGuide by remember { mutableStateOf(false) }

    var headerBottomPx by remember { mutableFloatStateOf(0f) }
    var panelTopPx by remember { mutableFloatStateOf(0f) }
    var mapHeightPx by remember { mutableIntStateOf(0) }

    fun updateBounds() {
        val w = controller.viewportWidthPx
        val h = controller.viewportHeightPx
        if (w <= 0 || h <= 0) return
        val inset = with(density) { 20.dp.toPx() }
        val frameTop = (if (headerBottomPx > 0f) headerBottomPx else with(density) { 90.dp.toPx() }) + with(density) { 12.dp.toPx() }
        val frameBottom = (if (panelTopPx > 0f) panelTopPx else h.toFloat()) - with(density) { 14.dp.toPx() }
        if (frameBottom <= frameTop) return
        val tl = controller.unproject(Offset(inset, frameTop)) ?: return
        val br = controller.unproject(Offset(w - inset, frameBottom)) ?: return
        selectionBounds = MapBounds(
            south = minOf(tl.latitude, br.latitude).coerceIn(-85.0, 85.0),
            west = minOf(tl.longitude, br.longitude),
            north = maxOf(tl.latitude, br.latitude).coerceIn(-85.0, 85.0),
            east = maxOf(tl.longitude, br.longitude),
        )
    }

    DisposableEffect(controller) {
        val sub = controller.observeCamera { updateBounds() }
        updateBounds()
        onDispose { sub.close() }
    }
    LaunchedEffect(headerBottomPx, panelTopPx, mapHeightPx) { updateBounds() }
    LaunchedEffect(progress.running, progress.finished) {
        if (!progress.running && progress.total > 0 && progress.finished >= progress.total) {
            onDownloadFinished?.invoke()
        }
    }

    val bounds = selectionBounds
    val tileCount = bounds?.let { TileMath.tileCount(it, minZoom, maxZoom) } ?: 0
    val estimateBytes = bounds?.let { TileMath.estimateBytes(it, minZoom, maxZoom) } ?: 0L
    val problem: String? = when {
        sourceBlocked -> labels.sourceUnsupportedMessage
        tileCount <= 0 -> labels.emptyAreaMessage
        tileCount > TileMath.MAX_TILE_COUNT -> labels.tooLargeMessage
        else -> null
    }
    val downloading = progress.running
    val attributionPlacement = remember(mapHeightPx, panelTopPx, density) {
        if (panelTopPx <= 0f || mapHeightPx <= 0) null
        else MapAttributionPlacement(
            alignment = MapAttributionAlignment.BOTTOM_END,
            marginBottomPx = (mapHeightPx - panelTopPx).toInt().coerceAtLeast(0) + 12,
            marginHorizontalPx = with(density) { 16.dp.roundToPx() },
        )
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(palette.background),
    ) {
        AppMap(
            modifier = Modifier
                .fillMaxSize()
                .onGloballyPositioned { mapHeightPx = it.size.height },
            mapName = "sport-offline-map",
            adapterId = adapterId,
            controller = controller,
            style = style,
            attributionPlacement = attributionPlacement,
        )

        Canvas(Modifier.fillMaxSize().zIndex(1f)) {
            val frameLeft = 20.dp.toPx()
            val frameRight = size.width - 20.dp.toPx()
            val frameTop = (if (headerBottomPx > 0f) headerBottomPx else 90.dp.toPx()) + 12.dp.toPx()
            val frameBottom = (if (panelTopPx > 0f) panelTopPx else size.height) - 14.dp.toPx()
            if (frameBottom - frameTop < 80.dp.toPx() || frameRight - frameLeft < 80.dp.toPx()) return@Canvas
            val dim = Color.Black.copy(alpha = 0.30f)
            drawRect(dim, Offset.Zero, Size(size.width, frameTop))
            drawRect(dim, Offset(0f, frameBottom), Size(size.width, size.height - frameBottom))
            drawRect(dim, Offset(0f, frameTop), Size(frameLeft, frameBottom - frameTop))
            drawRect(dim, Offset(frameRight, frameTop), Size(size.width - frameRight, frameBottom - frameTop))
            drawRect(
                color = Color.White,
                topLeft = Offset(frameLeft, frameTop),
                size = Size(frameRight - frameLeft, frameBottom - frameTop),
                style = Stroke(width = 2.dp.toPx()),
            )
        }

        Box(
            Modifier
                .fillMaxWidth()
                .height(96.dp)
                .zIndex(1f)
                .background(Brush.verticalGradient(listOf(palette.background.copy(alpha = 0.85f), Color.Transparent))),
        )

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 16.dp)
                .height(52.dp)
                .zIndex(2f)
                .onGloballyPositioned { headerBottomPx = it.positionInParent().y + it.size.height },
            verticalAlignment = Alignment.CenterVertically,
        ) {
            GlassCircleButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = palette.onSurface, modifier = Modifier.size(22.dp))
            }
            Text(
                text = labels.title,
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 44.dp),
                textAlign = TextAlign.Center,
                fontSize = 17.sp,
                fontWeight = FontWeight.SemiBold,
                color = palette.onSurface,
            )
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .zIndex(2f)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .onGloballyPositioned { panelTopPx = it.positionInParent().y }
                .clip(RoundedCornerShape(20.dp))
                .background((if (palette.isLight) palette.surface else palette.surfaceAlt).copy(alpha = 0.96f))
                .border(0.5.dp, palette.divider, RoundedCornerShape(20.dp))
                .padding(horizontal = 16.dp, vertical = 14.dp),
        ) {
            OfflineOptionRow(labels.nameRow, name, enabled = !downloading) { showNameDialog = true }
            HorizontalDivider(color = palette.divider, thickness = 0.5.dp)
            OfflineOptionRow(labels.minZoomRow, "z$minZoom", enabled = !downloading) { showMinZoom = true }
            HorizontalDivider(color = palette.divider, thickness = 0.5.dp)
            OfflineOptionRow(labels.maxZoomRow, "z$maxZoom", enabled = !downloading) { showMaxZoom = true }
            HorizontalDivider(color = palette.divider, thickness = 0.5.dp)
            OfflineOptionRow(
                title = labels.estimateRow,
                value = when {
                    sourceBlocked -> labels.unavailable
                    problem != null -> problem
                    else -> "$tileCount tiles · ${formatOfflineBytes(estimateBytes)}"
                },
                valueColor = if (problem != null) palette.danger else null,
                showChevron = sourceBlocked && onSwitchSourceClick != null,
                enabled = true,
            ) {
                if (sourceBlocked && onSwitchSourceClick != null) showSourceGuide = true
            }

            if (downloading) {
                Spacer(Modifier.height(10.dp))
                LinearProgressIndicator(
                    progress = { progress.fraction },
                    modifier = Modifier.fillMaxWidth(),
                    color = palette.accent,
                    trackColor = palette.divider,
                )
                Spacer(Modifier.height(6.dp))
                Text("${progress.finished} / ${progress.total}", fontSize = 13.sp, color = palette.onSurfaceSecondary)
            }

            Spacer(Modifier.height(10.dp))
            Button(
                onClick = {
                    if (downloading) {
                        downloader.cancel()
                        return@Button
                    }
                    val selected = selectionBounds ?: return@Button
                    val activeSource = source ?: return@Button
                    val pkg = manager.createPackage(
                        name = name.ifBlank { labels.defaultRegionPrefix },
                        sourceKey = activeSource.key,
                        bounds = selected,
                        minZoom = minZoom,
                        maxZoom = maxZoom,
                    )
                    if (!downloader.start(pkg, activeSource, concurrency = concurrency)) {
                        manager.deletePackage(pkg)
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                enabled = downloading || problem == null,
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (downloading) palette.danger else palette.accent,
                    contentColor = Color.White,
                ),
            ) {
                Text(if (downloading) labels.cancelButton else labels.downloadButton, fontSize = 16.sp)
            }

            Spacer(Modifier.height(10.dp))
            if (packages.isNotEmpty()) {
                Text(
                    text = "${packages.size} package(s) · ${formatOfflineBytes(packages.sumOf { it.bytes })}",
                    fontSize = 12.sp,
                    color = palette.accent,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showPackages = true }
                        .padding(vertical = 2.dp),
                )
            }
            Text(
                text = if (sourceBlocked) labels.sourceUnsupportedMessage else labels.hint,
                fontSize = 12.sp,
                color = palette.onSurfaceSecondary,
                lineHeight = 16.sp,
            )
        }
    }

    if (showNameDialog) {
        var draft by remember { mutableStateOf(name) }
        AlertDialog(
            onDismissRequest = { showNameDialog = false },
            containerColor = palette.surface,
            title = { Text(labels.nameRow, color = palette.onSurface) },
            text = { OutlinedTextField(value = draft, onValueChange = { draft = it.take(40) }, singleLine = true) },
            confirmButton = {
                TextButton(onClick = {
                    if (draft.trim().isNotEmpty()) name = draft.trim()
                    showNameDialog = false
                }) { Text(labels.ok, color = palette.accent) }
            },
            dismissButton = { TextButton(onClick = { showNameDialog = false }) { Text(labels.cancelButton) } },
        )
    }

    if (showMinZoom) {
        OfflineZoomDialog(labels.minZoomRow, 6..18, minZoom, labels.cancelButton, onSelect = {
            minZoom = it
            if (maxZoom <= it) maxZoom = (it + 1).coerceAtMost(19)
        }) { showMinZoom = false }
    }

    if (showMaxZoom) {
        OfflineZoomDialog(labels.maxZoomRow, 10..19, maxZoom, labels.cancelButton, onSelect = {
            maxZoom = it
            if (minZoom >= it) minZoom = (it - 1).coerceAtLeast(4)
        }) { showMaxZoom = false }
    }

    if (showSourceGuide && onSwitchSourceClick != null) {
        AlertDialog(
            onDismissRequest = { showSourceGuide = false },
            containerColor = palette.surface,
            title = { Text(labels.title, color = palette.onSurface) },
            text = { Text(labels.sourceUnsupportedMessage, color = palette.onSurfaceSecondary) },
            confirmButton = {
                TextButton(onClick = {
                    showSourceGuide = false
                    onSwitchSourceClick()
                }) { Text(labels.switchSourceButton, color = palette.accent) }
            },
            dismissButton = { TextButton(onClick = { showSourceGuide = false }) { Text(labels.cancelButton) } },
        )
    }

    if (showPackages) {
        AlertDialog(
            onDismissRequest = { showPackages = false },
            containerColor = palette.surface,
            title = { Text(labels.title, color = palette.onSurface) },
            text = {
                Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                    packages.forEach { item ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(item.name, color = palette.onSurface, fontWeight = FontWeight.SemiBold)
                                Text(
                                    "z${item.minZoom}–z${item.maxZoom} · ${formatOfflineBytes(item.bytes)}",
                                    fontSize = 12.sp,
                                    color = palette.onSurfaceSecondary,
                                )
                            }
                            IconButton(onClick = { manager.deletePackage(item) }) {
                                Icon(Icons.Default.Delete, contentDescription = "Delete", tint = palette.danger)
                            }
                        }
                        HorizontalDivider(color = palette.divider)
                    }
                }
            },
            confirmButton = { TextButton(onClick = { showPackages = false }) { Text(labels.done, color = palette.accent) } },
        )
    }
}

@Composable
private fun OfflineOptionRow(
    title: String,
    value: String,
    enabled: Boolean,
    valueColor: Color? = null,
    showChevron: Boolean = true,
    onClick: () -> Unit,
) {
    val palette = LocalSportPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 42.dp)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            fontSize = 15.sp,
            color = if (enabled) palette.onSurface else palette.onSurface.copy(alpha = 0.45f),
        )
        Spacer(Modifier.width(10.dp))
        Text(
            text = value,
            modifier = Modifier.weight(1f),
            fontSize = 15.sp,
            textAlign = TextAlign.End,
            color = (valueColor ?: palette.onSurfaceSecondary).let { if (enabled) it else it.copy(alpha = 0.45f) },
        )
        if (showChevron) {
            Spacer(Modifier.width(4.dp))
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, modifier = Modifier.size(18.dp), tint = palette.onSurfaceSecondary)
        }
    }
}

@Composable
private fun OfflineZoomDialog(
    title: String,
    range: IntRange,
    current: Int,
    cancelLabel: String,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit,
) {
    val palette = LocalSportPalette.current
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surface,
        title = { Text(title, color = palette.onSurface) },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState())) {
                range.forEach { zoom ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onSelect(zoom); onDismiss() }
                            .padding(vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("z$zoom", Modifier.weight(1f), fontSize = 15.sp, color = palette.onSurface)
                        if (zoom == current) {
                            Icon(Icons.Default.Check, contentDescription = null, tint = palette.accent)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(cancelLabel) } },
    )
}

private fun formatOfflineBytes(bytes: Long): String = when {
    bytes >= 1024L * 1024L * 1024L -> String.format(Locale.US, "%.1f GB", bytes / (1024.0 * 1024.0 * 1024.0))
    bytes >= 1024L * 1024L -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
    bytes >= 1024L -> String.format(Locale.US, "%.0f KB", bytes / 1024.0)
    else -> "$bytes B"
}
