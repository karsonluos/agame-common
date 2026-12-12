package com.robining.games.sportui.settings

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.core.app.ActivityCompat
import com.robining.games.sportcore.needsPermissionSettings
import com.robining.games.sportui.R
import com.robining.games.sportui.dialog.SportMessageDialog

internal tailrec fun Context.activity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.activity()
    else -> null
}

class SportPermissionRequest internal constructor(
    val active: Boolean,
    val request: () -> Unit,
)

fun permissionNeedsSettings(activity: Activity, permission: String, requestedBefore: Boolean): Boolean =
    needsPermissionSettings(requestedBefore, ActivityCompat.shouldShowRequestPermissionRationale(activity, permission))

private fun Context.permissionHistory() = getSharedPreferences("sportui_permission_requests", Context.MODE_PRIVATE)

/** A camera row already discloses the purpose. Reuse the photo launcher's denial history. */
@Composable
internal fun rememberCameraRowAction(refresh: () -> Unit): () -> Unit {
    val context = LocalContext.current
    val permission = Manifest.permission.CAMERA
    val history = remember(context) { context.permissionHistory() }
    var waiting by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        if (permission in grants) history.edit().putBoolean(permission, true).apply()
        waiting = false
        refresh()
    }
    return {
        if (!waiting) {
            val plan = planSportPermissions(context, listOf(permission)) { history.getBoolean(it, false) }
            if (plan.satisfied || plan.opensSettings) {
                SportPermissionHelper.openAppSettings(context)
            } else {
                waiting = true
                runCatching { launcher.launch(plan.runtimePermissions.toTypedArray()) }
                    .onFailure { waiting = false; refresh() }
            }
        }
    }
}

/** Host provides the localized purpose dialog. Only explicit confirmation may launch a system UI. */
@Composable
fun rememberSportPermissionRequest(
    permission: String,
    onResult: (Boolean) -> Unit,
    rationale: @Composable (settings: Boolean, confirm: () -> Unit, cancel: () -> Unit) -> Unit,
): SportPermissionRequest {
    val context = LocalContext.current
    val history = remember(context) { context.permissionHistory() }
    return rememberSportPermissionGroupRequest(
        permissions = listOf(permission),
        requestedBefore = { history.getBoolean(it, false) },
        onRequested = { keys -> history.edit().apply { keys.forEach { putBoolean(it, true) } }.apply() },
        onResult = onResult,
        rationale = rationale,
    )
}

/** One stable group per launcher. The host owns copy, history and business continuation. */
@Composable
fun rememberSportPermissionGroupRequest(
    permissions: List<String>,
    acceptAny: Boolean = false,
    requestedBefore: (String) -> Boolean,
    onRequested: (Set<String>) -> Unit,
    onResult: (Boolean) -> Unit,
    onCancel: () -> Unit = {},
    rationale: @Composable (settings: Boolean, confirm: () -> Unit, cancel: () -> Unit) -> Unit,
): SportPermissionRequest {
    val context = LocalContext.current
    var showing by rememberSaveable(permissions, acceptAny) { mutableStateOf(false) }
    var waiting by rememberSaveable(permissions, acceptAny) { mutableStateOf(false) }
    var upgrading by rememberSaveable(permissions, acceptAny) { mutableStateOf(false) }
    val result by rememberUpdatedState(onResult)
    fun plan() = planSportPermissions(context, permissions, acceptAny, requestedBefore)
    fun finish() {
        if (!waiting) return
        waiting = false
        result(plan().satisfied)
    }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        if (waiting && grants.isNotEmpty()) {
            recordSportPermissionResult(context, grants, upgrading)
            onRequested(grants.keys)
        }
        finish()
    }
    val settings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { finish() }
    if (showing) {
        val openSettings = plan().opensSettings
        rationale(openSettings, {
            if (showing && !waiting) {
                showing = false
                val current = plan()
                when {
                    current.satisfied -> result(true)
                    // A changed destination needs a new explanation before launching either UI.
                    current.opensSettings != openSettings -> result(false)
                    else -> {
                        upgrading = current.upgradingPrecision
                        waiting = true
                        runCatching {
                            if (openSettings) settings.launch(SportPermissionHelper.appDetailsIntent(context))
                            else request.launch(current.runtimePermissions.toTypedArray())
                        }.onFailure { finish() }
                    }
                }
            }
        }, {
            if (showing && !waiting) {
                showing = false
                onCancel()
            }
        })
    }
    return SportPermissionRequest(showing || waiting) {
        if (!showing && !waiting) {
            if (plan().satisfied) result(true) else showing = true
        }
    }
}

@Composable
internal fun rememberCameraAccess(onResult: (Boolean) -> Unit): SportPermissionRequest =
    rememberSportPermissionRequest(Manifest.permission.CAMERA, onResult) { settings, confirm, cancel ->
        SportMessageDialog(
            title = stringResource(R.string.sportui_camera_access_title),
            message = stringResource(R.string.sportui_camera_purpose),
            confirmLabel = stringResource(if (settings) R.string.sportui_settings else R.string.sportui_continue),
            cancelLabel = stringResource(R.string.sportui_cancel),
            onConfirm = confirm,
            onDismiss = cancel,
        )
    }
