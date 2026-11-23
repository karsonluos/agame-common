package com.robining.games.trajectory.speed

import com.robining.games.trajectory.diagnostics.TrajectoryTracer
import kotlin.math.abs
import kotlin.math.exp

public enum class SpeedObservationSource {
    GNSS,
    FUSED,
    POSITION,
}

/** A speed measurement stamped at acquisition time (never callback delivery time). */
public data class SpeedObservation(
    public val metersPerSecond: Double,
    public val standardDeviation: Double,
    public val elapsedRealtimeNanos: Long,
    public val source: SpeedObservationSource,
)

/** Shared observation → IMU prediction → display damping pipeline usable on-device and in replay tests. */
public class LiveSpeedProcessor(
    private val maxSpeedMetersPerSecond: Double = 60.0,
    private val tracer: TrajectoryTracer = TrajectoryTracer.NONE,
) {
    public val fusion: ImuSpeedFusion = ImuSpeedFusion(maxSpeedMetersPerSecond, tracer)
    private val display = SpeedDisplayFilter()
    private var lastFixNanos = Long.MIN_VALUE

    public fun onLocation(
        observation: SpeedObservation?,
        nowNanos: Long,
        recentDisplacementMeters: Double? = fusion.observedDisplacementMeters,
    ) {
        val invalid = when {
            observation == null -> "missing_observation"
            observation.elapsedRealtimeNanos <= lastFixNanos -> "non_increasing_fix_time"
            nowNanos < observation.elapsedRealtimeNanos -> "future_observation"
            nowNanos - observation.elapsedRealtimeNanos > MAX_OBSERVATION_AGE_NANOS -> "stale_observation"
            !observation.metersPerSecond.isFinite() || observation.metersPerSecond !in 0.0..maxSpeedMetersPerSecond -> "invalid_speed"
            !observation.standardDeviation.isFinite() || observation.standardDeviation !in 0.0..3.0 -> "invalid_uncertainty"
            else -> null
        }
        val usable = if (invalid == null && observation != null) qualifyInitialSpeed(observation) else null
        val rejection = invalid ?: if (usable == null) "startup_speed_uncertain" else null
        tracer.trace("SPEED-OBS") {
            "sampleNs=${observation?.elapsedRealtimeNanos} receivedNs=$nowNanos " +
                "source=${observation?.source} speed=${observation?.metersPerSecond} " +
                "sd=${observation?.standardDeviation} disp=$recentDisplacementMeters previousFixNs=$lastFixNanos " +
                "decision=${if (rejection == null) "forwarded" else "rejected"} reason=${rejection ?: "valid_observation"}"
        }
        if (usable == null) return
        val time = usable.elapsedRealtimeNanos
        lastFixNanos = time
        when (usable.source) {
            SpeedObservationSource.GNSS, SpeedObservationSource.FUSED -> fusion.correctSpeed(
                elapsedRealtimeNanos = time,
                metersPerSecond = usable.metersPerSecond,
                standardDeviation = usable.standardDeviation,
                recentDisplacementMeters = recentDisplacementMeters,
                isFusedProvider = usable.source == SpeedObservationSource.FUSED,
            )
            SpeedObservationSource.POSITION -> fusion.correctPositionSpeed(
                time = time,
                speed = usable.metersPerSecond,
                sd = usable.standardDeviation,
            )
        }
    }

    public fun onMotion(timeNanos: Long, along: Double?, magnitude: Double?, displacement: Double?) {
        fusion.predict(timeNanos, along, magnitude, displacement)
    }

    public fun onStep(timeNanos: Long) {
        fusion.onStep(timeNanos)
    }

    public fun onStepBatch(count: Int, startNanos: Long, endNanos: Long) {
        fusion.onStepBatch(count, startNanos, endNanos)
    }

    /** Returns null when speed is unavailable; a confirmed stop returns `0.0`. */
    public fun speedForDisplay(nowNanos: Long): Double? {
        fusion.decayWithoutGnss(nowNanos)
        if (!fusion.isAvailable(nowNanos)) {
            display.reset()
            return null
        }
        val target = if (fusion.isStationaryLocked) 0.0 else fusion.metersPerSecond
        return display.update(target, nowNanos, fusion.isStationaryLocked)
    }

    public fun reset() {
        fusion.reset()
        display.reset()
        lastFixNanos = Long.MIN_VALUE
    }

    private fun qualifyInitialSpeed(observation: SpeedObservation): SpeedObservation? {
        if (fusion.hasMotionEvidence || fusion.isStationaryLocked ||
            observation.source == SpeedObservationSource.POSITION ||
            (observation.source == SpeedObservationSource.GNSS && observation.standardDeviation <= 0.15)
        ) return observation
        val speed = observation.metersPerSecond
        val uncertainty = 2.0 * observation.standardDeviation
        return when {
            speed == 0.0 || speed - uncertainty >= 0.15 -> observation
            speed + uncertainty <= 0.30 -> observation.copy(metersPerSecond = 0.0)
            else -> null
        }
    }

    public companion object {
        public const val MAX_OBSERVATION_AGE_NANOS: Long = 2_000_000_000L
    }
}

internal class SpeedDisplayFilter {
    private var value = 0.0
    private var lastNanos: Long? = null

    fun reset() {
        lastNanos = null
        value = 0.0
    }

    fun update(target: Double, nowNanos: Long, stationary: Boolean = false): Double {
        if (!target.isFinite() || target < 0.0) return value
        val previous = lastNanos
        if (previous != null && nowNanos <= previous) return value
        lastNanos = nowNanos
        if (stationary || previous == null) {
            value = if (stationary) 0.0 else target
            return value
        }
        val dt = (nowNanos - previous) / 1e9
        val tau = if (abs(target - value) > 0.5) 0.18 else 0.30
        value += (target - value) * (1.0 - exp(-dt / tau))
        return value.coerceAtLeast(0.0)
    }
}
