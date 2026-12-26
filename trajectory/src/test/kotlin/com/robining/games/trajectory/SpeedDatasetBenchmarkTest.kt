package com.robining.games.trajectory

import com.robining.games.trajectory.filter.TrajectoryPolicy
import com.robining.games.trajectory.filter.TrajectoryProcessor
import com.robining.games.trajectory.geom.GeoMath
import com.robining.games.trajectory.model.TrajectorySample
import com.robining.games.trajectory.speed.FusedRawFix
import com.robining.games.trajectory.speed.FusedSpeedTrackPipeline
import com.robining.games.trajectory.speed.LiveSpeedProcessor
import com.robining.games.trajectory.speed.SpeedObservationSource
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File
import java.io.FileInputStream
import java.util.Locale
import java.util.zip.GZIPInputStream
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure JVM replay benchmark running the exact 78 real-phone / vehicle / motorcycle / indoor
 * datasets shared with HarmonyOS `eval_50_benchmark.mjs` directly against `agame-common:trajectory`.
 *
 * Skips gracefully when the external datasets folder is absent (CI / standalone builds).
 */
class SpeedDatasetBenchmarkTest {

    private data class DatasetSpec(
        val id: String,
        val cat: String,
        val tier: String,
        val label: String,
        val file: File,
        val vehicleTrip: Boolean = false,
        val holdout: Boolean = false,
        val stationary: Boolean = false,
    )

    private data class ReplayEvent(
        val t: Long,
        val type: String,
        val measured: Long?,
        val lat: Double,
        val lng: Double,
        val alt: Double,
        val acc: Double,
        val speed: Double,
        val speedAcc: Double,
        val direction: Double,
        val network: Boolean,
        val x: Double,
        val y: Double,
        val z: Double,
        val w: Double,
    )

    private data class TruthPoint(
        val t: Long,
        val speedMps: Double?,
    )

    private data class LatencySummary(
        val count: Int,
        val medianMs: Double?,
        val p95Ms: Double?,
        val maxMs: Double?,
        val missed: Int,
        val briefDips: Int = 0,
        val indeterminate: Int = 0,
    )

    private data class EvalResult(
        val spec: DatasetSpec,
        val durSec: Double,
        val rmse: Double?,
        val p95: Double?,
        val overshoot: Double?,
        val cov: Double,
        val falseSec: Double,
        val activeSec: Double,
        val startStats: LatencySummary,
        val stopStats: LatencySummary,
        val startEvents: List<Double>,
        val stopEvents: List<Double>,
        val totalDist: Double,
        val trackDist: Double,
        val walkDist: Double,
        val refDist: Double?,
        val fixes: Int,
        val peakKmh: Double,
    )

    private interface SpeedPipelineAdapter {
        val name: String
        fun onRotation(tMs: Long, x: Double, y: Double, z: Double, w: Double)
        fun onLinear(tMs: Long, x: Double, y: Double, z: Double)
        fun onAccel(tMs: Long, x: Double, y: Double, z: Double)
        fun onFix(ev: ReplayEvent)
        fun advance(tMs: Long)
        fun displaySpeed(tMs: Long): Double
        fun totalDistanceMeters(): Double
        fun trackDistanceMeters(): Double
        fun walkDistanceMeters(): Double
        fun trackFixCount(): Int
    }

    /**
     * Pure-JVM mirror of `ImuMotionSource.kt` ENU projection + travel direction EMA,
     * shared identically by Legacy and New pipelines for fair apples-to-apples comparison.
     */
    private class VirtualImuProjector {
        private var hasRotation = false
        private val rot = DoubleArray(9)
        private var gravReady = false
        private val grav = DoubleArray(3)
        private var travelDirRad: Double? = null
        private var travelDirMs: Long = -1L
        private var provDirRad: Double? = null
        private var provDirMs: Long = -1L
        private var emaEast = 0.0
        private var emaNorth = 0.0

        fun resetDirection() {
            travelDirRad = null
            travelDirMs = -1L
            provDirRad = null
            provDirMs = -1L
            emaEast = 0.0
            emaNorth = 0.0
        }

        fun updateTravelDirection(deg: Double, nowMs: Long) {
            if (!deg.isFinite() || deg < 0.0) return
            travelDirRad = Math.toRadians(deg)
            travelDirMs = nowMs
            provDirRad = null
            provDirMs = -1L
            emaEast = 0.0
            emaNorth = 0.0
        }

        fun onRotation(x: Double, y: Double, z: Double, wRaw: Double) {
            if (!x.isFinite() || !y.isFinite() || !z.isFinite()) return
            val w = if (wRaw.isFinite()) wRaw else sqrt(max(0.0, 1.0 - x * x - y * y - z * z))
            val n = sqrt(x * x + y * y + z * z + w * w)
            if (n < 1e-6) return
            val qx = x / n; val qy = y / n; val qz = z / n; val qw = w / n
            val xx = qx * qx; val yy = qy * qy; val zz = qz * qz
            val xy = qx * qy; val xz = qx * qz; val yz = qy * qz
            val wx = qw * qx; val wy = qw * qy; val wz = qw * qz
            rot[0] = 1.0 - 2.0 * (yy + zz); rot[1] = 2.0 * (xy - wz); rot[2] = 2.0 * (xz + wy)
            rot[3] = 2.0 * (xy + wz); rot[4] = 1.0 - 2.0 * (xx + zz); rot[5] = 2.0 * (yz - wx)
            rot[6] = 2.0 * (xz - wy); rot[7] = 2.0 * (yz + wx); rot[8] = 1.0 - 2.0 * (xx + yy)
            hasRotation = true
        }

        fun projectLinear(nowMs: Long, ax: Double, ay: Double, az: Double): Pair<Double?, Double?> {
            if (!hasRotation || !ax.isFinite() || !ay.isFinite() || !az.isFinite()) return Pair(null, null)
            val east = rot[0] * ax + rot[1] * ay + rot[2] * az
            val north = rot[3] * ax + rot[4] * ay + rot[5] * az
            val horizMag = hypot(east, north)
            if (!horizMag.isFinite() || horizMag > 25.0) return Pair(null, null)
            if (travelDirRad != null && nowMs - travelDirMs > 15_000L) {
                travelDirRad = null
                travelDirMs = -1L
            }
            var activeDir = travelDirRad
            if (activeDir == null) {
                if (provDirRad != null && nowMs - provDirMs > 5_000L) {
                    provDirRad = null
                    provDirMs = -1L
                    emaEast = 0.0
                    emaNorth = 0.0
                }
                if (provDirRad == null) {
                    emaEast += 0.2 * (east - emaEast)
                    emaNorth += 0.2 * (north - emaNorth)
                    if (hypot(emaEast, emaNorth) >= 0.45) {
                        provDirRad = atan2(emaEast, emaNorth)
                        provDirMs = nowMs
                    }
                }
                activeDir = provDirRad
            }
            val along = activeDir?.let { east * sin(it) + north * cos(it) }
            return Pair(along, horizMag)
        }

        fun projectAccel(nowMs: Long, ax: Double, ay: Double, az: Double): Pair<Double?, Double?> {
            if (!ax.isFinite() || !ay.isFinite() || !az.isFinite()) return Pair(null, null)
            if (!gravReady) {
                grav[0] = ax; grav[1] = ay; grav[2] = az
                gravReady = true
                return Pair(null, null)
            }
            grav[0] = 0.9 * grav[0] + 0.1 * ax
            grav[1] = 0.9 * grav[1] + 0.1 * ay
            grav[2] = 0.9 * grav[2] + 0.1 * az
            return projectLinear(nowMs, ax - grav[0], ay - grav[1], az - grav[2])
        }
    }

    /**
     * BEFORE baseline: Faithfully mirrors current `SpeedometerAndroid/TelemetryHub.kt`
     * (`TrajectoryProcessor(CYCLING_TRAJECTORY_POLICY)` + `LiveSpeedProcessor(150.0)` with `pedestrianMode = false`).
     */
    private class LegacyAndroidPipeline : SpeedPipelineAdapter {
        override val name: String = "Android Legacy (TrajectoryProcessor + LiveSpeedProcessor)"
        private val policy = TrajectoryPolicy(
            maxAccuracyMeters = 50f,
            maxSpeedMetersPerSecond = 150.0,
            maxSpeedAccuracyMetersPerSecond = 3f,
            minTrackPointDistanceMeters = 2.0,
            maxAdaptiveTrackDistanceMeters = 8.0,
            reacquireAfterNanos = 10_000_000_000L,
            maxFilterPositionStdMeters = 50.0,
        )
        private val trajectoryProcessor = TrajectoryProcessor(policy)
        private val liveSpeed = LiveSpeedProcessor(maxSpeedMetersPerSecond = 150.0).apply {
            fusion.pedestrianMode = false
        }
        private val imu = VirtualImuProjector()
        private var lastValidFixMs: Long = -1L
        private var locationAvailable = false
        private var lastDisplaySpeed = 0.0
        private var lastPublishMs = -1L
        private var trackDist = 0.0
        private var fixCount = 0
        private var lastDistancePoint: Pair<Double, Double>? = null
        private var lastAcceptedLat = Double.NaN
        private var lastAcceptedLng = Double.NaN

