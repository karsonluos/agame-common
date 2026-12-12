package com.robining.games.sportui.tracks

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.robining.games.sportui.dialog.SportGlassPopupMenu
import com.robining.games.sportui.dialog.SportPopupAction
import com.robining.games.sportui.glass.SportGlassWindow
import com.robining.games.sportui.theme.LocalSportHazeState
import com.robining.games.sportui.theme.LocalSportPalette
import dev.chrisbanes.haze.HazeState

data class SportRecordActionLabels(
    val paused: String = "Recording Paused",
    val pause: String = "Pause",
    val resume: String = "Resume",
    val stop: String = "Finish",
    val cancel: String = "Cancel",
)

/**
 * Three-state trip recording action sheet with real Android 12+ cross-window backdrop blur
 * (recording -> pause/stop/cancel; paused -> resume/stop/cancel).
 */
@Composable
fun SportRecordActionSheet(
    isPaused: Boolean,
    onDismiss: () -> Unit,
    onPauseRecording: () -> Unit,
    onResumeRecording: () -> Unit,
    onStopRecording: () -> Unit,
    labels: SportRecordActionLabels = com.robining.games.sportui.i18n.sportRecordActionLabels(),
    hazeState: HazeState? = LocalSportHazeState.current,
) {
    val palette = LocalSportPalette.current

    SportGlassWindow(bottom = true, onDismissRequest = onDismiss, hazeState = hazeState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(top = 10.dp, bottom = 24.dp),
        ) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .width(38.dp)
                    .height(4.dp)
                    .clip(CircleShape)
                    .background(palette.onSurface.copy(alpha = 0.25f)),
            )
            Spacer(Modifier.height(10.dp))
            if (isPaused) {
                Text(
                    text = labels.paused,
                    color = palette.onSurfaceSecondary,
                    fontSize = 13.sp,
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .padding(bottom = 8.dp),
                )
            }
            SheetActionRow(
                text = if (isPaused) labels.resume else labels.pause,
                tint = if (isPaused) palette.warning else palette.onSurface,
            ) {
                onDismiss()
                if (isPaused) onResumeRecording() else onPauseRecording()
            }
            HorizontalDivider(color = palette.divider)
            SheetActionRow(
                text = labels.stop,
                tint = palette.danger,
            ) {
                onDismiss()
                onStopRecording()
            }
            HorizontalDivider(color = palette.divider)
            SheetActionRow(
                text = labels.cancel,
                tint = palette.onSurface,
            ) {
                onDismiss()
            }
        }
    }
}

@Composable
private fun SheetActionRow(
    text: String,
    tint: Color,
    onClick: () -> Unit,
) {
    Text(
        text = text,
        color = tint,
        fontSize = 17.sp,
        fontWeight = FontWeight.Medium,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 24.dp, vertical = 16.dp),
    )
}

/**
 * Anchored liquid-glass recording action popup (delegates to [SportGlassPopupMenu], no title).
 * Place inside a `Box` wrapping the Start/Stop anchor button.
 */
@Composable
fun SportRecordActionPopover(
    isPaused: Boolean,
    onDismiss: () -> Unit,
    onPauseRecording: () -> Unit,
    onResumeRecording: () -> Unit,
    onStopRecording: () -> Unit,
    labels: SportRecordActionLabels = com.robining.games.sportui.i18n.sportRecordActionLabels(),
    hazeState: HazeState? = LocalSportHazeState.current,
    surfaceColor: Color? = null,
) {
    SportGlassPopupMenu(
        expanded = true,
        onDismissRequest = onDismiss,
        hazeState = hazeState,
        surfaceColor = surfaceColor,
        items = sportRecordingActions(isPaused, labels, onPauseRecording, onResumeRecording, onStopRecording),
    )
}

/** Shared by anchored, HUD and full-screen map recording menus. */
fun sportRecordingActions(
    isPaused: Boolean,
    labels: SportRecordActionLabels,
    onPauseRecording: () -> Unit,
    onResumeRecording: () -> Unit,
    onStopRecording: () -> Unit,
): List<SportPopupAction> = listOf(
    SportPopupAction(
        id = if (isPaused) "resume" else "pause",
        title = if (isPaused) labels.resume else labels.pause,
        icon = if (isPaused) Icons.Default.PlayArrow else Icons.Default.Pause,
        onClick = if (isPaused) onResumeRecording else onPauseRecording,
    ),
    SportPopupAction(
        id = "stop",
        title = labels.stop,
        icon = Icons.Default.Stop,
        destructive = true,
        onClick = onStopRecording,
    ),
)
