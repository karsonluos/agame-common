package com.robining.games.trajectory

import com.robining.games.trajectory.geom.GeoMath
import com.robining.games.trajectory.speed.CoreSpeedProcessor
import com.robining.games.trajectory.speed.FusedRawFix
import com.robining.games.trajectory.speed.FusedSpeedTrackPipeline
import com.robining.games.trajectory.speed.HybridLiveSpeedController
import com.robining.games.trajectory.speed.LocationTier
import com.robining.games.trajectory.speed.LocationTierRouter
import com.robining.games.trajectory.speed.NetworkTrackFilter
import com.robining.games.trajectory.speed.PositionSpeedEstimator
import com.robining.games.trajectory.speed.RoutedMapFix
import com.robining.games.trajectory.speed.SpeedFusionEngine
import com.robining.games.trajectory.speed.SpeedObservation
import com.robining.games.trajectory.speed.SpeedObservationSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos

class SpeedFusionEngineTest {

    @Test
    fun coreSpeedTracksHighDynamicsBrakingAndRejectsStationaryDopplerSpike() {
        val core = CoreSpeedProcessor(150.0)
        core.onLocation(SpeedObservation(20.0, 0.3, 1_000_000_000L, SpeedObservationSource.GNSS), 1000L, 20.0)
        core.onLocation(SpeedObservation(20.0, 0.3, 2_000_000_000L, SpeedObservationSource.GNSS), 2000L, 20.0)
        core.onLocation(SpeedObservation(10.0, 0.3, 3_000_000_000L, SpeedObservationSource.GNSS), 3000L, 15.0)
        val braked = core.speedForDisplay(3000L)
        assertNotNull(braked)
        assertTrue("Expected immediate high-dynamics brake response < 13 m/s, got $braked", braked!! < 13.0)

        // Stationary Doppler glitch (>10 m/s with <2m displacement) must be rejected
        core.reset()
        core.onLocation(SpeedObservation(0.0, 0.2, 5_000_000_000L, SpeedObservationSource.GNSS), 5000L, 0.1)
        core.onLocation(SpeedObservation(25.0, 0.3, 6_000_000_000L, SpeedObservationSource.GNSS), 6000L, 0.3)
        assertTrue(core.isStationary())
    }

    @Test
    fun tierRouterSeparatesTrackCoarseIndependentSpeedAndNetworkFixes() {
        val router = LocationTierRouter()
        assertEquals(LocationTier.PRECISE, LocationTierRouter.classify(8.0))
        assertEquals(LocationTier.NORMAL, LocationTierRouter.classify(20.0))
        assertEquals(LocationTier.WEAK, LocationTierRouter.classify(45.0))
        assertEquals(LocationTier.COARSE, LocationTierRouter.classify(120.0))

        val coarseGood = router.route(RoutedMapFix(30.0, 104.0, 80.0, 10_000L, false), false, 18.0, 0.6, 10_000L)
        assertFalse(coarseGood.acceptTrack)
        assertTrue(coarseGood.independentGnssSpeed)

        val coarseNoisy = router.route(RoutedMapFix(30.0, 104.0, 80.0, 11_000L, false), false, 18.0, 2.5, 11_000L)
        assertFalse(coarseNoisy.independentGnssSpeed)

        val netFix = router.route(RoutedMapFix(30.0, 104.0, 20.0, 12_000L, true), true, 5.0, 0.3, 12_000L)
        assertFalse(netFix.acceptTrack)
        assertFalse(netFix.independentGnssSpeed)
    }

