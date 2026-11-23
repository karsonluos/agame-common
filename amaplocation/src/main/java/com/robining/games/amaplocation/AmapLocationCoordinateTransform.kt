package com.robining.games.amaplocation

import com.robining.games.trajectory.geom.GeoMath

internal object AmapLocationCoordinateTransform {
    fun gcj02ToWgs84(latitude: Double, longitude: Double): Pair<Double, Double> {
        val converted = GeoMath.gcj02ToWgs84(latitude, longitude)
        return converted.latitude to converted.longitude
    }
}
