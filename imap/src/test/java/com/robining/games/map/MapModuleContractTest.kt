package com.robining.games.map

import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class MapModuleContractTest {
    @Before
    fun setUp() {
        MapModule.reset()
    }

    @After
    fun tearDown() {
        MapModule.reset()
    }

    @Test
    fun registerSelectLookupByIdAndResetWorkAsExpected() {
        val mapbox = FakeMapAdapter("mapbox", MapCoordinateSystem.WGS84)
        val google = FakeMapAdapter("google", MapCoordinateSystem.GCJ02)
        MapModule.register(mapbox)
        MapModule.register(google)
        assertTrue("mapbox" in MapModule.availableAdapterIds)
        assertTrue("google" in MapModule.availableAdapterIds)
        assertNull(MapModule.selectedAdapterIdOrNull)

        // Multi-engine lookup works even before calling select()
        assertEquals("google", MapModule.adapter("google").id)
        assertEquals(MapCoordinateSystem.GCJ02, MapModule.adapter("google").defaultCoordinateSystem)

        MapModule.select("mapbox")
        assertEquals("mapbox", MapModule.adapterId)
        assertEquals("mapbox", MapModule.selectedAdapterIdOrNull)

        MapModule.reset()
        assertNull(MapModule.selectedAdapterIdOrNull)
    }

    @Test
    fun mapRuntimeForwardsPrivacyConsentAndInitializeByAdapterId() {
        val fake = FakeMapAdapter("fake-map", MapCoordinateSystem.GCJ02)
        MapModule.register(fake)
        val context = object : ContextWrapper(null) {
            override fun getApplicationContext(): Context = this
        }

        MapRuntime.updatePrivacyConsent(context, privacyShown = true, privacyAgreed = true, adapterId = "fake-map")
        MapRuntime.initialize(context, adapterId = "fake-map")
        var cacheCleared = false
        MapRuntime.clearCache(context, adapterId = "fake-map") { cacheCleared = it }

        assertTrue(fake.privacyShown)
        assertTrue(fake.privacyAgreed)
        assertTrue(fake.initialized)
        assertTrue(cacheCleared)
    }

    @Test(expected = IllegalArgumentException::class)
    fun selectUnknownAdapterThrows() {
        MapModule.select("non-existent-map")
    }

    @Test
    fun cameraForRouteCalculatesAntimeridianSafeMidpointAndZoom() {
        val emptyCamera = cameraForRoute(emptyList())
        assertNull(emptyCamera.center)

        val points = listOf(
            MapRoutePoint(MapCoordinate(31.20, 121.40), 1_000L),
            MapRoutePoint(MapCoordinate(31.30, 121.60), 2_000L),
        )
        val camera = cameraForRoute(points)
        val center = checkNotNull(camera.center)
        assertEquals(31.25, center.latitude, 1e-6)
        assertEquals(121.50, center.longitude, 1e-6)
        assertTrue(camera.zoom in 2.0..18.0)
    }

    @Test
    fun coordinateProjectionFollowsDatumAndPreparedRouteComputesGradientAndProgress() {
        val wgs = MapCoordinate(31.2304, 121.4737)
        val projected = wgs.projectTo(MapCoordinateSystem.GCJ02)
        assertFalse(projected.latitude == wgs.latitude && projected.longitude == wgs.longitude)
        val restored = projected.unprojectFrom(MapCoordinateSystem.GCJ02)
        assertEquals(wgs.latitude, restored.latitude, 1e-5)
        assertEquals(wgs.longitude, restored.longitude, 1e-5)

        val route = MapRoute.singleSegment(
            id = "track-1",
            points = (0..15).map { i ->
                MapRoutePoint(
                    coordinate = MapCoordinate(31.2300 + i * 0.0002, 121.4700, altitudeMeters = 10.0 + i * 4.0),
                    recordedAtMillis = 1_000L + i * 2_000L,
                    speedMetersPerSecond = 1.0 + i * 0.4,
                )
            },
            color = Color.Blue,
            style = MapRouteStyle.SPEED_GRADIENT,
            showDirectionArrows = true,
        )
        val prepared = PreparedMapRoute.prepare(route)
        assertEquals(prepared, PreparedMapRoute.getCached(route.copy(playbackProgress = MapRoutePlaybackProgress(0, 0.4))))
        assertTrue(prepared.effectiveGradientActive)
        assertEquals(1, prepared.segments.size)
        assertTrue(prepared.segments.first().gradientStops.size >= 2)
        assertTrue(prepared.segments.first().gradientChunks.size >= 2)
        assertTrue(prepared.directionArrows.isNotEmpty())

        val halfPlayed = prepared.segments.first().strokeSpansForProgress(0.5)
        assertEquals(PreparedMapRoute.PLAYED_ROUTE_GRAY_ARGB, halfPlayed.first().colorArgb)

        val cursor = prepared.playbackCursor(7.5f)
        checkNotNull(cursor)
        assertEquals(31.2315, cursor.coordinate.latitude, 0.0003)
        assertEquals(0, cursor.progress.completedSegments)
        assertEquals(0.5, cursor.progress.fraction, 0.05)

        val flatController = FakeMapAdapter("mapbox", MapCoordinateSystem.WGS84)
            .rememberControllerForTest(MapCamera(MapCoordinate(31.23, 121.47), zoom = 16.0, pitch = 0.0, bearing = 30.0))
        assertEquals(60.0, flatController.screenRotationForBearing(MapCoordinate(31.23, 121.47), 90.0), 1e-4)
        assertEquals(0, flatController.viewportWidthPx)
        assertEquals(0, flatController.viewportHeightPx)
    }

    @Test
    fun routeArrowStylePolygonPlacementAndAttributionDefaultsWorkAsExpected() {
        val points = listOf(
            MapRoutePoint(MapCoordinate(31.23, 121.47)),
            MapRoutePoint(MapCoordinate(31.24, 121.48)),
        )
        val defaultRoute = MapRoute.singleSegment(id = "default", points = points, color = Color.Red)
        assertEquals(MapRouteArrowStyle.SAMPLED, defaultRoute.effectiveArrowStyle)

        val plain = MapRoute.singleSegment(
            id = "plain",
            points = points,
            color = Color.Red,
            showDirectionArrows = false,
        )
        assertEquals(MapRouteArrowStyle.NONE, plain.effectiveArrowStyle)

        val continuous = MapRoute.singleSegment(
            id = "guide",
            points = points,
            color = Color.Green,
            arrowStyle = MapRouteArrowStyle.CONTINUOUS,
        )
        assertEquals(MapRouteArrowStyle.CONTINUOUS, continuous.effectiveArrowStyle)
        assertTrue(PreparedMapRoute.prepare(continuous).directionArrows.isNotEmpty())

        val fog = MapPolygon(
            id = "fog",
            points = listOf(
                MapCoordinate(31.0, 121.0),
                MapCoordinate(31.0, 122.0),
                MapCoordinate(32.0, 122.0),
            ),
            fillColor = Color(0x80555555),
            placement = MapPolygonPlacement.BELOW_LABELS,
        )
        assertEquals(MapPolygonPlacement.BELOW_LABELS, fog.placement)

        val attribution = MapAttributionPlacement(marginBottomPx = 120, marginHorizontalPx = 48)
        assertEquals(MapAttributionAlignment.BOTTOM_END, attribution.alignment)
        val centered = MapAttributionPlacement(alignment = MapAttributionAlignment.BOTTOM_CENTER, marginBottomPx = 80)
        assertEquals(MapAttributionAlignment.BOTTOM_CENTER, centered.alignment)
        assertNull(attribution.infoOffsetPx)
    }

    private class FakeMapAdapter(
        override val id: String,
        override val defaultCoordinateSystem: MapCoordinateSystem,
    ) : MapAdapter {
        var privacyShown: Boolean = false
        var privacyAgreed: Boolean = false
        var initialized: Boolean = false

        override fun updatePrivacyConsent(context: Context, privacyShown: Boolean, privacyAgreed: Boolean) {
            this.privacyShown = privacyShown
            this.privacyAgreed = privacyAgreed
        }

        override fun initialize(context: Context) {
            initialized = true
        }

        @Composable
        override fun rememberController(initialCamera: MapCamera): AppMapController =
            rememberControllerForTest(initialCamera)

        fun rememberControllerForTest(initialCamera: MapCamera): AppMapController =
            object : AppMapController {
                override val camera: MapCamera? = initialCamera
                override val bearing: Double = initialCamera.bearing
                override fun moveTo(camera: MapCamera, animate: Boolean) = Unit
                override fun setOnUserCameraMoved(listener: (() -> Unit)?) = Unit
            }

        @Composable
        override fun MapCanvas(
            modifier: Modifier,
            mapName: String,
            controller: AppMapController,
            style: MapStyleSpec,
            routes: List<MapRoute>,
            markers: List<MapMarker>,
            polygons: List<MapPolygon>,
            interactive: Boolean,
            trafficEnabled: Boolean,
            attributionPlacement: MapAttributionPlacement?,
            onMapClick: ((MapCoordinate) -> Boolean)?,
            onMapLongClick: ((MapCoordinate) -> Unit)?,
            onMarkerClick: ((String) -> Unit)?,
            onMarkerDragEnd: ((String, MapCoordinate) -> Unit)?,
        ) = Unit

        override fun renderRouteSnapshot(
            context: Context,
            points: List<MapCoordinate>,
            width: Int,
            height: Int,
            onResult: (Bitmap?) -> Unit,
        ) = onResult(null)
    }
}
