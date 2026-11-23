package com.robining.games.ipay

import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LiveData

public interface IPay {
    public companion object {
        public const val TAG: String = "Pay"
    }

    /** Opaque, provider-owned checkout token passed back to [startPay]. */
    public interface PayToken

    public val ownProductIdsLiveData: LiveData<Set<String>>

    public fun isOwn(product: IProduct): Boolean {
        return ownProductIdsLiveData.value?.contains(product.productId) ?: false
    }

    public fun init(configuration: Configuration)

    public suspend fun startPay(
        activity: FragmentActivity,
        product: IProduct,
        token: PayToken,
        lifecycle: Lifecycle,
        callback: IPayCallback,
    ): Result<Unit>

    public suspend fun startPay(
        activity: FragmentActivity,
        product: IProduct,
        token: PayToken,
    ): Result<Unit>

    /** Starts checkout with a provider-neutral offer returned from [IProductDetail.offers]. */
    public suspend fun startPay(
        activity: FragmentActivity,
        product: IProduct,
        offer: PayOffer,
    ): Result<Unit> = startPay(activity, product, offer.token)

    /** Starts checkout with a provider-neutral offer and lifecycle-scoped callback. */
    public suspend fun startPay(
        activity: FragmentActivity,
        product: IProduct,
        offer: PayOffer,
        lifecycle: Lifecycle,
        callback: IPayCallback,
    ): Result<Unit> = startPay(activity, product, offer.token, lifecycle, callback)

    /**
     * 如果结果为null 表示待上线或已下架
     */
    public suspend fun queryDetail(product: IProduct): Result<IProductDetail?>

    /**
     * 如果结果为null 表示待上线或已下架
     */
    public suspend fun queryDetails(products: Array<IProduct>): Result<List<IProductDetail?>>

    /**
     * 如果结果为null 表示待上线或已下架
     */
    public suspend fun queryDetails(products: List<IProduct>): Result<List<IProductDetail?>> =
        queryDetails(products.toTypedArray())

    public suspend fun restoreAllPurchases(): Result<Unit>

    public interface IPayCallback {
        /**
         * 检测环境中
         */
        public suspend fun onPreChecking() {}

        /**
         * 支付中
         */
        public suspend fun onPaying() {}

        /**
         * 等待支付结果中
         */
        public suspend fun onPending() {}

        /**
         * 支付成功
         */
        public suspend fun onPaySuccess() {}

        /**
         * 支付取消
         */
        public suspend fun onPayCancel() {}

        /**
         * 支付失败
         */
        public suspend fun onPayFailed(message: String) {}

        /**
         * 已确认消费
         */
        public suspend fun onConfirmed() {}

        /**
         * 确认失败
         */
        public suspend fun onConfirmFailed(message: String) {}
    }

    public interface IProduct {
        public val productId: String
        public val productType: IProductType
    }

    public sealed interface IProductDetail {
        public val product: IProduct
        public val content: String

        /** All eligible purchase options, including any channel-specific discounts. */
        public val offers: List<PayOffer>
    }

    public data class ProductDetail(
        override val product: IProduct,
        public val priceWithUnit: String,
        override val content: String,
        public val token: PayToken,
        override val offers: List<PayOffer> = emptyList(),
    ) : IProductDetail

    public data class SubProductDetail(
        override val product: IProduct,
        public val pricePhases: List<PricePhase>,
        override val content: String,
        override val offers: List<PayOffer> = emptyList(),
    ) : IProductDetail

    /**
     * A selectable purchase option. Channels without discounts should return one
     * [OfferKind.REGULAR] offer, so callers never need channel-specific UI logic.
     */
    public data class PayOffer(
        public val offerId: String? = null,
        public val purchaseOptionId: String? = null,
        public val basePlanId: String? = null,
        public val tags: Set<String> = emptySet(),
        public val kind: OfferKind = OfferKind.REGULAR,
        public val pricePhases: List<PricePhase>,
        public val discount: Discount? = null,
        public val token: PayToken,
    )

    public data class Discount(
        public val amountWithUnit: String? = null,
        public val percentage: Int? = null,
    )

    public enum class OfferKind {
        REGULAR,
        SUBSCRIPTION_OFFER,
        ONE_TIME_DISCOUNT,
        PREORDER,
        RENTAL,
        UNKNOWN,
    }

    public data class PricePhase(
        public val priceWithUnit: String,
        public val phase: Int,
        public val phaseUnit: PricePhaseUnit,
        /** Kept for source compatibility; new callers should pass [PayOffer] to [startPay]. */
        public val token: PayToken,
        public val priceAmountMicros: Long? = null,
        public val priceCurrencyCode: String? = null,
    )

    public enum class PricePhaseUnit {
        ONE_TIME, SECOND, MINUTE, HOUR, DAY, WEEK, MONTH, YEAR
    }

    public enum class IProductType {
        SUBSCRIPTION,
        IN_APP,
        IN_APP_CONSUME
    }

    public interface Configuration {
        public fun findProductById(productId: String): IProduct?
        public fun markConsumed(token: String, isConsumed: Boolean)
        public suspend fun empower(productIds: List<String>): Boolean
        public fun isConsumed(token: String): Boolean
        public fun allUnEmpowerTokens(): List<String>

        public fun onRestoredPurchases(productIds: List<String>)
    }
}
