package com.robining.games.sportcore

/** Native IDs are stable across display-order changes. The profile supplies the visible subset. */
public class SportNavigation(
    profile: SportProfile,
    nativeIds: List<String>,
    mapRoute: String? = null,
) {
    private val order = profile.tabOrder(nativeIds)
    private val mapIndex = if (mapRoute == null) -1 else nativeIds.indexOf(mapRoute)

    init {
        require(nativeIds.distinct().size == nativeIds.size && nativeIds.none { it.isBlank() })
        require(mapRoute == null || mapIndex >= 0) { "Unregistered map route" }
    }

    public val tabOrder: List<Int> get() = order.toList()
    public val startTab: Int = order[profile.startIndex]

    public fun isMap(tab: Int): Boolean = tab >= 0 && tab == mapIndex && tab in order

    public fun shouldSwitch(current: Int, target: Int): Boolean = current != target && target in order

    /** A valid explicit destination wins over restored state and the configured default. */
    public fun launchTab(requested: Int? = null, restored: Int? = null): Int =
        requested?.takeIf { it in order } ?: restored?.takeIf { it in order } ?: startTab
}
