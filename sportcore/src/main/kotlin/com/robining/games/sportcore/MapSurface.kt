package com.robining.games.sportcore

/** The visible base layer. A saved native layer is dormant while explicit tiles are visible. */
public enum class MapSurface { LIGHT, DARK, SATELLITE, HYBRID }

public fun resolveMapSurface(
    themeLight: Boolean,
    styleLight: Boolean? = null,
    satellite: Boolean = false,
    hybrid: Boolean = false,
    tilesLight: Boolean? = null,
): MapSurface = when {
    tilesLight != null -> if (tilesLight) MapSurface.LIGHT else MapSurface.DARK
    hybrid -> MapSurface.HYBRID
    satellite -> MapSurface.SATELLITE
    styleLight ?: themeLight -> MapSurface.LIGHT
    else -> MapSurface.DARK
}
