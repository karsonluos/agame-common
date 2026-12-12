package com.robining.games.sportui.glass

import androidx.compose.runtime.mutableStateOf
import android.content.Context
import android.graphics.Matrix
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.zIndex
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SweepGradientShader
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.robining.games.sportui.theme.LocalSportHazeState
import com.robining.games.sportui.theme.LocalSportPalette
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

data class GlassSurfaceAppearance(
    val surfaceColor: Color = Color(0xFF23252A),
    val fillAlpha: Float? = null,
    val contentColor: Color = Color.White,
)

val LocalGlassSurfaceAppearance = staticCompositionLocalOf { GlassSurfaceAppearance() }
val LocalGlassSurfaceContentColor = staticCompositionLocalOf { Color.White }

@Composable
fun ProvideGlassSurfaceAppearance(
    appearance: GlassSurfaceAppearance,
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(
        LocalGlassSurfaceAppearance provides appearance,
        LocalGlassSurfaceContentColor provides appearance.contentColor,
        content = content,
    )
}

internal object GlassTiltState {
    val angleDegrees = mutableFloatStateOf(0f)

    private var activeCount = 0
    private var sensorManager: SensorManager? = null
    private var smoothedDeg = 0f

    private val listener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            val gx = event.values.getOrNull(0) ?: return
            val gy = event.values.getOrNull(1) ?: return
            val roll = (gx / 9.81f).coerceIn(-1f, 1f)
            val pitch = ((gy - 6.5f) / 6.5f).coerceIn(-1f, 1f)
            val targetDeg = (roll * 52f + pitch * 24f).coerceIn(-68f, 68f)
            smoothedDeg += (targetDeg - smoothedDeg) * 0.14f
            if (abs(smoothedDeg - angleDegrees.floatValue) > 0.35f) {
                angleDegrees.floatValue = smoothedDeg
            }
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    fun acquire(context: Context) {
        if (activeCount++ > 0) return
        val mgr = context.applicationContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
            ?: return
        val sensor = mgr.getDefaultSensor(Sensor.TYPE_GRAVITY)
            ?: mgr.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
            ?: return
        sensorManager = mgr
        mgr.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
    }

    fun release() {
        if (activeCount <= 0) return
        activeCount--
        if (activeCount == 0) {
            sensorManager?.unregisterListener(listener)
            sensorManager = null
        }
    }
}

/**
 * Binds the gravity/accelerometer tilt listener while the host screen is RESUMED
 * so glass rims and specular highlights subtly respond to device tilt.
 */
@Composable
fun BindGlassTiltSensor() {
    val view = LocalView.current
    if (view.isInEditMode) return
    val context = LocalContext.current
    LifecycleResumeEffect(context) {
        GlassTiltState.acquire(context)
        onPauseOrDispose { GlassTiltState.release() }
    }
}

internal fun Modifier.dynamicCornerGlassBorder(
    shape: Shape,
    topLeft: Color,
    bottomRight: Color,
    dim: Color,
    borderWidth: Dp = 0.85.dp,
): Modifier = drawWithContent {
    drawContent()
    val w = size.width.coerceAtLeast(1f)
    val h = size.height.coerceAtLeast(1f)
    val cx = w * 0.5f
    val cy = h * 0.5f
    val tiltDeg = GlassTiltState.angleDegrees.floatValue
    val outline = shape.createOutline(size, layoutDirection, this)
    val rimBrush = buildCornerRimBrush(w, h, cx, cy, tiltDeg, topLeft, bottomRight, dim)
    drawOutline(
        outline = outline,
        brush = rimBrush,
        style = Stroke(width = (borderWidth * 2).toPx()),
    )
}

private fun buildCornerRimBrush(
    w: Float,
    h: Float,
    cx: Float,
    cy: Float,
    tiltDeg: Float,
    topLeft: Color,
    bottomRight: Color,
    dim: Color,
): Brush {
    val a = (atan2(h.toDouble(), w.toDouble()) / (2.0 * PI))
        .toFloat()
        .coerceIn(0.01f, 0.24f)
    val rightMid = lerp(dim, bottomRight, 0.5f)
    val leftMid = lerp(dim, topLeft, 0.5f)
    val shader = SweepGradientShader(
        center = Offset(cx, cy),
        colors = listOf(rightMid, bottomRight, dim, leftMid, topLeft, dim, rightMid),
        colorStops = listOf(0f, a, 0.5f - a, 0.5f, 0.5f + a, 1f - a, 1f),
    )
    if (abs(tiltDeg) > 0.01f) {
        val matrix = Matrix()
        matrix.postRotate(tiltDeg, cx, cy)
        shader.setLocalMatrix(matrix)
    }
    return ShaderBrush(shader)
}

