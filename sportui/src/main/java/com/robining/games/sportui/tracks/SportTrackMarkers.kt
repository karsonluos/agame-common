package com.robining.games.sportui.tracks

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import com.robining.games.map.MapCoordinate
import com.robining.games.map.MapMarker
import com.robining.games.map.MapMarkerIcon
import kotlin.math.roundToInt

/**
 * Shared track start / end map markers aligned with MyTracks:
 * - Start: 32dp white circular plate + green core (#33C759) + white pennant flag.
 * - End: 32dp white rounded-square plate + red core (#FF3B30) + white checkered finish flag.
 */
object SportTrackMarkers {
    const val ID_START = "sportui-track-start"
    const val ID_END = "sportui-track-end"

    private val badgeCache = mutableMapOf<Pair<Boolean, Int>, Bitmap>()

    fun endpointBitmap(context: Context, start: Boolean): Bitmap {
        val densityBucket = (context.resources.displayMetrics.density * 100f).roundToInt()
        val key = start to densityBucket
        badgeCache[key]?.takeUnless { it.isRecycled }?.let { return it }

        val side = (32f * context.resources.displayMetrics.density).roundToInt().coerceAtLeast(32)
        val bitmap = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.scale(side / 32f, side / 32f)

        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
        val plate = RectF(2.5f, 2f, 29.5f, 29f)
        if (start) canvas.drawOval(plate, paint) else canvas.drawRoundRect(plate, 7f, 7f, paint)

        paint.color = if (start) Color.rgb(51, 199, 89) else Color.rgb(255, 59, 48)
        val core = RectF(5.5f, 5f, 26.5f, 26f)
        if (start) canvas.drawOval(core, paint) else canvas.drawRoundRect(core, 5f, 5f, paint)

        paint.color = Color.WHITE
        paint.strokeWidth = 1.4f
        canvas.drawLine(12f, 10f, 12f, 23f, paint)
        if (start) {
            val flag = Path().apply {
                moveTo(12f, 10f)
                lineTo(21f, 10f)
                lineTo(19f, 16f)
                lineTo(12f, 16f)
                close()
            }
            canvas.drawPath(flag, paint)
        } else {
            for (row in 0..2) {
                for (col in 0..3) {
                    if ((row + col) % 2 == 0) {
                        canvas.drawRect(
                            12f + col * 2f,
                            10f + row * 2f,
                            14f + col * 2f,
                            12f + row * 2f,
                            paint,
                        )
                    }
                }
            }
        }
        badgeCache[key] = bitmap
        return bitmap
    }

    fun startMarker(
        context: Context,
        coordinate: MapCoordinate,
        id: String = ID_START,
        zIndex: Float = 2f,
    ): MapMarker = MapMarker(
        id = id,
        coordinate = coordinate,
        icon = MapMarkerIcon.BitmapImage(endpointBitmap(context, start = true)),
        zIndex = zIndex,
    )

    fun endMarker(
        context: Context,
        coordinate: MapCoordinate,
        id: String = ID_END,
        zIndex: Float = 2f,
    ): MapMarker = MapMarker(
        id = id,
        coordinate = coordinate,
        icon = MapMarkerIcon.BitmapImage(endpointBitmap(context, start = false)),
        zIndex = zIndex,
    )

    /**
     * Builds start (and optionally end) markers for a track coordinate list.
     * Pass `includeEnd = false` during active live recording so the end badge does not overlap the live puck.
     */
    fun routeEndpoints(
        context: Context,
        coordinates: List<MapCoordinate>,
        includeEnd: Boolean = true,
        idPrefix: String = "sportui-track",
        zIndex: Float = 2f,
    ): List<MapMarker> {
        val valid = coordinates.filter { it.isValid() }
        val start = valid.firstOrNull() ?: return emptyList()
        val end = valid.lastOrNull()
        return buildList {
            add(startMarker(context, start, id = "$idPrefix-start", zIndex = zIndex))
            if (includeEnd && end != null && (end.latitude != start.latitude || end.longitude != start.longitude)) {
                add(endMarker(context, end, id = "$idPrefix-end", zIndex = zIndex))
            }
        }
    }
}
