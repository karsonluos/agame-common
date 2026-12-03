package com.robining.games.sportui.map

import android.os.SystemClock
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import com.robining.games.map.AppMapController
import com.robining.games.map.MapCameraUpdate
import com.robining.games.map.MapCoordinate
import kotlinx.coroutines.isActive
import kotlin.math.abs
import kotlin.math.exp

/**
 * 地图跟随与航向旋转行为配置（无 UI 耦合）。
 *
 * - [enableHeadingDeadZone] 开启后，低速静止时通过速度门槛 + 死区抑制罗盘微晃，
 *   同时在 2 秒窗口内检测到 ≥15° 主动转体时立刻放宽死区并跟随旋转（适合横屏双表盘/驾车/步行朝上模式）。
 */
data class SportMapFollowConfig(
    val pitch3DDegrees: Double = 50.0,
    val bearingSmoothingTauSeconds: Double = 0.25,
    val autoCenterInitialFix: Boolean = true,
    val resetBearingOnExitHeadingUp: Boolean = true,
    val enableHeadingDeadZone: Boolean = false,
    val headingUpMinSpeedMetersPerSecond: Double = 0.5,
    val turnWindowMs: Long = 2_000L,
    val turnNetChangeDegrees: Double = 15.0,
    val turnActiveHoldMs: Long = 2_000L,
    val turnActiveDeadZoneDegrees: Double = 3.0,
    val cameraHeadingDeadZoneDegrees: Double = 8.0,
    val cameraHeadingMinIntervalMs: Long = 200L,
)

/**
 * 无 UI 耦合的地图相机跟随与 2D/3D 快捷控制器（Headless State Holder）。
 *
 * 统一封装三态跟随（自由 / 居中 / 车头朝上）、60fps 指数缓动旋转、
 * 2D/3D 俯仰切换及用户手势自动退出跟随；供 [SportMapScreen]、横屏双表盘等任意自定义地图 UI 复用。
 */
@Stable
class SportMapFollowController internal constructor(
    private val mapController: AppMapController,
    private val config: SportMapFollowConfig,
    private val getFollowMode: () -> SportMapFollowMode,
    private val setFollowModeInternal: (SportMapFollowMode) -> Unit,
    private val getIs3D: () -> Boolean,
    private val setIs3DInternal: (Boolean) -> Unit,
    private val getCoordinate: () -> MapCoordinate?,
    private val getHeadingDegrees: () -> Double,
    private val isHeadingAvailable: () -> Boolean,
    private val onSyncImmediateHeading: (Double) -> Unit,
) {
    val followMode: SportMapFollowMode get() = getFollowMode()
    val is3D: Boolean get() = getIs3D()
    val cameraBearing: Double get() = mapController.bearing

    /** 按 `FREE -> CENTER -> HEADING_UP -> FREE` 顺序循环切换跟随模式并立即响应相机。 */
    fun cycleFollowMode(): SportMapFollowMode {
        val next = when (followMode) {
            SportMapFollowMode.FREE -> SportMapFollowMode.CENTER
            SportMapFollowMode.CENTER -> SportMapFollowMode.HEADING_UP
            SportMapFollowMode.HEADING_UP -> SportMapFollowMode.FREE
        }
        setFollowMode(next)
        return next
    }

    /** 直接切换到指定跟随模式，并立即执行对应的居中 / 朝上对齐 / 回正指北动作。 */
    fun setFollowMode(mode: SportMapFollowMode) {
        val previous = followMode
        setFollowModeInternal(mode)
        val coord = getCoordinate()
        val heading = getHeadingDegrees().takeIf { it.isFinite() } ?: 0.0
        val pitch = if (is3D) config.pitch3DDegrees else 0.0
        when (mode) {
            SportMapFollowMode.HEADING_UP -> {
                if (isHeadingAvailable()) {
                    onSyncImmediateHeading(heading)
                    mapController.updateCamera(
                        MapCameraUpdate(center = coord, pitch = pitch, bearing = heading),
                    )
                } else {
                    mapController.updateCamera(
                        MapCameraUpdate(center = coord, pitch = pitch, bearing = mapController.bearing),
                    )
                }
            }
            SportMapFollowMode.CENTER -> {
                val targetBearing = if (config.resetBearingOnExitHeadingUp && previous == SportMapFollowMode.HEADING_UP) {
                    0.0
                } else if (config.resetBearingOnExitHeadingUp) {
                    0.0
                } else {
                    mapController.bearing
                }
                mapController.updateCamera(
                    MapCameraUpdate(center = coord, pitch = pitch, bearing = targetBearing),
                )
            }
            SportMapFollowMode.FREE -> {
                if (config.resetBearingOnExitHeadingUp && previous == SportMapFollowMode.HEADING_UP) {
                    mapController.updateCamera(
                        MapCameraUpdate(pitch = pitch, bearing = 0.0),
                    )
                }
            }
        }
    }

    /** 回到位置居中并指北（0°），适合迷你指南针点击复用。 */
    fun centerNorth() {
        setFollowModeInternal(SportMapFollowMode.CENTER)
        val coord = getCoordinate() ?: return
        mapController.updateCamera(
            MapCameraUpdate(
                center = coord,
                pitch = if (is3D) config.pitch3DDegrees else 0.0,
                bearing = 0.0,
            ),
        )
    }

    /** 切换 2D / 3D 俯仰视角。 */
    fun toggle3D(): Boolean {
        val next = !is3D
        set3D(next)
        return next
    }

    /** 设置 2D / 3D 俯仰视角并立即更新相机。 */
    fun set3D(enabled: Boolean) {
        setIs3DInternal(enabled)
        mapController.updateCamera(
            MapCameraUpdate(
                pitch = if (enabled) config.pitch3DDegrees else 0.0,
                bearing = mapController.bearing,
            ),
        )
    }
}

