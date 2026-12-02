package com.robining.games.sportui.tracks

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForwardIos
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.robining.games.sportui.theme.LocalSportPalette

data class SportExportFormatOption(
    val id: String,
    val title: String,
    val fileExtension: String,
    val subtitle: String = "",
    val locked: Boolean = false,
    val badgeText: String? = null,
)

data class SportTrackExportConfig(
    val showExtensionBadge: Boolean = true,
    val showItemCountHint: Boolean = true,
)

data class SportTrackExportLabels(
    val title: String = "Export",
    val backContentDescription: String = "Back",
    val countHint: String = "",
    val emptyFormatsHint: String = "No export formats configured",
)

/**
 * Configurable multi-format export screen (e.g., CSV, NMEA, GPX, GPX GMT+0, KML, KMZ)
 * with per-format lock/premium gating and optional header/footer extension slots.
 */
@Composable
fun SportTrackExportScreen(
    formats: List<SportExportFormatOption>,
    onSelectFormat: (SportExportFormatOption) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    config: SportTrackExportConfig = SportTrackExportConfig(),
    labels: SportTrackExportLabels = com.robining.games.sportui.i18n.sportTrackExportLabels(),
    onLockedFormatClick: ((SportExportFormatOption) -> Unit)? = null,
    footerContent: (@Composable () -> Unit)? = null,
) {
    BackHandler(onBack = onBack)
    val palette = LocalSportPalette.current

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(palette.background)
            .statusBarsPadding()
            .navigationBarsPadding(),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .height(52.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            com.robining.games.sportui.glass.GlassCircleButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = labels.backContentDescription,
                    tint = palette.onSurface,
                    modifier = Modifier.size(22.dp),
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
        ) {
            Text(
                text = labels.title,
                modifier = Modifier.padding(top = 4.dp, bottom = 14.dp),
                fontSize = 30.sp,
                fontWeight = FontWeight.Bold,
                color = palette.onSurface,
            )

            if (formats.isEmpty()) {
                Text(
                    text = labels.emptyFormatsHint,
                    color = palette.onSurfaceSecondary,
                    fontSize = 14.sp,
                    modifier = Modifier.padding(vertical = 16.dp),
                )
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(22.dp))
                        .background(palette.surface),
                ) {
                    formats.forEachIndexed { index, option ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (option.locked) {
                                        onLockedFormatClick?.invoke(option)
                                    } else {
                                        onSelectFormat(option)
                                    }
                                }
                                .padding(horizontal = 20.dp, vertical = 15.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Column(Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = option.title,
                                        fontSize = 16.sp,
                                        fontWeight = FontWeight.Medium,
                                        color = palette.onSurface,
                                    )
                                    val badge = option.badgeText ?: if (config.showExtensionBadge && option.fileExtension.isNotBlank()) {
                                        ".${option.fileExtension}"
                                    } else {
                                        null
                                    }
                                    if (!badge.isNullOrBlank()) {
                                        Spacer(Modifier.width(8.dp))
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(palette.onSurface.copy(alpha = 0.08f))
                                                .padding(horizontal = 6.dp, vertical = 2.dp),
                                        ) {
                                            Text(badge, fontSize = 11.sp, color = palette.onSurfaceSecondary)
                                        }
                                    }
                                }
                                if (option.subtitle.isNotBlank()) {
                                    Spacer(Modifier.height(2.dp))
                                    Text(option.subtitle, fontSize = 12.sp, color = palette.onSurfaceSecondary)
                                }
                            }
                            if (option.locked) {
                                Icon(
                                    imageVector = Icons.Default.Lock,
                                    contentDescription = null,
                                    tint = palette.onSurfaceSecondary,
                                    modifier = Modifier.size(16.dp),
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowForwardIos,
                                    contentDescription = null,
                                    tint = palette.onSurfaceSecondary,
                                    modifier = Modifier.size(13.dp),
                                )
                            }
                        }
                        if (index < formats.lastIndex) {
                            HorizontalDivider(
                                modifier = Modifier.padding(horizontal = 20.dp),
                                thickness = 0.5.dp,
                                color = palette.divider,
                            )
                        }
                    }
                }
            }

            if (config.showItemCountHint && labels.countHint.isNotBlank()) {
                Text(
                    text = labels.countHint,
                    modifier = Modifier.padding(vertical = 14.dp),
                    fontSize = 13.sp,
                    color = palette.onSurfaceSecondary,
                )
            }

            footerContent?.invoke()
        }
    }
}
