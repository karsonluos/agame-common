package com.robining.games.sportui.dialog

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.robining.games.sportui.glass.GlassRole
import com.robining.games.sportui.glass.GlassScene
import com.robining.games.sportui.glass.dialogGlassAppearance
import com.robining.games.sportui.glass.sceneGlass
import dev.chrisbanes.haze.HazeState


data class SportPermissionItem(
    val id: String,
    val title: String,
    val description: String,
    val granted: Boolean,
    val required: Boolean = false,
    val settingsIcon: Int? = null,
    val enabled: Boolean = true,
    val onClick: () -> Unit,
)

data class SportPermissionColors(
    val accent: Color,
    val surface: Color,
    val inactive: Color,
    val secondary: Color,
    val foreground: Color = Color.White,
    val onAccent: Color = Color.Black,
)

/** Pass the foreground scene and the same HazeState as its content, or null for tint fallback. */
data class SportPermissionGlass(
    val scene: GlassScene,
    val light: Boolean,
    val hazeState: HazeState? = null,
) {
    fun colors(accent: Color, onAccent: Color): SportPermissionColors {
        val appearance = dialogGlassAppearance(scene, light)
        return SportPermissionColors(
            accent = accent,
            surface = appearance.surfaceColor,
            inactive = appearance.contentColor.copy(alpha = if (light) 0.12f else 0.14f),
            secondary = appearance.contentColor.copy(alpha = if (light) 0.77f else 0.82f),
            foreground = appearance.contentColor,
            onAccent = onAccent,
        )
    }
}

internal fun canContinuePermissions(grants: List<Pair<Boolean, Boolean>>, busy: Boolean): Boolean =
    !busy && grants.isNotEmpty() && grants.all { (required, granted) -> !required || granted }

/** The host reads real grants, owns permission launchers and rechecks access before continuing. */
@Composable
fun SportPermissionSheet(
    title: String,
    prefix: String,
    pathText: String,
    suffix: String,
    requiredLabel: String,
    optionalLabel: String,
    cancelLabel: String,
    confirmLabel: String,
    items: List<SportPermissionItem>,
    colors: SportPermissionColors,
    onCancel: () -> Unit,
    onContinue: () -> Unit,
    busy: Boolean = false,
) = SportPermissionSheet(
    title, prefix, pathText, suffix, requiredLabel, optionalLabel, cancelLabel, confirmLabel,
    items, colors, onCancel, onContinue, glass = null, busy = busy,
)

