package com.robining.games.mipay

import android.app.Activity
import android.content.Context
import android.util.Log
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import com.robining.games.ipay.IPay
import com.robining.games.ipay.IPay.Companion.TAG
import com.xiaomi.ecosys.base.api.MiBasicApi
import com.xiaomi.ecosys.base.utils.MiErrorCode
import com.xiaomi.ecosys.base.utils.RomUtils
import com.xiaomi.ecosys.iap.Iap
import com.xiaomi.ecosys.iap.callback.CreatePurchaseCallback
import com.xiaomi.ecosys.iap.callback.EnvironmentStatusCallback
import com.xiaomi.ecosys.iap.callback.FinishPurchaseCallback
import com.xiaomi.ecosys.iap.callback.QueryProductsCallback
import com.xiaomi.ecosys.iap.callback.QueryPurchasesCallback
import com.xiaomi.ecosys.iap.entry.Product
import com.xiaomi.ecosys.iap.entry.ProductType
import com.xiaomi.ecosys.iap.entry.PurchaseData
import com.xiaomi.ecosys.iap.entry.PurchaseOrderPayload
import com.xiaomi.ecosys.iap.entry.PurchaseQueryType
import com.xiaomi.ecosys.iap.parameter.FinishPurchaseParameter
import com.xiaomi.ecosys.iap.parameter.PurchaseParameter
import com.xiaomi.ecosys.iap.parameter.QueryProductsParameter
import com.xiaomi.ecosys.iap.parameter.QueryPurchasesParameter
import com.xiaomi.ecosys.iap.result.QueryProductResult
import com.xiaomi.ecosys.iap.result.QueryPurchaseResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.lang.ref.WeakReference
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

object MiPay : IPay {
    internal const val ERROR_USER_CANCELED: Int = -18004
    private const val CURRENCY_CNY: String = "CNY"
    private const val MAX_QUERY_BATCH_SIZE: Int = 200

    private val envReady = AtomicBoolean(false)
    private val empowerLock = Mutex()
    private val ownProductsMutex = Mutex()
    private val ownProductIds = mutableSetOf<String>()

    private val _ownProductIdsLiveData = MutableLiveData<Set<String>>(emptySet())
    override val ownProductIdsLiveData: LiveData<Set<String>> = _ownProductIdsLiveData

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var boundActivityRef: WeakReference<Activity>? = null

    @Volatile
    private var cpUserInfoProvider: ((IPay.IProduct) -> String)? = null

    @Volatile
    private var cpOrderIdProvider: ((IPay.IProduct) -> String)? = null

    private lateinit var configuration: IPay.Configuration

    fun isDeviceSupport(): Boolean = runCatching { RomUtils.isDeviceSupport() }.getOrDefault(false)

    /**
     * Must be called explicitly by the host app only after the user accepts the privacy policy.
     */
    fun onUserAgreed(context: Context = resolveContext()) {
        MiBasicApi.getInstance().onUserAgreed(context.applicationContext)
    }

    fun bindActivity(activity: Activity) {
        boundActivityRef = WeakReference(activity)
    }

    fun setCpUserInfoProvider(provider: ((IPay.IProduct) -> String)?) {
        cpUserInfoProvider = provider
    }

    fun setCpOrderIdProvider(provider: ((IPay.IProduct) -> String)?) {
        cpOrderIdProvider = provider
    }

    fun init(context: Context, configuration: IPay.Configuration) {
        appContext = context.applicationContext
        StartupContext.attachLifecycleTracker(context.applicationContext)
        init(configuration)
    }

    override fun init(configuration: IPay.Configuration) {
        this.configuration = configuration
        val context = resolveContext().applicationContext
        appContext = context
    }

    private fun resolveContext(): Context =
        appContext
            ?: runCatching { StartupContext.context }.getOrNull()
            ?: error("MiPay requires Context. Keep androidx.startup enabled or call MiPay.init(context, configuration).")

    private fun resolveActivity(explicit: Activity? = null): Activity {
        val activity = explicit
            ?: boundActivityRef?.get()?.takeUnless { it.isFinishing || it.isDestroyed }
            ?: StartupContext.currentActivityRef?.get()?.takeUnless { it.isFinishing || it.isDestroyed }
        return checkNotNull(activity) {
            "MiPay requires a foreground Activity. Pass an Activity via startPay(...) or call MiPay.bindActivity(activity)."
        }
    }

