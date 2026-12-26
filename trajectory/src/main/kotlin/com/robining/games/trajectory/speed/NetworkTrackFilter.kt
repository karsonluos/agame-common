package com.robining.games.trajectory.speed

import com.robining.games.trajectory.geom.GeoMath
import kotlin.math.max
import kotlin.math.min

public data class NetworkTrackUpdate(
    public val point: RoutedMapFix,
    public val speedMps: Double,
    /** 已确认的空间推进。步态接管期间仅用于绘制，不能再次累加。 */
    public val advanceMeters: Double,
    public val reanchored: Boolean,
    /** 已由步态计程的几何点。advanceMeters 和差分速度均为 0。 */
    public val walkingPathAdvanced: Boolean = false,
)

/**
 * 网络位置没有可靠的多普勒速度。先用相邻近点确认位置，再以多步净位移判定运动；
 * 与 GNSS 的卡尔曼状态、位移测速及步态抑制完全隔离。
 *
 * 精度分级策略（与 hgame-common v1.26.13 对齐）：
 * - `(0, 30m]`：完整普通网络通道 + 步态辅助绘图（正常点步态容差上限 `min(10, acc * 0.4)`）；
 * - `(30m, 40m]`：仅允许在已有锚点且满足严格步态证据（`slack <= 5m`）时推进几何点，
 *   不独立确认起点/测速/计程，且不覆写普通网络通道的 `samples/last/anchor`；
 * - `> 40m`：直接拒绝。
 */
public class NetworkTrackFilter {
    private val samples: ArrayDeque<RoutedMapFix> = ArrayDeque()
    private var anchor: RoutedMapFix? = null
    private var continuousTravel: Boolean = false
    private var last: RoutedMapFix? = null

    private var walkAnchor: RoutedMapFix? = null
    private var walkedMeters: Double = 0.0

    public fun reset() {
        expirePosition()
        resetWalk(null)
    }

    /** 仅位置超时可保留步态证据。切换来源、暂停恢复及服务停止必须完整 [reset]。 */
    public fun expirePosition() {
        samples.clear()
        anchor = null
        continuousTravel = false
        last = null
    }

    public fun resetDistance() {
        anchor = last
        resetWalk(last)
        continuousTravel = false
        samples.clear()
        last?.let { samples.addLast(it) }
    }

    private fun resetWalk(point: RoutedMapFix?) {
        walkAnchor = point
        walkedMeters = 0.0
    }

    /** 只接收已由步态通道实际入账的增量，不使用原始步数或惯性预测。 */
    public fun addWalkingDistance(meters: Double) {
        if (walkAnchor != null && meters.isFinite() && meters > 0.0) {
            walkedMeters += meters
        }
    }

    private fun walkingPoint(point: RoutedMapFix): NetworkTrackUpdate? {
        val from = walkAnchor ?: return null
        val elapsed = point.measuredMs - from.measuredMs
        if (elapsed < MIN_INTERVAL_MS) return null
        if (elapsed > MAX_WALK_GAP_MS) {
            resetWalk(null)
            return null
        }
        val accuracy = max(from.accuracy, point.accuracy)
        val minimum = max(5.0, min(8.0, accuracy * 0.35))
        if (walkedMeters < minimum) return null
        val chord = distance(from, point)
        // 正常网络点（<=30m）允许吸收步态起步滞后与两点精度叠加；弱网络点（>30m）维持严格 5m 误差容忍。
        val slack = if (point.accuracy <= MAX_NORMAL_ACCURACY_METERS) {
            min(15.0, accuracy * 0.75)
        } else {
            min(5.0, accuracy * 0.25)
        }
        if (chord < minimum || chord > MAX_WALK_CHORD_METERS ||
            chord > walkedMeters + slack || chord > elapsed / 1000.0 * MAX_WALK_SPEED_MPS + slack
        ) {
            return null
        }
        // (30m, 40m] 弱网络点仅推进步态绘图锚点，绝不覆写普通网络测速/计程状态（samples/last/anchor）。
        if (point.accuracy <= MAX_NORMAL_ACCURACY_METERS) {
            samples.clear()
            samples.addLast(point)
            last = point
            anchor = point
            continuousTravel = false
        }
        resetWalk(point)
        return NetworkTrackUpdate(
            point = point,
            speedMps = 0.0,
            advanceMeters = 0.0,
            reanchored = false,
            walkingPathAdvanced = true,
        )
    }

