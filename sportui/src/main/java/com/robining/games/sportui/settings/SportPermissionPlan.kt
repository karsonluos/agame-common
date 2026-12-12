package com.robining.games.sportui.settings

import android.Manifest.permission.ACCESS_BACKGROUND_LOCATION
import android.Manifest.permission.ACCESS_COARSE_LOCATION
import android.Manifest.permission.ACCESS_FINE_LOCATION
import android.content.Context
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import com.robining.games.sportcore.PermissionRequestAction
import com.robining.games.sportcore.decidePermissionRequestAction

/** Snapshot for one disclosed purpose. Recompute on confirmation and after returning from the OS. */
class SportPermissionPlan internal constructor(
    val missing: List<String>,
    val runtimePermissions: List<String>,
    val upgradingPrecision: Boolean,
    private val action: PermissionRequestAction,
) {
    val satisfied: Boolean get() = action == PermissionRequestAction.COMPLETE
    val opensSettings: Boolean get() = action == PermissionRequestAction.OPEN_SETTINGS
}

/** Precise location requires the approximate companion, including when upgrading an existing grant. */
fun sportRuntimePermissionBatch(permissions: List<String>): List<String> {
    require(ACCESS_BACKGROUND_LOCATION !in permissions || permissions.all { it == ACCESS_BACKGROUND_LOCATION }) {
        "Request background location separately after foreground access"
    }
    if (ACCESS_FINE_LOCATION !in permissions) return permissions.distinct()
    return (listOf(ACCESS_FINE_LOCATION, ACCESS_COARSE_LOCATION) + permissions).distinct()
}

internal fun resolvePermissionPlan(
    permissions: List<String>,
    acceptAny: Boolean,
    granted: (String) -> Boolean,
    upgradeRequested: () -> Boolean = { false },
    needsSettings: (String) -> Boolean,
): SportPermissionPlan {
    val required = permissions.distinct()
    require(required.none { it.isBlank() })
    require(ACCESS_BACKGROUND_LOCATION !in required || required.size == 1) {
        "Request background location separately after foreground access"
    }
    val missing = required.filterNot(granted)
    val satisfied = missing.isEmpty() || (acceptAny && missing.size < required.size)
    val upgrade = !satisfied && ACCESS_FINE_LOCATION in missing &&
        (if (ACCESS_COARSE_LOCATION in required) ACCESS_COARSE_LOCATION !in missing else granted(ACCESS_COARSE_LOCATION))
    val requestable = if (satisfied) emptyList() else missing.filterNot {
        // Choosing approximate is not a refusal of a later, explicit precision upgrade.
        if (it == ACCESS_FINE_LOCATION && upgrade && !upgradeRequested()) false else needsSettings(it)
    }
    return SportPermissionPlan(
        missing, sportRuntimePermissionBatch(requestable), upgrade,
        decidePermissionRequestAction(satisfied, requestable.size, settingsOnly = false),
    )
}

/** Read-only. Pass an empty list for a capability requiring no runtime permission on this OS. */
fun planSportPermissions(
    context: Context,
    permissions: List<String>,
    acceptAny: Boolean = false,
    requestedBefore: (String) -> Boolean,
): SportPermissionPlan {
    val activity = context.activity()
    return resolvePermissionPlan(
        permissions, acceptAny,
        granted = { ContextCompat.checkSelfPermission(context, it) == PackageManager.PERMISSION_GRANTED },
        upgradeRequested = { context.upgradeHistory().getBoolean(UPGRADE_REFUSED, false) },
        needsSettings = { activity != null && permissionNeedsSettings(activity, it, requestedBefore(it)) },
    )
}

private const val UPGRADE_REFUSED = "precision_upgrade_refused"
private fun Context.upgradeHistory() = getSharedPreferences("sportui_permission_requests", Context.MODE_PRIVATE)

/** For custom launchers only. Record the actual OS response, never the opening of a dialog. */
fun recordSportPermissionResult(context: Context, grants: Map<String, Boolean>, upgradingPrecision: Boolean) {
    val fine = grants[ACCESS_FINE_LOCATION] ?: return
    context.upgradeHistory().edit().putBoolean(UPGRADE_REFUSED, upgradingPrecision && !fine).apply()
}
