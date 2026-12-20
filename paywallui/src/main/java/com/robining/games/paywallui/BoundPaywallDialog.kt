package com.robining.games.paywallui

import android.widget.Toast
import androidx.annotation.StringRes
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.fragment.app.FragmentActivity
import com.robining.games.ipay.PaywallEvent
import com.robining.games.ipay.PaywallSession
import com.robining.games.sportui.paywall.SportPaywallBenefit
import com.robining.games.sportui.paywall.SportPaywallDialog
import com.robining.games.sportui.paywall.SportPaywallStrings
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/** Optional Compose binding. Pass a remembered per-screen session. */
@Composable
fun BoundPaywallDialog(
    session: PaywallSession,
    entitled: StateFlow<Boolean>,
    benefits: List<SportPaywallBenefit>,
    strings: SportPaywallStrings,
    @StringRes unavailable: Int,
    @StringRes discountPercentage: Int,
    @StringRes discountAmount: Int,
    showUnavailable: Boolean,
    onDismiss: (Boolean) -> Unit,
) {
    val context = LocalContext.current
    val productUnavailableMessage = stringResource(unavailable)
    val buyFailed = stringResource(com.robining.games.sportui.R.string.sportui_paywall_failed)
    val restored = stringResource(com.robining.games.sportui.R.string.sportui_paywall_restored)
    val empty = stringResource(com.robining.games.sportui.R.string.sportui_paywall_empty)
    val restoreFailed = stringResource(com.robining.games.sportui.R.string.sportui_paywall_restore_failed)
    val activity = context as? FragmentActivity
    val scope = rememberCoroutineScope()
    val isPremium by entitled.collectAsState()
    val state by session.state.collectAsState()
    LaunchedEffect(session) { session.load() }
    val price = state.price
    val discount = price?.percentage?.let { stringResource(discountPercentage, it) }
        ?: price?.discountAmount?.let { stringResource(discountAmount, it) }
    fun feedback(event: PaywallEvent) {
        val message = when (event) {
            PaywallEvent.RESTORED -> if (entitled.value) restored else empty
            PaywallEvent.UNAVAILABLE -> productUnavailableMessage
            PaywallEvent.LAUNCH_FAILED, PaywallEvent.FAILED, PaywallEvent.CONFIRM_FAILED -> buyFailed
            PaywallEvent.RESTORE_FAILED -> restoreFailed
            else -> return
        }
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    }

    SportPaywallDialog(
        benefits = benefits,
        strings = strings.copy(discountBadge = discount),
        priceText = price?.currentPrice,
        originalPriceText = price?.originalPrice(),
        currencyCode = price?.currencyCode,
        busy = state.busy,
        premium = isPremium,
        statusMessage = if (showUnavailable && state.unavailable) productUnavailableMessage else null,
        onBuy = { scope.launch { session.buy(activity, ::feedback) } },
        onRestore = { scope.launch { session.restore(::feedback) } },
        onDismiss = onDismiss,
    )
}
