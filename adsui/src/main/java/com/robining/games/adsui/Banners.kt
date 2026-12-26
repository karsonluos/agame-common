package com.robining.games.adsui

import android.graphics.Color
import android.view.View
import android.widget.FrameLayout
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.robining.games.ads.IAds

/**
 * Observes the global [IAds.adsEnabled] gate as Compose state.
 * Useful for custom banner containers that reserve space before an ad fills.
 */
@Composable
public fun rememberAdsEnabled(): Boolean {
    var enabled by remember { mutableStateOf(IAds.adsEnabled) }
    DisposableEffect(Unit) {
        val unsubscribe = IAds.addAdsEnabledListener(emitCurrent = true) { latest ->
            enabled = latest
        }
        onDispose { unsubscribe() }
    }
    return enabled
}

/**
 * The content receives the full bottom reservation, including the navigation bar when enabled.
 *
 * Automatically honors the global [IAds.adsEnabled] gate so toggling ad-free mode immediately
 * hides the banner and reclaims bottom padding without per-screen wiring.
 */
@Composable
public fun BannerAdPageHost(
    bannerId: String,
    enabled: Boolean = true,
    modifier: Modifier = Modifier,
    content: @Composable (bannerSafePadding: Dp) -> Unit,
) {
    val globalAdsEnabled = rememberAdsEnabled()
    val effectiveEnabled = enabled && globalAdsEnabled
    val navigationBarHeight = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    Box(modifier = modifier.fillMaxSize()) {
        if (!effectiveEnabled || bannerId.isBlank()) {
            content(0.dp)
        } else {
            content(bannerHeightDp() + navigationBarHeight)
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = navigationBarHeight)
            ) {
                key(bannerId) { SecondaryPageBannerAd(bannerId) }
            }
        }
    }
}

@Composable
public fun bannerHeightDp(fallback: Dp = 60.dp): Dp {
    val density = LocalDensity.current
    return remember(density, fallback) {
        val heightPx = IAds.getBannerAdHeightInPixel()
        if (heightPx > 0) with(density) { heightPx.toDp() } else fallback
    }
}

@Composable
private fun SecondaryPageBannerAd(bannerId: String) {
    AndroidView(
        modifier = Modifier
            .fillMaxWidth()
            .height(bannerHeightDp()),
        factory = { context ->
            FrameLayout(context).also { container ->
                container.setBackgroundColor(Color.TRANSPARENT)
                IAds.showBannerAdIn(container, bannerId)
            }
        },
        // AdView 未填充时默认白底，强制透明融入深色页面
        update = { container ->
            for (i in 0 until container.childCount) {
                container.getChildAt(i).setBackgroundColor(Color.TRANSPARENT)
            }
        },
    )
}

/**
 * Request only after actual width is known, allowing an initially collapsed slot with insets.
 *
 * Automatically honors the global [IAds.adsEnabled] gate and hides itself immediately when
 * ad-free mode is active.
 */
@Composable
public fun InlineBanner(
    bannerId: String,
    modifier: Modifier = Modifier,
    transparent: Boolean = false,
    enabled: Boolean = true,
    onFilled: () -> Unit,
) {
    val globalAdsEnabled = rememberAdsEnabled()
    if (!enabled || !globalAdsEnabled || bannerId.isBlank()) return
    val filled by rememberUpdatedState(onFilled)
    key(bannerId) {
        AndroidView(
            modifier = modifier,
            factory = { context ->
                object : FrameLayout(context) {
                    private var requested = false
                    private var hasAd = false

                    override fun setVisibility(visibility: Int) {
                        super.setVisibility(visibility)
                        if (visibility == View.VISIBLE) {
                            hasAd = true
                            filled()
                        }
                    }

                    override fun onAttachedToWindow() {
                        super.onAttachedToWindow()
                        if (hasAd) filled()
                    }

                    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
                        super.onLayout(changed, l, t, r, b)
                        if (requested || width <= 0) return
                        requested = true
                        post {
                            if (isAttachedToWindow) IAds.showBannerAdIn(this, bannerId)
                            else requested = false
                        }
                    }
                }.apply {
                    if (transparent) setBackgroundColor(Color.TRANSPARENT)
                    visibility = View.INVISIBLE
                }
            },
            update = { container ->
                if (transparent) for (i in 0 until container.childCount) {
                    container.getChildAt(i).setBackgroundColor(Color.TRANSPARENT)
                }
            },
        )
    }
}
