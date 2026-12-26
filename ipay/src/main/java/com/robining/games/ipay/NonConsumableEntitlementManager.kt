package com.robining.games.ipay

import android.app.Application
import android.content.Context
import androidx.core.content.edit
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * 非消耗型一次性买断商品通用权益状态机（对齐鸿蒙 `@miaozhi/ipay` `NonConsumablePurchaseManager`）：
 * - 统一 `SharedPreferences` 本地权益缓存、`IPay.Configuration` 接入与 `ownProductIdsLiveData` 对账；
 * - 拆分真实购买状态 [isPurchased]（持久化且绝不被免会员开关污染）与最终生效状态 [isEntitled]；
 * - 只有「成功查询过商店持有列表且明确不再拥有」才允许撤销本地缓存，离线或服务异常不会误伤已购用户；
 * - 支持开发/免费解锁构建变种（[isForcedEntitled]），以及当该商品属于会员商品（位于
 *   `IPayManager.vipProductIds` 或显式设置 [isVipProduct] = `true`）时动态响应 `IPayManager.vipOverride`。
 */
public class NonConsumableEntitlementManager(
    public val productId: String,
    private val preferencesName: String = "premium_billing",
    private val grantedKey: String = "premium_granted",
    private val isForcedEntitled: () -> Boolean = { false },
    private val onGranted: () -> Unit = {},
    private val onEntitledChanged: (Boolean) -> Unit = {},
    private val isVipProduct: Boolean? = null,
) {
    private lateinit var appContext: Context
    private val stateLock = Any()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _isPurchased = MutableStateFlow(false)

    /** 真实商店购买状态（含本地可信缓存），绝不受免会员开关或 [isForcedEntitled] 污染。 */
    public val isPurchased: StateFlow<Boolean> = _isPurchased.asStateFlow()

    private val _isEntitled = MutableStateFlow(computeEffectiveEntitled(purchased = false))

    /**
     * 最终生效权益状态：
     * - 当该商品属于会员商品且 `IPayManager.vipOverride != null`（非标准模式）时，以 `vipOverride` 为准；
     * - 否则跟随 `isPurchased || isForcedEntitled()`（标准模式）。
     */
    public val isEntitled: StateFlow<Boolean> = _isEntitled.asStateFlow()

    @Volatile
    private var entitlementsVerified: Boolean = false

    public val product: IPay.IProduct = object : IPay.IProduct {
        override val productId: String = this@NonConsumableEntitlementManager.productId
        override val productType: IPay.IProductType = IPay.IProductType.IN_APP
    }

    private val configuration: IPay.Configuration = object : IPay.Configuration {
        override fun findProductById(productId: String): IPay.IProduct =
            requireNotNull(if (productId == this@NonConsumableEntitlementManager.productId) product else null) {
                "Unknown product: $productId"
            }

        override fun markConsumed(token: String, isConsumed: Boolean) = Unit

        override suspend fun empower(productIds: List<String>): Boolean {
            if (productId in productIds) grantPurchase()
            return true
        }

        override fun isConsumed(token: String): Boolean = false

        override fun allUnEmpowerTokens(): List<String> = emptyList()

        override fun onRestoredPurchases(productIds: List<String>) {
            if (productId in productIds) grantPurchase()
        }
    }

    public fun initialize(application: Application) {
        if (::appContext.isInitialized) return
        appContext = application.applicationContext
        val cachedPurchased = runCatching { preferences.getBoolean(grantedKey, false) }.getOrDefault(false)
        _isPurchased.value = cachedPurchased
        IPayManager.reportLocalPurchaseState(productId, cachedPurchased)
        updateEffectiveEntitlement(notifyOnChange = false)

        scope.launch {
            combine(IPayManager.vipOverride, IPayManager.vipProductIds) { _, _ -> Unit }
                .collect {
                    updateEffectiveEntitlement(notifyOnChange = true)
                }
        }

        IPayManager.ownProductIdsLiveData.observeForever { ownedProductIds ->
            if (productId in ownedProductIds) {
                grantPurchase()
            } else if (entitlementsVerified) {
                revokePurchase()
            }
        }
        IPayManager.init(configuration)
        refreshEntitlements()
    }

    public suspend fun queryDetail(): Result<IPay.IProductDetail?> =
        IPayManager.queryDetail(product)

    public suspend fun purchase(
        activity: FragmentActivity,
        offer: IPay.PayOffer,
    ): Result<Unit> = IPayManager.startPay(activity, product, offer)

    public suspend fun purchase(
        activity: FragmentActivity,
        offer: IPay.PayOffer,
        lifecycle: Lifecycle,
        callback: IPay.IPayCallback,
    ): Result<Unit> = IPayManager.startPay(activity, product, offer.token, lifecycle, callback)

    public suspend fun restore(): Result<Unit> = IPayManager.restoreAllPurchases()
        .onSuccess { markEntitlementsVerified() }

    public fun refreshEntitlements() {
        scope.launch {
            IPayManager.restoreAllPurchases().onSuccess { markEntitlementsVerified() }
        }
    }

    private fun grantPurchase() {
        val newlyPurchased = synchronized(stateLock) {
            if (_isPurchased.value) {
                false
            } else {
                _isPurchased.value = true
                true
            }
        }
        if (newlyPurchased) {
            IPayManager.reportLocalPurchaseState(productId, true)
            if (::appContext.isInitialized) {
                runCatching { preferences.edit { putBoolean(grantedKey, true) } }
            }
            onGranted()
        }
        updateEffectiveEntitlement(notifyOnChange = true)
    }

    private fun revokePurchase() {
        val wasPurchased = synchronized(stateLock) {
            if (_isPurchased.value) {
                _isPurchased.value = false
                true
            } else {
                false
            }
        }
        if (wasPurchased) {
            IPayManager.reportLocalPurchaseState(productId, false)
            if (::appContext.isInitialized) {
                runCatching { preferences.edit { putBoolean(grantedKey, false) } }
            }
        }
        updateEffectiveEntitlement(notifyOnChange = true)
    }

    private fun updateEffectiveEntitlement(notifyOnChange: Boolean) {
        val changedValue = synchronized(stateLock) {
            val next = computeEffectiveEntitled(purchased = _isPurchased.value)
            if (_isEntitled.value == next) {
                null
            } else {
                _isEntitled.value = next
                next
            }
        }
        if (notifyOnChange && changedValue != null) {
            onEntitledChanged(changedValue)
        }
    }

    private fun computeEffectiveEntitled(purchased: Boolean): Boolean {
        val matchesVip = isVipProduct ?: (productId in IPayManager.vipProductIds.value)
        val override = if (matchesVip) IPayManager.vipOverride.value else null
        if (override != null) return override
        return purchased || isForcedEntitled()
    }

    private fun markEntitlementsVerified() {
        entitlementsVerified = true
        IPayManager.ownProductIdsLiveData.value?.let { ownedProductIds ->
            if (productId in ownedProductIds) grantPurchase() else revokePurchase()
        }
    }

    private val preferences
        get() = appContext.getSharedPreferences(preferencesName, Context.MODE_PRIVATE)
}
