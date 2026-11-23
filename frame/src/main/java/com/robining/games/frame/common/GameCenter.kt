package com.robining.games.frame.common

import android.content.Context
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes

/**
 * Host-supplied brand URLs, feedback action, and optional recommended app catalog.
 * Kept empty by default so `:frame` never ships business-specific links or packages.
 */
object GameCenter {
    var privacyPolicyUrl: String? = null
    var termsOfServiceUrl: String? = null
    var contactUsUrl: String? = null
    var appStoreUrl: String? = null
    var recommendedApps: List<RecommendedApp> = emptyList()
    var onFeedbackClick: ((Context) -> Unit)? = null

    fun configure(
        privacyPolicyUrl: String? = this.privacyPolicyUrl,
        termsOfServiceUrl: String? = this.termsOfServiceUrl,
        contactUsUrl: String? = this.contactUsUrl,
        appStoreUrl: String? = this.appStoreUrl,
        recommendedApps: List<RecommendedApp> = this.recommendedApps,
        onFeedbackClick: ((Context) -> Unit)? = this.onFeedbackClick,
    ) {
        this.privacyPolicyUrl = privacyPolicyUrl
        this.termsOfServiceUrl = termsOfServiceUrl
        this.contactUsUrl = contactUsUrl
        this.appStoreUrl = appStoreUrl
        this.recommendedApps = recommendedApps
        this.onFeedbackClick = onFeedbackClick
    }
}

data class RecommendedApp(
    @StringRes val nameResId: Int,
    @StringRes val introduceResId: Int,
    @DrawableRes val iconResId: Int,
    val packageName: String,
    val showAdBadge: Boolean = true,
)
