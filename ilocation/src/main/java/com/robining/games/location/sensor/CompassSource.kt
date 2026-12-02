package com.robining.games.location.sensor

import android.content.Context
import android.hardware.GeomagneticField
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.Looper
import kotlin.math.abs
import kotlin.math.atan2

/** Snapshot emitted by [CompassSource] with both magnetic and true-north-adjusted heading. */
public data class CompassReading(
    /** Resolved heading in degrees `[0, 360)` respecting [isTrueNorth]. */
    public val headingDegrees: Float,
    /** Smoothed magnetic heading in degrees `[0, 360)`. */
    public val magneticHeadingDegrees: Float,
    /** Geomagnetic declination in degrees, or `null` before location is supplied. */
    public val declinationDegrees: Float?,
    /** Whether true-north mode is active. */
    public val isTrueNorth: Boolean,
    /** `false` when true-north mode is requested before declination is available. */
    public val available: Boolean,
)

/**
 * Shared device compass wrapper aligned with HarmonyOS `@miaozhi/ilocation` `CompassSource`:
 * - Prefers `TYPE_ROTATION_VECTOR` -> `TYPE_GEOMAGNETIC_ROTATION_VECTOR` ->
 *   `TYPE_ACCELEROMETER` + `TYPE_MAGNETIC_FIELD` -> legacy `TYPE_ORIENTATION`.
 * - Uses standard `SensorManager.getOrientation()[0]` across normal handheld tilts (0°–84°)
 *   so sideways roll does not bias heading, falling back to `-Z`/`+Z` only near vertical (>84°).
 * - Applies shortest-arc circular EMA smoothing, deadband suppression, and optional geomagnetic
 *   declination for true-north readouts.
 */
