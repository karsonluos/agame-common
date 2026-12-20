package com.robining.games.sportcore

import org.junit.Assert.*
import org.junit.Test

class SportEventsAndUnitsTest {
    @Test fun reviewThresholdAndTiming() {
        val calls = mutableListOf<String>()
        val events = SportReviewEvents<String> { host, delay, _, reason -> calls.add("$host/$delay/$reason") }
        events.completed("x", 299.0, 59L)
        events.completed("x", 300.0, 0L)
        events.completed("x", 0.0, 60L, "workout_completed")
        events.positive("x")
        events.returning("x")
        assertEquals(listOf("x/1500/track_completed", "x/1500/workout_completed", "x/1200/positive_action",
            "x/3000/returning_user"), calls)
    }

    @Test fun speedRatiosPreserveDialAndThresholdPrecision() {
        assertEquals(100.0 / 1.609344, SportSpeedScale.MPH.fromKph(100.0), 0.0)
        assertEquals(100.0 * 0.621371, SportSpeedScale.MPH.displayValue(100.0), 0.0)
        assertEquals(1.0 / 1.852, SportSpeedScale.KNOTS.exactRatio, 0.0)
        assertEquals(1.0, SportSpeedScale.MPS.displayValue(3.6), 0.0)
        assertEquals("kn", SportSpeedScale.KNOTS.symbol)
    }

    @Test fun paceKeepsFractionsForHostRounding() {
        assertEquals(241.0, SportUnits.paceSeconds(500.0, 120.5), 0.0)
        assertEquals(300.0, SportUnits.paceSeconds(1609.344, 300.0, SportUnits.METERS_PER_MILE), 0.0)
        assertEquals(0.0, SportUnits.paceSeconds(0.0, 2.0), 0.0)
        assertEquals(0.0, SportUnits.paceSeconds(Double.NaN, 2.0), 0.0)
    }
}
