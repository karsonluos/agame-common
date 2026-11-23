package com.robining.games.trajectory

import com.robining.games.trajectory.geom.GeoCoordinateSystem
import com.robining.games.trajectory.geom.GeoMath
import com.robining.games.trajectory.geom.RouteGeometry
import com.robining.games.trajectory.geom.RouteLineMeasure
import com.robining.games.trajectory.model.GeoPoint
import com.robining.games.trajectory.model.TrajectoryPoint
import com.robining.games.trajectory.style.RouteColorScale
import com.robining.games.trajectory.style.RouteGradientMode
import com.robining.games.trajectory.style.RouteStrokeSpan
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class RouteGeometryAndColorTest {

    @Test
    fun gcj02RoundTripInsideChinaAndIdentityOutsideChina() {
        val shanghai = GeoMath.fromWgs84(31.2304, 121.4737, GeoCoordinateSystem.GCJ02)
        assertTrue(abs(shanghai.latitude - 31.2304) > 0.0005 || abs(shanghai.longitude - 121.4737) > 0.001)
        val back = GeoMath.toWgs84(shanghai.latitude, shanghai.longitude, GeoCoordinateSystem.GCJ02)
        assertEquals(31.2304, back.latitude, 1e-4)
        assertEquals(121.4737, back.longitude, 1e-4)

        val sf = GeoMath.fromWgs84(37.7749, -122.4194, GeoCoordinateSystem.GCJ02)
        assertEquals(37.7749, sf.latitude, 0.0)
        assertEquals(-122.4194, sf.longitude, 0.0)
    }

    @Test
    fun antimeridianCameraCentersAcrossDateLine() {
        val camera = RouteGeometry.cameraForPoints(
            listOf(GeoPoint(10.0, 179.5), GeoPoint(10.0, -179.5)),
        )
        assertNotNull(camera)
        assertTrue("Center should be near ±180°, was ${camera!!.longitude}", abs(abs(camera.longitude) - 180.0) < 1.0)
        assertTrue("Zoom should be tight across 1° span, was ${camera.zoom}", camera.zoom > 5.0)
    }

    @Test
    fun spikeRemovalDropsPingPongButMonotoneSmoothingStaysBoundedWestward() {
        val withSpike = listOf(
            TrajectoryPoint(31.2300, 121.4700, timestampMillis = 1_000L),
            TrajectoryPoint(31.2315, 121.4700, timestampMillis = 2_000L), // ~167m jump and back in 2s
            TrajectoryPoint(31.23005, 121.4700, timestampMillis = 3_000L),
        )
        val cleaned = RouteGeometry.removeIsolatedSpikes(withSpike)
        assertEquals(2, cleaned.size)

        // Westward sparse route must never overshoot
        val westward = (0..10).map { i ->
            TrajectoryPoint(
                latitude = 31.2300 + (if (i % 2 == 0) 0.0 else 0.0002),
                longitude = 121.4800 - i * 0.0010,
                timestampMillis = 1_000L + i * 5_000L,
            )
        }
        val smoothed = RouteGeometry.smoothCoordinates(westward)
        assertTrue(smoothed.size > westward.size)
        assertTrue(smoothed.all { it.latitude in 31.228..31.232 && it.longitude in 121.468..121.482 })
    }

    @Test
    fun directionArrowsAndPlaybackMeasureWorkConsistently() {
        val line = (0..50).map { i -> GeoPoint(31.2300 + i * 0.0001, 121.4700) }
        val arrows = RouteGeometry.buildDirectionArrows(listOf(line))
        assertTrue(arrows.isNotEmpty())
        assertTrue(arrows.all { abs(it.bearingDegrees) < 2.0 || abs(it.bearingDegrees - 360.0) < 2.0 })
        val zoomedOut = RouteGeometry.arrowsForScreen(arrows, zoom = 10.0, latitude = 31.23, lengthMeters = 550.0)
        assertTrue(zoomedOut.size <= arrows.size)

        val measure = RouteLineMeasure(line)
        val midEdge = measure.edgePosition(0.5)
        assertEquals(25.0, midEdge, 0.25)
        val midPoint = measure.pointAt(midEdge)
        assertEquals(31.2325, midPoint.latitude, 0.0002)
    }

    @Test
    fun pureKotlinGradientColorScaleAndPlayedPrefixRecoloring() {
        // Hue 0 = Red, 120 = Green, 240 = Blue
        assertEquals(0xFFFF0000.toInt(), RouteColorScale.hsvToArgb(0.0))
        assertEquals(0xFF00FF00.toInt(), RouteColorScale.hsvToArgb(120.0))
        assertEquals(0xFF0000FF.toInt(), RouteColorScale.hsvToArgb(240.0))

        val flat = listOf(
            TrajectoryPoint(31.23, 121.47, altitudeMeters = 10.0, speedMetersPerSecond = 1.0),
            TrajectoryPoint(31.231, 121.47, altitudeMeters = 10.2, speedMetersPerSecond = 1.05),
        )
        assertNull(RouteColorScale.metricRange(flat, RouteGradientMode.ALTITUDE))
        assertNull(RouteColorScale.metricRange(flat, RouteGradientMode.SPEED))

        val varied = (0..20).map { i ->
            TrajectoryPoint(
                latitude = 31.23 + i * 0.0002,
                longitude = 121.47,
                altitudeMeters = 10.0 + i * 5.0,
                speedMetersPerSecond = 1.0 + i * 0.5,
            )
        }
        val range = RouteColorScale.metricRange(varied, RouteGradientMode.SPEED)
        assertNotNull(range)
        val samples = RouteColorScale.gradientSamples(varied, RouteGradientMode.SPEED)
        val chunks = RouteColorScale.gradientChunks(
            coordinates = varied.map { GeoPoint(it.latitude, it.longitude) },
            samples = samples,
            mode = RouteGradientMode.SPEED,
            low = range!!.low,
            span = range.span,
        )
        assertTrue(chunks.size >= 2)
        assertEquals(0, chunks.first().startIndex)
        assertEquals(varied.lastIndex, chunks.last().endIndex)

        val spans = listOf(
            RouteStrokeSpan(0xFFFF0000.toInt(), 4.0),
            RouteStrokeSpan(0xFF00FF00.toInt(), 6.0),
        )
        val grayed = RouteColorScale.grayPlayedPrefix(spans, playedEdges = 5.5)
        assertEquals(2, grayed.size)
        assertEquals(RouteColorScale.PLAYED_ROUTE_GRAY_ARGB, grayed[0].colorArgb)
        assertEquals(5.5, grayed[0].segments, 1e-6)
        assertEquals(0xFF00FF00.toInt(), grayed[1].colorArgb)
        assertEquals(4.5, grayed[1].segments, 1e-6)
        assertFalse(grayed.isEmpty())
    }

    @Test
    fun antimeridianSmoothingAndTwoPointLongSegmentResamplingRemainContinuous() {
        val crossing = listOf(
            TrajectoryPoint(latitude = 10.0, longitude = 179.998, timestampMillis = 1_000L),
            TrajectoryPoint(latitude = 10.0, longitude = 179.999, timestampMillis = 2_000L),
            TrajectoryPoint(latitude = 10.0, longitude = -179.999, timestampMillis = 3_000L),
            TrajectoryPoint(latitude = 10.0, longitude = -179.998, timestampMillis = 4_000L),
        )
        val smoothed = RouteGeometry.smoothCoordinates(crossing)
        assertTrue(smoothed.size >= 4)
        assertTrue(
            "All antimeridian points must stay near ±180°, got ${smoothed.map { it.longitude }}",
            smoothed.all { kotlin.math.abs(it.longitude) > 179.99 },
        )
        val arrows = RouteGeometry.buildDirectionArrows(listOf(smoothed))
        assertTrue(arrows.all { kotlin.math.abs(it.point.longitude) > 179.99 })

        val twoPointLong = listOf(
            TrajectoryPoint(latitude = 31.2300, longitude = 121.4700, timestampMillis = 1_000L),
            TrajectoryPoint(latitude = 31.2310, longitude = 121.4700, timestampMillis = 20_000L),
        )
        val resampled = RouteGeometry.smoothCoordinates(twoPointLong)
        assertTrue("2-point long straight road should be resampled for gradient spans, size=${resampled.size}", resampled.size > 10)
    }
}
