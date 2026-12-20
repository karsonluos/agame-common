package com.robining.games.ipay

import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import java.util.Locale

class PaywallSessionTest {
    private val token = object : IPay.PayToken {}
    private val phase = IPay.PricePhase("$4.00", 1, IPay.PricePhaseUnit.ONE_TIME, token, 4000000, "USD")
    private val first = IPay.PayOffer(pricePhases = listOf(phase), token = token)
    private val discount = first.copy(discount = IPay.Discount(percentage = 20))
    private val product = object : IPay.IProduct {
        override val productId = "test"
        override val productType = IPay.IProductType.IN_APP
    }
    private val detail = IPay.ProductDetail(product, "$4.00", "", token, listOf(first, discount))

    @Test fun offerAndCurrency() {
        val selected = PaywallPrice.select(detail.offers, true)!!
        assertSame(discount, selected.offer)
        assertEquals("$5.00", selected.originalPrice(Locale.US))
        assertSame(first, PaywallPrice.select(detail.offers)!!.offer)
        assertNull(PaywallPrice.select(detail.offers)!!.originalPrice())
        assertNull(PaywallPrice.select(listOf(first.copy(pricePhases = emptyList()))))
    }

    @Test fun retryBusyCancellationAndFailure() = runBlocking {
        var calls = 0
        var confirmations = 0
        val session = PaywallSession({ Result.success(if (++calls == 1) null else detail) },
            { error("offline") }, true, { _, _, _ -> error("unexpected launch") }, { confirmations++ })
        val events = mutableListOf<PaywallEvent>()
        session.load()
        assertTrue(session.state.value.unavailable)
        lateinit var listener: IPay.IPayCallback
        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            session.buyWith(events::add) { offer, callback ->
                assertSame(discount, offer)
                listener = callback
                Result.success(Unit)
            }
        }
        session.restore(events::add)
        session.buyWith(events::add) { _, _ -> error("duplicate checkout") }
        assertEquals(PaywallAction.BUYING, session.state.value.action)
        listener.onPaySuccess()
        assertTrue(events.isEmpty())
        listener.onConfirmed()
        listener.onConfirmed()
        job.join()
        assertEquals(1, confirmations)
        session.buyWith(events::add) { _, cb ->
            cb.onPayFailed("test")
            Result.failure(IllegalStateException())
        }
        session.restore(events::add)
        val waiting = launch(start = CoroutineStart.UNDISPATCHED) {
            session.buyWith(events::add) { _, callback -> listener = callback; Result.success(Unit) }
        }
        waiting.cancelAndJoin()
        listener.onConfirmed()
        assertEquals(2, confirmations)
        assertFalse(session.state.value.busy)
        assertEquals(listOf(PaywallEvent.PURCHASED, PaywallEvent.FAILED, PaywallEvent.RESTORE_FAILED), events)
    }
}
