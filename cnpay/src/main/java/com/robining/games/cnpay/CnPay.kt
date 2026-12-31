package com.robining.games.cnpay

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Bundle
import android.util.Log
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import com.robining.games.ipay.IPay
import com.robining.games.ipay.IPay.Companion.TAG
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean

public typealias CnPayChannelSelector = suspend (
    activity: FragmentActivity,
    product: IPay.IProduct,
    availableChannels: List<CnPayChannel>,
) -> CnPayChannel?

public data class CnPayConfig(
    public val backendApi: CnPayBackendApi,
    public val wechatAppId: String? = null,
    public val defaultChannel: CnPayChannel? = null,
    public val channelSelector: CnPayChannelSelector? = null,
    public val deviceIdProvider: () -> String? = { null },
    public val pollTimeoutMs: Long = 15_000L,
    public val defaultPollIntervalMs: Long = 1_500L,
    public val syncChannelAfterAttempt: Int = 2,
    public val channelAdapters: Map<CnPayChannel, CnPayChannelAdapter>? = null,
)

public object CnPay : IPay {
    private const val PREFS_NAME: String = "cnpay_pending_orders"
    private const val KEY_PENDING_ORDER_NOS: String = "pending_order_nos"
    private const val KEY_WECHAT_APP_ID: String = "wechat_app_id"

    internal data class OfferPayToken(
        val productId: String,
        val offerId: String?,
        val preferredChannel: CnPayChannel? = null,
    ) : IPay.PayToken

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val reconnectTriggersRegistered = AtomicBoolean(false)
    private val ownProductsMutex = Mutex()
    private val empowerMutex = Mutex()
    private val pendingOrdersMutex = Mutex()
    private val reconcileMutex = Mutex()
    private val ownProductIds = mutableSetOf<String>()
    private val inMemoryPendingOrders = linkedSetOf<String>()

    private val _ownProductIdsLiveData = MutableLiveData<Set<String>>(emptySet())
    override val ownProductIdsLiveData: LiveData<Set<String>> = _ownProductIdsLiveData

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var config: CnPayConfig? = null

    @Volatile
    private var supportedChannels: List<CnPayChannel> = emptyList()

    private var configuration: IPay.Configuration? = null

    public val wechatAppId: String?
        get() = config?.wechatAppId?.takeIf { it.isNotBlank() }
            ?: appContext?.let { resolveWeChatAppId(it) }

    public fun resolveWeChatAppId(context: Context): String? {
        config?.wechatAppId?.takeIf { it.isNotBlank() }?.let { return it }
        return runCatching {
            context.applicationContext
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(KEY_WECHAT_APP_ID, null)
                ?.takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    public fun configure(config: CnPayConfig) {
        this.config = config
        val ctx = appContext ?: runCatching { StartupContext.context }.getOrNull()
        val wxId = config.wechatAppId?.takeIf { it.isNotBlank() }
        if (ctx != null && wxId != null) {
            runCatching {
                ctx.applicationContext
                    .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putString(KEY_WECHAT_APP_ID, wxId)
                    .apply()
            }
        }
    }

    public fun configureHttp(
        baseUrl: String,
        appId: String,
        accessTokenProvider: suspend () -> String?,
        wechatAppId: String? = null,
        defaultChannel: CnPayChannel? = null,
        channelSelector: CnPayChannelSelector? = null,
        appVersionProvider: () -> String = { "" },
        deviceIdProvider: () -> String? = { null },
    ) {
        val api = DefaultCnPayBackendApi(
            CnPayHttpConfig(
                baseUrl = baseUrl,
                appId = appId,
                accessTokenProvider = accessTokenProvider,
                appVersionProvider = appVersionProvider,
            ),
        )
        configure(
            CnPayConfig(
                backendApi = api,
                wechatAppId = wechatAppId,
                defaultChannel = defaultChannel,
                channelSelector = channelSelector,
                deviceIdProvider = deviceIdProvider,
            ),
        )
    }

    public fun init(context: Context, configuration: IPay.Configuration) {
        appContext = context.applicationContext
        StartupContext.attachLifecycleTracker(context.applicationContext)
        init(configuration)
    }

    override fun init(configuration: IPay.Configuration) {
        this.configuration = configuration
        if (appContext == null) {
            appContext = runCatching { StartupContext.context }.getOrNull()
        }
        val ctx = appContext
        val wxId = config?.wechatAppId?.takeIf { it.isNotBlank() }
        if (ctx != null && wxId != null) {
            runCatching {
                ctx.applicationContext
                    .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit()
                    .putString(KEY_WECHAT_APP_ID, wxId)
                    .apply()
            }
        }
        ctx?.let { registerReconnectTriggers(it) }
    }

    @SuppressLint("MissingPermission")
    private fun registerReconnectTriggers(context: Context) {
        if (!reconnectTriggersRegistered.compareAndSet(false, true)) return
        val application = context as? Application
        application?.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
            private var startedCount = 0

            override fun onActivityStarted(activity: Activity) {
                if (startedCount == 0 && config != null && configuration != null) {
                    scope.launch { reconcilePendingOrders() }
                }
                startedCount++
            }

            override fun onActivityStopped(activity: Activity) {
                startedCount = (startedCount - 1).coerceAtLeast(0)
            }

            override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
            override fun onActivityResumed(activity: Activity) = Unit
            override fun onActivityPaused(activity: Activity) = Unit
            override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
            override fun onActivityDestroyed(activity: Activity) = Unit
        })

        if (runCatching { context.checkSelfPermission(Manifest.permission.ACCESS_NETWORK_STATE) }.getOrNull() == PackageManager.PERMISSION_GRANTED) {
            val connectivityManager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            if (connectivityManager != null) {
                val request = NetworkRequest.Builder()
                    .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    .build()
                runCatching {
                    connectivityManager.registerNetworkCallback(request, object : ConnectivityManager.NetworkCallback() {
                        override fun onAvailable(network: Network) {
                            if (config != null && configuration != null) {
                                scope.launch { reconcilePendingOrders() }
                            }
                        }
                    })
                }
            }
        }
    }

