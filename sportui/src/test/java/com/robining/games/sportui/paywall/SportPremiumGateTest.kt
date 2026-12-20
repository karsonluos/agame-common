package com.robining.games.sportui.paywall

import org.junit.Assert.*
import org.junit.Test

class SportPremiumGateTest {
    @Test fun onlyOneManualUnpaidCloseCanRequestAnAd() {
        var premium = false
        var interrupted = 0
        val gate = SportPremiumGate({ premium }, { interrupted++ })
        gate.show()
        assertTrue(gate.visible.value)
        assertTrue(gate.dismiss(true))
        assertFalse(gate.dismiss(true))
        gate.show()
        assertFalse(gate.dismiss(false))
        gate.show()
        premium = true
        assertFalse(gate.dismiss(true))
        gate.show { fail("premium must not trigger an explanation") }
        assertFalse(gate.visible.value)
        assertEquals(3, interrupted)
    }
}