    @Test
    fun positionSpeedEstimatorDetectsRedLightJitterStopAndProtectsSlowStraightCreep() {
        val est = PositionSpeedEstimator(150.0)
        val degLatPerM = 1.0 / 111_195.0
        val degLngPerM = 1.0 / (111_195.0 * cos(Math.toRadians(30.0)))
        var prevLat = 30.0
        var prevLng = 104.0
        var prevT = 20_000L
        val jitters = arrayOf(doubleArrayOf(1.2, 0.0), doubleArrayOf(-1.1, 0.5), doubleArrayOf(0.9, -0.8))
        var stopped = false
        for (j in jitters) {
            val lat = 30.0 + j[0] * degLatPerM
            val lng = 104.0 + j[1] * degLngPerM
            val t = prevT + 1000L
            val step = GeoMath.distanceMeters(prevLat, prevLng, lat, lng)
            val res = est.evaluate(prevLat, prevLng, prevT, lat, lng, t, 8.0, step)
            if (res.positionStop) stopped = true
            prevLat = lat; prevLng = lng; prevT = t
        }
        assertTrue("Expected centroid cluster red-light stop", stopped)

        est.reset()
        prevLat = 30.0; prevLng = 104.0; prevT = 30_000L
        var creepDetected = false
        for (i in 1..3) {
            val lat = 30.0 + i * 1.8 * degLatPerM
            val t = 30_000L + i * 1000L
            val step = GeoMath.distanceMeters(prevLat, prevLng, lat, prevLng)
            val res = est.evaluate(prevLat, prevLng, prevT, lat, prevLng, t, 6.0, step)
            assertFalse("Straight slow creep must not falsely trigger stop", res.positionStop)
            val obs = res.observation
            if (obs != null && obs.metersPerSecond >= 1.2) {
                creepDetected = true
            }
            prevLat = lat; prevT = t
        }
        assertTrue("Expected straight slow-creep speed observation", creepDetected)
    }

    @Test
    fun speedFusionEngineSuppressesGaitOnOpenSkyHighConfGnss() {
        val engine = SpeedFusionEngine(150.0, enableVerticalGait = true)
        // Open-sky high-conf stationary GNSS (acc <= 10m, 0 < sAcc <= 0.35) suppresses gait (anti high-knees)
        engine.onLocation(
            SpeedObservation(0.0, 0.25, 10_000_000_000L, SpeedObservationSource.GNSS),
            nowMs = 10_000L,
            displacement = 0.0,
            accuracyMeters = 6.0,
        )
        assertTrue(engine.gait.isSuppressed(11_000L))
    }

    @Test
    fun fusedPipelineConfirmsOutdoorStartAfterTwoConsistentFixesAndRejectsGlitch() {
        val pipeline = FusedSpeedTrackPipeline()
        // First fix: cold-start 100m glitch
        val f1 = pipeline.processFix(
            FusedRawFix(
                latitude = 30.001, longitude = 104.0, accuracyMeters = 8.0,
                speedMetersPerSecond = 0.0, speedAccuracyMetersPerSecond = 0.2,
                measuredMonoMs = 1000L, receivedMonoMs = 1000L,
            ),
        )
        assertNotNull(f1.trackFix)
        assertFalse(f1.trackFix!!.confirmedOutdoorStart)

        // Second fix: 110m away from glitch -> Kalman strike 1 rejects and clears candidate
        val f2 = pipeline.processFix(
            FusedRawFix(
                latitude = 30.0, longitude = 104.0, accuracyMeters = 7.0,
                speedMetersPerSecond = 0.0, speedAccuracyMetersPerSecond = 0.2,
                measuredMonoMs = 2000L, receivedMonoMs = 2000L,
            ),
        )
        assertEquals(null, f2.trackFix)

        // Third fix: confirms real location (Kalman resets & accepts, sets fresh candidate)
        val f3 = pipeline.processFix(
            FusedRawFix(
                latitude = 30.00001, longitude = 104.0, accuracyMeters = 6.0,
                speedMetersPerSecond = 0.0, speedAccuracyMetersPerSecond = 0.2,
                measuredMonoMs = 3000L, receivedMonoMs = 3000L,
            ),
        )
        assertNotNull(f3.trackFix)
        assertFalse(f3.trackFix!!.confirmedOutdoorStart)

        // Fourth fix: 1m from third -> 2 consecutive accepted open-sky fixes -> confirmed!
        val f4 = pipeline.processFix(
            FusedRawFix(
                latitude = 30.00002, longitude = 104.0, accuracyMeters = 6.0,
                speedMetersPerSecond = 0.0, speedAccuracyMetersPerSecond = 0.2,
                measuredMonoMs = 4000L, receivedMonoMs = 4000L,
            ),
        )
        assertNotNull(f4.trackFix)
        assertTrue(f4.trackFix!!.confirmedOutdoorStart)
    }