    override suspend fun startPay(
        activity: FragmentActivity,
        product: IPay.IProduct,
        token: IPay.PayToken,
    ): Result<Unit> {
        return startPayInternal(activity, product, token, null)
    }

    override suspend fun startPay(
        activity: FragmentActivity,
        product: IPay.IProduct,
        token: IPay.PayToken,
        lifecycle: Lifecycle,
        callback: IPay.IPayCallback,
    ): Result<Unit> {
        val destroyed = withContext(Dispatchers.Main) {
            lifecycle.currentState == Lifecycle.State.DESTROYED
        }
        if (destroyed) {
            return Result.failure(IllegalStateException("Lifecycle is already destroyed"))
        }
        var activeCallback: IPay.IPayCallback? = callback
        val observer = object : LifecycleEventObserver {
            override fun onStateChanged(source: LifecycleOwner, event: Lifecycle.Event) {
                if (event == Lifecycle.Event.ON_DESTROY) {
                    activeCallback = null
                    lifecycle.removeObserver(this)
                }
            }
        }
        withContext(Dispatchers.Main) {
            lifecycle.addObserver(observer)
        }
        val guardedCallback = object : IPay.IPayCallback {
            override suspend fun onPreChecking() { activeCallback?.onPreChecking() }
            override suspend fun onPaying() { activeCallback?.onPaying() }
            override suspend fun onPending() { activeCallback?.onPending() }
            override suspend fun onPaySuccess() { activeCallback?.onPaySuccess() }
            override suspend fun onPayCancel() { activeCallback?.onPayCancel() }
            override suspend fun onPayFailed(message: String) { activeCallback?.onPayFailed(message) }
            override suspend fun onConfirmed() { activeCallback?.onConfirmed() }
            override suspend fun onConfirmFailed(message: String) { activeCallback?.onConfirmFailed(message) }
        }
        return try {
            startPayInternal(activity, product, token, guardedCallback)
        } finally {
            withContext(NonCancellable + Dispatchers.Main) {
                lifecycle.removeObserver(observer)
            }
        }
    }

    private suspend fun startPayInternal(
        activity: FragmentActivity,
        product: IPay.IProduct,
        token: IPay.PayToken,
        callback: IPay.IPayCallback?,
    ): Result<Unit> {
        bindActivity(activity)
        if (!::configuration.isInitialized) {
            val ex = IllegalStateException("Call MiPay.init(configuration) before startPay().")
            withContext(Dispatchers.Main) { callback?.onPayFailed(ex.message.orEmpty()) }
            return Result.failure(ex)
        }
        val miToken = token as? MiPayToken
            ?: return Result.failure(
                IllegalArgumentException("Unsupported Xiaomi IAP purchase token: ${token::class.java.name}"),
            )

        withContext(Dispatchers.Main) { callback?.onPreChecking() }
        val envResult = ensureEnvironmentReady(activity)
        if (envResult.isFailure) {
            val err = envResult.exceptionOrNull()!!
            withContext(Dispatchers.Main) { callback?.onPayFailed(err.message.orEmpty()) }
            return Result.failure(err)
        }

        withContext(Dispatchers.Main) { callback?.onPaying() }
        val cpOrderId = cpOrderIdProvider?.invoke(product) ?: UUID.randomUUID().toString().replace("-", "")
        val cpUserInfo = cpUserInfoProvider?.invoke(product).orEmpty()
        val parameter = PurchaseParameter.builder()
            .cpOrderId(cpOrderId)
            .productType(miToken.productType)
            .productCode(miToken.productCode)
            .cpUserInfo(cpUserInfo)
            .build()

        val purchaseResult = createPurchaseSuspend(activity, parameter)
        if (purchaseResult.isFailure) {
            val ex = purchaseResult.exceptionOrNull() as? MiPayException
            if (ex != null && isRecoverableUndeliveredError(ex.errorCode)) {
                val recovered = tryRecoverUndeliveredPurchase(activity, miToken.productType, miToken.productCode)
                if (recovered != null) {
                    withContext(Dispatchers.Main) { callback?.onPaySuccess() }
                    val confirmResult = confirmPurchase(activity, product, recovered)
                    return if (confirmResult.isSuccess) {
                        withContext(Dispatchers.Main) { callback?.onConfirmed() }
                        Result.success(Unit)
                    } else {
                        val err = confirmResult.exceptionOrNull()!!
                        withContext(Dispatchers.Main) { callback?.onConfirmFailed(err.message.orEmpty()) }
                        Result.failure(err)
                    }
                }
            }
            if (ex != null && isUserCanceled(ex.errorCode)) {
                withContext(Dispatchers.Main) { callback?.onPayCancel() }
            } else {
                val msg = purchaseResult.exceptionOrNull()?.message.orEmpty()
                withContext(Dispatchers.Main) { callback?.onPayFailed(msg) }
            }
            return Result.failure(purchaseResult.exceptionOrNull()!!)
        }

        val purchaseData = purchaseResult.getOrThrow()
        withContext(Dispatchers.Main) { callback?.onPaySuccess() }
        val confirmResult = confirmPurchase(activity, product, purchaseData)
        return if (confirmResult.isSuccess) {
            withContext(Dispatchers.Main) { callback?.onConfirmed() }
            Result.success(Unit)
        } else {
            val err = confirmResult.exceptionOrNull()!!
            withContext(Dispatchers.Main) { callback?.onConfirmFailed(err.message.orEmpty()) }
            Result.failure(err)
        }
    }

