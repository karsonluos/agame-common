package com.robining.games.trajectory.speed

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Orientation-invariant quaternion vertical-acceleration gait speed estimator
 * with HF/LF spectral vibration gate, harmonic periodicity check, adaptive stride calibration,
 * and open-sky/moving GNSS dominance (1:1 aligned with HarmonyOS `@miaozhi/trajectory` v1.24.0).
 */
public class VerticalGaitDetector {
    private var enabled: Boolean = true
    private var strideMeters: Double = DEFAULT_STRIDE_METERS
    private var upX: Double = 0.0
    private var upY: Double = 0.0
    private var upZ: Double = 0.0
    private var rotationMs: Long = -1L
    private var linearMs: Long = -1L
    private var activeMs: Long = -1L
    private var horizontalMs: Long = -1L
    private var filtered: Double = 0.0
    private var hfEnergy: Double = 0.0
    private var lfEnergy: Double = 0.0
    private var aboveThreshold: Boolean = false
    private var lastRise: Long = -1L
    private var cadenceMs: Double = 0.0
    private var matches: Int = 0
    private val times: ArrayList<Long> = ArrayList(256)
    private val verticalWave: ArrayList<Double> = ArrayList(256)
    private var confirmed: Boolean = false
    private var suppressedUntil: Long = -1L

    public fun setEnabled(enabled: Boolean) {
        this.enabled = enabled
        if (!enabled) clearGait()
    }

    public fun isEnabled(): Boolean = enabled

    public fun reset() {
        rotationMs = -1L
        suppressedUntil = -1L
        strideMeters = DEFAULT_STRIDE_METERS
        clearGait()
    }

    public fun clearGait() {
        times.clear()
        verticalWave.clear()
        confirmed = false
        linearMs = -1L
        activeMs = -1L
        horizontalMs = -1L
        filtered = 0.0
        hfEnergy = 0.0
        lfEnergy = 0.0
        aboveThreshold = false
        lastRise = -1L
        cadenceMs = 0.0
        matches = 0
    }

    public fun isSuppressed(nowMs: Long): Boolean = nowMs <= suppressedUntil

    public fun onReliableGnss(
        nowMs: Long,
        speedMps: Double,
        speedSdMps: Double,
        accuracyMeters: Double = -1.0,
        displacementMeters: Double? = null,
    ) {
        if (!speedMps.isFinite() || speedMps < 0.0) return
        val activeWalk = confirmed
        val highSpeedVehicle = if (activeWalk) {
            speedMps > 3.2 && speedSdMps <= 0.65
        } else {
            (speedMps > 3.0 && speedSdMps <= 1.0) || (speedMps > 5.5 && speedSdMps <= 1.5)
        }
        if (highSpeedVehicle) {
            suppressedUntil = nowMs + 3500L
            clearGait()
            return
        }

        val hasAcc = accuracyMeters.isFinite() && accuracyMeters >= 0.0
        val openSkyHighConfGnss = hasAcc && accuracyMeters <= 10.0 &&
            speedSdMps > 0.0 && speedSdMps <= 0.35
        val outdoorMovingGnss = hasAcc && accuracyMeters <= 8.0 &&
            speedMps >= 0.60 && speedSdMps <= 0.65 &&
            (displacementMeters == null || !displacementMeters.isFinite() || displacementMeters >= 0.60)
        val legacyOutdoorWalk = !hasAcc && speedMps >= 0.85 && speedSdMps <= 0.35

        if (openSkyHighConfGnss || outdoorMovingGnss || legacyOutdoorWalk) {
            if (enabled && speedMps in 0.85..2.6 && speedSdMps <= 0.45 &&
                confirmed && cadenceMs in 350.0..1000.0
            ) {
                val observedStride = speedMps * cadenceMs / 1000.0
                if (observedStride in MIN_STRIDE_METERS..MAX_STRIDE_METERS) {
                    strideMeters = strideMeters * 0.85 + observedStride * 0.15
                }
            }
            suppressedUntil = nowMs + 2200L
            clearGait()
        }
    }

    public fun onRotation(nowMs: Long, x: Double, y: Double, z: Double, w: Double) {
        if (!enabled || nowMs < 0L || nowMs < rotationMs) return
        val norm = x * x + y * y + z * z + w * w
        if (!norm.isFinite() || norm < 0.9 || norm > 1.1) {
            rotationMs = -1L
            clearGait()
            return
        }
        rotationMs = nowMs
        upX = 2.0 * (x * z - w * y) / norm
        upY = 2.0 * (y * z + w * x) / norm
        upZ = 1.0 - 2.0 * (x * x + y * y) / norm
    }

