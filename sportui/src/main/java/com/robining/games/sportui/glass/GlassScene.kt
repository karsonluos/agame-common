package com.robining.games.sportui.glass

import com.robining.games.map.MapAppearance
import com.robining.games.sportcore.MapSurface
import com.robining.games.sportcore.resolveMapSurface
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import dev.chrisbanes.haze.HazeState

/** Choose by the surface behind the control, independently of the current route. */
enum class GlassScene { PAGE, FULLSCREEN_MAP }
enum class GlassRole { CONTROL, PANEL, NAVIGATION, BANNER, DIALOG }

/** An explicitly styled tile layer takes precedence over a retained native map layer. */
fun resolveMapGlassLight(
    themeLight: Boolean,
    styleLight: Boolean? = null,
    satellite: Boolean = false,
    tilesLight: Boolean? = null,
): Boolean = resolveMapSurface(themeLight, styleLight, satellite, tilesLight = tilesLight) == MapSurface.LIGHT

/** Resolve once for map rendering and controls. A tile provider still supplies its own style URI. */
fun resolveMapAppearance(
    themeLight: Boolean,
    styleLight: Boolean? = null,
    satellite: Boolean = false,
    hybrid: Boolean = false,
    tilesLight: Boolean? = null,
): MapAppearance = when (resolveMapSurface(themeLight, styleLight, satellite, hybrid, tilesLight)) {
    MapSurface.LIGHT -> MapAppearance.LIGHT
    MapSurface.DARK -> MapAppearance.DARK
    MapSurface.SATELLITE -> MapAppearance.SATELLITE
    MapSurface.HYBRID -> MapAppearance.HYBRID
}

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
    get() = this == GlassRole.PANEL || this == GlassRole.BANNER || this == GlassRole.DIALOG

/** Stronger tint for multiline text above a modal scrim. */
fun dialogGlassAppearance(scene: GlassScene, light: Boolean): GlassSurfaceAppearance {
    val map = scene == GlassScene.FULLSCREEN_MAP
    return glassAppearance(scene, light).copy(
        surfaceColor = when {
            map && light -> Color.White
            map -> Color(0xFF1C2430)
            light -> Color(0xFFFFFCF5)
            else -> Color(0xFF1E2026)
        },
        fillAlpha = if (map) 0.92f else 0.94f,
    )
}

/** Use an explicit scene so a dark map can appear within a light application. */
fun Modifier.sceneGlass(
    shape: Shape,
    hazeState: HazeState?,
    scene: GlassScene,
    light: Boolean,
    role: GlassRole = GlassRole.CONTROL,
    appearance: GlassSurfaceAppearance = if (role == GlassRole.DIALOG) dialogGlassAppearance(scene, light)
        else glassAppearance(scene, light),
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
