package com.robining.games.amapmap

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import com.amap.api.maps.MapsInitializer
import com.robining.games.map.AppMapController
import com.robining.games.map.MapAdapter
import com.robining.games.map.MapAttributionPlacement
import com.robining.games.map.MapCamera
import com.robining.games.map.MapCoordinate
import com.robining.games.map.MapCoordinateSystem
import com.robining.games.map.MapMarker
import com.robining.games.map.MapPolygon
import com.robining.games.map.MapRoute
import com.robining.games.map.MapStyleSpec

internal object AmapMapPrivacy {
    @Volatile
    var isConsentGranted: Boolean = false
        private set

    fun updateConsent(
        context: Context,
        privacyShown: Boolean,
        privacyAgreed: Boolean,
    ) {
        val appContext = context.applicationContext
        MapsInitializer.updatePrivacyShow(appContext, privacyShown, privacyShown)
        MapsInitializer.updatePrivacyAgree(appContext, privacyAgreed)
        isConsentGranted = privacyShown && privacyAgreed
    }
}

class AmapMapAdapter : MapAdapter {
    override val id: String = ID

    override val defaultCoordinateSystem: MapCoordinateSystem = MapCoordinateSystem.GCJ02

    override fun updatePrivacyConsent(
        context: Context,
        privacyShown: Boolean,
        privacyAgreed: Boolean,
    ) {
        AmapMapPrivacy.updateConsent(context, privacyShown, privacyAgreed)
    }

    override fun initialize(context: Context) {
        check(AmapMapPrivacy.isConsentGranted) {
            "AMap privacy consent has not been granted. Call MapRuntime.updatePrivacyConsent(context, privacyShown = true, privacyAgreed = true) after obtaining user consent."
        }
    }

    @Composable
    override fun rememberController(initialCamera: MapCamera): AppMapController =
        remember { AmapMapController(initialCamera) }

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
    ) {
        val amapController = requireNotNull(controller as? AmapMapController) {
            "Map controller was created by a different map adapter"
        }
        AmapMapCanvas(
            modifier = modifier,
            controller = amapController,
            style = style,
            routes = routes,
            markers = markers,
            polygons = polygons,
            interactive = interactive,
            trafficEnabled = trafficEnabled,
            attributionPlacement = attributionPlacement,
            onMapClick = onMapClick,
            onMapLongClick = onMapLongClick,
            onMarkerClick = onMarkerClick,
            onMarkerDragEnd = onMarkerDragEnd,
        )
    }

    override fun renderRouteSnapshot(
        context: Context,
        points: List<MapCoordinate>,
        width: Int,
        height: Int,
        onResult: (Bitmap?) -> Unit,
    ) = onResult(AmapRouteSnapshotRenderer.render(points, width, height))

    companion object {
        const val ID: String = "amap"
    }
}