    private fun isValidCoordinate(latitude: Double, longitude: Double): Boolean =
        latitude.isFinite() && longitude.isFinite() &&
            latitude in -90.0..90.0 && longitude in -180.0..180.0

    public fun evaluate(
        point: RoutedMapFix,
        quiet: Boolean,
        maxSpeed: Double,
        allowStartPreview: Boolean = false,
        allowWalkReanchor: Boolean = false,
    ): NetworkTrackUpdate? {
        if (!point.isNetwork || !isValidCoordinate(point.latitude, point.longitude) ||
            !point.accuracy.isFinite() || point.accuracy <= 0.0 ||
            point.accuracy > MAX_WEAK_WALK_ACCURACY_METERS ||
            point.measuredMs < 0L
        ) {
            return null
        }
        val prevLast = last
        if (prevLast != null && point.measuredMs > prevLast.measuredMs &&
            distance(prevLast, point) > maxSpeed * (point.measuredMs - prevLast.measuredMs) / 1000.0 +
            prevLast.accuracy + point.accuracy
        ) {
            return null
        }
        val weakNetwork = point.accuracy > MAX_NORMAL_ACCURACY_METERS
        val prev = samples.lastOrNull()
        if (!weakNetwork && prev != null && point.measuredMs - prev.measuredMs < MIN_INTERVAL_MS) {
            return null
        }
        val walking = walkingPoint(point)
        if (walking != null) return walking
        // (30m, 40m] 弱网络定位不能进入普通网络通道，也不得污染样本窗口、起点确认或计程锚点。
        if (weakNetwork) return null

        // 开录前允许一帧新鲜高精度定位作为起点。它本身没有任何速度或里程。
        val preview = allowStartPreview && last == null && point.accuracy <= START_PREVIEW_MAX_ACCURACY_METERS
        if (prev == null || point.measuredMs - prev.measuredMs >= MAX_GAP_MS) {
            expirePosition()
            samples.addLast(point)
            if (preview) {
                last = point
                anchor = point
                resetWalk(point)
                return NetworkTrackUpdate(point = point, speedMps = 0.0, advanceMeters = 0.0, reanchored = true)
            }
            if (allowWalkReanchor && walkAnchor == null) {
                last = point
                anchor = point
                resetWalk(point)
                return NetworkTrackUpdate(
                    point = point,
                    speedMps = 0.0,
                    advanceMeters = 0.0,
                    reanchored = true,
                    walkingPathAdvanced = true,
                )
            }
            return null
        }
        val dt = point.measuredMs - prev.measuredMs
        val step = distance(prev, point)
        if (step > maxSpeed * dt / 1000.0 + max(prev.accuracy, point.accuracy)) {
            reset()
            samples.addLast(point)
            return null
        }
        samples.addLast(point)
        if (samples.size > MAX_SAMPLES) samples.removeFirst()

        // 部分设备室内约 20s 才上报一次。静置近点可以续期，但不能产生运动证据。
        val sparseNearby = prev.accuracy <= 20.0 && point.accuracy <= 20.0 && step <= 5.0 &&
            (last != null || allowStartPreview)
        if (quiet) {
            samples.clear()
            samples.addLast(point)
        }
        val speed = if (quiet) 0.0 else motionSpeed(maxSpeed)
        if (speed == 0.0) continuousTravel = false
        val stable = sparseNearby || (dt <= 6000L && step <= max(3.0, min(8.0, point.accuracy * 0.5)))
        if (speed == 0.0 && !stable) return null
        val currentLast = last
        if (speed == 0.0 && currentLast != null &&
            distance(currentLast, point) > max(5.0, point.accuracy)
        ) {
            return null
        }
        val accepted = if (speed == 0.0 && currentLast != null) {
            RoutedMapFix(
                latitude = currentLast.latitude,
                longitude = currentLast.longitude,
                accuracy = point.accuracy,
                measuredMs = point.measuredMs,
                isNetwork = true,
            )
        } else {
            point
        }
        var advance = 0.0
        var reanchored = anchor == null
        val curAnchor = anchor
        if (curAnchor != null && speed > 0.0) {
            val d = distance(curAnchor, point)
            val radius = max(3.0, max(curAnchor.accuracy, point.accuracy))
            if (point.accuracy > curAnchor.accuracy * 1.5) continuousTravel = false
            val threshold = if (continuousTravel) min(6.0, radius) else radius
            if (currentLast != null && distance(currentLast, point) > max(threshold, speed * dt / 1000.0 * 3.0)) {
                reanchored = true
                continuousTravel = false
            } else if (d >= threshold) {
                advance = d
                continuousTravel = true
            }
        }
        if (reanchored || advance > 0.0) {
            anchor = accepted
            resetWalk(accepted)
        } else if (stable && speed == 0.0 && walkedMeters == 0.0 && distance(accepted, point) <= 5.0) {
            resetWalk(accepted)
        }
        last = accepted
        return NetworkTrackUpdate(
            point = accepted,
            speedMps = speed,
            advanceMeters = advance,
            reanchored = reanchored,
        )
    }

