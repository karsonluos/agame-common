package com.robining.games.amaplocation

import com.robining.games.location.policy.LocationGeoMath

internal object AmapLocationCoordinateTransform {
    fun gcj02ToWgs84(latitude: Double, longitude: Double): Pair<Double, Double> =
        LocationGeoMath.gcj02ToWgs84(latitude, longitude)
}
