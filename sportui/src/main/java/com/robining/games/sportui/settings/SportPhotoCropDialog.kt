package com.robining.games.sportui.settings

import android.content.ContentResolver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.roundToInt

/** Writes a new JPEG only on confirmation. The host owns the output after onCropped returns. */
@Composable
fun SportPhotoCropDialog(
    source: Uri, avatar: Boolean, aspectRatio: Float, directory: File,
    title: String, cancel: String, done: String, failure: String,
    onDismiss: () -> Unit, onCropped: (File) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var bitmap by remember(source) { mutableStateOf<Bitmap?>(null) }
    var saving by remember { mutableStateOf(false) }
    val dismiss by rememberUpdatedState(onDismiss)
    val accept by rememberUpdatedState(onCropped)
    LaunchedEffect(source) {
        bitmap = withContext(Dispatchers.IO) {
            runCatching { decodePhoto(context.contentResolver, source) }.getOrNull()
        }
        if (bitmap == null) {
            Toast.makeText(context, failure, Toast.LENGTH_SHORT).show()
            dismiss()
        }
    }
    val ratio = if (avatar) 1f else aspectRatio
    Dialog(
        onDismissRequest = { if (!saving) dismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        Column(
            Modifier.fillMaxSize().background(Color.Black).safeDrawingPadding().padding(horizontal = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            val photo = bitmap
            if (photo == null || ratio <= 0f) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                return@Column
            }
            val image = remember(photo) { photo.asImageBitmap() }
            var zoom by remember(photo, ratio) { mutableFloatStateOf(1f) }
            var rect by remember(photo, ratio) {
                mutableStateOf(PhotoCrop(0, 0, photo.width, photo.height).move(photo.width, photo.height, ratio, 1f))
            }
            Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { dismiss() }, enabled = !saving) { Text(cancel, color = Color.White) }
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Text(title, color = Color.White, fontWeight = FontWeight.SemiBold, fontSize = 17.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                TextButton(enabled = !saving, onClick = {
                    if (saving) return@TextButton
                    saving = true
                    val selected = rect
                    scope.launch {
                        var output: File? = null
                        try {
                            withContext(Dispatchers.IO) {
                                directory.mkdirs()
                                val file = File.createTempFile(if (avatar) "avatar_" else "background_", ".jpg", directory)
                                output = file
                                writeCrop(photo, selected, if (avatar) 512 else 1600, file)
                            }
                            accept(checkNotNull(output))
                            output = null
                            dismiss()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            Toast.makeText(context, failure, Toast.LENGTH_SHORT).show()
                        } finally {
                            output?.delete()
                            saving = false
                        }
                    }
                }) {
                    if (saving) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    else Text(done, fontWeight = FontWeight.Bold, color = Color(0xFF66BCFF))
                }
            }
            Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                val shape = if (avatar) CircleShape else RectangleShape
                Canvas(
                    Modifier.aspectRatio(ratio).clip(shape).border(1.dp, Color.White, shape)
                        .pointerInput(photo, ratio, saving) {
                            if (!saving) detectTransformGestures { center, pan, scale, _ ->
                                zoom = (zoom * scale).coerceIn(1f, 6f)
                                rect = rect.move(photo.width, photo.height, ratio, zoom,
                                    pan.x / size.width, pan.y / size.height, center.x / size.width, center.y / size.height)
                            }
                        }
                ) {
                    drawImage(image, srcOffset = IntOffset(rect.x, rect.y), srcSize = IntSize(rect.width, rect.height),
                        dstSize = IntSize(size.width.roundToInt(), size.height.roundToInt()))
                }
            }
            Row(Modifier.widthIn(max = 420.dp).padding(vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("−", color = Color.White, fontSize = 20.sp)
                Slider(value = zoom, onValueChange = {
                    zoom = it
                    rect = rect.move(photo.width, photo.height, ratio, zoom)
                }, valueRange = 1f..6f, enabled = !saving, modifier = Modifier.weight(1f).padding(horizontal = 12.dp),
                    colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = Color(0xFF66BCFF)))
                Text("+", color = Color.White, fontSize = 20.sp)
            }
        }
    }
}

private fun decodePhoto(resolver: ContentResolver, uri: Uri): Bitmap {
    fun open() = checkNotNull(resolver.openInputStream(uri))
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    open().use { BitmapFactory.decodeStream(it, null, options) }
    require(options.outWidth > 0 && options.outHeight > 0)
    while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize.coerceAtLeast(1) > 2560) {
        options.inSampleSize = options.inSampleSize.coerceAtLeast(1) * 2
    }
    options.inJustDecodeBounds = false
    val bitmap = open().use { checkNotNull(BitmapFactory.decodeStream(it, null, options)) }
    val exif = runCatching { open().use { ExifInterface(it) } }.getOrNull() ?: return bitmap
    if (!exif.isFlipped && exif.rotationDegrees == 0) return bitmap
    val matrix = Matrix().apply {
        if (exif.isFlipped) postScale(-1f, 1f)
        postRotate(exif.rotationDegrees.toFloat())
    }
    return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
}

private fun writeCrop(bitmap: Bitmap, rect: PhotoCrop, limit: Int, file: File) {
    val scale = minOf(1f, limit.toFloat() / maxOf(rect.width, rect.height))
    val result = Bitmap.createBitmap((rect.width * scale).roundToInt().coerceAtLeast(1),
        (rect.height * scale).roundToInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
    try {
        val src = android.graphics.Rect(rect.x, rect.y, rect.x + rect.width, rect.y + rect.height)
        val dst = android.graphics.Rect(0, 0, result.width, result.height)
        android.graphics.Canvas(result).drawBitmap(bitmap, src, dst, android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG))
        file.outputStream().use { check(result.compress(Bitmap.CompressFormat.JPEG, 92, it)) }
    } finally {
        result.recycle()
    }
}
