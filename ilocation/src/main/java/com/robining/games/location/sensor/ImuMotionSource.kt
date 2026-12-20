package com.robining.games.location.sensor

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.SystemClock
import androidx.core.content.ContextCompat
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.sqrt

/** Optional diagnostic trace sink injected into motion sensor sources. */
public fun interface MotionTracer {
    public fun trace(tag: String, message: () -> String)

    public companion object {
        public val NONE: MotionTracer = MotionTracer { _, _ -> }
    }
}

/**
 * Converts acquisition-timestamped Android motion sensors into signed acceleration along travel
 * direction and cadence inputs suitable for downstream speed fusion.
 *
 * `STEP_DETECTOR` supplies individual steps; `STEP_COUNTER` acts as a batch-only fallback.
 * Unavailable absolute orientation disables acceleration projection without affecting GNSS/cadence.
 */
public class ImuMotionSource(
    context: Context,
    private val listener: Listener,
    private val tracer: MotionTracer = MotionTracer.NONE,
) {
    public interface Listener {
        public fun onMotion(
            elapsedRealtimeNanos: Long,
            accelerationAlongMotion: Double?,
            horizontalMagnitude: Double?,
        )

        public fun onStep(elapsedRealtimeNanos: Long)

        public fun onStepBatch(count: Int, startNanos: Long, endNanos: Long)

        public fun onRotationVector(elapsedRealtimeNanos: Long, x: Float, y: Float, z: Float, w: Float) {}

        public fun onLinearAcceleration(elapsedRealtimeNanos: Long, x: Float, y: Float, z: Float) {}
    }

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val appContext = context.applicationContext

    private var linearAcceleration: Sensor? = null
    private var rawAcceleration: Sensor? = null
    private var rotationVector: Sensor? = null
    private var stepDetector: Sensor? = null
    private var stepCounter: Sensor? = null
    private var running = false

    private val rotationMatrix = FloatArray(9)
    private var hasRotation = false
    private var rotationTimestampNanos = 0L
    private var rotationReliable = true
    private var lastMotionNanos = 0L
    private var lastDetectorNanos = 0L
    private var lastProjectionTraceNanos = 0L
    private var lastProjectionTraceReason: String? = null

    private val gravity = FloatArray(3)
    private var gravityInitialized = false

    private val directionLock = Any()
    private var travelDirectionRadians: Double? = null
    private var travelDirectionNanos = 0L
    private var provisionalDirectionRadians: Double? = null
    private var provisionalDirectionNanos = 0L
    private var emaEast = 0.0
    private var emaNorth = 0.0
    private val counterBatches = StepCounterBatches(tracer)

    private val motionListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            when (event.sensor.type) {
                Sensor.TYPE_LINEAR_ACCELERATION -> emitMotion(event, linear = true)
                Sensor.TYPE_ACCELEROMETER -> emitMotion(event, linear = false)
                Sensor.TYPE_ROTATION_VECTOR, Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR -> updateRotation(event)
                Sensor.TYPE_STEP_DETECTOR -> emitDetectedStep(event)
                Sensor.TYPE_STEP_COUNTER -> emitStepBatch(event)
            }
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
            tracer.trace("SENSOR-ACCURACY") {
                "type=${sensor?.type} accuracy=$accuracy rotation=${sensor == rotationVector}"
            }
            if (sensor == rotationVector) {
                rotationReliable = accuracy != SensorManager.SENSOR_STATUS_UNRELIABLE
                if (!rotationReliable) hasRotation = false
            }
        }
    }

    public val hasAccelerationSource: Boolean
        get() = linearAcceleration != null || rawAcceleration != null

    public val hasStepSource: Boolean
        get() = stepDetector != null || stepCounter != null

    public fun start() {
        if (running) return
        val manager = sensorManager ?: return
        fun register(type: Int, rate: Int): Sensor? {
            val sensor = manager.getDefaultSensor(type) ?: return null
            return sensor.takeIf {
                runCatching { manager.registerListener(motionListener, it, rate) }.getOrDefault(false)
            }
        }
        val rate = SensorManager.SENSOR_DELAY_GAME
        linearAcceleration = register(Sensor.TYPE_LINEAR_ACCELERATION, rate)
        rawAcceleration = if (linearAcceleration == null) register(Sensor.TYPE_ACCELEROMETER, rate) else null
        rotationVector = register(Sensor.TYPE_ROTATION_VECTOR, rate)
            ?: register(Sensor.TYPE_GEOMAGNETIC_ROTATION_VECTOR, rate)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
            ContextCompat.checkSelfPermission(appContext, Manifest.permission.ACTIVITY_RECOGNITION) ==
            PackageManager.PERMISSION_GRANTED
        ) {
            stepDetector = register(Sensor.TYPE_STEP_DETECTOR, SensorManager.SENSOR_DELAY_NORMAL)
            stepCounter = if (stepDetector == null) {
                register(Sensor.TYPE_STEP_COUNTER, SensorManager.SENSOR_DELAY_NORMAL)
            } else null
        }
        running = true
        traceState("start")
    }

    public fun traceState(reason: String) {
        tracer.trace("SENSORS") {
            fun describe(sensor: Sensor?): String = sensor?.let { "${it.type}:${it.name}:${it.vendor}" } ?: "none"
            val stepPermission = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
                ContextCompat.checkSelfPermission(appContext, Manifest.permission.ACTIVITY_RECOGNITION) ==
                PackageManager.PERMISSION_GRANTED
            "reason=$reason running=$running stepPermission=$stepPermission " +
                "linear=[${describe(linearAcceleration)}] raw=[${describe(rawAcceleration)}] " +
                "rotation=[${describe(rotationVector)}] detector=[${describe(stepDetector)}] " +
                "counter=[${describe(stepCounter)}] lastDetectorNs=$lastDetectorNanos"
        }
    }

    public fun stop() {
        if (!running) return
        traceState("stop")
        sensorManager?.unregisterListener(motionListener)
        running = false
        hasRotation = false
        gravityInitialized = false
        rotationTimestampNanos = 0L
        rotationReliable = true
        lastMotionNanos = 0L
        lastDetectorNanos = 0L
        lastProjectionTraceNanos = 0L
        lastProjectionTraceReason = null
        synchronized(directionLock) {
            travelDirectionRadians = null
            travelDirectionNanos = 0L
            provisionalDirectionRadians = null
            provisionalDirectionNanos = 0L
            emaEast = 0.0
            emaNorth = 0.0
        }
        counterBatches.reset()
        stepDetector = null
        stepCounter = null
        linearAcceleration = null
        rawAcceleration = null
        rotationVector = null
    }

    /** Updates true-north travel direction (radians clockwise from north), adjusted by optional magnetic declination. */
    public fun updateTravelDirection(
        radians: Double?,
        elapsedRealtimeNanos: Long = SystemClock.elapsedRealtimeNanos(),
        magneticDeclinationRadians: Double = 0.0,
    ) {
        if (radians == null || !radians.isFinite() || !magneticDeclinationRadians.isFinite()) return
        synchronized(directionLock) {
            if (elapsedRealtimeNanos < travelDirectionNanos) return
            travelDirectionRadians = radians - magneticDeclinationRadians
            travelDirectionNanos = elapsedRealtimeNanos
            provisionalDirectionRadians = null
            provisionalDirectionNanos = 0L
            emaEast = 0.0
            emaNorth = 0.0
        }
    }

    /** Clears cached travel and provisional directions (e.g. on GNSS loss). */
    public fun resetDirection() {
        synchronized(directionLock) {
            travelDirectionRadians = null
            travelDirectionNanos = 0L
            provisionalDirectionRadians = null
            provisionalDirectionNanos = 0L
            emaEast = 0.0
            emaNorth = 0.0
        }
    }

    private fun updateRotation(event: SensorEvent) {
        if (event.values.size < 3 || !rotationReliable || event.timestamp <= rotationTimestampNanos ||
            event.values.any { !it.isFinite() }
        ) return
        val ok = runCatching { SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values) }.isSuccess
        hasRotation = ok
        rotationTimestampNanos = event.timestamp
        if (ok) {
            val x = event.values[0]
            val y = event.values[1]
            val z = event.values[2]
            val w = if (event.values.size >= 4 && event.values[3].isFinite()) {
                event.values[3]
            } else {
                sqrt(max(0f, 1f - x * x - y * y - z * z))
            }
            listener.onRotationVector(event.timestamp, x, y, z, w)
        }
    }

    private fun emitMotion(event: SensorEvent, linear: Boolean) {
        if (event.values.size < 3 || event.timestamp <= lastMotionNanos) return
        lastMotionNanos = event.timestamp
        val ax = event.values[0]
        val ay = event.values[1]
        val az = event.values[2]
        if (!ax.isFinite() || !ay.isFinite() || !az.isFinite()) return

        val linearX: Float
        val linearY: Float
        val linearZ: Float
        if (linear) {
            linearX = ax
            linearY = ay
            linearZ = az
        } else {
            if (!gravityInitialized) {
                gravity[0] = ax
                gravity[1] = ay
                gravity[2] = az
                gravityInitialized = true
                return
            }
            gravity[0] = GRAVITY_SMOOTHING * gravity[0] + (1f - GRAVITY_SMOOTHING) * ax
            gravity[1] = GRAVITY_SMOOTHING * gravity[1] + (1f - GRAVITY_SMOOTHING) * ay
            gravity[2] = GRAVITY_SMOOTHING * gravity[2] + (1f - GRAVITY_SMOOTHING) * az
            linearX = ax - gravity[0]
            linearY = ay - gravity[1]
            linearZ = az - gravity[2]
        }

        listener.onLinearAcceleration(event.timestamp, linearX, linearY, linearZ)
        val projection = projectAlongMotion(linearX, linearY, linearZ, event.timestamp)
        if (projection.reason != lastProjectionTraceReason ||
            event.timestamp - lastProjectionTraceNanos >= 1_000_000_000L
        ) {
            lastProjectionTraceNanos = event.timestamp
            lastProjectionTraceReason = projection.reason
            tracer.trace("PROJECTION") {
                "sampleNs=${event.timestamp} reason=${projection.reason} along=${projection.along} mag=${projection.magnitude}"
            }
        }
        listener.onMotion(event.timestamp, projection.along, projection.magnitude)
    }

    private data class Projection(val along: Double?, val magnitude: Double?, val reason: String)

    private fun projectAlongMotion(x: Float, y: Float, z: Float, sampleNanos: Long): Projection {
        if (!hasRotation) return Projection(null, null, "rotation_unavailable")
        val fresh = sampleNanos - rotationTimestampNanos in -50_000_000L..ROTATION_STALE_NANOS
        if (!fresh) return Projection(null, null, "rotation_not_current")

        val east = rotationMatrix[0] * x + rotationMatrix[1] * y + rotationMatrix[2] * z
        val north = rotationMatrix[3] * x + rotationMatrix[4] * y + rotationMatrix[5] * z
        if (!east.isFinite() || !north.isFinite()) return Projection(null, null, "invalid_rotation")

        val magnitude = hypot(east.toDouble(), north.toDouble())
        if (magnitude > MAX_PLAUSIBLE_ACCELERATION) return Projection(null, null, "implausible_acceleration")

        val (direction, reason) = synchronized(directionLock) {
            if (travelDirectionRadians != null && sampleNanos - travelDirectionNanos !in 0L..DIRECTION_STALE_NANOS) {
                travelDirectionRadians = null
                travelDirectionNanos = 0L
            }
            val travelDir = travelDirectionRadians
            if (travelDir != null) {
                travelDir to "travel_direction"
            } else {
                if (provisionalDirectionRadians != null &&
                    sampleNanos - provisionalDirectionNanos !in 0L..PROVISIONAL_DIRECTION_NANOS
                ) {
                    provisionalDirectionRadians = null
                    provisionalDirectionNanos = 0L
                    emaEast = 0.0
                    emaNorth = 0.0
                }
                if (provisionalDirectionRadians == null) {
                    inferredDirection(east, north)?.let {
                        provisionalDirectionRadians = it
                        provisionalDirectionNanos = sampleNanos
                    }
                }
                val active = provisionalDirectionRadians
                active to if (active != null) "provisional_direction" else "no_direction"
            }
        }
        if (direction == null) return Projection(null, magnitude, reason)
        val along = east * sin(direction) + north * cos(direction)
        return Projection(along, magnitude, reason)
    }

    private fun inferredDirection(east: Float, north: Float): Double? {
        emaEast += ACCELERATION_DIRECTION_SMOOTHING * (east - emaEast)
        emaNorth += ACCELERATION_DIRECTION_SMOOTHING * (north - emaNorth)
        if (hypot(emaEast, emaNorth) < MIN_INFERRED_ACCELERATION) return null
        return atan2(emaEast, emaNorth)
    }

    private fun emitDetectedStep(event: SensorEvent) {
        val rejection = when {
            event.timestamp <= lastDetectorNanos -> "non_increasing_time"
            event.values.firstOrNull() != 1f -> "invalid_value"
            else -> null
        }
        tracer.trace("STEP-RAW") {
            "kind=detector sampleNs=${event.timestamp} value=${event.values.firstOrNull()} " +
                "decision=${if (rejection == null) "forwarded" else "rejected"} reason=${rejection ?: "valid_event"}"
        }
        if (rejection != null) return
        lastDetectorNanos = event.timestamp
        listener.onStep(event.timestamp)
    }

    private fun emitStepBatch(event: SensorEvent) {
        val total = event.values.firstOrNull() ?: return
        counterBatches.add(total, event.timestamp)?.let {
            listener.onStepBatch(it.count, it.startNanos, it.endNanos)
        }
    }

    private companion object {
        const val GRAVITY_SMOOTHING = 0.9f
        const val MAX_PLAUSIBLE_ACCELERATION = 25.0
        const val ROTATION_STALE_NANOS = 2_000_000_000L
        const val DIRECTION_STALE_NANOS = 5_000_000_000L
        const val PROVISIONAL_DIRECTION_NANOS = 2_000_000_000L
        const val ACCELERATION_DIRECTION_SMOOTHING = 0.13
        const val MIN_INFERRED_ACCELERATION = 0.55
    }
}

