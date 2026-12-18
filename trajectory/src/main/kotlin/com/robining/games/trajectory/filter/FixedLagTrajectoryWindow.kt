package com.robining.games.trajectory.filter

import com.robining.games.trajectory.geom.GeoMath
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Input sample fed into [FixedLagTrajectoryWindow] (pure Kotlin/JVM, platform-independent).
 */
public data class WindowTrackSample(
    public val latitude: Double,
    public val longitude: Double,
    public val altitude: Double = 99_999_999.0,
    public val speedMetersPerSecond: Double = -1.0,
    public val courseDegrees: Double = 0.0,
    public val horizontalAccuracyMeters: Double = -1.0,
    public val verticalAccuracyMeters: Double = -1.0,
    public val speedAccuracyMetersPerSecond: Double = -1.0,
    public val courseAccuracyDegrees: Double = -1.0,
    public val timestampMillis: Long = 0L,
    public val elapsedRealtimeMillis: Long = 0L,
)

/**
 * Committed or provisional vertex emitted by [FixedLagTrajectoryWindow].
 */
public data class WindowPoint(
    public val latitude: Double,
    public val longitude: Double,
    public val altitude: Double = 99_999_999.0,
    public val speedMetersPerSecond: Double = -1.0,
    public val courseDegrees: Double = 0.0,
    public val horizontalAccuracyMeters: Double = -1.0,
    public val verticalAccuracyMeters: Double = -1.0,
    public val speedAccuracyMetersPerSecond: Double = -1.0,
    public val courseAccuracyDegrees: Double = -1.0,
    public val timestampMillis: Long = 0L,
    public val elapsedRealtimeMillis: Long = 0L,
    public val distanceDeltaMeters: Double = 0.0,
    public val startsNewSegment: Boolean = false,
)

/**
 * Configuration for [FixedLagTrajectoryWindow].
 */
public data class FixedLagWindowOptions(
    /** Maximum retrospective smoothing lag in milliseconds (default 4000ms). */
    public val maxLagMs: Long = 4_000L,
    /** Maximum active entries held in the sliding window (default 6). */
    public val maxWindowPoints: Int = 6,
    /** Minimum adaptive commit distance floor in meters (default 2.0m). */
    public val minCommitDistanceMeters: Double = 2.0,
    /** Maximum adaptive commit distance ceiling in meters (default 8.0m). */
    public val maxCommitDistanceMeters: Double = 8.0,
    /** Minimum live preview polyline step in meters (default 0.5m). */
    public val minPreviewDistanceMeters: Double = 0.5,
    /** Base process acceleration standard deviation in m/s^2 (default 0.6). */
    public val accelerationSdMeters: Double = 0.6,
    /** Per-axis position observation standard deviation floor in meters (default 2.0m). */
    public val minPositionSdMeters: Double = 2.0,
    /** Per-axis position observation standard deviation ceiling in meters (default 50.0m). */
    public val maxPositionSdMeters: Double = 50.0,
)

/**
 * Output of a single [FixedLagTrajectoryWindow.push], [FixedLagTrajectoryWindow.tick], or
 * [FixedLagTrajectoryWindow.flush] step:
 * - [committed]: immutable finalized points slid out of the window (append to DB & distance).
 * - [provisional]: locally RTS-smoothed preview vertices currently inside the window (draw live on map).
 */
public data class WindowCommitResult(
    public val committed: List<WindowPoint> = emptyList(),
    public val provisional: List<WindowPoint> = emptyList(),
)

/**
 * Commit-behind fixed-lag RTS smoothing window for zero-latency live track drawing with
 * retrospective correction and WYSIWYG finalization.
 *
 * 1. Valid samples immediately enter the active window and produce RTS-smoothed [WindowCommitResult.provisional]
 *    points for lag-free live rendering.
 * 2. Recent 3-5s (up to 6 points) continuously refine backward as higher-accuracy fixes arrive and drop
 *    isolated single-frame round-trip spikes.
 * 3. Points aging past [FixedLagWindowOptions.maxLagMs] or [FixedLagWindowOptions.maxWindowPoints]
 *    finalize into [WindowCommitResult.committed] (append-only, never mutated afterward).
 * 4. Process noise and initial velocity variance adapt upward above 3.0 m/s so cycling/driving
 *    corners are not cut while slow walking stays jitter-free.
 */