        override fun onRotation(tMs: Long, x: Double, y: Double, z: Double, w: Double) {
            imu.onRotation(x, y, z, w)
        }

        override fun onLinear(tMs: Long, x: Double, y: Double, z: Double) {
            val (along, mag) = imu.projectLinear(tMs, x, y, z)
            val tNs = tMs * 1_000_000L
            liveSpeed.onMotion(tNs, along, mag, trajectoryProcessor.recentDisplacementMeters(nowNanos = tNs))
            maybePublish(tMs)
        }

        override fun onAccel(tMs: Long, x: Double, y: Double, z: Double) {
            val (along, mag) = imu.projectAccel(tMs, x, y, z)
            val tNs = tMs * 1_000_000L
            liveSpeed.onMotion(tNs, along, mag, trajectoryProcessor.recentDisplacementMeters(nowNanos = tNs))
            maybePublish(tMs)
        }

        override fun onFix(ev: ReplayEvent) {
            val nowNs = ev.t * 1_000_000L
            val measuredMs = ev.measured ?: ev.t
            if (measuredMs < 0L || ev.t - measuredMs >= 15_000L) return
            val sampleNs = measuredMs * 1_000_000L
            val acc = ev.acc.toFloat()
            if (!ev.lat.isFinite() || !ev.lng.isFinite() || !acc.isFinite() || acc < 0f || acc > 50f) return

            val processed = trajectoryProcessor.add(
                TrajectorySample(
                    latitude = ev.lat,
                    longitude = ev.lng,
                    altitudeMeters = ev.alt.takeIf { it.isFinite() },
                    accuracyMeters = acc,
                    timestampMillis = measuredMs,
                    elapsedRealtimeNanos = sampleNs,
                    speedMetersPerSecond = ev.speed.takeIf { it.isFinite() && it >= 0.0 }?.toFloat(),
                    speedAccuracyMetersPerSecond = ev.speedAcc.takeIf { it.isFinite() && it >= 0.0 }?.toFloat(),
                    isPreciseSource = !ev.network,
                    isFusedSource = ev.network,
                ),
                movementSpeedPriorMetersPerSecond = 25.0,
                independentlyMoving = liveSpeed.fusion.hasMotionEvidence,
            )

            val obs = processed.speedObservation?.let { o ->
                if (o.source == SpeedObservationSource.GNSS && ev.network) {
                    o.copy(source = SpeedObservationSource.FUSED)
                } else o
            }
            liveSpeed.onLocation(obs, nowNs, trajectoryProcessor.recentDisplacementMeters(nowNanos = nowNs))

            if (!processed.positionAccepted || !processed.positionAvailable) {
                maybePublish(ev.t)
                return
            }

            if (ev.direction.isFinite() && ev.direction >= 0.0) {
                imu.updateTravelDirection(ev.direction, ev.t)
            } else if (lastAcceptedLat.isFinite()) {
                val d = GeoMath.distanceMeters(lastAcceptedLat, lastAcceptedLng, processed.latitude, processed.longitude)
                if (d >= 1.5) {
                    val dNorth = (processed.latitude - lastAcceptedLat) * 111_320.0
                    val dEast = (processed.longitude - lastAcceptedLng) * 111_320.0 * cos(Math.toRadians(lastAcceptedLat))
                    val bearing = (Math.toDegrees(atan2(dEast, dNorth)) + 360.0) % 360.0
                    imu.updateTravelDirection(bearing, ev.t)
                }
            }
            lastAcceptedLat = processed.latitude
            lastAcceptedLng = processed.longitude
            lastValidFixMs = measuredMs
            locationAvailable = true
            if (processed.startsNewSegment) {
                lastDistancePoint = null
            }
            for (pt in processed.trackPoints) {
                fixCount++
                val anchor = lastDistancePoint
                if (anchor != null) {
                    trackDist += TrajectoryPolicy.distance(anchor.first, anchor.second, pt.latitude, pt.longitude)
                }
                lastDistancePoint = pt.latitude to pt.longitude
            }
            val fused = liveSpeed.speedForDisplay(nowNs)
                ?: processed.displaySpeedMetersPerSecond.takeIf { it.isFinite() && it >= 0.0 }
                ?: 0.0
            lastDisplaySpeed = max(0.0, fused)
            lastPublishMs = ev.t
        }

        override fun advance(tMs: Long) {
            if (locationAvailable && lastValidFixMs >= 0L && tMs - lastValidFixMs > 15_000L) {
                liveSpeed.reset()
                trajectoryProcessor.reset()
                imu.resetDirection()
                locationAvailable = false
                lastDisplaySpeed = 0.0
                lastValidFixMs = -1L
                lastDistancePoint = null
            } else {
                maybePublish(tMs)
            }
        }

        private fun maybePublish(tMs: Long) {
            if (!locationAvailable) return
            if (lastPublishMs >= 0L && tMs - lastPublishMs < 100L) return
            val fused = liveSpeed.speedForDisplay(tMs * 1_000_000L) ?: return
            lastDisplaySpeed = max(0.0, fused)
            lastPublishMs = tMs
        }

        override fun displaySpeed(tMs: Long): Double = if (locationAvailable) lastDisplaySpeed else 0.0
        override fun totalDistanceMeters(): Double = trackDist
        override fun trackDistanceMeters(): Double = trackDist
        override fun walkDistanceMeters(): Double = 0.0
        override fun trackFixCount(): Int = fixCount
    }

    /**
     * AFTER candidate: Executes the REAL production `FusedSpeedTrackPipeline` directly (zero test-side duplication).
     */
    private class NewSpeedFusionPipeline(
        vehicleTrip: Boolean = false,
        private val enableNetworkTracking: Boolean = false,
        allowNetworkStartPreview: () -> Boolean = { false },
    ) : SpeedPipelineAdapter {
        override val name: String =
            if (enableNetworkTracking) "Android New (FusedSpeedTrackPipeline + NetworkTracking 40m)"
            else "Android New (Production FusedSpeedTrackPipeline)"
        private val pipeline = FusedSpeedTrackPipeline(
            maxSpeedMetersPerSecond = 150.0,
            enableVerticalGait = !vehicleTrip,
            enableNetworkTracking = enableNetworkTracking,
            allowNetworkStartPreview = allowNetworkStartPreview,
        )
        private val imu = VirtualImuProjector()
        private var gravReady = false
        private val grav = DoubleArray(3)
        private var lastWatchdogSec = -1L
        private var trackDist = 0.0
        private var walkDist = 0.0
        private var fixCount = 0
        var segmentBreaks: Int = 0
            private set
        var trackPeakKmh: Double = 0.0
            private set
        private var hasStartPoint: Boolean = false
        val distinctTrackCoords: LinkedHashSet<String> = LinkedHashSet()

        fun beginRecording(nowMs: Long) {
            pipeline.settleWalkingDistance(nowMs)
            pipeline.resetDistanceAnchor(waitForFix = false)
            trackDist = 0.0
            walkDist = 0.0
            fixCount = 0
            segmentBreaks = 0
            trackPeakKmh = 0.0
            hasStartPoint = false
            distinctTrackCoords.clear()
        }

        fun finishRecording(nowMs: Long) {
            walkDist += pipeline.settleWalkingDistance(nowMs)
        }

        override fun onRotation(tMs: Long, x: Double, y: Double, z: Double, w: Double) {
            val qw = if (w.isFinite()) w else sqrt(max(0.0, 1.0 - x * x - y * y - z * z))
            imu.onRotation(x, y, z, qw)
            pipeline.onRotation(tMs, x, y, z, qw)
        }

        override fun onLinear(tMs: Long, x: Double, y: Double, z: Double) {
            pipeline.onLinear(tMs, x, y, z)
            val (along, mag) = imu.projectLinear(tMs, x, y, z)
            val res = pipeline.onMotion(tMs, along, mag)
            walkDist += res.walkingDistanceDeltaMeters
        }

        override fun onAccel(tMs: Long, x: Double, y: Double, z: Double) {
            if (!x.isFinite() || !y.isFinite() || !z.isFinite()) return
            if (!gravReady) {
                grav[0] = x; grav[1] = y; grav[2] = z
                gravReady = true
                return
            }
            grav[0] = 0.9 * grav[0] + 0.1 * x
            grav[1] = 0.9 * grav[1] + 0.1 * y
            grav[2] = 0.9 * grav[2] + 0.1 * z
            val lx = x - grav[0]; val ly = y - grav[1]; val lz = z - grav[2]
            pipeline.onLinear(tMs, lx, ly, lz)
            val (along, mag) = imu.projectLinear(tMs, lx, ly, lz)
            val res = pipeline.onMotion(tMs, along, mag)
            walkDist += res.walkingDistanceDeltaMeters
        }

        override fun onFix(ev: ReplayEvent) {
            val res = pipeline.processFix(
                FusedRawFix(
                    latitude = ev.lat,
                    longitude = ev.lng,
                    altitudeMeters = ev.alt,
                    accuracyMeters = ev.acc,
                    speedMetersPerSecond = ev.speed,
                    speedAccuracyMetersPerSecond = ev.speedAcc,
                    bearingDegrees = ev.direction,
                    measuredMonoMs = ev.measured ?: ev.t,
                    receivedMonoMs = ev.t,
                    wallTimeMs = ev.measured ?: ev.t,
                    isNetworkSource = ev.network,
                ),
            )
            walkDist += res.walkingDistanceDeltaMeters
            val tf = res.trackFix ?: return
            tf.suggestedTravelDirectionRadians?.let { rad ->
                imu.updateTravelDirection((Math.toDegrees(rad) + 360.0) % 360.0, ev.t)
            }
            if (tf.distanceDeltaMeters > 0.0 || tf.networkPathAdvanced || tf.walkingPathAdvanced) {
                trackDist += tf.distanceDeltaMeters
                if (hasStartPoint && tf.startsSegment) segmentBreaks++
                hasStartPoint = true
                fixCount++
                distinctTrackCoords.add(String.format(Locale.US, "%.6f,%.6f", tf.latitude, tf.longitude))
            } else if (!hasStartPoint && !tf.weakNetworkSignal && (tf.confirmedOutdoorStart || tf.isNetworkSource)) {
                hasStartPoint = true
                distinctTrackCoords.add(String.format(Locale.US, "%.6f,%.6f", tf.latitude, tf.longitude))
            }
            if (!tf.isNetworkSource && tf.speedMetersPerSecond.isFinite()) {
                trackPeakKmh = max(trackPeakKmh, tf.speedMetersPerSecond * 3.6)
            }
        }

        override fun advance(tMs: Long) {
            val sec = tMs / 1000L
            if (sec > lastWatchdogSec) {
                lastWatchdogSec = sec
                val res = pipeline.checkFreshness(tMs)
                walkDist += res.walkingDistanceDeltaMeters
                if (res.invalidated) imu.resetDirection()
            }
        }

        override fun displaySpeed(tMs: Long): Double = pipeline.currentDisplaySpeedMps
        override fun totalDistanceMeters(): Double = trackDist + walkDist
        override fun trackDistanceMeters(): Double = trackDist
        override fun walkDistanceMeters(): Double = walkDist
        override fun trackFixCount(): Int = fixCount
    }