fun Modifier.liquidGlassSurface(
    shape: Shape,
    hazeState: HazeState?,
    light: Boolean,
    tintColor: Color,
    panel: Boolean = false,
    hazeRadius: Dp = Dp.Unspecified,
    fillAlpha: Float? = null,
    borderAlpha: Float = 0.16f,
    borderColor: Color? = null,
): Modifier {
    val defaultOpacity = if (panel) {
        if (light) 0.44f else 0.38f
    } else {
        0.18f
    }
    val opacity = (fillAlpha ?: defaultOpacity).coerceIn(0f, 1f)
    val fallbackAlpha = when {
        fillAlpha != null -> maxOf(opacity, 0.52f)
        panel -> 0.58f
        light -> 0.42f
        else -> 0.36f
    }
    val blur = when {
        hazeRadius != Dp.Unspecified -> hazeRadius
        panel -> 26.dp
        else -> 18.dp
    }

    val outerShadow = drawWithContent {
        val outline = shape.createOutline(size, layoutDirection, this)
        val path = Path().apply { addOutline(outline) }
        val baseShadowAlpha = if (light) 0.045f else 0.14f
        clipPath(path = path, clipOp = ClipOp.Difference) {
            listOf(
                Triple(2.dp.toPx(), 1.dp.toPx(), baseShadowAlpha),
                Triple(5.dp.toPx(), 2.dp.toPx(), baseShadowAlpha * 0.55f),
                Triple(9.dp.toPx(), 3.dp.toPx(), baseShadowAlpha * 0.25f),
            ).forEach { (strokePx, offsetY, alpha) ->
                translate(top = offsetY) {
                    drawOutline(
                        outline = outline,
                        color = Color.Black.copy(alpha = alpha),
                        style = Stroke(width = strokePx),
                    )
                }
            }
        }
        drawContent()
    }

    val frosted = outerShadow.clip(shape).then(
        if (hazeState != null) {
            Modifier.hazeEffect(
                state = hazeState,
                style = HazeStyle(
                    backgroundColor = Color.Transparent,
                    tint = HazeTint(tintColor.copy(alpha = opacity)),
                    fallbackTint = HazeTint(tintColor.copy(alpha = fallbackAlpha)),
                    blurRadius = blur,
                    noiseFactor = 0f,
                ),
            )
        } else {
            Modifier.background(tintColor.copy(alpha = fallbackAlpha))
        },
    )

    val sheenTopLeft = Color.White.copy(alpha = if (light) 0.18f else 0.12f)
    val sheenBottomRight = Color.White.copy(alpha = if (light) 0.08f else 0.05f)
    val lightRimBase = Color(0xFF1C2430)
    val rimTopLeft = if (light) lightRimBase.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.64f)
    val rimBottomRight = if (light) lightRimBase.copy(alpha = 0.11f) else Color.White.copy(alpha = 0.42f)
    val rimDim = if (light) lightRimBase.copy(alpha = 0.03f) else Color.White.copy(alpha = 0.12f)

    return frosted.drawWithContent {
        val w = size.width.coerceAtLeast(1f)
        val h = size.height.coerceAtLeast(1f)
        val cx = w * 0.5f
        val cy = h * 0.5f
        val tiltDeg = GlassTiltState.angleDegrees.floatValue
        val outline = shape.createOutline(size, layoutDirection, this)

        val rad = Math.toRadians((tiltDeg * 0.7).toDouble())
        val cosR = cos(rad).toFloat()
        val sinR = sin(rad).toFloat()
        val dx = cx * cosR - cy * sinR
        val dy = cx * sinR + cy * cosR
        val sheenBrush = Brush.linearGradient(
            0f to sheenTopLeft,
            0.5f to Color.Transparent,
            1f to sheenBottomRight,
            start = Offset(cx - dx, cy - dy),
            end = Offset(cx + dx, cy + dy),
        )
        drawOutline(outline = outline, brush = sheenBrush)

        drawContent()

        if (light && borderColor == null) {
            drawOutline(
                outline = outline,
                color = Color.White.copy(alpha = 0.48f),
                style = Stroke(width = 2.2.dp.toPx()),
            )
        }

        val strokeWidth = (0.65.dp * 2).toPx()
        if (borderColor != null) {
            val c = borderColor.copy(alpha = if (light && borderAlpha > 0.12f) 0.10f else borderAlpha)
            drawOutline(outline = outline, color = c, style = Stroke(width = strokeWidth))
        } else {
            val rimBrush = buildCornerRimBrush(w, h, cx, cy, tiltDeg, rimTopLeft, rimBottomRight, rimDim)
            drawOutline(outline = outline, brush = rimBrush, style = Stroke(width = strokeWidth))
        }
    }
}

