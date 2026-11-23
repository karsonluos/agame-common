package com.robining.games.trajectory.style

import com.robining.games.trajectory.geom.GeoMath
import com.robining.games.trajectory.model.GeoPoint
import com.robining.games.trajectory.model.TrajectoryPoint
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

public enum class RouteGradientMode {
    NONE,
    SPEED,
    ALTITUDE,
}

public data class RouteMetricRange(
    public val low: Double,
    public val span: Double,
)

public data class RouteGradientSample(
    public val metricValue: Double?,
    public val progress: Double,
)

/** Contiguous same-color vertex index span `[startIndex, endIndex]` (adjacent chunks share endpoints). */
public data class RouteGradientChunk(
    public val startIndex: Int,
    public val endIndex: Int,
    public val colorArgb: Int,
)

/** Fractional edge-length stroke span used for played-prefix recoloring on span-based renderers (Google/AMap). */
public data class RouteStrokeSpan(
    public val colorArgb: Int,
    public val segments: Double,
)

/**
 * Pure-Kotlin route gradient color scale, metric range validation, hue smoothing,
 * adaptive chunking, and playback prefix recoloring.
 */
public object RouteColorScale {
    public const val PLAYED_ROUTE_GRAY_ARGB: Int = 0xFF8E8E93.toInt()
    public const val MAX_GRADIENT_CHUNKS: Int = 400
    public const val MIN_SPEED_GRADIENT_SPAN_MPS: Double = 0.5 / 3.6
    public const val MIN_ALTITUDE_GRADIENT_SPAN_METERS: Double = 1.0
    private const val GRADIENT_HUE_STEP = 0.5

    /** Computes usable metric range for [mode], returning null if data is absent or flat below minimum span. */
    public fun metricRange(
        points: List<TrajectoryPoint>,
        mode: RouteGradientMode,
    ): RouteMetricRange? {
        if (mode == RouteGradientMode.NONE) return null
        val minimumSpan = when (mode) {
            RouteGradientMode.SPEED -> MIN_SPEED_GRADIENT_SPAN_MPS
            RouteGradientMode.ALTITUDE -> MIN_ALTITUDE_GRADIENT_SPAN_METERS
            RouteGradientMode.NONE -> return null
        }
        var low = Double.POSITIVE_INFINITY
        var high = Double.NEGATIVE_INFINITY
        for (point in points) {
            val value = metricValue(point, mode) ?: continue
            low = minOf(low, value)
            high = maxOf(high, value)
        }
        if (!low.isFinite() || !high.isFinite()) return null
        val span = high - low
        if (!span.isFinite() || span < minimumSpan) return null
        return RouteMetricRange(low, span)
    }

    /** Extracts the validated metric in SI units (`m/s` for speed, `m` for altitude). */
    public fun metricValue(point: TrajectoryPoint, mode: RouteGradientMode): Double? = when (mode) {
        RouteGradientMode.NONE -> null
        RouteGradientMode.SPEED -> point.speedMetersPerSecond?.takeIf { it.isFinite() && it >= 0.0 }
        RouteGradientMode.ALTITUDE -> point.altitudeMeters?.takeIf { it.isFinite() }
    }

    /** Builds up to ~66 evenly strided metric samples along a segment with normalized progress `[0.0, 1.0]`. */
    public fun gradientSamples(
        points: List<TrajectoryPoint>,
        mode: RouteGradientMode,
    ): List<RouteGradientSample> {
        if (points.size < 2 || mode == RouteGradientMode.NONE) return emptyList()
        val distances = DoubleArray(points.size)
        for (i in 1 until points.size) {
            distances[i] = distances[i - 1] + GeoMath.distanceMeters(
                points[i - 1].latitude, points[i - 1].longitude,
                points[i].latitude, points[i].longitude,
            )
        }
        val total = distances.last().takeIf { it > 0.0 } ?: 1.0
        val stride = ((points.size - 1) / 64).coerceAtLeast(1)
        val samples = ArrayList<RouteGradientSample>(66)
        var index = 0
        while (index < points.lastIndex) {
            samples += RouteGradientSample(metricValue(points[index], mode), distances[index] / total)
            index += stride
        }
        samples += RouteGradientSample(metricValue(points.last(), mode), 1.0)
        return samples
    }

