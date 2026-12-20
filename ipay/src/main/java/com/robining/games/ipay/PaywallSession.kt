package com.robining.games.ipay

import androidx.fragment.app.FragmentActivity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import java.text.NumberFormat
import java.util.Currency
import java.util.Locale
import kotlin.math.roundToLong

/** Display and checkout always refer to the same provider offer. */
public class PaywallPrice internal constructor(
    public val offer: IPay.PayOffer,
    public val phase: IPay.PricePhase,
) {
    public val currentPrice: String get() = phase.priceWithUnit
    public val currencyCode: String? get() = phase.priceCurrencyCode
    public val percentage: Int? get() = offer.discount?.percentage?.takeIf { it in 1..99 }
    public val discountAmount: String? get() = offer.discount?.amountWithUnit

    public fun originalPrice(locale: Locale = Locale.getDefault()): String? {
        val discount = percentage ?: return null
        val amount = phase.priceAmountMicros?.takeIf { it > 0 } ?: return null
        val code = currencyCode ?: return null
        return runCatching {
            val unit = Currency.getInstance(code)
            NumberFormat.getCurrencyInstance(locale).apply {
                currency = unit
                if (unit.defaultFractionDigits >= 0) {
                    minimumFractionDigits = unit.defaultFractionDigits
                    maximumFractionDigits = unit.defaultFractionDigits
                }
            }.format((amount * 100.0 / (100 - discount)).roundToLong() / 1_000_000.0)
        }.getOrNull()
    }

    public companion object {
        public fun select(offers: List<IPay.PayOffer>, preferDiscount: Boolean = false): PaywallPrice? {
            val valid = offers.filter { it.pricePhases.firstOrNull()?.priceWithUnit?.isNotBlank() == true }
            val choice = valid.firstOrNull { preferDiscount && it.discount != null }
                ?: valid.firstOrNull() ?: return null
            return PaywallPrice(choice, choice.pricePhases.first())
        }
    }
}

public enum class PaywallAction { IDLE, LOADING, BUYING, RESTORING }
public data class PaywallState(
    public val action: PaywallAction = PaywallAction.IDLE,
    public val price: PaywallPrice? = null,
    public val unavailable: Boolean = false,
) {
    public val busy: Boolean get() = action != PaywallAction.IDLE
}

public enum class PaywallEvent {
    UNAVAILABLE, LAUNCH_FAILED, PURCHASED, CANCELLED, PENDING, FAILED, CONFIRM_FAILED, RESTORED, RESTORE_FAILED
}

/** Per-screen state. Entitlements are always published by the manager, never inferred from launch. */
public class PaywallSession internal constructor(
    private val query: suspend () -> Result<IPay.IProductDetail?>,
    private val restorePurchases: suspend () -> Result<Unit>,
    private val preferDiscount: Boolean,
    private val checkout: suspend (FragmentActivity, IPay.PayOffer, IPay.IPayCallback) -> Result<Unit>,
    private val onPurchaseConfirmed: () -> Unit = {},
) {
    /** A confirmation can arrive after the dialog is dismissed. Avoid capturing an Activity strongly. */
    public constructor(
        manager: NonConsumableEntitlementManager,
        preferDiscount: Boolean = false,
        onPurchaseConfirmed: () -> Unit = {},
    ) : this(
        manager::queryDetail, manager::restore, preferDiscount,
        { activity, offer, callback -> manager.purchase(activity, offer, activity.lifecycle, callback) },
        onPurchaseConfirmed,
    )

    private val current = MutableStateFlow(PaywallState())
    public val state: StateFlow<PaywallState> = current.asStateFlow()
    private val lock = Mutex()

    private suspend fun <T> attempt(block: suspend () -> Result<T>): Result<T> = try {
        block()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (e: Exception) {
        Result.failure(e)
    }

    private suspend fun fetch(): PaywallPrice? {
        val detail = attempt(query).getOrNull() as? IPay.ProductDetail
        val price = detail?.let { PaywallPrice.select(it.offers, preferDiscount) }
        current.value = current.value.copy(price = price, unavailable = price == null)
        return price
    }

    private suspend fun exclusive(action: PaywallAction, block: suspend () -> Unit) {
        if (!lock.tryLock()) return
        try {
            current.value = current.value.copy(action = action)
            block()
        } finally {
            current.value = current.value.copy(action = PaywallAction.IDLE)
            lock.unlock()
        }
    }

    public suspend fun load(): Unit = exclusive(PaywallAction.LOADING) { fetch() }

    public suspend fun restore(notify: (PaywallEvent) -> Unit): Unit = exclusive(PaywallAction.RESTORING) {
        notify(if (attempt(restorePurchases).isSuccess) PaywallEvent.RESTORED else PaywallEvent.RESTORE_FAILED)
    }

    public suspend fun buy(activity: FragmentActivity?, notify: (PaywallEvent) -> Unit): Unit =
        buyWith(notify) { offer, callback ->
            if (activity == null || activity.isFinishing || activity.isDestroyed) {
                Result.failure(IllegalStateException("No active checkout window"))
            } else checkout(activity, offer, callback)
        }

    internal suspend fun buyWith(
        notify: (PaywallEvent) -> Unit,
        launch: suspend (IPay.PayOffer, IPay.IPayCallback) -> Result<Unit>,
    ): Unit = exclusive(PaywallAction.BUYING) {
        val price = current.value.price ?: fetch()
        if (price == null) {
            notify(PaywallEvent.UNAVAILABLE)
            return@exclusive
        }
        // Google Play can invoke onPayFailed AND return a failed launch for the same attempt.
        val result = kotlinx.coroutines.CompletableDeferred<PaywallEvent>()
        val confirmed = onPurchaseConfirmed
        val callback = object : IPay.IPayCallback {
            override suspend fun onPayCancel() { result.complete(PaywallEvent.CANCELLED) }
            override suspend fun onPending() { result.complete(PaywallEvent.PENDING) }
            override suspend fun onPayFailed(message: String) { result.complete(PaywallEvent.FAILED) }
            override suspend fun onConfirmFailed(message: String) { result.complete(PaywallEvent.CONFIRM_FAILED) }
            override suspend fun onConfirmed() {
                if (result.complete(PaywallEvent.PURCHASED)) confirmed()
            }
        }
        if (attempt { launch(price.offer, callback) }.isFailure) result.complete(PaywallEvent.LAUNCH_FAILED)
        notify(result.await())
    }
}
