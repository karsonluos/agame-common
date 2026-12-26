package com.robining.games.cnpay

import android.app.Activity
import android.content.Context
import androidx.fragment.app.FragmentActivity
import com.robining.games.ipay.IPay
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CnPayTest {
    private data class TestProduct(
        override val productId: String,
        override val productType: IPay.IProductType,
    ) : IPay.IProduct

    private class FakeBackendApi : CnPayBackendApi {
        val createdOrders = mutableListOf<CnPayCreateOrderRequest>()
        val ackedOrders = mutableListOf<String>()
        val syncChannelFlags = mutableListOf<Boolean>()
        var orderStatuses: ArrayDeque<CnPayOrderStatus> = ArrayDeque(listOf(CnPayOrderStatus.DELIVERED))
        var entitlementsResponse = CnPayEntitlementsResponse(ownedProductIds = emptySet())

        override suspend fun queryProducts(productIds: List<String>): CnPayProductQueryResponse {
            return CnPayProductQueryResponse(
                supportedChannels = listOf(CnPayChannel.ALIPAY, CnPayChannel.WECHAT),
                products = listOf(
                    CnPayProductDto(
                        productId = "pro_yearly",
                        productType = IPay.IProductType.SUBSCRIPTION,
                        title = "年度会员",
                        description = "全年高级功能",
                        available = true,
                        offers = listOf(
                            CnPayOfferDto(
                                offerId = "offer_yr",
                                kind = IPay.OfferKind.SUBSCRIPTION_OFFER,
                                pricePhases = listOf(
                                    CnPayPricePhaseDto(
                                        priceWithUnit = "¥78.00",
                                        priceAmountMicros = 78_000_000L,
                                        phase = 1,
                                        phaseUnit = IPay.PricePhaseUnit.YEAR,
                                    ),
                                ),
                            ),
                        ),
                    ),
                    CnPayProductDto(
                        productId = "retired_sku",
                        productType = IPay.IProductType.IN_APP,
                        title = "已下架",
                        description = "",
                        available = false,
                    ),
                ),
            )
        }

        override suspend fun createOrder(request: CnPayCreateOrderRequest): CnPayOrderDetail {
            createdOrders += request
            return CnPayOrderDetail(
                orderNo = "ORD_1001",
                productId = request.productId,
                productType = IPay.IProductType.SUBSCRIPTION,
                channel = request.channel,
                amountFen = 7800L,
                currency = "CNY",
                status = CnPayOrderStatus.CREATED,
                expireAt = System.currentTimeMillis() + 600_000L,
                payPayload = CnPayOrderPayload(
                    alipay = if (request.channel == CnPayChannel.ALIPAY) CnPayAlipayPayload("order_info_signed") else null,
                    wechat = if (request.channel == CnPayChannel.WECHAT) CnPayWeChatPayload(
                        appId = "wx123",
                        partnerId = "mch123",
                        prepayId = "prepay123",
                        packageValue = "Sign=WXPay",
                        nonceStr = "nonce",
                        timeStamp = "1766660000",
                        sign = "sign",
                    ) else null,
                ),
            )
        }

        override suspend fun getOrder(orderNo: String, syncChannel: Boolean): CnPayOrderStatusResponse {
            syncChannelFlags += syncChannel
            val next = if (orderStatuses.size > 1) orderStatuses.removeFirst() else orderStatuses.first()
            return CnPayOrderStatusResponse(
                orderNo = orderNo,
                productId = "pro_yearly",
                productType = IPay.IProductType.SUBSCRIPTION,
                channel = CnPayChannel.ALIPAY,
                status = next,
                acknowledged = false,
                pollAfterMs = 10L,
            )
        }

        override suspend fun ackOrder(orderNo: String, clientDeliveredAt: Long): CnPayAckResponse {
            ackedOrders += orderNo
            return CnPayAckResponse(orderNo = orderNo, acknowledged = true)
        }

        override suspend fun getEntitlements(): CnPayEntitlementsResponse = entitlementsResponse
    }

    private class FakeAdapter(
        override val channel: CnPayChannel,
        private val result: CnPayCashierResult,
    ) : CnPayChannelAdapter {
        override fun isAvailable(context: Context): Boolean = true
        override suspend fun pay(activity: Activity, order: CnPayOrderDetail): CnPayCashierResult = result
    }

    private class FakeConfiguration(private val products: Map<String, IPay.IProduct>) : IPay.Configuration {
        val consumed = mutableSetOf<String>()
        val empowered = mutableListOf<String>()
        val restored = mutableListOf<String>()

        override fun findProductById(productId: String): IPay.IProduct? = products[productId]
        override fun markConsumed(token: String, isConsumed: Boolean) {
            if (isConsumed) consumed += token else consumed -= token
        }

        override suspend fun empower(productIds: List<String>): Boolean {
            empowered += productIds
            return true
        }

        override fun isConsumed(token: String): Boolean = token in consumed
        override fun allUnEmpowerTokens(): List<String> = emptyList()
        override fun onRestoredPurchases(productIds: List<String>) {
            restored.clear()
            restored += productIds
        }
    }

    @After
    fun tearDown() {
        CnPay.resetForTest()
    }

    private fun dummyActivity(): FragmentActivity {
        val field = sun.misc.Unsafe::class.java.getDeclaredField("theUnsafe")
        field.isAccessible = true
        val unsafe = field.get(null) as sun.misc.Unsafe
        return unsafe.allocateInstance(FragmentActivity::class.java) as FragmentActivity
    }

    @Test
    fun queryDetailsMapsAvailableAndUnavailableProducts() = runBlocking {
        val backend = FakeBackendApi()
        CnPay.configure(CnPayConfig(backendApi = backend))
        val sub = TestProduct("pro_yearly", IPay.IProductType.SUBSCRIPTION)
        val retired = TestProduct("retired_sku", IPay.IProductType.IN_APP)

        val details = CnPay.queryDetails(arrayOf(sub, retired)).getOrThrow()
        assertEquals(2, details.size)
        assertTrue(details[0] is IPay.SubProductDetail)
        assertEquals("¥78.00", details[0]!!.offers.first().pricePhases.first().priceWithUnit)
        assertNull(details[1])
    }

    @Test
    fun startPayPollsUntilDeliveredThenEmpowersAndAcks() = runBlocking {
        val backend = FakeBackendApi().apply {
            orderStatuses = ArrayDeque(listOf(CnPayOrderStatus.PAYING, CnPayOrderStatus.DELIVERED))
        }
        val sub = TestProduct("pro_yearly", IPay.IProductType.SUBSCRIPTION)
        val payConfig = FakeConfiguration(mapOf(sub.productId to sub))
        CnPay.configure(
            CnPayConfig(
                backendApi = backend,
                defaultChannel = CnPayChannel.ALIPAY,
                defaultPollIntervalMs = 10L,
                syncChannelAfterAttempt = 2,
                channelAdapters = mapOf(CnPayChannel.ALIPAY to FakeAdapter(CnPayChannel.ALIPAY, CnPayCashierResult.Success)),
            ),
        )
        CnPay.init(payConfig)

        val detail = CnPay.queryDetail(sub).getOrThrow()!!
        val result = CnPay.startPay(dummyActivity(), sub, detail.offers.first())
        assertTrue(result.isSuccess)
        assertEquals(listOf(false, true), backend.syncChannelFlags)
        assertEquals(listOf("pro_yearly"), payConfig.empowered)
        assertEquals(listOf("ORD_1001"), backend.ackedOrders)
    }

    @Test
    fun restoreRecoversUnacknowledgedOrders() = runBlocking {
        val coins = TestProduct("coins_100", IPay.IProductType.IN_APP_CONSUME)
        val pro = TestProduct("pro_yearly", IPay.IProductType.SUBSCRIPTION)
        val payConfig = FakeConfiguration(mapOf(coins.productId to coins, pro.productId to pro))
        val backend = FakeBackendApi().apply {
            entitlementsResponse = CnPayEntitlementsResponse(
                ownedProductIds = setOf("pro_yearly"),
                unacknowledgedOrders = listOf(
                    CnPayUnacknowledgedOrderDto(
                        orderNo = "ORD_UNACK_1",
                        productId = "coins_100",
                        productType = IPay.IProductType.IN_APP_CONSUME,
                        status = CnPayOrderStatus.DELIVERED,
                    ),
                ),
            )
        }
        CnPay.configure(CnPayConfig(backendApi = backend))
        CnPay.init(payConfig)

        val result = CnPay.restoreAllPurchases()
        assertTrue(result.isSuccess)
        assertEquals(listOf("pro_yearly"), payConfig.restored)
        assertEquals(listOf("coins_100"), payConfig.empowered)
        assertEquals(listOf("ORD_UNACK_1"), backend.ackedOrders)
    }
}
