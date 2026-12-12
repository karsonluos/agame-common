package com.robining.games.sportui.settings

import android.Manifest
import androidx.compose.ui.res.stringResource
import com.robining.games.sportui.R
import com.robining.games.sportui.dialog.SportMessageDialog
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import com.robining.games.sportcore.needsPermissionSettings

private tailrec fun Context.activity(): Activity? = when (this) {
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

/** Host provides the localized purpose dialog. Only explicit confirmation may launch a system UI. */
@Composable
fun rememberSportPermissionRequest(
    permission: String,
    onResult: (Boolean) -> Unit,
    rationale: @Composable (settings: Boolean, confirm: () -> Unit, cancel: () -> Unit) -> Unit,
): SportPermissionRequest {
    val context = LocalContext.current
    val activity = context.activity()
    val history = remember(context) { context.getSharedPreferences("sportui_permission_requests", Context.MODE_PRIVATE) }
    var showing by rememberSaveable(permission) { mutableStateOf(false) }
    var waiting by rememberSaveable(permission) { mutableStateOf(false) }
    val result by rememberUpdatedState(onResult)
    fun granted() = ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
    fun finish() {
        if (!waiting) return
        waiting = false
        result(granted())
    }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (waiting) history.edit().putBoolean(permission, true).apply()
        finish()
    }
    val settings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { finish() }
    if (showing) {
        val openSettings = activity != null &&
            permissionNeedsSettings(activity, permission, history.getBoolean(permission, false))
        rationale(openSettings, {
            if (showing && !waiting) {
                showing = false
                waiting = true
                runCatching {
                    when {
                        granted() -> finish()
                        openSettings -> settings.launch(SportPermissionHelper.appDetailsIntent(context))
                        else -> request.launch(permission)
                    }
                }.onFailure { finish() }
            }
        }, { showing = false })
    }
    return SportPermissionRequest(showing || waiting) {
        if (!showing && !waiting) {
            if (granted()) result(true) else showing = true
        }
    }
}

@Composable
internal fun rememberCameraAccess(onResult: (Boolean) -> Unit): SportPermissionRequest =
    rememberSportPermissionRequest(Manifest.permission.CAMERA, onResult) { settings, confirm, cancel ->
        SportMessageDialog(
            title = stringResource(R.string.sportui_wm_camera_permission),
            message = stringResource(R.string.sportui_camera_purpose),
            confirmLabel = stringResource(if (settings) R.string.sportui_settings else R.string.sportui_continue),
            cancelLabel = stringResource(R.string.sportui_cancel),
            onConfirm = confirm,
            onDismiss = cancel,
        )
    }
