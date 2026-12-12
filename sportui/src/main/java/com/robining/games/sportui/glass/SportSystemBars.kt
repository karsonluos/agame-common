package com.robining.games.sportui.glass

import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.window.DialogWindowProvider
import com.robining.games.sportui.R
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.platform.LocalView
import androidx.core.view.WindowCompat

private tailrec fun Context.hostActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.hostActivity()
    else -> null
}

internal data class BarBackgrounds(val status: Boolean, val navigation: Boolean)

/** Only a newly mounted layer takes precedence. Recomposition changes its value in place. */
internal class SystemBarLayers {
    private val layers = linkedMapOf<Any, BarBackgrounds>()
    val foreground: BarBackgrounds? get() = layers.values.lastOrNull()

    fun set(owner: Any, light: Boolean, navigationLight: Boolean = light) {
        layers[owner] = BarBackgrounds(light, navigationLight)
    }

    fun remove(owner: Any) {
        layers.remove(owner)
    }
}

private class WindowBars(
    val initialStatus: Boolean,
    val initialNavigation: Boolean,
    val layers: SystemBarLayers = SystemBarLayers(),
)

/** The last mounted screen controls this window. Closing it reveals the latest underlying theme. */
@Composable
fun SportSystemBars(lightBackground: Boolean) {
    SportSystemBars(lightBackground, lightBackground)
}

/** For mixed surfaces such as a dark cover photo above a light page. */
@Composable
fun SportSystemBars(lightStatusBackground: Boolean, lightNavigationBackground: Boolean) {
    val view = LocalView.current
    if (view.isInEditMode) return
    val window = (view.parent as? DialogWindowProvider)?.window ?: view.context.hostActivity()?.window ?: return
    val decor = window.decorView
    val owner = remember(decor) { Any() }
    val controller = remember(decor) { WindowCompat.getInsetsController(window, decor) }
    val key = R.id.sportui_system_bar_layers

    DisposableEffect(decor) {
        onDispose {
            val bars = decor.getTag(key) as? WindowBars ?: return@onDispose
            val before = bars.layers.foreground
            bars.layers.remove(owner)
            val light = bars.layers.foreground
            if (light == null) {
                decor.setTag(key, null)
                controller.isAppearanceLightStatusBars = bars.initialStatus
                controller.isAppearanceLightNavigationBars = bars.initialNavigation
            } else if (light != before) {
                controller.isAppearanceLightStatusBars = light.status
                controller.isAppearanceLightNavigationBars = light.navigation
            }
        }
    }

    SideEffect {
        val bars = decor.getTag(key) as? WindowBars ?: WindowBars(
            controller.isAppearanceLightStatusBars, controller.isAppearanceLightNavigationBars,
        ).also { decor.setTag(key, it) }
        val before = bars.layers.foreground
        bars.layers.set(owner, lightStatusBackground, lightNavigationBackground)
        val light = bars.layers.foreground
        if (light != null && light != before) {
            controller.isAppearanceLightStatusBars = light.status
            controller.isAppearanceLightNavigationBars = light.navigation
        }
    }
}
