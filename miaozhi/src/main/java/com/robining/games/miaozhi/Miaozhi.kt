package com.robining.games.miaozhi

import android.content.Context
import com.robining.games.frame.common.GameCenter
import com.robining.games.frame.common.SplashManager

/**
 * Business-layer entry point that wires Miaozhi brand links, cross-promotion catalog,
 * and splash logo defaults into the generic `:frame` module.
 */
object Miaozhi {
    fun applyToFrame(
        context: Context? = null,
        includeRecommendedApps: Boolean = true,
        autoSetSplashLogo: Boolean = true,
    ) {
        GameCenter.configure(
            privacyPolicyUrl = MiaozhiBrand.URL_PRIVACY_POLICY,
            termsOfServiceUrl = MiaozhiBrand.URL_TERMS_SERVICE,
            contactUsUrl = MiaozhiBrand.URL_CONTACT_US,
            appStoreUrl = MiaozhiBrand.URL_APP_STORE,
            recommendedApps = if (includeRecommendedApps) {
                MiaozhiGame.allRecommendedApps()
            } else {
                emptyList()
            },
        )

        if (autoSetSplashLogo && context != null && SplashManager.overrideLogoResId == null) {
            MiaozhiGame.findByPackageName(context.packageName)?.let { game ->
                SplashManager.overrideLogoResId = game.iconResId
            }
        }
    }
}