public class FixedLagTrajectoryWindow(
    options: FixedLagWindowOptions = FixedLagWindowOptions(),
) {
    private data class WindowEntry(
        val sample: WindowTrackSample,
        val monoMs: Long,
        val startsNewSegment: Boolean,
        var confirmedMotion: Boolean,
        val forceCommit: Boolean,
    )

    private data class SmoothedCoord(
        val latitude: Double,
        val longitude: Double,
        val speedMetersPerSecond: Double,
    )

    private val maxLagMs: Long = options.maxLagMs
    private val maxWindowPoints: Int = options.maxWindowPoints
    private val minCommitDistanceMeters: Double = options.minCommitDistanceMeters
    private val maxCommitDistanceMeters: Double = options.maxCommitDistanceMeters
    private val minPreviewDistanceMeters: Double = options.minPreviewDistanceMeters
    private val accelerationSd: Double = options.accelerationSdMeters
    private val minPosSd: Double = options.minPositionSdMeters
    private val maxPosSd: Double = options.maxPositionSdMeters

    private var anchor: WindowTrackSample? = null
    private val entries: MutableList<WindowEntry> = mutableListOf()
    private var provisionalCache: List<WindowPoint> = emptyList()

    public val configuredMaxLagMs: Long
        get() = maxLagMs

    @Synchronized
    public fun hasEntries(): Boolean = entries.isNotEmpty()

    @Synchronized
    public fun hasConfirmedEntries(): Boolean = entries.any { it.confirmedMotion }

    @Synchronized
    public fun lastEntryMonoMs(): Long = entries.lastOrNull()?.monoMs ?: -1L

    /** Returns an immutable snapshot of the current smoothed preview tail. */
    @Synchronized
    public fun getProvisionalPoints(): List<WindowPoint> = provisionalCache.toList()

    /** Clears anchor and window state (new track / pause / full reset). */
    @Synchronized
    public fun reset() {
        anchor = null
        entries.clear()
        provisionalCache = emptyList()
    }

    /** Seeds the committed left anchor for the current segment and clears active entries. */
    @Synchronized
    public fun seedAnchor(sample: WindowTrackSample) {
        anchor = sample
        entries.clear()
        provisionalCache = emptyList()
    }

    /** Advances the left anchor without clearing active entries. */
    @Synchronized
    public fun updateAnchor(sample: WindowTrackSample) {
        anchor = sample
        rebuildProvisional()
    }

    /**
     * Pushes a validated sample into the sliding window.
     */
    @Synchronized
    public fun push(
        sample: WindowTrackSample,
        monoMs: Long,
        confirmedMotion: Boolean,
        startsNewSegment: Boolean,
        forceCommit: Boolean,
    ): WindowCommitResult {
        val committed = mutableListOf<WindowPoint>()

        if (startsNewSegment) {
            if (entries.isNotEmpty()) {
                committed += flushInternal(includeTentative = true).committed
            }
            anchor = null
        }

        if (entries.isNotEmpty() &&
            (forceCommit || monoMs - entries.last().monoMs > maxLagMs)
        ) {
            committed += flushInternal(includeTentative = entries.any { it.confirmedMotion }).committed
        }

        entries.add(
            WindowEntry(
                sample = sample,
                monoMs = monoMs,
                startsNewSegment = startsNewSegment,
                confirmedMotion = confirmedMotion,
                forceCommit = forceCommit,
            ),
        )

        // Once motion is confirmed, promote tentative start-up points inside the window so initial turns are preserved.
        if (confirmedMotion) {
            for (entry in entries) {
                entry.confirmedMotion = true
            }
        }

        removeWindowSpikes()
        val smoothed = smoothEntries()

        var consumeIndex = 0
        while (consumeIndex < entries.size) {
            val head = entries[consumeIndex]
            val remaining = entries.size - consumeIndex
            val lagMs = monoMs - head.monoMs
            val expired = lagMs >= maxLagMs || remaining > maxWindowPoints
            val matureByLag = head.confirmedMotion && expired

            if (!head.forceCommit && !matureByLag) {
                if (!head.confirmedMotion && expired) {
                    consumeIndex++
                    continue
                }
                break
            }

            val coord = smoothed[consumeIndex]
            val committedPt = tryCommitEntry(head, coord, head.forceCommit || head.startsNewSegment)
            if (committedPt != null) {
                committed.add(committedPt)
            }
            consumeIndex++
        }

        if (consumeIndex > 0) {
            entries.subList(0, consumeIndex).clear()
        }

        rebuildProvisional()
        return WindowCommitResult(
            committed = committed,
            provisional = provisionalCache.toList(),
        )
    }

    /**
     * Periodic heartbeat (recommended 1 Hz): finalizes confirmed points when no new fix arrives
     * for [FixedLagWindowOptions.maxLagMs], or drops unconfirmed stationary micro-drift.
     */
    @Synchronized
    public fun tick(nowMonoMs: Long): WindowCommitResult {
        if (entries.isEmpty()) {
            return WindowCommitResult()
        }
        val lastMono = entries.last().monoMs
        if (nowMonoMs - lastMono < maxLagMs) {
            return WindowCommitResult(provisional = provisionalCache.toList())
        }
        if (entries.any { it.confirmedMotion }) {
            return flushInternal(includeTentative = true)
        }
        entries.clear()
        provisionalCache = emptyList()
        return WindowCommitResult()
    }

    /**
     * Discards unconfirmed tentative micro-drift when stationary state is confirmed.
     */
    @Synchronized
    public fun discardTentative(): List<WindowPoint> {
        if (entries.isEmpty() || entries.any { it.confirmedMotion }) {
            return provisionalCache.toList()
        }
        entries.clear()
        provisionalCache = emptyList()
        return emptyList()
    }

    /**
     * Explicitly finalizes the current window (pause, stop, background without permission, or pre-gap flush).
     */
    @Synchronized
    public fun flush(includeTentative: Boolean = true): WindowCommitResult = flushInternal(includeTentative)

    private fun flushInternal(includeTentative: Boolean): WindowCommitResult {
        if (entries.isEmpty()) {
            provisionalCache = emptyList()
            return WindowCommitResult()
        }
        if (!includeTentative && entries.none { it.confirmedMotion }) {
            entries.clear()
            provisionalCache = emptyList()
            return WindowCommitResult()
        }

        removeWindowSpikes()
        val smoothed = smoothEntries()
        val committed = mutableListOf<WindowPoint>()
        for (i in entries.indices) {
            val entry = entries[i]
            if (!includeTentative && !entry.confirmedMotion) {
                continue
            }
            val isLast = i == entries.lastIndex
            val coord = smoothed[i]
            val forceTail = entry.forceCommit || entry.startsNewSegment ||
                (isLast && distanceFromAnchor(coord.latitude, coord.longitude) >= minPreviewDistanceMeters)
            val pt = tryCommitEntry(entry, coord, forceTail)
            if (pt != null) {
                committed.add(pt)
            }
        }

        entries.clear()
        provisionalCache = emptyList()
        return WindowCommitResult(committed = committed)
    }

    private fun tryCommitEntry(entry: WindowEntry, coord: SmoothedCoord, force: Boolean): WindowPoint? {
        val prev = anchor
        if (prev == null || entry.startsNewSegment) {
            val committed = toWindowPoint(entry.sample, coord.latitude, coord.longitude, 0.0, true)
            anchor = entry.sample.copy(latitude = coord.latitude, longitude = coord.longitude)
            return committed
        }

        val dist = GeoMath.distanceMeters(prev.latitude, prev.longitude, coord.latitude, coord.longitude)
        if (!force) {
            val threshold = adaptiveThreshold(prev.horizontalAccuracyMeters, entry.sample.horizontalAccuracyMeters)
            if (dist < threshold && dist < MOTION_OVERRIDE_METERS) {
                return null
            }
        }

        val committed = toWindowPoint(entry.sample, coord.latitude, coord.longitude, dist, false)
        anchor = entry.sample.copy(latitude = coord.latitude, longitude = coord.longitude)
        return committed
    }

    private fun rebuildProvisional() {
        if (entries.isEmpty()) {
            provisionalCache = emptyList()
            return
        }
        val smoothed = smoothEntries()
        val out = mutableListOf<WindowPoint>()
        var prevLat = anchor?.latitude ?: Double.NaN
        var prevLng = anchor?.longitude ?: Double.NaN

        for (i in entries.indices) {
            val entry = entries[i]
            val coord = smoothed[i]
            val isLast = i == entries.lastIndex
            val dist = if (prevLat.isFinite() && prevLng.isFinite()) {
                GeoMath.distanceMeters(prevLat, prevLng, coord.latitude, coord.longitude)
            } else {
                0.0
            }
            if (prevLat.isFinite() && !entry.startsNewSegment && dist < minPreviewDistanceMeters) {
                if (!isLast || out.isEmpty()) {
                    continue
                }
            }
            out.add(
                toWindowPoint(
                    sample = entry.sample,
                    lat = coord.latitude,
                    lng = coord.longitude,
                    distanceDeltaMeters = dist,
                    startsNewSegment = entry.startsNewSegment && out.isEmpty() && anchor == null,
                ),
            )
            prevLat = coord.latitude
            prevLng = coord.longitude
        }
        provisionalCache = out
    }

    /** Drops isolated single-frame round-trip spikes inside the window (never drops tail or forceCommit). */
    private fun removeWindowSpikes() {
        if (entries.size < 2) return
        val totalNodes = (if (anchor != null) 1 else 0) + entries.size
        if (totalNodes < 3) return
        val keep = BooleanArray(entries.size) { true }
        for (i in 0 until entries.size - 1) {
            val cur = entries[i]
            if (cur.forceCommit || cur.startsNewSegment) continue
            val prevSample = if (i == 0) anchor else entries[i - 1].sample
            val prevMono = if (i == 0) (anchor?.elapsedRealtimeMillis ?: -1L) else entries[i - 1].monoMs
            if (prevSample == null) continue
            val next = entries[i + 1]
            if (next.startsNewSegment) continue
            val before = GeoMath.distanceMeters(
                prevSample.latitude, prevSample.longitude, cur.sample.latitude, cur.sample.longitude,
            )
            val after = GeoMath.distanceMeters(
                cur.sample.latitude, cur.sample.longitude, next.sample.latitude, next.sample.longitude,
            )
            val direct = GeoMath.distanceMeters(
                prevSample.latitude, prevSample.longitude, next.sample.latitude, next.sample.longitude,
            )
            val longest = max(before, after)
            if (longest < 20.0 || direct >= longest * 0.35) continue
            val detour = before + after - direct
            val spanMs = if (prevMono > 0L) {
                next.monoMs - prevMono
            } else {
                next.sample.timestampMillis - prevSample.timestampMillis
            }
            if (spanMs in 1..15_000L && detour > 30.0 && (before + after) / (spanMs / 1000.0) > 12.0) {
                keep[i] = false
            }
        }
        if (keep.any { !it }) {
            val filtered = entries.filterIndexed { index, _ -> keep[index] }
            entries.clear()
            entries.addAll(filtered)
        }
    }

    /**
     * 4-state constant-velocity forward Kalman filter + RTS backward smoother over `[anchor?, ...entries]`.
     */
    private fun smoothEntries(): List<SmoothedCoord> {
        val n = entries.size
        if (n == 0) return emptyList()
        val currentAnchor = anchor
        val hasAnchor = currentAnchor != null && !entries[0].startsNewSegment
        val count = if (hasAnchor) n + 1 else n
        val originLat = if (hasAnchor) currentAnchor.latitude else entries[0].sample.latitude
        val originLng = if (hasAnchor) currentAnchor.longitude else entries[0].sample.longitude
        val cosOrigin = max(0.001, cos(originLat * DEG_TO_RAD))

        fun toX(lng: Double): Double {
            val deltaLng = ((lng - originLng + 540.0) % 360.0) - 180.0
            return deltaLng * DEG_TO_RAD * EARTH_RADIUS_METERS * cosOrigin
        }

        fun toY(lat: Double): Double = (lat - originLat) * DEG_TO_RAD * EARTH_RADIUS_METERS

        fun toLat(y: Double): Double = (originLat + (y / EARTH_RADIUS_METERS) * RAD_TO_DEG).coerceIn(-90.0, 90.0)

        fun toLng(x: Double): Double {
            val dLng = (x / (EARTH_RADIUS_METERS * cosOrigin)) * RAD_TO_DEG
            return ((originLng + dLng + 540.0) % 360.0) - 180.0
        }

        val nodeSamples = ArrayList<WindowTrackSample>(count)
        val nodeTimes = LongArray(count)
        var cursor = 0
        if (hasAnchor) {
            nodeSamples.add(currentAnchor)
            nodeTimes[cursor++] = if (currentAnchor.elapsedRealtimeMillis > 0L) {
                currentAnchor.elapsedRealtimeMillis
            } else {
                currentAnchor.timestampMillis
            }
        }
        for (i in 0 until n) {
            nodeSamples.add(entries[i].sample)
            nodeTimes[cursor++] = entries[i].monoMs
        }

        var maxSpeedPrior = 0.0
        for (i in 0 until count) {
            val spd = nodeSamples[i].speedMetersPerSecond
            if (spd.isFinite() && spd > maxSpeedPrior && spd <= 60.0) {
                maxSpeedPrior = spd
            }
            if (i > 0) {
                val segDt = (nodeTimes[i] - nodeTimes[i - 1]) / 1000.0
                if (segDt.isFinite() && segDt in MIN_DT_SECONDS..MAX_DT_SECONDS) {
                    val chordSpd = GeoMath.distanceMeters(
                        nodeSamples[i - 1].latitude, nodeSamples[i - 1].longitude,
                        nodeSamples[i].latitude, nodeSamples[i].longitude,
                    ) / segDt
                    if (chordSpd.isFinite() && chordSpd > maxSpeedPrior && chordSpd <= 60.0) {
                        maxSpeedPrior = chordSpd
                    }
                }
            }
        }
        val initVelVar = max(BASE_VELOCITY_VARIANCE, (maxSpeedPrior + 3.0) * (maxSpeedPrior + 3.0))
        val adaptiveAccelSd = if (maxSpeedPrior <= ADAPTIVE_ACCEL_START_SPEED_MPS) {
            accelerationSd
        } else {
            min(
                MAX_ADAPTIVE_ACCELERATION_SD_METERS,
                accelerationSd + (maxSpeedPrior - ADAPTIVE_ACCEL_START_SPEED_MPS) * ADAPTIVE_ACCEL_SLOPE,
            )
        }

        var state = DoubleArray(STATE_SIZE)
        val initPosVar = if (hasAnchor) {
            ANCHOR_PIN_VARIANCE
        } else {
            val sd = positionSd(nodeSamples[0].horizontalAccuracyMeters)
            sd * sd
        }
        var cov = doubleArrayOf(
            initPosVar, 0.0, 0.0, 0.0,
            0.0, initPosVar, 0.0, 0.0,
            0.0, 0.0, initVelVar, 0.0,
            0.0, 0.0, 0.0, initVelVar,
        )

        val filteredStates = ArrayList<DoubleArray>(count)
        val filteredCovs = ArrayList<DoubleArray>(count)
        val predictedStates = ArrayList<DoubleArray>(count)
        val predictedCovs = ArrayList<DoubleArray>(count)
        val transitions = ArrayList<DoubleArray>(count)

        filteredStates.add(state.copyOf())
        filteredCovs.add(cov.copyOf())
        predictedStates.add(state.copyOf())
        predictedCovs.add(cov.copyOf())
        transitions.add(cvTransition(1.0))

        for (i in 1 until count) {
            val rawDt = (nodeTimes[i] - nodeTimes[i - 1]) / 1000.0
            val dt = (if (rawDt.isFinite() && rawDt > 0.0) rawDt else 1.0).coerceIn(MIN_DT_SECONDS, MAX_DT_SECONDS)
            val f = cvTransition(dt)
            transitions.add(f)

            val predState = doubleArrayOf(
                state[0] + dt * state[2],
                state[1] + dt * state[3],
                state[2],
                state[3],
            )
            val fp = mulMat(f, STATE_SIZE, STATE_SIZE, cov, STATE_SIZE)
            val fpft = mulMatT(fp, STATE_SIZE, STATE_SIZE, f, STATE_SIZE)
            val q = cvProcessNoise(dt, adaptiveAccelSd)
            val predCov = DoubleArray(16) { k -> fpft[k] + q[k] }
            predictedStates.add(predState.copyOf())
            predictedCovs.add(predCov.copyOf())

            val measX = toX(nodeSamples[i].longitude)
            val measY = toY(nodeSamples[i].latitude)
            val sigma = positionSd(nodeSamples[i].horizontalAccuracyMeters)
            val rVar = sigma * sigma

            val s00 = predCov[0] + rVar
            val s01 = predCov[1]
            val s10 = predCov[4]
            val s11 = predCov[5] + rVar
            val det = s00 * s11 - s01 * s10
            if (abs(det) >= 1e-12) {
                val inv00 = s11 / det
                val inv01 = -s01 / det
                val inv10 = -s10 / det
                val inv11 = s00 / det

                val gain = DoubleArray(8)
                for (row in 0 until 4) {
                    val p0 = predCov[row * 4]
                    val p1 = predCov[row * 4 + 1]
                    gain[row * 2] = p0 * inv00 + p1 * inv10
                    gain[row * 2 + 1] = p0 * inv01 + p1 * inv11
                }
                val innovX = measX - predState[0]
                val innovY = measY - predState[1]
                state = doubleArrayOf(
                    predState[0] + gain[0] * innovX + gain[1] * innovY,
                    predState[1] + gain[2] * innovX + gain[3] * innovY,
                    predState[2] + gain[4] * innovX + gain[5] * innovY,
                    predState[3] + gain[6] * innovX + gain[7] * innovY,
                )
                val iKh = doubleArrayOf(
                    1.0 - gain[0], -gain[1], 0.0, 0.0,
                    -gain[2], 1.0 - gain[3], 0.0, 0.0,
                    -gain[4], -gain[5], 1.0, 0.0,
                    -gain[6], -gain[7], 0.0, 1.0,
                )
                val left = mulMat(iKh, 4, 4, predCov, 4)
                val joseph = mulMatT(left, 4, 4, iKh, 4)
                val nextCov = DoubleArray(16)
                for (r in 0 until 4) {
                    for (c in 0 until 4) {
                        val krkt = (gain[r * 2] * gain[c * 2] + gain[r * 2 + 1] * gain[c * 2 + 1]) * rVar
                        nextCov[r * 4 + c] = joseph[r * 4 + c] + krkt
                    }
                }
                cov = nextCov
            } else {
                state = predState
                cov = predCov
            }

            filteredStates.add(state.copyOf())
            filteredCovs.add(cov.copyOf())
        }

        val minSmoothIndex = if (hasAnchor) 1 else 0
        for (i in count - 2 downTo minSmoothIndex) {
            val ft = transposeMat(transitions[i + 1], STATE_SIZE, STATE_SIZE)
            val pFt = mulMat(filteredCovs[i], STATE_SIZE, STATE_SIZE, ft, STATE_SIZE)
            val invPred = invertMat4(predictedCovs[i + 1]) ?: continue
            val cGain = mulMat(pFt, STATE_SIZE, STATE_SIZE, invPred, STATE_SIZE)
            for (row in 0 until STATE_SIZE) {
                var corr = 0.0
                for (col in 0 until STATE_SIZE) {
                    corr += cGain[row * STATE_SIZE + col] * (filteredStates[i + 1][col] - predictedStates[i + 1][col])
                }
                filteredStates[i][row] += corr
            }
            val cpc = mulMat(cGain, STATE_SIZE, STATE_SIZE, predictedCovs[i + 1], STATE_SIZE)
            val cpcct = mulMatT(cpc, STATE_SIZE, STATE_SIZE, cGain, STATE_SIZE)
            val cfs = mulMat(cGain, STATE_SIZE, STATE_SIZE, filteredCovs[i + 1], STATE_SIZE)
            val cfsct = mulMatT(cfs, STATE_SIZE, STATE_SIZE, cGain, STATE_SIZE)
            for (k in 0 until 16) {
                filteredCovs[i][k] = filteredCovs[i][k] + cfsct[k] - cpcct[k]
            }
        }

        val startIdx = if (hasAnchor) 1 else 0
        val output = ArrayList<SmoothedCoord>(n)
        for (i in startIdx until count) {
            val s = filteredStates[i]
            val lat = toLat(s[1])
            val lng = toLng(s[0])
            val speed = sqrt(s[2] * s[2] + s[3] * s[3])
            output.add(
                SmoothedCoord(
                    latitude = if (lat.isFinite()) lat else nodeSamples[i].latitude,
                    longitude = if (lng.isFinite()) lng else nodeSamples[i].longitude,
                    speedMetersPerSecond = if (speed.isFinite()) speed else 0.0,
                ),
            )
        }
        return output
    }

    private fun positionSd(accuracyMeters: Double): Double {
        val radius = if (accuracyMeters.isFinite() && accuracyMeters > 0.0) accuracyMeters else UNKNOWN_ACCURACY_METERS
        return (radius * CIRCULAR_RADIUS_TO_AXIAL_SIGMA).coerceIn(minPosSd, maxPosSd)
    }

    private fun adaptiveThreshold(prevAcc: Double, currAcc: Double): Double {
        val a = if (prevAcc.isFinite() && prevAcc > 0.0) prevAcc else minCommitDistanceMeters
        val b = if (currAcc.isFinite() && currAcc > 0.0) currAcc else minCommitDistanceMeters
        return max(minCommitDistanceMeters, min(min(a, b), maxCommitDistanceMeters))
    }

    private fun distanceFromAnchor(lat: Double, lng: Double): Double {
        val currentAnchor = anchor ?: return 0.0
        return GeoMath.distanceMeters(currentAnchor.latitude, currentAnchor.longitude, lat, lng)
    }

    private companion object {
        const val EARTH_RADIUS_METERS: Double = 6_371_000.0
        const val DEG_TO_RAD: Double = Math.PI / 180.0
        const val RAD_TO_DEG: Double = 180.0 / Math.PI
        const val STATE_SIZE: Int = 4
        const val MIN_DT_SECONDS: Double = 0.2
        const val MAX_DT_SECONDS: Double = 30.0
        const val CIRCULAR_RADIUS_TO_AXIAL_SIGMA: Double = 0.66
        const val UNKNOWN_ACCURACY_METERS: Double = 12.0
        const val MOTION_OVERRIDE_METERS: Double = 20.0
        const val MAX_ADAPTIVE_ACCELERATION_SD_METERS: Double = 4.5
        const val ADAPTIVE_ACCEL_START_SPEED_MPS: Double = 3.0
        const val ADAPTIVE_ACCEL_SLOPE: Double = 0.6
        const val ANCHOR_PIN_VARIANCE: Double = 0.25
        const val BASE_VELOCITY_VARIANCE: Double = 25.0

        fun toWindowPoint(
            sample: WindowTrackSample,
            lat: Double,
            lng: Double,
            distanceDeltaMeters: Double,
            startsNewSegment: Boolean,
        ): WindowPoint = WindowPoint(
            latitude = lat,
            longitude = lng,
            altitude = sample.altitude,
            speedMetersPerSecond = sample.speedMetersPerSecond,
            courseDegrees = sample.courseDegrees,
            horizontalAccuracyMeters = sample.horizontalAccuracyMeters,
            verticalAccuracyMeters = sample.verticalAccuracyMeters,
            speedAccuracyMetersPerSecond = sample.speedAccuracyMetersPerSecond,
            courseAccuracyDegrees = sample.courseAccuracyDegrees,
            timestampMillis = sample.timestampMillis,
            elapsedRealtimeMillis = sample.elapsedRealtimeMillis,
            distanceDeltaMeters = if (startsNewSegment) 0.0 else distanceDeltaMeters,
            startsNewSegment = startsNewSegment,
        )

        fun cvTransition(dt: Double): DoubleArray = doubleArrayOf(
            1.0, 0.0, dt, 0.0,
            0.0, 1.0, 0.0, dt,
            0.0, 0.0, 1.0, 0.0,
            0.0, 0.0, 0.0, 1.0,
        )

        fun cvProcessNoise(dt: Double, accelSd: Double): DoubleArray {
            val dt2 = dt * dt
            val dt3 = dt2 * dt
            val dt4 = dt2 * dt2
            val sd2 = accelSd * accelSd
            val qPos = sd2 * dt4 * 0.25
            val qCross = sd2 * dt3 * 0.5
            val qVel = sd2 * dt2
            return doubleArrayOf(
                qPos, 0.0, qCross, 0.0,
                0.0, qPos, 0.0, qCross,
                qCross, 0.0, qVel, 0.0,
                0.0, qCross, 0.0, qVel,
            )
        }

        fun mulMat(a: DoubleArray, aRows: Int, aCols: Int, b: DoubleArray, bCols: Int): DoubleArray {
            val out = DoubleArray(aRows * bCols)
            for (i in 0 until aRows) {
                for (j in 0 until bCols) {
                    var sum = 0.0
                    for (k in 0 until aCols) {
                        sum += a[i * aCols + k] * b[k * bCols + j]
                    }
                    out[i * bCols + j] = sum
                }
            }
            return out
        }

        fun mulMatT(a: DoubleArray, aRows: Int, aCols: Int, b: DoubleArray, bRows: Int): DoubleArray {
            val out = DoubleArray(aRows * bRows)
            for (i in 0 until aRows) {
                for (j in 0 until bRows) {
                    var sum = 0.0
                    for (k in 0 until aCols) {
                        sum += a[i * aCols + k] * b[j * aCols + k]
                    }
                    out[i * bRows + j] = sum
                }
            }
            return out
        }

        fun transposeMat(m: DoubleArray, rows: Int, cols: Int): DoubleArray {
            val out = DoubleArray(rows * cols)
            for (i in 0 until rows) {
                for (j in 0 until cols) {
                    out[j * rows + i] = m[i * cols + j]
                }
            }
            return out
        }

        fun invertMat4(matrix: DoubleArray): DoubleArray? {
            val aug = DoubleArray(32)
            for (i in 0 until 4) {
                for (j in 0 until 4) {
                    aug[i * 8 + j] = matrix[i * 4 + j]
                }
                aug[i * 8 + 4 + i] = 1.0
            }
            for (col in 0 until 4) {
                var pivotRow = col
                for (row in col + 1 until 4) {
                    if (abs(aug[row * 8 + col]) > abs(aug[pivotRow * 8 + col])) {
                        pivotRow = row
                    }
                }
                if (abs(aug[pivotRow * 8 + col]) < 1e-12) {
                    return null
                }
                if (pivotRow != col) {
                    for (k in 0 until 8) {
                        val tmp = aug[col * 8 + k]
                        aug[col * 8 + k] = aug[pivotRow * 8 + k]
                        aug[pivotRow * 8 + k] = tmp
                    }
                }
                val pivot = aug[col * 8 + col]
                for (k in 0 until 8) {
                    aug[col * 8 + k] /= pivot
                }
                for (row in 0 until 4) {
                    if (row == col) continue
                    val factor = aug[row * 8 + col]
                    if (factor == 0.0) continue
                    for (k in 0 until 8) {
                        aug[row * 8 + k] -= factor * aug[col * 8 + k]
                    }
                }
            }
            val inv = DoubleArray(16)
            for (i in 0 until 4) {
                for (j in 0 until 4) {
                    inv[i * 4 + j] = aug[i * 8 + 4 + j]
                }
            }
            return inv
        }
    }
}