/** Preserves hardware `TYPE_STEP_COUNTER` batch provenance without inventing per-step timestamps. */
public class StepCounterBatches(
    private val tracer: MotionTracer = MotionTracer.NONE,
) {
    public data class Batch(
        public val count: Int,
        public val startNanos: Long,
        public val endNanos: Long,
    )

    private var previousCount: Long? = null
    private var previousNanos = 0L

    public fun reset() {
        previousCount = null
        previousNanos = 0L
    }

    public fun add(total: Float, timestampNanos: Long): Batch? {
        if (!total.isFinite() || total < 0f || timestampNanos <= previousNanos) {
            trace(total, timestampNanos, if (!total.isFinite() || total < 0f) "invalid_count" else "non_increasing_time")
            return null
        }
        val count = total.toLong()
        val before = previousCount
        if (before == count) {
            trace(total, timestampNanos, "unchanged_count")
            return null
        }
        val start = previousNanos
        trace(
            total,
            timestampNanos,
            when {
                before == null -> "baseline"
                count - before < 1 -> "counter_reset"
                count - before > 64 -> "oversized_batch"
                else -> "forwarded"
            },
        )
        previousCount = count
        previousNanos = timestampNanos
        if (before == null) return null
        val delta = count - before
        if (delta !in 1L..64L) return null
        return Batch(delta.toInt(), start, timestampNanos)
    }

    private fun trace(total: Float, time: Long, reason: String) {
        tracer.trace("STEP-COUNTER") {
            "sampleNs=$time total=$total previousCount=$previousCount startNs=$previousNanos reason=$reason"
        }
    }
}
