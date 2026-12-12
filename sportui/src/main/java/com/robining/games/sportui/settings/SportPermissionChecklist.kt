package com.robining.games.sportui.settings

import android.Manifest.permission.*
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.robining.games.sportcore.PermissionRowAction
import com.robining.games.sportcore.permissionRowAction
import com.robining.games.sportui.dialog.PermissionSwitchRow

/** One switch with its localized disclosure. Location accepts approximate access. */
data class SportPermissionCheck(
    val kind: SportPermissionKind,
    val title: String,
    val purpose: String,
    val required: Boolean = true,
    val prerequisiteHint: String? = null,
) {
    init {
        require(title.isNotBlank() && purpose.isNotBlank())
        require(kind in setOf(SportPermissionKind.LOCATION, SportPermissionKind.BACKGROUND_LOCATION,
            SportPermissionKind.NOTIFICATION, SportPermissionKind.ACTIVITY_RECOGNITION, SportPermissionKind.CAMERA))
    }
}

internal fun checklistPermissions(kind: SportPermissionKind, sdk: Int): List<String> = when (kind) {
    SportPermissionKind.LOCATION -> listOf(ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION)
    SportPermissionKind.BACKGROUND_LOCATION -> if (sdk >= 29) listOf(ACCESS_BACKGROUND_LOCATION) else emptyList()
    SportPermissionKind.ACTIVITY_RECOGNITION -> if (sdk >= 29) listOf(ACTIVITY_RECOGNITION) else emptyList()
    SportPermissionKind.NOTIFICATION -> if (sdk >= 33) listOf(POST_NOTIFICATIONS) else emptyList()
    SportPermissionKind.CAMERA -> listOf(CAMERA)
    else -> error("Not a runtime permission")
}

internal fun validateChecklist(rows: List<SportPermissionCheck>) {
    val kinds = rows.map { it.kind }
    require(kinds.isNotEmpty() && kinds.distinct().size == kinds.size)
    require(SportPermissionKind.BACKGROUND_LOCATION !in kinds || SportPermissionKind.LOCATION in kinds) {
        "Include a foreground location disclosure before requesting background access"
    }
}

/** A tap confirms the visible destination only. A stale switch must never open settings. */
internal fun checklistAction(prerequisiteMet: Boolean, granted: Boolean, settings: Boolean,
    showedSettings: Boolean): PermissionRowAction =
    if (settings != showedSettings) PermissionRowAction.REFRESH
    else permissionRowAction(prerequisiteMet, granted, settings, confirmingSettings = showedSettings)

private data class RowState(val plan: SportPermissionPlan, val prerequisiteMet: Boolean, val settings: Boolean) {
    val granted get() = prerequisiteMet && plan.satisfied && !settings
}

/**
 * A stable set of disclosed switches. The host owns request history and business continuation.
 * Resume and OS callbacks only refresh the rows. Completion requires an explicit tap and a fresh read.
 * Pass a notificationChannelId to require delivery in addition to runtime permission.
 */