    internal fun resetForTest() {
        config = null
        configuration = null
        appContext = null
        supportedChannels = emptyList()
        ownProductIds.clear()
        inMemoryPendingOrders.clear()
        _ownProductIdsLiveData.postValue(emptySet())
        CnPayChannelRegistry.clearForTest()
    }

    private fun requireConfig(): CnPayConfig = checkNotNull(config) {
        "CnPay is not configured. Call CnPay.configure(...) or CnPay.configureHttp(...) before use."
    }

    private fun requireConfiguration(): IPay.Configuration = checkNotNull(configuration) {
        "CnPay is not initialized. Call IPayManager.init(configuration) or CnPay.init(configuration) first."
    }

    private fun resolveAdapter(cfg: CnPayConfig, channel: CnPayChannel): CnPayChannelAdapter? {
        return cfg.channelAdapters?.get(channel) ?: CnPayChannelRegistry.get(channel)
    }

    private fun availableRegisteredChannels(cfg: CnPayConfig): List<CnPayChannel> {
        val registered = buildSet {
            addAll(CnPayChannelRegistry.registeredChannels())
            cfg.channelAdapters?.keys?.let(::addAll)
        }
        if (supportedChannels.isEmpty()) return registered.toList()
        val intersected = supportedChannels.filter { it in registered }
        return intersected.ifEmpty { registered.toList() }
    }

    override suspend fun queryDetail(product: IPay.IProduct): Result<IPay.IProductDetail?> {
        return queryDetails(arrayOf(product)).map { it.firstOrNull() }
    }

    override suspend fun queryDetails(products: Array<IPay.IProduct>): Result<List<IPay.IProductDetail?>> {
        if (products.isEmpty()) return Result.success(emptyList())
        return runCatching {
            val cfg = requireConfig()
            val response = cfg.backendApi.queryProducts(products.map { it.productId })
            if (response.supportedChannels.isNotEmpty()) {
                supportedChannels = response.supportedChannels
            }
            val byId = response.products.associateBy { it.productId }
            products.map { product ->
                val dto = byId[product.productId]
                if (dto == null || !dto.available) null else mapProductDetail(product, dto)
            }
        }
    }

    public suspend fun startPayWithChannel(
        activity: FragmentActivity,
        product: IPay.IProduct,
        offer: IPay.PayOffer,
        channel: CnPayChannel,
        lifecycle: Lifecycle? = null,
        callback: IPay.IPayCallback? = null,
    ): Result<Unit> {
        val baseToken = offer.token as? OfferPayToken
        val token = OfferPayToken(
            productId = baseToken?.productId ?: product.productId,
            offerId = baseToken?.offerId ?: offer.offerId,
            preferredChannel = channel,
        )
        return if (lifecycle != null && callback != null) {
            startPay(activity, product, token, lifecycle, callback)
        } else {
            startPay(activity, product, token)
        }
    }

