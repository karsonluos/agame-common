package com.robining.games.sportui.camera

import android.Manifest
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.location.Geocoder
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FlipCameraAndroid
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.robining.games.sportui.glass.glassSurface
import com.robining.games.sportui.i18n.sportWatermarkCameraLabels
import dev.chrisbanes.haze.HazeState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine
import kotlin.math.roundToInt

data class SportWatermarkCaptureResult(
    val appFile: File?,
    val savedToGallery: Boolean,
    val latitude: Double?,
    val longitude: Double?,
    val timestampMillis: Long,
)

/**
 * 通用实时取景水印相机页面（基于 CameraX，对齐 iOS `WatermarkCameraViewController` 与鸿蒙 `SportWatermarkCameraView`）。
 *
 * - 5 档场景（无水印 / 时间地点 / 考勤打卡 / 工程记录 / 特色水印），菜单位于快门上方
 * - 水印可自由拖动，预览位置与原图烧录位置归一化对齐
 * - 支持一键翻转前后摄、直接烧录并保存到系统相册及可选 App 私有目录
 */
@Composable
fun SportWatermarkCameraScreen(
    latitude: Double?,
    longitude: Double?,
    altitudeMeters: Double? = null,
    speedMps: Double? = null,
    address: String? = null,
    labels: SportWatermarkCameraLabels = sportWatermarkCameraLabels(),
    galleryAlbumName: String = "SportWatermark",
    filePrefix: String = "wm",
    saveAppCopyDir: File? = null,
    saveToGallery: Boolean = true,
    onRequestCameraPermission: (() -> Unit)? = null,
    onPhotoCaptured: (SportWatermarkCaptureResult) -> Unit = {},
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val hudState = remember { HazeState() }
    val density = LocalDensity.current

    var granted by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    var requestedOnce by remember { mutableStateOf(false) }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { isGranted ->
        granted = isGranted
    }

    fun requestCameraAccess() {
        if (onRequestCameraPermission != null) {
            onRequestCameraPermission()
        } else if (!requestedOnce) {
            requestedOnce = true
            permissionLauncher.launch(Manifest.permission.CAMERA)
        } else {
            runCatching {
                context.startActivity(
                    Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", context.packageName, null),
                    ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
        }
    }

    LifecycleResumeEffect(context) {
        granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        onPauseOrDispose { }
    }

    var style by remember { mutableStateOf(SportWatermarkStyle.NONE) }
    var showStyles by remember { mutableStateOf(false) }
    var lensFacing by remember { mutableIntStateOf(CameraSelector.LENS_FACING_BACK) }
    var previewView by remember { mutableStateOf<PreviewView?>(null) }
    var imageCapture by remember { mutableStateOf<ImageCapture?>(null) }
    var cameraProvider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
    var cameraUnavailable by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var resolvedAddress by remember { mutableStateOf("") }
    var now by remember { mutableStateOf(Date()) }
    var watermarkOffset by remember { mutableStateOf<Offset?>(null) }
    var watermarkSize by remember { mutableStateOf(IntSize.Zero) }

    DisposableEffect(Unit) {
        onDispose {
            cameraProvider?.unbindAll()
        }
    }

    LaunchedEffect(Unit) {
        if (!granted) {
            requestedOnce = true
            if (onRequestCameraPermission != null) {
                onRequestCameraPermission()
            } else {
                permissionLauncher.launch(Manifest.permission.CAMERA)
            }
        }
    }

    LaunchedEffect(latitude, longitude, address) {
        if (address != null) {
            resolvedAddress = address
            return@LaunchedEffect
        }
        val lat = latitude ?: return@LaunchedEffect
        val lng = longitude ?: return@LaunchedEffect
        if (!lat.isFinite() || !lng.isFinite()) return@LaunchedEffect
        resolvedAddress = withContext(Dispatchers.IO) {
            runCatching {
                @Suppress("DEPRECATION")
                Geocoder(context, Locale.getDefault()).getFromLocation(lat, lng, 1)
                    ?.firstOrNull()?.getAddressLine(0)
            }.getOrNull().orEmpty()
        }
    }

    LaunchedEffect(style) {
        if (style == SportWatermarkStyle.NONE) return@LaunchedEffect
        while (true) {
            now = Date()
            delay(1_000L)
        }
    }

    LaunchedEffect(granted, lensFacing, previewView) {
        if (!granted) return@LaunchedEffect
        val view = previewView ?: return@LaunchedEffect
        cameraUnavailable = false
        val provider = awaitCameraProvider(context)
        cameraProvider = provider
        runCatching {
            provider.unbindAll()
            val preview = Preview.Builder().build().also { it.surfaceProvider = view.surfaceProvider }
            val capture = ImageCapture.Builder()
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                .build()
            provider.bindToLifecycle(
                lifecycleOwner,
                CameraSelector.Builder().requireLensFacing(lensFacing).build(),
                preview,
                capture,
            )
            imageCapture = capture
        }.onFailure {
            cameraUnavailable = true
            imageCapture = null
        }
    }

    val hasValidCoord = latitude != null && longitude != null && latitude.isFinite() && longitude.isFinite()
    val watermarkContext = SportWatermarkContext(
        date = now,
        address = resolvedAddress,
        altitudeMeters = altitudeMeters?.takeIf { it.isFinite() } ?: 0.0,
        speedMps = speedMps?.takeIf { it.isFinite() && it >= 0.0 } ?: 0.0,
        latitude = latitude?.takeIf { it.isFinite() } ?: 0.0,
        longitude = longitude?.takeIf { it.isFinite() } ?: 0.0,
    )

    BoxWithConstraints(Modifier.fillMaxSize().background(Color.Black)) {
        val widthPx = constraints.maxWidth
        val heightPx = constraints.maxHeight
        val bottomReserve = with(density) { 220.dp.toPx() }
        val edge = with(density) { 4.dp.toPx() }

        if (granted && !cameraUnavailable) {
            AndroidView(
                factory = { ctx ->
                    PreviewView(ctx).apply {
                        scaleType = PreviewView.ScaleType.FILL_CENTER
                        implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                        previewView = this
                    }
                },
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    if (!granted) labels.cameraPermissionMessage else labels.cameraUnavailable,
                    color = Color.White.copy(alpha = .85f),
                    fontSize = 15.sp,
                )
                if (!granted) {
                    Box(Modifier.align(Alignment.BottomCenter).padding(bottom = 260.dp)) {
                        Text(
                            labels.openSettings,
                            color = Color.White,
                            fontSize = 14.sp,
                            modifier = Modifier
                                .background(Color.White.copy(alpha = .18f), RoundedCornerShape(50))
                                .clickable { requestCameraAccess() }
                                .padding(horizontal = 18.dp, vertical = 9.dp),
                        )
                    }
                }
            }
        }

        if (style != SportWatermarkStyle.NONE && !cameraUnavailable) {
            AndroidView(
                factory = { ctx ->
                    SportWatermarkView(ctx).also { it.render(style, watermarkContext, widthPx, labels) }
                },
                update = { view ->
                    view.render(style, watermarkContext, widthPx, labels)
                    view.onDrag = { dx, dy ->
                        val current = watermarkOffset
                        if (current != null) {
                            val x = (current.x + dx).coerceIn(edge, (widthPx - watermarkSize.width - edge).coerceAtLeast(edge))
                            val y = (current.y + dy).coerceIn(edge, (heightPx - bottomReserve - watermarkSize.height).coerceAtLeast(edge))
                            watermarkOffset = Offset(x, y)
                        }
                    }
                },
                modifier = Modifier
                    .offset {
                        val current = watermarkOffset
                        if (current == null) IntOffset(0, heightPx)
                        else IntOffset(current.x.roundToInt(), current.y.roundToInt())
                    }
                    .onSizeChanged { size ->
                        watermarkSize = size
                        val current = watermarkOffset
                        val defaultX = 24 * density.density
                        val defaultY = heightPx - bottomReserve - size.height.toFloat()
                        val x = (current?.x ?: defaultX).coerceIn(edge, (widthPx - size.width - edge).coerceAtLeast(edge))
                        val y = (current?.y ?: defaultY).coerceIn(edge, (heightPx - bottomReserve - size.height).coerceAtLeast(edge))
                        watermarkOffset = Offset(x, y)
                    },
            )
        }

        IconButton(
            onClick = onBack,
            modifier = Modifier
                .align(Alignment.TopStart)
                .statusBarsPadding()
                .padding(16.dp)
                .size(44.dp)
                .glassSurface(CircleShape, hudState, surfaceColor = Color.Black, fillAlpha = .35f),
        ) {
            Icon(Icons.Default.Close, labels.closeContentDescription, tint = Color.White)
        }

        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 148.dp),
        ) {
            Row(
                Modifier
                    .glassSurface(RoundedCornerShape(50), hudState, surfaceColor = Color.Black, fillAlpha = .35f)
                    .clickable { showStyles = true }
                    .padding(start = 18.dp, end = 14.dp, top = 9.dp, bottom = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(labels.titleFor(style), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.width(7.dp))
                Icon(Icons.Default.KeyboardArrowDown, null, tint = Color.White.copy(alpha = .85f), modifier = Modifier.size(18.dp))
            }
            DropdownMenu(
                expanded = showStyles,
                onDismissRequest = { showStyles = false },
                containerColor = Color(0xF21B1D21),
                shape = RoundedCornerShape(18.dp),
            ) {
                Text(
                    labels.selectScene,
                    color = Color.White.copy(alpha = .55f),
                    fontSize = 12.sp,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
                SportWatermarkStyle.entries.forEach { option ->
                    DropdownMenuItem(
                        text = { Text(labels.titleFor(option), color = Color.White, fontSize = 15.sp) },
                        trailingIcon = {
                            if (option == style) Icon(Icons.Default.Check, null, tint = Color.White, modifier = Modifier.size(18.dp))
                        },
                        onClick = {
                            showStyles = false
                            style = option
                            watermarkOffset = null
                        },
                    )
                }
            }
        }

        Box(
            Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 16.dp)
                .size(72.dp)
                .glassSurface(CircleShape, hudState, surfaceColor = Color.Black, fillAlpha = .35f)
                .clickable(enabled = granted && !saving && !cameraUnavailable) {
                    if (!saving) {
                        takeSportWatermarkPhoto(
                            context = context,
                            scope = scope,
                            capture = imageCapture,
                            style = style,
                            watermarkContext = watermarkContext,
                            labels = labels,
                            viewWidth = widthPx,
                            viewHeight = heightPx,
                            watermarkOffset = watermarkOffset,
                            galleryAlbumName = galleryAlbumName,
                            filePrefix = filePrefix,
                            saveAppCopyDir = saveAppCopyDir,
                            saveToGallery = saveToGallery,
                            latitude = latitude,
                            longitude = longitude,
                            onSaving = { saving = true },
                            onDone = { result ->
                                saving = false
                                val ok = result != null && (result.savedToGallery || result.appFile != null)
                                Toast.makeText(
                                    context,
                                    if (ok) labels.savedToast else labels.saveFailedToast,
                                    Toast.LENGTH_SHORT,
                                ).show()
                                if (result != null && ok) {
                                    onPhotoCaptured(result)
                                }
                            },
                        )
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size(72.dp).border(4.dp, Color.White, CircleShape))
        }

        IconButton(
            onClick = {
                lensFacing = if (lensFacing == CameraSelector.LENS_FACING_BACK) {
                    CameraSelector.LENS_FACING_FRONT
                } else {
                    CameraSelector.LENS_FACING_BACK
                }
                imageCapture = null
            },
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(end = 24.dp, bottom = 28.dp)
                .size(48.dp)
                .glassSurface(CircleShape, hudState, surfaceColor = Color.Black, fillAlpha = .35f),
        ) {
            Icon(Icons.Default.FlipCameraAndroid, labels.flipCameraContentDescription, tint = Color.White)
        }

        if (!hasValidCoord && style != SportWatermarkStyle.NONE) {
            Text(
                labels.locatingText,
                color = Color.White.copy(alpha = .7f),
                fontSize = 12.sp,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .statusBarsPadding()
                    .padding(top = 22.dp, end = 20.dp),
            )
        }
    }
}

private suspend fun awaitCameraProvider(context: Context): ProcessCameraProvider =
    suspendCoroutine { continuation ->
        val future = ProcessCameraProvider.getInstance(context)
        future.addListener({ continuation.resume(future.get()) }, ContextCompat.getMainExecutor(context))
    }

private val watermarkCaptureExecutor = Executors.newSingleThreadExecutor { runnable ->
    Thread(runnable, "sport-watermark-capture").apply { isDaemon = true }
}

private fun takeSportWatermarkPhoto(
    context: Context,
    scope: CoroutineScope,
    capture: ImageCapture?,
    style: SportWatermarkStyle,
    watermarkContext: SportWatermarkContext,
    labels: SportWatermarkCameraLabels,
    viewWidth: Int,
    viewHeight: Int,
    watermarkOffset: Offset?,
    galleryAlbumName: String,
    filePrefix: String,
    saveAppCopyDir: File?,
    saveToGallery: Boolean,
    latitude: Double?,
    longitude: Double?,
    onSaving: () -> Unit,
    onDone: (SportWatermarkCaptureResult?) -> Unit,
) {
    val useCase = capture ?: run { onDone(null); return }
    onSaving()
    useCase.takePicture(
        watermarkCaptureExecutor,
        object : ImageCapture.OnImageCapturedCallback() {
            override fun onCaptureSuccess(image: ImageProxy) {
                scope.launch {
                    val result = runCatching {
                        withContext(Dispatchers.Default) {
                            val raw = image.toBitmap()
                            val rotation = image.imageInfo.rotationDegrees.toFloat()
                            image.close()
                            val upright = if (rotation == 0f) {
                                raw
                            } else {
                                Bitmap.createBitmap(
                                    raw,
                                    0,
                                    0,
                                    raw.width,
                                    raw.height,
                                    Matrix().apply { postRotate(rotation) },
                                    true,
                                ).also {
                                    if (!raw.isRecycled) raw.recycle()
                                }
                            }
                            val cropped = cropBitmapToPreview(upright, viewWidth, viewHeight)
                            if (cropped !== upright && !upright.isRecycled) upright.recycle()
                            val burned = burnWatermark(
                                context = context,
                                source = cropped,
                                style = style,
                                watermarkContext = watermarkContext,
                                labels = labels,
                                viewWidth = viewWidth,
                                viewHeight = viewHeight,
                                watermarkOffset = watermarkOffset,
                            )
                            val ts = System.currentTimeMillis()
                            val (appFile, galleryOk) = withContext(Dispatchers.IO) {
                                val appCopy = saveAppCopyDir?.let { saveAppPhoto(it, filePrefix, ts, burned) }
                                val saved = if (saveToGallery) {
                                    saveBitmapToGallery(context, galleryAlbumName, filePrefix, ts, burned)
                                } else {
                                    false
                                }
                                appCopy to saved
                            }
                            if (!burned.isRecycled) burned.recycle()
                            SportWatermarkCaptureResult(
                                appFile = appFile,
                                savedToGallery = galleryOk,
                                latitude = latitude,
                                longitude = longitude,
                                timestampMillis = ts,
                            )
                        }
                    }.onFailure {
                        runCatching { image.close() }
                    }.getOrNull()
                    withContext(Dispatchers.Main) {
                        onDone(result)
                    }
                }
            }

            override fun onError(exception: ImageCaptureException) {
                scope.launch(Dispatchers.Main) {
                    Toast.makeText(
                        context,
                        exception.message ?: labels.saveFailedToast,
                        Toast.LENGTH_SHORT,
                    ).show()
                    onDone(null)
                }
            }
        },
    )
}

/**
 * 按预览视口比例对拍照原图做居中裁剪（对应 `PreviewView.ScaleType.FILL_CENTER`），
 * 确保保存/分享出的照片构图与全屏预览完全一致。
 */
private fun cropBitmapToPreview(source: Bitmap, viewWidth: Int, viewHeight: Int): Bitmap {
    if (viewWidth <= 0 || viewHeight <= 0 || source.width <= 0 || source.height <= 0) return source
    val imageAspect = source.width.toFloat() / source.height.toFloat()
    val viewAspect = viewWidth.toFloat() / viewHeight.toFloat()
    if (kotlin.math.abs(imageAspect - viewAspect) < 0.01f) return source
    val visible = visiblePhotoRect(imageAspect, viewAspect)
    val left = (visible.left * source.width).roundToInt().coerceIn(0, source.width - 1)
    val top = (visible.top * source.height).roundToInt().coerceIn(0, source.height - 1)
    val cropW = (visible.width() * source.width).roundToInt().coerceIn(1, source.width - left)
    val cropH = (visible.height() * source.height).roundToInt().coerceIn(1, source.height - top)
    return Bitmap.createBitmap(source, left, top, cropW, cropH)
}

private fun burnWatermark(
    context: Context,
    source: Bitmap,
    style: SportWatermarkStyle,
    watermarkContext: SportWatermarkContext,
    labels: SportWatermarkCameraLabels,
    viewWidth: Int,
    viewHeight: Int,
    watermarkOffset: Offset?,
): Bitmap {
    if (style == SportWatermarkStyle.NONE) return source
    val overlay = SportWatermarkView(context).apply {
        render(style, watermarkContext, source.width, labels)
    }
    overlay.measure(
        android.view.View.MeasureSpec.makeMeasureSpec(0, android.view.View.MeasureSpec.UNSPECIFIED),
        android.view.View.MeasureSpec.makeMeasureSpec(0, android.view.View.MeasureSpec.UNSPECIFIED),
    )
    val ow = overlay.measuredWidth.coerceAtLeast(1)
    val oh = overlay.measuredHeight.coerceAtLeast(1)
    overlay.layout(0, 0, ow, oh)
    val watermark = Bitmap.createBitmap(ow, oh, Bitmap.Config.ARGB_8888)
    overlay.draw(Canvas(watermark))

    val output = source.copy(Bitmap.Config.ARGB_8888, true)
    val margin = source.width * 0.05f
    val originX = if (viewWidth > 0) watermarkOffset?.x?.div(viewWidth.toFloat()) ?: -1f else -1f
    val originY = if (viewHeight > 0) watermarkOffset?.y?.div(viewHeight.toFloat()) ?: -1f else -1f
    val x: Float
    val y: Float
    if (originX < 0f || originY < 0f) {
        x = margin
        y = source.height - oh - margin
    } else {
        // source 已按预览视口居中裁剪，直接按归一化比例映射即可与预览位置像素级对齐
        x = originX * source.width
        y = originY * source.height
    }
    val px = x.coerceIn(margin, (source.width - ow - margin).coerceAtLeast(margin))
    val py = y.coerceIn(margin, (source.height - oh - margin).coerceAtLeast(margin))
    Canvas(output).drawBitmap(watermark, px, py, Paint(Paint.ANTI_ALIAS_FLAG))
    watermark.recycle()
    if (source !== output && !source.isRecycled) source.recycle()
    return output
}

private fun visiblePhotoRect(imageAspect: Float, viewAspect: Float): RectF {
    if (imageAspect > viewAspect) {
        val visW = viewAspect / imageAspect
        return RectF((1 - visW) / 2f, 0f, (1 + visW) / 2f, 1f)
    }
    val visH = imageAspect / viewAspect
    return RectF(0f, (1 - visH) / 2f, 1f, (1 + visH) / 2f)
}

private fun saveAppPhoto(directory: File, prefix: String, timestampMillis: Long, bitmap: Bitmap): File? =
    runCatching {
        directory.mkdirs()
        val file = File(directory, "${prefix}_$timestampMillis.jpg")
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.JPEG, 94, it) }
        file
    }.getOrNull()

private fun saveBitmapToGallery(
    context: Context,
    albumName: String,
    prefix: String,
    timestampMillis: Long,
    bitmap: Bitmap,
): Boolean = runCatching {
    val values = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, "$prefix-$timestampMillis.jpg")
        put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
        put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/$albumName")
    }
    val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        ?: return false
    context.contentResolver.openOutputStream(uri)?.use {
        bitmap.compress(Bitmap.CompressFormat.JPEG, 94, it)
    } ?: return false
    true
}.getOrDefault(false)
