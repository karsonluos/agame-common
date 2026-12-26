package com.robining.games.mipay

import com.robining.games.ipay.IPay
import com.xiaomi.ecosys.base.utils.MiErrorCode
import com.xiaomi.ecosys.iap.entry.ProductType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MiPayMappingTest {
    @Test
    fun mapsProductTypesToXiaomiTypes() {
        assertEquals(ProductType.CONSUMABLE, MiPay.toMiProductType(IPay.IProductType.IN_APP_CONSUME))
        assertEquals(ProductType.NONCONSUMABLE, MiPay.toMiProductType(IPay.IProductType.IN_APP))
        assertNull(MiPay.toMiProductType(IPay.IProductType.SUBSCRIPTION))
    }

    @Test
    fun formatsFenPriceAndDiscount() {
        assertEquals("¥6.00", MiPay.formatFenPrice(600))
        assertEquals("¥0.01", MiPay.formatFenPrice(1))
        assertEquals("¥0.00", MiPay.formatFenPrice(-5))

        val discount = MiPay.computeDiscount(originalFen = 1000, currentFen = 600)
        assertEquals("¥4.00", discount?.amountWithUnit)
        assertEquals(40, discount?.percentage)
        assertNull(MiPay.computeDiscount(originalFen = 1000, currentFen = 1000))
        assertNull(MiPay.computeDiscount(originalFen = 0, currentFen = 100))
    }

    @Test
    fun detectsUserCancellationAndRecoverableErrorCodes() {
        assertTrue(MiPay.isUserCanceled(MiPay.ERROR_USER_CANCELED))
        assertFalse(MiPay.isUserCanceled(-18003))
        assertTrue(MiPay.isRecoverableUndeliveredError(MiErrorCode.MI_XIAOMI_PAYMENT_PRODUCT_NOT_DELIVERY))
        assertTrue(MiPay.isRecoverableUndeliveredError(MiErrorCode.MI_XIAOMI_PAYMENT_IAP_REPEAT_PURCHASE))
        assertFalse(MiPay.isRecoverableUndeliveredError(MiPay.ERROR_USER_CANCELED))
    }
}