    override suspend fun startPay(
        activity: FragmentActivity,
        product: IPay.IProduct,
        token: IPay.PayToken,
    ): Result<Unit> {
        return startPayInternal(activity, product, token, callback = null)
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
            override suspend fun onPreChecking() { withContext(Dispatchers.Main) { activeCallback?.onPreChecking() } }
            override suspend fun onPaying() { withContext(Dispatchers.Main) { activeCallback?.onPaying() } }
            override suspend fun onPending() { withContext(Dispatchers.Main) { activeCallback?.onPending() } }
            override suspend fun onPaySuccess() { withContext(Dispatchers.Main) { activeCallback?.onPaySuccess() } }
            override suspend fun onPayCancel() { withContext(Dispatchers.Main) { activeCallback?.onPayCancel() } }
            override suspend fun onPayFailed(message: String) { withContext(Dispatchers.Main) { activeCallback?.onPayFailed(message) } }
            override suspend fun onConfirmed() { withContext(Dispatchers.Main) { activeCallback?.onConfirmed() } }
            override suspend fun onConfirmFailed(message: String) { withContext(Dispatchers.Main) { activeCallback?.onConfirmFailed(message) } }
        }
        return try {
            startPayInternal(activity, product, token, callbackProvider = { guardedCallback })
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
        callback: IPay.IPayCallback? = null,
        callbackProvider: () -> IPay.IPayCallback? = { callback },
    ): Result<Unit> {
        val cfg = requireConfig()
        val payConfig = requireConfiguration()
        val offerToken = token as? OfferPayToken

        callbackProvider()?.onPreChecking()
        val channel = resolveChannel(activity, product, cfg, offerToken?.preferredChannel)
            ?: run {
                callbackProvider()?.onPayCancel()
                return Result.failure(IllegalStateException("Payment channel selection cancelled or unavailable"))
            }

        val adapter = resolveAdapter(cfg, channel)
            ?: run {
                val msg = "未引入支付渠道模块: ${channel.wireValue}（请添加 cnpay_alipay 或 cnpay_wechat 依赖）"
                callbackProvider()?.onPayFailed(msg)
                return Result.failure(IllegalStateException(msg))
            }

        val ctx: Context = appContext ?: activity.applicationContext ?: activity
        if (!adapter.isAvailable(ctx)) {
            val msg = "支付渠道 ${channel.wireValue} 不可用"
            callbackProvider()?.onPayFailed(msg)
            return Result.failure(IllegalStateException(msg))
        }

        callbackProvider()?.onPaying()
        val order = try {
            cfg.backendApi.createOrder(
                CnPayCreateOrderRequest(
                    productId = offerToken?.productId ?: product.productId,
                    offerId = offerToken?.offerId,
                    channel = channel,
                    clientInfo = CnPayClientInfo(
                        bundleId = runCatching { ctx.packageName }.getOrNull().orEmpty(),
                        deviceId = cfg.deviceIdProvider(),
                    ),
                    idempotencyKey = UUID.randomUUID().toString(),
                ),
            )
        } catch (t: Throwable) {
            if (t is CnPayApiException && t.code == CnPayApiException.CODE_ALREADY_OWNED) {
                runCatching { restoreAllPurchases() }
            }
            val msg = t.message ?: "创建订单失败"
            callbackProvider()?.onPayFailed(msg)
            return Result.failure(t)
        }

        recordPendingOrder(order.orderNo)

        // If an idempotent retry hit an order that is already PAID/DELIVERED on server,
        // skip reopening the cashier and proceed directly to verify & empower.
        if (order.status.isReadyForLocalEmpower) {
            return verifyAndEmpowerOrder(
                cfg = cfg,
                payConfig = payConfig,
                orderNo = order.orderNo,
                productId = order.productId,
                callbackProvider = callbackProvider,
            )
        }

        val cashierResult = try {
            adapter.pay(activity, order)
        } catch (t: Throwable) {
            val msg = t.message ?: "调起收银台失败"
            callbackProvider()?.onPayFailed(msg)
            return Result.failure(t)
        }

        return when (cashierResult) {
            is CnPayCashierResult.Cancelled -> {
                removePendingOrder(order.orderNo)
                callbackProvider()?.onPayCancel()
                Result.failure(IllegalStateException("User cancelled payment"))
            }

            is CnPayCashierResult.Failed -> {
                removePendingOrder(order.orderNo)
                callbackProvider()?.onPayFailed(cashierResult.message)
                Result.failure(IllegalStateException("${cashierResult.code}: ${cashierResult.message}"))
            }

            is CnPayCashierResult.Success, is CnPayCashierResult.Pending -> {
                verifyAndEmpowerOrder(
                    cfg = cfg,
                    payConfig = payConfig,
                    orderNo = order.orderNo,
                    productId = order.productId,
                    callbackProvider = callbackProvider,
                )
            }
        }
    }

