package com.robining.games.sportui.dialog

import com.robining.games.sportui.tracks.SportRecordActionLabels
import com.robining.games.sportui.tracks.sportRecordingActions
import org.junit.Assert.*
import org.junit.Test

class RecordingActionsTest {
    @Test fun pauseResumeAndFinishRemainDistinct() {
        val events = mutableListOf<String>()
        for (paused in listOf(false, true)) {
            val items = sportRecordingActions(paused, SportRecordActionLabels(pause = "A", resume = "B", stop = "C"),
                { events.add("pause") }, { events.add("resume") }, { events.add("finish") })
            assertEquals(listOf(if (paused) "B" else "A", "C"), items.map { it.title })
            assertFalse(items.first().destructive)
            assertTrue(items.last().destructive)
            items.forEach { it.onClick() }
        }
        assertEquals(listOf("pause", "finish", "resume", "finish"), events)
    }
}