    public fun onLinear(nowMs: Long, x: Double, y: Double, z: Double) {
        if (!enabled || nowMs < 0L || nowMs <= linearMs) return
        if (nowMs <= suppressedUntil) {
            clearGait()
            return
        }
        val vertical = upX * x + upY * y + upZ * z
        if (rotationMs < 0L || nowMs < rotationMs || nowMs - rotationMs > MAX_SENSOR_GAP_MS ||
            !vertical.isFinite() || abs(vertical) > 25.0
        ) {
            clearGait()
            return
        }
        if (linearMs >= 0L && nowMs - linearMs > MAX_SENSOR_GAP_MS) {
            clearGait()
        }
        val dt = if (linearMs < 0L) 0L else nowMs - linearMs
        linearMs = nowMs

        val alpha = if (dt > 0L) 1.0 - exp(-dt / 40.0) else 1.0
        filtered += alpha * (vertical - filtered)
        val hf = abs(vertical - filtered)
        val lf = abs(filtered)
        if (times.isEmpty() || nowMs - times.last() >= 15L) {
            times.add(nowMs)
            verticalWave.add(filtered)
            if (times.size > 240) {
                times.subList(0, 16).clear()
                verticalWave.subList(0, 16).clear()
            }
        }
        val envAlpha = if (dt > 0L) 1.0 - exp(-dt / 300.0) else 0.1
        hfEnergy += envAlpha * (hf - hfEnergy)
        lfEnergy += envAlpha * (lf - lfEnergy)

        if (activeMs >= 0L && nowMs - activeMs > quietLimit()) {
            activeMs = -1L
        }
        if (activeMs >= 0L && lf > 0.6) {
            activeMs = nowMs
        }

        val horizSq = x * x + y * y + z * z - vertical * vertical
        if (lf < 0.6 && horizSq > 0.49) {
            horizontalMs = nowMs
        }
        if (filtered < -0.45) {
            aboveThreshold = false
        }
        if (aboveThreshold || filtered <= 0.7) return
        aboveThreshold = true

        if (hfEnergy > 0.95 * max(0.4, lfEnergy)) {
            matches = 0
            confirmed = false
            return
        }

        val first = lastRise < 0L
        val gap = (nowMs - lastRise).toDouble()
        val established = confirmed
        if (established && gap < 330.0) return
        lastRise = nowMs
        activeMs = nowMs

        val plausible = gap in 330.0..1100.0
        val tolerance = if (established) 0.4 else 0.3
        val regular = matches == 0 || abs(gap - cadenceMs) <= tolerance * cadenceMs
        if (!first && plausible && regular) {
            cadenceMs = if (matches == 0) gap else cadenceMs * 0.75 + gap * 0.25
            matches = min(4, matches + 1)
        } else if (established && matches >= 4 && gap <= 2.5 * cadenceMs) {
            matches = 3
        } else {
            matches = 0
        }
        confirmed = matches >= 3 && hasStepPattern(nowMs)
    }

    private fun hasStepPattern(nowMs: Long): Boolean {
        val start = nowMs - 3.0 * cadenceMs
        var first = times.size
        var sum = 0.0
        while (first > 0 && times[first - 1] >= start) {
            first--
            sum += verticalWave[first]
        }
        val count = times.size - first
        if (count < 12 || times[first] - start > 0.5 * cadenceMs) return false
        val mean = sum / count
        val frequency = 2.0 * PI / cadenceMs
        var energy = 0.0
        var sine = 0.0
        var cosine = 0.0
        for (i in first until times.size) {
            val v = verticalWave[i] - mean
            val phase = (nowMs - times[i]) * frequency
            energy += v * v
            sine += v * sin(phase)
            cosine += v * cos(phase)
        }
        val power = 2.0 * (sine * sine + cosine * cosine)
        return energy > 0.0 && power >= (if (confirmed) 0.03 else 0.12) * count * energy
    }

    public fun walkingSpeedMps(nowMs: Long): Double? {
        if (!enabled || !confirmed || matches < 3 || nowMs < linearMs || nowMs - linearMs > MAX_SENSOR_GAP_MS ||
            horizontalMs < 0L || nowMs - horizontalMs > 1100L ||
            activeMs < 0L || nowMs - activeMs > quietLimit() ||
            nowMs - lastRise > cadenceMs * 1.35 || cadenceMs <= 0.0
        ) {
            return null
        }
        if (hfEnergy > 0.95 * max(0.4, lfEnergy)) return null
        return strideMeters * 1000.0 / cadenceMs
    }

    private fun quietLimit(): Double = min(480.0, max(300.0, cadenceMs / 2.0))

    private companion object {
        private const val DEFAULT_STRIDE_METERS = 0.68
        private const val MIN_STRIDE_METERS = 0.52
        private const val MAX_STRIDE_METERS = 0.88
        private const val MAX_SENSOR_GAP_MS = 250L
    }
}
