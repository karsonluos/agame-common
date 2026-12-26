package com.robining.games.ipay

import android.os.Handler
import android.os.Looper
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.Observer
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

public object IPayManager : IPay {
    private val unavailableOwnProductIds = MutableLiveData<Set<String>>(emptySet())
    private val stateLock = Any()

    @Volatile
    private var pay: IPay? = null

    private var observedLiveData: LiveData<Set<String>>? = null
    private var liveDataObserver: Observer<Set<String>>? = null
    private var storeOwnedIds: Set<String> = emptySet()
    private val localCachedOwnedIds = LinkedHashSet<String>()

    private val _ownedProductIds = MutableStateFlow<Set<String>>(emptySet())

    /**
     * Authoritative union of true owned product IDs from the registered billing provider
     * (`ownProductIdsLiveData`) and offline-cached [NonConsumableEntitlementManager] purchases.
     *
     * Never polluted by [vipOverride].
     */
    public val ownedProductIds: StateFlow<Set<String>> = _ownedProductIds.asStateFlow()

    private val _vipProductIds = MutableStateFlow<Set<String>>(emptySet())

    /** Product IDs explicitly designated by the host as VIP / membership SKUs. */
    public val vipProductIds: StateFlow<Set<String>> = _vipProductIds.asStateFlow()

    private val _vipOverride = MutableStateFlow<Boolean?>(null)

    /**
     * Dynamic VIP override for VIP-designated products:
     * - `null`: follow true purchase state (standard mode);
     * - `true`: force VIP entitled (custom mode `vipFree = true`);
     * - `false`: force non-VIP even if purchased (custom mode `vipFree = false`).
     */
    public val vipOverride: StateFlow<Boolean?> = _vipOverride.asStateFlow()

    public val isRegistered: Boolean
        get() = pay != null

    public fun register(pay: IPay) {
        val liveData: LiveData<Set<String>>
        val observer: Observer<Set<String>>
        synchronized(stateLock) {
            detachObserverLocked()
            this.pay = pay
            liveData = pay.ownProductIdsLiveData
            observer = Observer { ids ->
                synchronized(stateLock) {
                    storeOwnedIds = ids.orEmpty()
                    recomputeOwnedLocked()
                }
            }
            observedLiveData = liveData
            liveDataObserver = observer
            storeOwnedIds = liveData.value.orEmpty()
            recomputeOwnedLocked()
        }
        runOnMainOrDirect {
            val shouldObserve = synchronized(stateLock) {
                observedLiveData === liveData && liveDataObserver === observer
            }
            if (shouldObserve) {
                runCatching { liveData.observeForever(observer) }
            }
        }
    }

    /** Designates which product IDs represent VIP / membership entitlements. */
    public fun setVipProductIds(productIds: Set<String>) {
        _vipProductIds.value = productIds.toSet()
    }

    /** Sets or clears (`null`) the dynamic VIP override for VIP-designated products. */
    public fun setVipOverride(override: Boolean?) {
        _vipOverride.value = override
    }

    /** Returns whether [productId] is designated as a VIP product via [setVipProductIds]. */
    public fun isVipProduct(productId: String): Boolean = productId in _vipProductIds.value

    /**
     * Returns whether [productId] is effectively entitled considering true purchases and
     * (only when [productId] is in [vipProductIds]) the dynamic [vipOverride].
     */
    public fun isEffectiveEntitled(productId: String): Boolean {
        val override = _vipOverride.value
        if (override != null && productId in _vipProductIds.value) {
            return override
        }
        return productId in _ownedProductIds.value
    }

    /**
     * Reports an offline-cached true purchase status for [productId] (used internally by
     * [NonConsumableEntitlementManager] so cold-start offline purchases are visible immediately).
     */
    public fun reportLocalPurchaseState(productId: String, purchased: Boolean) {
        synchronized(stateLock) {
            val changed = if (purchased) {
                localCachedOwnedIds.add(productId)
            } else {
                localCachedOwnedIds.remove(productId)
            }
            if (changed) {
                recomputeOwnedLocked()
            }
        }
    }

    /** Clears the registered provider and entitlement hooks, primarily for tests. */
    public fun reset() {
        synchronized(stateLock) {
            detachObserverLocked()
            this.pay = null
            storeOwnedIds = emptySet()
            localCachedOwnedIds.clear()
            _ownedProductIds.value = emptySet()
            _vipProductIds.value = emptySet()
            _vipOverride.value = null
        }
    }

    private fun detachObserverLocked() {
        val ld = observedLiveData
        val obs = liveDataObserver
        observedLiveData = null
        liveDataObserver = null
        if (ld != null && obs != null) {
            runOnMainOrDirect {
                runCatching { ld.removeObserver(obs) }
            }
        }
    }

    private fun runOnMainOrDirect(block: () -> Unit) {
        val mainLooper = runCatching { Looper.getMainLooper() }.getOrNull()
        if (mainLooper == null || Looper.myLooper() == mainLooper) {
            block()
        } else {
            Handler(mainLooper).post(block)
        }
    }

    private fun recomputeOwnedLocked() {
        val merged = LinkedHashSet<String>(storeOwnedIds.size + localCachedOwnedIds.size)
        merged.addAll(storeOwnedIds)
        merged.addAll(localCachedOwnedIds)
        _ownedProductIds.value = merged
    }

    private fun requirePay(): IPay =
        checkNotNull(pay) {
            "No IPay provider registered. Call IPayManager.register(...) or include a payment provider module with Startup enabled."
        }

    override val ownProductIdsLiveData: LiveData<Set<String>>
        get() = pay?.ownProductIdsLiveData ?: unavailableOwnProductIds

    override fun init(configuration: IPay.Configuration) {
        requirePay().init(configuration)
    }

    override suspend fun startPay(
        activity: FragmentActivity,
        product: IPay.IProduct,
        token: IPay.PayToken,
        lifecycle: Lifecycle,
        callback: IPay.IPayCallback,
    ): Result<Unit> {
        return requirePay().startPay(activity, product, token, lifecycle, callback)
    }

    override suspend fun startPay(
        activity: FragmentActivity,
        product: IPay.IProduct,
        token: IPay.PayToken,
    ): Result<Unit> {
        return requirePay().startPay(activity, product, token)
    }

    override suspend fun queryDetail(product: IPay.IProduct): Result<IPay.IProductDetail?> {
        return requirePay().queryDetail(product)
    }

    override suspend fun queryDetails(products: Array<IPay.IProduct>): Result<List<IPay.IProductDetail?>> {
        return requirePay().queryDetails(products)
    }

    override suspend fun restoreAllPurchases(): Result<Unit> {
        return requirePay().restoreAllPurchases()
    }
}
