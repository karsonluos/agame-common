package com.robining.games.cnpay

import com.robining.games.ipay.IPay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.util.UUID

/**
 * Live integration test exercising the real DefaultCnPayBackendApi (OkHttp + JSON parser)
 * against a running pay-server instance when CNPAY_E2E_BASE_URL is set.
 */
class CnPayBackendE2ETest {
    @Test
    fun fullAndroidSdkFlowAgainstLivePayServer() = runBlocking {
        val baseUrl = System.getenv("CNPAY_E2E_BASE_URL")
        val jwt = System.getenv("CNPAY_E2E_JWT")
        assumeTrue("Set CNPAY_E2E_BASE_URL and CNPAY_E2E_JWT to run live E2E test", !baseUrl.isNullOrBlank() && !jwt.isNullOrBlank())

        val api = DefaultCnPayBackendApi(
            CnPayHttpConfig(
                baseUrl = baseUrl!!,
                appId = System.getenv("CNPAY_E2E_APP_ID") ?: "geolo",
                accessTokenProvider = { jwt },
                appVersionProvider = { "1.0.0-e2e" },
            ),
        )

        // 1. Query seeded products
        val query = api.queryProducts(listOf("pro_lifetime", "pro_yearly"))
        assertTrue("Expected ALIPAY & WECHAT channels", query.supportedChannels.containsAll(listOf(CnPayChannel.ALIPAY, CnPayChannel.WECHAT)))
        assertEquals(2, query.products.size)
        val lifetime = query.products.first { it.productId == "pro_lifetime" }
        assertEquals(IPay.IProductType.IN_APP, lifetime.productType)
        assertTrue(lifetime.offers.isNotEmpty())
        val yearly = query.products.first { it.productId == "pro_yearly" }
        assertEquals(IPay.IProductType.SUBSCRIPTION, yearly.productType)
        assertTrue(yearly.offers.isNotEmpty())

        // 2. Create Alipay order + verify Idempotency-Key replay
        val aliIdem = "android-ali-${UUID.randomUUID()}"
        val aliReq = CnPayCreateOrderRequest(
            productId = "pro_lifetime",
            offerId = lifetime.offers.first().offerId,
            channel = CnPayChannel.ALIPAY,
            clientInfo = CnPayClientInfo(bundleId = "com.miaozhi.geolo", deviceId = "android-e2e-1"),
            idempotencyKey = aliIdem,
        )
        val aliOrder = api.createOrder(aliReq)
        assertTrue(aliOrder.orderNo.isNotBlank())
        assertTrue(aliOrder.amountFen > 0L)
        assertNotNull(aliOrder.payPayload.alipay)
        assertTrue(aliOrder.payPayload.alipay!!.orderInfo.isNotBlank())

        val aliReplay = api.createOrder(aliReq)
        assertEquals(aliOrder.orderNo, aliReplay.orderNo)

        // 3. Sync Alipay order -> DELIVERED & active entitlement
        val aliStatus = api.getOrder(aliOrder.orderNo, syncChannel = true)
        assertEquals(CnPayOrderStatus.DELIVERED, aliStatus.status)
        assertEquals(true, aliStatus.entitlement?.active)

        // 4. Duplicate purchase of owned non-consumable -> 40901
        try {
            api.createOrder(aliReq.copy(idempotencyKey = "android-ali-dup-${UUID.randomUUID()}"))
            fail("Expected CnPayApiException(40901) for already owned non-consumable")
        } catch (e: CnPayApiException) {
            assertEquals(CnPayApiException.CODE_ALREADY_OWNED, e.code)
        }

        // 5. Create WeChat subscription order + sync
        val wxOrder = api.createOrder(
            CnPayCreateOrderRequest(
                productId = "pro_yearly",
                offerId = yearly.offers.first().offerId,
                channel = CnPayChannel.WECHAT,
                clientInfo = CnPayClientInfo(bundleId = "com.miaozhi.geolo", deviceId = "android-e2e-1"),
            ),
        )
        assertNotNull(wxOrder.payPayload.wechat)
        assertTrue(wxOrder.payPayload.wechat!!.prepayId.isNotBlank())
        assertTrue(wxOrder.payPayload.wechat.sign.isNotBlank())
        val wxStatus = api.getOrder(wxOrder.orderNo, syncChannel = true)
        assertEquals(CnPayOrderStatus.DELIVERED, wxStatus.status)

        // 6. Ack both orders
        assertTrue(api.ackOrder(aliOrder.orderNo).acknowledged)
        assertTrue(api.ackOrder(wxOrder.orderNo).acknowledged)

        // 7. Verify entitlements snapshot
        val ent = api.getEntitlements()
        assertTrue(ent.ownedProductIds.contains("pro_lifetime"))
        assertTrue(ent.ownedProductIds.contains("pro_yearly"))
        assertTrue(ent.unacknowledgedOrders.isEmpty())
    }
}