public class CompassSource(
    context: Context,
    private val listener: Listener,
    private val samplingPeriodUs: Int = 16_667,
    private val smoothingAlpha: Float = 0.35f,
    private val deadbandDegrees: Float = 0.1f,
) {
    public fun interface Listener {
        public fun onReading(reading: CompassReading)
    }

    private val sensorManager: SensorManager? =
        context.applicationContext.getSystemService(SensorManager::class.java)
    private val mainHandler = Handler(Looper.getMainLooper())

    private val rotationMatrix = FloatArray(9)
    private val orientationAngles = FloatArray(3)
    private val gravity = FloatArray(3)
    private val geomagnetic = FloatArray(3)
    private var hasGravity = false
    private var hasGeomagnetic = false

    private var started = false
    private var hasHeading = false
    private var smoothedMagnetic = 0f
    private var declinationDegrees: Float? = null
    private var trueNorthEnabled = false

    private val sensorListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            when (event.sensor.type) {
                Sensor.TYPE_ROTATION_VECTOR,
                Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR,
                -> {
                    if (event.values.size < 3 || event.values.any { !it.isFinite() }) return
                    val ok = runCatching {
                        SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
                    }.isSuccess
                    if (!ok) return
                    emitFromRotationMatrix(rotationMatrix)
                }

                Sensor.TYPE_ACCELEROMETER -> {
                    if (event.values.size < 3 || event.values.any { !it.isFinite() }) return
                    System.arraycopy(event.values, 0, gravity, 0, 3)
                    hasGravity = true
                    if (hasGeomagnetic && SensorManager.getRotationMatrix(rotationMatrix, null, gravity, geomagnetic)) {
                        emitFromRotationMatrix(rotationMatrix)
                    }
                }

                Sensor.TYPE_MAGNETIC_FIELD -> {
                    if (event.values.size < 3 || event.values.any { !it.isFinite() }) return
                    System.arraycopy(event.values, 0, geomagnetic, 0, 3)
                    hasGeomagnetic = true
                    if (hasGravity && SensorManager.getRotationMatrix(rotationMatrix, null, gravity, geomagnetic)) {
                        emitFromRotationMatrix(rotationMatrix)
                    }
                }

                @Suppress("DEPRECATION")
                Sensor.TYPE_ORIENTATION -> {
                    val raw = event.values.firstOrNull() ?: return
                    if (!raw.isFinite()) return
                    publishMagneticHeading(normalizeDegrees(raw))
                }
            }
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    public val isAvailable: Boolean
        get() {
            val mgr = sensorManager ?: return false
            @Suppress("DEPRECATION")
            return mgr.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) != null ||
                mgr.getDefaultSensor(Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR) != null ||
                (mgr.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) != null &&
                    mgr.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD) != null) ||
                mgr.getDefaultSensor(Sensor.TYPE_ORIENTATION) != null
        }

    public fun setTrueNorth(enabled: Boolean) {
        if (trueNorthEnabled == enabled) return
        trueNorthEnabled = enabled
        latestReading()?.let(listener::onReading)
    }

    /** Updates local geomagnetic declination from a WGS-84 coordinate. */
    public fun updateLocation(
        latitude: Double,
        longitude: Double,
        altitudeMeters: Double = 0.0,
        timestampMillis: Long = System.currentTimeMillis(),
    ) {
        if (!latitude.isFinite() || !longitude.isFinite() ||
            latitude !in -90.0..90.0 || longitude !in -180.0..180.0
        ) return
        val alt = if (altitudeMeters.isFinite()) altitudeMeters.toFloat() else 0f
        val decl = GeomagneticField(latitude.toFloat(), longitude.toFloat(), alt, timestampMillis).declination
        if (decl.isFinite()) {
            declinationDegrees = decl
            if (trueNorthEnabled) latestReading()?.let(listener::onReading)
        }
    }

    public fun latestReading(): CompassReading? {
        if (!hasHeading) return null
        val decl = declinationDegrees
        if (trueNorthEnabled) {
            if (decl == null) {
                return CompassReading(
                    headingDegrees = 0f,
                    magneticHeadingDegrees = smoothedMagnetic,
                    declinationDegrees = null,
                    isTrueNorth = true,
                    available = false,
                )
            }
            return CompassReading(
                headingDegrees = normalizeDegrees(smoothedMagnetic + decl),
                magneticHeadingDegrees = smoothedMagnetic,
                declinationDegrees = decl,
                isTrueNorth = true,
                available = true,
            )
        }
        return CompassReading(
            headingDegrees = smoothedMagnetic,
            magneticHeadingDegrees = smoothedMagnetic,
            declinationDegrees = decl,
            isTrueNorth = false,
            available = true,
        )
    }

    /** Registers the best available orientation sensor. Returns `true` if started. */
    public fun start(): Boolean {
        if (started) return true
        val mgr = sensorManager ?: return false
        val primary = mgr.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
            ?: mgr.getDefaultSensor(Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR)
        if (primary != null) {
            started = runCatching {
                mgr.registerListener(sensorListener, primary, samplingPeriodUs, mainHandler)
            }.getOrDefault(false)
            return started
        }
        val accel = mgr.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        val mag = mgr.getDefaultSensor(Sensor.TYPE_MAGNETIC_FIELD)
        if (accel != null && mag != null) {
            val okA = runCatching { mgr.registerListener(sensorListener, accel, samplingPeriodUs, mainHandler) }.getOrDefault(false)
            val okM = runCatching { mgr.registerListener(sensorListener, mag, samplingPeriodUs, mainHandler) }.getOrDefault(false)
            started = okA && okM
            if (!started) mgr.unregisterListener(sensorListener)
            return started
        }
        @Suppress("DEPRECATION")
        val legacy = mgr.getDefaultSensor(Sensor.TYPE_ORIENTATION) ?: return false
        started = runCatching {
            mgr.registerListener(sensorListener, legacy, samplingPeriodUs, mainHandler)
        }.getOrDefault(false)
        return started
    }

    public fun stop() {
        if (!started) return
        sensorManager?.unregisterListener(sensorListener)
        started = false
        hasHeading = false
        hasGravity = false
        hasGeomagnetic = false
    }

    private fun emitFromRotationMatrix(matrix: FloatArray) {
        // 设备 +X 轴（屏幕右边）在世界 (East, North) 平面的投影为 (matrix[0], matrix[3])，
        // 逆时针旋转 90° 即前向水平向量 (-matrix[3], matrix[0])：
        // 平放(0°)、倾斜(45°)、竖直(90°)乃至略微仰过 90° 全程连续无万向节锁，
        // 彻底避免 orientationAngles[0] 在竖持稍带手腕歪斜时暴跳 60°~180° 的问题。
        val xHorizSq = matrix[0] * matrix[0] + matrix[3] * matrix[3]
        val azimuthRad = if (xHorizSq >= 0.01f) {
            atan2((-matrix[3]).toDouble(), matrix[0].toDouble())
        } else {
            SensorManager.getOrientation(matrix, orientationAngles)
            orientationAngles[0].toDouble()
        }
        val degrees = Math.toDegrees(azimuthRad).toFloat()
        if (!degrees.isFinite()) return
        publishMagneticHeading(normalizeDegrees(degrees))
    }

    private fun publishMagneticHeading(azimuthDeg: Float) {
        if (!hasHeading) {
            hasHeading = true
            smoothedMagnetic = azimuthDeg
        } else {
            val delta = shortestAngleDelta(smoothedMagnetic, azimuthDeg)
            if (abs(delta) > deadbandDegrees) {
                smoothedMagnetic = normalizeDegrees(smoothedMagnetic + delta * smoothingAlpha)
            }
        }
        latestReading()?.let(listener::onReading)
    }

    public companion object {
        public fun normalizeDegrees(degrees: Float): Float = ((degrees % 360f) + 360f) % 360f

        public fun shortestAngleDelta(fromDegrees: Float, toDegrees: Float): Float =
            ((toDegrees - fromDegrees + 540f) % 360f + 360f) % 360f - 180f
    }
}