    @Test
    fun hybridLiveSpeedControllerCombinesCoreGnssWithPedometerFallback() {
        val controller = HybridLiveSpeedController(150.0)
        // Outdoor GNSS driving speed uses CoreSpeedProcessor
        controller.onLocationFix(
            latitude = 30.0, longitude = 104.0, accuracyMeters = 6.0,
            speedMetersPerSecond = 25.0, speedAccuracyMetersPerSecond = 0.3,
            measuredNanos = 1_000_000_000L, nowNanos = 1_000_000_000L,
            isNetworkOrFused = false,
        )
        val driving = controller.speedForDisplay(1_000_000_000L)
        assertNotNull(driving)
        assertTrue("Expected driving speed > 20 m/s, got $driving", driving!! > 20.0)

        // GNSS loss resets coreSpeed, while hardware pedometer steps provide walking speed fallback
        controller.invalidateGnss()
        for (i in 1..6) {
            controller.onStep(20_000_000_000L + i * 500_000_000L)
        }
        assertTrue(controller.hasMotionEvidence)
        val walkFallback = controller.speedForDisplay(23_200_000_000L)
        assertNotNull(walkFallback)
        assertTrue("Expected pedometer fallback speed > 0.8 m/s, got $walkFallback", walkFallback!! > 0.8)
    }

    @Test
    fun indoorMultipathAndStandUpHandMotionDoNotTriggerSpeedOrDriftDistance() {
        val core = CoreSpeedProcessor(150.0)
        // 1) Low-confidence indoor GNSS (sAcc>=0.85) with <2*sd noise must stay stationary even when IMU is active (standing up)
        for (t in 1000L..1600L step 20L) {
            core.onMotion(t, 1.5, 2.2)
        }
        core.onLocation(SpeedObservation(1.40, 1.18, 1_500_000_000L, SpeedObservationSource.GNSS), 1500L, 1.6)
        core.onLocation(SpeedObservation(2.40, 1.37, 2_500_000_000L, SpeedObservationSource.GNSS), 2500L, 3.7)
        assertTrue("Indoor <2sigma multipath during stand-up must stay stationary", core.isStationary())

        // 2) After receiving weak GNSS (sAcc>=0.75), open-loop IMU-only speculative launch must be suppressed
        for (t in 2600L..3400L step 20L) {
            core.onMotion(t, 1.2, 1.5)
        }
        assertTrue("IMU speculative launch must stay locked under weak indoor GNSS", core.isStationary())
        assertFalse(core.isSpeculativeLaunch())

        // 3) Stationary drift anchor bomb: drifting 15m slowly while stationary must silently re-anchor without banking distance
        val pipeline = FusedSpeedTrackPipeline(150.0, enableVerticalGait = false)
        val degLatPerM = 1.0 / 111_195.0
        var totalDist = 0.0
        for (i in 0..15) {
            val t = 10_000L + i * 1000L
            val res = pipeline.processFix(
                FusedRawFix(
                    latitude = 30.0 + i * 1.1 * degLatPerM,
                    longitude = 104.0,
                    accuracyMeters = 10.0,
                    speedMetersPerSecond = 0.7,
                    speedAccuracyMetersPerSecond = 0.9,
                    measuredMonoMs = t,
                    receivedMonoMs = t,
                ),
            )
            totalDist += res.trackFix?.distanceDeltaMeters ?: 0.0
        }
        assertEquals(0.0, totalDist, 1e-6)
        assertTrue(pipeline.fusion.isStationary())
    }

