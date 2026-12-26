package com.robining.games.honorpay

import android.content.Context
import android.util.Log
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import com.hihonor.iap.framework.data.ApiException
import com.hihonor.iap.framework.utils.JsonUtil
import com.hihonor.iap.sdk.Iap
import com.hihonor.iap.sdk.IapClient
import com.hihonor.iap.sdk.bean.ConsumeReq
import com.hihonor.iap.sdk.bean.OrderStatusCode
import com.hihonor.iap.sdk.bean.OwnedPurchasesReq
import com.hihonor.iap.sdk.bean.ProductInfo
import com.hihonor.iap.sdk.bean.ProductInfoReq
import com.hihonor.iap.sdk.bean.ProductOrderIntentReq
import com.hihonor.iap.sdk.bean.ProductType
import com.hihonor.iap.sdk.bean.PurchaseProductInfo
import com.hihonor.iap.sdk.bean.PurchaseResultInfo
import com.hihonor.iap.sdk.tasks.Task
import com.hihonor.iap.sdk.utils.IapUtil
import com.robining.games.ipay.IPay
import com.robining.games.ipay.IPay.Companion.TAG
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

object HonorPay : IPay {
    private const val PURCHASE_STATE_PURCHASED: Int = 0
    private const val CONSUMPTION_STATE_UNCONSUMED: Int = 0
    internal const val SUBSCRIPTION_STATE_ACTIVE: Int = 1

    private val envReady = AtomicBoolean(false)
    private val empowerLock = Mutex()
    private val ownProductsMutex = Mutex()
    private val ownProductIds = mutableSetOf<String>()

    private val _ownProductIdsLiveData = MutableLiveData<Set<String>>(emptySet())
    override val ownProductIdsLiveData: LiveData<Set<String>> = _ownProductIdsLiveData

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var configuredAppId: String? = null

    @Volatile
    private var configuredCpId: String? = null

    @Volatile
    private var sandboxTestEnabled: Boolean = false

    @Volatile
    private var bizOrderNoProvider: ((IPay.IProduct) -> String)? = null

    @Volatile
    private var developerPayloadProvider: ((IPay.IProduct) -> String)? = null

    @Volatile
    private var cachedClient: IapClient? = null

    private lateinit var configuration: IPay.Configuration

    /**
     * Configures Honor IAP credentials at runtime (supported since Honor IAP SDK 8.0.2.300).
     * If omitted, Honor IAP falls back to AndroidManifest meta-data (`com.hihonor.iap.sdk.appid` / `cpid`).
     */
    fun configure(appId: String, cpId: String, needSandboxTest: Boolean = false) {
        configuredAppId = appId
        configuredCpId = cpId
        sandboxTestEnabled = needSandboxTest
        cachedClient = null
        envReady.set(false)
    }

    fun setNeedSandboxTest(enabled: Boolean) {
        sandboxTestEnabled = enabled
    }

    fun setBizOrderNoProvider(provider: ((IPay.IProduct) -> String)?) {
        bizOrderNoProvider = provider
    }

    fun setDeveloperPayloadProvider(provider: ((IPay.IProduct) -> String)?) {
        developerPayloadProvider = provider
    }

    fun isIapCoreSupport(context: Context = resolveContext()): Boolean =
        runCatching { IapUtil.isIAPCoreSupport(context.applicationContext) }.getOrDefault(false)

