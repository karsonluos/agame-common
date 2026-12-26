package com.robining.games.ads.gromore

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import com.bytedance.sdk.openadsdk.AdSlot
import com.bytedance.sdk.openadsdk.CSJAdError
import com.bytedance.sdk.openadsdk.CSJSplashAd
import com.bytedance.sdk.openadsdk.TTAdConfig
import com.bytedance.sdk.openadsdk.TTAdConstant
import com.bytedance.sdk.openadsdk.TTAdDislike
import com.bytedance.sdk.openadsdk.TTAdNative
import com.bytedance.sdk.openadsdk.TTAdSdk
import com.bytedance.sdk.openadsdk.TTCustomController
import com.bytedance.sdk.openadsdk.TTFeedAd
import com.bytedance.sdk.openadsdk.TTFullScreenVideoAd
import com.bytedance.sdk.openadsdk.TTNativeExpressAd
import com.bytedance.sdk.openadsdk.TTRewardVideoAd
import com.bytedance.sdk.openadsdk.mediation.ad.MediationExpressRenderListener
import com.bytedance.sdk.openadsdk.mediation.init.IMediationPrivacyConfig
import com.bytedance.sdk.openadsdk.mediation.init.MediationPrivacyConfig
import com.robining.games.ads.AdProcessObserver
import com.robining.games.ads.AdsProvider
import com.robining.games.ads.IAds
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 穿山甲融合 SDK（GroMore / CSJ）implementation of [AdsProvider].
 *
 * Follows strict two-stage compliance initialization:
 * - [preInit] stores config and calls `TTAdSdk.init` (which does not collect PII).
 * - [ready] checks `config.isPrivacyAgreed()` and invokes `TTAdSdk.start` only after consent.
 */
object GroMoreAdManager : AdsProvider {
    private const val TAG = "AdsGroMore"
    private const val MAX_RETRY_COUNT = 3
    private const val OPEN_AD_FOREGROUND_DELAY_MILLIS = 300L
    private const val IGNORE_COUNT_PREFS = "gromore_ad_prefs"
    private const val IGNORE_COUNT_KEY = "interstitial_ignore_count"
    private val mainHandler = Handler(Looper.getMainLooper())

    private data class InlineBannerRequest(
        val unitId: String,
        val options: IAds.RequestOptions,
        val token: Long,
    )

    enum class State { IDLE, WAITING_FOR_PRIVACY, INITIALIZING, READY, FAILED }

    data class Config(
        /** 穿山甲 / GroMore 应用 ID（如 5 开头的 7 位数字）。 */
        val appId: String,
        val appName: String? = null,
        /** 默认开启 GroMore 融合聚合能力；仅使用纯穿山甲时可设为 false。 */
        val useMediation: Boolean = true,
        val debug: Boolean = false,
        val supportMultiProcess: Boolean = false,
        val allowShowNotify: Boolean = true,
        val allowPersonalizedAds: Boolean = true,
        /** 可选自定义隐私控制器；为空时默认按 `isPrivacyAgreed()` 动态收紧权限采集。 */
        val customController: TTCustomController? = null,
        val bannerWidthDp: Float? = null,
        val bannerHeightDp: Float = GroMoreAdPolicy.DEFAULT_BANNER_HEIGHT_DP,
        val splashTimeoutMillis: Int = GroMoreAdPolicy.DEFAULT_SPLASH_TIMEOUT_MILLIS,
        val bannerId: String? = null,
        val interstitialId: String? = null,
        val nativeId: String? = null,
        val openId: String? = null,
        val rewardId: String? = null,
        val minIntervalInterstitialAd: Int = 60_000,
        val interstitialWithOpenAd: Boolean = false,
        val interstitialWithRewardAd: Boolean = false,
        val setIntervalOnInit: Boolean = true,
        val interstitialAdIgnoreCount: Int = 0,
        val minIntervalOpenId: Int = 10_000,
        val isValidOpenAdActivity: (Activity) -> Boolean = { true },
        val isPrivacyAgreed: () -> Boolean = { true },
        val testDeviceIds: List<String> = emptyList(),
    )

    private val _initializationState = MutableLiveData(State.IDLE)
    val initializationState: LiveData<State> = _initializationState
    private val _rewardAdState = MutableLiveData(false)
    override val rewardAdState: LiveData<Boolean> = _rewardAdState
    private val initCompletedListeners = mutableListOf<(AdsProvider) -> Unit>()

    @Volatile
    private var preInited = false

    @Volatile
    private var startRequested = false

    @Volatile
    private var sdkInitialized = false
    private val observersRegistered = AtomicBoolean(false)

    @Volatile
    private var initializedAppId: String? = null
    private lateinit var config: Config
    private lateinit var application: Application

    private var bannerAd: TTNativeExpressAd? = null
    private var bannerRenderedView: View? = null
    private var nativeAd: TTFeedAd? = null
    private var nativeRenderedView: View? = null
    private var shownNativeAd: TTFeedAd? = null
    private var interstitialAd: TTFullScreenVideoAd? = null
    private var rewardAd: TTRewardVideoAd? = null
    private var splashAd: CSJSplashAd? = null
    private var splashOverlay: FrameLayout? = null

