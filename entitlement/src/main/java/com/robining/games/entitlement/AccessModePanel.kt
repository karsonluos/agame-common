package com.robining.games.entitlement

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * [AccessModePanel] 与 [AccessModeDialog] 的可定制文案集合，支持各应用国际化或按需替换。
 */
public data class AccessModePanelStrings(
    public val title: String = "会员与广告模式",
    public val subtitle: String = "支持切换跟随购买（标准模式）或独立开启免会员、免广告",
    public val standardTitle: String = "标准模式（跟随购买）",
    public val standardDescription: String = "会员权益与免广告严格跟随真实购买状态",
    public val customTitle: String = "非标准模式（自定义开关）",
    public val customDescription: String = "完全以以下两个开关为准（覆盖真实购买状态），修改后立即生效",
    public val customSectionHintWhenDisabled: String = "切换到非标准模式后可单独开关以下两项（当前不生效）",
    public val vipFreeTitle: String = "免会员",
    public val vipFreeDescription: String = "开启后无需购买即可使用会员功能；关闭后强制为非会员状态",
    public val adFreeTitle: String = "免广告",
    public val adFreeDescription: String = "开启后隐藏所有广告；关闭后强制展示广告",
    public val statusHeader: String = "当前实时生效状态",
    public val vipActiveOverride: String = "会员：已生效（免会员）",
    public val vipActivePurchased: String = "会员：已生效（已购买）",
    public val vipInactive: String = "会员：未开通",
    public val adFreeActiveOverride: String = "广告：已关闭（免广告）",
    public val adFreeActivePurchased: String = "广告：已关闭（已购买）",
    public val adsVisible: String = "广告：正常展示",
    public val closeButton: String = "完成",
    public val customSectionHintWhenEnabled: String = "非标准模式已启用，以下两项开关独立生效",
)

/**
 * 开箱即用的会员与广告模式设置面板。
 *
 * - 支持直接嵌入设置页、开发者选项页或弹窗，修改后立即持久化并刷新 [AccessModeController.state]；
 * - 未传入 [controller] 时自动通过 [AccessModeManager.getOrInit] 获取全局实例，零前置配置也不会崩溃。
 */
@Composable
public fun AccessModePanel(
    controller: AccessModeController? = null,
    modifier: Modifier = Modifier,
    strings: AccessModePanelStrings = AccessModePanelStrings(),
    showEffectiveStatus: Boolean = true,
    showContainer: Boolean = true,
    onConfigChanged: ((AccessModeConfig) -> Unit)? = null,
) {
    val context = LocalContext.current
    val resolvedController = controller ?: remember(context) {
        AccessModeManager.getOrInit(context)
    }
    val state by resolvedController.state.collectAsState()
    val config = state.config
    val isCustom = config.mode == AccessMode.CUSTOM

    val content: @Composable () -> Unit = {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (showContainer) Modifier.padding(16.dp) else Modifier),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (showContainer) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        text = strings.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        text = strings.subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                Text(
                    text = strings.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ModeOptionCard(
                    title = strings.standardTitle,
                    description = strings.standardDescription,
                    selected = !isCustom,
                    onClick = {
                        resolvedController.setMode(AccessMode.STANDARD)
                        onConfigChanged?.invoke(resolvedController.currentConfig)
                    },
                )
                ModeOptionCard(
                    title = strings.customTitle,
                    description = strings.customDescription,
                    selected = isCustom,
                    onClick = {
                        resolvedController.setMode(AccessMode.CUSTOM)
                        onConfigChanged?.invoke(resolvedController.currentConfig)
                    },
                )
            }

            HorizontalDivider()

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .alpha(if (isCustom) 1f else 0.55f),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text(
                    text = if (isCustom) {
                        strings.customSectionHintWhenEnabled
                    } else {
                        strings.customSectionHintWhenDisabled
                    },
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )

                ToggleOptionRow(
                    title = strings.vipFreeTitle,
                    description = strings.vipFreeDescription,
                    checked = config.vipFree,
                    enabled = isCustom,
                    onCheckedChange = { enabled ->
                        resolvedController.setVipFree(enabled)
                        onConfigChanged?.invoke(resolvedController.currentConfig)
                    },
                )

                ToggleOptionRow(
                    title = strings.adFreeTitle,
                    description = strings.adFreeDescription,
                    checked = config.adFree,
                    enabled = isCustom,
                    onCheckedChange = { enabled ->
                        resolvedController.setAdFree(enabled)
                        onConfigChanged?.invoke(resolvedController.currentConfig)
                    },
                )
            }

            if (showEffectiveStatus) {
                HorizontalDivider()
                EffectiveStatusSection(
                    state = state,
                    strings = strings,
                )
            }
        }
    }

    if (showContainer) {
        Surface(
            modifier = modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            tonalElevation = 1.dp,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            content()
        }
    } else {
        Column(modifier = modifier.fillMaxWidth()) {
            content()
        }
    }
}

