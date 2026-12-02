package com.robining.games.location.policy

import kotlin.math.pow

/**
 * Pure-Kotlin altitude fusion filter shared across all [com.robining.games.location.api.LocationProvider]
 * implementations:
 * - When barometric pressure is available, computes standard-atmosphere altitude and slowly
 *   calibrates its baseline against GNSS altitude via EMA to eliminate weather drift while
 *   preserving smooth vertical resolution.
 * - When no barometer is available, applies EMA smoothing and a vertical rate clamp to raw
 *   GNSS altitude, re-anchoring after long outages.
 */
public class AltitudeFusionFilter(
    private val gpsCalibrationFactor: Double = DEFAULT_GPS_CALIBRATION_FACTOR,
    private val gpsEmaAlpha: Double = DEFAULT_GPS_EMA_ALPHA,
    private val maxAltitudeRateMetersPerSecond: Double = DEFAULT_MAX_ALTITUDE_RATE_METERS_PER_SECOND,
    private val reanchorAfterMillis: Long = DEFAULT_REANCHOR_AFTER_MILLIS,
) {
    private var baroStandardAltitudeMeters: Double? = null
    private var gpsCalibrationOffsetMeters: Double? = null
    private var latestHardwarePressureKpa: Float? = null
    private var smoothedGpsAltitudeMeters: Double? = null
    private var lastGpsAltitudeTimestampMillis: Long = 0L

    /** Records a new hardware barometer reading in hPa (millibars). */
    @Synchronized
    public fun onBarometerPressure(pressureHpa: Float) {
        if (!pressureHpa.isFinite() || pressureHpa <= 0f) return
        latestHardwarePressureKpa = pressureHpa * 0.1f
        baroStandardAltitudeMeters = standardAtmosphereAltitudeMeters(pressureHpa.toDouble())
    }

    /**
     * Resolves smoothed altitude (meters) for an incoming GNSS altitude reading.
     * Returns `null` when neither calibrated barometer nor valid GNSS altitude is available.
     */
    @Synchronized
    public fun resolveAltitude(
        rawGpsAltitudeMeters: Double?,
        timestampMillis: Long,
    ): Double? {
        val validGps = rawGpsAltitudeMeters?.takeIf { it.isFinite() }
        val baro = baroStandardAltitudeMeters
        if (baro != null) {
            if (validGps != null) {
                val offset = validGps - baro
                gpsCalibrationOffsetMeters = gpsCalibrationOffsetMeters?.let { prev ->
                    prev + (offset - prev) * gpsCalibrationFactor
                } ?: offset
            }
            val calibratedOffset = gpsCalibrationOffsetMeters
            return if (calibratedOffset != null) baro + calibratedOffset else validGps
        }
        return smoothGpsAltitude(validGps, timestampMillis)
    }

    /**
     * Returns hardware pressure in kPa when available, or estimates it from [altitudeMeters]
     * using the International Standard Atmosphere model.
     */
    @Synchronized
    public fun resolvePressureKpa(altitudeMeters: Double?): Float? {
        latestHardwarePressureKpa?.let { if (it > 0f) return it }
        val alt = altitudeMeters?.takeIf { it.isFinite() } ?: return null
        return estimatePressureKpa(alt)
    }

    @Synchronized
    public fun reset() {
        baroStandardAltitudeMeters = null
        gpsCalibrationOffsetMeters = null
        latestHardwarePressureKpa = null
        smoothedGpsAltitudeMeters = null
        lastGpsAltitudeTimestampMillis = 0L
    }

    private fun smoothGpsAltitude(rawAltitude: Double?, timestampMillis: Long): Double? {
        rawAltitude ?: return null
        val previous = smoothedGpsAltitudeMeters
        if (previous == null ||
            lastGpsAltitudeTimestampMillis <= 0L ||
            timestampMillis - lastGpsAltitudeTimestampMillis > reanchorAfterMillis ||
            timestampMillis <= lastGpsAltitudeTimestampMillis
        ) {
            smoothedGpsAltitudeMeters = rawAltitude
        } else {
            val dtSeconds = (timestampMillis - lastGpsAltitudeTimestampMillis).coerceAtLeast(1L) / 1_000.0
            val target = previous + (rawAltitude - previous) * gpsEmaAlpha
            val maxStep = maxAltitudeRateMetersPerSecond * dtSeconds
            smoothedGpsAltitudeMeters = previous + (target - previous).coerceIn(-maxStep, maxStep)
        }
        lastGpsAltitudeTimestampMillis = timestampMillis
        return smoothedGpsAltitudeMeters
    }

    public companion object {
        public const val STANDARD_ATMOSPHERE_HPA: Double = 1013.25
        public const val DEFAULT_GPS_CALIBRATION_FACTOR: Double = 0.05
        public const val DEFAULT_GPS_EMA_ALPHA: Double = 0.15
        public const val DEFAULT_MAX_ALTITUDE_RATE_METERS_PER_SECOND: Double = 2.0
        public const val DEFAULT_REANCHOR_AFTER_MILLIS: Long = 30_000L

        /** International Standard Atmosphere altitude (meters) from pressure in hPa. */
        public fun standardAtmosphereAltitudeMeters(pressureHpa: Double): Double =
            44_330.0 * (1.0 - (pressureHpa / STANDARD_ATMOSPHERE_HPA).pow(1.0 / 5.255))

        /** International Standard Atmosphere pressure (kPa) estimated from altitude in meters. */
        public fun estimatePressureKpa(altitudeMeters: Double): Float {
            val clamped = altitudeMeters.coerceIn(-500.0, 9_000.0)
            val factor = (1.0 - 2.25577e-5 * clamped).coerceAtLeast(0.0)
            return (101.325 * factor.pow(5.25588)).toFloat()
        }
    }
}
