package com.robining.games.sportui.checkin

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.view.PixelCopy
import android.view.Window
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CameraFront
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Photo
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.core.graphics.createBitmap
import androidx.core.net.toUri
import com.robining.games.map.AppMap
import com.robining.games.map.MapAppearance
import com.robining.games.map.MapCamera
import com.robining.games.map.MapCoordinate
import com.robining.games.map.MapMarker
import com.robining.games.map.MapStyleSpec
import com.robining.games.map.rememberAppMapController
import com.robining.games.sportui.R
import com.robining.games.sportui.glass.GlassCircleButton
import com.robining.games.sportui.glass.glassSurface
import com.robining.games.sportui.theme.LocalSportPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume
import kotlin.math.roundToInt

object SportCheckInDefaults {
    /** Built-in scenic blur backgrounds bundled with `:sportui`. Hosts can override or extend this list. */
    val builtInBackgrounds: List<Int> = listOf(
        R.drawable.sportui_checkin_bg_0,
        R.drawable.sportui_checkin_bg_1,
        R.drawable.sportui_checkin_bg_2,
        R.drawable.sportui_checkin_bg_3,
    )
}

data class SportCheckInStat(
    val label: String,
    val value: String,
    val unit: String = "",
) {
    fun formattedText(sizeSp: Float): AnnotatedString = buildAnnotatedString {
        append(value)
        if (unit.isNotEmpty()) {
            withStyle(SpanStyle(fontSize = (sizeSp / 2f).sp, color = Color.White.copy(alpha = 0.88f))) {
                append(" $unit")
            }
        }
    }
}

data class SportCheckInLabels(
    val takePhoto: String = "Take Photo",
    val selfie: String = "Selfie",
    val chooseFromGallery: String = "Choose from Gallery",
    val editTitle: String = "Edit Title",
    val save: String = "Save",
    val cancel: String = "Cancel",
)

/**
 * Watermark photo/map check-in screen with built-in scenic backgrounds (customizable via [backgroundPresets]),
 * system camera capture, gallery picker, editable title, adaptive 3-stat overlay, and window PixelCopy export.
 */