    @Test
    fun outdoorPreciseSlowWalkPreservesTrackPointsAndBlocksRestDrift() {
        val pipeline = FusedSpeedTrackPipeline(150.0, enableVerticalGait = true)
        val degLatPerM = 1.0 / 111_195.0
        var lat = 30.0
        var trackPointsWithDist = 0
        var gpsDist = 0.0
        var walkEstDist = 0.0

        // 1) 40s outdoor leisurely walk: acc=5m, rawSpeed=0.35 m/s, sAcc=0.45 m/s + active 2Hz vertical gait
        for (sec in 1..40) {
            val baseMs = sec * 1_000L
            for (k in 0 until 50) {
                val t = baseMs + k * 20L
                val phase = (t % 550L) / 550.0 * 2.0 * Math.PI
                val vz = 1.8 * Math.sin(phase)
                val hx = 0.9 * Math.cos(phase)
                pipeline.onRotation(t, 0.0, 0.0, 0.0, 1.0)
                pipeline.onLinear(t, hx, 0.0, vz)
                walkEstDist += pipeline.onMotion(t, 0.2, Math.hypot(hx, vz)).walkingDistanceDeltaMeters
            }
            lat += 1.0 * degLatPerM
            val res = pipeline.processFix(
                FusedRawFix(
                    latitude = lat,
                    longitude = 104.0,
                    accuracyMeters = 5.0,
                    speedMetersPerSecond = 0.35,
                    speedAccuracyMetersPerSecond = 0.45,
                    measuredMonoMs = baseMs + 900L,
                    receivedMonoMs = baseMs + 900L,
                ),
            )
            walkEstDist += res.walkingDistanceDeltaMeters
            val dd = res.trackFix?.distanceDeltaMeters ?: 0.0
            if (dd > 0.0) {
                trackPointsWithDist++
                gpsDist += dd
            }
        }
        assertTrue("Outdoor slow walk must produce dense GPS track points, got $trackPointsWithDist", trackPointsWithDist >= 5)
        assertTrue("Outdoor slow walk GPS distance should track ~30-42m, got $gpsDist", gpsDist >= 25.0)
        assertEquals("Precise outdoor GPS should not leak gait estimated distance", 0.0, walkEstDist, 1e-6)

        // 2) Rest stationary for 25s (including 3m stale anchor residual + 5s Android-style 0.65->0.47 m/s fake Doppler blip)
        var restDist = 0.0
        for (sec in 41..65) {
            val t = sec * 1_000L
            val res = pipeline.processFix(
                FusedRawFix(
                    latitude = lat,
                    longitude = 104.0,
                    accuracyMeters = 6.0,
                    speedMetersPerSecond = 0.0,
                    speedAccuracyMetersPerSecond = 0.35,
                    measuredMonoMs = t,
                    receivedMonoMs = t,
                ),
            )
            restDist += res.trackFix?.distanceDeltaMeters ?: 0.0
        }
        // Fake 5s Doppler blip (0.65 -> 0.53 -> 0.47 -> 0.47 -> 0.37 m/s) with <2.6m wander
        val blipSpeeds = doubleArrayOf(0.65, 0.526, 0.468, 0.468, 0.367)
        val blipOffsetsM = doubleArrayOf(0.09, 0.49, 0.96, 2.04, 2.50)
        for (i in blipSpeeds.indices) {
            val t = (66 + i) * 1_000L
            val res = pipeline.processFix(
                FusedRawFix(
                    latitude = lat + blipOffsetsM[i] * degLatPerM,
                    longitude = 104.0,
                    accuracyMeters = 7.0,
                    speedMetersPerSecond = blipSpeeds[i],
                    speedAccuracyMetersPerSecond = 0.35,
                    measuredMonoMs = t,
                    receivedMonoMs = t,
                ),
            )
            restDist += res.trackFix?.distanceDeltaMeters ?: 0.0
        }
        assertEquals("Rest fake-Doppler blip must add 0m distance", 0.0, restDist, 1e-6)
    }

    @Test
    fun missingSpeedAccuracyTracksOutdoorWalkWithoutColdStartFalseSpeed() {
        val pipeline = FusedSpeedTrackPipeline(150.0, enableVerticalGait = true)
        val degLatPerM = 1.0 / 111_195.0

        // 1) Cold-start single fix with missing sAcc (-1.0) and stale 0.67 m/s speed must stay stationary
        val cold = pipeline.processFix(
            FusedRawFix(
                latitude = 30.0,
                longitude = 104.0,
                accuracyMeters = 4.9,
                speedMetersPerSecond = 0.67,
                speedAccuracyMetersPerSecond = -1.0,
                measuredMonoMs = 1_000L,
                receivedMonoMs = 1_000L,
            ),
        )
        assertEquals(0.0, cold.displaySpeedMps ?: 0.0, 1e-6)
        assertTrue(pipeline.fusion.isStationary())

        // 2) Outdoor walk with missing sAcc (-1.0), acc=5.5m, real translation ~1.05 m/s must unlock & accumulate distance
        var totalDist = 0.0
        var nonZeroFrames = 0
        for (sec in 2..35) {
            val t = sec * 1_000L
            val res = pipeline.processFix(
                FusedRawFix(
                    latitude = 30.0 + (sec - 1) * 1.05 * degLatPerM,
                    longitude = 104.0,
                    accuracyMeters = 5.5,
                    speedMetersPerSecond = 1.05,
                    speedAccuracyMetersPerSecond = -1.0,
                    measuredMonoMs = t,
                    receivedMonoMs = t,
                ),
            )
            if ((res.displaySpeedMps ?: 0.0) >= 0.8) nonZeroFrames++
            totalDist += res.trackFix?.distanceDeltaMeters ?: 0.0
        }
        assertTrue("Missing sAcc outdoor walk should unlock speed, nonZeroFrames=$nonZeroFrames", nonZeroFrames >= 25)
        assertTrue("Missing sAcc outdoor walk should accumulate distance (~30m), got $totalDist", totalDist >= 25.0)
    }

