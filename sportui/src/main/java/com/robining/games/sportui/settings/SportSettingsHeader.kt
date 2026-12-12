package com.robining.games.sportui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.robining.games.sportui.R
import com.robining.games.sportui.glass.GlassCircleButton
import com.robining.games.sportui.theme.LocalSportPalette
import com.robining.games.sportui.theme.SportUiPalette

/** Grouped settings use a raised card on dark pages, a white card on light pages. */
val SportUiPalette.settingsCard: Color get() = if (isLight) surface else surfaceAlt
val SportUiPalette.settingsField: Color get() = if (isLight) background else surface

/** The host supplies page insets. A custom back glyph should point left in LTR. */
@Composable
fun SportSettingsHeader(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    backIcon: Painter? = null,
    backLabel: String = stringResource(R.string.sportui_back),
) {
    val palette = LocalSportPalette.current
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    Column(modifier.fillMaxWidth()) {
        GlassCircleButton(onClick = onBack, surfaceColor = palette.glassSurface) {
            if (backIcon == null) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = backLabel,
                    tint = palette.onSurface,
                    modifier = Modifier.size(22.dp),
                )
            } else {
                Icon(
                    painter = backIcon,
                    contentDescription = backLabel,
                    tint = palette.onSurface,
                    modifier = Modifier.size(24.dp).graphicsLayer { scaleX = if (rtl) -1f else 1f },
                )
            }
        }
        Text(
            text = title,
            modifier = Modifier.padding(top = 12.dp).semantics { heading() },
            color = palette.onSurface,
            fontSize = 34.sp,
            lineHeight = 42.sp,
            fontWeight = FontWeight.Bold,
        )
    }
}