    fun init(context: Context, configuration: IPay.Configuration) {
        appContext = context.applicationContext
        cachedClient = null
        envReady.set(false)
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
            ?: error("HonorPay requires Context. Keep androidx.startup enabled or call HonorPay.init(context, configuration).")

    private fun resolveClient(): IapClient {
        cachedClient?.let { return it }
        return synchronized(this) {
            cachedClient ?: run {
                val context = resolveContext().applicationContext
                val appId = configuredAppId
                val cpId = configuredCpId
                val client = if (!appId.isNullOrBlank() && !cpId.isNullOrBlank()) {
                    Iap.getIapClient(context, appId, cpId)
                } else {
                    Iap.getIapClient(context)
                }
                cachedClient = client
                client
            }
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
        if (!::configuration.isInitialized) {
            val ex = IllegalStateException("Call HonorPay.init(configuration) before startPay().")
            withContext(Dispatchers.Main) { callback?.onPayFailed(ex.message.orEmpty()) }
            return Result.failure(ex)
        }
        val honorToken = token as? HonorPayToken
            ?: return Result.failure(
                IllegalArgumentException("Unsupported Honor IAP purchase token: ${token::class.java.name}"),
            )

        withContext(Dispatchers.Main) { callback?.onPreChecking() }
        val client = resolveClient()
        val envCheck = ensureEnvReady(client)
        if (envCheck.isFailure) {
            val err = envCheck.exceptionOrNull()!!
            withContext(Dispatchers.Main) { callback?.onPayFailed(err.message.orEmpty()) }
            return Result.failure(err)
        }

        withContext(Dispatchers.Main) { callback?.onPaying() }
        val req = ProductOrderIntentReq().apply {
            productId = honorToken.productId
            productType = honorToken.productType
            bizOrderNo = bizOrderNoProvider?.invoke(product) ?: UUID.randomUUID().toString().replace("-", "")
            developerPayload = developerPayloadProvider?.invoke(product).orEmpty()
            needSandboxTest = if (sandboxTestEnabled) 1 else 0
        }

        val payResult = launchPayFlowSuspend(client, activity, req)
        if (payResult.isFailure) {
            val ex = payResult.exceptionOrNull() as? HonorPayException
            if (ex != null && isRecoverableUnconsumedError(ex.errorCode)) {
                val recovered = tryRecoverExistingPurchase(client, product, honorToken.productType)
                if (recovered != null) {
                    withContext(Dispatchers.Main) { callback?.onPaySuccess() }
                    val confirmResult = confirmPurchase(client, product, recovered)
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
                val msg = payResult.exceptionOrNull()?.message.orEmpty()
                withContext(Dispatchers.Main) { callback?.onPayFailed(msg) }
            }
            return Result.failure(payResult.exceptionOrNull()!!)
        }

        val purchaseInfo = payResult.getOrThrow()
        withContext(Dispatchers.Main) { callback?.onPaySuccess() }
        val confirmResult = confirmPurchase(client, product, purchaseInfo)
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
        val client = resolveClient()
        val envCheck = ensureEnvReady(client)
        if (envCheck.isFailure) return Result.failure(envCheck.exceptionOrNull()!!)
        val fetchedByKey = mutableMapOf<Pair<String, Int>, ProductInfo>()
        val groupedByType = products.groupBy({ toHonorProductType(it.productType) }, { it.productId })

        for ((honorType, ids) in groupedByType) {
            val req = ProductInfoReq().apply {
                productType = honorType
                productIds = ids.distinct()
            }
            val queryResult = client.getProductInfo(req).awaitResult("getProductInfo")
            if (queryResult.isFailure) {
                return Result.failure(queryResult.exceptionOrNull()!!)
            }
            queryResult.getOrThrow().productInfos.orEmpty().forEach { info ->
                if (info != null && info.productId != null) {
                    fetchedByKey[info.productId to honorType] = info
                }
            }
        }

        val details = products.map { product ->
            val honorType = toHonorProductType(product.productType)
            val info = fetchedByKey[product.productId to honorType] ?: return@map null
            mapProductDetail(product, info)
        }
        return Result.success(details)
    }

    override suspend fun restoreAllPurchases(): Result<Unit> {
        if (!::configuration.isInitialized) {
            return Result.failure(IllegalStateException("Call HonorPay.init(configuration) before restoreAllPurchases()."))
        }
        val client = resolveClient()
        val envCheck = ensureEnvReady(client)
        if (envCheck.isFailure) return Result.failure(envCheck.exceptionOrNull()!!)
        val tempOwnProductIds = mutableSetOf<String>()
        var firstError: Throwable? = null

        val productTypes = listOf(ProductType.SUBSCRIPTION, ProductType.PERMANENT, ProductType.CONSUME)
        for (honorType in productTypes) {
            val ownedResult = queryOwnedPurchasesByType(client, honorType)
            if (ownedResult.isFailure) {
                return Result.failure(ownedResult.exceptionOrNull()!!)
            }
            for (purchase in ownedResult.getOrThrow()) {
                if (purchase.purchaseState != PURCHASE_STATE_PURCHASED) continue
                val productId = purchase.productId ?: continue
                val product = configuration.findProductById(productId) ?: continue
                val purchaseToken = purchase.purchaseToken ?: continue

                if (product.productType == IPay.IProductType.IN_APP_CONSUME) {
                    if (purchase.consumptionState == CONSUMPTION_STATE_UNCONSUMED) {
                        val confirm = confirmPurchase(client, product, purchase)
                        if (confirm.isFailure && firstError == null) {
                            firstError = confirm.exceptionOrNull()
                        }
                    } else if (!configuration.isConsumed(purchaseToken)) {
                        if (!tryEmpower(purchaseToken, listOf(productId)) && firstError == null) {
                            firstError = IllegalStateException("Empower failed for Honor consumable: $productId")
                        }
                    }
                } else {
                    if (product.productType == IPay.IProductType.SUBSCRIPTION && !isSubscriptionActive(purchase)) {
                        continue
                    }
                    tempOwnProductIds.add(productId)
                    if (!configuration.isConsumed(purchaseToken)) {
                        if (!tryEmpower(purchaseToken, listOf(productId)) && firstError == null) {
                            firstError = IllegalStateException("Empower failed for Honor product: $productId")
                        }
                    }
                }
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
        client: IapClient,
        product: IPay.IProduct,
        purchaseInfo: PurchaseProductInfo,
    ): Result<Unit> {
        val productId = purchaseInfo.productId ?: product.productId
        val purchaseToken = purchaseInfo.purchaseToken
            ?: return Result.failure(IllegalStateException("Honor purchase missing purchaseToken"))

        if (product.productType == IPay.IProductType.IN_APP_CONSUME) {
            if (!configuration.isConsumed(purchaseToken)) {
                configuration.markConsumed(purchaseToken, false)
            }
            val empowered = tryEmpower(purchaseToken, listOf(productId))
            if (!empowered) {
                return Result.failure(IllegalStateException("Empower failed for Honor consumable: $productId"))
            }
            if (purchaseInfo.consumptionState == CONSUMPTION_STATE_UNCONSUMED) {
                val consumeReq = ConsumeReq().apply { this.purchaseToken = purchaseToken }
                val consumeResult = client.consumeProduct(consumeReq).awaitResult("consumeProduct")
                if (consumeResult.isFailure) {
                    return Result.failure(consumeResult.exceptionOrNull()!!)
                }
            }
            return Result.success(Unit)
        } else {
            if (!configuration.isConsumed(purchaseToken)) {
                configuration.markConsumed(purchaseToken, false)
            }
            val empowered = tryEmpower(purchaseToken, listOf(productId))
            if (!empowered) {
                return Result.failure(IllegalStateException("Empower failed for Honor product: $productId"))
            }
            ownProductsMutex.withLock {
                ownProductIds.add(productId)
                _ownProductIdsLiveData.postValue(ownProductIds.toSet())
            }
            return Result.success(Unit)
        }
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

    private suspend fun queryOwnedPurchasesByType(
        client: IapClient,
        productType: Int,
    ): Result<List<PurchaseProductInfo>> {
        val collected = mutableListOf<PurchaseProductInfo>()
        var continueToken: String? = null
        do {
            val req = OwnedPurchasesReq().apply {
                this.productType = productType
                this.continuationToken = continueToken
            }
            val page = client.obtainOwnedPurchases(req).awaitResult("obtainOwnedPurchases")
            if (page.isFailure) return Result.failure(page.exceptionOrNull()!!)
            val result = page.getOrThrow()
            result.purchaseList.orEmpty().forEach { rawJson ->
                val parsed = runCatching {
                    JsonUtil.parse(rawJson, PurchaseProductInfo::class.java)
                }.getOrNull()
                if (parsed != null) {
                    collected.add(parsed)
                } else {
                    Log.w(TAG, "Failed to parse Honor purchase JSON")
                }
            }
            continueToken = result.continueToken?.takeIf { it.isNotBlank() }
        } while (continueToken != null)
        return Result.success(collected)
    }

    private suspend fun launchPayFlowSuspend(
        client: IapClient,
        activity: FragmentActivity,
        req: ProductOrderIntentReq,
    ): Result<PurchaseProductInfo> = withContext(Dispatchers.Main) {
        suspendCancellableCoroutine { cont ->
            client.launchPayFlow(activity, req, object : IapClient.QuickPayCallback {
                override fun onSuccess(resultInfo: PurchaseResultInfo?, purchaseProductInfo: PurchaseProductInfo?) {
                    if (!cont.isActive) return
                    val resolved = purchaseProductInfo ?: resultInfo?.purchaseProductInfo?.let { json ->
                        runCatching { JsonUtil.parse(json, PurchaseProductInfo::class.java) }.getOrNull()
                    }
                    if (resolved != null) {
                        cont.resume(Result.success(resolved))
                    } else {
                        cont.resume(Result.failure(IllegalStateException("Honor launchPayFlow returned empty purchase info")))
                    }
                }

                override fun onFail(apiException: ApiException?) {
                    if (!cont.isActive) return
                    val code = apiException?.errorCode ?: OrderStatusCode.ORDER_STATE_FAIL
                    val msg = apiException?.message ?: "Honor launchPayFlow failed: $code"
                    cont.resume(Result.failure(HonorPayException(code, msg)))
                }
            })
        }
    }

    private suspend fun <T> Task<T>.awaitResult(action: String): Result<T> = withContext(Dispatchers.IO) {
        suspendCancellableCoroutine { cont ->
            addOnSuccessListener { result ->
                if (!cont.isActive) return@addOnSuccessListener
                if (result != null) {
                    cont.resume(Result.success(result))
                } else {
                    cont.resume(Result.failure(IllegalStateException("Honor $action returned null")))
                }
            }
            addOnFailureListener { e ->
                if (!cont.isActive) return@addOnFailureListener
                val code = e?.errorCode ?: OrderStatusCode.ORDER_STATE_FAIL
                val msg = e?.message ?: "Honor $action failed: $code"
                cont.resume(Result.failure(HonorPayException(code, msg)))
            }
            addOnCanceledListener {
                if (cont.isActive) {
                    cont.resume(Result.failure(HonorPayException(OrderStatusCode.ORDER_STATE_CANCEL, "Honor $action canceled")))
                }
            }
        }
    }

    private suspend fun ensureEnvReady(client: IapClient): Result<Unit> {
        if (envReady.get()) return Result.success(Unit)
        val result = client.checkEnvReady().awaitResult("checkEnvReady")
        return if (result.isSuccess) {
            envReady.set(true)
            Result.success(Unit)
        } else {
            envReady.set(false)
            Result.failure(result.exceptionOrNull()!!)
        }
    }

    private suspend fun tryRecoverExistingPurchase(
        client: IapClient,
        product: IPay.IProduct,
        honorType: Int,
    ): PurchaseProductInfo? {
        val owned = queryOwnedPurchasesByType(client, honorType).getOrNull() ?: return null
        return owned.firstOrNull { purchase ->
            purchase.purchaseState == PURCHASE_STATE_PURCHASED &&
                purchase.productId == product.productId &&
                when (product.productType) {
                    IPay.IProductType.IN_APP_CONSUME -> purchase.consumptionState == CONSUMPTION_STATE_UNCONSUMED
                    IPay.IProductType.SUBSCRIPTION -> isSubscriptionActive(purchase)
                    IPay.IProductType.IN_APP -> true
                }
        }
    }

    internal fun toHonorProductType(type: IPay.IProductType): Int = when (type) {
        IPay.IProductType.IN_APP_CONSUME -> ProductType.CONSUME
        IPay.IProductType.IN_APP -> ProductType.PERMANENT
        IPay.IProductType.SUBSCRIPTION -> ProductType.SUBSCRIPTION
    }

    internal fun isUserCanceled(errorCode: Int): Boolean =
        errorCode == OrderStatusCode.ORDER_STATE_CANCEL ||
            errorCode == OrderStatusCode.ORDER_QUICK_PAYMENT_CANCEL

    internal fun isRecoverableUnconsumedError(errorCode: Int): Boolean =
        errorCode == OrderStatusCode.ORDER_STATE_UN_CONSUME_ERROR ||
            errorCode == OrderStatusCode.ORDER_STATE_PRODUCT_REPEAT

    internal fun isSubscriptionActive(purchase: PurchaseProductInfo): Boolean {
        val sub = purchase.subscription ?: return false
        return sub.subscriptionState == SUBSCRIPTION_STATE_ACTIVE
    }

    internal fun parsePeriodUnit(unit: String?): IPay.PricePhaseUnit = when (unit?.trim()?.uppercase(Locale.ROOT)) {
        "D" -> IPay.PricePhaseUnit.DAY
        "W" -> IPay.PricePhaseUnit.WEEK
        "M" -> IPay.PricePhaseUnit.MONTH
        "Y" -> IPay.PricePhaseUnit.YEAR
        else -> IPay.PricePhaseUnit.MONTH
    }

    internal fun computeDiscount(
        originalMicros: Long?,
        currentMicros: Long,
        currencyCode: String?,
    ): IPay.Discount? {
        if (originalMicros == null || originalMicros <= 0L || currentMicros < 0L || currentMicros >= originalMicros) {
            return null
        }
        val diffMicros = originalMicros - currentMicros
        val percentage = ((diffMicros * 100.0) / originalMicros).toInt().coerceIn(1, 99)
        val amount = String.format(Locale.ROOT, "%.2f", diffMicros / 1_000_000.0)
        val amountWithUnit = if (currencyCode.equals("CNY", ignoreCase = true)) "¥$amount" else amount
        return IPay.Discount(amountWithUnit = amountWithUnit, percentage = percentage)
    }

    internal fun mapProductDetail(product: IPay.IProduct, info: ProductInfo): IPay.IProductDetail {
        val token = HonorPayToken(info.productId, info.productType)
        val formattedPrice = info.price.orEmpty()
        val description = info.productDesc?.takeIf { it.isNotBlank() } ?: info.productName.orEmpty()
        val discount = computeDiscount(info.originalMicroPrice, info.microsPrice, info.currency)

        return if (product.productType == IPay.IProductType.SUBSCRIPTION) {
            val phase = IPay.PricePhase(
                priceWithUnit = formattedPrice,
                phase = info.subPeriod.coerceAtLeast(1),
                phaseUnit = parsePeriodUnit(info.subPeriodUnit),
                token = token,
                priceAmountMicros = info.microsPrice,
                priceCurrencyCode = info.currency,
            )
            val offer = IPay.PayOffer(
                basePlanId = info.subGroupId,
                kind = IPay.OfferKind.REGULAR,
                pricePhases = listOf(phase),
                discount = discount,
                token = token,
            )
            IPay.SubProductDetail(
                product = product,
                pricePhases = listOf(phase),
                content = description,
                offers = listOf(offer),
            )
        } else {
            val phase = IPay.PricePhase(
                priceWithUnit = formattedPrice,
                phase = 1,
                phaseUnit = IPay.PricePhaseUnit.ONE_TIME,
                token = token,
                priceAmountMicros = info.microsPrice,
                priceCurrencyCode = info.currency,
            )
            val offer = IPay.PayOffer(
                kind = if (discount != null) IPay.OfferKind.ONE_TIME_DISCOUNT else IPay.OfferKind.REGULAR,
                pricePhases = listOf(phase),
                discount = discount,
                token = token,
            )
            IPay.ProductDetail(
                product = product,
                priceWithUnit = formattedPrice,
                content = description,
                token = token,
                offers = listOf(offer),
            )
        }
    }
}

internal data class HonorPayToken(
    val productId: String,
    val productType: Int,
) : IPay.PayToken

class HonorPayException(
    val errorCode: Int,
    override val message: String,
) : Exception(message)
