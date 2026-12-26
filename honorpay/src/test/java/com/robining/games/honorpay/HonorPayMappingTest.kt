package com.robining.games.honorpay

import com.hihonor.iap.sdk.bean.OrderStatusCode
import com.hihonor.iap.sdk.bean.ProductType
import com.hihonor.iap.sdk.bean.PurchaseProductInfo
import com.hihonor.iap.sdk.bean.Subscription
import com.robining.games.ipay.IPay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HonorPayMappingTest {
    @Test
    fun mapsProductTypesToHonorTypes() {
        assertEquals(ProductType.CONSUME, HonorPay.toHonorProductType(IPay.IProductType.IN_APP_CONSUME))
        assertEquals(ProductType.PERMANENT, HonorPay.toHonorProductType(IPay.IProductType.IN_APP))
        assertEquals(ProductType.SUBSCRIPTION, HonorPay.toHonorProductType(IPay.IProductType.SUBSCRIPTION))
    }

    @Test
    fun parsesSubscriptionPeriodUnits() {
        assertEquals(IPay.PricePhaseUnit.DAY, HonorPay.parsePeriodUnit("D"))
        assertEquals(IPay.PricePhaseUnit.WEEK, HonorPay.parsePeriodUnit("w"))
        assertEquals(IPay.PricePhaseUnit.MONTH, HonorPay.parsePeriodUnit("M"))
        assertEquals(IPay.PricePhaseUnit.YEAR, HonorPay.parsePeriodUnit("Y"))
        assertEquals(IPay.PricePhaseUnit.MONTH, HonorPay.parsePeriodUnit(null))
    }

    @Test
    fun computesMicrosDiscountAndCancelState() {
        val discount = HonorPay.computeDiscount(
            originalMicros = 12_000_000L,
            currentMicros = 6_000_000L,
            currencyCode = "CNY",
        )
        assertEquals("¥6.00", discount?.amountWithUnit)
        assertEquals(50, discount?.percentage)
        assertNull(HonorPay.computeDiscount(6_000_000L, 6_000_000L, "CNY"))

        assertTrue(HonorPay.isUserCanceled(OrderStatusCode.ORDER_STATE_CANCEL))
        assertTrue(HonorPay.isUserCanceled(OrderStatusCode.ORDER_QUICK_PAYMENT_CANCEL))
        assertFalse(HonorPay.isUserCanceled(OrderStatusCode.ORDER_STATE_FAIL))
    }

    @Test
    fun checksSubscriptionValidityAndRecoverableErrors() {
        val activePurchase = PurchaseProductInfo().apply {
            subscription = Subscription().apply { subscriptionState = HonorPay.SUBSCRIPTION_STATE_ACTIVE }
        }
        val canceledPurchase = PurchaseProductInfo().apply {
            subscription = Subscription().apply { subscriptionState = 0 }
        }
        val missingSubPurchase = PurchaseProductInfo()

        assertTrue(HonorPay.isSubscriptionActive(activePurchase))
        assertFalse(HonorPay.isSubscriptionActive(canceledPurchase))
        assertFalse(HonorPay.isSubscriptionActive(missingSubPurchase))

        assertTrue(HonorPay.isRecoverableUnconsumedError(OrderStatusCode.ORDER_STATE_UN_CONSUME_ERROR))
        assertTrue(HonorPay.isRecoverableUnconsumedError(OrderStatusCode.ORDER_STATE_PRODUCT_REPEAT))
        assertFalse(HonorPay.isRecoverableUnconsumedError(OrderStatusCode.ORDER_STATE_FAIL))
    }
}