@Composable
fun Modifier.glassSurface(
    shape: Shape = RoundedCornerShape(20.dp),
    hazeState: HazeState? = null,
    hazeRadius: Dp = Dp.Unspecified,
    fillAlpha: Float? = null,
    borderAlpha: Float = 0.16f,
    borderColor: Color? = null,
    surfaceColor: Color? = null,
    panel: Boolean = false,
): Modifier {
    val palette = LocalSportPalette.current
    val appearance = LocalGlassSurfaceAppearance.current
    val isLight = when {
        surfaceColor != null -> surfaceColor.luminance() > 0.5f
        else -> palette.isLight || appearance.surfaceColor.luminance() > 0.5f
    }
    val resolvedSurfaceColor = surfaceColor ?: palette.glassSurface
    val resolvedFillAlpha = fillAlpha ?: appearance.fillAlpha

    return liquidGlassSurface(
        shape = shape,
        hazeState = hazeState,
        light = isLight,
        tintColor = resolvedSurfaceColor,
        panel = panel,
        hazeRadius = hazeRadius,
        fillAlpha = resolvedFillAlpha,
        borderAlpha = borderAlpha,
        borderColor = borderColor,
    )
}

@Composable
fun GlassCircleButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    hazeState: HazeState? = null,
    surfaceColor: Color? = null,
    fillAlpha: Float? = null,
    borderAlpha: Float = 0.18f,
    content: @Composable BoxScope.() -> Unit,
) {
    Box(
        modifier = modifier
            .defaultMinSize(minWidth = 44.dp, minHeight = 44.dp)
            .glassSurface(
                shape = CircleShape,
                hazeState = hazeState,
                surfaceColor = surfaceColor,
                fillAlpha = fillAlpha,
                borderAlpha = borderAlpha,
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
        content = content,
    )
}

val LocalSportPopupAnchorBounds = staticCompositionLocalOf<androidx.compose.ui.unit.IntRect?> { null }

/**
 * In-window liquid-glass overlay powered by Haze (`hazeSource` + `hazeEffect`),
 * delivering real GPU Gaussian backdrop blur on every Android device when the
 * host wraps its underlying screen content in `Modifier.sportHazeSource()` and
 * renders this overlay as a sibling inside the same root `Box`.
 */
@Composable
fun SportGlassWindow(
    bottom: Boolean,
    onDismissRequest: () -> Unit,
    menu: Boolean = false,
    topOffset: Dp = 56.dp,
    menuWidth: Dp = Dp.Unspecified,
    menuAlignment: Alignment = Alignment.TopEnd,
    anchorBounds: androidx.compose.ui.unit.IntRect? = null,
    alignEnd: Boolean = true,
    placeLeftOfAnchor: Boolean = false,
    surfaceColor: Color? = null,
    hazeState: HazeState? = LocalSportHazeState.current,
    content: @Composable () -> Unit,
) {
    BackHandler(onBack = onDismissRequest)
    val palette = LocalSportPalette.current
    val resolvedSurface = surfaceColor ?: glassAppearance(GlassScene.PAGE, palette.isLight).surfaceColor
    val isLight = resolvedSurface.luminance() > 0.5f
    val fillAlpha = if (hazeState != null) {
        if (isLight) 0.38f else 0.32f
    } else {
        if (isLight) 0.94f else 0.92f
    }
    val shape = when {
        bottom -> RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
        menu -> RoundedCornerShape(22.dp)
        else -> RoundedCornerShape(28.dp)
    }
    val scrimColor = when {
        menu -> Color.Black.copy(alpha = if (isLight) 0.06f else 0.14f)
        isLight -> Color.Black.copy(alpha = 0.20f)
        else -> Color.Black.copy(alpha = 0.36f)
    }
    val dismissInteraction = remember { MutableInteractionSource() }
    val panelInteraction = remember { MutableInteractionSource() }
    val density = androidx.compose.ui.platform.LocalDensity.current
    val marginPx = with(density) { 16.dp.roundToPx() }
    val gapPx = with(density) { 8.dp.roundToPx() }
    val pointToAnchor = LocalSportPopupPointer.current && menu && !placeLeftOfAnchor
    val pointer = remember(anchorBounds) { mutableStateOf<PopupPointer?>(null) }
    var overlaySize by remember { androidx.compose.runtime.mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    var overlayRootOffset by remember { androidx.compose.runtime.mutableStateOf(androidx.compose.ui.unit.IntOffset.Zero) }
    var panelSize by remember { androidx.compose.runtime.mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .zIndex(100f)
            .onGloballyPositioned { coords ->
                overlaySize = coords.size
                val pos = coords.positionInWindow()
                overlayRootOffset = androidx.compose.ui.unit.IntOffset(pos.x.toInt(), pos.y.toInt())
            }
            .background(scrimColor)
            .clickable(
                interactionSource = dismissInteraction,
                indication = null,
                onClick = onDismissRequest,
            ),
    ) {
        val menuSizeModifier = if (menuWidth != Dp.Unspecified) {
            Modifier.width(menuWidth)
        } else {
            Modifier
                .width(androidx.compose.foundation.layout.IntrinsicSize.Max)
                .widthIn(min = 136.dp, max = 220.dp)
        }
        val panelModifier = when {
            bottom -> Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
            menu && anchorBounds != null -> {
                Modifier
                    .align(Alignment.TopStart)
                    .offset {
                        val relLeft = anchorBounds.left - overlayRootOffset.x
                        val relTop = anchorBounds.top - overlayRootOffset.y
                        val relRight = anchorBounds.right - overlayRootOffset.x
                        val relBottom = anchorBounds.bottom - overlayRootOffset.y
                        val containerW = overlaySize.width.coerceAtLeast(panelSize.width + marginPx * 2)
                        val containerH = overlaySize.height.coerceAtLeast(panelSize.height + marginPx * 2)
                        val maxX = (containerW - panelSize.width - marginPx).coerceAtLeast(marginPx)
                        val maxY = (containerH - panelSize.height - marginPx).coerceAtLeast(marginPx)
                        if (placeLeftOfAnchor) {
                            val leftX = relLeft - panelSize.width - gapPx
                            val x = leftX.coerceIn(marginPx, maxX)
                            val y = relTop.coerceIn(marginPx, maxY)
                            androidx.compose.ui.unit.IntOffset(x, y)
                        } else {
                            val preferredX = if (alignEnd) {
                                relRight - panelSize.width
                            } else {
                                relLeft
                            }
                            val x = preferredX.coerceIn(marginPx, maxX)
                            val belowY = relBottom + gapPx
                            val aboveY = relTop - panelSize.height - gapPx
                            val y = if (belowY + panelSize.height + marginPx <= containerH) {
                                belowY
                            } else {
                                aboveY.coerceAtLeast(marginPx)
                            }
                            androidx.compose.ui.unit.IntOffset(x, y)
                        }
                    }
                    .then(menuSizeModifier)
            }
            menu -> Modifier
                .align(menuAlignment)
                .statusBarsPadding()
                .padding(top = topOffset, start = 16.dp, end = 16.dp)
                .then(menuSizeModifier)
            else -> Modifier
                .align(Alignment.Center)
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
        }
        Box(
            modifier = panelModifier
                .onSizeChanged { panelSize = it }
                .then(if (pointToAnchor && anchorBounds != null) {
                    Modifier.onGloballyPositioned { coords ->
                        val pos = coords.positionInWindow()
                        pointer.value = PopupPointer(anchorBounds.center.x - pos.x, pos.y >= anchorBounds.bottom)
                    }.popupPointer(pointer, resolvedSurface.copy(alpha = fillAlpha))
                } else Modifier)
                .glassSurface(
                    shape = shape,
                    hazeState = hazeState,
                    hazeRadius = 24.dp,
                    fillAlpha = fillAlpha,
                    surfaceColor = resolvedSurface,
                    panel = true,
                )
                .clickable(
                    interactionSource = panelInteraction,
                    indication = null,
                    onClick = {},
                ),
        ) {
            content()
        }
    }
}

/**
 * Translucent liquid-glass dropdown menu.
 *
 * - When [inWindowOverlay] is `true` (and rendered as a sibling to `Modifier.sportHazeSource()`
 *   inside a full-screen root `Box`), renders an in-window Haze-blurred glass menu.
 * - When [inWindowOverlay] is `false` (default, safe for inline 44dp icon-button anchors),
 *   renders an anchored Material `DropdownMenu` with crisp high-contrast frosted styling.
 */
@Composable
fun GlassDropdownMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    topOffset: Dp = 56.dp,
    width: Dp = Dp.Unspecified,
    menuAlignment: Alignment = Alignment.TopEnd,
    anchorBounds: androidx.compose.ui.unit.IntRect? = null,
    alignEnd: Boolean = true,
    placeLeftOfAnchor: Boolean = false,
    surfaceColor: Color? = null,
    hazeState: HazeState? = LocalSportHazeState.current,
    inWindowOverlay: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    if (!expanded) return
    val palette = LocalSportPalette.current
    val resolvedSurface = surfaceColor ?: glassAppearance(GlassScene.PAGE, palette.isLight).surfaceColor
    val isLight = resolvedSurface.luminance() > 0.5f
    val shape = RoundedCornerShape(22.dp)
    if (inWindowOverlay) {
        SportGlassWindow(
            bottom = false,
            menu = true,
            topOffset = topOffset,
            menuWidth = width,
            menuAlignment = menuAlignment,
            anchorBounds = anchorBounds,
            alignEnd = alignEnd,
            placeLeftOfAnchor = placeLeftOfAnchor,
            surfaceColor = resolvedSurface,
            hazeState = hazeState,
            onDismissRequest = onDismissRequest,
        ) {
            Column(
                modifier = modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp),
                content = content,
            )
        }
    } else {
        DropdownMenu(
            expanded = expanded,
            onDismissRequest = onDismissRequest,
            modifier = modifier
                .clip(shape)
                .dynamicCornerGlassBorder(
                    shape = shape,
                    topLeft = if (isLight) Color(0xFF1C2430).copy(alpha = 0.14f) else Color.White.copy(alpha = 0.48f),
                    bottomRight = if (isLight) Color(0xFF1C2430).copy(alpha = 0.08f) else Color.White.copy(alpha = 0.26f),
                    dim = if (isLight) Color(0xFF1C2430).copy(alpha = 0.03f) else Color.White.copy(alpha = 0.10f),
                    borderWidth = 0.65.dp,
                ),
            shape = shape,
            containerColor = resolvedSurface.copy(alpha = if (isLight) 0.96f else 0.94f),
            tonalElevation = 0.dp,
            shadowElevation = 10.dp,
            content = content,
        )
    }
}

