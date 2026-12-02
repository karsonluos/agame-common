package com.robining.games.sportui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import com.robining.games.sportui.glass.BindGlassTiltSensor
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.hazeSource

/**
 * Semantic palette shared across all `:sportui` components and screens.
 * Supports both built-in dark/light palettes and full host customization.
 */
data class SportUiPalette(
    val background: Color,
    val surface: Color,
    val surfaceAlt: Color,
    val onSurface: Color,
    val onSurfaceSecondary: Color,
    val divider: Color,
    val accent: Color,
    val positive: Color,
    val warning: Color,
    val danger: Color,
    val glassSurface: Color,
    val isLight: Boolean,
    val onAccent: Color = Color.White,
)

val SportDarkPalette = SportUiPalette(
    background = Color.Black,
    surface = Color(0xFF161618),
    surfaceAlt = Color(0xFF1C1C1E),
    onSurface = Color.White,
    onSurfaceSecondary = Color(0xFF8E8E93),
    divider = Color.White.copy(alpha = 0.08f),
    accent = Color(0xFF007AFF),
    positive = Color(0xFF34C759),
    warning = Color(0xFFFF9F0A),
    danger = Color(0xFFFF3B30),
    glassSurface = Color(0xFF23252A),
    isLight = false,
)

val SportLightPalette = SportUiPalette(
    background = Color(0xFFF2F2F7),
    surface = Color.White,
    surfaceAlt = Color(0xFFF9F9FB),
    onSurface = Color(0xFF1C1C1E),
    onSurfaceSecondary = Color(0xFF6E6E73),
    divider = Color.Black.copy(alpha = 0.08f),
    accent = Color(0xFF007AFF),
    positive = Color(0xFF28B800),
    warning = Color(0xFFFF9500),
    danger = Color(0xFFFF3B30),
    glassSurface = Color.White,
    isLight = true,
)

val LocalSportPalette = compositionLocalOf { SportDarkPalette }

/**
 * Shared [HazeState] provided by [SportUiTheme] so in-window glass overlays
 * (dialogs, bottom sheets, popups, wheel pickers) can blur the underlying content
 * tagged with [Modifier.sportHazeSource] on every Android version.
 */
val LocalSportHazeState = compositionLocalOf<HazeState?> { null }

/** Marks a content container as the backdrop blur source for `:sportui` glass overlays. */
@Composable
fun Modifier.sportHazeSource(hazeState: HazeState? = LocalSportHazeState.current): Modifier =
    if (hazeState != null) this.hazeSource(hazeState) else this

private fun SportUiPalette.toColorScheme(): ColorScheme = if (isLight) {
    lightColorScheme(
        primary = accent,
        onPrimary = onAccent,
        secondary = positive,
        onSecondary = Color.White,
        tertiary = warning,
        background = background,
        onBackground = onSurface,
        surface = surface,
        onSurface = onSurface,
        surfaceVariant = surfaceAlt,
        onSurfaceVariant = onSurfaceSecondary,
        error = danger,
    )
} else {
    darkColorScheme(
        primary = accent,
        onPrimary = onAccent,
        secondary = positive,
        onSecondary = Color.Black,
        tertiary = warning,
        background = background,
        onBackground = onSurface,
        surface = surface,
        onSurface = onSurface,
        surfaceVariant = surfaceAlt,
        onSurfaceVariant = onSurfaceSecondary,
        error = danger,
    )
}

/**
 * Root theme wrapper for `:sportui` components and screens.
 *
 * Hosts can toggle [darkTheme] at runtime (or supply a custom [palette]) and optionally bind
 * the gravity-tilt specular glass highlight via [enableTiltGlass].
 */
@Composable
fun SportUiTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    palette: SportUiPalette = if (darkTheme) SportDarkPalette else SportLightPalette,
    enableTiltGlass: Boolean = true,
    hazeState: HazeState? = remember { HazeState() },
    content: @Composable () -> Unit,
) {
    if (enableTiltGlass) {
        BindGlassTiltSensor()
    }
    CompositionLocalProvider(
        LocalSportPalette provides palette,
        LocalSportHazeState provides hazeState,
    ) {
        MaterialTheme(
            colorScheme = palette.toColorScheme(),
            content = content,
        )
    }
}
