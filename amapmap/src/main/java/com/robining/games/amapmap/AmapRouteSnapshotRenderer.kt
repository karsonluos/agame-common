package com.robining.games.amapmap

import android.graphics.Bitmap
import android.graphics.Color
import com.robining.games.map.MapCoordinate
import com.robining.games.map.MapSnapshotRenderer

/** Lightweight offscreen fallback for history thumbnails; antimeridian-safe, preserves aspect ratio. */
internal object AmapRouteSnapshotRenderer {
    fun render(points: List<MapCoordinate>, width: Int, height: Int): Bitmap? =
        MapSnapshotRenderer.renderVectorThumbnail(
            points = points,
            width = width,
            height = height,
            backgroundColorArgb = Color.rgb(239, 244, 239),
            strokeColorArgb = Color.rgb(24, 120, 78),
            outlineColorArgb = null,
            paddingRatio = 0.12f,
            strokeWidthPx = 8f,
        )
}