    @Test
    fun compareBeforeAndAfterOn78RealDatasets() {
        val configured = System.getProperty("speed.datasets.dir")?.takeIf { it.isNotBlank() }
            ?: System.getenv("SPEED_DATASETS_DIR")?.takeIf { it.isNotBlank() }
        val datasetsRoot = File(configured ?: "../../Speedometer/验证产物/speed-datasets").canonicalFile
        if (configured != null) check(datasetsRoot.isDirectory) { "Missing speed dataset root: $datasetsRoot" }
        assumeTrue("External speed-datasets directory not present at ${datasetsRoot.absolutePath}", datasetsRoot.isDirectory)
        val catalog = buildCatalog(datasetsRoot)
        val missing = catalog.filter { !it.file.isFile }
        if (configured != null) check(missing.isEmpty()) { "Missing datasets: ${missing.map { it.id }}" }
        assumeTrue("Missing dataset files: ${missing.take(3).map { it.file.name }}", missing.isEmpty())

        val before = runSuite(catalog) { _ -> LegacyAndroidPipeline() }
        val after = runSuite(catalog) { spec -> NewSpeedFusionPipeline(vehicleTrip = spec.vehicleTrip) }
        printSummary("BEFORE — Android 现网算法 (TrajectoryProcessor + LiveSpeedProcessor)", before)
        printSummary("AFTER  — 移植新算法 (SpeedFusionEngine + PositionSpeedEstimator)", after)

        // Emit all measurements, including unrounded distance and latency, for exact replay comparisons.
        check(catalog.size == 78 && after.size == catalog.size)
        after.forEach { row ->
            println("REPLAY_METRICS " + row.copy(spec = row.spec.copy(file = File(row.spec.id))))
        }

        // Core quality regression gates on the new algorithm (aligned with HarmonyOS audited_78 baseline)
        val tierAMoving = after.filter { it.spec.tier == "A_INDEP" && !it.spec.stationary && it.rmse != null && it.cov >= 0.6 }
        val tierAMeanRmse = tierAMoving.mapNotNull { it.rmse }.average()
        val tierAStationary = after.filter { it.spec.tier == "A_INDEP" && it.spec.stationary && it.rmse != null }
        val tierAStatRmse = tierAStationary.mapNotNull { it.rmse }.average()
        val tierAHoldout = after.filter { it.spec.holdout && it.spec.tier == "A_INDEP" && !it.spec.stationary && it.rmse != null && it.cov >= 0.6 }
        val holdoutRmse = tierAHoldout.mapNotNull { it.rmse }.average()
        val motoVib = after.first { it.spec.id == "moto_vib" }
        val hwLive03 = after.first { it.spec.id == "hw_live03" }

        assertTrue("Tier A moving meanRMSE should be <= 0.85 m/s, got $tierAMeanRmse", tierAMeanRmse <= 0.85)
        assertTrue("Tier A stationary meanRMSE should be 0.0, got $tierAStatRmse", tierAStatRmse <= 0.005)
        assertTrue("Tier A hold-out meanRMSE should be <= 0.72 m/s, got $holdoutRmse", holdoutRmse <= 0.72)
        assertTrue("Moto 50Hz vibration must have 0 false distance, got ${motoVib.totalDist}", motoVib.totalDist == 0.0)
        assertTrue("Huawei live03 81km/h spike must be suppressed <= 6 km/h, got ${hwLive03.peakKmh}", hwLive03.peakKmh <= 6.0)
    }

