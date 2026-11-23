package com.robining.games.trajectory.speed

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sqrt

/**
 * Short-lived walking evidence, independent of compass/travel direction.
 * Estimates cadence only (never distance or step count) in explicit pedestrian mode.
 */
internal class PedestrianMotionDetector {
    private val samples = ArrayDeque<Double>()
    private data class InputSample(val time: Long, val magnitude: Double)
    private val inputSamples = ArrayDeque<InputSample>()
    private var lastInput = 0L
    private var lastMagnitude = 0.0
    private var nextSample = 0L
    private var lastSample = 0L
    private var lastEvaluation = 0L
    private var energeticSince = 0L
    private var candidateSince = 0L
    private var candidateCadence = 0.0
    private var confirmedAt = 0L
    private var confirmedCadence = 0.0
    private var energetic = false
    private data class Peak(val time: Long, val magnitude: Double)
    private val peaks = ArrayDeque<Peak>()
    private var smoothedMagnitude = 0.0
    private var magnitudeBaseline = 0.0
    private var rising = false
    private var trough = 0.0
    private var crest = 0.0
    private var crestTime = 0L
    var evidence = "none"
        private set
    var quietSinceNanos = 0L
        private set
    var lastQuietNanos = 0L
        private set

    fun add(time: Long, magnitude: Double?) {
        if (time <= lastInput) return
        if (magnitude == null || !magnitude.isFinite() || magnitude !in 0.0..25.0) {
            reset()
            return
        }
        if (lastInput == 0L || time - lastInput > MAX_INPUT_GAP) {
            reset()
            lastInput = time
            lastMagnitude = magnitude
            nextSample = time
        }
        inputSamples.addLast(InputSample(time, magnitude))
        while (inputSamples.isNotEmpty() && time - inputSamples.first().time > 2_400_000_000L) {
            inputSamples.removeFirst()
        }
        while (nextSample <= time) {
            val fraction = if (time == lastInput) 1.0 else
                (nextSample - lastInput).toDouble() / (time - lastInput)
            append(nextSample, lastMagnitude + fraction * (magnitude - lastMagnitude))
            nextSample += SAMPLE_INTERVAL
        }
        lastInput = time
        lastMagnitude = magnitude
    }

    fun cadence(time: Long): Double? = confirmedCadence.takeIf {
        energetic && confirmedAt > 0L && time - confirmedAt in 0..2_000_000_000L && hasRecentInput(time)
    }

    fun hasRecentInput(time: Long): Boolean = lastSample > 0L && time - lastSample in 0..MAX_INPUT_GAP

    private fun append(time: Long, magnitude: Double) {
        lastSample = time
        samples.addLast(magnitude)
        if (samples.size > WINDOW_SAMPLES) samples.removeFirst()
        val cycleCadence = detectCycle(time, magnitude)
        if (samples.size < RECENT_SAMPLES) return
        val recent = samples.takeLast(RECENT_SAMPLES)
        val mean = recent.average()
        val deviation = sqrt(recent.sumOf { (it - mean) * (it - mean) } / recent.size)
        val current = samples.takeLast(8)
        val currentMean = current.average()
        val currentDeviation = sqrt(current.sumOf { (it - currentMean) * (it - currentMean) } / current.size)
        if (currentMean < 0.45 && currentDeviation < 0.25) {
            if (quietSinceNanos == 0L) quietSinceNanos = time
            lastQuietNanos = time
        } else {
            quietSinceNanos = 0L
        }
        energetic = mean in 0.8..8.0 && deviation in 0.3..5.0
        if (!energetic) {
            energeticSince = 0L
            candidateSince = 0L
        } else if (energeticSince == 0L) {
            energeticSince = time
        }

        if (cycleCadence != null && energetic && currentMean >= 0.6 &&
            isSmoothWalkingSignal(samples.toDoubleArray(), maximumRoughness = 1.2)
        ) confirm(time, cycleCadence, "cycles")
        if (samples.size < WINDOW_SAMPLES || time - lastEvaluation < 200_000_000L) return
        lastEvaluation = time
        if (!energetic || currentMean < 0.6 || time - energeticSince < 1_600_000_000L) return

        val values = samples.toDoubleArray()
        if (!isSmoothWalkingSignal(values)) {
            candidateSince = 0L
            return
        }
        val lag = (9..30).maxBy { correlation(values, it) }
        var cadence = 25.0 / lag
        if (cadence < 1.4) cadence *= 2.0
        if (correlation(values, lag) < 0.45) {
            candidateSince = 0L
            return
        }
        if (candidateSince == 0L || abs(cadence - candidateCadence) > 0.25 * candidateCadence) {
            candidateSince = time
        }
        candidateCadence = cadence
        if (time - candidateSince >= 400_000_000L) confirm(time, cadence, "periodicity")
    }

    private fun confirm(time: Long, cadence: Double, method: String) {
        if (cadence(time) == null && isMotionFading()) return
        confirmedAt = time
        confirmedCadence = cadence
        evidence = method
    }

