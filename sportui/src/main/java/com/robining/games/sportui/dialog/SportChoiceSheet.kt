package com.robining.games.sportui.dialog

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.robining.games.sportui.glass.SportGlassWindow
import com.robining.games.sportui.theme.LocalSportPalette

/** A sheet ends on one tap, even if saving or navigating takes several frames. */
internal class ChoiceSession {
    private var closed = false

    fun finish(action: () -> Unit) {
        if (closed) return
        closed = true
        action()
    }

    fun <T> select(value: T, options: List<T>, action: (T) -> Unit) {
        if (options.count { it == value } == 1) finish { action(value) }
    }
}

/**
 * Mount while open, in the full-screen page Box. Values must be unique, labels may repeat.
 * [onSelect] and [onDismiss] are exclusive. Both callbacks should unmount the sheet.
 */
@Composable
fun <T : Any> SportChoiceSheet(
    title: String,
    cancelLabel: String,
    options: List<T>,
    selected: T?,
    label: @Composable (T) -> String,
    onDismiss: () -> Unit,
    surface: Color = LocalSportPalette.current.surfaceAlt,
    foreground: Color = LocalSportPalette.current.onSurface,
    secondary: Color = LocalSportPalette.current.onSurfaceSecondary,
    accent: Color = LocalSportPalette.current.accent,
    divider: Color = LocalSportPalette.current.divider,
    onSelect: (T) -> Unit,
) {
    val session = remember { ChoiceSession() }
    val latest by rememberUpdatedState(options)
    val dismiss = { session.finish(onDismiss) }
    SportGlassWindow(bottom = true, surfaceColor = surface, onDismissRequest = dismiss) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().imePadding()
                .semantics { paneTitle = title },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (title.isNotBlank()) {
                Text(title, Modifier.padding(horizontal = 20.dp, vertical = 14.dp),
                    fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center, color = secondary)
                HorizontalDivider(thickness = 0.5.dp, color = divider)
            }
            Column(
                Modifier.weight(1f, fill = false).heightIn(max = 486.dp)
                    .verticalScroll(rememberScrollState()).selectableGroup(),
            ) {
                options.forEachIndexed { index, value ->
                    if (index > 0) HorizontalDivider(Modifier.padding(horizontal = 20.dp),
                        thickness = 0.5.dp, color = divider)
                    val checked = value == selected
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 54.dp)
                            .selectable(checked, role = Role.RadioButton) {
                                session.select(value, latest, onSelect)
                            }.padding(horizontal = 20.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(label(value), Modifier.weight(1f), fontSize = 17.sp,
                            color = foreground, fontWeight = if (checked) FontWeight.SemiBold else FontWeight.Normal)
                        if (checked) Icon(Icons.Default.Check, null, Modifier.size(22.dp), tint = accent)
                    }
                }
            }
            HorizontalDivider(thickness = 0.5.dp, color = divider)
            TextButton(onClick = dismiss, modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp)) {
                Text(cancelLabel, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = accent)
            }
        }
    }
}