    @Test
    fun verifyNetworkTrackingEnabledOn85RealDatasetsAndFieldLogs() {
        val configured = System.getProperty("speed.datasets.dir")?.takeIf { it.isNotBlank() }
            ?: System.getenv("SPEED_DATASETS_DIR")?.takeIf { it.isNotBlank() }
        val datasetsRoot = File(configured ?: "../../Speedometer/验证产物/speed-datasets").canonicalFile
        assumeTrue("External speed-datasets directory not present at ${datasetsRoot.absolutePath}", datasetsRoot.isDirectory)
        val catalog = buildCatalog(datasetsRoot)
        assumeTrue("Missing dataset files", catalog.all { it.file.isFile })

        // 1) All 78 core real-phone / vehicle / moto / SHL / IPIN datasets with enableNetworkTracking = true
        val baseline = runSuite(catalog) { spec -> NewSpeedFusionPipeline(vehicleTrip = spec.vehicleTrip, enableNetworkTracking = false) }
        val netEnabled = runSuite(catalog) { spec -> NewSpeedFusionPipeline(vehicleTrip = spec.vehicleTrip, enableNetworkTracking = true) }
        printSummary("AFTER (NetworkTracking 40m ON) — 78 份核心基准集", netEnabled)

        var diffCount = 0
        for (i in catalog.indices) {
            val a = baseline[i]
            val b = netEnabled[i]
            val rmseDiff = if (a.rmse != null && b.rmse != null) abs(a.rmse - b.rmse) else 0.0
            val distDiff = abs(a.totalDist - b.totalDist)
            if (rmseDiff > 1e-6 || distDiff > 1e-4 || a.fixes != b.fixes) {
                diffCount++
                println(
                    String.format(
                        Locale.US,
                        "  [NET_DIFF] %-18s rmse: %s -> %s | dist: %.2f -> %.2f | fixes: %d -> %d | peak: %.1f -> %.1f",
                        a.spec.id, a.rmse, b.rmse, a.totalDist, b.totalDist, a.fixes, b.fixes, a.peakKmh, b.peakKmh,
                    )
                )
            }
        }
        println("78 份核心基准集 enableNetworkTracking=true vs false 差异份数: $diffCount / ${catalog.size}")

        val tierAMoving = netEnabled.filter { it.spec.tier == "A_INDEP" && !it.spec.stationary && it.rmse != null && it.cov >= 0.6 }
        val tierAMeanRmse = tierAMoving.mapNotNull { it.rmse }.average()
        val tierAStationary = netEnabled.filter { it.spec.tier == "A_INDEP" && it.spec.stationary && it.rmse != null }
        val tierAStatRmse = tierAStationary.mapNotNull { it.rmse }.average()
        val tierAHoldout = netEnabled.filter { it.spec.holdout && it.spec.tier == "A_INDEP" && !it.spec.stationary && it.rmse != null && it.cov >= 0.6 }
        val holdoutRmse = tierAHoldout.mapNotNull { it.rmse }.average()
        val motoVib = netEnabled.first { it.spec.id == "moto_vib" }
        val hwLive03 = netEnabled.first { it.spec.id == "hw_live03" }
        assertTrue("NET ON Tier A moving meanRMSE <= 0.85, got $tierAMeanRmse", tierAMeanRmse <= 0.85)
        assertTrue("NET ON Tier A stationary meanRMSE <= 0.005, got $tierAStatRmse", tierAStatRmse <= 0.005)
        assertTrue("NET ON Tier A holdout meanRMSE <= 0.72, got $holdoutRmse", holdoutRmse <= 0.72)
        assertTrue("NET ON moto_vib totalDist == 0, got ${motoVib.totalDist}", motoVib.totalDist == 0.0)
        assertTrue("NET ON hw_live03 peakKmh <= 6.0, got ${hwLive03.peakKmh}", hwLive03.peakKmh <= 6.0)

        // 2) 6 Huawei real field logs (52-min walk, 4 indoor multipath/stand-up blind logs, 75-min walk)
        val fieldDir = File(datasetsRoot, "field_logs_real")
        var fieldPassed = 0

        @Suppress("UNCHECKED_CAST")
        fun runJsonlFieldLog(
            file: File,
            windowStartMs: Long = 0L,
            windowEndMs: Long = Long.MAX_VALUE,
            fixZeroAlt: Boolean = false,
        ): Pair<NewSpeedFusionPipeline, Double> {
            val pipe = NewSpeedFusionPipeline(vehicleTrip = false, enableNetworkTracking = true)
            var t0: Long? = null
            var lastT = -1L
            var windowPeakKmh = 0.0
            file.bufferedReader().useLines { lines ->
                for (line in lines) {
                    val trimmed = line.trim()
                    if (trimmed.isEmpty()) continue
                    val o = try { MiniJson.parse(trimmed) as? Map<String, Any?> } catch (_: Exception) { null } ?: continue
                    val type = o["type"] as? String ?: continue
                    if (type != "fix" && type != "rot" && type != "lin" && type != "acc") continue
                    val rawT = (o["t"] as? Number)?.toLong() ?: continue
                    val baseT = t0 ?: rawT.also { t0 = it }
                    val t = rawT - baseT
                    if (lastT >= 0L && t > lastT) {
                        var cur = lastT
                        while (cur < t) {
                            cur = min(t, cur + 200L)
                            pipe.advance(cur)
                        }
                    }
                    pipe.advance(t)
                    when (type) {
                        "rot" -> pipe.onRotation(
                            t,
                            (o["x"] as? Number)?.toDouble() ?: Double.NaN,
                            (o["y"] as? Number)?.toDouble() ?: Double.NaN,
                            (o["z"] as? Number)?.toDouble() ?: Double.NaN,
                            (o["w"] as? Number)?.toDouble() ?: Double.NaN,
                        )
                        "lin" -> pipe.onLinear(
                            t,
                            (o["x"] as? Number)?.toDouble() ?: Double.NaN,
                            (o["y"] as? Number)?.toDouble() ?: Double.NaN,
                            (o["z"] as? Number)?.toDouble() ?: Double.NaN,
                        )
                        "acc" -> pipe.onAccel(
                            t,
                            (o["x"] as? Number)?.toDouble() ?: Double.NaN,
                            (o["y"] as? Number)?.toDouble() ?: Double.NaN,
                            (o["z"] as? Number)?.toDouble() ?: Double.NaN,
                        )
                        "fix" -> {
                            val altRaw = (o["alt"] as? Number)?.toDouble() ?: 0.0
                            val altVal = if (fixZeroAlt && (altRaw == 0.0 || altRaw == -1.0)) 99999999.0 else altRaw
                            val measuredRaw = (o["measured"] as? Number)?.toLong()
                            val measured = measuredRaw?.let { max(0L, it - baseT) } ?: t
                            pipe.onFix(
                                ReplayEvent(
                                    t = t,
                                    type = "fix",
                                    measured = measured,
                                    lat = (o["lat"] as? Number)?.toDouble() ?: Double.NaN,
                                    lng = (o["lng"] as? Number)?.toDouble() ?: Double.NaN,
                                    alt = altVal,
                                    acc = (o["acc"] as? Number)?.toDouble() ?: Double.NaN,
                                    speed = (o["spd"] as? Number)?.toDouble() ?: -1.0,
                                    speedAcc = (o["sAcc"] as? Number)?.toDouble() ?: -1.0,
                                    direction = (o["dir"] as? Number)?.toDouble() ?: -1.0,
                                    network = (o["net"] as? Boolean) == true,
                                    x = Double.NaN, y = Double.NaN, z = Double.NaN, w = Double.NaN,
                                )
                            )
                        }
                    }
                    if (t in windowStartMs..windowEndMs) {
                        windowPeakKmh = max(windowPeakKmh, pipe.displaySpeed(t) * 3.6)
                    }
                    lastT = t
                }
            }
            pipe.finishRecording(max(0L, lastT))
            return pipe to windowPeakKmh
        }

        val walk52 = File(fieldDir, "field_20261219_100519.jsonl")
        if (walk52.isFile) {
            val (p, highKneeKmh) = runJsonlFieldLog(walk52, windowStartMs = 506_000L, windowEndMs = 517_000L)
            assertTrue("52-min high-knees false speed: $highKneeKmh", highKneeKmh <= 0.5)
            assertTrue("52-min segment breaks: ${p.segmentBreaks}", p.segmentBreaks <= 4)
            assertTrue("52-min distance: ${p.totalDistanceMeters()}", p.totalDistanceMeters() >= 1950.0)
            fieldPassed++
            println(String.format(Locale.US, "  [FIELD] 52分钟户外实录: 高抬腿峰值=%.2fkm/h | 断段=%d | 轨点=%d | 总距=%.1fm", highKneeKmh, p.segmentBreaks, p.trackFixCount(), p.totalDistanceMeters()))
        }

        data class BlindSpec(val file: String, val label: String, val winStart: Long, val maxKmh: Double, val maxDist: Double)
        val blinds = listOf(
            BlindSpec("field_20261219_153405.jsonl", "桌放零位移", 0L, 0.1, 0.1),
            BlindSpec("field_20261219_154830.jsonl", "多径狂飙(t>=30s)", 30_000L, 0.1, 1.0),
            BlindSpec("field_20261219_155503.jsonl", "桌放+持机站起", 0L, 0.1, 0.1),
            BlindSpec("field_20261219_160547.jsonl", "持机晃动+漂移锚点", 0L, 0.1, 0.1),
        )
        for (b in blinds) {
            val f = File(fieldDir, b.file)
            if (!f.isFile) continue
            val (p, peakKmh) = runJsonlFieldLog(f, windowStartMs = b.winStart)
            assertTrue("${b.label} peakKmh=$peakKmh > ${b.maxKmh}", peakKmh <= b.maxKmh)
            assertTrue("${b.label} dist=${p.totalDistanceMeters()} > ${b.maxDist}", p.totalDistanceMeters() <= b.maxDist)
            fieldPassed++
            println(String.format(Locale.US, "  [FIELD] %-18s 峰值=%.2fkm/h | 总距=%.2fm", b.label, peakKmh, p.totalDistanceMeters()))
        }

        val walk75 = File(fieldDir, "field_20261219_180956.jsonl")
        if (walk75.isFile) {
            val (p, dispPeakKmh) = runJsonlFieldLog(walk75, fixZeroAlt = true)
            assertTrue("75-min trackPeakKmh=${p.trackPeakKmh} > 7.0", p.trackPeakKmh <= 7.0)
            assertTrue("75-min segBreaks=${p.segmentBreaks} > 1", p.segmentBreaks <= 1)
            assertTrue("75-min dist=${p.totalDistanceMeters()} < 1580", p.totalDistanceMeters() >= 1580.0)
            fieldPassed++
            println(String.format(Locale.US, "  [FIELD] 75分钟户外实录: 轨迹峰值=%.2fkm/h | 显示峰值=%.2fkm/h | 断段=%d | 轨点=%d | 总距=%.1fm", p.trackPeakKmh, dispPeakKmh, p.segmentBreaks, p.trackFixCount(), p.totalDistanceMeters()))
        }

        // 3) Real indoor Wi-Fi walk recording (wifi-loop-1224/events.json.gz)
        val wifiLoopGz = File(datasetsRoot.parentFile.parentFile, "SpeedometerHarmony/.local-recordings/wifi-loop-1224/events.json.gz")
        var wifiChecked = 0
        if (wifiLoopGz.isFile) {
            val jsonText = GZIPInputStream(FileInputStream(wifiLoopGz)).bufferedReader().use { it.readText() }
            @Suppress("UNCHECKED_CAST")
            val evs = MiniJson.parse(jsonText) as List<Map<String, Any?>>
            var isRecording = false
            val pipe = NewSpeedFusionPipeline(
                vehicleTrip = false,
                enableNetworkTracking = true,
                allowNetworkStartPreview = { !isRecording },
            )
            var lastT = -1L
            var peakKmh = 0.0
            for (m in evs) {
                val type = m["type"] as? String ?: continue
                val t = (m["t"] as? Number)?.toLong() ?: continue
                if (lastT >= 0L && t > lastT) {
                    var cur = lastT
                    while (cur < t) {
                        cur = min(t, cur + 200L)
                        pipe.advance(cur)
                    }
                }
                pipe.advance(t)
                when (type) {
                    "rec_begin" -> {
                        isRecording = true
                        pipe.beginRecording(t)
                    }
                    "finish" -> {
                        pipe.finishRecording(t)
                        isRecording = false
                    }
                    "rotation" -> pipe.onRotation(
                        t,
                        (m["x"] as Number).toDouble(),
                        (m["y"] as Number).toDouble(),
                        (m["z"] as Number).toDouble(),
                        (m["w"] as Number).toDouble(),
                    )
                    "linear" -> pipe.onLinear(
                        t,
                        (m["x"] as Number).toDouble(),
                        (m["y"] as Number).toDouble(),
                        (m["z"] as Number).toDouble(),
                    )
                    "fix" -> pipe.onFix(
                        ReplayEvent(
                            t = t,
                            type = "fix",
                            measured = (m["measured"] as? Number)?.toLong() ?: t,
                            lat = (m["lat"] as Number).toDouble(),
                            lng = (m["lng"] as Number).toDouble(),
                            alt = 0.0,
                            acc = (m["accuracy"] as Number).toDouble(),
                            speed = (m["speed"] as? Number)?.toDouble() ?: -1.0,
                            speedAcc = (m["speedAccuracy"] as? Number)?.toDouble() ?: -1.0,
                            direction = -1.0,
                            network = (m["network"] as? Boolean) == true,
                            x = Double.NaN, y = Double.NaN, z = Double.NaN, w = Double.NaN,
                        )
                    )
                }
                if (isRecording) peakKmh = max(peakKmh, pipe.displaySpeed(t) * 3.6)
                lastT = t
            }
            assertTrue("wifi-loop-1224 totalDist should be in [65, 90]m, got ${pipe.totalDistanceMeters()}", pipe.totalDistanceMeters() in 65.0..90.0)
            assertTrue("wifi-loop-1224 trackDist should be 0 (no double count), got ${pipe.trackDistanceMeters()}", pipe.trackDistanceMeters() == 0.0)
            assertTrue("wifi-loop-1224 peakKmh should be <= 8 km/h, got $peakKmh", peakKmh <= 8.0)
            wifiChecked = 1
            println(String.format(Locale.US, "  [WIFI]  wifi-loop-1224: 步态总距=%.2fm | 轨迹附加距=%.2fm | 不同轨点=%d | 峰值=%.2fkm/h", pipe.totalDistanceMeters(), pipe.trackDistanceMeters(), pipe.distinctTrackCoords.size, peakKmh))
        }

        val total = catalog.size + fieldPassed + wifiChecked
        println("=== Android FusedSpeedTrackPipeline(enableNetworkTracking=true) 全量实测汇总: $total 份全部通过 ===")
        assertTrue("Expected >= 84 datasets executed, got $total", total >= 84)
    }

