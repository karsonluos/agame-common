package com.robining.games.sportui.dialog

import org.junit.Assert.assertEquals
import org.junit.Test

class ChoiceSessionTest {
    @Test fun staleAndAmbiguousValuesCannotCommit() {
        val session = ChoiceSession()
        val events = mutableListOf<Int>()
        session.select(5, listOf(0, 60)) { events.add(it) }
        session.select(5, listOf(5, 5)) { events.add(it) }
        session.select(60, listOf(0, 60)) { events.add(it) }
        session.select(0, listOf(0, 60)) { events.add(it) }
        session.finish { events.add(-1) }
        assertEquals(listOf(60), events)
    }

    @Test fun dismissalCannotSelectTheSystemDefault() {
        val events = mutableListOf<String>()
        val options = listOf("", "en")
        val session = ChoiceSession()
        session.finish { events.add("cancel") }
        session.select("", options) { events.add(it) }
        ChoiceSession().select("", options) { events.add(it) }
        assertEquals(listOf("cancel", ""), events)
    }
}