    override suspend fun queryDetail(product: IPay.IProduct): Result<IPay.IProductDetail?> {
        val result = queryDetails(arrayOf(product))
        return if (result.isFailure) {
            Result.failure(result.exceptionOrNull()!!)
        } else {
            Result.success(result.getOrThrow().firstOrNull())
        }
    }

    override suspend fun queryDetails(products: Array<IPay.IProduct>): Result<List<IPay.IProductDetail?>> {
        if (products.isEmpty()) return Result.success(emptyList())
        val activity = runCatching { resolveActivity() }.getOrElse { return Result.failure(it) }
        val envResult = ensureEnvironmentReady(activity)
        if (envResult.isFailure) return Result.failure(envResult.exceptionOrNull()!!)

        val fetchedByKey = mutableMapOf<Pair<String, ProductType>, Product>()
        val groupedByType = products.mapNotNull { product ->
            val miType = toMiProductType(product.productType)
            if (miType == null) {
                Log.w(TAG, "MiPay does not support subscription product: ${product.productId}")
                null
            } else {
                miType to product.productId
            }
        }.groupBy({ it.first }, { it.second })

        for ((miType, ids) in groupedByType) {
            val distinctIds = ids.distinct()
            for (chunk in distinctIds.chunked(MAX_QUERY_BATCH_SIZE)) {
                var continuationToken: String? = null
                do {
                    val pageResult = queryProductsPage(activity, miType, chunk.toTypedArray(), continuationToken)
                    if (pageResult.isFailure) return Result.failure(pageResult.exceptionOrNull()!!)
                    val result = pageResult.getOrThrow()
                    result.products?.forEach { item ->
                        if (item != null && item.productCode != null) {
                            fetchedByKey[item.productCode to miType] = item
                        }
                    }
                    continuationToken = result.continuationToken?.takeIf { it.isNotBlank() }
                } while (continuationToken != null)
            }
        }

        val details = products.map { product ->
            val miType = toMiProductType(product.productType) ?: return@map null
            val miProduct = fetchedByKey[product.productId to miType] ?: return@map null
            mapProductDetail(product, miProduct, miType)
        }
        return Result.success(details)
    }

