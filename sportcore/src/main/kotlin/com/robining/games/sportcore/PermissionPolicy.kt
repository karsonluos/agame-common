package com.robining.games.sportcore

/** A route, never an authorization. The caller must disclose the purpose before launching it. */
public enum class PermissionRequestAction { COMPLETE, REQUEST_SYSTEM, OPEN_SETTINGS }

public fun decidePermissionRequestAction(
    alreadySatisfied: Boolean,
    requestablePermissionCount: Int,
    settingsOnly: Boolean,
): PermissionRequestAction = when {
    alreadySatisfied -> PermissionRequestAction.COMPLETE
    settingsOnly || requestablePermissionCount <= 0 -> PermissionRequestAction.OPEN_SETTINGS
    else -> PermissionRequestAction.REQUEST_SYSTEM
}

/** A missing rationale alone is ambiguous on the first request. */
public fun needsPermissionSettings(requestedBefore: Boolean, canShowRationale: Boolean): Boolean =
    requestedBefore && !canShowRationale
