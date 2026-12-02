package com.robining.games.sportui.about

import android.content.Context
import android.content.Intent
import android.content.res.Resources
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import com.robining.games.sportui.R
import com.robining.games.sportui.glass.GlassCircleButton
import com.robining.games.sportui.theme.LocalSportPalette

object SportAboutDefaults {
    const val DOUYIN_PROFILE_URI = "snssdk1128://user/profile/747265663708784"
    const val CONTACT_URL = "https://miaozhi-ai.github.io"
    const val ABOUT_URL = "https://miaozhi-ai.github.io"
    const val RECOMMEND_URL = "https://play.google.com/store/apps/dev?id=5159771901379904318"
    const val PRIVACY_URL = "https://miaozhi-ai.github.io/aboutus/privacy.html"
    const val TERMS_URL = "https://miaozhi-ai.github.io/aboutus/terms.html"
    const val ICP_BEIAN_URL = "https://beian.miit.gov.cn/#/home"
}

data class SportAboutActionItem(
    val title: String,
    val icon: ImageVector = Icons.Default.Info,
    @param:DrawableRes val iconRes: Int = 0,
    val tintWithContentColor: Boolean = false,
    val visible: Boolean = true,
    val onClick: () -> Unit,
) {
    companion object {
        fun openUrl(
            context: Context,
            title: String,
            url: String,
            icon: ImageVector = Icons.Default.Info,
            @DrawableRes iconRes: Int = 0,
            tintWithContentColor: Boolean = false,
            onFailure: (() -> Unit)? = null,
        ): SportAboutActionItem = SportAboutActionItem(
            title = title,
            icon = icon,
            iconRes = iconRes,
            tintWithContentColor = tintWithContentColor,
            onClick = {
                runCatching {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                }.onFailure { onFailure?.invoke() }
            },
        )

        /** Opens the developer's Google Play page, falling back to browser or toast. */
        fun openRecommendedApps(
            context: Context,
            url: String = SportAboutDefaults.RECOMMEND_URL,
            notFoundMessage: String = context.getString(R.string.sportui_about_store_not_found),
        ) {
            val uri = Uri.parse(url)
            runCatching {
                context.startActivity(Intent(Intent.ACTION_VIEW, uri).setPackage("com.android.vending"))
            }.recoverCatching {
                context.startActivity(Intent(Intent.ACTION_VIEW, uri))
            }.onFailure {
                Toast.makeText(context, notFoundMessage, Toast.LENGTH_SHORT).show()
            }
        }

        /** Douyin profile deep-link row with built-in monochrome Douyin icon (`sportui_ic_douyin`). */
        fun douyin(
            context: Context,
            title: String = context.getString(R.string.sportui_about_follow_us),
            douyinProfileUri: String = SportAboutDefaults.DOUYIN_PROFILE_URI,
            notInstalledMessage: String = context.getString(R.string.sportui_about_douyin_not_installed),
            onNotInstalled: (() -> Unit)? = null,
        ): SportAboutActionItem = SportAboutActionItem(
            title = title,
            iconRes = R.drawable.sportui_ic_douyin,
            tintWithContentColor = true,
            onClick = {
                runCatching {
                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(douyinProfileUri)))
                }.onFailure {
                    if (onNotInstalled != null) {
                        onNotInstalled()
                    } else {
                        Toast.makeText(context, notInstalledMessage, Toast.LENGTH_SHORT).show()
                    }
                }
            },
        )

        fun contact(
            context: Context,
            title: String = context.getString(R.string.sportui_about_contact_us),
            url: String = SportAboutDefaults.CONTACT_URL,
        ): SportAboutActionItem =
            openUrl(context, title, url, iconRes = R.drawable.sportui_ic_envelope, tintWithContentColor = true)

        fun about(
            context: Context,
            title: String = context.getString(R.string.sportui_about_us),
            url: String = SportAboutDefaults.ABOUT_URL,
        ): SportAboutActionItem =
            openUrl(context, title, url, iconRes = R.drawable.sportui_ic_info_circle, tintWithContentColor = true)

        fun recommend(
            title: String,
            visible: Boolean = true,
            onClick: () -> Unit,
        ): SportAboutActionItem = SportAboutActionItem(
            title = title,
            iconRes = R.drawable.sportui_ic_recommend,
            tintWithContentColor = true,
            visible = visible,
            onClick = onClick,
        )

        fun recommend(
            context: Context,
            title: String = context.getString(R.string.sportui_about_recommend),
            url: String = SportAboutDefaults.RECOMMEND_URL,
            visible: Boolean = true,
            onClick: (() -> Unit)? = null,
        ): SportAboutActionItem = recommend(
            title = title,
            visible = visible,
            onClick = onClick ?: { openRecommendedApps(context, url) },
        )

        fun privacy(
            context: Context,
            title: String = context.getString(R.string.sportui_about_privacy),
            url: String = SportAboutDefaults.PRIVACY_URL,
        ): SportAboutActionItem =
            openUrl(context, title, url, iconRes = R.drawable.sportui_ic_privacy, tintWithContentColor = true)

        fun terms(
            context: Context,
            title: String = context.getString(R.string.sportui_about_terms),
            url: String = SportAboutDefaults.TERMS_URL,
        ): SportAboutActionItem =
            openUrl(context, title, url, iconRes = R.drawable.sportui_ic_terms, tintWithContentColor = true)
    }
}