    override suspend fun restoreAllPurchases(): Result<Unit> {
        if (!::configuration.isInitialized) {
            return Result.failure(IllegalStateException("Call MiPay.init(configuration) before restoreAllPurchases()."))
        }
        val activity = runCatching { resolveActivity() }.getOrElse { return Result.failure(it) }
        val envResult = ensureEnvironmentReady(activity)
        if (envResult.isFailure) return Result.failure(envResult.exceptionOrNull()!!)

        val tempOwnProductIds = mutableSetOf<String>()
        var firstError: Throwable? = null

        val nonConsumables = queryAllPurchases(activity, ProductType.NONCONSUMABLE, PurchaseQueryType.ALL)
        if (nonConsumables.isFailure) return Result.failure(nonConsumables.exceptionOrNull()!!)
        for (data in nonConsumables.getOrThrow()) {
            val payload = data.purchaseOrder ?: continue
            val productCode = payload.productCode ?: continue
            val product = configuration.findProductById(productCode)
            if (payload.isDeliveryStatus) {
                tempOwnProductIds.add(productCode)
                val token = payload.purchaseToken
                if (!token.isNullOrBlank() && !configuration.isConsumed(token)) {
                    tryEmpower(token, listOf(productCode))
                }
            } else if (product != null) {
                val confirmed = confirmPurchase(activity, product, data)
                if (confirmed.isSuccess) {
                    tempOwnProductIds.add(productCode)
                } else if (firstError == null) {
                    firstError = confirmed.exceptionOrNull()
                }
            }
        }

        val unfinishedConsumables = queryAllPurchases(activity, ProductType.CONSUMABLE, PurchaseQueryType.UNFINISHED)
        if (unfinishedConsumables.isFailure) return Result.failure(unfinishedConsumables.exceptionOrNull()!!)
        for (data in unfinishedConsumables.getOrThrow()) {
            val payload = data.purchaseOrder ?: continue
            val productCode = payload.productCode ?: continue
            val product = configuration.findProductById(productCode) ?: continue
            val confirmed = confirmPurchase(activity, product, data)
            if (confirmed.isFailure && firstError == null) {
                firstError = confirmed.exceptionOrNull()
            }
        }

        ownProductsMutex.withLock {
            ownProductIds.clear()
            ownProductIds.addAll(tempOwnProductIds)
            configuration.onRestoredPurchases(tempOwnProductIds.toList())
            _ownProductIdsLiveData.postValue(ownProductIds.toSet())
        }

        return firstError?.let { Result.failure(it) } ?: Result.success(Unit)
    }

    private suspend fun confirmPurchase(
        activity: Activity,
        product: IPay.IProduct,
        purchaseData: PurchaseData,
    ): Result<Unit> {
        val payload = purchaseData.purchaseOrder
            ?: return Result.failure(IllegalStateException("Xiaomi PurchaseData has null purchaseOrder"))
        val productCode = payload.productCode ?: product.productId
        val purchaseToken = payload.purchaseToken
            ?: return Result.failure(IllegalStateException("Xiaomi purchase missing purchaseToken"))
        val orderId = payload.orderId
            ?: return Result.failure(IllegalStateException("Xiaomi purchase missing orderId"))
        val miType = payload.productType ?: toMiProductType(product.productType)
            ?: return Result.failure(IllegalStateException("Unsupported Xiaomi product type: ${product.productType}"))

        if (!configuration.isConsumed(purchaseToken)) {
            configuration.markConsumed(purchaseToken, false)
        }
        val empowered = tryEmpower(purchaseToken, listOf(productCode))
        if (!empowered) {
            return Result.failure(IllegalStateException("Empower failed for Xiaomi order=$orderId, product=$productCode"))
        }

        if (!payload.isDeliveryStatus) {
            val finishResult = finishPurchaseSuspend(activity, miType, purchaseToken, orderId)
            if (finishResult.isFailure) {
                return Result.failure(finishResult.exceptionOrNull()!!)
            }
        }

        if (product.productType == IPay.IProductType.IN_APP) {
            ownProductsMutex.withLock {
                ownProductIds.add(productCode)
                _ownProductIdsLiveData.postValue(ownProductIds.toSet())
            }
        }
        return Result.success(Unit)
    }

    private suspend fun tryEmpower(purchaseToken: String, productIds: List<String>): Boolean {
        return empowerLock.withLock {
            if (configuration.isConsumed(purchaseToken)) {
                true
            } else if (configuration.empower(productIds)) {
                configuration.markConsumed(purchaseToken, true)
                true
            } else {
                false
            }
        }
    }