    @Test
    fun lowSpeedOutageZeroesAtThreeSecondsWithoutBreakingHighSpeedHoldOrIndoorGait() {
        // 1) Low-speed (<2.5 m/s) GNSS outage while holding phone (imuMag=1.6, NOT quiet, no gait): must zero by 3.0s
        val lowCore = CoreSpeedProcessor(150.0)
        lowCore.onLocation(SpeedObservation(0.85, 0.25, 1_000_000_000L, SpeedObservationSource.GNSS), 1_000L, 1.0)
        lowCore.onLocation(SpeedObservation(0.80, 0.25, 2_000_000_000L, SpeedObservationSource.GNSS), 2_000L, 0.9)
        assertFalse(lowCore.isStationary())
        // Hand-held non-quiet IMU for 2.9s: still non-zero before 3.0s
        for (t in 2_020L..4_900L step 20L) {
            lowCore.onMotion(t, 0.0, 1.6)
        }
        assertFalse("Should still hold before 3.0s outage", lowCore.isStationary())
        // At 3.0s after last estimate (5_000ms): must zero out immediately
        lowCore.onMotion(5_000L, 0.0, 1.6)
        assertTrue("Low-speed outage with non-quiet hand motion must zero at 3.0s", lowCore.isStationary())
        assertEquals(0.0, lowCore.speedForDisplay(5_000L) ?: -1.0, 1e-6)

        // Also verify speedForDisplay alone (no IMU callbacks) zeroes at 3.0s for low speed
        val noImuCore = CoreSpeedProcessor(150.0)
        noImuCore.onLocation(SpeedObservation(0.90, 0.25, 1_000_000_000L, SpeedObservationSource.GNSS), 1_000L, 1.0)
        noImuCore.onLocation(SpeedObservation(0.90, 0.25, 2_000_000_000L, SpeedObservationSource.GNSS), 2_000L, 1.0)
        assertTrue((noImuCore.speedForDisplay(4_800L) ?: 0.0) > 0.5)
        assertEquals(0.0, noImuCore.speedForDisplay(5_000L) ?: -1.0, 1e-6)
        assertTrue(noImuCore.isStationary())

        // 2) High-speed (>=2.5 m/s) short tunnel outage (4.5s) must STILL hold non-zero speed up to HOLD_MS (8s)
        val fastCore = CoreSpeedProcessor(150.0)
        fastCore.onLocation(SpeedObservation(12.0, 0.30, 1_000_000_000L, SpeedObservationSource.GNSS), 1_000L, 12.0)
        fastCore.onLocation(SpeedObservation(12.0, 0.30, 2_000_000_000L, SpeedObservationSource.GNSS), 2_000L, 12.0)
        for (t in 2_020L..6_500L step 20L) {
            fastCore.onMotion(t, 0.0, 1.2)
        }
        assertFalse("High-speed 4.5s tunnel outage must still hold", fastCore.isStationary())
        assertTrue("High-speed tunnel display should stay near 12 m/s", (fastCore.speedForDisplay(6_500L) ?: 0.0) > 10.0)

        // 3) Active indoor vertical gait refreshes estimateMs and must NOT zero out after 5s of GNSS outage
        val gaitPipeline = FusedSpeedTrackPipeline(150.0, enableVerticalGait = true)
        gaitPipeline.processFix(
            FusedRawFix(
                latitude = 30.0,
                longitude = 104.0,
                accuracyMeters = 5.0,
                speedMetersPerSecond = 1.2,
                speedAccuracyMetersPerSecond = 0.3,
                measuredMonoMs = 1_000L,
                receivedMonoMs = 1_000L,
            ),
        )
        // Walk with clean 1.8Hz vertical gait for 6 seconds with NO GNSS updates
        var lastDisplay = 0.0
        for (t in 1_020L..7_000L step 20L) {
            val phase = (t % 550L) / 550.0 * 2.0 * Math.PI
            val vz = 2.0 * Math.sin(phase)
            val hx = 0.8 * Math.cos(phase)
            gaitPipeline.onRotation(t, 0.0, 0.0, 0.0, 1.0)
            gaitPipeline.onLinear(t, hx, 0.0, vz)
            val out = gaitPipeline.onMotion(t, 0.1, Math.hypot(hx, vz))
            out.displaySpeedMps?.let { lastDisplay = it }
        }
        val finalDisplay = gaitPipeline.fusion.speedForDisplay(7_000L) ?: 0.0
        assertFalse("Active indoor gait must keep speed alive past 3s GNSS outage", gaitPipeline.fusion.isStationary())
        assertTrue("Active indoor gait display speed should remain > 0.6 m/s, got last=$lastDisplay final=$finalDisplay", lastDisplay > 0.6 && finalDisplay > 0.6)
    }

