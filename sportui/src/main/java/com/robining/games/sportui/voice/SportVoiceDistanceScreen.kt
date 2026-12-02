package com.robining.games.sportui.voice

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.robining.games.sportui.glass.GlassCircleButton
import com.robining.games.sportui.theme.LocalSportPalette
import java.util.Locale

/**
 * Voice distance announcement interval picker with accumulated progress readout and reset confirmation.
 */
@Composable
fun SportVoiceDistanceScreen(
    options: List<Int>,
    selectedOption: Int,
    unitLabel: String,
    announcedDistance: Double,
    onSelectOption: (Int) -> Unit,
    onReset: () -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    title: String = androidx.compose.ui.res.stringResource(com.robining.games.sportui.R.string.sportui_voice_title),
    offLabel: String = androidx.compose.ui.res.stringResource(com.robining.games.sportui.R.string.sportui_off),
    resetLabel: String = androidx.compose.ui.res.stringResource(com.robining.games.sportui.R.string.sportui_voice_reset),
    resetConfirmMessage: String = androidx.compose.ui.res.stringResource(com.robining.games.sportui.R.string.sportui_voice_reset_confirm),
    confirmLabel: String = androidx.compose.ui.res.stringResource(com.robining.games.sportui.R.string.sportui_confirm),
    cancelLabel: String = androidx.compose.ui.res.stringResource(com.robining.games.sportui.R.string.sportui_cancel),
) {
    BackHandler(onBack = onBack)
    val palette = LocalSportPalette.current
    val cardColor = if (palette.isLight) palette.surface else palette.surfaceAlt
    val bottomPadding = 40.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    var showResetConfirmation by rememberSaveable { mutableStateOf(false) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(palette.background)
            .statusBarsPadding(),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 12.dp),
        ) {
            GlassCircleButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "Back",
                    tint = palette.onSurface,
                    modifier = Modifier.size(22.dp),
                )
            }
            Text(
                text = title,
                modifier = Modifier.padding(top = 12.dp),
                color = palette.onSurface,
                fontSize = 34.sp,
                lineHeight = 42.sp,
                fontWeight = FontWeight.Bold,
            )
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 18.dp, end = 18.dp, bottom = bottomPadding),
        ) {
            Box(Modifier.selectableGroup()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(24.dp))
                        .background(cardColor),
                ) {
                    options.forEachIndexed { index, option ->
                        if (index > 0) {
                            HorizontalDivider(
                                color = palette.divider,
                                modifier = Modifier.padding(start = 16.dp),
                            )
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 54.dp)
                                .clickable { onSelectOption(option) }
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = if (option == 0) offLabel else "$option $unitLabel",
                                color = palette.onSurface,
                                fontSize = 17.sp,
                                modifier = Modifier.weight(1f),
                            )
                            if (selectedOption == option) {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = "Selected",
                                    tint = palette.accent,
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(32.dp))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(24.dp))
                    .background(cardColor),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 54.dp)
                        .clickable(role = Role.Button) { showResetConfirmation = true }
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = resetLabel,
                        color = palette.onSurface,
                        fontSize = 17.sp,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = String.format(Locale.US, "%.2f %s", announcedDistance.coerceAtLeast(0.0), unitLabel),
                        color = palette.onSurfaceSecondary,
                        fontSize = 16.sp,
                        textAlign = TextAlign.End,
                        modifier = Modifier.padding(start = 8.dp),
                    )
                }
            }
        }
    }

    if (showResetConfirmation) {
        AlertDialog(
            onDismissRequest = { showResetConfirmation = false },
            text = { Text(resetConfirmMessage, color = palette.onSurface) },
            confirmButton = {
                TextButton(onClick = {
                    onReset()
                    showResetConfirmation = false
                }) {
                    Text(confirmLabel, color = palette.accent)
                }
            },
            dismissButton = {
                TextButton(onClick = { showResetConfirmation = false }) {
                    Text(cancelLabel, color = palette.onSurfaceSecondary)
                }
            },
            containerColor = cardColor,
        )
    }
}
