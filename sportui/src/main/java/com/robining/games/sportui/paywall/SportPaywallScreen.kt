package com.robining.games.sportui.paywall

import android.app.Activity
import android.content.ContextWrapper
import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.robining.games.sportui.R
import com.robining.games.sportui.glass.GlassCircleButton
import java.util.Locale

data class SportPaywallBenefit(
    @DrawableRes val iconRes: Int = 0,
    val title: String,
    val subtitle: String,
    val iconVector: ImageVector? = null,
)

data class SportPaywallStrings(
    val accessTitle: String,
    val note: String,
    val buyNow: String,
    val buying: String,
    val restore: String,
    val owned: String,
    val developerIntro: String,
    val discountBadge: String? = null,
)

/**
 * 从「原价」文案推断货币代码（`￥`/`¥` → CNY、`$` → USD、`€` → EUR）。
 * 返回 null 表示无法判断，调用方应隐藏原价行以避免跨币种混排。
 */
fun originalPriceCurrencyOf(originalPriceText: String): String? = when {
    originalPriceText.contains('$') -> "USD"
    originalPriceText.contains('￥') || originalPriceText.contains('¥') -> "CNY"
    originalPriceText.contains('€') -> "EUR"
    else -> null
}

/**
 * 只有营销原价货币与商店实时价货币一致时才展示删除线原价（与折扣角标）。
 */
fun shouldShowOriginalPrice(originalPriceText: String, storeCurrencyCode: String?): Boolean {
    val expected: String = originalPriceCurrencyOf(originalPriceText) ?: return false
    return storeCurrencyCode != null && expected == storeCurrencyCode.uppercase(Locale.ROOT)
}

@DrawableRes
private fun defaultBannerResFor(themeIdx: Int): Int {
    val cn = Locale.getDefault().language == "zh"
    return when (themeIdx) {
        1 -> if (cn) R.drawable.sportui_paywall_banner_1_cn else R.drawable.sportui_paywall_banner_1_en
        2 -> if (cn) R.drawable.sportui_paywall_banner_2_cn else R.drawable.sportui_paywall_banner_2_en
        else -> if (cn) R.drawable.sportui_paywall_banner_0_cn else R.drawable.sportui_paywall_banner_0_en
    }
}

/**
 * 通用运动系列 App 付费墙（对齐鸿蒙 @miaozhi/sportui SportPaywallView 与 iOS PremiumViewController）。
 *
 * - 内置 3 套随机主题色（绿/蓝/橙）与中英文顶部 Banner（支持通过 [bannerRes] 覆盖）。
 * - 权益条目 [benefits] 同时支持 `@DrawableRes iconRes` 与 `ImageVector iconVector`；
 *   价格槽采用同字号占位防止异步拉价时跳版。
 * - 支持两种顶栏布局：默认左上返回 + 底部文字恢复购买；[showTopRestoreAndClose]=true 时顶部左恢复/右关闭。
 */
