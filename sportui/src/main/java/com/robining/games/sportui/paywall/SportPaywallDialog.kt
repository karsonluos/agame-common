package com.robining.games.sportui.paywall

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.runtime.*
import kotlinx.coroutines.delay

/** Animated, entitlement-aware wrapper. Checkout is supplied by the host. */
@Composable
fun SportPaywallDialog(
    benefits: List<SportPaywallBenefit>,
    strings: SportPaywallStrings,
    priceText: String?,
    originalPriceText: String?,
    currencyCode: String?,
    busy: Boolean,
    premium: Boolean,
    statusMessage: String?,
    onBuy: () -> Unit,
    onRestore: () -> Unit,
    onDismiss: (Boolean) -> Unit,
) {
    var visible by remember { mutableStateOf(false) }
    var closing by remember { mutableStateOf<Boolean?>(null) }
    val finish by rememberUpdatedState(onDismiss)
    LaunchedEffect(premium) {
        if (premium) closing = false else if (closing == null) visible = true
    }
    LaunchedEffect(closing) {
        val manual = closing ?: return@LaunchedEffect
        visible = false
        delay(250)
        finish(manual)
    }
    AnimatedVisibility(
        visible = visible,
        enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
        exit = slideOutVertically(targetOffsetY = { it }) + fadeOut(),
    ) {
        SportPaywallScreen(
            benefits = benefits, strings = strings, priceText = priceText,
            originalPriceText = originalPriceText.orEmpty(), storeCurrencyCode = currencyCode,
            purchaseInProgress = busy, isPremium = premium, statusMessage = statusMessage,
            showTopRestoreAndClose = true,
            onBuy = { if (closing == null && !busy) onBuy() },
            onRestore = { if (closing == null && !busy) onRestore() },
            onClose = { if (closing == null) closing = true },
        )
    }
}
