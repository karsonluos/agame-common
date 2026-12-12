package com.robining.games.sportui.dialog

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** One button for information, two for confirmation. Confirm never also invokes cancel. */
@Composable
fun SportMessageDialog(
    title: String,
    message: String,
    confirmLabel: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    cancelLabel: String? = null,
    container: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    foreground: Color = MaterialTheme.colorScheme.onSurface,
    secondary: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    accent: Color = MaterialTheme.colorScheme.primary,
    cancelColor: Color = secondary,
    compact: Boolean = false,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = title.takeIf { it.isNotBlank() }?.let { label ->
            @Composable {
                if (compact) Text(label, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                else Text(label)
            }
        },
        text = {
            Text(message, Modifier.verticalScroll(rememberScrollState()),
                style = if (compact) MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp, lineHeight = 21.sp)
                else MaterialTheme.typography.bodyMedium)
        },
        confirmButton = { TextButton(onClick = onConfirm) { Text(confirmLabel, color = accent) } },
        dismissButton = cancelLabel?.let { label ->
            @Composable { TextButton(onClick = onDismiss) { Text(label, color = cancelColor) } }
        },
        titleContentColor = foreground,
        textContentColor = secondary,
        containerColor = container,
        shape = if (compact) RoundedCornerShape(16.dp) else AlertDialogDefaults.shape,
    )
}

data class SportMenuEntry(
    val id: String,
    val title: String,
    val iconRes: Int,
    val dividerBefore: Boolean = false,
    val enabled: Boolean = true,
    val onClick: () -> Unit,
)

/** Content slot of SportGlassPopupMenu for grouped drawable icons. */
@Composable
fun SportMenuRows(items: List<SportMenuEntry>, onDismiss: () -> Unit, contentColor: Color) {
    items.forEachIndexed { index, item ->
        key(item.id) {
            if (index > 0 && item.dividerBefore) {
                HorizontalDivider(Modifier.padding(horizontal = 14.dp, vertical = 4.dp),
                    thickness = .5.dp, color = contentColor.copy(alpha = .12f))
            }
            Row(
                Modifier.fillMaxWidth().clickable(enabled = item.enabled, role = Role.Button) {
                    onDismiss()
                    item.onClick()
                }.padding(horizontal = 16.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.width(22.dp), contentAlignment = Alignment.Center) {
                    Image(painterResource(item.iconRes), null, Modifier.size(20.dp), alpha = if (item.enabled) 1f else .4f)
                }
                Spacer(Modifier.width(10.dp))
                Text(item.title, Modifier.weight(1f), color = if (item.enabled) contentColor else contentColor.copy(alpha = .4f),
                    fontSize = 16.sp, fontWeight = FontWeight.Medium)
            }
        }
    }
}

/** Controlled row for permission groups that only allow enabling missing grants. */
@Composable
fun SportPermissionSwitch(
    title: String,
    summary: String,
    granted: Boolean,
    enabled: Boolean,
    secondary: Color,
    onEnable: () -> Unit,
) = PermissionSwitchRow(title, summary, granted, enabled, secondary, MaterialTheme.colorScheme.primary, onEnable)

@Composable
internal fun PermissionSwitchRow(
    title: String,
    summary: String,
    granted: Boolean,
    enabled: Boolean,
    secondary: Color,
    accent: Color,
    onEnable: () -> Unit,
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = LocalContentColor.current)
            Text(summary, color = secondary)
        }
        Switch(
            checked = granted, enabled = enabled && !granted,
            // A grant is read-only here. Keep its affirmative color even when input is disabled.
            colors = SwitchDefaults.colors(
                disabledCheckedTrackColor = accent,
                disabledCheckedThumbColor = if (accent.luminance() > 0.18f) Color.Black else Color.White,
                disabledCheckedBorderColor = Color.Transparent,
            ),
            onCheckedChange = { if (it) onEnable() },
            modifier = Modifier.semantics { contentDescription = title },
        )
    }
}
