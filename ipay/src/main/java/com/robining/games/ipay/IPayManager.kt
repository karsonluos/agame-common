package com.robining.games.ipay

import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData

public object IPayManager : IPay {
    private val unavailableOwnProductIds = MutableLiveData<Set<String>>(emptySet())

    @Volatile
    private var pay: IPay? = null

    public val isRegistered: Boolean
        get() = pay != null

    public fun register(pay: IPay) {
        this.pay = pay
    }

    /** Clears the registered provider, primarily for tests. */
    public fun reset() {
        this.pay = null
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