    /**
     * Maps metric value to hue in degrees:
     * - [RouteGradientMode.SPEED]: Red (`0°`) → Green (`120°`)
     * - [RouteGradientMode.ALTITUDE]: Blue (`240°`) → Green (`120°`)
     */
    public fun gradientHue(
        mode: RouteGradientMode,
        value: Double?,
        low: Double,
        span: Double,
    ): Double {
        val valid = value != null && value.isFinite() && (mode != RouteGradientMode.SPEED || value >= 0.0)
        val fraction = if (valid && span > 0.0) ((value - low) / span).coerceIn(0.0, 1.0) else 0.0
        return if (mode == RouteGradientMode.SPEED) 120.0 * fraction else 240.0 - 120.0 * fraction
    }

    public fun gradientColorArgb(
        mode: RouteGradientMode,
        value: Double?,
        low: Double,
        span: Double,
    ): Int = hsvToArgb(gradientHue(mode, value, low, span))

    /** Pure-Kotlin HSV (`hue` in `[0, 360]`, `saturation`/`value` in `[0, 1]`) to opaque ARGB int. */
    public fun hsvToArgb(
        hueDegrees: Double,
        saturation: Double = 1.0,
        value: Double = 1.0,
    ): Int {
        val h = hueDegrees.coerceIn(0.0, 360.0) % 360.0
        val s = saturation.coerceIn(0.0, 1.0)
        val v = value.coerceIn(0.0, 1.0)
        val c = v * s
        val x = c * (1.0 - abs((h / 60.0) % 2.0 - 1.0))
        val m = v - c
        val (r1, g1, b1) = when (floor(h / 60.0).toInt()) {
            0 -> Triple(c, x, 0.0)
            1 -> Triple(x, c, 0.0)
            2 -> Triple(0.0, c, x)
            3 -> Triple(0.0, x, c)
            4 -> Triple(x, 0.0, c)
            else -> Triple(c, 0.0, x)
        }
        val r = ((r1 + m) * 255.0).roundToInt().coerceIn(0, 255)
        val g = ((g1 + m) * 255.0).roundToInt().coerceIn(0, 255)
        val b = ((b1 + m) * 255.0).roundToInt().coerceIn(0, 255)
        return (0xFF shl 24) or (r shl 16) or (g shl 8) or b
    }

    /**
     * Generates adaptive solid-color vertex chunks approximating a smooth gradient for
     * span/segment-based map renderers (Google Maps `StyleSpan`, AMap segmented polylines).
     */
    public fun gradientChunks(
        coordinates: List<GeoPoint>,
        samples: List<RouteGradientSample>,
        mode: RouteGradientMode,
        low: Double,
        span: Double,
        maxChunks: Int = MAX_GRADIENT_CHUNKS,
    ): List<RouteGradientChunk> {
        if (coordinates.size < 2 || mode == RouteGradientMode.NONE) return emptyList()
        if (samples.isEmpty()) {
            return listOf(RouteGradientChunk(0, coordinates.lastIndex, gradientColorArgb(mode, null, low, span)))
        }
        val safeMaxChunks = maxChunks.coerceAtLeast(1)
        val hues = routeHues(coordinates, samples, mode, low, span)
        var step = GRADIENT_HUE_STEP
        var chunks = buildChunks(hues, step, safeMaxChunks)
        while (chunks == null && step < 60.0) {
            step *= 2.0
            chunks = buildChunks(hues, step, safeMaxChunks)
        }
        if (chunks != null) return chunks
        val stride = ((coordinates.size - 1) / safeMaxChunks.toDouble()).toInt().coerceAtLeast(1)
        val result = mutableListOf<RouteGradientChunk>()
        var index = 0
        while (index < coordinates.lastIndex) {
            val end = (index + stride).coerceAtMost(coordinates.lastIndex)
            result += RouteGradientChunk(index, end, hsvToArgb((hues[index] + hues[end]) / 2.0))
            index = end
        }
        return result
    }

