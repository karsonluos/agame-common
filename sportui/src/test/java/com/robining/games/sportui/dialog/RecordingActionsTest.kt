package com.robining.games.sportui.dialog

import com.robining.games.sportui.glass.pointerCenter
import com.robining.games.sportui.tracks.SportRecordActionLabels
import com.robining.games.sportui.tracks.sportRecordingActions
import org.junit.Assert.*
import org.junit.Test

class RecordingActionsTest {
    @Test fun pointerFollowsAnchorAndAvoidsRoundedCorners() {
        assertEquals(70f, pointerCenter(70f, 180f, 31f), 0f)
        assertEquals(31f, pointerCenter(-5f, 180f, 31f), 0f)
        assertEquals(149f, pointerCenter(185f, 180f, 31f), 0f)
        assertEquals(20f, pointerCenter(10f, 40f, 31f), 0f)
    }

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