    @Test
    fun smoothVehicleLaunchWithConservativeSaccUnlocksAndDoesNotDropWhileIndoorMultipathStaysBlocked() {
        // 1) Garage exit: acc=3.8m, 1:1 step/speed, conservative Fused sAcc=1.7..2.1, transient IMU dips (<500ms)
        val core = CoreSpeedProcessor(150.0)
        core.onLocation(SpeedObservation(0.0, 0.1, 1_000_000_000L, SpeedObservationSource.GNSS), 1_000L, 0.2, 3.8)
        assertTrue(core.isStationary())
        // Simulate real car vibration (~0.5 m/s^2) with brief 0.30 dips right at fix timestamps (not >=500ms quiet)
        val speeds = doubleArrayOf(2.98, 3.15, 3.82, 3.74)
        val sAccs = doubleArrayOf(1.76, 1.70, 1.69, 1.67)
        val steps = doubleArrayOf(3.00, 3.32, 3.90, 3.91)
        for (i in speeds.indices) {
            val baseMs = (i + 2) * 1_000L
            core.onMotion(baseMs - 200L, 0.3, 0.55)
            core.onMotion(baseMs - 40L, 0.1, 0.30) // transient <500ms dip right before fix
            core.onLocation(
                SpeedObservation(speeds[i], sAccs[i], baseMs * 1_000_000L, SpeedObservationSource.GNSS),
                baseMs,
                steps[i],
                3.8,
            )
        }
        assertFalse("Garage exit with acc=3.8m and 1:1 displacement must unlock within 2-3 frames", core.isStationary())
        assertTrue("Expected unlocked speed > 2.5 m/s", (core.speedForDisplay(5_000L) ?: 0.0) > 2.5)

        // 2) Smooth cruising (!stationary, longQuiet >= 1.2s) at 2.1-2.9 m/s with sAcc=0.9-1.16 and 1:1 step must NOT drop to 0
        for (t in 5_020L..7_000L step 20L) {
            core.onMotion(t, 0.05, 0.12) // longQuiet = true
        }
        core.onLocation(SpeedObservation(2.90, 1.16, 6_000_000_000L, SpeedObservationSource.GNSS), 6_000L, 3.07, 9.9)
        core.onLocation(SpeedObservation(2.13, 0.87, 7_000_000_000L, SpeedObservationSource.GNSS), 7_000L, 2.13, 9.9)
        assertFalse("Smooth cruising with 1:1 displacement must not falsely stop on longQuiet", core.isStationary())
        assertTrue("Cruising speed must stay > 1.8 m/s", (core.speedForDisplay(7_000L) ?: 0.0) > 1.8)

        // 3) Indoor window multipath (acc=7.7m, step/speed=0.70, steady quiet IMU) must remain strictly locked at 0
        val indoor = CoreSpeedProcessor(150.0)
        for (i in 1..4) {
            val t = i * 1_000L
            for (m in (t - 800L)..t step 200L) {
                indoor.onMotion(m, 0.0, 0.15)
            }
            indoor.onLocation(
                SpeedObservation(2.65, 1.06, t * 1_000_000L, SpeedObservationSource.GNSS),
                t,
                1.85,
                7.7,
            )
        }
        assertTrue("Indoor window multipath (acc=7.7m, step/spd=0.70) must stay stationary", indoor.isStationary())
    }