    private fun motionSpeed(maxSpeed: Double): Double {
        val end = samples.size - 1
        if (end < 1) return 0.0
        val lastSample = samples[end]
        var path = 0.0
        var slowest = Double.POSITIVE_INFINITY
        var fastest = 0.0
        var accuracy = lastSample.accuracy
        for (i in end - 1 downTo 0) {
            val a = samples[i]
            val b = samples[i + 1]
            val step = distance(a, b)
            val dtMs = b.measuredMs - a.measuredMs
            if (dtMs <= 0L) return 0.0
            val v = step * 1000.0 / dtMs
            path += step
            slowest = min(slowest, v)
            fastest = max(fastest, v)
            accuracy = max(accuracy, a.accuracy)
            if (slowest < 0.3 || fastest > slowest * 3.0) return 0.0
            val seconds = (lastSample.measuredMs - a.measuredMs) / 1000.0
            val sparse = end - i == 2 && seconds >= 12.0 && step >= accuracy && path - step >= accuracy
            if ((!sparse && end - i < 3) || seconds < 2.0) continue
            val net = distance(a, lastSample)
            if (net < path * 0.82) return 0.0
            if (net < max(3.0, accuracy * (if (accuracy <= 15.0) 0.5 else 0.7))) continue
            val speed = net / seconds
            return if (speed in 0.5..maxSpeed) speed else 0.0
        }
        return 0.0
    }

    private fun distance(a: RoutedMapFix, b: RoutedMapFix): Double =
        GeoMath.distanceMeters(a.latitude, a.longitude, b.latitude, b.longitude)

    private companion object {
        private const val MAX_GAP_MS = 30_000L
        private const val MIN_INTERVAL_MS = 400L
        private const val MAX_SAMPLES = 64
        private const val MAX_NORMAL_ACCURACY_METERS = 30.0
        private const val MAX_WEAK_WALK_ACCURACY_METERS = 40.0
        private const val START_PREVIEW_MAX_ACCURACY_METERS = 15.0
        private const val MAX_WALK_GAP_MS = 75_000L
        private const val MAX_WALK_CHORD_METERS = 45.0
        private const val MAX_WALK_SPEED_MPS = 3.0
    }
}
