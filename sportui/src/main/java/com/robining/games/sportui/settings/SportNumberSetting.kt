package com.robining.games.sportui.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.robining.games.sportui.theme.LocalSportPalette

/** Empty text may be a draft. Only the host decides whether a completed edit is valid. */
internal class NumberSettingDraft {
    var text by mutableStateOf<String?>(null)
        private set

    fun edit(input: String) {
        if (input.all(Char::isDigit)) text = input
    }

    fun finish(commit: (String) -> Unit) {
        val result = text ?: return
        text = null
        commit(result)
    }
}

/** Inline non-negative integer editor. Done, focus loss or leaving the screen finishes one edit. */
@Composable
fun SportNumberSetting(
    label: String,
    value: Int,
    onCommit: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val palette = LocalSportPalette.current
    val focus = LocalFocusManager.current
    val draft = remember { NumberSettingDraft() }
    val commit by rememberUpdatedState(onCommit)
    DisposableEffect(draft) {
        onDispose { draft.finish(commit) }
    }
    Row(
        modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f), color = palette.onSurface, fontSize = 16.sp)
        BasicTextField(
            value = draft.text ?: value.toString(),
            onValueChange = draft::edit,
            modifier = Modifier.width(108.dp)
                .onFocusChanged { if (!it.isFocused) draft.finish(commit) }
                .semantics { contentDescription = label },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
            keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }),
            textStyle = TextStyle(color = palette.onSurface, fontSize = 17.sp, textAlign = TextAlign.End),
            cursorBrush = SolidColor(palette.accent),
            singleLine = true,
            decorationBox = { field ->
                Box(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .background(palette.settingsField, RoundedCornerShape(10.dp))
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    contentAlignment = Alignment.CenterEnd,
                ) { field() }
            },
        )
    }
}
