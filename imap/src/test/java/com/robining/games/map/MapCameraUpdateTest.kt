package com.robining.games.map

import org.junit.Assert.assertEquals
import org.junit.Test

class MapCameraUpdateTest {
    @Test
    fun defaultUpdateCameraPreservesNullFields() {
        var current = MapCamera(
            center = MapCoordinate(31.23, 121.47),
            zoom = 17.25,
            pitch = 45.0,
            bearing = 120.0,
        )
        val controller = object : AppMapController {
            override val camera: MapCamera get() = current
            override val bearing: Double get() = current.bearing
            override fun moveTo(camera: MapCamera, animate: Boolean) {
                current = camera
            }
            override fun setOnUserCameraMoved(listener: (() -> Unit)?) = Unit
        }

        val nextCenter = MapCoordinate(31.24, 121.48)
        controller.updateCamera(MapCameraUpdate(center = nextCenter, bearing = 180.0))

        assertEquals(nextCenter, current.center)
        assertEquals(17.25, current.zoom, 0.0001)
        assertEquals(45.0, current.pitch, 0.0001)
        assertEquals(180.0, current.bearing, 0.0001)
    }
}