/**
 * 创建并绑定一个无 UI 耦合的 [SportMapFollowController]。
 *
 * - 支持受控模式（传入 [followMode]/[onFollowModeChange]、[is3D]/[onIs3DChange]）与非受控模式（内部 `rememberSaveable`）。
 * - 自动托管：首帧居中、居中跟随、60fps 车头朝上指数缓动、手势拖动自动切回 [SportMapFollowMode.FREE]。
 */
@Composable
fun rememberSportMapFollowController(
    mapController: AppMapController,
    currentCoordinate: MapCoordinate?,
    headingDegrees: Double,
    headingAvailable: Boolean = true,
    speedMetersPerSecond: Double = Double.POSITIVE_INFINITY,
    followMode: SportMapFollowMode? = null,
    onFollowModeChange: ((SportMapFollowMode) -> Unit)? = null,
    initialFollowMode: SportMapFollowMode = SportMapFollowMode.FREE,
    is3D: Boolean? = null,
    onIs3DChange: ((Boolean) -> Unit)? = null,
    initialIs3D: Boolean = false,
    config: SportMapFollowConfig = SportMapFollowConfig(),
): SportMapFollowController {
    var internalFollowMode by rememberSaveable { mutableStateOf(initialFollowMode) }
    var internalIs3D by rememberSaveable { mutableStateOf(initialIs3D) }
    val activeFollowMode = followMode ?: internalFollowMode
    val activeIs3D = is3D ?: internalIs3D

    val latestOnFollowChange by rememberUpdatedState(onFollowModeChange)
    val latestOnIs3DChange by rememberUpdatedState(onIs3DChange)
    val latestCoord by rememberUpdatedState(currentCoordinate)
    val latestHeading by rememberUpdatedState(headingDegrees)
    val latestHeadingAvailable by rememberUpdatedState(headingAvailable)
    val latestSpeedMps by rememberUpdatedState(speedMetersPerSecond)

    val updateFollowMode: (SportMapFollowMode) -> Unit = remember {
        { next ->
            internalFollowMode = next
            latestOnFollowChange?.invoke(next)
        }
    }
    val updateIs3D: (Boolean) -> Unit = remember {
        { next ->
            internalIs3D = next
            latestOnIs3DChange?.invoke(next)
        }
    }

    var hasInitializedCamera by remember(mapController, config.autoCenterInitialFix) {
        mutableStateOf(!config.autoCenterInitialFix)
    }

    // 死区 + 主动转体检测状态（仅 enableHeadingDeadZone = true 时启用）
    var cameraHeadingTarget by remember(mapController) {
        mutableDoubleStateOf(normalizeDegrees(headingDegrees.takeIf { it.isFinite() } ?: 0.0))
    }
    var displayBearing by remember(mapController) {
        mutableDoubleStateOf(normalizeDegrees(mapController.bearing))
    }
    var lastHeadingGateUpdateAt by remember(mapController) { mutableLongStateOf(0L) }
    var turnActiveUntil by remember(mapController) { mutableLongStateOf(0L) }
    val headingSamples = remember(mapController) { ArrayDeque<Pair<Long, Double>>() }

    LaunchedEffect(headingDegrees, config.enableHeadingDeadZone) {
        if (!headingDegrees.isFinite()) return@LaunchedEffect
        val normalized = normalizeDegrees(headingDegrees)
        if (!config.enableHeadingDeadZone) {
            cameraHeadingTarget = normalized
            return@LaunchedEffect
        }
        val now = SystemClock.elapsedRealtime()
        headingSamples.addLast(now to normalized)
        while (headingSamples.isNotEmpty() && now - headingSamples.first().first > config.turnWindowMs) {
            headingSamples.removeFirst()
        }
        val oldest = headingSamples.firstOrNull()
        if (oldest != null) {
            val netChange = abs(shortestAngleDelta(oldest.second, normalized))
            if (netChange >= config.turnNetChangeDegrees) {
                turnActiveUntil = now + config.turnActiveHoldMs
            }
        }
        val turnActive = now < turnActiveUntil
        val speedOk = latestSpeedMps >= config.headingUpMinSpeedMetersPerSecond
        val deadZone = if (turnActive) config.turnActiveDeadZoneDegrees else config.cameraHeadingDeadZoneDegrees
        if (now - lastHeadingGateUpdateAt >= config.cameraHeadingMinIntervalMs && (speedOk || turnActive)) {
            val delta = shortestAngleDelta(cameraHeadingTarget, normalized)
            if (abs(delta) >= deadZone) {
                cameraHeadingTarget = normalized
                lastHeadingGateUpdateAt = now
            }
        }
    }

    // 1. 居中跟随 & 首帧自动居中
    LaunchedEffect(currentCoordinate, activeFollowMode, activeIs3D, headingAvailable) {
        val point = currentCoordinate ?: return@LaunchedEffect
        if (activeFollowMode == SportMapFollowMode.FREE && hasInitializedCamera) return@LaunchedEffect
        if (activeFollowMode == SportMapFollowMode.HEADING_UP && headingAvailable) return@LaunchedEffect
        hasInitializedCamera = true
        mapController.updateCamera(
            MapCameraUpdate(
                center = point,
                pitch = if (activeIs3D) config.pitch3DDegrees else 0.0,
                bearing = mapController.bearing,
            ),
        )
    }

    // 2. 朝上模式（HEADING_UP）：60fps 指数缓动平滑旋转 + 蓝点居中锁定
    LaunchedEffect(mapController, activeFollowMode, headingAvailable, activeIs3D, config.bearingSmoothingTauSeconds) {
        if (activeFollowMode != SportMapFollowMode.HEADING_UP || !headingAvailable) return@LaunchedEffect
        displayBearing = normalizeDegrees(mapController.bearing)
        var lastFrameNanos = 0L
        var lastPoint: MapCoordinate? = null
        while (isActive) {
            withFrameNanos { frameNanos ->
                val dt = if (lastFrameNanos == 0L) 0.016 else {
                    ((frameNanos - lastFrameNanos) / 1_000_000_000.0).coerceIn(0.001, 0.1)
                }
                lastFrameNanos = frameNanos
                val point = latestCoord ?: return@withFrameNanos
                val target = if (config.enableHeadingDeadZone) cameraHeadingTarget else latestHeading
                val nextBearing = smoothHeadingBearing(displayBearing, target, dt, config.bearingSmoothingTauSeconds)
                if (nextBearing != displayBearing || point != lastPoint) {
                    displayBearing = nextBearing
                    lastPoint = point
                    hasInitializedCamera = true
                    mapController.updateCamera(
                        MapCameraUpdate(
                            center = point,
                            pitch = if (activeIs3D) config.pitch3DDegrees else 0.0,
                            bearing = nextBearing,
                        ),
                    )
                }
            }
        }
    }

    // 3. 用户手势拖动/缩放/旋转地图时自动退回 FREE
    DisposableEffect(mapController) {
        mapController.setOnUserCameraMoved { updateFollowMode(SportMapFollowMode.FREE) }
        onDispose { mapController.setOnUserCameraMoved(null) }
    }

    val latestFollowModeState by rememberUpdatedState(activeFollowMode)
    val latestIs3DState by rememberUpdatedState(activeIs3D)

    return remember(mapController, config) {
        SportMapFollowController(
            mapController = mapController,
            config = config,
            getFollowMode = { latestFollowModeState },
            setFollowModeInternal = updateFollowMode,
            getIs3D = { latestIs3DState },
            setIs3DInternal = updateIs3D,
            getCoordinate = { latestCoord },
            getHeadingDegrees = { latestHeading },
            isHeadingAvailable = { latestHeadingAvailable },
            onSyncImmediateHeading = { heading ->
                val norm = normalizeDegrees(heading)
                cameraHeadingTarget = norm
                displayBearing = norm
            },
        )
    }
}

private fun normalizeDegrees(degrees: Double): Double =
    ((degrees % 360.0) + 360.0) % 360.0

private fun shortestAngleDelta(from: Double, to: Double): Double =
    (((to - from + 540.0) % 360.0) + 360.0) % 360.0 - 180.0

internal fun smoothHeadingBearing(
    current: Double,
    target: Double,
    dtSeconds: Double,
    tauSeconds: Double = 0.25,
): Double {
    val normCurrent = normalizeDegrees(current)
    val normTarget = normalizeDegrees(target)
    val delta = shortestAngleDelta(normCurrent, normTarget)
    if (abs(delta) < 0.05) return normCurrent
    val step = delta * (1.0 - exp(-dtSeconds / tauSeconds.coerceAtLeast(0.05)))
    return normalizeDegrees(normCurrent + step)
}