    private var bannerRetryCount = 0
    private var nativeRetryCount = 0
    private var interstitialRetryCount = 0
    private var rewardRetryCount = 0
    private var openRetryCount = 0
    private var bannerLoading = false
    private var nativeLoading = false
    private var interstitialLoading = false
    private var rewardLoading = false
    private var openLoading = false

    @Volatile
    private var isShowingInterstitial = false

    @Volatile
    private var isShowingReward = false

    @Volatile
    private var isShowingOpen = false

    @Volatile
    private var allowOpenAd = true
    private var lastShowInterstitialAt: Long? = null
    private var lastShowRewardAt: Long? = null
    private var lastShowOpenAt: Long? = null

    private val pendingInlineBanners = WeakHashMap<FrameLayout, InlineBannerRequest>()
    private val loadingInlineBannerTokens = WeakHashMap<FrameLayout, Long>()
    private val inlineBannerAds = WeakHashMap<FrameLayout, TTNativeExpressAd>()
    private var inlineBannerSequence = 0L

    override fun preInit(application: Application, config: IAds.Config): AdsProvider {
        return preInit(
            application,
            Config(
                appId = requireNotNull(config.appId) { "IAds.Config.appId is required by GroMore." },
                bannerId = config.bannerId,
                interstitialId = config.interstitialId,
                nativeId = config.nativeId,
                openId = config.openId,
                rewardId = config.rewardId,
                minIntervalInterstitialAd = config.minIntervalInterstitialAd,
                interstitialWithOpenAd = config.interstitialWithOpenAd,
                interstitialWithRewardAd = config.interstitialWithRewardAd,
                setIntervalOnInit = config.setIntervalOnInit,
                interstitialAdIgnoreCount = config.interstitialAdIgnoreCount,
                minIntervalOpenId = config.minIntervalOpenId,
                isValidOpenAdActivity = config.isValidOpenAdActivity,
                isPrivacyAgreed = config.isPrivacyAgreed,
                testDeviceIds = config.testDeviceIds,
            ),
        )
    }

    fun preInit(application: Application, config: Config): AdsProvider {
        check(config.appId.isNotBlank()) { "GroMore appId must not be blank" }
        AdProcessObserver.attach(application)
        if (preInited) {
            Log.d(TAG, "[Init] preInit skipped: already pre-inited")
            return this
        }
        preInited = true
        this.application = application
        this.config = config
        val ttConfig = buildTTAdConfig(application, config)
        TTAdSdk.init(application, ttConfig)
        Log.d(TAG, "[Init] preInit done | useMediation=${config.useMediation}, banner=${config.bannerId ?: "none"}, native=${config.nativeId ?: "none"}, interstitial=${config.interstitialId ?: "none"}, reward=${config.rewardId ?: "none"}, open=${config.openId ?: "none"}")
        return this
    }

    fun init(application: Application, config: Config): AdsProvider {
        preInit(application, config)
        return ready()
    }

    override fun ready(): AdsProvider {
        if (!preInited) {
            Log.w(TAG, "ready skipped: call preInit() first")
            return this
        }
        if (!config.isPrivacyAgreed()) {
            _initializationState.postValue(State.WAITING_FOR_PRIVACY)
            Log.i(TAG, "privacy not agreed; call GroMoreAdManager.ready() after user consent")
            return this
        }

        synchronized(this) {
            if (startRequested) {
                if (initializedAppId != config.appId) {
                    Log.w(TAG, "already initialized with another app ID; ignoring duplicate start")
                }
                return this
            }
            startRequested = true
            initializedAppId = config.appId
        }

        if (config.setIntervalOnInit) lastShowInterstitialAt = SystemClock.elapsedRealtime()
        if (observersRegistered.compareAndSet(false, true)) {
            AdProcessObserver.addNetworkConnectedListener { onNetworkOrForegroundResume() }
            AdProcessObserver.addUntilActivityResumedListener { activity ->
                val valid = config.isValidOpenAdActivity(activity)
                if (valid && allowOpenAd) scheduleAutomaticOpenAd(activity)
                valid
            }
            AdProcessObserver.addForegroundResumeListener { onNetworkOrForegroundResume() }
        }

        _initializationState.postValue(State.INITIALIZING)
        TTAdSdk.start(object : TTAdSdk.Callback {
            override fun success() {
                onMain {
                    sdkInitialized = true
                    _initializationState.value = State.READY
                    Log.i(TAG, "GroMore SDK started successfully")
                    notifyInitCompleted()
                    loadAll()
                    flushPendingInlineBanners()
                }
            }

            override fun fail(code: Int, msg: String?) {
                onMain {
                    Log.e(TAG, "GroMore SDK start failed | code=$code, msg=$msg")
                    synchronized(this@GroMoreAdManager) {
                        startRequested = false
                        initializedAppId = null
                    }
                    _initializationState.value = State.FAILED
                }
            }
        })
        return this
    }

    override fun isReadyBannerAd(): Boolean {
        val ad = bannerAd ?: return false
        return bannerRenderedView != null && (ad.mediationManager?.isReady != false)
    }

    override fun isReadyNativeAd(): Boolean {
        val ad = nativeAd ?: return false
        return nativeRenderedView != null && (ad.mediationManager?.isReady != false)
    }

