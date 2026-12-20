package com.robining.games.trajectory.speed

import com.robining.games.trajectory.geom.GeoMath
import kotlin.math.max
import kotlin.math.min

public data class PositionSpeedEstimate(
    public val observation: SpeedObservation?,
    public val displacementMeters: Double,
    public val clusterRadiusMeters: Double?,
    public val positionStop: Boolean,
    public val steadyCreep: Boolean,
)

/**
 * No-Doppler GNSS position-derived speed and 2–3s raw-coordinate centroid red-light stop estimator
 * with straightness slow-creep guard (1:1 aligned with HarmonyOS `@miaozhi/trajectory` v1.24.0).
 */
public class PositionSpeedEstimator(
    private val maxSpeedMetersPerSecond: Double = 150.0,
) {
    private data class RawFixSample(
        val latitude: Double,
        val longitude: Double,
        val monoMs: Long,
    )

    private val window: ArrayDeque<RawFixSample> = ArrayDeque()

    public fun reset() {
        window.clear()
    }

    public fun evaluate(
        prevLat: Double,
        prevLng: Double,
        prevMonoMs: Long,
        lat: Double,
        lng: Double,
        measuredAtMs: Long,
        accuracyMeters: Double,
        stepDisplacement: Double,
    ): PositionSpeedEstimate {
        val dtSec = (measuredAtMs - prevMonoMs) / 1000.0
        if (window.isEmpty()) {
            window.addLast(RawFixSample(prevLat, prevLng, prevMonoMs))
        }
        window.addLast(RawFixSample(lat, lng, measuredAtMs))
        while (window.size > 4 || (window.size > 2 && measuredAtMs - window.first().monoMs > 3500L)) {
            window.removeFirst()
        }

        var inStationaryCluster = false
        var isSteadyCreep = false
        var clusterRadiusDist = stepDisplacement
        var windowNetDisp = 0.0
        var windowSpanSec = 0.0
        var windowStraightness = 0.0

        if (window.size >= 3) {
            val n = window.size
            val rA = window[n - 3]
            val rB = window[n - 2]
            val rC = window[n - 1]
            val span3Ms = rC.monoMs - rA.monoMs
            if (accuracyMeters <= 15.0 && span3Ms in 1600L..3500L) {
                val meanLat = (rA.latitude + rB.latitude + rC.latitude) / 3.0
                val meanLng = (rA.longitude + rB.longitude + rC.longitude) / 3.0
                val r0 = GeoMath.distanceMeters(meanLat, meanLng, rA.latitude, rA.longitude)
                val r1 = GeoMath.distanceMeters(meanLat, meanLng, rB.latitude, rB.longitude)
                val r2 = GeoMath.distanceMeters(meanLat, meanLng, rC.latitude, rC.longitude)
                clusterRadiusDist = max(r0, max(r1, r2))
                val net3 = GeoMath.distanceMeters(rA.latitude, rA.longitude, rC.latitude, rC.longitude)
                val path3 = GeoMath.distanceMeters(rA.latitude, rA.longitude, rB.latitude, rB.longitude) +
                    GeoMath.distanceMeters(rB.latitude, rB.longitude, rC.latitude, rC.longitude)
                val straight3 = if (path3 > 0.1) net3 / path3 else 0.0
                val clusterLimit = max(2.2, min(3.2, accuracyMeters * 0.38))
                isSteadyCreep = net3 >= 2.8 && straight3 >= 0.82
                if (clusterRadiusDist <= clusterLimit && !isSteadyCreep) {
                    inStationaryCluster = true
                }
            }

            val oldest = window.first()
            val newest = window.last()
            val spanAllMs = newest.monoMs - oldest.monoMs
            if (spanAllMs in 1600L..3600L) {
                windowSpanSec = spanAllMs / 1000.0
                windowNetDisp = GeoMath.distanceMeters(
                    oldest.latitude, oldest.longitude, newest.latitude, newest.longitude,
                )
                var pathAll = 0.0
                for (i in 1 until window.size) {
                    pathAll += GeoMath.distanceMeters(
                        window[i - 1].latitude, window[i - 1].longitude,
                        window[i].latitude, window[i].longitude,
                    )
                }
                windowStraightness = if (pathAll > 0.1) windowNetDisp / pathAll else 0.0
            }
        }

        val nearZeroRawStep = !isSteadyCreep && dtSec >= 0.8 &&
            stepDisplacement <= max(1.5, accuracyMeters * 0.25) && accuracyMeters <= 15.0
        val clusterR = if (window.size >= 3) clusterRadiusDist else null

        if (nearZeroRawStep || inStationaryCluster) {
            return PositionSpeedEstimate(
                observation = SpeedObservation(
                    metersPerSecond = 0.0,
                    standardDeviation = max(0.6, (accuracyMeters * 0.35) / max(1.0, dtSec)),
                    elapsedRealtimeNanos = measuredAtMs * 1_000_000L,
                    source = SpeedObservationSource.POSITION,
                ),
                displacementMeters = min(stepDisplacement, clusterRadiusDist),
                clusterRadiusMeters = clusterR,
                positionStop = true,
                steadyCreep = isSteadyCreep,
            )
        }

        if (dtSec >= 0.5 && stepDisplacement >= 3.0 && stepDisplacement > max(2.0, accuracyMeters * 0.5)) {
            val derivedSpeed = stepDisplacement / dtSec
            if (derivedSpeed <= maxSpeedMetersPerSecond) {
                return PositionSpeedEstimate(
                    observation = SpeedObservation(
                        metersPerSecond = derivedSpeed,
                        standardDeviation = max(0.6, (accuracyMeters * 0.35) / max(1.0, dtSec)),
                        elapsedRealtimeNanos = measuredAtMs * 1_000_000L,
                        source = SpeedObservationSource.POSITION,
                    ),
                    displacementMeters = stepDisplacement,
                    clusterRadiusMeters = clusterR,
                    positionStop = false,
                    steadyCreep = isSteadyCreep,
                )
            }
        } else if (accuracyMeters <= 15.0 && windowSpanSec >= 1.6 &&
            windowNetDisp >= max(3.0, accuracyMeters * 0.60) && windowStraightness >= 0.82
        ) {
            val derivedSpeed = windowNetDisp / windowSpanSec
            if (derivedSpeed in 0.9..maxSpeedMetersPerSecond) {
                return PositionSpeedEstimate(
                    observation = SpeedObservation(
                        metersPerSecond = derivedSpeed,
                        standardDeviation = max(0.6, (accuracyMeters * 0.35) / windowSpanSec),
                        elapsedRealtimeNanos = measuredAtMs * 1_000_000L,
                        source = SpeedObservationSource.POSITION,
                    ),
                    displacementMeters = windowNetDisp,
                    clusterRadiusMeters = clusterR,
                    positionStop = false,
                    steadyCreep = isSteadyCreep,
                )
            }
        }

        return PositionSpeedEstimate(
            observation = null,
            displacementMeters = stepDisplacement,
            clusterRadiusMeters = clusterR,
            positionStop = false,
            steadyCreep = isSteadyCreep,
        )
    }
}
