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
import kotlinx.coroutines.launch

/**
 * Google Play 非消耗型一次性买断商品通用权益状态机（对齐鸿蒙 `@miaozhi/ipay` `NonConsumablePurchaseManager`）：
 * - 统一 `SharedPreferences` 本地权益缓存、`IPay.Configuration` 接入与 `ownProductIdsLiveData` 对账；
 * - 只有「成功查询过 Google Play 持有列表且明确不再拥有」才允许撤销本地缓存，离线或服务异常不会误伤已购用户；
 * - 支持开发/免费解锁构建变种（[isForcedEntitled]），不污染本地持久化缓存。
 */
public class NonConsumableEntitlementManager(
    public val productId: String,
    private val preferencesName: String = "premium_billing",
    private val grantedKey: String = "premium_granted",
    private val isForcedEntitled: () -> Boolean = { false },
    private val onGranted: () -> Unit = {},
    private val onEntitledChanged: (Boolean) -> Unit = {},
) {
    private lateinit var appContext: Context
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _isEntitled = MutableStateFlow(isForcedEntitled())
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
            if (productId in productIds) grantEntitlement()
            return true
        }

        override fun isConsumed(token: String): Boolean = false

        override fun allUnEmpowerTokens(): List<String> = emptyList()

        override fun onRestoredPurchases(productIds: List<String>) {
            if (productId in productIds) grantEntitlement()
        }
    }

    public fun initialize(application: Application) {
        if (::appContext.isInitialized) return
        appContext = application.applicationContext
        _isEntitled.value = isForcedEntitled() || preferences.getBoolean(grantedKey, false)

        IPayManager.ownProductIdsLiveData.observeForever { ownedProductIds ->
            if (productId in ownedProductIds) {
                grantEntitlement()
            } else if (entitlementsVerified) {
                revokeEntitlement()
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

    private fun grantEntitlement() {
        if (_isEntitled.value) return
        _isEntitled.value = true
        onGranted()
        if (!isForcedEntitled()) {
            preferences.edit { putBoolean(grantedKey, true) }
        }
        onEntitledChanged(true)
    }

    private fun revokeEntitlement() {
        if (isForcedEntitled() || !_isEntitled.value) return
        _isEntitled.value = false
        preferences.edit { putBoolean(grantedKey, false) }
        onEntitledChanged(false)
    }

    private fun markEntitlementsVerified() {
        entitlementsVerified = true
        IPayManager.ownProductIdsLiveData.value?.let { ownedProductIds ->
            if (productId in ownedProductIds) grantEntitlement() else revokeEntitlement()
        }
    }

    private val preferences
        get() = appContext.getSharedPreferences(preferencesName, Context.MODE_PRIVATE)
}
