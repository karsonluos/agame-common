package com.robining.games.sportui.dialog

import android.graphics.Color as AndroidColor
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.view.Gravity
import android.view.WindowManager
import androidx.annotation.RequiresApi
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import java.util.function.Consumer

/** Dropdown offsets exclude the status bar. Popup coordinates are absolute screen pixels. */
sealed interface SportDialogPlacement {
    object Center : SportDialogPlacement
    object Bottom : SportDialogPlacement
    data class Dropdown(val topOffset: Dp, val width: Dp = 240.dp) : SportDialogPlacement
    data class Popup(val topPx: Int?, val width: Dp = 248.dp) : SportDialogPlacement
}

/** Both colors include opacity. The host resolves the palette for its current page or map. */
data class SportDialogGlass(
    val blurred: Color,
    val fallback: Color,
    val border: Color,
    val lightBackground: Boolean,
    val dimAmount: Float = 0.2f,
    val blurRadius: Dp = 24.dp,
)

internal fun SportDialogPlacement.menuTopPx(statusBarPx: Int, offsetPx: Int): Int? = when (this) {
    is SportDialogPlacement.Dropdown -> statusBarPx + offsetPx
    is SportDialogPlacement.Popup -> topPx?.takeIf { it >= 0 }
    else -> null
}

@RequiresApi(31)
@Composable
private fun rememberWindowBlur(manager: WindowManager): Boolean {
    var enabled by remember(manager) { mutableStateOf(manager.isCrossWindowBlurEnabled) }
    DisposableEffect(manager) {
        val listener = Consumer<Boolean> { enabled = it }
        manager.addCrossWindowBlurEnabledListener(listener)
        onDispose { manager.removeCrossWindowBlurEnabledListener(listener) }
    }
    return enabled
}

/**
 * A separate Compose Dialog for hosts requiring window blur, IME handling or screen coordinates.
 * In-tree Haze overlays continue to use SportGlassWindow.
 */
@Composable
fun SportGlassDialogWindow(
    placement: SportDialogPlacement,
    glass: SportDialogGlass,
    onDismissRequest: () -> Unit,
    content: @Composable ColumnScope.() -> Unit,
) {
    val bottom = placement == SportDialogPlacement.Bottom
    val edge = bottom || placement is SportDialogPlacement.Popup
    val menuWidth = when (placement) {
        is SportDialogPlacement.Dropdown -> placement.width
        is SportDialogPlacement.Popup -> placement.width
        else -> null
    }
    val radius = if (menuWidth != null) 20.dp else 28.dp
    val shape = if (bottom) RoundedCornerShape(topStart = radius, topEnd = radius)
        else RoundedCornerShape(radius)
    Dialog(onDismissRequest = onDismissRequest,
        properties = DialogProperties(usePlatformDefaultWidth = !edge, decorFitsSystemWindows = !edge)) {
        val view = LocalView.current
        val density = LocalDensity.current
        val manager = view.context.getSystemService(WindowManager::class.java)
        val blurPx = with(density) { glass.blurRadius.roundToPx() }
        val blur = Build.VERSION.SDK_INT >= 31 && manager != null && blurPx > 0 && rememberWindowBlur(manager)
        val radiusPx = with(density) { radius.toPx() }
        val top = placement.menuTopPx(WindowInsets.statusBars.getTop(density),
            with(density) { (placement as? SportDialogPlacement.Dropdown)?.topOffset?.roundToPx() ?: 0 })
        val end = with(density) { 16.dp.roundToPx() }
        val width = with(density) { menuWidth?.roundToPx() }
        SideEffect {
            val window = (view.parent as? DialogWindowProvider)?.window ?: return@SideEffect
            if (bottom) {
                window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
                @Suppress("DEPRECATION")
                window.navigationBarColor = AndroidColor.TRANSPARENT
                if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
                WindowCompat.getInsetsController(window, window.decorView)
                    .isAppearanceLightNavigationBars = glass.lightBackground
            }
            window.setGravity(when {
                top != null -> Gravity.TOP or Gravity.END
                bottom -> Gravity.BOTTOM
                else -> Gravity.CENTER
            })
            if (width != null) {
                window.attributes = window.attributes.apply {
                    x = if (top == null) 0 else end
                    y = top ?: 0
                }
                window.setLayout(width, WindowManager.LayoutParams.WRAP_CONTENT)
            }
            window.setDimAmount(glass.dimAmount.coerceIn(0f, 1f))
            window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            window.setBackgroundDrawable(GradientDrawable().apply {
                setColor((if (blur) glass.blurred else glass.fallback).toArgb())
                if (bottom) cornerRadii = floatArrayOf(radiusPx, radiusPx, radiusPx, radiusPx, 0f, 0f, 0f, 0f)
                else cornerRadius = radiusPx
            })
            if (Build.VERSION.SDK_INT >= 31) {
                window.setBackgroundBlurRadius(if (blur) blurPx else 0)
                window.clearFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
            }
        }
        val frame = Modifier.fillMaxWidth().clip(shape).border(.5.dp, glass.border, shape)
        Column(when {
            bottom -> frame.navigationBarsPadding().imePadding()
            menuWidth != null -> frame.padding(vertical = 6.dp)
            else -> frame.padding(24.dp)
        }, content = content)
    }
}
