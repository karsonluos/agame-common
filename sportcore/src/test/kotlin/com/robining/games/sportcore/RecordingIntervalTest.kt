package com.robining.games.sportcore

import org.junit.Assert.assertEquals
import org.junit.Test

class RecordingIntervalTest {
    @Test fun latestAcceptedFixWinsWithoutMovingTheDeadline() {
        val gate = RecordingInterval<String>()
        gate.observe("first")
        assertEquals(null, gate.due(1, 1100))
        gate.recorded("first", 1000)
        gate.observe("new")
        assertEquals(null, gate.due(5, 5999))
        assertEquals("new", gate.due(5, 6000))
        gate.recorded("new", 6000)
        assertEquals(null, gate.due(5, 6000))
        assertEquals("new", gate.due(5, 11000))
    }

    @Test fun delayedTimerDoesNotBackfillAndLiveChangesUseTheLastWrite() {
        val gate = RecordingInterval<String>()
        gate.recorded("fix", 0)
        assertEquals(null, gate.due(0, 60000))
        assertEquals(null, gate.due(60, 59999))
        assertEquals("fix", gate.due(1, 59999))
        gate.recorded("fix", 59999)
        assertEquals(null, gate.due(1, 60000))
        assertEquals("fix", gate.due(1, 60999))
        assertEquals(null, gate.due(1, 2))
    }

    @Test fun rejectionSuspendsReuseAndResetNeedsAFreshBaseline() {
        val gate = RecordingInterval<String>()
        gate.recorded("old", 1)
        gate.observe(null)
        assertEquals(null, gate.due(1, 5001))
        gate.observe("approved")
        assertEquals("approved", gate.due(1, 5001))
        gate.reset()
        gate.observe("next")
        assertEquals(null, gate.due(1, 9900))
    }
}
