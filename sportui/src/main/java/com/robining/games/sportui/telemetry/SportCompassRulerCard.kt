package com.robining.games.sportui.telemetry

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.robining.games.sportui.theme.LocalSportPalette
import kotlin.math.roundToInt

/**
 * Horizontal compass ruler tape with primary metric readout, progress bar, and optional footer slot.
 */
@Composable
fun SportCompassRulerCard(
    headingDegrees: Float,
    value: Double,
    unit: String,
    range: Int,
    modifier: Modifier = Modifier,
    accentColor: Color = LocalSportPalette.current.positive,
    cardinalLabels: List<String> = DEFAULT_CARDINALS,
    showRangeUnit: Boolean = true,
    statsTopSpacing: Dp = 16.dp,
    showStatsDivider: Boolean = true,
    stats: (@Composable () -> Unit)? = null,
) {
    val palette = LocalSportPalette.current
    val reading = value.takeIf(Double::isFinite) ?: 0.0
    val fraction = (reading / range.coerceAtLeast(1)).toFloat().coerceIn(0f, 1f)
    val heading = headingDegrees.takeIf(Float::isFinite)?.mod(360f) ?: 0f
    val points = if (cardinalLabels.size == 8) cardinalLabels else DEFAULT_CARDINALS

    Column(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(if (palette.isLight) palette.surface else palette.surfaceAlt),
    ) {
        Text(
            text = "${heading.roundToInt() % 360}° ${points[(heading / 45f).roundToInt() % 8]}",
            modifier = Modifier
                .align(Alignment.CenterHorizontally)
                .padding(top = 12.dp, bottom = 4.dp),
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            color = palette.onSurface,
        )
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(62.dp),
        ) {
            val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER }
            val scale = 2.2.dp.toPx()
            val centerX = size.width / 2f
            val tickCenter = 46.dp.toPx()
            val halfRange = centerX / scale
            val firstTick = ((heading - halfRange) / 5).toInt() - 1
            val lastTick = ((heading + halfRange) / 5).toInt() + 1
            for (step in firstTick..lastTick) {
                val degree = (step * 5).mod(360)
                val x = centerX + (step * 5 - heading) * scale
                val tick = when {
                    degree % 30 == 0 -> 14.dp
                    degree % 15 == 0 -> 10.dp
                    else -> 7.dp
                }.toPx() / 2f
                drawLine(
                    color = palette.onSurface.copy(alpha = 0.35f),
                    start = Offset(x, tickCenter - tick),
                    end = Offset(x, tickCenter + tick),
                    strokeWidth = (if (degree % 30 == 0) 2.dp else 1.dp).toPx(),
                    cap = StrokeCap.Round,
                )
                if (degree % 30 == 0) {
                    val cardinal = degree % 90 == 0
                    tickPaint.color = (if (cardinal) palette.onSurface else palette.onSurfaceSecondary).toArgb()
                    tickPaint.textSize = (if (cardinal) 12.sp else 10.sp).toPx()
                    val label = if (cardinal) points[degree / 45] else degree.toString()
                    val halfLabel = tickPaint.measureText(label) / 2f
                    if (x - halfLabel >= 0f && x + halfLabel <= size.width) {
                        drawContext.canvas.nativeCanvas.drawText(label, x, 22.dp.toPx(), tickPaint)
                    }
                }
            }
            drawPath(
                path = Path().apply {
                    moveTo(centerX, 2.dp.toPx())
                    lineTo(centerX - 6.dp.toPx(), 10.dp.toPx())
                    lineTo(centerX + 6.dp.toPx(), 10.dp.toPx())
                    close()
                },
                color = accentColor,
            )
            drawLine(
                color = accentColor,
                start = Offset(centerX, 12.dp.toPx()),
                end = Offset(centerX, 58.dp.toPx()),
                strokeWidth = 2.dp.toPx(),
                cap = StrokeCap.Round,
            )
        }
        Column(Modifier.padding(horizontal = 16.dp)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                horizontalArrangement = Arrangement.spacedBy(5.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = reading.roundToInt().toString(),
                    color = palette.onSurface,
                    fontSize = 32.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.alignByBaseline(),
                )
                Text(
                    text = unit,
                    color = palette.onSurfaceSecondary,
                    fontSize = 13.sp,
                    modifier = Modifier.alignByBaseline(),
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = if (showRangeUnit) "MAX $range $unit" else "MAX $range",
                    color = palette.onSurfaceSecondary,
                    fontSize = 12.sp,
                )
            }
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(palette.divider),
            ) {
                if (fraction > 0f) {
                    Box(
                        Modifier
                            .fillMaxWidth(fraction)
                            .fillMaxHeight()
                            .background(accentColor, RoundedCornerShape(4.dp)),
                    )
                }
            }
            Spacer(Modifier.height(statsTopSpacing))
            if (stats != null && showStatsDivider) {
                HorizontalDivider(color = palette.divider)
            }
        }
        stats?.invoke()
    }
}

private val DEFAULT_CARDINALS = listOf("N", "NE", "E", "SE", "S", "SW", "W", "NW")
