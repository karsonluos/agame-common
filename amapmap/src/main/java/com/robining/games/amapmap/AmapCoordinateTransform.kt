package com.robining.games.amapmap

import com.robining.games.map.MapCoordinate
import com.robining.games.map.MapCoordinateSystem
import com.robining.games.map.projectTo
import com.robining.games.map.unprojectFrom

/** The `:imap` contract is WGS-84; AMap natively uses GCJ-02 in mainland China. */
internal object AmapCoordinateTransform {
    fun wgs84ToGcj02(value: MapCoordinate): MapCoordinate = value.projectTo(MapCoordinateSystem.GCJ02)
    fun gcj02ToWgs84(value: MapCoordinate): MapCoordinate = value.unprojectFrom(MapCoordinateSystem.GCJ02)
}