/**
 * Configuration for [SportAboutScreen].
 *
 * All standard MiaoZhi menu items (icons, localized labels, and links) are built into `:sportui`.
 * Host apps only need to provide their own [appIconRes], optional [icpLicenseText], and toggle
 * individual items on or off via [showDouyin], [showContact], [showAbout], [showRecommend],
 * [showPrivacy], and [showTerms]. Passing a non-null [items] list overrides the built-in menu.
 */
data class SportAboutConfig(
    val title: String? = null,
    val appName: String = "",
    val versionLabel: String = "",
    @param:DrawableRes val appIconRes: Int = 0,
    val items: List<SportAboutActionItem>? = null,
    val showDouyin: Boolean = true,
    val showContact: Boolean = true,
    val showAbout: Boolean = true,
    val showRecommend: Boolean = true,
    val showPrivacy: Boolean = true,
    val showTerms: Boolean = true,
    val onRecommendClick: (() -> Unit)? = null,
    val extraItems: List<SportAboutActionItem> = emptyList(),
    val icpLicenseText: String? = null,
    val icpLicenseUrl: String = SportAboutDefaults.ICP_BEIAN_URL,
    val nonChinaFooterText: String? = null,
    val showIcpOnlyInMainlandChina: Boolean = true,
    val showAppNameAndVersion: Boolean = false,
    val onLogoClick: (() -> Unit)? = null,
)