    private suspend fun ensureEnvironmentReady(activity: Activity): Result<Unit> {
        if (envReady.get()) return Result.success(Unit)
        val result = withContext(Dispatchers.Main) {
            suspendCancellableCoroutine<Result<Unit>> { cont ->
                Iap.getInstance().queryEnvironmentStatus(activity, object : EnvironmentStatusCallback {
                    override fun onSuccess(result: String?) {
                        envReady.set(true)
                        if (cont.isActive) cont.resume(Result.success(Unit))
                    }

                    override fun onFail(errorCode: Int) {
                        envReady.set(false)
                        if (cont.isActive) cont.resume(Result.failure(MiPayException(errorCode, "queryEnvironmentStatus failed: $errorCode")))
                    }
                })
            }
        }
        return result
    }

    private suspend fun queryProductsPage(
        activity: Activity,
        productType: ProductType,
        productCodes: Array<String>,
        continuationToken: String?,
    ): Result<QueryProductResult> = withContext(Dispatchers.Main) {
        suspendCancellableCoroutine { cont ->
            val params = QueryProductsParameter.builder()
                .productType(productType)
                .productCodes(productCodes)
                .continuationToken(continuationToken)
                .build()
            Iap.getInstance().queryProducts(activity, params, object : QueryProductsCallback {
                override fun onSuccess(result: QueryProductResult?) {
                    if (!cont.isActive) return
                    if (result != null) {
                        cont.resume(Result.success(result))
                    } else {
                        cont.resume(Result.failure(IllegalStateException("Xiaomi queryProducts returned null")))
                    }
                }

                override fun onFail(errorCode: Int) {
                    if (cont.isActive) cont.resume(Result.failure(MiPayException(errorCode, "queryProducts failed: $errorCode")))
                }
            })
        }
    }

    private suspend fun createPurchaseSuspend(
        activity: Activity,
        parameter: PurchaseParameter,
    ): Result<PurchaseData> = withContext(Dispatchers.Main) {
        suspendCancellableCoroutine { cont ->
            Iap.getInstance().createPurchase(activity, parameter, object : CreatePurchaseCallback {
                override fun onSuccess(purchaseData: PurchaseData?) {
                    if (!cont.isActive) return
                    if (purchaseData != null) {
                        cont.resume(Result.success(purchaseData))
                    } else {
                        cont.resume(Result.failure(IllegalStateException("Xiaomi createPurchase returned null")))
                    }
                }

                override fun onFail(errorCode: Int) {
                    if (cont.isActive) cont.resume(Result.failure(MiPayException(errorCode, "createPurchase failed: $errorCode")))
                }
            })
        }
    }

    private suspend fun finishPurchaseSuspend(
        activity: Activity,
        productType: ProductType,
        purchaseToken: String,
        orderId: String,
    ): Result<Unit> = withContext(Dispatchers.Main) {
        suspendCancellableCoroutine { cont ->
            val params = FinishPurchaseParameter.builder()
                .productType(productType)
                .purchaseToken(purchaseToken)
                .orderId(orderId)
                .build()
            Iap.getInstance().finishPurchase(activity, params, object : FinishPurchaseCallback {
                override fun onSuccess(msg: String?) {
                    if (cont.isActive) cont.resume(Result.success(Unit))
                }

                override fun onFail(errorCode: Int) {
                    if (!cont.isActive) return
                    if (errorCode == MiErrorCode.MI_XIAOMI_PAYMENT_REPEAT_OPERATION) {
                        cont.resume(Result.success(Unit))
                    } else {
                        cont.resume(Result.failure(MiPayException(errorCode, "finishPurchase failed: $errorCode")))
                    }
                }
            })
        }
    }

    private suspend fun queryAllPurchases(
        activity: Activity,
        productType: ProductType,
        queryType: PurchaseQueryType,
    ): Result<List<PurchaseData>> {
        val collected = mutableListOf<PurchaseData>()
        var continuationToken: String? = null
        do {
            val page = withContext(Dispatchers.Main) {
                suspendCancellableCoroutine<Result<QueryPurchaseResult>> { cont ->
                    val params = QueryPurchasesParameter.builder()
                        .productType(productType)
                        .queryType(queryType)
                        .continuationToken(continuationToken)
                        .build()
                    Iap.getInstance().queryPurchases(activity, params, object : QueryPurchasesCallback {
                        override fun onSuccess(result: QueryPurchaseResult?) {
                            if (!cont.isActive) return
                            if (result != null) {
                                cont.resume(Result.success(result))
                            } else {
                                cont.resume(Result.failure(IllegalStateException("Xiaomi queryPurchases returned null")))
                            }
                        }

                        override fun onFail(errorCode: Int) {
                            if (cont.isActive) cont.resume(Result.failure(MiPayException(errorCode, "queryPurchases failed: $errorCode")))
                        }
                    })
                }
            }
            if (page.isFailure) return Result.failure(page.exceptionOrNull()!!)
            val result = page.getOrThrow()
            result.purchaseDataList?.filterNotNull()?.let(collected::addAll)
            continuationToken = result.continuationToken?.takeIf { it.isNotBlank() }
        } while (continuationToken != null)
        return Result.success(collected)
    }