    private fun buildCatalog(root: File): List<DatasetSpec> {
        val checked = File(root, "replay_checked")
        val expanded = File(root, "replay_expanded")
        val legacy = File(root, "replay")
        val rec = File(root.parentFile.parentFile, "SpeedometerHarmony/.local-recordings")
        return listOf(
            // Vehicles
            DatasetSpec("ds22_car_p7", "car", "A_INDEP", "实车ds22 P7Pro (RTK)", File(checked, "ds22_car_p7pro_lin.json")),
            DatasetSpec("ds22_car_p9", "car", "A_INDEP", "实车ds22 P9a (RTK)", File(checked, "ds22_car_p9a_lin.json")),
            DatasetSpec("ds40_car_p7", "car", "A_INDEP", "实车ds40 P7Pro (RTK)", File(checked, "ds40_car_p7pro_lin.json")),
            DatasetSpec("ds40_car_p9", "car", "A_INDEP", "实车ds40 P9a (RTK)", File(checked, "ds40_car_p9a_lin.json")),
            DatasetSpec("qcom_bus", "bus", "B_SAMESRC", "公交 A52s (Qcom自动)", File(checked, "qcom_bus_a52s_lin.json")),
            DatasetSpec("qcom_bike", "bike", "C_STRESS", "骑行断流 A52s (Qcom)", File(checked, "qcom_bike_a52s_lin.json"), vehicleTrip = true),
            DatasetSpec("qcom_ferry_auto", "ferry", "B_SAMESRC", "渡轮 A52s (自动模式)", File(expanded, "qcom_ferry_a52s_lin.json")),
            DatasetSpec("moto_vib", "moto", "C_STRESS", "摩托50Hz震动(189s)", File(checked, "tuwien_moto_imu_stress.json")),
            // Motorcycles
            DatasetSpec("moto_uni_urb1", "moto", "A_INDEP", "摩托UNICAMP 城市#1", File(expanded, "moto_unicamp_urban1.json")),
            DatasetSpec("moto_uni_hwy", "moto", "A_INDEP", "摩托UNICAMP 高速47km", File(expanded, "moto_unicamp_highway.json")),
            DatasetSpec("moto_uni_urb2", "moto", "A_INDEP", "摩托UNICAMP 城市#2", File(expanded, "moto_unicamp_urban2.json")),
            DatasetSpec("moto_uni_urb3", "moto", "A_INDEP", "摩托UNICAMP 城市#3", File(expanded, "moto_unicamp_urban3.json")),
            DatasetSpec("moto_uni_test", "moto", "A_INDEP", "摩托UNICAMP 低速绕桩", File(expanded, "moto_unicamp_tests.json")),
            DatasetSpec("moto_uni_urb4", "moto", "A_INDEP", "摩托UNICAMP 城市#4[留出]", File(expanded, "moto_unicamp_urban4.json"), holdout = true),
            DatasetSpec("moto_uni_urb5", "moto", "A_INDEP", "摩托UNICAMP 城市#5", File(expanded, "moto_unicamp_urban5.json")),
            DatasetSpec("moto_uni_mix1", "moto", "A_INDEP", "摩托UNICAMP 混合#1", File(expanded, "moto_unicamp_mixed1.json")),
            DatasetSpec("moto_uni_mix2", "moto", "A_INDEP", "摩托UNICAMP 混合#2[留出]", File(expanded, "moto_unicamp_mixed2.json"), holdout = true),
            DatasetSpec("moto_uni_id1", "static", "A_INDEP", "摩托UNICAMP 怠速#1", File(expanded, "moto_unicamp_idle_1232.json"), stationary = true),
            DatasetSpec("moto_uni_id2", "static", "A_INDEP", "摩托UNICAMP 怠速#2", File(expanded, "moto_unicamp_idle_1525.json"), stationary = true),
            DatasetSpec("moto_uni_id3", "static", "A_INDEP", "摩托UNICAMP 怠速#3", File(expanded, "moto_unicamp_idle_1721.json"), stationary = true),
            DatasetSpec("moto_uni_sw1", "static", "C_STRESS", "摩托UNICAMP 晃把#1", File(expanded, "moto_unicamp_swing_1232.json"), stationary = true),
            DatasetSpec("moto_uni_sw2", "static", "A_INDEP", "摩托UNICAMP 晃把#2", File(expanded, "moto_unicamp_swing_1525.json"), stationary = true),
            DatasetSpec("moto_uni_sw3", "static", "A_INDEP", "摩托UNICAMP 晃把#3", File(expanded, "moto_unicamp_swing_1721.json"), stationary = true),
            DatasetSpec("moto_duc_g1", "moto", "B_SAMESRC", "杜卡迪V2 Grobnik#1", File(expanded, "moto_ducati_grobnik1.json")),
            DatasetSpec("moto_duc_g2", "moto", "B_SAMESRC", "杜卡迪V2 Grobnik#2", File(expanded, "moto_ducati_grobnik2.json")),
            DatasetSpec("moto_duc_as", "moto", "B_SAMESRC", "杜卡迪V2 Assen", File(expanded, "moto_ducati_assen.json")),
            DatasetSpec("moto_nin_c1", "moto", "C_STRESS", "川崎Ninja400 湿地#1", File(expanded, "moto_ninja400_cartagena_wet1.json")),
            DatasetSpec("moto_nin_c2", "moto", "C_STRESS", "川崎Ninja400 湿地#2", File(expanded, "moto_ninja400_cartagena_wet2.json")),
            DatasetSpec("moto_nin_n1", "moto", "C_STRESS", "川崎Ninja400 干地#1", File(expanded, "moto_ninja400_navarra_tanda1.json")),
            DatasetSpec("moto_nin_n2", "moto", "C_STRESS", "川崎Ninja400 干地#2", File(expanded, "moto_ninja400_navarra_tanda2.json")),
            DatasetSpec("moto_nin_n3", "moto", "C_STRESS", "川崎Ninja400 干地#3", File(expanded, "moto_ninja400_navarra_tanda3.json")),
            DatasetSpec("moto_nin_n4", "moto", "C_STRESS", "川崎Ninja400 干地#4", File(expanded, "moto_ninja400_navarra_tanda4.json")),
            // SHL Huawei
            DatasetSpec("shl_subway", "subway", "C_STRESS", "SHL华为 地铁", File(expanded, "shl_huawei_270617_subway.json")),
            DatasetSpec("shl_train", "train", "C_STRESS", "SHL华为 火车", File(expanded, "shl_huawei_270617_train.json")),
            DatasetSpec("shl_bike", "bike", "B_SAMESRC", "SHL华为 骑行", File(expanded, "shl_huawei_270617_bike.json")),
            DatasetSpec("shl_car", "car", "B_SAMESRC", "SHL华为 汽车", File(expanded, "shl_huawei_220617_car.json")),
            DatasetSpec("shl_bus", "bus", "B_SAMESRC", "SHL华为 公交", File(expanded, "shl_huawei_220617_bus.json")),
            DatasetSpec("shl_run", "run", "B_SAMESRC", "SHL华为 跑步", File(expanded, "shl_huawei_220617_run.json")),
            DatasetSpec("shl_walk1", "walk_out", "B_SAMESRC", "SHL华为 步行#1", File(expanded, "shl_huawei_270617_walk.json")),
            DatasetSpec("shl_walk2", "walk_out", "B_SAMESRC", "SHL华为 步行#2[留出]", File(expanded, "shl_huawei_220617_walk.json"), holdout = true),
            DatasetSpec("shl_still1", "static", "B_SAMESRC", "SHL华为 静止#1", File(expanded, "shl_huawei_270617_still.json"), stationary = true),
            DatasetSpec("shl_still2", "static", "B_SAMESRC", "SHL华为 静止#2", File(expanded, "shl_huawei_220617_still.json"), stationary = true),
            // Outdoor walk & static
            DatasetSpec("ds06_static_p7", "static", "A_INDEP", "楼顶静态ds06 P7Pro", File(checked, "ds06_static_p7pro_lin.json"), stationary = true),
            DatasetSpec("ds07_static_p9", "static", "A_INDEP", "楼顶静态ds07 P9a", File(expanded, "ds07_static_p9a_lin.json"), stationary = true),
            DatasetSpec("ds11_urban_p7", "walk_out", "A_INDEP", "城市开阔ds11 P7Pro", File(expanded, "ds11_urbanopen_p7pro_lin.json")),
            DatasetSpec("ds11_urban_p9", "walk_out", "A_INDEP", "城市开阔ds11 P9a[留出]", File(expanded, "ds11_urbanopen_p9a_lin.json"), holdout = true),
            DatasetSpec("ds12_scaff_p7", "walk_out", "C_STRESS", "脚手架遮挡ds12 P7Pro", File(checked, "ds12_scaffold_p7pro_lin.json")),
            DatasetSpec("ds13_narrow_p7", "walk_out", "A_INDEP", "窄巷步行ds13 P7Pro", File(checked, "ds13_walk_p7pro_lin.json")),
            DatasetSpec("ds14_narrow_p7", "walk_out", "C_STRESS", "窄巷步行ds14 P7Pro", File(expanded, "ds14_narrow_p7pro_lin.json")),
            DatasetSpec("ds15_narrow_p9", "walk_out", "C_STRESS", "窄巷步行ds15 P9a[留出]", File(expanded, "ds15_narrow_p9a_lin.json"), holdout = true),
            DatasetSpec("ds18_subpath_p7", "walk_out", "C_STRESS", "郊区树荫ds18 P7Pro", File(expanded, "ds18_subpath_p7pro_lin.json")),
            DatasetSpec("ds21_subst_p9", "walk_out", "A_INDEP", "郊区街道ds21 P9a", File(expanded, "ds21_substreet_p9a_lin.json")),
            DatasetSpec("ds24_dirt_p7", "walk_out", "A_INDEP", "乡间土路ds24 P7Pro[留出]", File(expanded, "ds24_dirtroad_p7pro_lin.json"), holdout = true),
            DatasetSpec("ds28_alley_p9", "walk_out", "A_INDEP", "宽巷遮挡ds28 P9a", File(expanded, "ds28_widealley_p9a_lin.json")),
            DatasetSpec("ds33_path_p7", "walk_out", "A_INDEP", "自然小径ds33 P7Pro", File(expanded, "ds33_subpath_p7pro_lin.json")),
            DatasetSpec("ds38_forest_p7", "walk_out", "C_STRESS", "树林弱GPS ds38 P7Pro", File(checked, "ds38_forest_p7pro_lin.json")),
            DatasetSpec("ds39_forest_p9", "walk_out", "C_STRESS", "稀疏树林ds39 P9a", File(expanded, "ds39_forest_p9a_lin.json")),
            DatasetSpec("ds41_road_p7", "walk_out", "A_INDEP", "郊区树路ds41 P7Pro", File(expanded, "ds41_subroad_p7pro_lin.json")),
            DatasetSpec("ds41_road_p9", "walk_out", "A_INDEP", "郊区树路ds41 P9a[留出]", File(expanded, "ds41_subroad_p9a_lin.json"), holdout = true),
            DatasetSpec("qcom_walk", "walk_out", "C_STRESS", "长距离步行 A52s", File(expanded, "qcom_walk_a52s_lin.json")),
            DatasetSpec("phyphox_s1", "walk_out", "B_SAMESRC", "校园走跑S1", File(expanded, "phyphox_s1_campus_walk_jog.json")),
            DatasetSpec("phyphox_s2", "walk_out", "B_SAMESRC", "校园慢走S2", File(expanded, "phyphox_s2_campus_walk.json")),
            DatasetSpec("phyphox_s3", "walk_out", "B_SAMESRC", "校园快走S3", File(expanded, "phyphox_s3_campus_brisk.json")),
            // Indoor IPIN + user live recordings
            DatasetSpec("ipin_t21_w", "indoor", "A_INDEP", "IPIN t21弱GPS SG24", File(checked, "ipin_t21_indoor_weakgnss_sg24.json")),
            DatasetSpec("ipin_t21_n", "indoor", "A_INDEP", "IPIN t21无GPS SA52", File(checked, "ipin_t21_indoor_nofix_sa52.json")),
            DatasetSpec("ipin_t22", "indoor", "A_INDEP", "IPIN t22室内 SG24[留出]", File(expanded, "ipin_t22_indoor_sg24.json"), holdout = true),
            DatasetSpec("ipin_t23_st", "stairs", "C_STRESS", "IPIN t23楼层交替 SA52", File(expanded, "ipin_t23_indoor_sa52.json")),
            DatasetSpec("ipin_t24_st", "stairs", "C_STRESS", "IPIN t24楼层交替 SG24", File(expanded, "ipin_t24_indoor_sg24.json")),
            DatasetSpec("ipin_t25_st", "stairs", "C_STRESS", "IPIN t25楼层交替 SG24", File(expanded, "ipin_t25_indoor_sg24.json")),
            DatasetSpec("ipin_t31_sg", "indoor", "A_INDEP", "IPIN t31混合 SG24", File(checked, "ipin_t31_mixed_gnss_sg24.json")),
            DatasetSpec("ipin_t31_sa", "indoor", "A_INDEP", "IPIN t31无GPS SA52", File(expanded, "ipin_t31_mixed_sa52.json")),
            DatasetSpec("ipin_t32", "indoor", "A_INDEP", "IPIN t32漂移 SG24", File(checked, "ipin_t32_drift_gnss_sg24.json")),
            DatasetSpec("ipin_test01", "indoor", "A_INDEP", "IPIN test01跨楼层", File(checked, "ipin_test01_multifloor_nofix.json")),
            DatasetSpec("user_in01", "indoor", "C_STRESS", "实机室内01(WiFi中断)", File(rec, "indoor-01-wifi-interrupted/events.json")),
            DatasetSpec("user_in02", "indoor", "C_STRESS", "实机室内02(热点步行)", File(rec, "indoor-02-hotspot/adjusted.json")),
            DatasetSpec("hw_live01", "indoor", "C_STRESS", "华为真机01(0速/拖尾)", File(legacy, "harmony_live_walk1_indoor_sup.json")),
            DatasetSpec("hw_live02", "indoor", "C_STRESS", "华为真机02(多径跳点)", File(legacy, "harmony_live_walk2_multipath_spike.json")),
            DatasetSpec("hw_live03", "indoor", "C_STRESS", "华为真机03(81k缓存+撞击)", File(legacy, "harmony_live_walk3_full_indoor.json")),
        )
    }

