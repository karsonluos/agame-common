package com.robining.games.sportcore

import kotlin.math.floor
import kotlin.math.round

/** The cursor and return value use display units, except MILESTONE_INDEX which counts intervals. */
public enum class DistanceReportMode { CURRENT_DISTANCE, INTERVAL_BOUNDARY, MILESTONE_INDEX }

/** Stateless for hosts that commit a cursor only after speech succeeds or persist it per track. */
public class DistanceReportPolicy(public val mode: DistanceReportMode) {
    public fun next(
        totalMeters: Double,
        interval: Int,
        previous: Double,
        unitsPerMeter: Double = 1.0,
        baselineMeters: Double = 0.0,
    ): Int? {
        if (!totalMeters.isFinite() || !baselineMeters.isFinite() || baselineMeters < 0 ||
            totalMeters <= baselineMeters || interval <= 0 || !unitsPerMeter.isFinite() ||
            unitsPerMeter <= 0 || !previous.isFinite() || previous < 0) return null

        val display = normalize((totalMeters - baselineMeters) * unitsPerMeter)
        if (!display.isFinite()) return null
        val value = when (mode) {
            DistanceReportMode.CURRENT_DISTANCE -> {
                if (normalize(display - previous) < interval) return null
                floor(display)
            }
            DistanceReportMode.INTERVAL_BOUNDARY -> floor(display / interval) * interval
            DistanceReportMode.MILESTONE_INDEX -> floor(display / interval)
        }
        return if (value > previous && value <= Int.MAX_VALUE) value.toInt() else null
    }

    // Avoid delaying an exact threshold by one fix after a meter/unit round trip.
    private fun normalize(value: Double): Double {
        val integer = round(value)
        return if (kotlin.math.abs(value - integer) <= kotlin.math.abs(value) * 1e-15) integer else value
    }
}

/** One tracker per recording. Input is cumulative accepted distance, never a GPS delta. */
public class DistanceReportTracker(private val policy: DistanceReportPolicy) {
    private var totalMeters = 0.0
    private var baseline = 0.0
    private var lastInterval = 0
    private var lastRatio = 0.0
    private var lastRevision = 0L
    public var lastReport: Int = 0
        private set
    public val progressMeters: Double get() = (totalMeters - baseline).coerceAtLeast(0.0)

    /** Supply a cursor for the same settings or a baseline to count only newly recorded meters. */
    public fun beginRecording(restored: Int = 0, baselineMeters: Double = 0.0) {
        baseline = baselineMeters.takeIf { it.isFinite() && it >= 0 } ?: 0.0
        totalMeters = baseline
        resetInterval()
        lastReport = restored.coerceAtLeast(0)
    }

    public fun resetProgress() {
        baseline = totalMeters
        resetInterval()
    }

    public fun resetInterval() {
        lastInterval = 0
        lastReport = 0
    }

    public fun evaluate(
        meters: Double,
        interval: Int,
        unitsPerMeter: Double,
        revision: Long = 0,
        paused: Boolean = false,
    ): Int? {
        if (paused || !meters.isFinite() || meters < 0) return null
        totalMeters = meters
        if (interval <= 0 || !unitsPerMeter.isFinite() || unitsPerMeter <= 0) {
            resetInterval()
            return null
        }
        // On the first sample bind settings without discarding the restored cursor.
        if (lastInterval != 0 &&
            (lastInterval != interval || lastRatio != unitsPerMeter || lastRevision != revision)) {
            lastReport = 0
        }
        lastInterval = interval
        lastRatio = unitsPerMeter
        lastRevision = revision
        return policy.next(meters, interval, lastReport.toDouble(), unitsPerMeter, baseline)
            ?.also { lastReport = it }
    }
}
