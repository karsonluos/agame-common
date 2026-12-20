package com.robining.games.trajectory.geom

import java.util.Locale
import kotlin.math.floor

/** Projected 1-metre Military Grid Reference System (MGRS) coordinate. */
public data class MgrsCoordinate(
    val zone: Int,
    val band: Char,
    val column: Char,
    val row: Char,
    val easting: Int,
    val northing: Int,
)

/**
 * Pure Kotlin/JVM WGS84 MGRS grid projection (aligned with `hgame-common:trajectory` `MgrsProjection`).
 * Uses truncation to identify the containing 1-metre grid square.
 */
public object MgrsProjection {
    private val COLUMN_SETS = arrayOf("ABCDEFGH", "JKLMNPQR", "STUVWXYZ")
    private const val ROW_LETTERS = "ABCDEFGHJKLMNPQRSTUV"

    /** Projects WGS84 `(latitude, longitude)` into MGRS, or returns `null` outside UTM/MGRS coverage. */
    public fun project(latitude: Double, longitude: Double): MgrsCoordinate? {
        val u = UtmProjection.project(latitude, longitude) ?: return null
        val east = floor(u.easting).toInt()
        val north = floor(u.northing).toInt()
        val columns = COLUMN_SETS[(u.zone - 1) % 3]
        val colIndex = east / 100_000 - 1
        if (colIndex !in columns.indices) return null
        val rowIndex = (north / 100_000 + if (u.zone % 2 == 0) 5 else 0) % 20
        return MgrsCoordinate(
            zone = u.zone,
            band = u.band,
            column = columns[colIndex],
            row = ROW_LETTERS[rowIndex],
            easting = east % 100_000,
            northing = north % 100_000,
        )
    }

    /** Formats a full MGRS string such as `MGRS 38SMB 44140 84706`. */
    public fun format(
        latitude: Double,
        longitude: Double,
        unavailable: String = "---",
    ): String {
        val m = project(latitude, longitude) ?: return unavailable
        return String.format(
            Locale.US,
            "MGRS %d%c%c%c %05d %05d",
            m.zone,
            m.band,
            m.column,
            m.row,
            m.easting,
            m.northing,
        )
    }

    /**
     * Formats MGRS as a `(northing, easting)` display pair such as `("A 00000", "E 00000")`
     * (matching iOS / MyTracks coordinate pair ordering).
     */
    public fun formatPair(
        latitude: Double,
        longitude: Double,
        unavailable: String = "--",
    ): Pair<String, String> {
        val m = project(latitude, longitude) ?: return unavailable to unavailable
        return String.format(Locale.US, "%c %05d", m.row, m.northing) to
            String.format(Locale.US, "%c %05d", m.column, m.easting)
    }
}