    @Test
    fun isolatedChipZeroSpeedGlitchDuringCyclingIsIgnoredWhileRealStopZeroesImmediately() {
        val core = CoreSpeedProcessor(150.0)
        core.onLocation(SpeedObservation(3.3, 0.35, 1_000_000_000L, SpeedObservationSource.GNSS), 1_000L, 3.5, 4.5)
        core.onLocation(SpeedObservation(3.3, 0.35, 2_000_000_000L, SpeedObservationSource.GNSS), 2_000L, 3.4, 4.5)
        assertFalse(core.isStationary())

        // Single chip 0.0 m/s glitch while coordinates still advance 4.5m in 1s: must hold ~3.3 m/s
        core.onLocation(SpeedObservation(0.0, 0.39, 3_000_000_000L, SpeedObservationSource.GNSS), 3_000L, 4.59, 4.7)
        val afterGlitch = core.speedForDisplay(3_000L) ?: 0.0
        assertFalse(core.isStationary())
        assertTrue("Isolated 0-speed glitch with 4.59m step must not plunge speed, got $afterGlitch", afterGlitch > 2.8)

        // Next second resumes normal 3.2 m/s smoothly
        core.onLocation(SpeedObservation(3.2, 0.36, 4_000_000_000L, SpeedObservationSource.GNSS), 4_000L, 3.2, 4.7)
        assertTrue((core.speedForDisplay(4_000L) ?: 0.0) > 2.9)

        // Real braking stop (small displacement 0.6m + 0.0 m/s) must drop immediately
        core.onLocation(SpeedObservation(0.0, 0.30, 5_000_000_000L, SpeedObservationSource.GNSS), 5_000L, 0.6, 4.7)
        assertTrue("Real stop with <1.8m displacement must drop promptly", (core.speedForDisplay(5_000L) ?: 9.0) < 1.2)
    }

    @Test
    fun networkTrackFilterEnforces40mTieredIsolationNormalSlackAndAntiDrift() {
        fun netFix(meters: Double, acc: Double, tMs: Long): RoutedMapFix =
            RoutedMapFix(30.0 + meters / 111195.0, 104.0, acc, tMs, isNetwork = true)

        // 1) (30, 40] weak network fixes with real walking evidence advance geometry only, never >40m
        val filter = NetworkTrackFilter()
        assertNull(filter.evaluate(netFix(0.0, 35.0, 1_000L), false, 150.0, allowStartPreview = true))
        val preview = filter.evaluate(netFix(0.0, 14.0, 2_000L), true, 150.0, allowStartPreview = true)
        assertEquals(true, preview?.reanchored)

        var meters = 0.0
        var t = 2_000L
        for (acc in doubleArrayOf(30.01, 35.0, 40.0)) {
            t += 15_000L
            meters += 12.0
            filter.addWalkingDistance(14.0)
            val upd = filter.evaluate(netFix(meters, acc, t), false, 150.0)
            assertEquals("Weak acc=$acc should pass with gait", true, upd?.walkingPathAdvanced)
            assertEquals(0.0, upd?.advanceMeters ?: -1.0, 1e-6)
            assertEquals(0.0, upd?.speedMps ?: -1.0, 1e-6)
            assertEquals(false, upd?.reanchored)
        }
        for (acc in doubleArrayOf(40.01, 41.7, 50.0, 80.0)) {
            t += 15_000L
            meters += 12.0
            filter.addWalkingDistance(15.0)
            assertNull("acc=$acc must be rejected", filter.evaluate(netFix(meters, acc, t), false, 150.0))
        }

        // 2) Normal (<=30m) walking point gets min(10, acc*0.4) slack while weak (>30m) stays at strict 5m
        val normalSlack = NetworkTrackFilter()
        normalSlack.evaluate(netFix(0.0, 15.0, 1_000L), true, 150.0, allowStartPreview = true)
        normalSlack.addWalkingDistance(11.7)
        assertEquals(
            true,
            normalSlack.evaluate(netFix(19.9, 26.2, 20_000L), false, 150.0)?.walkingPathAdvanced,
        )
        val weakStrict = NetworkTrackFilter()
        weakStrict.evaluate(netFix(0.0, 15.0, 1_000L), true, 150.0, allowStartPreview = true)
        weakStrict.addWalkingDistance(11.7)
        assertNull(weakStrict.evaluate(netFix(19.9, 36.0, 20_000L), false, 150.0))

        // 3) Weak walking points must NOT pollute normal samples/last/anchor
        val iso = NetworkTrackFilter()
        iso.evaluate(netFix(0.0, 14.0, 1_000L), true, 150.0, allowStartPreview = true)
        iso.addWalkingDistance(15.0)
        assertEquals(true, iso.evaluate(netFix(14.0, 38.0, 12_000L), false, 150.0)?.walkingPathAdvanced)
        val after = iso.evaluate(netFix(1.0, 14.0, 14_000L), false, 150.0)
        assertEquals(0.0, after?.speedMps ?: 0.0, 1e-6)
        assertEquals(0.0, after?.advanceMeters ?: 0.0, 1e-6)

        // 4) 41-frame continuous unidirectional drift at 35m / 40m / 41.7m without gait -> 0 distance, 0 speed
        for (acc in doubleArrayOf(35.0, 40.0, 41.7)) {
            val drift = NetworkTrackFilter()
            for (i in 0..40) {
                val m = i * 1.4 - 28.0
                assertNull(drift.evaluate(netFix(m, acc, (i + 1) * 1_000L), false, 150.0))
            }
        }

        // 5) Stationary jumps & reset / timeout clear gait evidence
        val jump = NetworkTrackFilter()
        jump.evaluate(netFix(0.0, 14.0, 1_000L), true, 150.0, allowStartPreview = true)
        for (i in 2..30) {
            val jm = if (i % 2 == 0) 18.0 else 0.0
            assertNull(jump.evaluate(netFix(jm, 38.0, i * 1_000L), i % 3 == 0, 150.0))
        }
        jump.addWalkingDistance(15.0)
        jump.reset()
        assertNull(jump.evaluate(netFix(12.0, 35.0, 40_000L), false, 150.0))
    }

