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


/** Settings cannot restore delivery until the outermost disabled switch is enabled. */
public enum class NotificationDestination { APP, CHANNEL }

public fun notificationDestination(
    runtimeGranted: Boolean,
    appEnabled: Boolean,
    channelEnabled: Boolean,
): NotificationDestination =
    if (runtimeGranted && appEnabled && !channelEnabled) NotificationDestination.CHANNEL
    else NotificationDestination.APP

/** Decisions for a disclosed row. A settings redirect needs its own explicit confirmation. */
public enum class PermissionRowAction { REFRESH, REQUEST_SYSTEM, EXPLAIN_SETTINGS, OPEN_SETTINGS }

public fun permissionRowAction(
    prerequisiteMet: Boolean,
    granted: Boolean,
    needsSettings: Boolean,
    confirmingSettings: Boolean,
): PermissionRowAction = when {
    !prerequisiteMet || granted -> PermissionRowAction.REFRESH
    needsSettings && confirmingSettings -> PermissionRowAction.OPEN_SETTINGS
    needsSettings -> PermissionRowAction.EXPLAIN_SETTINGS
    confirmingSettings -> PermissionRowAction.REFRESH
    else -> PermissionRowAction.REQUEST_SYSTEM
}
