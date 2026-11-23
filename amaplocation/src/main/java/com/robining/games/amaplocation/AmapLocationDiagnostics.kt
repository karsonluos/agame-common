package com.robining.games.amaplocation

import android.content.Context
import android.content.pm.PackageManager
import com.robining.games.location.api.DiagnosticLocation
import com.robining.games.location.api.LocationDiagnosticSnapshot
import com.robining.games.location.api.LocationDiagnostics
import com.robining.games.location.api.LocationErrorCode
import com.robining.games.location.api.LocationProvider
import com.robining.games.location.api.LocationSample
import com.robining.games.location.api.LocationTraceLog

internal class AmapLocationDiagnostics(
    context: Context,
    private val onSnapshot: (LocationDiagnosticSnapshot) -> Unit,
) : LocationDiagnostics {
    private val appContext = context.applicationContext
    private val provider = AmapLocationProvider(appContext)
    private var updates = 0

    override fun start() {
        updates = 0
        val granted = appContext.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            appContext.checkSelfPermission(android.Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        onSnapshot(base(running = false, registration = if (granted) "准备请求" else "缺少权限"))
        provider.start(object : LocationProvider.Listener {
            override fun onLocation(sample: LocationSample) {
                updates += 1
                onSnapshot(
                    base(
                        running = true,
                        registration = "已注册",
                        live = DiagnosticLocation(
                            provider = "AMap",
                            latitude = sample.latitude,
                            longitude = sample.longitude,
                            accuracyMeters = sample.accuracyMeters,
                            altitudeMeters = sample.altitudeMeters,
                            verticalAccuracyMeters = null,
                            ageMillis = 0L,
                        ),
                        updates = updates,
                    ),
                )
            }

            override fun onError(code: LocationErrorCode, message: String, cause: Throwable?) {
                onSnapshot(base(running = false, registration = "[$code] $message", updates = updates))
            }
        })
    }

    override fun stop() {
        provider.stop()
        onSnapshot(base(running = false, registration = "已停止", updates = updates))
    }

    override fun logPath(): String = LocationTraceLog.path(appContext).absolutePath

    private fun base(running: Boolean, registration: String, live: DiagnosticLocation? = null, updates: Int = 0) = LocationDiagnosticSnapshot(
        running = running,
        providerStatus = "高德定位 SDK",
        providerPackage = "com.amap.api",
        permissions = if (appContext.checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) "精确定位已授权" else "未授予精确定位",
        systemLocation = "由高德 SDK 管理",
        requestSettings = "高精度 / 1 秒 / 无缓存",
        registration = registration,
        availability = if (running) "正在接收" else "等待位置",
        updateCount = updates,
        liveLocation = live,
        events = listOf("坐标在模块边界转换为 WGS-84"),
    )
}