    private suspend fun verifyAndEmpowerOrder(
        cfg: CnPayConfig,
        payConfig: IPay.Configuration,
        orderNo: String,
        productId: String,
        callbackProvider: () -> IPay.IPayCallback?,
    ): Result<Unit> {
        val deadline = System.currentTimeMillis() + cfg.pollTimeoutMs
        var attempt = 0
        var pendingNotified = false

        while (true) {
            attempt += 1
            val syncChannel = attempt >= cfg.syncChannelAfterAttempt
            val statusResp = try {
                cfg.backendApi.getOrder(orderNo, syncChannel = syncChannel)
            } catch (t: Throwable) {
                if (System.currentTimeMillis() >= deadline) {
                    val msg = t.message ?: "查询订单状态失败"
                    callbackProvider()?.onPayFailed(msg)
                    return Result.failure(t)
                }
                if (!pendingNotified) {
                    pendingNotified = true
                    callbackProvider()?.onPending()
                }
                delay(cfg.defaultPollIntervalMs)
                continue
            }

            when {
                statusResp.status.isReadyForLocalEmpower -> {
                    callbackProvider()?.onPaySuccess()
                    return finalizeLocalEmpowerAndAck(
                        cfg = cfg,
                        payConfig = payConfig,
                        orderNo = orderNo,
                        productId = statusResp.productId.ifBlank { productId },
                        alreadyAcked = statusResp.acknowledged,
                        callbackProvider = callbackProvider,
                    )
                }

                statusResp.status.isTerminalFailure -> {
                    removePendingOrder(orderNo)
                    val msg = "订单状态异常: ${statusResp.status.wireValue}"
                    callbackProvider()?.onPayFailed(msg)
                    return Result.failure(IllegalStateException(msg))
                }

                else -> {
                    if (!pendingNotified) {
                        pendingNotified = true
                        callbackProvider()?.onPending()
                    }
                    if (System.currentTimeMillis() >= deadline) {
                        return Result.failure(IllegalStateException("订单确认中，请稍后刷新权益 ($orderNo)"))
                    }
                    val waitMs = statusResp.pollAfterMs.takeIf { it > 0L } ?: cfg.defaultPollIntervalMs
                    delay(waitMs)
                }
            }
        }
    }

    private suspend fun finalizeLocalEmpowerAndAck(
        cfg: CnPayConfig,
        payConfig: IPay.Configuration,
        orderNo: String,
        productId: String,
        alreadyAcked: Boolean,
        callbackProvider: () -> IPay.IPayCallback?,
    ): Result<Unit> = empowerMutex.withLock {
        val empowered = try {
            if (payConfig.isConsumed(orderNo)) true else payConfig.empower(listOf(productId))
        } catch (t: Throwable) {
            Log.e(TAG, "CnPay empower failed for $orderNo", t)
            false
        }
        if (!empowered) {
            val msg = "本地发货确认失败 ($orderNo)"
            callbackProvider()?.onConfirmFailed(msg)
            return Result.failure(IllegalStateException(msg))
        }

        payConfig.markConsumed(orderNo, true)
        removePendingOrder(orderNo)
        val product = payConfig.findProductById(productId)
        if (product == null || product.productType != IPay.IProductType.IN_APP_CONSUME) {
            updateOwnedProducts(add = setOf(productId))
        }

        if (!alreadyAcked) {
            runCatching { cfg.backendApi.ackOrder(orderNo) }
                .onFailure { Log.w(TAG, "CnPay ackOrder failed for $orderNo; will retry on restore", it) }
        }
        callbackProvider()?.onConfirmed()
        Result.success(Unit)
    }

    private suspend fun reconcilePendingOrders() = reconcileMutex.withLock {
        val cfg = config ?: return
        val payConfig = configuration ?: return
        val pending = loadPendingOrders()
        for (orderNo in pending) {
            val statusResp = runCatching { cfg.backendApi.getOrder(orderNo, syncChannel = true) }.getOrNull() ?: continue
            when {
                statusResp.status.isReadyForLocalEmpower -> {
                    finalizeLocalEmpowerAndAck(
                        cfg = cfg,
                        payConfig = payConfig,
                        orderNo = orderNo,
                        productId = statusResp.productId,
                        alreadyAcked = statusResp.acknowledged,
                        callbackProvider = { null },
                    )
                }

                statusResp.status.isTerminalFailure -> removePendingOrder(orderNo)
            }
        }
    }

