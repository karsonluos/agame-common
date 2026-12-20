package com.robining.games.trajectory.speed

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min

/**
 * Pure GNSS + IMU real-time speed fusion core (1:1 aligned with HarmonyOS `@miaozhi/trajectory` v1.24.0):
 * - Suppresses forward IMU integration during lateral-dominant cornering;
 * - Requires sustained forward acceleration (>=480ms, impulse >=0.32 m/s) to unlock from stationary via IMU;
 * - Rejects stationary multipath/cold-start Doppler high-speed spikes (>10 m/s with <2m displacement);
 * - Compensates real `[obsMonoMs, nowMs]` latency window + 0.08s chip group-delay during clear accel/decel;
 * - Adaptive high-dynamics braking/accel jump thresholds for motorcycles/vehicles;
 * - Supports no-Doppler `POSITION` stop clustering and fast 75ms display smoothing during dynamics.
 */
public class CoreSpeedProcessor(
    private val maxSpeedMetersPerSecond: Double = 150.0,
) {
    private data class AccelSlice(
        val startMs: Long,
        val endMs: Long,
        val acc: Double,
    )

    private var speed: Double = 0.0
    private var anchorSpeed: Double = 0.0
    private var display: Double = 0.0
    private var displayMs: Long = -1L
    private var fixMs: Long = -1L
    private var estimateMs: Long = -1L
    private var gnssMs: Long = -1L
    private var motionMs: Long = -1L
    private var quietMs: Long = -1L
    private var acceleration: Double = 0.0
    private var impulse: Double = 0.0
    private var acceleratingSince: Long = -1L
    private var stationary: Boolean = true
    private var imuSpeculativeLaunch: Boolean = false
    private var lastGnssSd: Double = -1.0
    private var pendingSpeed: Double = -1.0
    private var tinyDispStreak: Int = 0
    private val accHistory: ArrayDeque<AccelSlice> = ArrayDeque()

    public fun reset() {
        stop()
        displayMs = -1L
        fixMs = -1L
        estimateMs = -1L
        gnssMs = -1L
        lastGnssSd = -1.0
        motionMs = -1L
        quietMs = -1L
        accHistory.clear()
    }

    public fun isStationary(): Boolean = stationary

    public fun isSpeculativeLaunch(): Boolean = imuSpeculativeLaunch

    public fun isQuiet(nowMs: Long): Boolean =
        motionMs >= 0L && nowMs >= motionMs && nowMs - motionMs <= MAX_MOTION_GAP_MS &&
            quietMs >= 0L && nowMs - quietMs >= 500L

    public fun lastGnssMs(): Long = gnssMs

    public fun currentSpeedMps(): Double = if (stationary) 0.0 else speed

    public fun applyExternalSpeed(nowMs: Long, speedMps: Double) {
        if (nowMs < 0L || !speedMps.isFinite()) return
        if (speedMps <= 0.0) {
            stop()
        } else {
            stationary = false
            imuSpeculativeLaunch = false
            speed = clamp(speedMps)
            anchorSpeed = speed
        }
        estimateMs = nowMs
    }

    private fun stop() {
        stationary = true
        imuSpeculativeLaunch = false
        speed = 0.0
        anchorSpeed = 0.0
        display = 0.0
        impulse = 0.0
        acceleratingSince = -1L
        acceleration = 0.0
        pendingSpeed = -1.0
        tinyDispStreak = 0
    }

    private fun clamp(v: Double): Double = min(maxSpeedMetersPerSecond, max(0.0, v))

    private fun accDeltaSince(sinceMs: Long): Double {
        var sum = 0.0
        for (item in accHistory) {
            if (item.endMs > sinceMs) {
                val start = max(item.startMs, sinceMs)
                sum += item.acc * ((item.endMs - start) / 1000.0)
            }
        }
        return sum.coerceIn(-MAX_COMPENSATION_MPS, MAX_COMPENSATION_MPS)
    }

    public fun onMotion(
        nowMs: Long,
        along: Double?,
        magnitude: Double?,
        displacement: Double? = null,
    ) {
        if (nowMs < 0L || nowMs <= motionMs) return
        val prevMs = motionMs
        val gap = nowMs - prevMs
        val continuous = prevMs >= 0L && gap <= MAX_MOTION_GAP_MS
        val valid = magnitude != null && magnitude.isFinite() && magnitude in 0.0..25.0
        motionMs = if (valid) nowMs else -1L

        if (!continuous || magnitude == null || !valid || magnitude > 0.4) {
            quietMs = -1L
        } else if (quietMs < 0L) {
            quietMs = nowMs
        }

        if (!continuous || !valid || magnitude == null || along == null || !along.isFinite() || abs(along) > 25.0) {
            acceleration = 0.0
            impulse = 0.0
            acceleratingSince = -1L
            if (!continuous) {
                accHistory.clear()
            }
            return
        }

        val lateral = magnitude > 1.2 && abs(along) < 0.65 * magnitude
        val dt = gap / 1000.0
        val tau = if (speed < 2.5) 0.22 else 0.11
        acceleration += (1.0 - exp(-dt / tau)) * ((if (lateral) 0.0 else along) - acceleration)
        val a = if (abs(acceleration) < 0.24) 0.0 else acceleration

        accHistory.addLast(AccelSlice(prevMs, nowMs, if (!stationary && !lateral) a else 0.0))
        while (accHistory.isNotEmpty() && nowMs - accHistory.first().endMs > ACC_HISTORY_MS) {
            accHistory.removeFirst()
        }

        if (stationary) {
            // In indoor / weak GNSS (sAcc>=0.75), forbid open-loop horizontal IMU speculative launch
            // to prevent 1-2 km/h false speed when standing up or waving the phone.
            if (lastGnssSd >= 0.75 || lateral || a < 0.45 || along < 0.2) {
                impulse = 0.0
                acceleratingSince = -1L
                return
            }
            if (acceleratingSince < 0L) {
                acceleratingSince = nowMs
            }
            impulse += a * dt
            if (impulse >= 0.50 && nowMs - acceleratingSince >= 520L) {
                stationary = false
                imuSpeculativeLaunch = true
                speed = min(MAX_UNANCHORED_IMU_MPS, clamp(impulse))
                anchorSpeed = 0.0
                estimateMs = nowMs
                impulse = 0.0
            }
            return
        }

        val canIntegrate = if (fixMs >= 0L) {
            nowMs - fixMs <= MAX_OPEN_LOOP_IMU_MS
        } else {
            estimateMs >= 0L && nowMs - estimateMs <= MAX_OPEN_LOOP_IMU_MS
        }
        if (!lateral && canIntegrate) {
            val next = clamp(speed + a * dt)
            speed = if (fixMs >= 0L) {
                // In walking / low-speed band (<2.6 m/s ≈ 9.4 km/h), arm-swing and pocket oscillation produce
                // 1–2 Hz horizontal acceleration; tighten open-loop drift envelope around anchorSpeed so 3 km/h
                // walks do not spike to 9 km/h or plunge to 0 while preserving full vehicle dynamics >=2.6 m/s.
                val lowSpeedBand = !imuSpeculativeLaunch && anchorSpeed < 2.6
                val maxAccelDrift = if (lowSpeedBand) max(0.35, anchorSpeed * 0.25) else MAX_IMU_ACCEL_DRIFT_MPS
                val maxDecelDrift = if (lowSpeedBand) max(0.35, anchorSpeed * 0.35) else MAX_IMU_DECEL_DRIFT_MPS
                val lo = max(0.0, anchorSpeed - maxDecelDrift)
                val hi = min(maxSpeedMetersPerSecond, anchorSpeed + maxAccelDrift)
                next.coerceIn(lo, hi)
            } else {
                min(MAX_UNANCHORED_IMU_MPS, next)
            }
        }
        val lostSpeed = fixMs >= 0L && nowMs - fixMs > 2000L &&
            (displacement == null || displacement < 2.5)
        if (quietMs >= 0L && nowMs - quietMs >= 600L && (speed < 0.4 || (lostSpeed && speed < 3.0))) {
            stop()
        } else if (estimateMs >= 0L && nowMs - estimateMs >= LOW_SPEED_LOST_STOP_MS && speed < LOW_SPEED_LOST_MAX_MPS) {
            // Low-speed (<9 km/h) GNSS outage with no active vertical gait (e.g. standing at an elevator doorway
            // holding the phone so IMU is not quiet): zero out at 3s instead of holding stale speed for 8s.
            stop()
        }
    }

    public fun onLocation(
        obs: SpeedObservation?,
        nowMs: Long,
        displacement: Double? = null,
        accuracyMeters: Double = -1.0,
    ) {
        if (obs == null) return
        val obsMonoMs = obs.elapsedRealtimeNanos / 1_000_000L
        if (obsMonoMs < 0L || obsMonoMs <= fixMs || nowMs < obsMonoMs || nowMs - obsMonoMs > MAX_AGE_MS ||
            !obs.metersPerSecond.isFinite() || obs.metersPerSecond < 0.0 ||
            obs.metersPerSecond > maxSpeedMetersPerSecond ||
            !obs.standardDeviation.isFinite() || obs.standardDeviation < 0.0
        ) {
            return
        }

        val position = obs.source == SpeedObservationSource.POSITION
        val measured = obs.metersPerSecond
        val sd = max(0.2, obs.standardDeviation)
        if (!position && sd > 3.0) return
        if (position && gnssMs >= 0L && obsMonoMs - gnssMs < 3000L) return

        val positionStop = position && measured == 0.0 &&
            displacement != null && displacement.isFinite() && displacement <= 4.0
        if (position && !positionStop &&
            (displacement == null || !displacement.isFinite() || displacement < 3.0 || measured < sd)
        ) {
            return
        }

        val gap = obsMonoMs - fixMs
        val first = fixMs < 0L || gap > HOLD_MS
        fixMs = obsMonoMs
        estimateMs = max(fixMs, estimateMs)
        if (!position) {
            gnssMs = fixMs
            lastGnssSd = sd
        }

        val freshMotion = motionMs >= 0L && nowMs >= motionMs && nowMs - motionMs <= MAX_MOTION_GAP_MS
        val quiet = freshMotion && quietMs >= 0L && nowMs - quietMs >= 500L
        val a = if (freshMotion && abs(acceleration) >= 0.24) acceleration else 0.0

        if (positionStop) {
            tinyDispStreak = if (gap in 700L..2500L) tinyDispStreak + 1 else 1
            if (quiet || speed < 3.5 || tinyDispStreak >= 2) {
                stop()
            } else {
                speed *= 0.45
                anchorSpeed = speed
            }
            return
        }
        tinyDispStreak = 0

        val movingStep = !quiet && displacement != null && displacement.isFinite() && displacement >= 1.2
        if (!position && measured < 0.2 && abs(a) < 0.4 && speed < (if (quiet) 2.0 else 1.0) && !movingStep) {
            stop()
            return
        }
        // Reject isolated chip 0-speed glitch while clearly moving (e.g. HarmonyOS Location Kit emitting rawSpd=0.0
        // every ~6s during steady 10-15 km/h cycling while coordinates still advance 2.5-4.7 m in 1.0s).
        // A real stop will repeat <0.2 m/s on the next frame (or have displacement < 1.8m) and zero immediately.
        val gapSec = if (!first && gap in 500L..2500L) gap / 1000.0 else 0.0
        val isolatedZeroGlitch = !position && !stationary && measured < 0.2 && speed >= 1.8 &&
            gapSec > 0.0 && displacement != null && displacement.isFinite() &&
            displacement >= max(1.8, speed * gapSec * 0.45)
        if (isolatedZeroGlitch) {
            if (pendingSpeed in 0.0..0.2 && gap <= 2500L) {
                // Consecutive zero-speed frame: allow normal update/stop
            } else {
                pendingSpeed = measured
                return
            }
        }

        val consistentDisp = gapSec > 0.0 && displacement != null && displacement.isFinite() &&
            displacement >= max(1.8, measured * gapSec * 0.65) &&
            displacement <= max(4.5, measured * gapSec * 1.45)

        val longQuiet = freshMotion && quietMs >= 0L && nowMs - quietMs >= 1200L
        val noDisplacement = displacement != null && displacement.isFinite() && displacement < 0.8
        val zeroDisplacement = displacement != null && displacement.isFinite() && displacement < 0.35
        val movingConsistent = !stationary && consistentDisp && measured >= 1.5
        if (!position && longQuiet && !movingConsistent && (
                (measured < 1.8 && (sd > 0.55 || measured < 2.0 * sd || (noDisplacement && measured < 1.5))) ||
                (sd >= 0.85 && measured < 2.5 * sd) ||
                (zeroDisplacement && measured < 3.5 && (sd >= 0.65 || measured < 2.5))
            )
        ) {
            stop()
            return
        }

        val active = freshMotion && quietMs < 0L
        val uncertain = measured < 2.0 * sd
        val highConfMove = !position && measured >= 0.8 && sd <= 0.5 && measured >= 3.0 * sd

        if (stationary || imuSpeculativeLaunch) {
            val zeroDispGhost = !position && !first && gap >= 700L && zeroDisplacement &&
                ((measured >= 1.0 && (quiet || sd >= 0.7)) ||
                    (measured < 1.0 && !highConfMove && (quiet || sd >= 0.65)))
            // Smooth vehicle launch out of a garage/tunnel often reports precise outdoor position (acc<=6.5m)
            // and tight 1:1 displacement + speed (0.80..1.35x, >=2.2m) with conservative Fused sAcc (1.5-2.9 m/s)
            // and transient IMU dips (!quiet, i.e. not sitting dead still on a desk for >=500ms). Allow those into
            // weakStart 2-frame confirmation while keeping indoor multipath (acc>6.5m or step/speed mismatch) blocked.
            val preciseOutdoorAcc = accuracyMeters.isFinite() && accuracyMeters in 0.0..6.5
            val tightLaunchDisp = gapSec > 0.0 && displacement != null && displacement.isFinite() &&
                displacement >= max(2.2, measured * gapSec * 0.80) &&
                displacement <= max(4.5, measured * gapSec * 1.35)
            val vehicleConsistentLaunch = !position && preciseOutdoorAcc && !quiet &&
                tightLaunchDisp && measured >= 2.0 && measured >= sd
            val lowConfGnss = !position && sd >= 0.85
            val indoorNoise = lowConfGnss && !vehicleConsistentLaunch && (
                uncertain ||
                (!active && (measured < 3.0 * sd || (freshMotion && sd >= 1.15)))
            )
            val possibleDrift = !active && !highConfMove && !vehicleConsistentLaunch && uncertain && (freshMotion || sd > 0.5)
            if (measured < 0.35 || measured < sd || possibleDrift || zeroDispGhost || indoorNoise) {
                if (imuSpeculativeLaunch) {
                    stop()
                } else {
                    pendingSpeed = -1.0
                }
                return
            }
        }

        val ageMs = nowMs - obsMonoMs
        val lowSpeedWalk = measured < 2.6 && speed < 2.6
        val applyComp = !position && !lowSpeedWalk && !(measured < 2.0 && abs(a) < 1.0)
        val chipLead = if (applyComp && abs(a) >= 0.50) a * 0.08 else 0.0
        val correction = if (applyComp) (if (ageMs >= 60L) accDeltaSince(obsMonoMs) else 0.0) + chipLead else 0.0
        val target = clamp(measured + correction)
        val error = target - speed

        if (!position && measured > 10.0 && displacement != null && displacement.isFinite() &&
            (first || gap >= 700L) && displacement < min(2.0, measured * 0.12)
        ) {
            pendingSpeed = -1.0
            return
        }

        val weakStart = stationary && !highConfMove &&
            ((!position && sd >= 0.85) ||
                (measured < 2.5 && (sd > 0.5 || (!active && (freshMotion || uncertain)))))
        val imuAgrees = freshMotion && ((error < 0.0 && a < -1.5) || (error > 0.0 && a > 1.5))
        var jumpLimit = 5.0
        if (!position && sd <= 0.45 && measured >= 0.5) {
            if (error < 0.0) {
                jumpLimit = if (speed >= 8.0 || imuAgrees) 16.0 else 8.0
            } else if (!stationary && speed >= 5.0 && !quiet &&
                (displacement == null || displacement >= measured * 0.4)
            ) {
                jumpLimit = if (imuAgrees) 14.0 else 10.0
            }
        } else if (position && !stationary && speed >= 8.0 && sd <= 2.0 && error < 0.0 && measured >= 1.0) {
            jumpLimit = 12.0
        }
        val jump = abs(error) > max(jumpLimit, sd * 3.0 + min(3000L, gap) * 0.002)
        val confirmed = gap <= 3000L && pendingSpeed >= 0.0 &&
            abs(pendingSpeed - measured) <= 1.0 + gap * 0.008
        if ((!first || position) && (weakStart || jump) && !confirmed) {
            pendingSpeed = measured
            return
        }
        pendingSpeed = -1.0

        val invVarWeight = 1.0 / (1.0 + 0.5 * sd * sd)
        val posCap = if (!stationary && speed >= 8.0 && sd <= 2.0) 0.72 else 0.45
        val weight = if (position) min(posCap, invVarWeight) else invVarWeight
        speed = if (stationary || (first && !position)) target else speed + weight * error
        anchorSpeed = speed
        if (first) {
            displayMs = -1L
        }
        stationary = false
        imuSpeculativeLaunch = false
        impulse = 0.0
    }

    public fun speedForDisplay(nowMs: Long): Double? {
        if (estimateMs < 0L || nowMs < estimateMs || nowMs - estimateMs > HOLD_MS) {
            displayMs = -1L
            return null
        }
        if (!stationary && nowMs - estimateMs >= LOW_SPEED_LOST_STOP_MS && speed < LOW_SPEED_LOST_MAX_MPS) {
            stop()
        }
        if (displayMs < 0L) {
            display = speed
        } else if (nowMs > displayMs) {
            val diff = abs(speed - display)
            val tauMs = when {
                diff > 0.8 || abs(acceleration) >= 0.45 -> 75.0
                diff > 0.4 -> 130.0
                else -> 260.0
            }
            display += (1.0 - exp((displayMs - nowMs) / tauMs)) * (speed - display)
        }
        displayMs = max(nowMs, displayMs)
        return display
    }

    private companion object {
        private const val MAX_AGE_MS = 2000L
        private const val HOLD_MS = 8000L
        private const val LOW_SPEED_LOST_STOP_MS = 3000L
        private const val LOW_SPEED_LOST_MAX_MPS = 2.5
        private const val MAX_MOTION_GAP_MS = 350L
        private const val ACC_HISTORY_MS = 2500L
        private const val MAX_COMPENSATION_MPS = 3.5
        private const val MAX_OPEN_LOOP_IMU_MS = 2500L
        private const val MAX_IMU_ACCEL_DRIFT_MPS = 3.5
        private const val MAX_IMU_DECEL_DRIFT_MPS = 5.0
        private const val MAX_UNANCHORED_IMU_MPS = 2.5
    }
}
