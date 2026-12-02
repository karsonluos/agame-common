package com.robining.games.sportui.telemetry

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.OpenInFull
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.robining.games.sportui.theme.LocalSportPalette

/**
 * Live speed or altitude sparkline trend card with gradient area fill, live endpoint dot,
 * and optional fullscreen expand action.
 */
@Composable
fun SportTrendChartCard(
    samples: List<Float>,
    modifier: Modifier = Modifier,
    lineColor: Color = Color(0xFFFF2727),
    height: Dp = 138.dp,
    clampToZeroFloor: Boolean = true,
    expandContentDescription: String = "Expand",
    onExpand: (() -> Unit)? = null,
) {
    val palette = LocalSportPalette.current
    val cleaned = samples.map { value ->
        when {
            !value.isFinite() -> 0f
            clampToZeroFloor && value < 0f -> 0f
            else -> value
        }
    }
    val values = if (cleaned.size >= 2) cleaned else listOf(0f, cleaned.lastOrNull() ?: 0f)
    val minValue = if (clampToZeroFloor) 0f else (values.minOrNull() ?: 0f)
    val maxValue = (values.maxOrNull() ?: 0f).coerceAtLeast(minValue + 1f)
    val range = (maxValue - minValue).coerceAtLeast(1e-4f)

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(height)
            .clip(RoundedCornerShape(16.dp))
            .background(if (palette.isLight) palette.surface else palette.surfaceAlt),
    ) {
        Canvas(
            Modifier
                .fillMaxSize()
                .padding(start = 10.dp, end = 10.dp, top = 20.dp, bottom = 12.dp),
        ) {
            for (index in 0..3) {
                val y = size.height * index / 3f
                drawLine(
                    color = palette.onSurface.copy(alpha = 0.05f),
                    start = Offset(0f, y),
                    end = Offset(size.width, y),
                    strokeWidth = 1.dp.toPx(),
                )
            }
            val line = Path()
            var last = Offset.Zero
            values.forEachIndexed { index, sample ->
                val x = size.width * index / values.lastIndex
                val y = size.height * (1f - ((sample - minValue) / range).coerceIn(0f, 1f))
                last = Offset(x, y)
                if (index == 0) line.moveTo(x, y) else line.lineTo(x, y)
            }
            val area = Path().apply {
                addPath(line)
                lineTo(size.width, size.height)
                lineTo(0f, size.height)
                close()
            }
            drawPath(
                path = area,
                brush = Brush.verticalGradient(listOf(lineColor.copy(alpha = 0.36f), Color.Transparent)),
            )
            drawPath(
                path = line,
                color = lineColor,
                style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round),
            )
            drawCircle(lineColor.copy(alpha = 0.22f), 5.dp.toPx(), last)
            drawCircle(lineColor, 2.5.dp.toPx(), last)
        }

        if (onExpand != null) {
            IconButton(
                onClick = onExpand,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .size(44.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .background(palette.onSurface.copy(alpha = 0.08f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Default.OpenInFull,
                        contentDescription = expandContentDescription,
                        modifier = Modifier.size(14.dp),
                        tint = palette.onSurfaceSecondary,
                    )
                }
            }
        }
    }
}
