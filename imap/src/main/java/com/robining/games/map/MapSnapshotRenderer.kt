package com.robining.games.map

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import com.robining.games.trajectory.geom.RouteGeometry
import com.robining.games.trajectory.model.TrajectoryPoint

public object MapSnapshotRenderer {
    public fun renderRoute(
        context: Context,
        points: List<MapCoordinate>,
        width: Int = 320,
        height: Int = 320,
        adapterId: String? = null,
        onResult: (Bitmap?) -> Unit,
    ): Unit = MapModule.adapter(adapterId).renderRouteSnapshot(
        context = context.applicationContext,
        points = points,
        width = width,
        height = height,
        onResult = onResult,
    )

    /**
     * Renders an antimeridian-safe, aspect-ratio-preserving offscreen vector thumbnail for adapters
     * that do not require an active GL surface when no live map view is mounted.
     */
    public fun renderVectorThumbnail(
        points: List<MapCoordinate>,
        width: Int,
        height: Int,
        backgroundColorArgb: Int,
        strokeColorArgb: Int,
        outlineColorArgb: Int? = null,
        paddingRatio: Float = 0.14f,
        strokeWidthPx: Float = (minOf(width, height) * 0.024f).coerceAtLeast(3f),
        outlineWidthPx: Float = (minOf(width, height) * 0.036f).coerceAtLeast(5f),
    ): Bitmap? {
        val valid = points.filter { it.isValid() }
        if (width <= 0 || height <= 0 || valid.isEmpty()) return null
        val preview = RouteGeometry.routePreview(
            valid.map { TrajectoryPoint(latitude = it.latitude, longitude = it.longitude) },
        ).flatten()
        if (preview.size < 2) return null
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(backgroundColorArgb)
        val pad = minOf(width, height) * paddingRatio.coerceIn(0f, 0.45f)
        val drawSide = (minOf(width, height) - pad * 2f).coerceAtLeast(1f)
        val offsetX = (width - drawSide) / 2f
        val offsetY = (height - drawSide) / 2f
        val path = Path()
        preview.forEachIndexed { index, pt ->
            val x = offsetX + (pt.x * drawSide).toFloat()
            val y = offsetY + (pt.y * drawSide).toFloat()
            if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        if (outlineColorArgb != null && outlineWidthPx > 0f) {
            canvas.drawPath(
                path,
                Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    color = outlineColorArgb
                    strokeWidth = outlineWidthPx
                    strokeCap = Paint.Cap.ROUND
                    strokeJoin = Paint.Join.ROUND
                },
            )
        }
        canvas.drawPath(
            path,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                color = strokeColorArgb
                strokeWidth = strokeWidthPx
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
            },
        )
        return bitmap
    }
}
