package com.robining.games.trajectory

import com.robining.games.trajectory.filter.StepDistanceFuser
import com.robining.games.trajectory.filter.StepDistanceFuserOptions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StepDistanceFuserTest {

    @Test
    fun strideFromHeightUsesFixedIndustryFormula() {
        assertEquals(0.7055, StepDistanceFuser.strideFromHeight(170.0, isRunning = false), 1e-4)
        assertEquals(0.7055, StepDistanceFuser.strideFromHeight(null, isRunning = false), 1e-4)
        assertEquals(1.02, StepDistanceFuser.strideFromHeight(170.0, isRunning = true), 1e-4)
        assertEquals(0.45, StepDistanceFuser.strideFromHeight(100.0, isRunning = false), 1e-4)
        assertEquals(1.38, StepDistanceFuser.strideFromHeight(230.0, isRunning = true), 1e-4)
    }

    @Test
    fun strongOutdoorGnssUsesGpsDistanceWithoutStepInflation() {
        val fuser = StepDistanceFuser(StepDistanceFuserOptions(initialStrideMeters = 0.7055))
        var gpsTotal = 0.0
        for (s in 1L..10L) {
            val mono = s * 1_000L
            fuser.onGnssFixMeta(mono, accuracyMeters = 5.0, speedMps = 1.4, isNetworkSource = false)
            gpsTotal += fuser.onGnssDistance(1.4, mono, accuracyMeters = 5.0, isNetworkSource = false)
            val stepAdd = fuser.onSteps(2, mono + 200L)
            if (s >= 2L) {
                assertEquals("Outdoor strong GNSS should not add step inflation", 0.0, stepAdd, 1e-6)
            }
        }
        assertEquals(14.0, fuser.getDistanceMeters(), 1.5)
        assertEquals(0.7055, fuser.getStrideMeters(), 1e-6)
    }

    @Test
    fun indoorSparseWifiAndPacingInCirclesSmoothNoDoubleCount() {
        val fuser = StepDistanceFuser(StepDistanceFuserOptions(initialStrideMeters = 0.7055))
        // Walk 20 steps indoors (~14.11m) while sparse Wi-Fi hasn't arrived yet
        var added = 0.0
        for (i in 1..10) {
            added += fuser.onSteps(2, i * 1_000L)
        }
        assertEquals(20 * 0.7055, added, 1e-3)
        assertEquals(20 * 0.7055, fuser.getDistanceMeters(), 1e-3)

        // Sparse Wi-Fi arrives with only 8m net displacement (user walked in a circle) -> netAdd = 0, no rollback
        val wifiAdd = fuser.onGnssDistance(8.0, 12_000L, accuracyMeters = 18.0, isNetworkSource = true)
        assertEquals(0.0, wifiAdd, 1e-6)
        assertEquals(20 * 0.7055, fuser.getDistanceMeters(), 1e-3)
        assertEquals(0.0, fuser.getIntervalStepCreditMeters(), 1e-6)

        // Next sparse Wi-Fi reports 20m after only 10 steps (~7.055m) -> adds exact excess ~12.945m
        fuser.onSteps(10, 18_000L)
        val excess = fuser.onGnssDistance(20.0, 22_000L, accuracyMeters = 15.0, isNetworkSource = true)
        assertEquals(20.0 - 10 * 0.7055, excess, 1e-3)
        assertEquals(20 * 0.7055 + 20.0, fuser.getDistanceMeters(), 1e-3)
    }

    @Test
    fun batchedScreenOffBurstDeduplicatesGnssDistance() {
        val fuser = StepDistanceFuser(StepDistanceFuserOptions(initialStrideMeters = 0.70))
        // Walk outdoors for 30s with strong GPS counting 35m while pedometer is silent (screen off)
        for (s in 1L..25L) {
            fuser.onGnssDistance(1.4, s * 1_000L, accuracyMeters = 6.0, isNetworkSource = false)
        }
        assertEquals(35.0, fuser.getDistanceMeters(), 1e-3)

        // Screen turns on and pedometer dumps a 50-step batch (35m) -> deduplicated against 35m GNSS!
        val burstAdd = fuser.onSteps(50, 26_000L)
        assertEquals(0.0, burstAdd, 1e-6)
        assertEquals(35.0, fuser.getDistanceMeters(), 1e-3)
    }

    @Test
    fun antiJitterAndVehicleSpeedSuppressFalseSteps() {
        val fuser = StepDistanceFuser(StepDistanceFuserOptions(initialStrideMeters = 0.70))
        // Isolated 1-2 steps rejected
        assertEquals(0.0, fuser.onSteps(1, 1_000L), 1e-6)
        assertEquals(0.0, fuser.onSteps(1, 2_000L), 1e-6)
        // 3rd step confirms and credits all 3
        assertEquals(2.10, fuser.onSteps(1, 3_000L), 1e-6)

        // Vehicle speed > 4.0 m/s suppresses bumpy steps
        fuser.onGnssFixMeta(5_000L, accuracyMeters = 6.0, speedMps = 12.0, isNetworkSource = false)
        assertEquals(0.0, fuser.onSteps(10, 6_000L), 1e-6)
        assertEquals(2.10, fuser.getDistanceMeters(), 1e-6)
    }

    @Test
    fun nonPedestrianFallbackUsesPureGps() {
        val fuser = StepDistanceFuser()
        fuser.setStepComplementEnabled(false)
        assertEquals(0.0, fuser.onSteps(25, 1_000L), 1e-6)
        val gps = fuser.onGnssDistance(50.0, 2_000L, accuracyMeters = 8.0, isNetworkSource = false)
        assertEquals(50.0, gps, 1e-6)
        assertTrue(fuser.getDistanceMeters() == 50.0)
    }

    @Test
    fun outdoorScreenOffBatchAcrossSegmentBoundaryDoesNotInflateDistance() {
        val fuser = StepDistanceFuser(StepDistanceFuserOptions(initialStrideMeters = 0.7055))
        // Seed initial foreground step
        fuser.onSteps(4, 1_000L)
        fuser.onGnssFixMeta(1_000L, accuracyMeters = 5.0, speedMps = 1.0, isNetworkSource = false)
        fuser.onGnssDistance(3.0, 1_000L, accuracyMeters = 5.0, isNetworkSource = false)
        val baseDist = fuser.getDistanceMeters()

        // Screen off for 120s: continuous 1Hz strong outdoor GPS walks 110m (leisurely 0.55m real stride),
        // with a segment boundary in the middle.
        for (s in 2L..121L) {
            val mono = s * 1_000L
            fuser.onGnssFixMeta(mono, accuracyMeters = 4.9, speedMps = 0.9, isNetworkSource = false)
            if (s == 60L) {
                fuser.onSegmentBoundary()
            }
            if (s % 5L == 0L) {
                fuser.onGnssDistance(5.0, mono, accuracyMeters = 4.9, isNetworkSource = false)
            }
        }
        val distBeforeForeground = fuser.getDistanceMeters()
        assertEquals(baseDist + 120.0, distBeforeForeground, 1e-3)

        // Return to foreground: pedometer dumps 220 batched steps (155.2m at 0.7055m stride vs 120m GPS).
        // Because >=70% of the silent window had strong outdoor GNSS coverage, no phantom stride surplus is added.
        val burstAdd = fuser.onSteps(220, 122_000L)
        assertEquals(0.0, burstAdd, 1e-6)
        assertEquals(distBeforeForeground, fuser.getDistanceMeters(), 1e-6)
    }
}
