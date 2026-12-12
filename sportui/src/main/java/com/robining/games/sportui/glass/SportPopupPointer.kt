package com.robining.games.sportui.glass

import androidx.compose.runtime.State
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.unit.dp

internal val LocalSportPopupPointer = staticCompositionLocalOf { false }
internal data class PopupPointer(val anchorX: Float, val below: Boolean)

/** Keep the base clear of both rounded corners, even for an edge-clamped menu. */
internal fun pointerCenter(anchorX: Float, width: Float, inset: Float): Float =
    if (width <= inset * 2) width / 2 else anchorX.coerceIn(inset, width - inset)

internal fun Modifier.popupPointer(state: State<PopupPointer?>, color: Color): Modifier = drawBehind {
    val pointer = state.value ?: return@drawBehind
    val half = 9.dp.toPx()
    val x = pointerCenter(pointer.anchorX, size.width, 31.dp.toPx())
    val base = if (pointer.below) 0f else size.height
    val tip = base + (if (pointer.below) -7f else 7f).dp.toPx()
    drawPath(Path().apply {
        moveTo(x - half, base)
        lineTo(x, tip)
        lineTo(x + half, base)
        close()
    }, color)
}
