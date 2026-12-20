package com.robining.games.sportui.settings

import kotlin.math.min
import kotlin.math.roundToInt

/** Source pixels visible inside the frame. Both the preview and the exported image use these bounds. */
internal data class PhotoCrop(val x: Int, val y: Int, val width: Int, val height: Int) {
    fun move(
        sourceWidth: Int, sourceHeight: Int, ratio: Float, zoom: Float,
        dx: Float = 0f, dy: Float = 0f, focusX: Float = .5f, focusY: Float = .5f,
    ): PhotoCrop {
        val base = min(sourceWidth.toFloat(), sourceHeight * ratio)
        val w = (base / zoom).roundToInt().coerceIn(1, sourceWidth)
        val h = (base / ratio / zoom).roundToInt().coerceIn(1, sourceHeight)
        return PhotoCrop(
            (x + (width - w) * focusX - dx * w).roundToInt().coerceIn(0, sourceWidth - w),
            (y + (height - h) * focusY - dy * h).roundToInt().coerceIn(0, sourceHeight - h),
            w, h
        )
    }
}
