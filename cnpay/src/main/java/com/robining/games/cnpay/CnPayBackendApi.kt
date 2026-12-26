package com.robining.games.cnpay

import com.robining.games.ipay.IPay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.util.UUID
import java.util.concurrent.TimeUnit

public enum class CnPayChannel(public val wireValue: String) {
    ALIPAY("ALIPAY"),
    WECHAT("WECHAT"),
    ;

    public companion object {
        public fun fromWire(value: String?): CnPayChannel? {
            if (value.isNullOrBlank()) return null
            return entries.firstOrNull { it.wireValue.equals(value, ignoreCase = true) }
        }
    }
}

public enum class CnPayOrderStatus(public val wireValue: String) {
    CREATED("CREATED"),
    PAYING("PAYING"),
    PAID("PAID"),
    DELIVERED("DELIVERED"),
    CLOSED("CLOSED"),
    FAILED("FAILED"),
    REFUNDED("REFUNDED"),
    UNKNOWN("UNKNOWN"),
    ;

    public val isTerminalFailure: Boolean
        get() = this == CLOSED || this == FAILED || this == REFUNDED

    public val isReadyForLocalEmpower: Boolean
        get() = this == DELIVERED || this == PAID

    public companion object {
        public fun fromWire(value: String?): CnPayOrderStatus {
            if (value.isNullOrBlank()) return UNKNOWN
            return entries.firstOrNull { it.wireValue.equals(value, ignoreCase = true) } ?: UNKNOWN
        }
    }
}

public data class CnPayDiscountDto(
    public val amountWithUnit: String? = null,
    public val percentage: Int? = null,
)

public data class CnPayPricePhaseDto(
    public val priceWithUnit: String,
    public val priceAmountMicros: Long? = null,
    public val priceCurrencyCode: String? = "CNY",
    public val phase: Int = 1,
    public val phaseUnit: IPay.PricePhaseUnit = IPay.PricePhaseUnit.ONE_TIME,
)

public data class CnPayOfferDto(
    public val offerId: String? = null,
    public val basePlanId: String? = null,
    public val kind: IPay.OfferKind = IPay.OfferKind.REGULAR,
    public val tags: Set<String> = emptySet(),
    public val discount: CnPayDiscountDto? = null,
    public val pricePhases: List<CnPayPricePhaseDto>,
)

public data class CnPayProductDto(
    public val productId: String,
    public val productType: IPay.IProductType,
    public val title: String,
    public val description: String,
    public val available: Boolean = true,
    public val currency: String = "CNY",
    public val offers: List<CnPayOfferDto> = emptyList(),
)

public data class CnPayProductQueryResponse(
    public val supportedChannels: List<CnPayChannel>,
    public val products: List<CnPayProductDto>,
)

public data class CnPayClientInfo(
    public val bundleId: String,
    public val deviceId: String? = null,
)

public data class CnPayCreateOrderRequest(
    public val productId: String,
    public val offerId: String? = null,
    public val channel: CnPayChannel,
    public val clientInfo: CnPayClientInfo,
    public val idempotencyKey: String = UUID.randomUUID().toString(),
)

public data class CnPayAlipayPayload(
    public val orderInfo: String,
)

public data class CnPayWeChatPayload(
    public val appId: String,
    public val partnerId: String,
    public val prepayId: String,
    public val packageValue: String,
    public val nonceStr: String,
    public val timeStamp: String,
    public val sign: String,
)

public data class CnPayOrderPayload(
    public val alipay: CnPayAlipayPayload? = null,
    public val wechat: CnPayWeChatPayload? = null,
)

public data class CnPayOrderDetail(
    public val orderNo: String,
    public val productId: String,
    public val productType: IPay.IProductType,
    public val channel: CnPayChannel,
    public val amountFen: Long,
    public val currency: String,
    public val status: CnPayOrderStatus,
    public val expireAt: Long,
    public val payPayload: CnPayOrderPayload,
)

public data class CnPayOrderEntitlementSnapshot(
    public val productId: String,
    public val active: Boolean,
    public val expiresAt: Long? = null,
)

public data class CnPayOrderStatusResponse(
    public val orderNo: String,
    public val productId: String,
    public val productType: IPay.IProductType,
    public val channel: CnPayChannel,
    public val status: CnPayOrderStatus,
    public val acknowledged: Boolean,
    public val paidAt: Long? = null,
    public val pollAfterMs: Long = 0L,
    public val entitlement: CnPayOrderEntitlementSnapshot? = null,
)

public data class CnPayAckResponse(
    public val orderNo: String,
    public val acknowledged: Boolean,
)

