package com.robining.games.sportui.dialog

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import com.robining.games.sportui.glass.LocalSportPopupPointer
import com.robining.games.sportui.glass.PopupPointer
import com.robining.games.sportui.glass.popupPointer
import com.robining.games.sportui.tracks.SportRecordActionLabels
import com.robining.games.sportui.tracks.sportRecordingActions
import com.robining.games.sportcore.SportMenu
import com.robining.games.sportui.glass.GlassScene
import com.robining.games.sportui.glass.glassAppearance
import androidx.compose.ui.res.painterResource
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import com.robining.games.sportui.R
import com.robining.games.sportui.glass.GlassCircleButton
import com.robining.games.sportui.glass.GlassDropdownMenu
import com.robining.games.sportui.glass.SportGlassWindow
import com.robining.games.sportui.glass.glassSurface
import com.robining.games.sportui.theme.LocalSportHazeState
import com.robining.games.sportui.theme.LocalSportPalette
import dev.chrisbanes.haze.HazeState

/** Single action item inside [SportGlassBottomSheet]. */
data class SportSheetAction(
    val id: String,
    val title: String,
    val subtitle: String = "",
    val icon: ImageVector? = null,
    val destructive: Boolean = false,
    val enabled: Boolean = true,
    val onClick: () -> Unit,
)

/**
 * Reusable liquid-glass bottom sheet with real Android 12+ backdrop blur,
 * supporting dynamic action rows and/or arbitrary Compose content.
 */
