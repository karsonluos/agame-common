package com.robining.games.ads

import android.app.Activity
import android.app.Application
import android.view.View
import android.widget.FrameLayout
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import java.util.concurrent.CopyOnWriteArraySet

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
 *
 * Includes a global ad-suppression gate ([adsEnabled] / [setAdsEnabled]) so hosts or modules such
 * as `:entitlement` can toggle ad-free mode in one place and automatically suppress banners,
 * native ads, interstitials, and open ads across every provider and `:adsui` host.
 */
public object IAds {
    /** Policy controlling how user-initiated reward ads behave while [adsEnabled] is `false`. */
    public enum class RewardAdSuppressionPolicy {
        /** Keep showing reward ads normally when the user explicitly requests a reward (default). */
        PASS_THROUGH,

        /** Skip playing the reward ad and immediately grant the reward (`onWatchCompleted(true)`). */
        GRANT_REWARD,
    }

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
    private val adsEnabledListeners = CopyOnWriteArraySet<(Boolean) -> Unit>()

    @Volatile
    private var provider: AdsProvider? = null

    @Volatile
    private var adsEnabledFlag: Boolean = true

    @Volatile
    private var rewardPolicyWhenSuppressed: RewardAdSuppressionPolicy =
        RewardAdSuppressionPolicy.PASS_THROUGH

    @Volatile
    private var desiredOpenAdEnabled: Boolean = true

    public val hasProvider: Boolean
        get() = provider != null

    /** Global ad gate (`true` = ads allowed, `false` = ad-free / suppressed). */
    public val adsEnabled: Boolean
        get() = adsEnabledFlag

    public val rewardAdSuppressionPolicy: RewardAdSuppressionPolicy
        get() = rewardPolicyWhenSuppressed

    public val rewardAdState: LiveData<Boolean>
        get() = provider?.rewardAdState ?: unavailableRewardState

    /**
     * Globally enables or suppresses passive/intrusive ads (banner, native, interstitial, open ad)
     * across all providers and `:adsui` components.
     *
     * By default [rewardPolicy] keeps [RewardAdSuppressionPolicy.PASS_THROUGH] so user-initiated
     * reward ads continue to play normally unless overridden.
     */
    public fun setAdsEnabled(
        enabled: Boolean,
        rewardPolicy: RewardAdSuppressionPolicy = rewardPolicyWhenSuppressed,
    ) {
        rewardPolicyWhenSuppressed = rewardPolicy
        val changed = adsEnabledFlag != enabled
        adsEnabledFlag = enabled
        val current = provider
        if (current != null) {
            runCatching {
                current.enableOpenAd(if (enabled) desiredOpenAdEnabled else false)
            }
        }
        if (changed) {
            for (listener in adsEnabledListeners) {
                runCatching { listener(enabled) }
            }
        }
    }

    /**
     * Registers a listener notified whenever [adsEnabled] changes. Returns an unsubscribe handle.
     */
    public fun addAdsEnabledListener(
        emitCurrent: Boolean = false,
        listener: (Boolean) -> Unit,
    ): () -> Unit {
        adsEnabledListeners.add(listener)
        if (emitCurrent) {
            runCatching { listener(adsEnabledFlag) }
        }
        return { adsEnabledListeners.remove(listener) }
    }

    /** Selects the single ad SDK implementation used by this process. */
    public fun setProvider(provider: AdsProvider): IAds {
        this.provider = provider
        if (!adsEnabledFlag) {
            runCatching { provider.enableOpenAd(false) }
        }
        return this
    }

    /** Clears the installed provider and resets the global ad gate, primarily for tests. */
    public fun reset() {
        this.provider = null
        this.adsEnabledFlag = true
        this.rewardPolicyWhenSuppressed = RewardAdSuppressionPolicy.PASS_THROUGH
        this.desiredOpenAdEnabled = true
        this.adsEnabledListeners.clear()
    }

    public fun preInit(application: Application, config: Config): IAds {
        requireProvider().preInit(application, config)
        return this
    }

    /** Convenience entry matching the legacy API. Prefer separate [preInit]/[ready] calls for consent flows. */
    public fun init(application: Application, config: Config): IAds = preInit(application, config).ready()

    public fun ready(): IAds {
        val current = requireProvider()
        current.ready()
        if (!adsEnabledFlag) {
            runCatching { current.enableOpenAd(false) }
        }
        return this
    }

    public fun isReadyRewardAd(): Boolean {
        if (!adsEnabledFlag && rewardPolicyWhenSuppressed == RewardAdSuppressionPolicy.GRANT_REWARD) {
            return true
        }
        return provider?.isReadyRewardAd() ?: false
    }

    public fun isReadyBannerAd(): Boolean = adsEnabledFlag && (provider?.isReadyBannerAd() ?: false)
    public fun isReadyNativeAd(): Boolean = adsEnabledFlag && (provider?.isReadyNativeAd() ?: false)
    public fun isReadyInterstitialAd(): Boolean = adsEnabledFlag && (provider?.isReadyInterstitialAd() ?: false)
    public fun getBannerAdHeightInPixel(): Int = provider?.getBannerAdHeightInPixel() ?: 0

    public fun showBannerAdIn(
        container: FrameLayout,
        adUnitId: String,
        request: RequestOptions = RequestOptions(),
    ) {
        if (!adsEnabledFlag) {
            hideContainerSafely(container)
            return
        }
        provider?.showBannerAdIn(container, adUnitId, request)
    }

    public fun showBannerAd(container: FrameLayout, alwaysPlaceHolder: Boolean = true): Boolean {
        if (!adsEnabledFlag) {
            hideContainerSafely(container)
            return false
        }
        return provider?.showBannerAd(container, alwaysPlaceHolder) ?: false
    }

    public fun showNativeAd(
        container: FrameLayout,
        nativeAdSize: NativeAdSize,
        alwaysPlaceHolder: Boolean = true,
    ): Boolean {
        if (!adsEnabledFlag) {
            hideContainerSafely(container)
            return false
        }
        return provider?.showNativeAd(container, nativeAdSize, alwaysPlaceHolder) ?: false
    }

    public fun showRewardAd(callback: RewardAdCallback) {
        if (!adsEnabledFlag && rewardPolicyWhenSuppressed == RewardAdSuppressionPolicy.GRANT_REWARD) {
            callback.onWatchCompleted(true)
            return
        }
        val current = provider
        if (current == null) callback.onShowFailed() else current.showRewardAd(callback)
    }

    public fun showInterstitialAd(callback: InterstitialAdCallback) {
        if (!adsEnabledFlag) {
            callback.onShowFailed()
            return
        }
        val current = provider
        if (current == null) callback.onShowFailed() else current.showInterstitialAd(callback)
    }

    public fun doOnInitCompleted(listener: (IAds) -> Unit) {
        provider?.doOnInitCompleted { listener(this) }
    }

    public fun enableOpenAd(enable: Boolean) {
        desiredOpenAdEnabled = enable
        provider?.enableOpenAd(if (adsEnabledFlag) enable else false)
    }

    public fun showOpenAd() {
        if (!adsEnabledFlag) return
        provider?.showOpenAd()
    }

    public fun isWatchingAd(): Boolean = provider?.isWatchingAd() ?: false

    private fun hideContainerSafely(container: FrameLayout) {
        runCatching {
            container.removeAllViews()
            container.visibility = View.GONE
        }
    }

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
