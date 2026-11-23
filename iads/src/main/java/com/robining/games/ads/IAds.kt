package com.robining.games.ads

import android.app.Activity
import android.app.Application
import android.widget.FrameLayout
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData

/** Contract implemented by individual ad SDK modules. */
public interface AdsProvider {
    public fun preInit(application: Application, config: IAds.Config): AdsProvider
    public fun ready(): AdsProvider
    public val rewardAdState: LiveData<Boolean>

    public fun isReadyRewardAd(): Boolean {
        return rewardAdState.value == true
    }

    public fun isReadyBannerAd(): Boolean
    public fun isReadyNativeAd(): Boolean
    public fun isReadyInterstitialAd(): Boolean
    public fun getBannerAdHeightInPixel(): Int

    /** Shows an inline banner. Provider-specific request objects stay in the implementation module. */
    public fun showBannerAdIn(
        container: FrameLayout,
        adUnitId: String,
        request: IAds.RequestOptions = IAds.RequestOptions(),
    )

    public fun showBannerAd(container: FrameLayout, alwaysPlaceHolder: Boolean = true): Boolean
    public fun showNativeAd(
        container: FrameLayout,
        nativeAdSize: IAds.NativeAdSize,
        alwaysPlaceHolder: Boolean = true,
    ): Boolean

    public fun showRewardAd(callback: IAds.RewardAdCallback)
    public fun showInterstitialAd(callback: IAds.InterstitialAdCallback)
    public fun doOnInitCompleted(listener: (AdsProvider) -> Unit)
    public fun enableOpenAd(enable: Boolean)
    public fun showOpenAd()
    public fun isWatchingAd(): Boolean
}

/**
 * Business-facing static ad API. Install exactly one [AdsProvider] during app
 * startup; all later calls are provider-neutral.
 */
public object IAds {
    /** Shared configuration understood by every bundled ad provider. */
    public data class Config(
        public val appId: String? = null,
        public val bannerId: String? = null,
        public val interstitialId: String? = null,
        public val nativeId: String? = null,
        public val openId: String? = null,
        public val rewardId: String? = null,
        public val minIntervalInterstitialAd: Int = 60_000,
        public val interstitialWithOpenAd: Boolean = false,
        public val interstitialWithRewardAd: Boolean = false,
        public val setIntervalOnInit: Boolean = true,
        public val interstitialAdIgnoreCount: Int = 0,
        public val minIntervalOpenId: Int = 10_000,
        public val isValidOpenAdActivity: (Activity) -> Boolean = { true },
        /**
         * Returns whether the host app has obtained user consent for ad requests.
         * Defaults to `true` when the host gates consent by calling [ready] only after approval.
         */
        public val isPrivacyAgreed: () -> Boolean = { true },
        /** Optional test device IDs supplied by debug/QA builds; never hard-coded by the SDK. */
        public val testDeviceIds: List<String> = emptyList(),
    )

    public data class RequestOptions(
        public val keywords: Set<String> = emptySet(),
        public val contentUrl: String? = null,
        public val neighboringContentUrls: Set<String> = emptySet(),
        public val requestAgent: String? = null,
        public val categoryExclusions: Set<String> = emptySet(),
        public val customTargeting: Map<String, String> = emptyMap(),
    )

    private val unavailableRewardState: LiveData<Boolean> = MutableLiveData(false)

    @Volatile
    private var provider: AdsProvider? = null

    public val hasProvider: Boolean
        get() = provider != null

    public val rewardAdState: LiveData<Boolean>
        get() = provider?.rewardAdState ?: unavailableRewardState

    /** Selects the single ad SDK implementation used by this process. */
    public fun setProvider(provider: AdsProvider): IAds {
        this.provider = provider
        return this
    }

    /** Clears the installed provider, primarily for tests. */
    public fun reset() {
        this.provider = null
    }

    public fun preInit(application: Application, config: Config): IAds {
        requireProvider().preInit(application, config)
        return this
    }

    /** Convenience entry matching the legacy API. Prefer separate [preInit]/[ready] calls for consent flows. */
    public fun init(application: Application, config: Config): IAds = preInit(application, config).ready()

    public fun ready(): IAds {
        requireProvider().ready()
        return this
    }

    public fun isReadyRewardAd(): Boolean = provider?.isReadyRewardAd() ?: false
    public fun isReadyBannerAd(): Boolean = provider?.isReadyBannerAd() ?: false
    public fun isReadyNativeAd(): Boolean = provider?.isReadyNativeAd() ?: false
    public fun isReadyInterstitialAd(): Boolean = provider?.isReadyInterstitialAd() ?: false
    public fun getBannerAdHeightInPixel(): Int = provider?.getBannerAdHeightInPixel() ?: 0

    public fun showBannerAdIn(
        container: FrameLayout,
        adUnitId: String,
        request: RequestOptions = RequestOptions(),
    ) {
        provider?.showBannerAdIn(container, adUnitId, request)
    }

    public fun showBannerAd(container: FrameLayout, alwaysPlaceHolder: Boolean = true): Boolean =
        provider?.showBannerAd(container, alwaysPlaceHolder) ?: false

    public fun showNativeAd(
        container: FrameLayout,
        nativeAdSize: NativeAdSize,
        alwaysPlaceHolder: Boolean = true,
    ): Boolean = provider?.showNativeAd(container, nativeAdSize, alwaysPlaceHolder) ?: false

    public fun showRewardAd(callback: RewardAdCallback) {
        val current = provider
        if (current == null) callback.onShowFailed() else current.showRewardAd(callback)
    }

    public fun showInterstitialAd(callback: InterstitialAdCallback) {
        val current = provider
        if (current == null) callback.onShowFailed() else current.showInterstitialAd(callback)
    }

    public fun doOnInitCompleted(listener: (IAds) -> Unit) {
        provider?.doOnInitCompleted { listener(this) }
    }

    public fun enableOpenAd(enable: Boolean) {
        provider?.enableOpenAd(enable)
    }

    public fun showOpenAd() {
        provider?.showOpenAd()
    }

    public fun isWatchingAd(): Boolean = provider?.isWatchingAd() ?: false

    private fun requireProvider(): AdsProvider =
        requireNotNull(provider) { "Call IAds.setProvider(...) before using IAds." }

    public interface RewardAdCallback {
        public fun onShowFailed() {}
        public fun onShow() {}
        public fun onWatchCompleted(gotReward: Boolean) {}
    }

    public interface InterstitialAdCallback {
        public fun onShowFailed() {}
        public fun onShow() {}
        public fun onWatchCompleted() {}
    }

    public enum class NativeAdSize {
        Medium, Small
    }
}