    private fun runSuite(
        catalog: List<DatasetSpec>,
        factory: (DatasetSpec) -> SpeedPipelineAdapter,
    ): List<EvalResult> = catalog.map { spec -> evalDataset(spec, factory(spec)) }

    @Suppress("UNCHECKED_CAST")
    private fun evalDataset(spec: DatasetSpec, adapter: SpeedPipelineAdapter): EvalResult {
        val raw = MiniJson.parse(spec.file.readText())
        val rootObj = raw as? Map<String, Any?>
        val meta = rootObj?.get("meta") as? Map<String, Any?>
        val posiDist = (meta?.get("posiDistanceM") as? Number)?.toDouble()
        val refDistMeta = posiDist ?: (meta?.get("refDistM") as? Number)?.toDouble()
        val rawEvents = (rootObj?.get("events") ?: raw) as List<Map<String, Any?>>
        val rawTruth = (rootObj?.get("truth") as? List<Map<String, Any?>>).orEmpty()

        val events = ArrayList<ReplayEvent>(rawEvents.size)
        for (m in rawEvents) {
            val t = (m["t"] as Number).toLong()
            val type = m["type"] as String
            val measured = (m["measured"] as? Number)?.toLong()
                ?: (m["ageMs"] as? Number)?.let { max(0L, t - it.toLong()) }
            val lat = ((m["latitude"] ?: m["lat"]) as? Number)?.toDouble() ?: Double.NaN
            val lng = ((m["longitude"] ?: m["lng"]) as? Number)?.toDouble() ?: Double.NaN
            val alt = ((m["altitude"] ?: m["alt"]) as? Number)?.toDouble() ?: 0.0
            val acc = (m["accuracy"] as? Number)?.toDouble() ?: Double.NaN
            val speed = (m["speed"] as? Number)?.toDouble() ?: -1.0
            val sAcc = (m["speedAccuracy"] as? Number)?.toDouble() ?: -1.0
            val dir = (m["direction"] as? Number)?.toDouble() ?: -1.0
            val net = (m["network"] as? Boolean) ?: ((m["sourceType"] as? Number)?.toInt() == 2)
            val x = (m["x"] as? Number)?.toDouble() ?: Double.NaN
            val y = (m["y"] as? Number)?.toDouble() ?: Double.NaN
            val z = (m["z"] as? Number)?.toDouble() ?: Double.NaN
            val w = (m["w"] as? Number)?.toDouble() ?: Double.NaN
            events.add(ReplayEvent(t, type, measured, lat, lng, alt, acc, speed, sAcc, dir, net, x, y, z, w))
        }

        val truth = ArrayList<TruthPoint>(rawTruth.size)
        for (m in rawTruth) {
            val t = (m["t"] as Number).toLong()
            val kmh = (m["kmh"] as? Number)?.toDouble()
            val sp = (m["speed"] as? Number)?.toDouble()
            val mps = kmh?.div(3.6) ?: sp
            truth.add(TruthPoint(t, mps?.takeIf { it.isFinite() }))
        }

        var ti = 0
        var sqErr = 0.0
        var nTruth = 0L
        var truthDistM = 0.0
        var maxOvershoot = 0.0
        var falseMotionMs = 0L
        var activeMs = 0L
        var maxSpd = 0.0
        var lastT = -1L
        val absSamples = ArrayList<Pair<Double, Long>>(1024)

        var gtQuietMs = 0L; var startArmed = false; var startRampMs = 0L; var awaitStart = -1L
        var gtMoveMs = 0L; var stopArmed = false; var stopDecelMs = 0L; var awaitStop = -1L
        var missedStarts = 0; var missedStops = 0; var briefStopDips = 0
        var indeterminateStarts = 0; var indeterminateStops = 0
        val startLats = ArrayList<Double>()
        val stopLats = ArrayList<Double>()

        fun truthAt(t: Long): Double? {
            while (ti + 1 < truth.size && truth[ti + 1].t <= t) ti++
            if (truth.isEmpty() || t < truth[0].t || t > truth.last().t) return null
            val a = truth[ti]
            val sa = a.speedMps ?: return null
            if (ti + 1 >= truth.size || t == a.t) return sa
            val b = truth[ti + 1]
            if (b.t == a.t) return sa
            val sb = b.speedMps ?: return null
            if (b.t - a.t > 500L) return null
            val f = ((t - a.t).toDouble() / (b.t - a.t).toDouble()).coerceIn(0.0, 1.0)
            return sa + (sb - sa) * f
        }

        fun accountUntil(targetT: Long) {
            var cur = lastT
            while (cur < targetT) {
                val next = min(targetT, cur + 100L)
                val dt = next - cur
                val spd = adapter.displaySpeed(cur)
                if (spd > maxSpd) maxSpd = spd
                if (spd >= 0.4) activeMs += dt
                val gt = if (posiDist != null) null else truthAt(cur)
                if (gt != null) {
                    val err = spd - gt
                    val ae = abs(err)
                    sqErr += err * err * dt
                    nTruth += dt
                    truthDistM += gt * dt / 1000.0
                    absSamples.add(Pair(ae, dt))
                    if (err > maxOvershoot) maxOvershoot = err
                    if (gt <= 0.15 && spd >= 0.4) falseMotionMs += dt

                    if (awaitStart >= 0L) {
                        if (spd >= 0.5) {
                            startLats.add((cur - awaitStart).toDouble())
                            awaitStart = -1L
                        } else if (gt < 0.5 || cur - awaitStart > 15_000L) {
                            missedStarts++
                            awaitStart = -1L
                        }
                    }
                    if (gt <= 0.2) {
                        gtQuietMs += dt
                        if (gtQuietMs >= 2000L) { startArmed = true; startRampMs = 0L }
                    } else if (startArmed) {
                        if (gt >= 0.8) {
                            if (spd >= 0.5) startLats.add(0.0) else awaitStart = cur
                            startArmed = false; gtQuietMs = 0L; startRampMs = 0L
                        } else {
                            startRampMs += dt
                            if (startRampMs > 15_000L) { startArmed = false; gtQuietMs = 0L; startRampMs = 0L }
                        }
                    } else {
                        gtQuietMs = 0L
                    }

                    if (awaitStop >= 0L) {
                        if (spd < 0.4) {
                            stopLats.add((cur - awaitStop).toDouble())
                            awaitStop = -1L
                        } else if (gt > 0.35) {
                            if (cur - awaitStop >= 1000L) missedStops++ else briefStopDips++
                            awaitStop = -1L
                        } else if (cur - awaitStop > 15_000L) {
                            missedStops++
                            awaitStop = -1L
                        }
                    }
                    if (gt >= 1.5) {
                        gtMoveMs += dt
                        if (gtMoveMs >= 2000L) { stopArmed = true; stopDecelMs = 0L }
                    } else if (stopArmed) {
                        if (gt <= 0.15) {
                            if (spd < 0.4) stopLats.add(0.0) else awaitStop = cur
                            stopArmed = false; gtMoveMs = 0L; stopDecelMs = 0L
                        } else {
                            stopDecelMs += dt
                            if (stopDecelMs > 20_000L) { stopArmed = false; gtMoveMs = 0L; stopDecelMs = 0L }
                        }
                    } else {
                        gtMoveMs = 0L
                    }
                } else {
                    if (awaitStart >= 0L) { indeterminateStarts++; awaitStart = -1L }
                    if (awaitStop >= 0L) { indeterminateStops++; awaitStop = -1L }
                    gtQuietMs = 0L; startArmed = false; startRampMs = 0L
                    gtMoveMs = 0L; stopArmed = false; stopDecelMs = 0L
                }
                adapter.advance(next)
                cur = next
            }
        }

        for (ev in events) {
            if (lastT >= 0L && ev.t > lastT) accountUntil(ev.t)
            adapter.advance(ev.t)
            when (ev.type) {
                "rotation" -> adapter.onRotation(ev.t, ev.x, ev.y, ev.z, ev.w)
                "linear" -> adapter.onLinear(ev.t, ev.x, ev.y, ev.z)
                "accel" -> adapter.onAccel(ev.t, ev.x, ev.y, ev.z)
                "fix", "location" -> adapter.onFix(ev)
            }
            lastT = ev.t
        }
        if (awaitStart >= 0L) indeterminateStarts++
        if (awaitStop >= 0L) indeterminateStops++

        val durSec = if (events.size > 1) (events.last().t - events.first().t) / 1000.0 else 0.0
        return EvalResult(
            spec = spec,
            durSec = durSec,
            rmse = if (nTruth > 0L) sqrt(sqErr / nTruth) else null,
            p95 = weightedQuantile(absSamples, 0.95),
            overshoot = if (nTruth > 0L) maxOvershoot else null,
            cov = if (durSec > 0.0) nTruth / (durSec * 1000.0) else 0.0,
            falseSec = falseMotionMs / 1000.0,
            activeSec = activeMs / 1000.0,
            startStats = statsOf(startLats, missedStarts, 0, indeterminateStarts),
            stopStats = statsOf(stopLats, missedStops, briefStopDips, indeterminateStops),
            startEvents = startLats,
            stopEvents = stopLats,
            totalDist = adapter.totalDistanceMeters(),
            trackDist = adapter.trackDistanceMeters(),
            walkDist = adapter.walkDistanceMeters(),
            refDist = refDistMeta ?: truthDistM.takeIf { it > 0.0 },
            fixes = adapter.trackFixCount(),
            peakKmh = maxSpd * 3.6,
        )
    }

