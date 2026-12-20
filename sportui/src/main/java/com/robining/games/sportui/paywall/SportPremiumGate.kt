package com.robining.games.sportui.paywall

import android.app.Activity
import android.content.Context
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Per-application gate. Only an explicit unpaid dismissal may request an interstitial. */
class SportPremiumGate(
    private val entitled: () -> Boolean,
    private val interruptReview: () -> Unit,
) {
    private val open = MutableStateFlow(false)
    val visible: StateFlow<Boolean> = open.asStateFlow()

    fun show(explain: () -> Unit = {}) {
        if (entitled()) return
        interruptReview()
        explain()
        open.value = true
    }

    fun trigger(context: Context, @StringRes message: Int, vararg arguments: Any?) = show {
        Toast.makeText(context, context.getString(message, *arguments), Toast.LENGTH_LONG).show()
    }

    fun dismiss(manual: Boolean = false): Boolean =
        open.compareAndSet(true, false) && manual && !entitled()
}

@Composable
fun SportPremiumGateHost(
    gate: SportPremiumGate,
    afterManualClose: (Activity) -> Unit,
    content: @Composable (dismiss: (Boolean) -> Unit) -> Unit,
) {
    val visible by gate.visible.collectAsState()
    val context = LocalContext.current
    if (visible) content { manual ->
        if (gate.dismiss(manual)) (context as? Activity)?.let(afterManualClose)
    }
}