@Composable
fun SportAboutScreen(
    config: SportAboutConfig,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val palette = LocalSportPalette.current
    val bottomPadding = 28.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val cardColor = if (palette.isLight) palette.surface else palette.surfaceAlt
    val isChina = Resources.getSystem().configuration.locales[0]?.country == "CN"
    val showIcp = !config.icpLicenseText.isNullOrBlank() && (!config.showIcpOnlyInMainlandChina || isChina)
    val resolvedTitle = config.title ?: stringResource(R.string.sportui_about_title)

    val resolvedItems = config.items ?: buildList {
        if (config.showDouyin) {
            add(
                SportAboutActionItem.douyin(
                    context = context,
                    title = stringResource(R.string.sportui_about_follow_us),
                    notInstalledMessage = stringResource(R.string.sportui_about_douyin_not_installed),
                ),
            )
        }
        if (config.showContact) {
            add(
                SportAboutActionItem.contact(
                    context = context,
                    title = stringResource(R.string.sportui_about_contact_us),
                ),
            )
        }
        if (config.showAbout) {
            add(
                SportAboutActionItem.about(
                    context = context,
                    title = stringResource(R.string.sportui_about_us),
                ),
            )
        }
        if (config.showRecommend) {
            val storeNotFound = stringResource(R.string.sportui_about_store_not_found)
            add(
                SportAboutActionItem.recommend(
                    title = stringResource(R.string.sportui_about_recommend),
                    onClick = config.onRecommendClick ?: {
                        SportAboutActionItem.openRecommendedApps(
                            context = context,
                            notFoundMessage = storeNotFound,
                        )
                    },
                ),
            )
        }
        if (config.showPrivacy) {
            add(
                SportAboutActionItem.privacy(
                    context = context,
                    title = stringResource(R.string.sportui_about_privacy),
                ),
            )
        }
        if (config.showTerms) {
            add(
                SportAboutActionItem.terms(
                    context = context,
                    title = stringResource(R.string.sportui_about_terms),
                ),
            )
        }
        addAll(config.extraItems)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(palette.background)
            .statusBarsPadding(),
    ) {
        // Top navigation bar: circular glass back button on left + centered title
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp)
                .height(44.dp),
        ) {
            GlassCircleButton(
                onClick = onBack,
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .size(44.dp),
            ) {
                Image(
                    painter = painterResource(R.drawable.sportui_ic_chevron_left),
                    contentDescription = stringResource(R.string.sportui_back),
                    colorFilter = ColorFilter.tint(palette.onSurface),
                    modifier = Modifier.size(22.dp),
                )
            }
            Text(
                text = resolvedTitle,
                modifier = Modifier.align(Alignment.Center),
                color = palette.onSurface,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 18.dp, end = 18.dp, top = 28.dp, bottom = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (config.appIconRes != 0) {
                SafeDrawableImage(
                    resId = config.appIconRes,
                    contentDescription = config.appName,
                    modifier = Modifier
                        .size(92.dp)
                        .clip(RoundedCornerShape(22.dp))
                        .then(if (config.onLogoClick != null) Modifier.clickable(onClick = config.onLogoClick) else Modifier),
                )
            }
            if (config.showAppNameAndVersion) {
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = config.appName,
                    color = palette.onSurface,
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                )
                if (config.versionLabel.isNotBlank()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = config.versionLabel,
                        color = palette.onSurfaceSecondary,
                        fontSize = 13.sp,
                    )
                }
            }

            Spacer(modifier = Modifier.height(36.dp))

            val visibleItems = resolvedItems.filter { it.visible }
            if (visibleItems.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(24.dp))
                        .background(cardColor),
                ) {
                    visibleItems.forEachIndexed { index, item ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(58.dp)
                                .clickable(onClick = item.onClick)
                                .padding(horizontal = 18.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (item.iconRes != 0) {
                                SafeDrawableImage(
                                    resId = item.iconRes,
                                    contentDescription = null,
                                    colorFilter = if (item.tintWithContentColor) ColorFilter.tint(palette.onSurface) else null,
                                    modifier = Modifier.size(22.dp),
                                )
                            } else {
                                Icon(
                                    imageVector = item.icon,
                                    contentDescription = null,
                                    tint = palette.onSurface,
                                    modifier = Modifier.size(22.dp),
                                )
                            }
                            Text(
                                text = item.title,
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(start = 18.dp),
                                color = palette.onSurface,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Normal,
                            )
                            Image(
                                painter = painterResource(R.drawable.sportui_ic_chevron_right),
                                contentDescription = null,
                                colorFilter = ColorFilter.tint(palette.onSurfaceSecondary.copy(alpha = 0.65f)),
                                modifier = Modifier.size(15.dp),
                            )
                        }
                        if (index < visibleItems.lastIndex) {
                            HorizontalDivider(
                                color = palette.divider,
                                thickness = 0.5.dp,
                                modifier = Modifier.padding(start = 58.dp, end = 18.dp),
                            )
                        }
                    }
                }
            }
        }

        if (showIcp) {
            Text(
                text = config.icpLicenseText.orEmpty(),
                color = palette.onSurfaceSecondary,
                fontSize = 13.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        runCatching {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(config.icpLicenseUrl)))
                        }
                    }
                    .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = bottomPadding),
            )
        } else if (!config.nonChinaFooterText.isNullOrBlank()) {
            Text(
                text = config.nonChinaFooterText,
                color = palette.onSurfaceSecondary,
                fontSize = 12.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = bottomPadding),
            )
        }
    }
}

/**
 * Safely renders any Android drawable resource—including API 26+ AdaptiveIconDrawable
 * such as `R.mipmap.ic_launcher`, which Compose's `painterResource()` rejects.
 */
@Composable
private fun SafeDrawableImage(
    @DrawableRes resId: Int,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    colorFilter: ColorFilter? = null,
) {
    val context = LocalContext.current
    val bitmap = remember(context, resId) {
        runCatching {
            val drawable = ContextCompat.getDrawable(context, resId) ?: return@runCatching null
            val width = drawable.intrinsicWidth.takeIf { it > 0 } ?: 192
            val height = drawable.intrinsicHeight.takeIf { it > 0 } ?: 192
            drawable.toBitmap(width = width, height = height).asImageBitmap()
        }.getOrNull()
    }
    if (bitmap != null) {
        Image(
            bitmap = bitmap,
            contentDescription = contentDescription,
            contentScale = ContentScale.Fit,
            colorFilter = colorFilter,
            modifier = modifier,
        )
    }
}