    override fun isReadyInterstitialAd(): Boolean {
        val ad = interstitialAd ?: return false
        return ad.mediationManager?.isReady != false
    }

    override fun getBannerAdHeightInPixel(): Int {
        if (!this::application.isInitialized) return 0
        return GroMoreAdPolicy.dpToPx(config.bannerHeightDp, application.resources.displayMetrics.density)
    }

    override fun showBannerAdIn(container: FrameLayout, adUnitId: String, request: IAds.RequestOptions) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            container.post { showBannerAdIn(container, adUnitId, request) }
            return
        }
        if (!preInited || !config.isPrivacyAgreed()) {
            Log.w(TAG, "[BannerInline] request blocked: privacy not agreed")
            return
        }
        val pending = InlineBannerRequest(adUnitId, request, ++inlineBannerSequence)
        // Fast path: reuse warm preloaded banner when same unitId is already rendered and ready.
        if (adUnitId == config.bannerId && isReadyBannerAd()) {
            val cachedAd = bannerAd
            val cachedView = bannerRenderedView
            if (cachedAd != null && cachedView != null) {
                bannerAd = null
                bannerRenderedView = null
                pendingInlineBanners.remove(container)
                loadingInlineBannerTokens.remove(container)
                val activity = (container.context as? Activity) ?: AdProcessObserver.topActivity
                if (activity != null) {
                    runCatching {
                        cachedAd.setDislikeCallback(activity, object : TTAdDislike.DislikeInteractionCallback {
                            override fun onShow() = Unit
                            override fun onSelected(position: Int, value: String?, enforce: Boolean) = onMain {
                                container.removeAllViews()
                                container.visibility = View.GONE
                                inlineBannerAds.remove(container)?.destroy()
                            }
                            override fun onCancel() = Unit
                        })
                    }
                }
                inlineBannerAds.put(container, cachedAd)?.destroy()
                attachView(container, cachedView)
                container.visibility = View.VISIBLE
                Log.d(TAG, "[BannerInline] attached preloaded banner immediately | unitId=$adUnitId")
                loadBanner()
                return
            }
        }
        pendingInlineBanners[container] = pending
        if (!canRequestAds("BannerInline")) return
        loadInlineBanner(container, pending)
    }

    private fun loadInlineBanner(container: FrameLayout, pending: InlineBannerRequest) {
        if (loadingInlineBannerTokens[container] == pending.token) return
        val activity = (container.context as? Activity) ?: AdProcessObserver.topActivity ?: return
        val adNative = createAdNative(activity) ?: return
        loadingInlineBannerTokens[container] = pending.token
        val widthDp = resolveBannerWidthDp(container)
        val slot = AdSlot.Builder()
            .setCodeId(pending.unitId)
            .setExpressViewAcceptedSize(widthDp, config.bannerHeightDp)
            .setAdCount(1)
            .build()
        Log.d(TAG, "[Banner] inline load start | unitId=${pending.unitId}")
        adNative.loadBannerExpressAd(slot, object : TTAdNative.NativeExpressAdListener {
            override fun onError(code: Int, message: String?) = onMain {
                if (pendingInlineBanners[container]?.token != pending.token) return@onMain
                loadingInlineBannerTokens.remove(container)
                Log.w(TAG, "[Banner] inline load failed | code=$code, msg=$message")
            }

            override fun onNativeExpressAdLoad(ads: MutableList<TTNativeExpressAd>?) = onMain {
                if (pendingInlineBanners[container]?.token != pending.token) return@onMain
                loadingInlineBannerTokens.remove(container)
                val ad = ads?.firstOrNull() ?: return@onMain
                pendingInlineBanners.remove(container)
                ad.setDislikeCallback(activity, object : TTAdDislike.DislikeInteractionCallback {
                    override fun onShow() = Unit
                    override fun onSelected(position: Int, value: String?, enforce: Boolean) = onMain {
                        container.removeAllViews()
                        container.visibility = View.GONE
                        inlineBannerAds.remove(container)?.destroy()
                    }
                    override fun onCancel() = Unit
                })
                ad.setExpressInteractionListener(object : TTNativeExpressAd.ExpressAdInteractionListener {
                    override fun onAdClicked(view: View?, type: Int) { Log.d(TAG, "[BannerInline] clicked") }
                    override fun onAdShow(view: View?, type: Int) { Log.d(TAG, "[BannerInline] impression") }
                    override fun onRenderFail(view: View?, msg: String?, code: Int) {
                        Log.w(TAG, "[BannerInline] render failed | code=$code, msg=$msg")
                        ad.destroy()
                    }
                    override fun onRenderSuccess(view: View?, width: Float, height: Float) = onMain {
                        val rendered = view ?: ad.expressAdView ?: return@onMain
                        inlineBannerAds.put(container, ad)?.destroy()
                        attachView(container, rendered)
                        container.visibility = View.VISIBLE
                    }
                })
                ad.render()
            }
        })
    }

    override fun showBannerAd(container: FrameLayout, alwaysPlaceHolder: Boolean): Boolean {
        requireMainThread()
        container.removeAllViews()
        val view = bannerRenderedView
        if (!isReadyBannerAd() || view == null) {
            if (bannerAd != null && bannerAd?.mediationManager?.isReady == false) {
                bannerAd?.destroy()
                bannerAd = null
                bannerRenderedView = null
            }
            loadBanner()
            if (!alwaysPlaceHolder) {
                container.visibility = View.GONE
                return false
            }
            container.visibility = View.VISIBLE
            container.minimumHeight = getBannerAdHeightInPixel()
            return true
        }
        (container.context as? Activity ?: AdProcessObserver.topActivity)?.let { act ->
            bannerAd?.setDislikeCallback(act, object : TTAdDislike.DislikeInteractionCallback {
                override fun onShow() = Unit
                override fun onSelected(position: Int, value: String?, enforce: Boolean) = onMain {
                    container.removeAllViews()
                    container.visibility = View.GONE
                    bannerAd?.destroy()
                    bannerAd = null
                    bannerRenderedView = null
                }
                override fun onCancel() = Unit
            })
        }
        attachView(container, view)
        container.visibility = View.VISIBLE
        return true
    }

    override fun showNativeAd(
        container: FrameLayout,
        nativeAdSize: IAds.NativeAdSize,
        alwaysPlaceHolder: Boolean,
    ): Boolean {
        requireMainThread()
        val ad = nativeAd
        val view = nativeRenderedView
        if (!isReadyNativeAd() || ad == null || view == null) {
            if (ad != null && ad.mediationManager?.isReady == false) {
                ad.destroy()
                nativeAd = null
                nativeRenderedView = null
            }
            container.visibility = if (alwaysPlaceHolder) View.INVISIBLE else View.GONE
            loadNative(nativeAdSize)
            return false
        }
        (container.context as? Activity ?: AdProcessObserver.topActivity)?.let { act ->
            ad.setDislikeCallback(act, object : TTAdDislike.DislikeInteractionCallback {
                override fun onShow() = Unit
                override fun onSelected(position: Int, value: String?, enforce: Boolean) = onMain {
                    container.removeAllViews()
                    container.visibility = View.GONE
                    if (shownNativeAd === ad) shownNativeAd = null
                    ad.destroy()
                }
                override fun onCancel() = Unit
            })
        }
        shownNativeAd?.destroy()
        shownNativeAd = ad
        attachView(container, view)
        container.visibility = View.VISIBLE
        nativeAd = null
        nativeRenderedView = null
        Log.d(TAG, "[Native] shown")
        loadNative(nativeAdSize)
        return true
    }

    override fun showRewardAd(callback: IAds.RewardAdCallback) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { showRewardAd(callback) }
            return
        }
        if (!preInited) {
            Log.d(TAG, "[Reward] show blocked: preInit not called")
            callback.onShowFailed()
            return
        }
        if (isWatchingAd()) {
            Log.d(TAG, "[Reward] show blocked: another full-screen ad is showing")
            callback.onShowFailed()
            return
        }
        val ad = rewardAd
        if (ad == null || ad.mediationManager?.isReady == false) {
            if (ad != null) {
                ad.mediationManager?.destroy()
                rewardAd = null
                _rewardAdState.value = false
            }
            callback.onShowFailed()
            loadRewarded()
            return
        }
        val activity = AdProcessObserver.topActivity ?: run { callback.onShowFailed(); return }
        val gotReward = AtomicBoolean(false)
        ad.setRewardAdInteractionListener(object : TTRewardVideoAd.RewardAdInteractionListener {
            override fun onAdShow() = onMain {
                isShowingReward = true
                Log.d(TAG, "[Reward] showed")
                callback.onShow()
            }

            override fun onAdVideoBarClick() { Log.d(TAG, "[Reward] clicked") }

            override fun onAdClose() = onMain {
                isShowingReward = false
                lastShowRewardAt = SystemClock.elapsedRealtime()
                Log.d(TAG, "[Reward] closed | gotReward=${gotReward.get()}")
                callback.onWatchCompleted(gotReward.get())
                ad.mediationManager?.destroy()
            }

            override fun onVideoComplete() { Log.d(TAG, "[Reward] video complete") }

            override fun onVideoError() = onMain {
                isShowingReward = false
                Log.w(TAG, "[Reward] video error")
                callback.onShowFailed()
                ad.mediationManager?.destroy()
            }

            @Suppress("OVERRIDE_DEPRECATION")
            override fun onRewardVerify(
                rewardVerify: Boolean,
                rewardAmount: Int,
                rewardName: String?,
                errorCode: Int,
                errorMsg: String?,
            ) {
                if (rewardVerify) gotReward.set(true)
            }

            override fun onRewardArrived(isRewardValid: Boolean, rewardType: Int, extraInfo: Bundle?) {
                if (isRewardValid) gotReward.set(true)
            }

            override fun onSkippedVideo() { Log.d(TAG, "[Reward] skipped") }
        })
        rewardAd = null
        _rewardAdState.value = false
        runCatching { ad.showRewardVideoAd(activity) }.onFailure {
            Log.e(TAG, "[Reward] showRewardVideoAd failed", it)
            isShowingReward = false
            ad.mediationManager?.destroy()
            callback.onShowFailed()
        }
        loadRewarded()
    }

    override fun showInterstitialAd(callback: IAds.InterstitialAdCallback) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { showInterstitialAd(callback) }
            return
        }
        if (!preInited) {
            Log.d(TAG, "[Interstitial] show blocked: preInit not called")
            callback.onShowFailed()
            return
        }
        if (isWatchingAd()) {
            Log.d(TAG, "[Interstitial] show blocked: another full-screen ad is showing")
            callback.onShowFailed()
            return
        }
        if (shouldSkipInterstitial()) {
            callback.onWatchCompleted()
            return
        }
        val ad = interstitialAd
        if (ad == null || ad.mediationManager?.isReady == false) {
            if (ad != null) {
                ad.mediationManager?.destroy()
                interstitialAd = null
            }
            callback.onShowFailed()
            loadInterstitial()
            return
        }
        val activity = AdProcessObserver.topActivity ?: run { callback.onShowFailed(); return }
        ad.setFullScreenVideoAdInteractionListener(object : TTFullScreenVideoAd.FullScreenVideoAdInteractionListener {
            override fun onAdShow() = onMain {
                isShowingInterstitial = true
                Log.d(TAG, "[Interstitial] showed")
                callback.onShow()
            }

            override fun onAdVideoBarClick() { Log.d(TAG, "[Interstitial] clicked") }

            override fun onAdClose() = onMain {
                isShowingInterstitial = false
                lastShowInterstitialAt = SystemClock.elapsedRealtime()
                Log.d(TAG, "[Interstitial] closed")
                callback.onWatchCompleted()
                ad.mediationManager?.destroy()
            }

            override fun onVideoComplete() { Log.d(TAG, "[Interstitial] video complete") }
            override fun onSkippedVideo() { Log.d(TAG, "[Interstitial] skipped") }
        })
        interstitialAd = null
        runCatching { ad.showFullScreenVideoAd(activity) }.onFailure {
            Log.e(TAG, "[Interstitial] showFullScreenVideoAd failed", it)
            isShowingInterstitial = false
            ad.mediationManager?.destroy()
            callback.onShowFailed()
        }
        loadInterstitial()
    }

    override fun doOnInitCompleted(listener: (AdsProvider) -> Unit) {
        if (sdkInitialized) {
            mainHandler.post { listener(this) }
        } else {
            onMain {
                if (sdkInitialized) listener(this) else initCompletedListeners += listener
            }
        }
    }

    override fun enableOpenAd(enable: Boolean) {
        allowOpenAd = enable
        Log.d(TAG, "[Open] enabled=$enable")
    }

    override fun showOpenAd() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { showOpenAd() }
            return
        }
        if (!canRequestAds("Open")) return
        if (isWatchingAd()) {
            Log.d(TAG, "[Open] show blocked: another full-screen ad is showing")
            return
        }
        val now = SystemClock.elapsedRealtime()
        if (GroMoreAdPolicy.shouldSkipOpenAdByInterval(now, config.minIntervalOpenId, lastShowInterstitialAt, lastShowRewardAt, lastShowOpenAt)) {
            Log.d(TAG, "[Open] show skipped by interval")
            return
        }
        val ad = splashAd
        if (ad == null || ad.mediationManager?.isReady == false) {
            if (ad != null) {
                ad.mediationManager?.destroy()
                splashAd = null
            }
            Log.d(TAG, "[Open] show skipped: ad not ready")
            loadOpen()
            return
        }
        val activity = AdProcessObserver.topActivity
        if (activity == null || !isForegroundActivity(activity)) {
            Log.d(TAG, "[Open] show skipped: no foreground activity")
            return
        }
        val contentRoot = activity.findViewById<ViewGroup>(android.R.id.content) ?: return
        removeSplashOverlay()
        val overlay = FrameLayout(activity).apply {
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        contentRoot.addView(overlay)
        splashOverlay = overlay
        splashAd = null
        ad.setSplashAdListener(object : CSJSplashAd.SplashAdListener {
            override fun onSplashAdShow(shownAd: CSJSplashAd?) = onMain {
                isShowingOpen = true
                Log.d(TAG, "[Open] showed")
            }

            override fun onSplashAdClick(clickedAd: CSJSplashAd?) { Log.d(TAG, "[Open] clicked") }

            override fun onSplashAdClose(closedAd: CSJSplashAd?, closeType: Int) = onMain {
                isShowingOpen = false
                lastShowOpenAt = SystemClock.elapsedRealtime()
                removeSplashOverlay()
                ad.mediationManager?.destroy()
                Log.d(TAG, "[Open] closed | closeType=$closeType")
            }
        })
        runCatching { ad.showSplashView(overlay) }.onFailure {
            Log.e(TAG, "[Open] showSplashView failed", it)
            isShowingOpen = false
            removeSplashOverlay()
            ad.mediationManager?.destroy()
        }
        loadOpen()
    }

    override fun isWatchingAd(): Boolean = isShowingInterstitial || isShowingReward || isShowingOpen

    private fun loadAll() {
        loadBanner()
        loadNative(IAds.NativeAdSize.Medium)
        loadInterstitial()
        loadRewarded()
        loadOpen()
    }

    private fun onNetworkOrForegroundResume() = onMain {
        if (initializationState.value != State.READY) return@onMain
        bannerRetryCount = 0
        nativeRetryCount = 0
        interstitialRetryCount = 0
        rewardRetryCount = 0
        openRetryCount = 0
        loadAll()
        flushPendingInlineBanners()
    }

    private fun flushPendingInlineBanners() {
        pendingInlineBanners.toMap().forEach { (container, request) ->
            if (container.isAttachedToWindow) loadInlineBanner(container, request)
        }
    }

    private fun loadBanner() {
        if (initializationState.value != State.READY) return
        if (bannerAd != null || bannerLoading || bannerRetryCount >= MAX_RETRY_COUNT) return
        val id = config.bannerId ?: return
        val activity = AdProcessObserver.topActivity ?: return
        val adNative = createAdNative(activity) ?: return
        bannerLoading = true
        val slot = AdSlot.Builder()
            .setCodeId(id)
            .setExpressViewAcceptedSize(resolveBannerWidthDp(null), config.bannerHeightDp)
            .setAdCount(1)
            .build()
        adNative.loadBannerExpressAd(slot, object : TTAdNative.NativeExpressAdListener {
            override fun onError(code: Int, message: String?) = onMain {
                bannerLoading = false
                bannerRetryCount++
                Log.w(TAG, "[Banner] load failed | code=$code, msg=$message, retry=$bannerRetryCount/$MAX_RETRY_COUNT")
            }

            override fun onNativeExpressAdLoad(ads: MutableList<TTNativeExpressAd>?) = onMain {
                val ad = ads?.firstOrNull()
                if (ad == null) {
                    bannerLoading = false
                    bannerRetryCount++
                    return@onMain
                }
                ad.setExpressInteractionListener(object : TTNativeExpressAd.ExpressAdInteractionListener {
                    override fun onAdClicked(view: View?, type: Int) { Log.d(TAG, "[Banner] clicked") }
                    override fun onAdShow(view: View?, type: Int) { Log.d(TAG, "[Banner] impression") }
                    override fun onRenderFail(view: View?, msg: String?, code: Int) = onMain {
                        bannerLoading = false
                        bannerRetryCount++
                        ad.destroy()
                        Log.w(TAG, "[Banner] render failed | code=$code, msg=$msg")
                    }
                    override fun onRenderSuccess(view: View?, width: Float, height: Float) = onMain {
                        bannerLoading = false
                        bannerRetryCount = 0
                        bannerAd?.destroy()
                        bannerAd = ad
                        bannerRenderedView = view ?: ad.expressAdView
                        Log.d(TAG, "[Banner] ready")
                    }
                })
                ad.render()
            }
        })
    }

    /**
     * Uses GroMore unified `loadFeedAd` (TTFeedAd) with template rendering (`setExpressViewAcceptedSize`),
     * which is required for GroMore mediation feed slots (codeId starting with `1`).
     */
    private fun loadNative(size: IAds.NativeAdSize) {
        if (initializationState.value != State.READY) return
        if (nativeAd != null || nativeLoading || nativeRetryCount >= MAX_RETRY_COUNT) return
        val id = config.nativeId ?: return
        val activity = AdProcessObserver.topActivity ?: return
        val adNative = createAdNative(activity) ?: return
        nativeLoading = true
        val heightDp = if (size == IAds.NativeAdSize.Medium) {
            GroMoreAdPolicy.DEFAULT_NATIVE_MEDIUM_HEIGHT_DP
        } else {
            GroMoreAdPolicy.DEFAULT_NATIVE_SMALL_HEIGHT_DP
        }
        val slot = AdSlot.Builder()
            .setCodeId(id)
            .setExpressViewAcceptedSize(resolveBannerWidthDp(null), heightDp)
            .setAdCount(1)
            .build()
        adNative.loadFeedAd(slot, object : TTAdNative.FeedAdListener {
            override fun onError(code: Int, message: String?) = onMain {
                nativeLoading = false
                nativeRetryCount++
                Log.w(TAG, "[Native] load failed | code=$code, msg=$message, retry=$nativeRetryCount/$MAX_RETRY_COUNT")
            }

            override fun onFeedAdLoad(ads: MutableList<TTFeedAd>?) = onMain {
                val ad = ads?.firstOrNull()
                if (ad == null) {
                    nativeLoading = false
                    nativeRetryCount++
                    return@onMain
                }
                if (ad.mediationManager?.isExpress == false) {
                    nativeLoading = false
                    nativeRetryCount++
                    ad.destroy()
                    Log.w(TAG, "[Native] slot returned non-express feed ad; configure template rendering in GroMore console")
                    return@onMain
                }
                ad.setExpressRenderListener(object : MediationExpressRenderListener {
                    override fun onRenderSuccess(view: View?, width: Float, height: Float, isExpress: Boolean) = onMain {
                        val rendered = view ?: ad.adView
                        if (rendered == null) {
                            nativeLoading = false
                            nativeRetryCount++
                            ad.destroy()
                            Log.w(TAG, "[Native] render succeeded with null view")
                            return@onMain
                        }
                        nativeLoading = false
                        nativeRetryCount = 0
                        nativeAd?.destroy()
                        nativeAd = ad
                        nativeRenderedView = rendered
                        Log.d(TAG, "[Native] ready | express=$isExpress")
                    }

                    override fun onRenderFail(view: View?, msg: String?, code: Int) = onMain {
                        nativeLoading = false
                        nativeRetryCount++
                        ad.destroy()
                        Log.w(TAG, "[Native] render failed | code=$code, msg=$msg")
                    }

                    override fun onAdClick() { Log.d(TAG, "[Native] clicked") }
                    override fun onAdShow() { Log.d(TAG, "[Native] impression") }
                })
                ad.render()
            }
        })
    }

    private fun loadInterstitial() {
        if (initializationState.value != State.READY) return
        if (interstitialAd != null || interstitialLoading || interstitialRetryCount >= MAX_RETRY_COUNT) return
        val id = config.interstitialId ?: return
        val activity = AdProcessObserver.topActivity ?: return
        val adNative = createAdNative(activity) ?: return
        interstitialLoading = true
        val slot = AdSlot.Builder()
            .setCodeId(id)
            .setOrientation(TTAdConstant.ORIENTATION_VERTICAL)
            .build()
        adNative.loadFullScreenVideoAd(slot, object : TTAdNative.FullScreenVideoAdListener {
            override fun onError(code: Int, message: String?) = onMain {
                interstitialLoading = false
                interstitialRetryCount++
                Log.w(TAG, "[Interstitial] load failed | code=$code, msg=$message, retry=$interstitialRetryCount/$MAX_RETRY_COUNT")
            }

            override fun onFullScreenVideoAdLoad(ad: TTFullScreenVideoAd?) = onMain {
                interstitialLoading = false
                interstitialRetryCount = 0
                interstitialAd = ad
                Log.d(TAG, "[Interstitial] loaded")
            }

            @Suppress("OVERRIDE_DEPRECATION")
            override fun onFullScreenVideoCached() {}
            override fun onFullScreenVideoCached(ad: TTFullScreenVideoAd?) = onMain {
                if (ad != null) interstitialAd = ad
            }
        })
    }

    private fun loadRewarded() {
        if (initializationState.value != State.READY) return
        if (rewardAd != null || rewardLoading || rewardRetryCount >= MAX_RETRY_COUNT) return
        val id = config.rewardId ?: return
        val activity = AdProcessObserver.topActivity ?: return
        val adNative = createAdNative(activity) ?: return
        rewardLoading = true
        val slot = AdSlot.Builder()
            .setCodeId(id)
            .setOrientation(TTAdConstant.ORIENTATION_VERTICAL)
            .build()
        adNative.loadRewardVideoAd(slot, object : TTAdNative.RewardVideoAdListener {
            override fun onError(code: Int, message: String?) = onMain {
                rewardLoading = false
                rewardRetryCount++
                _rewardAdState.value = false
                Log.w(TAG, "[Reward] load failed | code=$code, msg=$message, retry=$rewardRetryCount/$MAX_RETRY_COUNT")
            }

            override fun onRewardVideoAdLoad(ad: TTRewardVideoAd?) = onMain {
                rewardLoading = false
                rewardRetryCount = 0
                rewardAd = ad
                _rewardAdState.value = ad != null && ad.mediationManager?.isReady != false
                Log.d(TAG, "[Reward] loaded")
            }

            @Suppress("OVERRIDE_DEPRECATION")
            override fun onRewardVideoCached() {}
            override fun onRewardVideoCached(ad: TTRewardVideoAd?) = onMain {
                if (ad != null) {
                    rewardAd = ad
                    _rewardAdState.value = ad.mediationManager?.isReady != false
                }
            }
        })
    }

    private fun loadOpen() {
        if (initializationState.value != State.READY) return
        if (splashAd != null || openLoading || openRetryCount >= MAX_RETRY_COUNT) return
        val id = config.openId ?: return
        val activity = AdProcessObserver.topActivity ?: return
        val adNative = createAdNative(activity) ?: return
        openLoading = true
        val dm = activity.resources.displayMetrics
        val slot = AdSlot.Builder()
            .setCodeId(id)
            .setImageAcceptedSize(dm.widthPixels, dm.heightPixels)
            .setExpressViewAcceptedSize(dm.widthPixels / dm.density, dm.heightPixels / dm.density)
            .build()
        adNative.loadSplashAd(slot, object : TTAdNative.CSJSplashAdListener {
            override fun onSplashLoadSuccess(ad: CSJSplashAd?) {}
            override fun onSplashLoadFail(error: CSJAdError?) = onMain {
                openLoading = false
                openRetryCount++
                Log.w(TAG, "[Open] load failed | code=${error?.code}, msg=${error?.msg}, retry=$openRetryCount/$MAX_RETRY_COUNT")
            }

            override fun onSplashRenderSuccess(ad: CSJSplashAd?) = onMain {
                openLoading = false
                openRetryCount = 0
                splashAd?.mediationManager?.destroy()
                splashAd = ad
                Log.d(TAG, "[Open] ready")
            }

            override fun onSplashRenderFail(ad: CSJSplashAd?, error: CSJAdError?) = onMain {
                openLoading = false
                openRetryCount++
                Log.w(TAG, "[Open] render failed | code=${error?.code}, msg=${error?.msg}")
            }
        }, config.splashTimeoutMillis)
    }

    private fun buildTTAdConfig(application: Application, config: Config): TTAdConfig {
        val appName = config.appName?.takeIf { it.isNotBlank() }
            ?: runCatching { application.applicationInfo.loadLabel(application.packageManager).toString() }
                .getOrDefault(application.packageName)
        val controller = config.customController ?: defaultPrivacyController(config)
        return TTAdConfig.Builder()
            .appId(config.appId)
            .appName(appName)
            .useMediation(config.useMediation)
            .debug(config.debug)
            .supportMultiProcess(config.supportMultiProcess)
            .allowShowNotify(config.allowShowNotify)
            .customController(controller)
            .build()
    }

    private fun defaultPrivacyController(config: Config): TTCustomController = object : TTCustomController() {
        override fun isCanUseLocation(): Boolean = false
        override fun alist(): Boolean = false
        override fun isCanUsePhoneState(): Boolean = false
        override fun isCanUseWifiState(): Boolean = config.isPrivacyAgreed()
        override fun isCanUseWriteExternal(): Boolean = false
        override fun isCanUseAndroidId(): Boolean = false
        override fun isCanUsePermissionRecordAudio(): Boolean = false
        override fun getMediationPrivacyConfig(): IMediationPrivacyConfig = object : MediationPrivacyConfig() {
            override fun isCanUseOaid(): Boolean = config.isPrivacyAgreed()
            override fun isLimitPersonalAds(): Boolean = !config.allowPersonalizedAds || !config.isPrivacyAgreed()
            override fun isProgrammaticRecommend(): Boolean = config.allowPersonalizedAds && config.isPrivacyAgreed()
        }
    }

    private fun createAdNative(activity: Activity): TTAdNative? = runCatching {
        TTAdSdk.getAdManager()?.createAdNative(activity)
    }.onFailure { Log.e(TAG, "createAdNative failed", it) }.getOrNull()

    private fun resolveBannerWidthDp(container: FrameLayout?): Float {
        val dm = (container?.context ?: application).resources.displayMetrics
        return GroMoreAdPolicy.resolveBannerWidthDp(container?.width ?: 0, dm.widthPixels, dm.density, config.bannerWidthDp)
    }

    private fun attachView(container: FrameLayout, view: View) {
        container.removeAllViews()
        (view.parent as? ViewGroup)?.removeView(view)
        container.addView(
            view,
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT),
        )
    }

    private fun removeSplashOverlay() {
        val overlay = splashOverlay ?: return
        (overlay.parent as? ViewGroup)?.removeView(overlay)
        splashOverlay = null
    }

    private fun scheduleAutomaticOpenAd(activity: Activity) {
        mainHandler.postDelayed({
            if (AdProcessObserver.topActivity !== activity || !allowOpenAd || !isForegroundActivity(activity)) return@postDelayed
            showOpenAd()
        }, OPEN_AD_FOREGROUND_DELAY_MILLIS)
    }

    private fun isForegroundActivity(activity: Activity): Boolean =
        !activity.isFinishing && !activity.isDestroyed && activity.hasWindowFocus()

    private fun notifyInitCompleted() = onMain {
        val snapshot = initCompletedListeners.toList()
        initCompletedListeners.clear()
        snapshot.forEach { it(this) }
    }

    private fun canRequestAds(format: String): Boolean {
        if (!preInited || !config.isPrivacyAgreed()) {
            Log.w(TAG, "[$format] request blocked: privacy not agreed")
            return false
        }
        if (initializationState.value != State.READY) {
            Log.d(TAG, "[$format] request blocked: SDK not ready | state=${initializationState.value}")
            return false
        }
        return true
    }

    private fun shouldSkipInterstitial(): Boolean {
        val now = SystemClock.elapsedRealtime()
        if (GroMoreAdPolicy.shouldSkipInterstitialByInterval(
                nowMs = now,
                minIntervalMs = config.minIntervalInterstitialAd,
                lastInterstitialAt = lastShowInterstitialAt,
                lastOpenAt = lastShowOpenAt,
                lastRewardAt = lastShowRewardAt,
                includeOpenAd = config.interstitialWithOpenAd,
                includeRewardAd = config.interstitialWithRewardAd,
            )
        ) {
            Log.d(TAG, "[Interstitial] skipped by interval | min=${config.minIntervalInterstitialAd}ms")
            return true
        }
        if (config.interstitialAdIgnoreCount > 0) {
            val prefs = application.getSharedPreferences(IGNORE_COUNT_PREFS, Context.MODE_PRIVATE)
            val ignored = prefs.getInt(IGNORE_COUNT_KEY, 0)
            if (ignored < config.interstitialAdIgnoreCount) {
                prefs.edit().putInt(IGNORE_COUNT_KEY, ignored + 1).apply()
                Log.d(TAG, "[Interstitial] skipped by ignore count | ${ignored + 1}/${config.interstitialAdIgnoreCount}")
                return true
            }
        }
        return false
    }

    private fun onMain(block: () -> Unit) {
        if (Looper.myLooper() == Looper.getMainLooper()) block() else mainHandler.post(block)
    }

    private fun requireMainThread() {
        check(Looper.myLooper() == Looper.getMainLooper()) { "IAds show APIs must be called on the main thread." }
    }
}