@Composable
fun SportCheckInScreen(
    window: Window,
    title: String,
    dateTimeLabel: String,
    stats: List<SportCheckInStat>,
    coordinateLabel: String,
    onClose: () -> Unit,
    onShareBitmap: (Bitmap) -> Unit,
    modifier: Modifier = Modifier,
    addressLabel: String = "",
    location: MapCoordinate? = null,
    bearingDegrees: Double? = null,
    mapAdapterId: String? = null,
    mapStyle: MapStyleSpec? = null,
    mapMarkers: List<MapMarker> = emptyList(),
    @DrawableRes mapFallbackRes: Int = 0,
    @DrawableRes fallbackBackgroundRes: Int = 0,
    backgroundPresets: List<Int> = SportCheckInDefaults.builtInBackgrounds,
    /** Pass `null` (default) to pick a random preset on each entry, matching iOS & Android. */
    initialBackgroundIndex: Int? = null,
    showBackgroundSwitcher: Boolean = false,
    defaultTitlePlaceholder: String = title,
    labels: SportCheckInLabels = com.robining.games.sportui.i18n.sportCheckInLabels(),
    onTitleChanged: ((String) -> Unit)? = null,
    onPermissionDenied: (() -> Unit)? = null,
    onCameraError: ((Throwable) -> Unit)? = null,
    onPhotoUnreadable: (() -> Unit)? = null,
    onShareFailed: (() -> Unit)? = null,
    fileProviderAuthority: String? = null,
) {
    val context = LocalContext.current
    val palette = LocalSportPalette.current
    val scope = rememberCoroutineScope()

    val effectivePresets = remember(backgroundPresets, fallbackBackgroundRes) {
        when {
            backgroundPresets.isNotEmpty() -> backgroundPresets
            fallbackBackgroundRes != 0 -> listOf(fallbackBackgroundRes)
            else -> emptyList()
        }
    }
    var selectedPresetIndex by rememberSaveable {
        val resolved = when {
            effectivePresets.isEmpty() -> 0
            initialBackgroundIndex != null -> initialBackgroundIndex.coerceIn(0, effectivePresets.lastIndex)
            else -> effectivePresets.indices.random()
        }
        mutableIntStateOf(resolved)
    }
    var currentTitle by remember(title) { mutableStateOf(title) }
    var titleDraft by rememberSaveable { mutableStateOf<String?>(null) }
    var photoUriString by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var cameraDraftPath by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingFrontCamera by rememberSaveable { mutableStateOf(false) }
    var menuOpen by rememberSaveable { mutableStateOf(false) }
    var mapMode by rememberSaveable { mutableStateOf(false) }
    var capturing by remember { mutableStateOf(false) }
    var captureBounds by remember { mutableStateOf<Rect?>(null) }

    val galleryLauncher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) photoUriString = uri.toString()
    }
    val takePictureLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val draft = cameraDraftPath?.let(::File)
        cameraDraftPath = null
        if (result.resultCode == Activity.RESULT_OK && draft != null && draft.exists()) {
            photoUriString = draft.toUri().toString()
        } else {
            draft?.delete()
        }
    }

    LaunchedEffect(photoUriString) {
        val uri = photoUriString?.toUri() ?: return@LaunchedEffect
        val decoded = withContext(Dispatchers.IO) { decodeBitmap(context, uri) }
        if (decoded == null) {
            onPhotoUnreadable?.invoke()
        } else {
            selectedBitmap = decoded
        }
    }

    val resolvedAuthority = fileProviderAuthority ?: "${context.packageName}.fileprovider"
    val launchSystemCamera: (Boolean) -> Unit = { frontCamera ->
        runCatching {
            val shareDir = File(context.cacheDir, "share_temp").apply { mkdirs() }
            val draft = File.createTempFile("sport_checkin_", ".jpg", shareDir)
            cameraDraftPath = draft.absolutePath
            val uri = FileProvider.getUriForFile(context, resolvedAuthority, draft)
            val intent = Intent(MediaStore.ACTION_IMAGE_CAPTURE).apply {
                putExtra(MediaStore.EXTRA_OUTPUT, uri)
                addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                if (frontCamera) {
                    putExtra("android.intent.extras.CAMERA_FACING", 1)
                    putExtra("android.intent.extras.LENS_FACING_FRONT", 1)
                    putExtra("android.intent.extra.USE_FRONT_CAMERA", true)
                }
            }
            takePictureLauncher.launch(intent)
        }.onFailure { error ->
            cameraDraftPath?.let { File(it).delete() }
            cameraDraftPath = null
            onCameraError?.invoke(error)
        }
    }

    val cameraDeclared = remember(context) {
        runCatching {
            val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.packageManager.getPackageInfo(
                    context.packageName,
                    PackageManager.PackageInfoFlags.of(PackageManager.GET_PERMISSIONS.toLong()),
                )
            } else {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(context.packageName, PackageManager.GET_PERMISSIONS)
            }
            info.requestedPermissions?.contains(Manifest.permission.CAMERA) == true
        }.getOrDefault(false)
    }
    val cameraPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) launchSystemCamera(pendingFrontCamera) else onPermissionDenied?.invoke()
    }
    val openSystemCamera: (Boolean) -> Unit = { frontCamera ->
        pendingFrontCamera = frontCamera
        if (!cameraDeclared ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        ) {
            launchSystemCamera(frontCamera)
        } else {
            cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    BackHandler(enabled = !capturing) {
        when {
            menuOpen -> menuOpen = false
            else -> onClose()
        }
    }

    val bottomInset = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding().coerceAtLeast(28.dp)
    val topInset = WindowInsets.displayCutout.asPaddingValues().calculateTopPadding().coerceAtLeast(16.dp) + 8.dp
    val resolvedMapStyle = mapStyle ?: MapStyleSpec.Standard(
        if (palette.isLight) MapAppearance.LIGHT else MapAppearance.DARK,
    )
    val activePresetRes = effectivePresets.getOrNull(selectedPresetIndex.coerceIn(0, (effectivePresets.size - 1).coerceAtLeast(0))) ?: 0

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Color.Black)
            .onGloballyPositioned { captureBounds = it.boundsInWindow() },
    ) {
        when {
            mapMode && location != null -> {
                val controller = rememberAppMapController(
                    MapCamera(center = location, zoom = 15.5, bearing = bearingDegrees ?: 0.0),
                    adapterId = mapAdapterId,
                )
                AppMap(
                    modifier = Modifier.fillMaxSize(),
                    mapName = "sport-checkin-map",
                    adapterId = mapAdapterId,
                    controller = controller,
                    style = resolvedMapStyle,
                    markers = mapMarkers,
                    interactive = false,
                )
            }
            mapMode && mapFallbackRes != 0 -> {
                Image(
                    painter = painterResource(mapFallbackRes),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            selectedBitmap != null -> {
                Image(
                    bitmap = selectedBitmap!!.asImageBitmap(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            activePresetRes != 0 -> {
                Image(
                    painter = painterResource(activePresetRes),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
            }
            else -> {
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(Brush.verticalGradient(listOf(Color(0xFF1A2A3A), Color(0xFF0B0E14)))),
                )
            }
        }

        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to Color.Transparent,
                        0.45f to Color.Black.copy(alpha = 0.15f),
                        1f to Color.Black.copy(alpha = 0.75f),
                    ),
                ),
        )
        Box(
            Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = 0.6f),
                        0.28f to Color.Transparent,
                    ),
                ),
        )

        Column(
            Modifier
                .align(Alignment.TopStart)
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(top = topInset + 56.dp),
        ) {
            Text(
                text = currentTitle,
                color = Color.White.copy(alpha = 0.95f),
                fontSize = 30.sp,
                lineHeight = 36.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 3.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.clickable(enabled = !capturing && onTitleChanged != null) {
                    titleDraft = currentTitle
                },
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = dateTimeLabel,
                color = Color.White.copy(alpha = 0.82f),
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                letterSpacing = 1.sp,
            )
        }

        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = bottomInset + 20.dp),
        ) {
            if (stats.isNotEmpty()) {
                CheckInStatsRow(stats)
                Spacer(Modifier.height(18.dp))
            }
            if (addressLabel.isNotBlank()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.LocationOn,
                        contentDescription = null,
                        tint = Color.White.copy(alpha = 0.88f),
                        modifier = Modifier.size(15.dp),
                    )
                    Text(
                        text = addressLabel,
                        color = Color.White.copy(alpha = 0.92f),
                        fontSize = 13.sp,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Spacer(Modifier.height(6.dp))
            }
            Text(
                text = coordinateLabel,
                color = Color.White.copy(alpha = 0.65f),
                fontSize = 12.sp,
                letterSpacing = 0.6.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(16.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(44.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (!capturing) {
                    CheckInCircleButton(
                        icon = if (mapMode) Icons.Default.Photo else Icons.Default.Map,
                        description = "Toggle Background",
                    ) { mapMode = !mapMode }

                    if (showBackgroundSwitcher && !mapMode && effectivePresets.size > 1) {
                        Row(
                            modifier = Modifier
                                .glassSurface(
                                    shape = CircleShape,
                                    surfaceColor = Color(0xFF1C1E24),
                                    fillAlpha = 0.42f,
                                )
                                .padding(horizontal = 8.dp, vertical = 5.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            effectivePresets.forEachIndexed { idx, resId ->
                                val isSelected = selectedBitmap == null && idx == selectedPresetIndex
                                Image(
                                    painter = painterResource(resId),
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(28.dp)
                                        .clip(CircleShape)
                                        .border(
                                            width = if (isSelected) 2.dp else 0.75.dp,
                                            color = if (isSelected) Color.White else Color.White.copy(alpha = 0.35f),
                                            shape = CircleShape,
                                        )
                                        .clickable {
                                            photoUriString = null
                                            selectedBitmap = null
                                            selectedPresetIndex = idx
                                        },
                                )
                            }
                        }
                    }

                    CheckInCircleButton(
                        icon = Icons.Default.Share,
                        description = "Share",
                    ) {
                        val region = captureBounds ?: return@CheckInCircleButton
                        menuOpen = false
                        capturing = true
                        scope.launch {
                            try {
                                // Wait for Compose recomposition AND RenderThread/SurfaceFlinger
                                // to present the button-free frame before PixelCopy reads the Surface.
                                withFrameNanos { }
                                withFrameNanos { }
                                delay(100)
                                withFrameNanos { }
                                val captured = captureWindowRegion(window, region)
                                if (captured != null) {
                                    onShareBitmap(captured)
                                } else {
                                    onShareFailed?.invoke()
                                }
                            } finally {
                                capturing = false
                            }
                        }
                    }
                }
            }
        }

        if (!capturing) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .padding(top = topInset),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                CheckInCircleButton(Icons.Default.Close, "Close", onClick = onClose)
                if (!mapMode && !menuOpen) {
                    CheckInCircleButton(Icons.Default.CameraAlt, "Photo Options") { menuOpen = true }
                }
            }
        }

        if (menuOpen && !mapMode && !capturing) {
            Box(
                Modifier
                    .fillMaxSize()
                    .clickable(interactionSource = null, indication = null) { menuOpen = false },
            )
            Column(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = topInset, end = 20.dp)
                    .width(210.dp)
                    .glassSurface(
                        shape = RoundedCornerShape(22.dp),
                        surfaceColor = if (palette.isLight) Color(0xFFFFFCF5) else Color(0xFF23252A),
                        fillAlpha = 0.92f,
                        panel = true,
                    )
                    .padding(vertical = 6.dp),
            ) {
                CheckInMenuRow(Icons.Default.CameraAlt, labels.takePhoto) {
                    menuOpen = false
                    openSystemCamera(false)
                }
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    thickness = 0.5.dp,
                    color = palette.divider,
                )
                CheckInMenuRow(Icons.Default.CameraFront, labels.selfie) {
                    menuOpen = false
                    openSystemCamera(true)
                }
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 16.dp),
                    thickness = 0.5.dp,
                    color = palette.divider,
                )
                CheckInMenuRow(Icons.Default.Photo, labels.chooseFromGallery) {
                    menuOpen = false
                    galleryLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                }
            }
        }
    }

    titleDraft?.let { draft ->
        AlertDialog(
            onDismissRequest = { titleDraft = null },
            containerColor = palette.surface,
            title = { Text(labels.editTitle, color = palette.onSurface) },
            text = {
                TextField(
                    value = draft,
                    onValueChange = { titleDraft = it },
                    singleLine = true,
                    placeholder = { if (defaultTitlePlaceholder.isNotBlank()) Text(defaultTitlePlaceholder) },
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val trimmed = draft.trim()
                    currentTitle = trimmed.ifBlank { defaultTitlePlaceholder }
                    onTitleChanged?.invoke(trimmed)
                    titleDraft = null
                }) { Text(labels.save, color = palette.accent) }
            },
            dismissButton = {
                TextButton(onClick = { titleDraft = null }) { Text(labels.cancel, color = palette.onSurfaceSecondary) }
            },
        )
    }
}

