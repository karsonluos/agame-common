package com.robining.games.location.sensor

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.Looper
import com.robining.games.location.policy.AltitudeFusionFilter

/**
 * Hardware barometer (`Sensor.TYPE_PRESSURE`) wrapper for smooth relative altitude
 * calibration and live atmospheric pressure readouts.
 */
public class BarometerSource(
    context: Context,
    private val listener: Listener,
    private val samplingPeriodUs: Int = SensorManager.SENSOR_DELAY_UI,
) {
    public fun interface Listener {
        public fun onPressure(
            pressureHpa: Float,
            pressureKpa: Float,
            standardAltitudeMeters: Double,
        )
    }

    private val sensorManager: SensorManager? =
        context.applicationContext.getSystemService(SensorManager::class.java)
    private val mainHandler = Handler(Looper.getMainLooper())
    private var started = false

    private val sensorListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            if (event.sensor.type != Sensor.TYPE_PRESSURE) return
            val hpa = event.values.firstOrNull() ?: return
            if (!hpa.isFinite() || hpa <= 0f) return
            listener.onPressure(
                pressureHpa = hpa,
                pressureKpa = hpa * 0.1f,
                standardAltitudeMeters = AltitudeFusionFilter.standardAtmosphereAltitudeMeters(hpa.toDouble()),
            )
        }

        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    public val isAvailable: Boolean
        get() = sensorManager?.getDefaultSensor(Sensor.TYPE_PRESSURE) != null

    /** Returns true when a hardware pressure sensor was registered. */
    public fun start(): Boolean {
        if (started) return true
        val manager = sensorManager ?: return false
        val sensor = manager.getDefaultSensor(Sensor.TYPE_PRESSURE) ?: return false
        started = runCatching {
            manager.registerListener(sensorListener, sensor, samplingPeriodUs, mainHandler)
        }.getOrDefault(false)
        return started
    }

    public fun stop() {
        if (!started) return
        sensorManager?.unregisterListener(sensorListener)
        started = false
    }
}