@Composable
fun SportGlassBottomSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    title: String = "",
    subtitle: String = "",
    actions: List<SportSheetAction> = emptyList(),
    showCloseButton: Boolean = true,
    hazeState: HazeState? = LocalSportHazeState.current,
    content: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val palette = LocalSportPalette.current

    SportGlassWindow(bottom = true, onDismissRequest = onDismissRequest, hazeState = hazeState) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .imePadding()
                .padding(horizontal = 20.dp)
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
            Spacer(Modifier.height(14.dp))

            if (title.isNotBlank() || showCloseButton) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        if (title.isNotBlank()) {
                            Text(title, color = palette.onSurface, fontSize = 19.sp, fontWeight = FontWeight.Bold)
                        }
                        if (subtitle.isNotBlank()) {
                            Spacer(Modifier.height(2.dp))
                            Text(subtitle, color = palette.onSurfaceSecondary, fontSize = 13.sp)
                        }
                    }
                    if (showCloseButton) {
                        GlassCircleButton(onClick = onDismissRequest, modifier = Modifier.size(36.dp)) {
                            Icon(Icons.Default.Close, stringResource(R.string.sportui_close), tint = palette.onSurface, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }

            if (content != null) {
                content()
                if (actions.isNotEmpty()) Spacer(Modifier.height(14.dp))
            }

            if (actions.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(20.dp))
                        .background(
                            if (palette.isLight) Color.White.copy(alpha = 0.58f)
                            else Color.Black.copy(alpha = 0.24f),
                        ),
                ) {
                    actions.forEachIndexed { index, action ->
                        if (index > 0) {
                            HorizontalDivider(
                                modifier = Modifier.padding(horizontal = 16.dp),
                                thickness = 0.5.dp,
                                color = palette.divider,
                            )
                        }
                        val tint = when {
                            !action.enabled -> palette.onSurfaceSecondary.copy(alpha = 0.45f)
                            action.destructive -> palette.danger
                            else -> palette.onSurface
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = action.enabled) {
                                    onDismissRequest()
                                    action.onClick()
                                }
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            if (action.icon != null) {
                                Icon(action.icon, null, tint = tint, modifier = Modifier.size(21.dp))
                            }
                            Column(Modifier.weight(1f)) {
                                Text(action.title, color = tint, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                                if (action.subtitle.isNotBlank()) {
                                    Text(action.subtitle, color = palette.onSurfaceSecondary, fontSize = 12.sp)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** A recording capsule's anchored actions. The host owns the current session and its labels. */
@Composable
fun SportRecordingPopup(
    expanded: Boolean,
    isPaused: Boolean,
    labels: SportRecordActionLabels,
    onDismiss: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onFinish: () -> Unit,
    light: Boolean,
    scene: GlassScene = GlassScene.PAGE,
    hazeState: HazeState? = LocalSportHazeState.current,
    anchorBounds: IntRect? = null,
    inWindowOverlay: Boolean = false,
    finishDestructive: Boolean = false,
) {
    if (!expanded) return
    val appearance = glassAppearance(scene, light)
    val actions = sportRecordingActions(isPaused, labels, onPause, onResume, onFinish)
    CompositionLocalProvider(LocalSportPopupPointer provides true) {
        SportGlassPopupMenu(
            expanded = true, onDismissRequest = onDismiss, hazeState = hazeState,
            inWindowOverlay = inWindowOverlay, anchorBounds = anchorBounds,
            surfaceColor = appearance.surfaceColor,
        ) {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (isPaused && labels.paused.isNotBlank()) {
                    Text(labels.paused, color = appearance.contentColor.copy(alpha = 0.74f),
                        fontSize = 13.sp, fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
                }
                actions.forEachIndexed { index, item ->
                    val row = if (item.destructive && !finishDestructive) item.copy(destructive = false) else item
                    PopupRow(row, index > 0 || isPaused, light, appearance.contentColor, null, onDismiss)
                }
                if (labels.cancel.isNotBlank()) {
                    PopupRow(SportPopupAction("cancel", labels.cancel, onClick = {}),
                        true, light, appearance.contentColor, null, onDismiss)
                }
            }
        }
    }
}

/** Single item inside [SportGlassPopupMenu]. */
data class SportPopupAction(
    val id: String,
    val title: String,
    val icon: ImageVector? = null,
    val destructive: Boolean = false,
    val locked: Boolean = false,
    val onClick: () -> Unit,
)

/**
 * Anchored liquid-glass popup menu with real backdrop blur, clean divider-separated rows, and no title.
 * Place inside a `Box` wrapping the anchor control.
 */
@Composable
fun SportGlassPopupMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    items: List<SportPopupAction> = emptyList(),
    hazeState: HazeState? = LocalSportHazeState.current,
    alignEnd: Boolean = false,
    width: Dp = Dp.Unspecified,
    surfaceColor: Color? = null,
    inWindowOverlay: Boolean = false,
    topOffset: Dp = 56.dp,
    menuAlignment: Alignment = Alignment.TopEnd,
    anchorBounds: IntRect? = null,
    placeLeftOfAnchor: Boolean = false,
    content: (@Composable ColumnScope.() -> Unit)? = null,
) {
    if (!expanded) return
    val palette = LocalSportPalette.current
    val resolvedSurface = surfaceColor ?: if (palette.isLight) Color(0xFFFFFCF5) else Color(0xFF23252A)
    val isLight = resolvedSurface.red * 0.299f + resolvedSurface.green * 0.587f + resolvedSurface.blue * 0.114f > 0.5f
    val itemTextColor = if (isLight) Color(0xFF151519) else Color.White

    val menuBody: @Composable ColumnScope.() -> Unit = {
        items.forEachIndexed { index, item ->
            PopupRow(item, index > 0, isLight, itemTextColor, null, onDismissRequest)
        }
        content?.invoke(this)
    }

    if (inWindowOverlay) {
        GlassDropdownMenu(
            expanded = true,
            onDismissRequest = onDismissRequest,
            modifier = modifier,
            topOffset = topOffset,
            width = width,
            menuAlignment = menuAlignment,
            anchorBounds = anchorBounds,
            alignEnd = alignEnd,
            placeLeftOfAnchor = placeLeftOfAnchor,
            surfaceColor = resolvedSurface,
            hazeState = hazeState,
            inWindowOverlay = true,
            content = menuBody,
        )
        return
    }

    val density = LocalDensity.current
    val marginPx = with(density) { 16.dp.roundToPx() }
    val pointed = LocalSportPopupPointer.current
    val pointer = remember { mutableStateOf<PopupPointer?>(null) }
    val gapPx = with(density) { (if (pointed) 1.dp else 6.dp).roundToPx() }
    val sizeModifier = if (width != Dp.Unspecified) {
        modifier.width(width)
    } else {
        modifier.width(IntrinsicSize.Max).widthIn(min = 136.dp, max = 220.dp)
    }
    Popup(
        popupPositionProvider = object : PopupPositionProvider {
            override fun calculatePosition(
                anchorBounds: IntRect,
                windowSize: IntSize,
                layoutDirection: LayoutDirection,
                popupContentSize: IntSize,
            ): IntOffset {
                val maxX = (windowSize.width - popupContentSize.width - marginPx).coerceAtLeast(marginPx)
                val preferredX = if (alignEnd) {
                    anchorBounds.right - popupContentSize.width - marginPx
                } else {
                    anchorBounds.left
                }
                val x = preferredX.coerceIn(marginPx, maxX)
                val belowY = anchorBounds.bottom + gapPx
                val aboveY = anchorBounds.top - popupContentSize.height - gapPx
                val y = if (belowY + popupContentSize.height + marginPx <= windowSize.height) {
                    belowY
                } else {
                    aboveY.coerceAtLeast(marginPx)
                }
                if (pointed) pointer.value = PopupPointer((anchorBounds.center.x - x).toFloat(), y >= anchorBounds.bottom)
                return IntOffset(x, y)
            }
        },
        onDismissRequest = onDismissRequest,
        properties = PopupProperties(focusable = true),
    ) {
        Column(
            modifier = sizeModifier
                .then(if (pointed) Modifier.padding(vertical = 7.dp)
                    .popupPointer(pointer, resolvedSurface.copy(alpha = if (isLight) 0.92f else 0.88f))
                    else Modifier)
                .glassSurface(
                    shape = RoundedCornerShape(22.dp),
                    hazeState = null,
                    fillAlpha = if (isLight) 0.92f else 0.88f,
                    surfaceColor = resolvedSurface,
                    panel = true,
                )
                .padding(vertical = 6.dp),
            content = menuBody,
        )
    }
}

/**
 * Centered liquid-glass modal dialog with real Android 12+ backdrop blur,
 * supporting title, message, dynamic Compose content slot, and configurable buttons.
 */
@Composable
fun SportGlassDialog(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    title: String = "",
    message: String = "",
    icon: ImageVector? = null,
    confirmLabel: String = stringResource(R.string.sportui_ok),
    dismissLabel: String? = stringResource(R.string.sportui_cancel),
    destructiveConfirm: Boolean = false,
    onConfirm: (() -> Unit)? = null,
    onDismissAction: (() -> Unit)? = null,
    hazeState: HazeState? = LocalSportHazeState.current,
    content: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val palette = LocalSportPalette.current

    SportGlassWindow(bottom = false, onDismissRequest = onDismissRequest, hazeState = hazeState) {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .padding(horizontal = 22.dp, vertical = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (icon != null) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(CircleShape)
                        .background((if (destructiveConfirm) palette.danger else palette.accent).copy(alpha = 0.16f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = if (destructiveConfirm) palette.danger else palette.accent,
                        modifier = Modifier.size(24.dp),
                    )
                }
                Spacer(Modifier.height(12.dp))
            }
            if (title.isNotBlank()) {
                Text(
                    text = title,
                    color = palette.onSurface,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                )
                Spacer(Modifier.height(8.dp))
            }
            if (message.isNotBlank()) {
                Text(
                    text = message,
                    color = palette.onSurfaceSecondary,
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    textAlign = TextAlign.Center,
                )
            }
            if (content != null) {
                Spacer(Modifier.height(14.dp))
                content()
            }
            Spacer(Modifier.height(20.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (!dismissLabel.isNullOrBlank()) {
                    TextButton(
                        onClick = {
                            onDismissAction?.invoke()
                            onDismissRequest()
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(46.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(palette.onSurface.copy(alpha = 0.10f)),
                    ) {
                        Text(dismissLabel, color = palette.onSurface, fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    }
                }
                if (onConfirm != null) {
                    Button(
                        onClick = {
                            onConfirm()
                            onDismissRequest()
                        },
                        modifier = Modifier
                            .weight(1f)
                            .height(46.dp),
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (destructiveConfirm) palette.danger else palette.accent,
                            contentColor = palette.onAccent,
                        ),
                    ) {
                        Text(confirmLabel, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

/** Single permission entry displayed inside [SportPermissionDialog] (supports 1 or multiple merged permissions). */
data class SportPermissionDisclosureItem(
    val icon: ImageVector,
    val title: String,
    val description: String,
    val badgeText: String? = null,
)

/**
 * Compliance-friendly liquid-glass permission disclosure dialog that supports
 * either a single permission or multiple merged permissions in one unified modal.
 */
@Composable
fun SportPermissionDialog(
    title: String,
    permissions: List<SportPermissionDisclosureItem>,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    subtitle: String = "",
    headerIcon: ImageVector = Icons.Default.Security,
    confirmLabel: String = stringResource(R.string.sportui_continue),
    dismissLabel: String = stringResource(R.string.sportui_not_now),
    privacyLinkText: String? = null,
    onPrivacyClick: (() -> Unit)? = null,
    hazeState: HazeState? = LocalSportHazeState.current,
) {
    val palette = LocalSportPalette.current
    SportGlassDialog(
        onDismissRequest = onDismiss,
        modifier = modifier,
        title = title,
        message = subtitle,
        icon = headerIcon,
        confirmLabel = confirmLabel,
        dismissLabel = dismissLabel,
        onConfirm = onConfirm,
        hazeState = hazeState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 280.dp)
                .verticalScroll(rememberScrollState())
                .clip(RoundedCornerShape(18.dp))
                .background(
                    if (palette.isLight) Color.White.copy(alpha = 0.55f)
                    else Color.Black.copy(alpha = 0.24f),
                )
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            permissions.forEachIndexed { index, item ->
                if (index > 0) {
                    HorizontalDivider(thickness = 0.5.dp, color = palette.divider)
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top,
                ) {
                    Box(
                        modifier = Modifier
                            .size(34.dp)
                            .clip(CircleShape)
                            .background(palette.accent.copy(alpha = 0.16f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(item.icon, null, tint = palette.accent, modifier = Modifier.size(18.dp))
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(item.title, color = palette.onSurface, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                            if (!item.badgeText.isNullOrBlank()) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(palette.accent.copy(alpha = 0.16f))
                                        .padding(horizontal = 6.dp, vertical = 1.dp),
                                ) {
                                    Text(item.badgeText, color = palette.accent, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                        Spacer(Modifier.height(2.dp))
                        Text(item.description, color = palette.onSurfaceSecondary, fontSize = 12.sp, lineHeight = 17.sp)
                    }
                }
            }
        }
        if (!privacyLinkText.isNullOrBlank() && onPrivacyClick != null) {
            Spacer(Modifier.height(10.dp))
            Text(
                text = privacyLinkText,
                color = palette.accent,
                fontSize = 12.sp,
                textDecoration = TextDecoration.Underline,
                modifier = Modifier.clickable(onClick = onPrivacyClick),
            )
        }
    }
}


private data class BoundAction(val item: SportPopupAction, val divider: Boolean)

private fun boundActions(menu: SportMenu, items: List<SportPopupAction>): List<BoundAction> {
    val actions = items.associateBy { it.id }
    require(actions.size == items.size) { "Duplicate menu binding" }
    return menu.resolve(actions.keys).map { BoundAction(actions.getValue(it.id), it.dividerBefore) }
}

/** Bind local labels and guarded callbacks to a product menu without relying on row indices. */
@Composable
fun SportConfiguredPopup(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    menu: SportMenu,
    items: List<SportPopupAction>,
    light: Boolean,
    scene: GlassScene = GlassScene.PAGE,
    hazeState: HazeState? = LocalSportHazeState.current,
    drawables: Map<String, Int> = emptyMap(),
    inWindowOverlay: Boolean = true,
    alignEnd: Boolean = false,
) {
    if (!expanded) return
    val rows = boundActions(menu, items)
    if (rows.isEmpty()) {
        LaunchedEffect(Unit) { onDismissRequest() }
        return
    }
    val appearance = glassAppearance(scene, light)
    SportGlassPopupMenu(
        expanded = true,
        onDismissRequest = onDismissRequest,
        hazeState = hazeState,
        alignEnd = alignEnd,
        surfaceColor = appearance.surfaceColor,
        inWindowOverlay = inWindowOverlay,
    ) {
        rows.forEach { row ->
            key(row.item.id) {
                PopupRow(row.item, row.divider, light, appearance.contentColor, drawables[row.item.id], onDismissRequest)
            }
        }
    }
}

@Composable
private fun PopupRow(
    item: SportPopupAction,
    divider: Boolean,
    isLight: Boolean,
    itemTextColor: Color,
    drawable: Int?,
    onDismissRequest: () -> Unit,
) {
    val palette = LocalSportPalette.current
    val dividerColor = if (isLight) Color.Black.copy(alpha = 0.09f) else Color.White.copy(alpha = 0.12f)
    if (divider) {
        HorizontalDivider(
            modifier = Modifier.padding(horizontal = 14.dp),
            thickness = 0.5.dp,
            color = dividerColor,
        )
    }
    val tint = if (item.destructive) palette.danger else itemTextColor
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 46.dp)
            .clickable(role = Role.Button) {
                onDismissRequest()
                item.onClick()
            }
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (drawable != null) {
            Icon(painterResource(drawable), contentDescription = null, tint = tint, modifier = Modifier.size(19.dp))
            Spacer(Modifier.width(10.dp))
        } else if (item.icon != null) {
            Icon(item.icon, contentDescription = null, tint = tint, modifier = Modifier.size(19.dp))
            Spacer(Modifier.width(10.dp))
        }
        Text(
            text = item.title,
            color = tint,
            fontSize = 16.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (item.locked) {
            Spacer(Modifier.width(8.dp))
            Icon(Icons.Default.Lock, contentDescription = "Locked", tint = palette.onSurfaceSecondary, modifier = Modifier.size(16.dp))
        }
    }
}