@Composable
fun SportPermissionChecklist(
    title: String,
    message: String,
    hint: String,
    rows: List<SportPermissionCheck>,
    settingsLabel: String,
    cancelLabel: String,
    doneLabel: String,
    requestedBefore: (String) -> Boolean,
    onRequested: (Set<String>) -> Unit,
    onDismiss: () -> Unit,
    onDone: () -> Unit,
    notificationChannelId: String? = null,
    container: Color = MaterialTheme.colorScheme.surfaceContainerHigh,
    foreground: Color = MaterialTheme.colorScheme.onSurface,
    secondary: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    accent: Color = MaterialTheme.colorScheme.primary,
) {
    validateChecklist(rows)
    val context = LocalContext.current
    val kinds = rows.map { it.kind }
    var waiting by rememberSaveable(kinds) { mutableStateOf<SportPermissionKind?>(null) }
    var closed by remember(kinds) { mutableStateOf(false) }
    var revision by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(context) {
        revision++
        onPauseOrDispose { }
    }
    fun read(kind: SportPermissionKind): RowState {
        fun plan(k: SportPermissionKind) = planSportPermissions(context, checklistPermissions(k, Build.VERSION.SDK_INT),
            acceptAny = true, requestedBefore = requestedBefore)
        val current = plan(kind)
        val allowed = kind != SportPermissionKind.BACKGROUND_LOCATION || plan(SportPermissionKind.LOCATION).satisfied
        val deliveryOff = kind == SportPermissionKind.NOTIFICATION && current.satisfied &&
            notificationChannelId != null && !SportPermissionHelper.notificationState(context, notificationChannelId).ready
        return RowState(current, allowed, current.opensSettings || deliveryOff)
    }
    val states = remember(context, kinds, revision, notificationChannelId) { kinds.associateWith(::read) }
    fun refresh() {
        waiting = null
        revision++
    }
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        val kind = waiting
        if (kind != null && result.isNotEmpty()) {
            val reported = result.keys.intersect(checklistPermissions(kind, Build.VERSION.SDK_INT).toSet())
            if (reported.isNotEmpty()) onRequested(reported)
        }
        refresh()
    }
    val settings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { refresh() }
    fun act(kind: SportPermissionKind) {
        if (closed || waiting != null) return
        val current = read(kind)
        when (checklistAction(current.prerequisiteMet, current.granted, current.settings, states.getValue(kind).settings)) {
            PermissionRowAction.REFRESH, PermissionRowAction.EXPLAIN_SETTINGS -> refresh()
            PermissionRowAction.REQUEST_SYSTEM -> {
                waiting = kind
                runCatching { permissions.launch(current.plan.runtimePermissions.toTypedArray()) }
                    .onFailure { refresh() }
            }
            PermissionRowAction.OPEN_SETTINGS -> {
                waiting = kind
                val targets = if (kind == SportPermissionKind.NOTIFICATION)
                    SportPermissionHelper.notificationSettingsIntents(context, notificationChannelId)
                else listOf(SportPermissionHelper.appDetailsIntent(context))
                if (targets.none { runCatching { settings.launch(it) }.isSuccess }) refresh()
            }
        }
    }
    if (closed) return
    fun dismiss() {
        if (!closed) {
            closed = true
            onDismiss()
        }
    }
    val ready = rows.all { !it.required || states.getValue(it.kind).granted }
    AlertDialog(
        onDismissRequest = ::dismiss, containerColor = container, titleContentColor = foreground,
        textContentColor = secondary,
        text = {
            Column(Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp)) {
                Text(title, color = foreground, style = MaterialTheme.typography.headlineSmall)
                Text(message)
                if (hint.isNotBlank()) Text(hint, fontSize = 13.sp)
                rows.forEach { row ->
                    val state = states.getValue(row.kind)
                    if (!state.prerequisiteMet) row.prerequisiteHint?.let { Text(it, fontSize = 13.sp) }
                    if (state.settings && state.prerequisiteMet) {
                        Column {
                            Text(row.title, color = foreground)
                            Text(row.purpose, color = secondary)
                            TextButton(enabled = waiting == null, onClick = { act(row.kind) }) {
                                Text(settingsLabel, color = accent)
                            }
                        }
                    } else {
                        PermissionSwitchRow(row.title, row.purpose, state.granted,
                            state.prerequisiteMet && waiting == null, secondary, accent) { act(row.kind) }
                    }
                }
            }
        },
        dismissButton = { TextButton(onClick = ::dismiss) { Text(cancelLabel, color = secondary) } },
        confirmButton = {
            TextButton(enabled = ready && waiting == null, onClick = {
                if (!closed && waiting == null) {
                    if (rows.all { !it.required || read(it.kind).granted }) {
                        closed = true
                        onDone()
                    } else refresh()
                }
            }) { Text(doneLabel, color = if (ready && waiting == null) accent else secondary) }
        },
    )
}
