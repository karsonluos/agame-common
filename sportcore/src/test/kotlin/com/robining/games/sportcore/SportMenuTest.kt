package com.robining.games.sportcore

import org.junit.Assert.*
import org.junit.Test

class SportMenuTest {
    @Test fun filteringUsesStableIdsAndNoStrayDividers() {
        val group = mutableListOf("a", "b")
        val menu = SportMenu(listOf(group, listOf("c"), listOf("d", "e")))
        group.clear()
        assertEquals(listOf("a", "b", "c", "d", "e"), menu.resolve().map { it.id })
        assertEquals(listOf(SportMenuSlot("b", false), SportMenuSlot("e", true)),
            menu.resolve(listOf("e", "b", "unknown")))
        assertEquals(listOf(false, false), menu.resolve(listOf("d", "e")).map { it.dividerBefore })
        assertTrue(menu.resolve(emptyList()).isEmpty())
    }

    @Test fun invalidSectionsFailEarly() {
        for (invalid in listOf(emptyList(), listOf(emptyList()), listOf(listOf("")),
            listOf(listOf(" a")), listOf(listOf("a"), listOf("a")))) {
            assertThrows(IllegalArgumentException::class.java) { SportMenu(invalid) }
        }
    }
}
