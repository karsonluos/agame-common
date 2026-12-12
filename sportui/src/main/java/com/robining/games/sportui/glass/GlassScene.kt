package com.robining.games.sportui.glass

import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import dev.chrisbanes.haze.HazeState

/** Choose by the surface behind the control, independently of the current route. */
enum class GlassScene { PAGE, FULLSCREEN_MAP }
enum class GlassRole { CONTROL, PANEL, NAVIGATION, BANNER }

/** An explicitly styled tile layer takes precedence over a retained native map layer. */
fun resolveMapGlassLight(
    themeLight: Boolean,
    styleLight: Boolean? = null,
    satellite: Boolean = false,
    tilesLight: Boolean? = null,
): Boolean = tilesLight ?: if (satellite) false else styleLight ?: themeLight

fun glassAppearance(scene: GlassScene, light: Boolean): GlassSurfaceAppearance =
    GlassSurfaceAppearance(
        surfaceColor = when {
            light -> Color(0xFFFFFCF5)
            scene == GlassScene.FULLSCREEN_MAP -> Color(0xFF294765)
            else -> Color(0xFF23252A)
        },
        contentColor = if (light) Color(0xFF151519) else Color.White,
    )

internal val GlassRole.isPanel: Boolean
    get() = this == GlassRole.PANEL || this == GlassRole.BANNER

/** Use an explicit scene so a dark map can appear within a light application. */
fun Modifier.sceneGlass(
    shape: Shape,
    hazeState: HazeState?,
    scene: GlassScene,
    light: Boolean,
    role: GlassRole = GlassRole.CONTROL,
    appearance: GlassSurfaceAppearance = glassAppearance(scene, light),
): Modifier = liquidGlassSurface(
    shape = shape,
    hazeState = hazeState,
    light = light,
    tintColor = appearance.surfaceColor,
    fillAlpha = appearance.fillAlpha,
    panel = role.isPanel,
)

/** Pass a map override only while a full-screen map owns the foreground. */
fun overlayLight(themeLight: Boolean, mapLight: Boolean? = null): Boolean = mapLight ?: themeLight
