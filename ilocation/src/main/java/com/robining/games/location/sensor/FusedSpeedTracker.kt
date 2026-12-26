package com.robining.games.location.sensor

import android.content.Context
import android.hardware.GeomagneticField
import android.os.SystemClock
import com.robining.games.location.api.LocationSample
import com.robining.games.trajectory.speed.FusedMapFix
import com.robining.games.trajectory.speed.FusedRawFix
import com.robining.games.trajectory.speed.FusedSpeedTrackPipeline
import com.robining.games.trajectory.speed.FusedTrackFix

public interface FusedSpeedTrackerCallbacks {
    public fun onTrackFix(fix: FusedTrackFix, rawSample: LocationSample)
    public fun onMapFix(fix: FusedMapFix) {}
    public fun onSpeedUpdate(speedMetersPerSecond: Double)
    public fun onSpeedUpdate(speedMetersPerSecond: Double, isNetworkEstimate: Boolean) {
        onSpeedUpdate(speedMetersPerSecond)
    }
    public fun onSpeedAvailabilityChange(available: Boolean) {}
    public fun onIndependentSpeed(speedMetersPerSecond: Double) {}
    public fun onWalkingDistance(deltaMeters: Double) {}
    public fun onLocationInvalidated() {}
}

/**
 * Android thin wrapper uniting [ImuMotionSource] + [FusedSpeedTrackPipeline] + magnetic declination
 * travel-direction alignment. Works with any `agame-common` [LocationSample] provider
 * (Google / Mapbox / AMap) so host apps require zero speed/Kalman/gait algorithm code.
 */
