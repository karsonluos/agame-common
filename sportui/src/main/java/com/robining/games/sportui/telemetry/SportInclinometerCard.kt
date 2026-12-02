package com.robining.games.sportui.telemetry

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.robining.games.sportui.theme.LocalSportPalette
import java.util.Locale
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Pitch & roll inclinometer card with 36-tick illuminated dial and rotating center vehicle silhouette.
 */
@Composable
fun SportInclinometerCard(
    pitchDeg: Float,
    rollDeg: Float,
    modifier: Modifier = Modifier,
    rollLabel: String = "Roll",
    pitchLabel: String = "Pitch",
    accentColor: Color = Color(0xFF26E99B),
    locked: Boolean = false,
    centerPainter: Painter? = null,
    onLockedClick: (() -> Unit)? = null,
) {
    val palette = LocalSportPalette.current
    val shownPitch = if (locked) 0f else pitchDeg
    val shownRoll = if (locked) 0f else rollDeg

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(160.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(if (palette.isLight) palette.surface else palette.surfaceAlt)
            .then(if (locked && onLockedClick != null) Modifier.clickable(onClick = onLockedClick) else Modifier)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(
                modifier = Modifier.weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = rollLabel,
                    color = palette.onSurfaceSecondary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = String.format(Locale.US, "%.0f°", if (abs(shownRoll) < 0.5f) 0f else shownRoll),
                    color = palette.onSurface,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                )
            }

            Box(
                modifier = Modifier.size(130.dp),
                contentAlignment = Alignment.Center,
            ) {
                Canvas(modifier = Modifier.size(130.dp)) {
                    val cx = size.width / 2f
                    val cy = size.height / 2f
                    val outerR = size.minDimension / 2f - 4.dp.toPx()
                    val tickLen = 7.dp.toPx()
                    val tickCount = 36
                    val stepAngle = 360f / tickCount
                    val highlightStart = shownPitch
                    val highlightEnd = highlightStart + 180f

                    for (i in 0 until tickCount) {
                        val angle = i * stepAngle
                        val normalizedAngle = ((angle % 360f) + 360f) % 360f
                        val normStart = ((highlightStart % 360f) + 360f) % 360f
                        val normEnd = ((highlightEnd % 360f) + 360f) % 360f
                        val isActive = if (normStart < normEnd) {
                            normalizedAngle in normStart..normEnd
                        } else {
                            normalizedAngle >= normStart || normalizedAngle <= normEnd
                        }

                        val rad = Math.toRadians(angle.toDouble())
                        val cosA = cos(rad).toFloat()
                        val sinA = sin(rad).toFloat()
                        val startDist = abs(normalizedAngle - normStart)
                        val endDist = abs(normalizedAngle - normEnd)
                        val isBoundary = minOf(startDist, 360f - startDist) < stepAngle * 0.6f ||
                            minOf(endDist, 360f - endDist) < stepAngle * 0.6f
                        val len = if (isBoundary) tickLen + 3.dp.toPx() else tickLen

                        drawLine(
                            color = if (isActive || isBoundary) accentColor else palette.onSurface.copy(alpha = 0.24f),
                            start = Offset(cx + (outerR - len) * cosA, cy + (outerR - len) * sinA),
                            end = Offset(cx + outerR * cosA, cy + outerR * sinA),
                            strokeWidth = 1.6.dp.toPx(),
                            cap = StrokeCap.Round,
                        )
                    }
                }

                if (centerPainter != null) {
                    Icon(
                        painter = centerPainter,
                        contentDescription = null,
                        tint = palette.onSurface,
                        modifier = Modifier
                            .size(54.dp)
                            .rotate(shownPitch),
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.DirectionsCar,
                        contentDescription = null,
                        tint = palette.onSurface,
                        modifier = Modifier
                            .size(44.dp)
                            .rotate(shownPitch),
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = pitchLabel,
                    color = palette.onSurfaceSecondary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = String.format(Locale.US, "%.0f°", if (abs(shownPitch) < 0.5f) 0f else shownPitch),
                    color = palette.onSurface,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }

        if (locked) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .clip(RoundedCornerShape(8.dp))
                    .background(palette.danger.copy(alpha = 0.16f))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    Icon(Icons.Default.Lock, contentDescription = "PRO", tint = palette.danger, modifier = Modifier.size(12.dp))
                    Text("PRO", color = palette.danger, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}