    /** Replaces the played prefix in fractional edge units while preserving remaining span boundaries. */
    public fun grayPlayedPrefix(
        spans: List<RouteStrokeSpan>,
        playedEdges: Double,
        playedColorArgb: Int = PLAYED_ROUTE_GRAY_ARGB,
    ): List<RouteStrokeSpan> {
        if (playedEdges <= 0.0 || spans.isEmpty()) return spans
        val prefix = playedEdges.coerceAtMost(spans.sumOf { it.segments })
        return buildList {
            add(RouteStrokeSpan(playedColorArgb, prefix))
            var remaining = prefix
            for (span in spans) {
                if (remaining < span.segments) {
                    add(if (remaining == 0.0) span else span.copy(segments = span.segments - remaining))
                }
                remaining = (remaining - span.segments).coerceAtLeast(0.0)
            }
        }
    }

    private fun routeHues(
        coordinates: List<GeoPoint>,
        samples: List<RouteGradientSample>,
        mode: RouteGradientMode,
        low: Double,
        span: Double,
    ): DoubleArray {
        val size = coordinates.size
        val cumulative = DoubleArray(size)
        for (i in 1 until size) {
            cumulative[i] = cumulative[i - 1] + GeoMath.distanceMeters(
                coordinates[i - 1].latitude, coordinates[i - 1].longitude,
                coordinates[i].latitude, coordinates[i].longitude,
            )
        }
        val total = cumulative.last().takeIf { it > 0.0 } ?: 1.0
        val raw = DoubleArray(size)
        var cursor = 0
        for (i in 0 until size) {
            val progress = cumulative[i] / total
            while (cursor < samples.lastIndex && samples[cursor + 1].progress <= progress) cursor++
            val before = samples[cursor]
            val after = samples[(cursor + 1).coerceAtMost(samples.lastIndex)]
            val progressSpan = after.progress - before.progress
            val t = if (progressSpan <= 0.0) 0.0 else ((progress - before.progress) / progressSpan).coerceIn(0.0, 1.0)
            val a = before.metricValue
            val b = after.metricValue
            val value = when {
                a != null && b != null -> a + (b - a) * t
                a != null -> a
                b != null -> b
                else -> null
            }
            raw[i] = gradientHue(mode, value, low, span)
        }
        return smoothHues(raw)
    }

    private fun smoothHues(hues: DoubleArray): DoubleArray {
        if (hues.size < 5) return hues
        val out = DoubleArray(hues.size)
        val radius = 2
        for (i in hues.indices) {
            var sum = 0.0
            var count = 0
            for (j in (i - radius).coerceAtLeast(0)..(i + radius).coerceAtMost(hues.lastIndex)) {
                sum += hues[j]
                count++
            }
            out[i] = sum / count
        }
        out[0] = hues[0]
        out[hues.lastIndex] = hues[hues.lastIndex]
        return out
    }

    private fun buildChunks(
        hues: DoubleArray,
        step: Double,
        maxChunks: Int,
    ): List<RouteGradientChunk>? {
        val result = ArrayList<RouteGradientChunk>()
        var start = 0
        while (start < hues.lastIndex) {
            var end = start + 1
            while (end < hues.lastIndex && abs(hues[end] - hues[start]) < step) end++
            var sum = 0.0
            for (i in start..end) sum += hues[i]
            result += RouteGradientChunk(start, end, hsvToArgb(sum / (end - start + 1)))
            if (result.size > maxChunks) return null
            start = end
        }
        return result
    }
}
