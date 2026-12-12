package com.robining.games.sportui.map

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import com.robining.games.map.MapMarkerIcon
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.sin

/** Red teardrop with the tip at 90% of the bitmap height. */
@Composable
internal fun rememberAltitudePin(): MapMarkerIcon {
    val pixels = with(LocalDensity.current) { 36.dp.roundToPx().coerceAtLeast(30) }
    val bitmap = remember(pixels) {
        val side = pixels.toFloat()
        val ring = 2.2f * side / 30f
        val top = ring / 2f
        val tip = side * .9f - ring / 2f
        val radius = (tip - top) * .8f / 2f
        val cy = top + radius
        val angle = asin((radius / (tip - cy)).toDouble())
        val sweep = Math.PI + 2 * angle
        val path = Path().apply {
            moveTo(side / 2f, tip)
            for (i in 0..90) {
                val a = angle - sweep * i / 90
                lineTo(side / 2f + radius * cos(a).toFloat(), cy + radius * sin(a).toFloat())
            }
            close()
        }
        Bitmap.createBitmap(side.toInt(), side.toInt(), Bitmap.Config.ARGB_8888).also { result ->
            val canvas = Canvas(result)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                style = Paint.Style.STROKE
                strokeWidth = ring
                strokeJoin = Paint.Join.ROUND
            }
            canvas.drawPath(path, paint)
            paint.style = Paint.Style.FILL
            paint.color = Color.rgb(255, 59, 48)
            canvas.drawPath(path, paint)
            paint.color = Color.WHITE
            canvas.drawCircle(side / 2f, cy, radius * .36f, paint)
        }
    }
    return remember(bitmap) { MapMarkerIcon.BitmapImage(bitmap) }
}