@Composable
private fun CheckInStatsRow(stats: List<SportCheckInStat>) {
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val gap = if (maxWidth < 310.dp) 8.dp else 16.dp
        val count = stats.size.coerceAtLeast(1)
        val cellWidthPx = with(LocalDensity.current) { ((maxWidth - gap * (count - 1)) / count).toPx() }
        val baseStyle = TextStyle(fontSize = 30.sp, fontWeight = FontWeight.Bold)
        val widest = stats.maxOf { measurer.measure(it.formattedText(30f), baseStyle, maxLines = 1).size.width }.coerceAtLeast(1)
        val sizeSp = (30f * cellWidthPx / widest).coerceIn(20f, 30f)
        Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
            stats.forEach { stat ->
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = stat.label,
                        color = Color.White.copy(alpha = 0.7f),
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = stat.formattedText(sizeSp),
                        color = Color.White,
                        fontSize = sizeSp.sp,
                        lineHeight = 40.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

@Composable
private fun CheckInCircleButton(icon: ImageVector, description: String, onClick: () -> Unit) {
    GlassCircleButton(
        onClick = onClick,
        surfaceColor = Color(0xFF1C1E24),
        fillAlpha = 0.42f,
    ) {
        Icon(icon, contentDescription = description, modifier = Modifier.size(22.dp), tint = Color.White)
    }
}

@Composable
private fun CheckInMenuRow(icon: ImageVector, label: String, onClick: () -> Unit) {
    val palette = LocalSportPalette.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp), tint = palette.onSurface)
        Text(
            text = label,
            color = palette.onSurface,
            fontSize = 16.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

private fun decodeBitmap(context: Context, uri: Uri): Bitmap? = runCatching {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
            val side = maxOf(info.size.width, info.size.height)
            if (side > 2400) {
                decoder.setTargetSize(
                    (info.size.width * 2400L / side).toInt().coerceAtLeast(1),
                    (info.size.height * 2400L / side).toInt().coerceAtLeast(1),
                )
            }
        }
    } else {
        val resolver = context.contentResolver
        val info = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, info) }
        var sample = 1
        while (maxOf(info.outWidth, info.outHeight) / sample > 2400) sample *= 2
        val bitmap = resolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
        } ?: return@runCatching null
        val exif = runCatching { resolver.openInputStream(uri)?.use { ExifInterface(it) } }.getOrNull()
        val orientation = exif?.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        val matrix = Matrix().apply {
            when (orientation) {
                ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> setScale(-1f, 1f)
                ExifInterface.ORIENTATION_ROTATE_180 -> setRotate(180f)
                ExifInterface.ORIENTATION_FLIP_VERTICAL -> setScale(1f, -1f)
                ExifInterface.ORIENTATION_TRANSPOSE -> { setRotate(90f); postScale(-1f, 1f) }
                ExifInterface.ORIENTATION_ROTATE_90 -> setRotate(90f)
                ExifInterface.ORIENTATION_TRANSVERSE -> { setRotate(-90f); postScale(-1f, 1f) }
                ExifInterface.ORIENTATION_ROTATE_270 -> setRotate(270f)
            }
        }
        if (matrix.isIdentity) bitmap else Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }
}.getOrNull()

private suspend fun captureWindowRegion(window: Window, region: Rect): Bitmap? =
    suspendCancellableCoroutine { continuation ->
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            continuation.resume(null)
            return@suspendCancellableCoroutine
        }
        val rect = android.graphics.Rect(
            region.left.roundToInt(),
            region.top.roundToInt(),
            region.right.roundToInt(),
            region.bottom.roundToInt(),
        )
        if (rect.isEmpty) {
            continuation.resume(null)
            return@suspendCancellableCoroutine
        }
        val bitmap = createBitmap(rect.width(), rect.height())
        runCatching {
            PixelCopy.request(
                window,
                rect,
                bitmap,
                { result ->
                    if (result == PixelCopy.SUCCESS && continuation.isActive) {
                        continuation.resume(bitmap)
                    } else {
                        bitmap.recycle()
                        if (continuation.isActive) continuation.resume(null)
                    }
                },
                Handler(Looper.getMainLooper()),
            )
        }.onFailure {
            bitmap.recycle()
            if (continuation.isActive) continuation.resume(null)
        }
    }