    @Test
    fun fusedPipelineNetworkTrackingPreFlushesGaitCapsWeakSignalAndPreventsDoubleDistance() {
        var previewAllowed = true
        val pipeline = FusedSpeedTrackPipeline(
            maxSpeedMetersPerSecond = 150.0,
            enableVerticalGait = true,
            enableNetworkTracking = true,
            allowNetworkStartPreview = { previewAllowed },
        )
        fun rawNet(meters: Double, acc: Double, tMs: Long): FusedRawFix = FusedRawFix(
            latitude = 30.0 + meters / 111195.0,
            longitude = 104.0,
            accuracyMeters = acc,
            measuredMonoMs = tMs,
            receivedMonoMs = tMs,
            wallTimeMs = tMs,
            isNetworkSource = true,
        )
        // Fresh <=15m preview accepted before recording
        val p0 = pipeline.processFix(rawNet(0.0, 14.0, 1_000L))
        assertEquals(true, p0.trackFix?.isNetworkSource)
        assertEquals(false, p0.trackFix?.weakNetworkSignal)
        assertEquals(true, p0.isNetworkSpeedEstimate)

        // Start recording -> resetDistanceAnchor preserves preview anchor, walk ~12s
        previewAllowed = false
        pipeline.resetDistanceAnchor(waitForFix = false)
        var walkMeters = 0.0
        for (t in 1_020L..13_000L step 20L) {
            pipeline.onRotation(t, 0.0, 0.0, 0.0, 1.0)
            val ax = 1.2 * Math.cos(2.0 * Math.PI * 0.95 * t / 1000.0)
            val az = 2.8 * Math.sin(2.0 * Math.PI * 1.9 * t / 1000.0)
            pipeline.onLinear(t, ax, 0.2, az)
            walkMeters += pipeline.onMotion(t, ax, Math.abs(ax)).walkingDistanceDeltaMeters
        }
        // Weak 36m fix accepted with gait, zero distance delta (no double counting), weakNetworkSignal = true
        val weakRes = pipeline.processFix(rawNet(12.0, 36.0, 13_020L))
        walkMeters += weakRes.walkingDistanceDeltaMeters
        assertTrue("Expected gait walking distance > 8m, got $walkMeters", walkMeters > 8.0)
        assertEquals(true, weakRes.trackFix?.networkPathAdvanced)
        assertEquals(0.0, weakRes.trackFix?.distanceDeltaMeters ?: -1.0, 1e-6)
        assertEquals(true, weakRes.trackFix?.weakNetworkSignal)
        assertEquals(true, weakRes.isNetworkSpeedEstimate)

        // >40m fix rejected
        val rejRes = pipeline.processFix(rawNet(24.0, 41.7, 25_000L))
        assertNull(rejRes.trackFix)
    }
}
