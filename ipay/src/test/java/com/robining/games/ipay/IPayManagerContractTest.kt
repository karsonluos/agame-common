package com.robining.games.ipay

import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.startCoroutine
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class IPayManagerContractTest {
    @Before
    fun setUp() {
        IPayManager.reset()
    }

    @After
    fun tearDown() {
        IPayManager.reset()
    }

    @Test
    fun unregisteredStateDoesNotCrashOnReadOnlyObservation() {
        assertFalse(IPayManager.isRegistered)
        assertEquals(emptySet<String>(), IPayManager.ownProductIdsLiveData.value)
        assertFalse(IPayManager.isOwn(FakeProduct("pro_unlock", IPay.IProductType.IN_APP)))
    }

    @Test(expected = IllegalStateException::class)
    fun unregisteredInitThrowsClearIllegalStateException() {
        IPayManager.init(NoOpConfiguration)
    }

    @Test
    fun productDetailExposesOffersPolymorphicallyAndForwardsTypedPayToken() {
        val fakeToken = FakePayToken("offer_token_1")
        val product = FakeProduct("pro_monthly", IPay.IProductType.SUBSCRIPTION)
        val offer = IPay.PayOffer(
            offerId = "promo_50",
            basePlanId = "monthly",
            kind = IPay.OfferKind.SUBSCRIPTION_OFFER,
            pricePhases = listOf(
                IPay.PricePhase(
                    priceWithUnit = "$4.99",
                    phase = 1,
                    phaseUnit = IPay.PricePhaseUnit.MONTH,
                    token = fakeToken,
                ),
            ),
            token = fakeToken,
        )
        val fakePay = FakePay(
            detail = IPay.SubProductDetail(
                product = product,
                pricePhases = offer.pricePhases,
                content = "Monthly Pro",
                offers = listOf(offer),
            ),
        )
        IPayManager.register(fakePay)
        assertTrue(IPayManager.isRegistered)

        val detail: IPay.IProductDetail = runSuspend { IPayManager.queryDetail(product).getOrThrow()!! }
        assertEquals("Monthly Pro", detail.content)
        assertEquals(1, detail.offers.size)
        val selectedOffer: IPay.PayOffer = detail.offers.first()
        val token: IPay.PayToken = selectedOffer.token
        assertSame(fakeToken, token)

        val batch = runSuspend { IPayManager.queryDetails(listOf(product)).getOrThrow() }
        assertEquals(1, batch.size)
        assertEquals(listOf(selectedOffer), batch.first()?.offers)

        val restoreResult = runSuspend { IPayManager.restoreAllPurchases() }
        assertTrue(restoreResult.isSuccess)
        assertEquals(1, fakePay.restoreCount)
    }

    private fun <T> runSuspend(block: suspend () -> T): T {
        var outcome: Result<T>? = null
        block.startCoroutine(object : Continuation<T> {
            override val context = EmptyCoroutineContext
            override fun resumeWith(result: Result<T>) {
                outcome = result
            }
        })
        return checkNotNull(outcome).getOrThrow()
    }

    private data class FakeProduct(
        override val productId: String,
        override val productType: IPay.IProductType,
    ) : IPay.IProduct

    private data class FakePayToken(val value: String) : IPay.PayToken

    private object NoOpConfiguration : IPay.Configuration {
        override fun findProductById(productId: String): IPay.IProduct? = null
        override fun markConsumed(token: String, isConsumed: Boolean) = Unit
        override suspend fun empower(productIds: List<String>): Boolean = true
        override fun isConsumed(token: String): Boolean = false
        override fun allUnEmpowerTokens(): List<String> = emptyList()
        override fun onRestoredPurchases(productIds: List<String>) = Unit
    }

    private class FakePay(
        private val detail: IPay.IProductDetail,
    ) : IPay {
        var restoreCount: Int = 0
        override val ownProductIdsLiveData: LiveData<Set<String>> = MutableLiveData(emptySet())

        override fun init(configuration: IPay.Configuration) = Unit

        override suspend fun startPay(
            activity: FragmentActivity,
            product: IPay.IProduct,
            token: IPay.PayToken,
            lifecycle: Lifecycle,
            callback: IPay.IPayCallback,
        ): Result<Unit> = Result.success(Unit)

        override suspend fun startPay(
            activity: FragmentActivity,
            product: IPay.IProduct,
            token: IPay.PayToken,
        ): Result<Unit> = Result.success(Unit)

        override suspend fun queryDetail(product: IPay.IProduct): Result<IPay.IProductDetail?> =
            Result.success(detail)

        override suspend fun queryDetails(products: Array<IPay.IProduct>): Result<List<IPay.IProductDetail?>> =
            Result.success(products.map { detail })

        override suspend fun restoreAllPurchases(): Result<Unit> {
            restoreCount++
            return Result.success(Unit)
        }
    }
}