@Composable
fun SportPaywallScreen(
    benefits: List<SportPaywallBenefit>,
    strings: SportPaywallStrings,
    priceText: String?,
    originalPriceText: String,
    storeCurrencyCode: String?,
    purchaseInProgress: Boolean,
    isPremium: Boolean,
    onBuy: () -> Unit,
    onRestore: () -> Unit,
    onClose: () -> Unit,
    statusMessage: String? = null,
    themeIdx: Int? = null,
    @DrawableRes bannerRes: Int? = null,
    @DrawableRes backIconRes: Int = R.drawable.sportui_ic_chevron_left,
    @DrawableRes checkIconRes: Int? = null,
    showTopRestoreAndClose: Boolean = false,
) {
    BackHandler { onClose() }

    val view = LocalView.current
    DisposableEffect(view) {
        var ctx = view.context
        while (ctx is ContextWrapper && ctx !is Activity) {
            ctx = ctx.baseContext
        }
        val window = (ctx as? Activity)?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        val prevLightStatus = controller?.isAppearanceLightStatusBars
        val prevLightNav = controller?.isAppearanceLightNavigationBars
        controller?.isAppearanceLightStatusBars = false
        controller?.isAppearanceLightNavigationBars = false
        onDispose {
            if (prevLightStatus != null) controller.isAppearanceLightStatusBars = prevLightStatus
            if (prevLightNav != null) controller.isAppearanceLightNavigationBars = prevLightNav
        }
    }

    val resolvedThemeIdx = remember(themeIdx) {
        if (themeIdx != null && themeIdx in 0..2) themeIdx else (0..2).random()
    }
    val themeColor = when (resolvedThemeIdx) {
        1 -> Color(0xFF00A6FE)
        2 -> Color(0xFFFF8000)
        else -> Color(0xFF32E900)
    }
    val resolvedBannerRes = remember(resolvedThemeIdx, bannerRes) {
        bannerRes ?: defaultBannerResFor(resolvedThemeIdx)
    }
    val showOriginal = priceText != null && shouldShowOriginalPrice(originalPriceText, storeCurrencyCode)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF000000))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClose,
            ),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState()),
        ) {
            Spacer(modifier = Modifier.height(50.dp))

            Image(
                painter = painterResource(resolvedBannerRes),
                contentDescription = null,
                contentScale = ContentScale.FillWidth,
                modifier = Modifier.fillMaxWidth(),
            )

            Spacer(modifier = Modifier.height(20.dp))

            Column(modifier = Modifier.fillMaxWidth()) {
                benefits.forEach { item ->
                    SportPaywallBenefitRow(
                        benefit = item,
                        accent = themeColor,
                        checkIconRes = checkIconRes,
                    )
                }
            }

            Spacer(modifier = Modifier.height(18.dp))

            // ---- 价格卡片（恒定高度防跳版）----
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(Color.White.copy(alpha = 0.06f))
                    .padding(vertical = 18.dp, horizontal = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = strings.accessTitle.uppercase(),
                    color = Color.White,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium,
                )
                Spacer(modifier = Modifier.height(10.dp))
                if (showOriginal) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = originalPriceText,
                            color = Color.White.copy(alpha = 0.45f),
                            fontSize = 15.sp,
                            textDecoration = TextDecoration.LineThrough,
                        )
                        if (!strings.discountBadge.isNullOrBlank()) {
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = strings.discountBadge,
                                color = themeColor,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(5.dp))
                                    .background(Color.White.copy(alpha = 0.1f))
                                    .padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                } else {
                    PriceSlotPlaceholder(fontSize = 15.sp)
                }
                Spacer(modifier = Modifier.height(4.dp))
                if (priceText != null) {
                    Text(
                        text = priceText,
                        color = Color.White,
                        fontSize = 30.sp,
                        fontWeight = FontWeight.Bold,
                    )
                } else {
                    PriceSlotPlaceholder(fontSize = 30.sp, fontWeight = FontWeight.Bold)
                }
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = strings.note,
                    color = themeColor,
                    fontSize = 13.sp,
                )
                statusMessage?.let { msg ->
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = msg,
                        color = Color.White.copy(alpha = 0.75f),
                        fontSize = 13.sp,
                        textAlign = TextAlign.Center,
                    )
                }
            }

            Spacer(modifier = Modifier.height(22.dp))

            // ---- 购买按钮 ----
            Text(
                text = if (purchaseInProgress) strings.buying else strings.buyNow,
                color = if (resolvedThemeIdx == 0) Color.Black else Color.White,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .padding(horizontal = 36.dp)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(28.dp))
                    .background(themeColor)
                    .clickable(enabled = !purchaseInProgress && !isPremium, onClick = onBuy)
                    .padding(vertical = 15.dp),
            )

            // ---- 恢复购买 ----
            if (!showTopRestoreAndClose && strings.restore.isNotBlank()) {
                Text(
                    text = strings.restore,
                    color = themeColor,
                    fontSize = 14.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onRestore)
                        .padding(vertical = 12.dp),
                )
            }

            if (isPremium) {
                Text(
                    text = strings.owned,
                    color = themeColor,
                    fontSize = 14.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            if (strings.developerIntro.isNotBlank()) {
                Spacer(modifier = Modifier.height(24.dp))
                Text(
                    text = strings.developerIntro,
                    color = Color.White.copy(alpha = 0.4f),
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 32.dp),
                )
            }

            Spacer(modifier = Modifier.height(40.dp))
        }

        // ---- 固定顶栏操作按钮 ----
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp)
                .padding(top = 44.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (showTopRestoreAndClose) {
                GlassCircleButton(onClick = onRestore) {
                    Icon(
                        imageVector = Icons.Filled.Restore,
                        contentDescription = strings.restore,
                        tint = Color.White,
                        modifier = Modifier.size(19.dp),
                    )
                }
                Spacer(modifier = Modifier.weight(1f))
                GlassCircleButton(onClick = onClose) {
                    Icon(
                        imageVector = Icons.Filled.Close,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(19.dp),
                    )
                }
            } else {
                GlassCircleButton(onClick = onClose) {
                    Icon(
                        painter = painterResource(backIconRes),
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Spacer(modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun PriceSlotPlaceholder(fontSize: TextUnit, fontWeight: FontWeight? = null) {
    Text(
        text = "\u00A0",
        color = Color.Transparent,
        fontSize = fontSize,
        fontWeight = fontWeight,
    )
}

@Composable
private fun SportPaywallBenefitRow(
    benefit: SportPaywallBenefit,
    accent: Color,
    @DrawableRes checkIconRes: Int?,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 22.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (benefit.iconVector != null) {
            Icon(
                imageVector = benefit.iconVector,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(24.dp),
            )
        } else if (benefit.iconRes != 0) {
            Image(
                painter = painterResource(benefit.iconRes),
                contentDescription = null,
                colorFilter = ColorFilter.tint(accent),
                modifier = Modifier.size(24.dp),
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = benefit.title.uppercase(),
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Text(
                text = benefit.subtitle,
                color = Color.White.copy(alpha = 0.7f),
                fontSize = 12.sp,
                lineHeight = 16.sp,
            )
        }
        Spacer(modifier = Modifier.width(10.dp))
        if (checkIconRes != null) {
            Icon(
                painter = painterResource(checkIconRes),
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(20.dp),
            )
        } else {
            Icon(
                imageVector = Icons.Filled.CheckCircle,
                contentDescription = null,
                tint = accent,
                modifier = Modifier.size(20.dp),
            )
        }
    }
}
