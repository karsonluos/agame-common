package com.robining.games.location.sensor

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.core.content.ContextCompat

/**
 * 计步器采样快照。
 *
 * @property rawSteps 系统开机以来的累计步数原值
 * @property deltaSteps 本次回调相比上次的步数增量（>= 0）
 * @property cadenceStepsPerSec 平滑后的实时步频（steps/s，停步超时后归零）
 * @property eventNanos 传感器事件单调时间戳（纳秒）
 */
public data class PedometerSample(
    val rawSteps: Long,
    val deltaSteps: Int,
    val cadenceStepsPerSec: Double,
    val eventNanos: Long,
)

/**
 * 按需订阅（引用计数）的硬件计步与实时步频数据源（`Sensor.TYPE_STEP_COUNTER`）。
 *
 * - 零订阅时不注册系统传感器，省电且不提前触发运动权限采集
 * - 多订阅者（如后台轨迹录制服务 + 前台计步工具页）共享同一个硬件监听，最后一个订阅者退订后自动注销
 * - 内置 0.2s ~ 15s 批量回调窗口、EMA 步频平滑及 8s 无步数自动归零
 */
public class PedometerSource(
    context: Context,
    private val samplingPeriodUs: Int = SensorManager.SENSOR_DELAY_NORMAL,
) {
    public fun interface Listener {
        public fun onSample(sample: PedometerSample)
    }

    private val appContext: Context = context.applicationContext
    private val sensorManager: SensorManager? =
        appContext.getSystemService(SensorManager::class.java)
    private val mainHandler = Handler(Looper.getMainLooper())
    private val subscribers = LinkedHashMap<String, Listener>()

    private var started = false
    private var lastRawSteps: Long = -1L
    private var lastStepEventNanos: Long = 0L
    private var sessionStartNanos: Long = SystemClock.elapsedRealtimeNanos()
    private var smoothedCadence: Double = 0.0

    private val idleDecayRunnable = object : Runnable {
        override fun run() {
            if (!started) return
            val nowNanos = SystemClock.elapsedRealtimeNanos()
            if (smoothedCadence > 0.0 && lastStepEventNanos > 0L &&
                (nowNanos - lastStepEventNanos) > IDLE_DECAY_NANOS
            ) {
                smoothedCadence = 0.0
                val sample = PedometerSample(
                    rawSteps = lastRawSteps.coerceAtLeast(0L),
                    deltaSteps = 0,
                    cadenceStepsPerSec = 0.0,
                    eventNanos = nowNanos,
                )
                dispatch(sample)
            }
            mainHandler.postDelayed(this, IDLE_CHECK_INTERVAL_MS)
        }
    }

    private val sensorListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            if (event.sensor.type != Sensor.TYPE_STEP_COUNTER) return
            val rawFloat = event.values.firstOrNull() ?: return
            if (!rawFloat.isFinite() || rawFloat < 0f) return
            val raw = rawFloat.toLong()
            val eventNanos = event.timestamp
            if (eventNanos < sessionStartNanos || eventNanos <= lastStepEventNanos) return

            val prevRaw = lastRawSteps
            val prevNanos = lastStepEventNanos
            lastRawSteps = raw
            lastStepEventNanos = eventNanos

            val delta = if (prevRaw < 0L || raw < prevRaw) 0 else (raw - prevRaw).toInt()
            if (delta > 0 && prevNanos > 0L) {
                val dtSec = (eventNanos - prevNanos) / 1_000_000_000.0
                if (dtSec in MIN_DT_SEC..MAX_DT_SEC) {
                    val inst = (delta / dtSec).coerceIn(0.0, MAX_CADENCE_STEPS_PER_SEC)
                    smoothedCadence = if (smoothedCadence > 0.0) {
                        smoothedCadence * 0.7 + inst * 0.3
                    } else {
                        inst
                    }
                }
            }

            dispatch(
                PedometerSample(
                    rawSteps = raw,
                    deltaSteps = delta,
                    cadenceStepsPerSec = smoothedCadence,
                    eventNanos = eventNanos,
                ),
            )
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    public val isAvailable: Boolean
        get() = sensorManager?.getDefaultSensor(Sensor.TYPE_STEP_COUNTER) != null

    public val isRunning: Boolean
        get() = started

    public val subscriberCount: Int
        get() = synchronized(subscribers) { subscribers.size }

    public val currentCadenceStepsPerSec: Double
        get() = smoothedCadence

    /**
     * 按 owner 名称订阅计步与步频；首个订阅者进入时自动注册硬件传感器。
     * 若缺少 `ACTIVITY_RECOGNITION` 权限或无硬件传感器，返回 false。
     */
    public fun subscribe(owner: String, listener: Listener): Boolean {
        synchronized(subscribers) {
            subscribers[owner] = listener
        }
        return ensureStarted()
    }

    /** 退订指定 owner；当最后一个订阅者退订后自动注销传感器并清空会话基线。 */
    public fun unsubscribe(owner: String) {
        val empty = synchronized(subscribers) {
            subscribers.remove(owner)
            subscribers.isEmpty()
        }
        if (empty) {
            stopInternal()
        }
    }

    /** 重置累计基线与步频（例如轨迹暂停/恢复、新会话开始）。 */
    public fun resetSession() {
        lastRawSteps = -1L
        lastStepEventNanos = 0L
        sessionStartNanos = SystemClock.elapsedRealtimeNanos()
        smoothedCadence = 0.0
    }

    private fun hasMotionPermission(): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.Q ||
            ContextCompat.checkSelfPermission(
                appContext,
                Manifest.permission.ACTIVITY_RECOGNITION,
            ) == PackageManager.PERMISSION_GRANTED

    private fun ensureStarted(): Boolean {
        if (started) return true
        if (!hasMotionPermission()) return false
        val manager = sensorManager ?: return false
        val sensor = manager.getDefaultSensor(Sensor.TYPE_STEP_COUNTER) ?: return false
        resetSession()
        started = runCatching {
            manager.registerListener(sensorListener, sensor, samplingPeriodUs, mainHandler)
        }.getOrDefault(false)
        if (started) {
            mainHandler.removeCallbacks(idleDecayRunnable)
            mainHandler.postDelayed(idleDecayRunnable, IDLE_CHECK_INTERVAL_MS)
        }
        return started
    }

    private fun stopInternal() {
        mainHandler.removeCallbacks(idleDecayRunnable)
        if (started) {
            sensorManager?.unregisterListener(sensorListener)
            started = false
        }
        resetSession()
    }

    private fun dispatch(sample: PedometerSample) {
        val snapshot = synchronized(subscribers) { subscribers.values.toList() }
        for (listener in snapshot) {
            listener.onSample(sample)
        }
    }

    public companion object {
        private const val MIN_DT_SEC = 0.2
        private const val MAX_DT_SEC = 15.0
        private const val MAX_CADENCE_STEPS_PER_SEC = 6.0
        private const val IDLE_DECAY_NANOS = 8_000_000_000L
        private const val IDLE_CHECK_INTERVAL_MS = 2_000L

        @Volatile
        private var sharedInstance: PedometerSource? = null

        public fun getInstance(context: Context): PedometerSource =
            sharedInstance ?: synchronized(this) {
                sharedInstance ?: PedometerSource(context.applicationContext).also { sharedInstance = it }
            }
    }
}