    private suspend fun tryRecoverUndeliveredPurchase(
        activity: Activity,
        productType: ProductType,
        productCode: String,
    ): PurchaseData? {
        val queryType = if (productType == ProductType.NONCONSUMABLE) {
            PurchaseQueryType.ALL
        } else {
            PurchaseQueryType.UNFINISHED
        }
        val list = queryAllPurchases(activity, productType, queryType).getOrNull() ?: return null
        return list.firstOrNull { data ->
            val payload = data.purchaseOrder ?: return@firstOrNull false
            payload.productCode == productCode && (productType == ProductType.NONCONSUMABLE || !payload.isDeliveryStatus)
        }
    }

    internal fun toMiProductType(type: IPay.IProductType): ProductType? = when (type) {
        IPay.IProductType.IN_APP_CONSUME -> ProductType.CONSUMABLE
        IPay.IProductType.IN_APP -> ProductType.NONCONSUMABLE
        IPay.IProductType.SUBSCRIPTION -> null
    }

    internal fun isUserCanceled(errorCode: Int): Boolean = errorCode == ERROR_USER_CANCELED

    internal fun isRecoverableUndeliveredError(errorCode: Int): Boolean =
        errorCode == MiErrorCode.MI_XIAOMI_PAYMENT_PRODUCT_NOT_DELIVERY ||
            errorCode == MiErrorCode.MI_XIAOMI_PAYMENT_IAP_REPEAT_PURCHASE

    internal fun formatFenPrice(fen: Int): String {
        val safeFen = fen.coerceAtLeast(0)
        return String.format(Locale.CHINA, "¥%.2f", safeFen / 100.0)
    }

    internal fun computeDiscount(originalFen: Int, currentFen: Int): IPay.Discount? {
        if (originalFen <= 0 || currentFen < 0 || currentFen >= originalFen) return null
        val diffFen = originalFen - currentFen
        val percentage = ((diffFen * 100.0) / originalFen).toInt().coerceIn(1, 99)
        return IPay.Discount(
            amountWithUnit = formatFenPrice(diffFen),
            percentage = percentage,
        )
    }

    internal fun mapProductDetail(
        product: IPay.IProduct,
        miProduct: Product,
        productType: ProductType,
    ): IPay.ProductDetail {
        val token = MiPayToken(miProduct.productCode, productType)
        val formattedPrice = formatFenPrice(miProduct.localPrice)
        val discount = computeDiscount(miProduct.originalLocalPrice, miProduct.localPrice)
        val phase = IPay.PricePhase(
            priceWithUnit = formattedPrice,
            phase = 1,
            phaseUnit = IPay.PricePhaseUnit.ONE_TIME,
            token = token,
            priceAmountMicros = miProduct.localPrice.toLong() * 10_000L,
            priceCurrencyCode = CURRENCY_CNY,
        )
        val offer = IPay.PayOffer(
            kind = if (discount != null) IPay.OfferKind.ONE_TIME_DISCOUNT else IPay.OfferKind.REGULAR,
            pricePhases = listOf(phase),
            discount = discount,
            token = token,
        )
        val description = miProduct.description?.takeIf { it.isNotBlank() }
            ?: miProduct.productName.orEmpty()
        return IPay.ProductDetail(
            product = product,
            priceWithUnit = formattedPrice,
            content = description,
            token = token,
            offers = listOf(offer),
        )
    }
}

internal data class MiPayToken(
    val productCode: String,
    val productType: ProductType,
) : IPay.PayToken

class MiPayException(
    val errorCode: Int,
    override val message: String,
) : Exception(message)
