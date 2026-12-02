package com.robining.games.sportui.telemetry

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.robining.games.sportui.theme.LocalSportPalette
import java.util.Locale

data class SportGForceState(
    val displayX: Float = 0f,
    val displayY: Float = 0f,
    val curMagnitude: Float = 0f,
    val maxMagnitude: Float = 0f,
    val trailPoints: List<Pair<Float, Float>> = emptyList(),
)

/**
 * G-Force scatter & peak/live readout card supporting dark/light [LocalSportPalette].
 */
@Composable
fun SportGForceCard(
    state: SportGForceState,
    modifier: Modifier = Modifier,
    maxLabel: String = "MAX",
    liveLabel: String = "LIVE",
    locked: Boolean = false,
    previewUnlocked: Boolean = false,
    accentColor: Color = Color(0xFFFF3B30),
    onResetMax: (() -> Unit)? = null,
    onLockedClick: (() -> Unit)? = null,
) {
    val palette = LocalSportPalette.current
    val showLiveValues = !locked || previewUnlocked
    val narrow = LocalConfiguration.current.screenWidthDp < 350
    val cardBase = modifier
        .fillMaxWidth()
        .height(160.dp)
        .clip(RoundedCornerShape(16.dp))
        .background(if (palette.isLight) palette.surface else palette.surfaceAlt)
    val clickableModifier = if (locked && onLockedClick != null) {
        cardBase.clickable(role = Role.Button, onClick = onLockedClick)
    } else {
        cardBase
    }

    Box(clickableModifier) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(maxLabel, color = palette.onSurfaceSecondary, fontSize = 11.sp)
                GForceReadout(
                    value = if (showLiveValues) state.maxMagnitude else 0f,
                    narrow = narrow,
                    accentColor = accentColor,
                    onReset = onResetMax.takeUnless { locked },
                )
            }
            Canvas(Modifier.size(if (narrow) 110.dp else 124.dp)) {
                val radius = size.minDimension / 2f - 1.5.dp.toPx()
                val grid = palette.onSurface.copy(alpha = 0.14f)
                for (fraction in listOf(1f / 3f, 2f / 3f)) {
                    drawCircle(grid, radius * fraction, style = Stroke(1.5.dp.toPx()))
                }
                drawLine(grid, center - Offset(radius, 0f), center + Offset(radius, 0f), 1.dp.toPx())
                drawLine(grid, center - Offset(0f, radius), center + Offset(0f, radius), 1.dp.toPx())
                drawCircle(palette.onSurface, radius, style = Stroke(3.dp.toPx()))

                fun point(x: Float, y: Float) =
                    center + Offset(x.coerceIn(-1f, 1f), -y.coerceIn(-1f, 1f)) * (radius * 0.85f)

                if (showLiveValues && state.trailPoints.isNotEmpty()) {
                    state.trailPoints.forEachIndexed { index, (x, y) ->
                        drawCircle(
                            color = accentColor.copy(alpha = 0.45f * (index + 1) / state.trailPoints.size),
                            radius = radius * 0.10f,
                            center = point(x, y),
                        )
                    }
                }
                val live = if (showLiveValues) point(state.displayX, state.displayY) else center
                drawCircle(accentColor, radius * 0.15f, live)
            }
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(liveLabel, color = palette.onSurfaceSecondary, fontSize = 11.sp)
                GForceReadout(
                    value = if (showLiveValues) state.curMagnitude else 0f,
                    narrow = narrow,
                    accentColor = accentColor,
                )
            }
        }
        if (locked) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(10.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(accentColor.copy(alpha = 0.16f))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Icon(Icons.Default.Lock, contentDescription = "PRO", tint = accentColor, modifier = Modifier.size(12.dp))
                    Text("PRO", color = accentColor, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun GForceReadout(
    value: Float,
    narrow: Boolean,
    accentColor: Color,
    onReset: (() -> Unit)? = null,
) {
    val palette = LocalSportPalette.current
    Row(
        modifier = if (onReset != null) Modifier.clickable(role = Role.Button, onClick = onReset) else Modifier,
        horizontalArrangement = Arrangement.spacedBy(3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = String.format(Locale.getDefault(), "%.2f", value),
            color = palette.onSurface,
            fontSize = if (narrow) 19.sp else 24.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.alignByBaseline(),
        )
        Text(
            text = "g",
            color = accentColor,
            fontSize = 13.sp,
            modifier = Modifier.alignByBaseline(),
        )
        if (onReset != null) {
            Icon(
                imageVector = Icons.Default.Refresh,
                contentDescription = "Reset",
                tint = palette.onSurfaceSecondary,
                modifier = Modifier.size(14.dp),
            )
        }
    }
}
