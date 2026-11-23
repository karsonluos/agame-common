package com.robining.games.googlemap

import android.graphics.Bitmap
import android.graphics.Color
import com.robining.games.map.MapCoordinate
import com.robining.games.map.MapSnapshotRenderer

/** Lightweight offscreen vector snapshot for Google Maps adapter when no live MapView is active. */
internal object GoogleRouteSnapshotRenderer {
    fun render(points: List<MapCoordinate>, width: Int, height: Int): Bitmap? =
        MapSnapshotRenderer.renderVectorThumbnail(
            points = points,
            width = width,
            height = height,
            backgroundColorArgb = Color.parseColor("#EEF3F9"),
            strokeColorArgb = Color.parseColor("#2563EB"),
            outlineColorArgb = Color.WHITE,
            paddingRatio = 0.14f,
            strokeWidthPx = (minOf(width, height) * 0.020f).coerceAtLeast(3f),
            outlineWidthPx = (minOf(width, height) * 0.032f).coerceAtLeast(5f),
        )
}