@Composable
fun SportPermissionSheet(
    title: String,
    prefix: String,
    pathText: String,
    suffix: String,
    requiredLabel: String,
    optionalLabel: String,
    cancelLabel: String,
    confirmLabel: String,
    items: List<SportPermissionItem>,
    colors: SportPermissionColors,
    onCancel: () -> Unit,
    onContinue: () -> Unit,
    glass: SportPermissionGlass?,
    busy: Boolean = false,
) {
    val ready = canContinuePermissions(items.map { it.required to it.granted }, busy)
    BackHandler { onCancel() }

    val listScrollState = rememberScrollState()

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(if (glass?.light == true) Color(0x55000000) else Color(0x99000000))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            )
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 20.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .widthIn(max = 560.dp)
                .fillMaxWidth()
                .then(
                    if (glass != null) Modifier.sceneGlass(
                        RoundedCornerShape(24.dp), glass.hazeState, glass.scene, glass.light, GlassRole.DIALOG,
                    ) else Modifier.clip(RoundedCornerShape(24.dp))
                        .background(colors.surface)
                        .border(1.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(24.dp)),
                )
                .padding(18.dp),
        ) {
            Box(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .fillMaxWidth()
                    .drawWithContent {
                        drawContent()
                        if (listScrollState.maxValue > 0) {
                            val thumbWidth = 3.dp.toPx()
                            val viewH = size.height
                            val contentH = viewH + listScrollState.maxValue
                            val thumbH = (viewH * (viewH / contentH)).coerceIn(minOf(24.dp.toPx(), viewH), viewH)
                            val thumbY = (viewH - thumbH) * (listScrollState.value.toFloat() / listScrollState.maxValue)
                            drawRoundRect(
                                color = colors.foreground.copy(alpha = 0.28f),
                                topLeft = Offset(size.width - thumbWidth, thumbY),
                                size = Size(thumbWidth, thumbH),
                                cornerRadius = CornerRadius(thumbWidth / 2f, thumbWidth / 2f),
                            )
                        }
                    },
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(listScrollState)
                        .padding(end = if (listScrollState.maxValue > 0) 6.dp else 0.dp),
                ) {
                    Text(
                        text = title,
                        color = colors.foreground,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold,
                    )

                    Spacer(Modifier.height(6.dp))

                    Text(
                        text = buildAnnotatedString {
                            withStyle(SpanStyle(color = colors.secondary)) { append(prefix) }
                            withStyle(SpanStyle(color = colors.accent, fontWeight = FontWeight.Medium)) {
                                append(pathText)
                            }
                            withStyle(SpanStyle(color = colors.secondary)) { append(suffix) }
                        },
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                    )

                    Spacer(Modifier.height(4.dp))

                    items.forEach { item ->
                        key(item.id) {
                            PermissionRow(item, if (item.required) requiredLabel else optionalLabel, colors, busy, glass?.light == true)
                        }
                    }
                }

                if (listScrollState.canScrollForward) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .height(20.dp)
                            .background(
                                Brush.verticalGradient(
                                    colors = listOf(Color.Transparent, colors.surface),
                                ),
                            ),
                    )
                }
            }

            Spacer(Modifier.height(12.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 44.dp)
                        .clip(CircleShape)
                        .background(colors.inactive)
                        .clickable(role = Role.Button, onClick = onCancel),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = cancelLabel,
                        color = colors.foreground,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                        textAlign = TextAlign.Center,
                    )
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 44.dp)
                        .clip(CircleShape)
                        .background(if (ready) colors.accent else colors.inactive)
                        .clickable(enabled = ready, role = Role.Button, onClick = onContinue),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = confirmLabel,
                        color = if (ready) colors.onAccent else colors.secondary,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
    }
}

@Composable
private fun PermissionRow(item: SportPermissionItem, badge: String, colors: SportPermissionColors, busy: Boolean, light: Boolean) {
    val required = item.required
    val isOn = item.granted
    val enabled = item.enabled && !busy
    val settingsIcon = item.settingsIcon
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = 12.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = item.title,
                    modifier = Modifier.weight(1f, fill = false),
                    color = colors.foreground,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = badge,
                    color = if (required) (if (light) Color(0xFFAB2B20) else Color(0xFFFF8877)) else colors.secondary,
                    fontSize = 10.sp,
                    modifier = Modifier
                        .clip(RoundedCornerShape(5.dp))
                        .background(
                            if (required) Color(0x29FF453A) else colors.foreground.copy(alpha = 0.10f)
                        )
                        .padding(horizontal = 6.dp, vertical = 2.dp),
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = item.description,
                color = colors.secondary,
                fontSize = 12.sp,
                lineHeight = 17.sp,
            )
        }

        if (settingsIcon != null) {
            Box(Modifier.size(48.dp, 28.dp).clip(CircleShape).background(colors.inactive)
                .clickable(enabled = enabled, role = Role.Button, onClick = item.onClick),
                contentAlignment = Alignment.Center) {
                Icon(painterResource(settingsIcon), item.title, Modifier.size(14.dp), tint = colors.foreground)
            }
        } else {
            // 受控开关：状态严格由系统真实权限驱动，不会在异步授权前提前翻成开
            Row(
                modifier = Modifier
                    .size(width = 48.dp, height = 28.dp)
                    .clip(CircleShape)
                    .background(if (isOn) colors.accent else colors.inactive)
                    .semantics { contentDescription = item.title }
                    .toggleable(isOn, enabled, Role.Switch) { item.onClick() }
                    .padding(horizontal = 3.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = if (isOn) Arrangement.End else Arrangement.Start,
            ) {
                Box(
                    modifier = Modifier
                        .size(20.dp)
                        .clip(CircleShape)
                        .background(Color.White),
                )
            }
        }
    }
}