public class FusedSpeedTracker(
    context: Context,
    private val callbacks: FusedSpeedTrackerCallbacks,
    maxSpeedMetersPerSecond: Double = 150.0,
    enableVerticalGait: Boolean = true,
    private val tracer: MotionTracer = MotionTracer.NONE,
    enableNetworkTracking: Boolean = false,
    allowNetworkStartPreview: () -> Boolean = { false },
) {
    public val pipeline: FusedSpeedTrackPipeline = FusedSpeedTrackPipeline(
        maxSpeedMetersPerSecond = maxSpeedMetersPerSecond,
        enableVerticalGait = enableVerticalGait,
        enableNetworkTracking = enableNetworkTracking,
        allowNetworkStartPreview = allowNetworkStartPreview,
    )

    private val lock = Any()
    private val appContext = context.applicationContext
    private var imuMotionSource: ImuMotionSource? = null
    private var sensorsRunning: Boolean = false
    private var lastDeclinationRadians: Double = 0.0

    public val isEstimatingWalk: Boolean
        get() = synchronized(lock) { pipeline.isEstimatingWalk }

    public val isSpeedAvailable: Boolean
        get() = synchronized(lock) { pipeline.isSpeedAvailable }

    public val currentDisplaySpeedMps: Double
        get() = synchronized(lock) { pipeline.currentDisplaySpeedMps }

    public fun startSensors() {
        synchronized(lock) {
            if (sensorsRunning) return
            if (imuMotionSource == null) {
                imuMotionSource = ImuMotionSource(
                    appContext,
                    object : ImuMotionSource.Listener {
                        override fun onRotationVector(
                            elapsedRealtimeNanos: Long,
                            x: Float,
                            y: Float,
                            z: Float,
                            w: Float,
                        ) {
                            synchronized(lock) {
                                pipeline.onRotation(
                                    elapsedRealtimeNanos / 1_000_000L,
                                    x.toDouble(),
                                    y.toDouble(),
                                    z.toDouble(),
                                    w.toDouble(),
                                )
                            }
                        }

                        override fun onLinearAcceleration(
                            elapsedRealtimeNanos: Long,
                            x: Float,
                            y: Float,
                            z: Float,
                        ) {
                            synchronized(lock) {
                                pipeline.onLinear(
                                    elapsedRealtimeNanos / 1_000_000L,
                                    x.toDouble(),
                                    y.toDouble(),
                                    z.toDouble(),
                                )
                            }
                        }

                        override fun onMotion(
                            elapsedRealtimeNanos: Long,
                            accelerationAlongMotion: Double?,
                            horizontalMagnitude: Double?,
                        ) {
                            val result = synchronized(lock) {
                                pipeline.onMotion(
                                    elapsedRealtimeNanos / 1_000_000L,
                                    accelerationAlongMotion,
                                    horizontalMagnitude,
                                )
                            }
                            if (result.walkingDistanceDeltaMeters > 0.0) {
                                callbacks.onWalkingDistance(result.walkingDistanceDeltaMeters)
                            }
                            if (result.speedAvailabilityChanged) {
                                callbacks.onSpeedAvailabilityChange(result.speedAvailable)
                            }
                            result.displaySpeedMps?.let { spd ->
                                callbacks.onSpeedUpdate(spd, result.isNetworkSpeedEstimate)
                            }
                        }

                        override fun onStep(elapsedRealtimeNanos: Long) = Unit
                        override fun onStepBatch(count: Int, startNanos: Long, endNanos: Long) = Unit
                    },
                    tracer = tracer,
                )
            }
            imuMotionSource?.start()
            sensorsRunning = true
        }
    }

    public fun stopSensors() {
        val settled: Double
        synchronized(lock) {
            if (!sensorsRunning) return
            sensorsRunning = false
            imuMotionSource?.stop()
            settled = pipeline.settleWalkingDistance(SystemClock.elapsedRealtime())
        }
        if (settled > 0.0) {
            callbacks.onWalkingDistance(settled)
        }
    }

    public fun setWalkingGaitEnabled(enabled: Boolean) {
        val settled = synchronized(lock) {
            pipeline.setWalkingGaitEnabled(enabled, SystemClock.elapsedRealtime())
        }
        if (settled > 0.0) {
            callbacks.onWalkingDistance(settled)
        }
    }

    public fun settleWalkingDistance() {
        val settled = synchronized(lock) {
            pipeline.settleWalkingDistance(SystemClock.elapsedRealtime())
        }
        if (settled > 0.0) {
            callbacks.onWalkingDistance(settled)
        }
    }

    public fun resetDistanceAnchor(waitForFix: Boolean = false) {
        synchronized(lock) {
            pipeline.resetDistanceAnchor(waitForFix)
        }
    }

    public fun resetStartConfirmation() {
        synchronized(lock) {
            pipeline.resetStartConfirmation()
        }
    }

    public fun reset() {
        synchronized(lock) {
            imuMotionSource?.resetDirection()
            pipeline.reset()
        }
    }

    public fun checkFreshness(nowMs: Long = SystemClock.elapsedRealtime()) {
        val res = synchronized(lock) {
            val r = pipeline.checkFreshness(nowMs)
            if (r.invalidated) imuMotionSource?.resetDirection()
            r
        }
        if (res.walkingDistanceDeltaMeters > 0.0) {
            callbacks.onWalkingDistance(res.walkingDistanceDeltaMeters)
        }
        if (res.speedAvailabilityChanged) {
            callbacks.onSpeedAvailabilityChange(res.keepLiveSpeed)
            if (!res.keepLiveSpeed) {
                callbacks.onSpeedUpdate(0.0, false)
            }
        } else {
            res.displaySpeedMps?.let { spd ->
                callbacks.onSpeedUpdate(spd, res.isNetworkSpeedEstimate)
            }
        }
        if (res.invalidated) {
            callbacks.onLocationInvalidated()
        }
    }

    public fun invalidate(nowMs: Long = SystemClock.elapsedRealtime()) {
        val res = synchronized(lock) {
            imuMotionSource?.resetDirection()
            pipeline.invalidateFix(nowMs)
        }
        if (res.walkingDistanceDeltaMeters > 0.0) {
            callbacks.onWalkingDistance(res.walkingDistanceDeltaMeters)
        }
        if (res.speedAvailabilityChanged) {
            callbacks.onSpeedAvailabilityChange(res.keepLiveSpeed)
            if (!res.keepLiveSpeed) {
                callbacks.onSpeedUpdate(0.0)
            }
        }
        callbacks.onLocationInvalidated()
    }

    public fun onLocationSample(
        sample: LocationSample,
        nowNanos: Long = SystemClock.elapsedRealtimeNanos(),
    ) {
        val nowMs = nowNanos / 1_000_000L
        val measuredMs = if (sample.elapsedRealtimeNanos > 0L) {
            sample.elapsedRealtimeNanos / 1_000_000L
        } else {
            nowMs
        }
        val isNetwork = !sample.isPreciseSource ||
            sample.providerName?.equals("network", ignoreCase = true) == true
        val rawFix = FusedRawFix(
            latitude = sample.latitude,
            longitude = sample.longitude,
            altitudeMeters = sample.altitudeMeters ?: Double.NaN,
            accuracyMeters = (sample.accuracyMeters ?: 10f).toDouble(),
            speedMetersPerSecond = sample.speedMetersPerSecond?.toDouble() ?: -1.0,
            speedAccuracyMetersPerSecond = sample.speedAccuracyMetersPerSecond?.toDouble() ?: -1.0,
            bearingDegrees = sample.bearingDegrees ?: -1.0,
            verticalAccuracyMeters = sample.verticalAccuracyMeters?.toDouble() ?: -1.0,
            measuredMonoMs = measuredMs,
            receivedMonoMs = nowMs,
            wallTimeMs = sample.recordedAtMillis,
            isNetworkSource = isNetwork,
        )

        val res = synchronized(lock) {
            val r = pipeline.processFix(rawFix)
            val tf = r.trackFix
            if (tf != null) {
                val alt = if (tf.altitudeMeters.isFinite()) tf.altitudeMeters.toFloat() else 0f
                if (tf.latitude in -90.0..90.0 && tf.longitude in -180.0..180.0) {
                    lastDeclinationRadians = Math.toRadians(
                        GeomagneticField(
                            tf.latitude.toFloat(),
                            tf.longitude.toFloat(),
                            alt,
                            tf.timestampMillis,
                        ).declination.toDouble(),
                    )
                }
                tf.suggestedTravelDirectionRadians?.let { rad ->
                    imuMotionSource?.updateTravelDirection(
                        radians = rad,
                        elapsedRealtimeNanos = measuredMs * 1_000_000L,
                        magneticDeclinationRadians = lastDeclinationRadians,
                    )
                }
            }
            r
        }

        if (res.walkingDistanceDeltaMeters > 0.0) {
            callbacks.onWalkingDistance(res.walkingDistanceDeltaMeters)
        }
        if (res.speedAvailabilityChanged) {
            callbacks.onSpeedAvailabilityChange(res.speedAvailable)
        }
        res.displaySpeedMps?.let { spd ->
            callbacks.onSpeedUpdate(spd, res.isNetworkSpeedEstimate)
        }
        res.independentSpeedMps?.let(callbacks::onIndependentSpeed)
        res.mapFix?.let(callbacks::onMapFix)
        res.trackFix?.let { tf -> callbacks.onTrackFix(tf, sample) }
    }
}
