package com.robining.games.openfreemap

import com.robining.games.map.MapAppearance
import com.robining.games.map.MapCoordinateSystem
import com.robining.games.map.MapStyleSpec

/**
 * Built-in style presets for OpenFreeMap (keyless OpenMapTiles vector styles).
 *
 * Light theme uses `liberty` and dark theme uses `fiord` (the `dark` style has very low road contrast).
 */
object OpenFreeMapStyles {
    const val LIGHT_STYLE_URI: String = "https://tiles.openfreemap.org/styles/liberty"
    const val DARK_STYLE_URI: String = "https://tiles.openfreemap.org/styles/fiord"
    const val ATTRIBUTION: String = "OpenFreeMap © OpenMapTiles · © OpenStreetMap contributors"

    fun styleUri(darkTheme: Boolean = false): String =
        if (darkTheme) DARK_STYLE_URI else LIGHT_STYLE_URI

    fun styleSpec(darkTheme: Boolean = false): MapStyleSpec.CustomUri =
        MapStyleSpec.CustomUri(
            styleUri = styleUri(darkTheme),
            coordinateSystem = MapCoordinateSystem.WGS84,
        )

    internal fun resolve(style: MapStyleSpec): MapStyleSpec = when (style) {
        is MapStyleSpec.CustomUri -> style
        is MapStyleSpec.Standard -> styleSpec(
            darkTheme = style.darkTheme || style.appearance == MapAppearance.DARK,
        )
    }
}