    private fun weightedQuantile(samples: MutableList<Pair<Double, Long>>, q: Double): Double? {
        if (samples.isEmpty()) return null
        samples.sortBy { it.first }
        var total = 0L
        for (s in samples) total += s.second
        var acc = 0L
        val target = total * q
        for (s in samples) {
            acc += s.second
            if (acc >= target) return s.first
        }
        return samples.last().first
    }

    private fun statsOf(arr: List<Double>, missed: Int, briefDips: Int, ind: Int): LatencySummary {
        if (arr.isEmpty()) return LatencySummary(0, null, null, null, missed, briefDips, ind)
        val s = arr.sorted()
        val mid = s.size ushr 1
        val median = if (s.size % 2 == 1) s[mid] else (s[mid - 1] + s[mid]) / 2.0
        val p95 = s[min(s.size - 1, (s.size * 0.95).toInt())]
        return LatencySummary(s.size, median, p95, s.last(), missed, briefDips, ind)
    }

    private fun printSummary(title: String, results: List<EvalResult>) {
        println("\n======================================================================")
        println("=== $title (共 ${results.size} 份数据) ===")
        println("======================================================================")

        fun summarize(tag: String, pred: (EvalResult) -> Boolean) {
            val rows = results.filter(pred)
            if (rows.isEmpty()) return
            val meanRmse = rows.mapNotNull { it.rmse }.average()
            val allStarts = rows.flatMap { it.startEvents }
            val allStops = rows.flatMap { it.stopEvents }
            val sStat = statsOf(allStarts, rows.sumOf { it.startStats.missed }, 0, rows.sumOf { it.startStats.indeterminate })
            val eStat = statsOf(allStops, rows.sumOf { it.stopStats.missed }, rows.sumOf { it.stopStats.briefDips }, rows.sumOf { it.stopStats.indeterminate })
            val sStr = if (sStat.count > 0) "n=${sStat.count} 中位=${"%.0f".format(Locale.US, sStat.medianMs)}ms P95=${"%.0f".format(Locale.US, sStat.p95Ms)}ms (漏=${sStat.missed})" else "N/A (漏=${sStat.missed})"
            val eStr = if (eStat.count > 0) "n=${eStat.count} 中位=${"%.0f".format(Locale.US, eStat.medianMs)}ms P95=${"%.0f".format(Locale.US, eStat.p95Ms)}ms (漏=${eStat.missed},短顿=${eStat.briefDips})" else "N/A (漏=${eStat.missed})"
            println(String.format(Locale.US, "  %-34s n=%2d | meanRMSE=%.3f m/s (%.2f km/h) | 起: %s | 停: %s", tag, rows.size, meanRmse, meanRmse * 3.6, sStr, eStr))
        }

        summarize("Tier A 运动总计 (COV>=60%)") { it.spec.tier == "A_INDEP" && !it.spec.stationary && it.rmse != null && it.cov >= 0.6 }
        summarize("  ├─ Tier A 汽车 (RTK)") { it.spec.tier == "A_INDEP" && it.spec.cat == "car" && it.rmse != null && it.cov >= 0.6 }
        summarize("  ├─ Tier A 摩托车道路 (独立轮速)") { it.spec.tier == "A_INDEP" && it.spec.cat == "moto" && !it.spec.stationary && it.rmse != null && it.cov >= 0.6 }
        summarize("  └─ Tier A 户外步行 (RTK)") { it.spec.tier == "A_INDEP" && it.spec.cat == "walk_out" && it.rmse != null && it.cov >= 0.6 }
        summarize("Tier A 静止防漂移 (独立真值)") { it.spec.tier == "A_INDEP" && it.spec.stationary && it.rmse != null }
        summarize("Tier A Hold-out 严格运动对照集") { it.spec.holdout && it.spec.tier == "A_INDEP" && !it.spec.stationary && it.rmse != null && it.cov >= 0.6 }
        summarize("Tier B 同源高频跟速 (COV>=60%)") { it.spec.tier == "B_SAMESRC" && !it.spec.stationary && it.rmse != null && it.cov >= 0.6 }
        summarize("Tier C 极端退化/低覆盖压测") { it.spec.tier == "C_STRESS" && it.rmse != null }

        // Key indoor & anti-false-motion highlights
        val ipinRows = results.filter { it.spec.id.startsWith("ipin_") && it.refDist != null && it.refDist > 0.0 }
        if (ipinRows.isNotEmpty()) {
            println("\n  [室内 IPIN 路标里程表现]")
            for (r in ipinRows) {
                val pct = (r.totalDist / r.refDist!! - 1.0) * 100.0
                println(String.format(Locale.US, "    %-22s 路标=%6.1fm | 测得=%6.1fm (偏差=%+6.1f%%) | 峰值=%4.1f km/h", r.spec.label, r.refDist, r.totalDist, pct, r.peakKmh))
            }
        }
        val keyStressIds = listOf("moto_vib", "ds06_static_p7", "moto_uni_id1", "moto_uni_sw2", "shl_subway", "shl_train", "moto_nin_c1", "moto_nin_c2", "hw_live01", "hw_live02", "hw_live03")
        println("\n  [关键异常/压测样本明细]")
        for (id in keyStressIds) {
            val r = results.firstOrNull { it.spec.id == id } ?: continue
            val rmseStr = r.rmse?.let { String.format(Locale.US, "RMSE=%.3f", it) } ?: "无真值"
            println(String.format(Locale.US, "    %-24s %s | 误动=%4.1fs | 活跃=%5.1fs | 总距=%6.1fm | 峰值=%5.1f km/h", r.spec.label, rmseStr, r.falseSec, r.activeSec, r.totalDist, r.peakKmh))
        }
    }