    private fun isMotionFading(): Boolean {
        if (samples.size < ONSET_HISTORY_SAMPLES) return false
        val recentStart = samples.size - ONSET_RECENT_SAMPLES
        val recent = samples.subList(recentStart, samples.size).average()
        val preceding = samples.subList(samples.size - ONSET_HISTORY_SAMPLES, recentStart).average()
        return recent < preceding * ONSET_MOTION_RATIO
    }

    private fun detectCycle(time: Long, magnitude: Double): Double? {
        smoothedMagnitude += (1.0 - exp(-0.04 / 0.06)) * (magnitude - smoothedMagnitude)
        magnitudeBaseline += (1.0 - exp(-0.04 / 0.8)) * (smoothedMagnitude - magnitudeBaseline)
        val prominence = maxOf(0.3, 0.22 * magnitudeBaseline)
        if (!rising) {
            trough = minOf(trough, smoothedMagnitude)
            if (smoothedMagnitude - trough >= prominence && smoothedMagnitude >= 0.8) {
                rising = true
                crest = smoothedMagnitude
                crestTime = time
            }
            return null
        }
        if (smoothedMagnitude > crest) {
            crest = smoothedMagnitude
            crestTime = time
        }
        if (crest - smoothedMagnitude < prominence) return null
        rising = false
        trough = smoothedMagnitude
        peaks.addLast(Peak(crestTime, crest))
        if (peaks.size > 3) peaks.removeFirst()
        if (peaks.size < 3 || time - crestTime > 250_000_000L) return null
        val firstInterval = (peaks[1].time - peaks[0].time) / 1e9
        val secondInterval = (peaks[2].time - peaks[1].time) / 1e9
        val interval = (firstInterval + secondInterval) / 2.0
        if (firstInterval !in 0.32..1.2 || secondInterval !in 0.32..1.2 ||
            firstInterval + secondInterval < 0.8 || abs(firstInterval - interval) > 0.2 * interval ||
            peaks.maxOf { it.magnitude } > 3.0 * peaks.minOf { it.magnitude }
        ) return null
        val cadence = 1.0 / interval
        return if (cadence < 1.4) cadence * 2.0 else cadence
    }

    private fun isSmoothWalkingSignal(values: DoubleArray, maximumRoughness: Double = 0.9): Boolean {
        if (inputSamples.size < 16 || roughness(inputSamples.map { it.magnitude }.toDoubleArray()) > 1.2) {
            return false
        }
        if (roughness(values) > maximumRoughness) return false
        val correlations = DoubleArray(9) { lag -> if (lag == 0) 1.0 else correlation(values, lag) }
        return !(2..7).any {
            correlations[it] > 0.8 && correlations[it] >= correlations[it - 1] &&
                correlations[it] >= correlations[it + 1]
        }
    }

    private fun roughness(values: DoubleArray): Double {
        val windowMean = values.average()
        val variation = values.sumOf { (it - windowMean) * (it - windowMean) }
        var adjacentVariation = 0.0
        for (i in 1 until values.size) adjacentVariation += (values[i] - values[i - 1]).let { it * it }
        return if (variation > 1e-8) adjacentVariation / variation else Double.POSITIVE_INFINITY
    }

    private fun correlation(values: DoubleArray, lag: Int): Double {
        val count = values.size - lag
        var first = 0.0
        var second = 0.0
        for (i in 0 until count) {
            first += values[i]
            second += values[i + lag]
        }
        first /= count
        second /= count
        var cross = 0.0
        var firstVariance = 0.0
        var secondVariance = 0.0
        for (i in 0 until count) {
            val a = values[i] - first
            val b = values[i + lag] - second
            cross += a * b
            firstVariance += a * a
            secondVariance += b * b
        }
        val denominator = sqrt(firstVariance * secondVariance)
        return if (denominator > 1e-8) cross / denominator else 0.0
    }

    fun reset() {
        samples.clear()
        inputSamples.clear()
        lastInput = 0L
        lastMagnitude = 0.0
        nextSample = 0L
        lastSample = 0L
        lastEvaluation = 0L
        energeticSince = 0L
        candidateSince = 0L
        candidateCadence = 0.0
        confirmedAt = 0L
        confirmedCadence = 0.0
        energetic = false
        peaks.clear()
        smoothedMagnitude = 0.0
        magnitudeBaseline = 0.0
        rising = false
        trough = 0.0
        crest = 0.0
        crestTime = 0L
        evidence = "none"
        quietSinceNanos = 0L
        lastQuietNanos = 0L
    }

    private companion object {
        const val SAMPLE_INTERVAL = 40_000_000L
        const val MAX_INPUT_GAP = 200_000_000L
        const val WINDOW_SAMPLES = 61
        const val RECENT_SAMPLES = 16
        const val ONSET_RECENT_SAMPLES = 5
        const val ONSET_HISTORY_SAMPLES = 20
        const val ONSET_MOTION_RATIO = 0.7
    }
}
