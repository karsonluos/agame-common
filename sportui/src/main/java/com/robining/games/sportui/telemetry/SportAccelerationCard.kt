package com.robining.games.sportui.telemetry

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.robining.games.sportui.glass.glassSurface
import com.robining.games.sportui.theme.LocalSportPalette
import dev.chrisbanes.haze.HazeState
import java.util.Locale

/** Single cell inside [SportTelemetryGridCard] or [SportAccelerationCard]. */
data class SportMetricCell(
    val label: String,
    val value: String,
    val unit: String = "",
    val highlightColor: Color? = null,
)

/**
 * 2-row x 3-column telemetry / acceleration metrics card supporting standalone glass mode or
 * embedded mode inside [SportCompassRulerCard].
 */
@Composable
fun SportTelemetryGridCard(
    topRow: List<SportMetricCell>,
    bottomRow: List<SportMetricCell>,
    modifier: Modifier = Modifier,
    hazeState: HazeState? = null,
    embedded: Boolean = false,
) {
    val palette = LocalSportPalette.current
    val containerModifier = if (embedded) {
        modifier.fillMaxWidth()
    } else {
        modifier
            .fillMaxWidth()
            .glassSurface(
                shape = RoundedCornerShape(20.dp),
                hazeState = hazeState,
                surfaceColor = if (palette.isLight) palette.surface else palette.surfaceAlt,
                fillAlpha = 0.82f,
                borderAlpha = 0.16f,
            )
    }

    Box(containerModifier.padding(horizontal = 12.dp, vertical = 14.dp)) {
        Column(modifier = Modifier.fillMaxWidth()) {
            MetricGridRow(cells = topRow)
            Spacer(Modifier.height(10.dp))
            HorizontalDivider(
                color = palette.divider,
                thickness = 0.5.dp,
                modifier = Modifier.padding(horizontal = 8.dp),
            )
            Spacer(Modifier.height(10.dp))
            MetricGridRow(cells = bottomRow)
        }
    }
}

/**
 * Dedicated acceleration card showing current longitudinal acceleration, peak acceleration,
 * braking peak, and optional 0-60 / 0-100 / 1/4 mile timers.
 */
@Composable
fun SportAccelerationCard(
    currentAccelerationMps2: Float,
    peakAccelerationMps2: Float,
    peakDecelerationMps2: Float,
    zeroToSixtySeconds: Double? = null,
    zeroToHundredSeconds: Double? = null,
    quarterMileSeconds: Double? = null,
    modifier: Modifier = Modifier,
    title: String = "Acceleration",
    currentLabel: String = "Current",
    peakAccelLabel: String = "Peak Accel",
    peakBrakeLabel: String = "Peak Brake",
    zeroToSixtyLabel: String = "0–60 km/h",
    zeroToHundredLabel: String = "0–100 km/h",
    quarterMileLabel: String = "400 m",
    hazeState: HazeState? = null,
) {
    val palette = LocalSportPalette.current
    val formatSec: (Double?) -> String = { sec ->
        if (sec != null && sec.isFinite() && sec > 0.0) String.format(Locale.US, "%.2fs", sec) else "--"
    }
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(if (palette.isLight) palette.surface else palette.surfaceAlt)
            .padding(top = 12.dp),
    ) {
        Text(
            text = title,
            color = palette.onSurfaceSecondary,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 16.dp),
        )
        SportTelemetryGridCard(
            topRow = listOf(
                SportMetricCell(
                    label = currentLabel,
                    value = String.format(Locale.US, "%+.2f", currentAccelerationMps2),
                    unit = "m/s²",
                    highlightColor = if (currentAccelerationMps2 >= 0f) palette.positive else palette.danger,
                ),
                SportMetricCell(
                    label = peakAccelLabel,
                    value = String.format(Locale.US, "%.2f", peakAccelerationMps2.coerceAtLeast(0f)),
                    unit = "m/s²",
                ),
                SportMetricCell(
                    label = peakBrakeLabel,
                    value = String.format(Locale.US, "%.2f", peakDecelerationMps2.coerceAtLeast(0f)),
                    unit = "m/s²",
                ),
            ),
            bottomRow = listOf(
                SportMetricCell(label = zeroToSixtyLabel, value = formatSec(zeroToSixtySeconds)),
                SportMetricCell(label = zeroToHundredLabel, value = formatSec(zeroToHundredSeconds)),
                SportMetricCell(label = quarterMileLabel, value = formatSec(quarterMileSeconds)),
            ),
            hazeState = hazeState,
            embedded = true,
        )
    }
}

@Composable
private fun MetricGridRow(cells: List<SportMetricCell>) {
    val palette = LocalSportPalette.current
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        cells.forEach { cell ->
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = cell.label,
                    color = palette.onSurfaceSecondary,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                Row(
                    verticalAlignment = Alignment.Bottom,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = cell.value,
                        color = cell.highlightColor ?: palette.onSurface,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (cell.unit.isNotBlank()) {
                        Text(
                            text = cell.unit,
                            color = palette.onSurfaceSecondary,
                            fontSize = 11.sp,
                            modifier = Modifier.padding(bottom = 1.dp),
                        )
                    }
                }
            }
        }
    }
}