    /** Compact zero-dependency recursive-descent JSON parser for replay datasets. */
    private object MiniJson {
        fun parse(text: String): Any? = Parser(text).parseValue()

        private class Parser(private val s: String) {
            private var i = 0
            private val n = s.length

            private fun skipWs() {
                while (i < n && s[i] <= ' ') i++
            }

            fun parseValue(): Any? {
                skipWs()
                if (i >= n) return null
                return when (s[i]) {
                    '{' -> parseObject()
                    '[' -> parseArray()
                    '"' -> parseString()
                    't' -> { i += 4; true }
                    'f' -> { i += 5; false }
                    'n' -> { i += 4; null }
                    else -> parseNumber()
                }
            }

            private fun parseObject(): Map<String, Any?> {
                i++ // '{'
                val map = LinkedHashMap<String, Any?>()
                skipWs()
                if (i < n && s[i] == '}') { i++; return map }
                while (i < n) {
                    skipWs()
                    val key = parseString()
                    skipWs()
                    if (i < n && s[i] == ':') i++
                    map[key] = parseValue()
                    skipWs()
                    if (i < n && s[i] == ',') { i++; continue }
                    if (i < n && s[i] == '}') { i++; break }
                    break
                }
                return map
            }

            private fun parseArray(): List<Any?> {
                i++ // '['
                val list = ArrayList<Any?>()
                skipWs()
                if (i < n && s[i] == ']') { i++; return list }
                while (i < n) {
                    list.add(parseValue())
                    skipWs()
                    if (i < n && s[i] == ',') { i++; continue }
                    if (i < n && s[i] == ']') { i++; break }
                    break
                }
                return list
            }

            private fun parseString(): String {
                i++ // '"'
                val start = i
                var hasEscape = false
                while (i < n && s[i] != '"') {
                    if (s[i] == '\\') { hasEscape = true; i += 2 } else i++
                }
                val raw = s.substring(start, i)
                if (i < n && s[i] == '"') i++
                if (!hasEscape) return raw
                val sb = StringBuilder(raw.length)
                var j = 0
                while (j < raw.length) {
                    if (raw[j] == '\\' && j + 1 < raw.length) {
                        when (raw[j + 1]) {
                            '"' -> sb.append('"')
                            '\\' -> sb.append('\\')
                            '/' -> sb.append('/')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> if (j + 5 < raw.length) {
                                sb.append(raw.substring(j + 2, j + 6).toInt(16).toChar())
                                j += 4
                            }
                            else -> sb.append(raw[j + 1])
                        }
                        j += 2
                    } else {
                        sb.append(raw[j++])
                    }
                }
                return sb.toString()
            }

            private fun parseNumber(): Number {
                val start = i
                var isFloat = false
                if (i < n && s[i] == '-') i++
                while (i < n) {
                    val c = s[i]
                    if (c in '0'..'9') { i++ }
                    else if (c == '.' || c == 'e' || c == 'E' || c == '+' || c == '-') { isFloat = true; i++ }
                    else break
                }
                val token = s.substring(start, i)
                return if (isFloat) token.toDouble() else token.toLongOrNull() ?: token.toDouble()
            }
        }
    }
}