public data class CnPayEntitlementDto(
    public val productId: String,
    public val productType: IPay.IProductType,
    public val status: String,
    public val grantSource: String? = null,
    public val expiresAt: Long? = null,
    public val autoRenew: Boolean = false,
    public val latestOrderNo: String? = null,
)

public data class CnPayUnacknowledgedOrderDto(
    public val orderNo: String,
    public val productId: String,
    public val productType: IPay.IProductType,
    public val status: CnPayOrderStatus,
    public val paidAt: Long? = null,
)

public data class CnPayEntitlementsResponse(
    public val ownedProductIds: Set<String>,
    public val entitlements: List<CnPayEntitlementDto> = emptyList(),
    public val unacknowledgedOrders: List<CnPayUnacknowledgedOrderDto> = emptyList(),
)

public class CnPayApiException(
    public val code: Int,
    override val message: String,
    public val requestId: String? = null,
    public val httpStatus: Int? = null,
    cause: Throwable? = null,
) : IOException("[$code] $message", cause) {
    public companion object {
        public const val CODE_UNAUTHORIZED: Int = 40101
        public const val CODE_PRODUCT_NOT_FOUND: Int = 40401
        public const val CODE_ALREADY_OWNED: Int = 40901
        public const val CODE_IDEMPOTENCY_CONFLICT: Int = 40902
        public const val CODE_OFFER_INVALID: Int = 42201
        public const val CODE_CHANNEL_UPSTREAM_FAILED: Int = 50201
    }
}

/**
 * Decoupled server API contract for mainland China direct payment (Alipay / WeChat Pay).
 * Host apps may use [DefaultCnPayBackendApi] or plug in their own network/auth stack.
 */
public interface CnPayBackendApi {
    public suspend fun queryProducts(productIds: List<String>): CnPayProductQueryResponse

    public suspend fun createOrder(request: CnPayCreateOrderRequest): CnPayOrderDetail

    public suspend fun getOrder(orderNo: String, syncChannel: Boolean = false): CnPayOrderStatusResponse

    public suspend fun ackOrder(orderNo: String, clientDeliveredAt: Long = System.currentTimeMillis()): CnPayAckResponse

    public suspend fun getEntitlements(): CnPayEntitlementsResponse
}

public data class CnPayHttpConfig(
    public val baseUrl: String,
    public val appId: String,
    public val accessTokenProvider: suspend () -> String?,
    public val appVersionProvider: () -> String = { "" },
    public val platform: String = "android",
    public val okHttpClient: OkHttpClient = defaultOkHttpClient(),
) {
    public companion object {
        public fun defaultOkHttpClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .writeTimeout(15, TimeUnit.SECONDS)
            .build()
    }
}

