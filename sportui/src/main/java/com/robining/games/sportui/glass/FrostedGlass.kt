package com.robining.games.sportui.glass

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect

/** A stationary frosted surface for products that use a flat border or a gradient rim.
 * Only the background is blurred. Supply an opaque-enough fallback for unsupported renderers.
 */
fun Modifier.frostedGlassSurface(
    shape: Shape,
    hazeState: HazeState?,
    tint: Color,
    fallback: Color,
    border: Brush,
    blurRadius: Dp = 18.dp,
    borderWidth: Dp = 1.dp,
    sheen: Brush? = null,
    fallbackSheen: Brush? = sheen,
    enableLegacyBlur: Boolean = false,
): Modifier {
    val clipped = clip(shape)
    val base = if (hazeState == null) {
        val flat = clipped.background(fallback)
        if (fallbackSheen != null) flat.background(fallbackSheen) else flat
    } else {
        clipped.hazeEffect(
            state = hazeState,
            style = HazeStyle(
                backgroundColor = Color.Transparent,
                tints = if (sheen == null) listOf(HazeTint(tint))
                    else listOf(HazeTint(tint), HazeTint(brush = sheen)),
                blurRadius = blurRadius,
                noiseFactor = 0f,
                fallbackTint = HazeTint(fallback),
            ),
        ) {
            if (enableLegacyBlur) blurEnabled = true
        }
    }
    return base.border(borderWidth, border, shape)
}