/**
 * 一行接入的会员与广告模式配置弹窗（内置滚动容器以适配小屏与大字号）。
 */
@Composable
public fun AccessModeDialog(
    onDismissRequest: () -> Unit,
    controller: AccessModeController? = null,
    strings: AccessModePanelStrings = AccessModePanelStrings(),
    showEffectiveStatus: Boolean = true,
    onConfigChanged: ((AccessModeConfig) -> Unit)? = null,
) {
    AlertDialog(
        onDismissRequest = onDismissRequest,
        title = { Text(strings.title) },
        confirmButton = {
            TextButton(onClick = onDismissRequest) {
                Text(strings.closeButton)
            }
        },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                AccessModePanel(
                    controller = controller,
                    strings = strings,
                    showEffectiveStatus = showEffectiveStatus,
                    showContainer = false,
                    onConfigChanged = onConfigChanged,
                )
            }
        },
    )
}

@Composable
private fun ModeOptionCard(
    title: String,
    description: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val borderColor = if (selected) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.outlineVariant
    }
    val containerColor = if (selected) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
    } else {
        MaterialTheme.colorScheme.surface
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .selectable(
                selected = selected,
                role = Role.RadioButton,
                onClick = onClick,
            ),
        shape = RoundedCornerShape(12.dp),
        color = containerColor,
        border = BorderStroke(if (selected) 1.5.dp else 1.dp, borderColor),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            RadioButton(
                selected = selected,
                onClick = null,
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                )
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun ToggleOptionRow(
    title: String,
    description: String,
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Switch,
                onValueChange = onCheckedChange,
            )
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Medium,
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = null,
            enabled = enabled,
        )
    }
}

@Composable
private fun EffectiveStatusSection(
    state: EffectiveAccessState,
    strings: AccessModePanelStrings,
) {
    val vipText = when {
        state.vipGrantedByOverride -> strings.vipActiveOverride
        state.hasVip -> strings.vipActivePurchased
        else -> strings.vipInactive
    }
    val adText = when {
        state.adFreeGrantedByOverride -> strings.adFreeActiveOverride
        state.isAdFree -> strings.adFreeActivePurchased
        else -> strings.adsVisible
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = strings.statusHeader,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            StatusBadge(
                text = vipText,
                highlighted = state.hasVip,
                modifier = Modifier.fillMaxWidth(),
            )
            StatusBadge(
                text = adText,
                highlighted = state.isAdFree,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Spacer(modifier = Modifier.height(2.dp))
    }
}

@Composable
private fun StatusBadge(
    text: String,
    highlighted: Boolean,
    modifier: Modifier = Modifier,
) {
    val containerColor = if (highlighted) {
        MaterialTheme.colorScheme.secondaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceVariant
    }
    val contentColor = if (highlighted) {
        MaterialTheme.colorScheme.onSecondaryContainer
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }

    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(8.dp),
        color = containerColor,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = contentColor,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
        )
    }
}