    override suspend fun restoreAllPurchases(): Result<Unit> {
        return runCatching {
            val cfg = requireConfig()
            val payConfig = requireConfiguration()
            reconcilePendingOrders()
            val resp = cfg.backendApi.getEntitlements()
            replaceOwnedProducts(resp.ownedProductIds)
            payConfig.onRestoredPurchases(resp.ownedProductIds.toList())

            for (order in resp.unacknowledgedOrders) {
                if (!order.status.isReadyForLocalEmpower) continue
                finalizeLocalEmpowerAndAck(
                    cfg = cfg,
                    payConfig = payConfig,
                    orderNo = order.orderNo,
                    productId = order.productId,
                    alreadyAcked = false,
                    callbackProvider = { null },
                )
            }
        }
    }

    private suspend fun resolveChannel(
        activity: FragmentActivity,
        product: IPay.IProduct,
        cfg: CnPayConfig,
        preferred: CnPayChannel?,
    ): CnPayChannel? {
        if (preferred != null) return preferred
        val candidates = availableRegisteredChannels(cfg)
        if (candidates.isEmpty()) return null
        if (candidates.size == 1) return candidates.first()
        cfg.channelSelector?.let { selector ->
            return selector(activity, product, candidates)
        }
        cfg.defaultChannel?.takeIf { it in candidates }?.let { return it }
        return CnPayChannelPicker.show(activity, product, candidates)
    }

    private suspend fun recordPendingOrder(orderNo: String) = pendingOrdersMutex.withLock {
        inMemoryPendingOrders.add(orderNo)
        persistPendingOrdersLocked()
    }

    private suspend fun removePendingOrder(orderNo: String) = pendingOrdersMutex.withLock {
        inMemoryPendingOrders.remove(orderNo)
        persistPendingOrdersLocked()
    }

    private suspend fun loadPendingOrders(): List<String> = pendingOrdersMutex.withLock {
        val prefs = runCatching { appContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) }.getOrNull()
        val persisted = prefs?.getStringSet(KEY_PENDING_ORDER_NOS, emptySet()).orEmpty()
        inMemoryPendingOrders.addAll(persisted)
        inMemoryPendingOrders.toList()
    }

    private fun persistPendingOrdersLocked() {
        val prefs = runCatching { appContext?.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) }.getOrNull() ?: return
        prefs.edit().putStringSet(KEY_PENDING_ORDER_NOS, inMemoryPendingOrders.toSet()).apply()
    }

    private fun mapProductDetail(product: IPay.IProduct, dto: CnPayProductDto): IPay.IProductDetail {
        val mappedOffers = dto.offers.map { offer ->
            val token = OfferPayToken(productId = dto.productId, offerId = offer.offerId)
            val phases = offer.pricePhases.map { phase ->
                IPay.PricePhase(
                    priceWithUnit = phase.priceWithUnit,
                    phase = phase.phase,
                    phaseUnit = phase.phaseUnit,
                    token = token,
                    priceAmountMicros = phase.priceAmountMicros,
                    priceCurrencyCode = phase.priceCurrencyCode,
                )
            }
            IPay.PayOffer(
                offerId = offer.offerId,
                basePlanId = offer.basePlanId,
                tags = offer.tags,
                kind = offer.kind,
                pricePhases = phases,
                discount = offer.discount?.let {
                    IPay.Discount(amountWithUnit = it.amountWithUnit, percentage = it.percentage)
                },
                token = token,
            )
        }
        val content = dto.description.ifBlank { dto.title }
        return if (product.productType == IPay.IProductType.SUBSCRIPTION || dto.productType == IPay.IProductType.SUBSCRIPTION) {
            val firstPhases = mappedOffers.firstOrNull()?.pricePhases.orEmpty()
            IPay.SubProductDetail(
                product = product,
                pricePhases = firstPhases,
                content = content,
                offers = mappedOffers,
            )
        } else {
            val primaryOffer = mappedOffers.firstOrNull()
            val primaryPrice = primaryOffer?.pricePhases?.firstOrNull()?.priceWithUnit.orEmpty()
            val primaryToken = primaryOffer?.token ?: OfferPayToken(dto.productId, null)
            IPay.ProductDetail(
                product = product,
                priceWithUnit = primaryPrice,
                content = content,
                token = primaryToken,
                offers = mappedOffers,
            )
        }
    }

    private suspend fun updateOwnedProducts(add: Set<String>) = ownProductsMutex.withLock {
        ownProductIds.addAll(add)
        _ownProductIdsLiveData.postValue(ownProductIds.toSet())
    }

    private suspend fun replaceOwnedProducts(newSet: Set<String>) = ownProductsMutex.withLock {
        ownProductIds.clear()
        ownProductIds.addAll(newSet)
        _ownProductIdsLiveData.postValue(ownProductIds.toSet())
    }
}