public class DefaultCnPayBackendApi(
    private val config: CnPayHttpConfig,
) : CnPayBackendApi {
    private val normalizedBaseUrl: String = config.baseUrl.trimEnd('/')
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    override suspend fun queryProducts(productIds: List<String>): CnPayProductQueryResponse {
        val body = JSONObject().apply {
            put("productIds", JSONArray(productIds))
        }
        val data = executeJson("POST", "$normalizedBaseUrl/products/query", body)
        val channels = data.optJSONArray("supportedChannels").toStringList()
            .mapNotNull { CnPayChannel.fromWire(it) }
        val products = data.optJSONArray("products").toObjectList().map(::parseProduct)
        return CnPayProductQueryResponse(supportedChannels = channels, products = products)
    }

    override suspend fun createOrder(request: CnPayCreateOrderRequest): CnPayOrderDetail {
        val body = JSONObject().apply {
            put("productId", request.productId)
            if (!request.offerId.isNullOrBlank()) {
                put("offerId", request.offerId)
            }
            put("channel", request.channel.wireValue)
            put(
                "clientInfo",
                JSONObject().apply {
                    put("bundleId", request.clientInfo.bundleId)
                    if (!request.clientInfo.deviceId.isNullOrBlank()) {
                        put("deviceId", request.clientInfo.deviceId)
                    }
                },
            )
        }
        val data = executeJson(
            method = "POST",
            url = "$normalizedBaseUrl/orders",
            body = body,
            extraHeaders = mapOf("Idempotency-Key" to request.idempotencyKey),
        )
        val payloadJson = data.optJSONObject("payPayload") ?: JSONObject()
        val alipayJson = payloadJson.optJSONObject("alipay")
        val wechatJson = payloadJson.optJSONObject("wechat")
        return CnPayOrderDetail(
            orderNo = data.getString("orderNo"),
            productId = data.getString("productId"),
            productType = parseProductType(data.optString("productType")),
            channel = CnPayChannel.fromWire(data.optString("channel")) ?: request.channel,
            amountFen = data.optLong("amountFen", 0L),
            currency = data.optString("currency", "CNY"),
            status = CnPayOrderStatus.fromWire(data.optString("status")),
            expireAt = data.optLong("expireAt", 0L),
            payPayload = CnPayOrderPayload(
                alipay = alipayJson?.let {
                    CnPayAlipayPayload(orderInfo = it.getString("orderInfo"))
                },
                wechat = wechatJson?.let {
                    CnPayWeChatPayload(
                        appId = it.getString("appId"),
                        partnerId = it.getString("partnerId"),
                        prepayId = it.getString("prepayId"),
                        packageValue = it.optString("packageValue", "Sign=WXPay"),
                        nonceStr = it.getString("nonceStr"),
                        timeStamp = it.getString("timeStamp"),
                        sign = it.getString("sign"),
                    )
                },
            ),
        )
    }

    override suspend fun getOrder(orderNo: String, syncChannel: Boolean): CnPayOrderStatusResponse {
        val encoded = URLEncoder.encode(orderNo, "UTF-8")
        val query = if (syncChannel) "?syncChannel=true" else ""
        val data = executeJson("GET", "$normalizedBaseUrl/orders/$encoded$query", null)
        val entitlementJson = data.optJSONObject("entitlement")
        return CnPayOrderStatusResponse(
            orderNo = data.getString("orderNo"),
            productId = data.getString("productId"),
            productType = parseProductType(data.optString("productType")),
            channel = CnPayChannel.fromWire(data.optString("channel")) ?: CnPayChannel.ALIPAY,
            status = CnPayOrderStatus.fromWire(data.optString("status")),
            acknowledged = data.optBoolean("acknowledged", false),
            paidAt = data.optNullableLong("paidAt"),
            pollAfterMs = data.optLong("pollAfterMs", 0L),
            entitlement = entitlementJson?.let {
                CnPayOrderEntitlementSnapshot(
                    productId = it.getString("productId"),
                    active = it.optBoolean("active", false),
                    expiresAt = it.optNullableLong("expiresAt"),
                )
            },
        )
    }

    override suspend fun ackOrder(orderNo: String, clientDeliveredAt: Long): CnPayAckResponse {
        val encoded = URLEncoder.encode(orderNo, "UTF-8")
        val body = JSONObject().apply {
            put("clientDeliveredAt", clientDeliveredAt)
        }
        val data = executeJson("POST", "$normalizedBaseUrl/orders/$encoded/ack", body)
        return CnPayAckResponse(
            orderNo = data.optString("orderNo", orderNo),
            acknowledged = data.optBoolean("acknowledged", true),
        )
    }

    override suspend fun getEntitlements(): CnPayEntitlementsResponse {
        val data = executeJson("GET", "$normalizedBaseUrl/entitlements", null)
        val owned = data.optJSONArray("ownedProductIds").toStringList().toSet()
        val entitlements = data.optJSONArray("entitlements").toObjectList().map { item ->
            CnPayEntitlementDto(
                productId = item.getString("productId"),
                productType = parseProductType(item.optString("productType")),
                status = item.optString("status", "ACTIVE"),
                grantSource = item.optNullableString("grantSource"),
                expiresAt = item.optNullableLong("expiresAt"),
                autoRenew = item.optBoolean("autoRenew", false),
                latestOrderNo = item.optNullableString("latestOrderNo"),
            )
        }
        val unacked = data.optJSONArray("unacknowledgedOrders").toObjectList().map { item ->
            CnPayUnacknowledgedOrderDto(
                orderNo = item.getString("orderNo"),
                productId = item.getString("productId"),
                productType = parseProductType(item.optString("productType")),
                status = CnPayOrderStatus.fromWire(item.optString("status")),
                paidAt = item.optNullableLong("paidAt"),
            )
        }
        return CnPayEntitlementsResponse(
            ownedProductIds = owned,
            entitlements = entitlements,
            unacknowledgedOrders = unacked,
        )
    }

    private suspend fun executeJson(
        method: String,
        url: String,
        body: JSONObject?,
        extraHeaders: Map<String, String> = emptyMap(),
    ): JSONObject = withContext(Dispatchers.IO) {
        val token = config.accessTokenProvider()
        val builder = Request.Builder()
            .url(url)
            .header("X-App-Id", config.appId)
            .header("X-Platform", config.platform)
            .header("Accept", "application/json")
        val appVersion = config.appVersionProvider()
        if (appVersion.isNotBlank()) {
            builder.header("X-App-Version", appVersion)
        }
        if (!token.isNullOrBlank()) {
            builder.header("Authorization", "Bearer $token")
        }
        extraHeaders.forEach { (k, v) -> builder.header(k, v) }

        when (method) {
            "GET" -> builder.get()
            "POST" -> builder.post((body?.toString() ?: "{}").toRequestBody(jsonMediaType))
            else -> error("Unsupported HTTP method: $method")
        }

        config.okHttpClient.newCall(builder.build()).execute().use { response ->
            val raw = response.body?.string().orEmpty()
            val envelope = runCatching { JSONObject(raw) }.getOrNull()
            if (!response.isSuccessful) {
                val code = envelope?.optInt("code", response.code) ?: response.code
                val msg = envelope?.optString("message")?.takeIf { it.isNotBlank() }
                    ?: "HTTP ${response.code}"
                throw CnPayApiException(
                    code = code,
                    message = msg,
                    requestId = envelope?.optNullableString("requestId"),
                    httpStatus = response.code,
                )
            }
            if (envelope == null) {
                throw CnPayApiException(
                    code = -1,
                    message = "Invalid JSON response from $url",
                    httpStatus = response.code,
                )
            }
            val code = envelope.optInt("code", -1)
            if (code != 0) {
                throw CnPayApiException(
                    code = code,
                    message = envelope.optString("message", "Unknown API error"),
                    requestId = envelope.optNullableString("requestId"),
                    httpStatus = response.code,
                )
            }
            envelope.optJSONObject("data") ?: JSONObject()
        }
    }

    private fun parseProduct(json: JSONObject): CnPayProductDto {
        val offers = json.optJSONArray("offers").toObjectList().map { offerJson ->
            val discountJson = offerJson.optJSONObject("discount")
            val phases = offerJson.optJSONArray("pricePhases").toObjectList().map { phaseJson ->
                CnPayPricePhaseDto(
                    priceWithUnit = phaseJson.getString("priceWithUnit"),
                    priceAmountMicros = phaseJson.optNullableLong("priceAmountMicros"),
                    priceCurrencyCode = phaseJson.optNullableString("priceCurrencyCode") ?: "CNY",
                    phase = phaseJson.optInt("phase", 1),
                    phaseUnit = parsePhaseUnit(phaseJson.optString("phaseUnit")),
                )
            }
            CnPayOfferDto(
                offerId = offerJson.optNullableString("offerId"),
                basePlanId = offerJson.optNullableString("basePlanId"),
                kind = parseOfferKind(offerJson.optString("kind")),
                tags = offerJson.optJSONArray("tags").toStringList().toSet(),
                discount = discountJson?.let {
                    CnPayDiscountDto(
                        amountWithUnit = it.optNullableString("amountWithUnit"),
                        percentage = if (it.has("percentage") && !it.isNull("percentage")) it.optInt("percentage") else null,
                    )
                },
                pricePhases = phases,
            )
        }
        return CnPayProductDto(
            productId = json.getString("productId"),
            productType = parseProductType(json.optString("productType")),
            title = json.optString("title", ""),
            description = json.optString("description", ""),
            available = json.optBoolean("available", true),
            currency = json.optString("currency", "CNY"),
            offers = offers,
        )
    }

    private fun parseProductType(raw: String?): IPay.IProductType {
        return when (raw?.uppercase()) {
            "SUBSCRIPTION" -> IPay.IProductType.SUBSCRIPTION
            "IN_APP_CONSUME" -> IPay.IProductType.IN_APP_CONSUME
            else -> IPay.IProductType.IN_APP
        }
    }

    private fun parseOfferKind(raw: String?): IPay.OfferKind {
        return IPay.OfferKind.entries.firstOrNull { it.name.equals(raw, ignoreCase = true) }
            ?: IPay.OfferKind.REGULAR
    }

    private fun parsePhaseUnit(raw: String?): IPay.PricePhaseUnit {
        return IPay.PricePhaseUnit.entries.firstOrNull { it.name.equals(raw, ignoreCase = true) }
            ?: IPay.PricePhaseUnit.ONE_TIME
    }

    private fun JSONArray?.toStringList(): List<String> {
        if (this == null) return emptyList()
        return List(length()) { idx -> optString(idx) }.filter { it.isNotBlank() }
    }

    private fun JSONArray?.toObjectList(): List<JSONObject> {
        if (this == null) return emptyList()
        return buildList(length()) {
            for (idx in 0 until length()) {
                optJSONObject(idx)?.let(::add)
            }
        }
    }

    private fun JSONObject.optNullableString(key: String): String? {
        if (!has(key) || isNull(key)) return null
        return optString(key).takeIf { it.isNotBlank() }
    }

    private fun JSONObject.optNullableLong(key: String): Long? {
        if (!has(key) || isNull(key)) return null
        return optLong(key)
    }
}