fun Modifier.mapHeaderActionGlass(light: Boolean, button: Boolean = false): Modifier {
    val tint = when {
        light && button -> Color(0xC0FFFFFF)
        light -> Color(0x36FFFFFF)
        button -> Color(0x407FA5CB)
        else -> Color(0x206E9BC8)
    }
    val lightRimBase = Color(0xFF1C2430)
    return clip(CircleShape)
        .background(tint)
        .dynamicCornerGlassBorder(
            shape = CircleShape,
            topLeft = if (light) lightRimBase.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.64f),
            bottomRight = if (light) lightRimBase.copy(alpha = 0.11f) else Color.White.copy(alpha = 0.42f),
            dim = if (light) lightRimBase.copy(alpha = 0.03f) else Color.White.copy(alpha = 0.12f),
            borderWidth = 0.65.dp,
        )
}

fun Modifier.mapGlassSurface(
    shape: Shape,
    hazeState: HazeState?,
    light: Boolean,
    panel: Boolean = false,
): Modifier = sceneGlass(
    shape = shape,
    hazeState = hazeState,
    scene = GlassScene.FULLSCREEN_MAP,
    light = light,
    role = if (panel) GlassRole.PANEL else GlassRole.CONTROL,
)

fun Modifier.mapStatusBarGlass(hazeState: HazeState?, light: Boolean): Modifier {
    val tint = if (light) Color(0xFFEDEDE9) else Color(0xFF263E56)
    val fade = Brush.verticalGradient(
        0f to Color.White,
        0.55f to Color.White,
        1f to Color.Transparent,
    )
    val scrim = Brush.verticalGradient(
        0f to tint.copy(alpha = 0.82f),
        0.58f to tint.copy(alpha = 0.49f),
        1f to Color.Transparent,
    )
    return if (hazeState != null) {
        hazeEffect(
            hazeState,
            HazeStyle(
                backgroundColor = Color.Transparent,
                tint = HazeTint(tint.copy(alpha = 0.50f)),
                fallbackTint = HazeTint(scrim),
                blurRadius = 22.dp,
                noiseFactor = 0f,
            ),
        ) { mask = fade }
    } else {
        background(scrim)
    }
}
