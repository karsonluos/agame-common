package com.robining.games.sportui.telemetry

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.SkipNext
import androidx.compose.material.icons.filled.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.robining.games.sportui.theme.LocalSportPalette
import java.util.Locale

data class SportMusicState(
    val title: String? = null,
    val artist: String? = null,
    val isPlaying: Boolean = false,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val artwork: Bitmap? = null,
    val hasNotificationAccess: Boolean = true,
)

/**
 * Playback control card displaying current track metadata, progress bar, and transport controls.
 */
@Composable
fun SportMusicCard(
    state: SportMusicState,
    onPrevious: () -> Unit,
    onPlayToggle: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
    defaultTitle: String = "Music",
    grantAccessLabel: String = "Tap to grant notification access",
    playingLabel: String = "Playing",
    idleLabel: String = "Not playing",
    onGrantAccessClick: (() -> Unit)? = null,
) {
    val palette = LocalSportPalette.current
    val hasDuration = state.durationMs > 0L
    val currentPosMs = state.positionMs.coerceIn(0L, state.durationMs.coerceAtLeast(0L))
    val remainingMs = (state.durationMs - currentPosMs).coerceAtLeast(0L)
    val progressFraction = if (hasDuration) {
        (currentPosMs.toFloat() / state.durationMs.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .height(164.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(if (palette.isLight) palette.surface else palette.surfaceAlt)
            .padding(16.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(
                    if (!state.hasNotificationAccess && onGrantAccessClick != null) {
                        Modifier.clickable(onClick = onGrantAccessClick)
                    } else {
                        Modifier
                    },
                ),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(palette.onSurface.copy(alpha = 0.08f)),
                contentAlignment = Alignment.Center,
            ) {
                if (state.artwork != null) {
                    Image(
                        bitmap = state.artwork.asImageBitmap(),
                        contentDescription = state.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.MusicNote,
                        contentDescription = null,
                        modifier = Modifier.size(24.dp),
                        tint = palette.onSurfaceSecondary,
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = state.title?.takeIf { it.isNotBlank() } ?: defaultTitle,
                    color = palette.onSurface,
                    fontSize = 16.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val subtitleText = when {
                    !state.hasNotificationAccess -> grantAccessLabel
                    !state.artist.isNullOrBlank() -> state.artist
                    state.isPlaying -> playingLabel
                    else -> idleLabel
                }
                Text(
                    text = subtitleText,
                    color = if (!state.hasNotificationAccess) palette.accent else palette.onSurfaceSecondary,
                    fontSize = 13.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = when {
                    hasDuration -> formatMusicTime(currentPosMs)
                    state.isPlaying -> "–:––"
                    else -> "0:00"
                },
                color = palette.onSurfaceSecondary,
                fontSize = 11.sp,
            )
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(palette.onSurface.copy(alpha = 0.18f)),
            ) {
                if (hasDuration && progressFraction > 0f) {
                    Box(
                        modifier = Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(progressFraction)
                            .background(palette.onSurface, RoundedCornerShape(2.dp)),
                    )
                }
            }
            Text(
                text = when {
                    hasDuration -> "-${formatMusicTime(remainingMs)}"
                    state.isPlaying -> "–:––"
                    else -> "-0:00"
                },
                color = palette.onSurfaceSecondary,
                fontSize = 11.sp,
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
            IconButton(onClick = onPrevious, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Default.SkipPrevious, contentDescription = "Previous", modifier = Modifier.size(30.dp), tint = palette.onSurface)
            }
            IconButton(onClick = onPlayToggle, modifier = Modifier.size(48.dp)) {
                Icon(
                    imageVector = if (state.isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                    contentDescription = if (state.isPlaying) "Pause" else "Play",
                    modifier = Modifier.size(34.dp),
                    tint = palette.onSurface,
                )
            }
            IconButton(onClick = onNext, modifier = Modifier.size(48.dp)) {
                Icon(Icons.Default.SkipNext, contentDescription = "Next", modifier = Modifier.size(30.dp), tint = palette.onSurface)
            }
        }
    }
}

private fun formatMusicTime(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    return String.format(Locale.US, "%d:%02d", totalSec / 60L, totalSec % 60L)
}
