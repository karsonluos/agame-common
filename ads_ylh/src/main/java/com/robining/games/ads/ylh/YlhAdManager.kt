package com.robining.games.ads.ylh

import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import com.qq.e.ads.banner2.UnifiedBannerADListener
import com.qq.e.ads.banner2.UnifiedBannerView
import com.qq.e.ads.interstitial2.UnifiedInterstitialAD
import com.qq.e.ads.interstitial2.UnifiedInterstitialADListener
import com.qq.e.ads.nativ.ADSize
import com.qq.e.ads.nativ.NativeExpressAD
import com.qq.e.ads.nativ.NativeExpressADView
import com.qq.e.ads.rewardvideo.RewardVideoAD
import com.qq.e.ads.rewardvideo.RewardVideoADListener
import com.qq.e.ads.splash.SplashAD
import com.qq.e.ads.splash.SplashADListener
import com.qq.e.comm.managers.GDTAdSdk
import com.qq.e.comm.managers.setting.GlobalSetting
import com.qq.e.comm.util.AdError
import com.robining.games.ads.AdProcessObserver
import com.robining.games.ads.AdsProvider
import com.robining.games.ads.IAds
import java.util.WeakHashMap
import java.util.concurrent.atomic.AtomicBoolean

/**
 * 优量汇（腾讯营销联盟 / GDT）implementation of [AdsProvider].
 *
 * Follows strict two-stage compliance initialization (YLH 4.560.1430+):
 * - [preInit] applies conservative privacy defaults and calls `GDTAdSdk.initWithoutStart`.
 * - [ready] checks `config.isPrivacyAgreed()`, updates `GlobalSetting`, and invokes `GDTAdSdk.start`.
 */
object YlhAdManager : AdsProvider {
    private const val TAG = "AdsYlh"
    private const val MAX_RETRY_COUNT = 3
    private const val OPEN_AD_FOREGROUND_DELAY_MILLIS = 300L
    private const val IGNORE_COUNT_PREFS = "ylh_ad_prefs"
    private const val IGNORE_COUNT_KEY = "interstitial_ignore_count"
    private val mainHandler = Handler(Looper.getMainLooper())

    private data class InlineBannerRequest(
        val unitId: String,
        val options: IAds.RequestOptions,
        val token: Long,
    )

    enum class State { IDLE, WAITING_FOR_PRIVACY, INITIALIZING, READY, FAILED }

    data class Config(
        /** 优量汇媒体 ID（AppID）。 */
        val appId: String,
        val allowPersonalizedAds: Boolean = true,
        /** 默认保守关闭设备标识采集；仅在宿主隐私政策允许并获同意时可按需开启。 */
        val agreeReadDeviceId: Boolean = false,
        val agreeReadAndroidId: Boolean = false,
        val enableCollectAppInstallStatus: Boolean = false,
        val bannerRefreshSeconds: Int = YlhAdPolicy.DEFAULT_BANNER_REFRESH_SECONDS,
        val splashFetchDelayMillis: Int = YlhAdPolicy.DEFAULT_SPLASH_FETCH_DELAY_MILLIS,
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

    private var bannerView: UnifiedBannerView? = null
    private var bannerReady = false
    private var nativeAdView: NativeExpressADView? = null
    private var shownNativeAdView: NativeExpressADView? = null
    private var interstitialAd: UnifiedInterstitialAD? = null
    private var shownInterstitialAd: UnifiedInterstitialAD? = null
    private var interstitialReady = false
    private var rewardAd: RewardVideoAD? = null
    private var rewardReady = false
    private var splashAd: SplashAD? = null
    private var splashReady = false
    private var splashExpireTimestamp: Long = 0L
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

    private var activeInterstitialCallback: IAds.InterstitialAdCallback? = null
    private var activeRewardCallback: IAds.RewardAdCallback? = null
    private val activeRewardEarned = AtomicBoolean(false)

    private val pendingInlineBanners = WeakHashMap<FrameLayout, InlineBannerRequest>()
    private val loadingInlineBannerTokens = WeakHashMap<FrameLayout, Long>()
    private val inlineBannerViews = WeakHashMap<FrameLayout, UnifiedBannerView>()
    private var inlineBannerSequence = 0L

    override fun preInit(application: Application, config: IAds.Config): AdsProvider {
        return preInit(
            application,
            Config(
                appId = requireNotNull(config.appId) { "IAds.Config.appId is required by YLH." },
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
        check(config.appId.isNotBlank()) { "YLH appId must not be blank" }
        AdProcessObserver.attach(application)
        if (preInited) {
            Log.d(TAG, "[Init] preInit skipped: already pre-inited")
            return this
        }
        preInited = true
        this.application = application
        this.config = config
        applyPrivacySettings(privacyAgreed = false)
        GDTAdSdk.initWithoutStart(application, config.appId)
        Log.d(TAG, "[Init] preInit done | banner=${config.bannerId ?: "none"}, native=${config.nativeId ?: "none"}, interstitial=${config.interstitialId ?: "none"}, reward=${config.rewardId ?: "none"}, open=${config.openId ?: "none"}")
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
            Log.i(TAG, "privacy not agreed; call YlhAdManager.ready() after user consent")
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

        applyPrivacySettings(privacyAgreed = true)
        _initializationState.postValue(State.INITIALIZING)
        GDTAdSdk.start(object : GDTAdSdk.OnStartListener {
            override fun onStartSuccess() {
                onMain {
                    sdkInitialized = true
                    _initializationState.value = State.READY
                    Log.i(TAG, "YLH SDK started successfully")
                    notifyInitCompleted()
                    loadAll()
                }
            }

            override fun onStartFailed(e: Exception?) {
                onMain {
                    Log.e(TAG, "YLH SDK start failed", e)
                    synchronized(this@YlhAdManager) {
                        startRequested = false
                        initializedAppId = null
                    }
                    _initializationState.value = State.FAILED
                }
            }
        })
        return this
    }

    override fun isReadyBannerAd(): Boolean = bannerReady && bannerView?.isValid == true

    override fun isReadyNativeAd(): Boolean = nativeAdView?.isValid == true

    override fun isReadyInterstitialAd(): Boolean = interstitialReady && interstitialAd?.isValid == true

    override fun getBannerAdHeightInPixel(): Int {
        if (!this::application.isInitialized) return 0
        val widthPx = application.resources.displayMetrics.widthPixels
        return YlhAdPolicy.bannerHeightPx(widthPx)
    }

    override fun showBannerAdIn(container: FrameLayout, adUnitId: String, request: IAds.RequestOptions) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            container.post { showBannerAdIn(container, adUnitId, request) }
            return
        }
        if (!canRequestAds("BannerInline")) return
        val pending = InlineBannerRequest(adUnitId, request, ++inlineBannerSequence)
        pendingInlineBanners[container] = pending
        loadInlineBanner(container, pending)
    }

    private fun loadInlineBanner(container: FrameLayout, pending: InlineBannerRequest) {
        if (loadingInlineBannerTokens[container] == pending.token) return
        val activity = (container.context as? Activity) ?: AdProcessObserver.topActivity ?: return
        loadingInlineBannerTokens[container] = pending.token
        val view = UnifiedBannerView(activity, pending.unitId, object : UnifiedBannerADListener {
            override fun onNoAD(adError: AdError?) = onMain {
                if (pendingInlineBanners[container]?.token != pending.token) return@onMain
                loadingInlineBannerTokens.remove(container)
                Log.w(TAG, "[BannerInline] failed | code=${adError?.errorCode}, msg=${adError?.errorMsg}")
            }

            override fun onADReceive() = onMain {
                if (pendingInlineBanners[container]?.token != pending.token) return@onMain
                loadingInlineBannerTokens.remove(container)
                pendingInlineBanners.remove(container)
                container.visibility = View.VISIBLE
            }

            override fun onADExposure() { Log.d(TAG, "[BannerInline] exposure") }
            override fun onADClosed() = onMain {
                container.removeAllViews()
                container.visibility = View.GONE
                inlineBannerViews.remove(container)?.destroy()
            }
            override fun onADClicked() { Log.d(TAG, "[BannerInline] clicked") }
            override fun onADLeftApplication() {}
        })
        view.setRefresh(config.bannerRefreshSeconds)
        inlineBannerViews.put(container, view)?.destroy()
        val widthPx = container.width.takeIf { it > 0 } ?: activity.resources.displayMetrics.widthPixels
        container.removeAllViews()
        container.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, YlhAdPolicy.bannerHeightPx(widthPx)))
        view.loadAD()
    }

    override fun showBannerAd(container: FrameLayout, alwaysPlaceHolder: Boolean): Boolean {
        requireMainThread()
        container.removeAllViews()
        val view = bannerView
        if (!isReadyBannerAd() || view == null) {
            if (view != null && !view.isValid) {
                bannerReady = false
                view.destroy()
                bannerView = null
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
        (view.parent as? ViewGroup)?.removeView(view)
        val widthPx = container.width.takeIf { it > 0 } ?: container.resources.displayMetrics.widthPixels
        container.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, YlhAdPolicy.bannerHeightPx(widthPx)))
        container.visibility = View.VISIBLE
        return true
    }

    override fun showNativeAd(
        container: FrameLayout,
        nativeAdSize: IAds.NativeAdSize,
        alwaysPlaceHolder: Boolean,
    ): Boolean {
        requireMainThread()
        val view = nativeAdView
        if (view == null || !view.isValid) {
            if (view != null) {
                view.destroy()
                nativeAdView = null
            }
            container.visibility = if (alwaysPlaceHolder) View.INVISIBLE else View.GONE
            loadNative()
            return false
        }
        shownNativeAdView?.destroy()
        shownNativeAdView = view
        container.removeAllViews()
        (view.parent as? ViewGroup)?.removeView(view)
        container.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        container.visibility = View.VISIBLE
        nativeAdView = null
        Log.d(TAG, "[Native] shown")
        loadNative()
        return true
    }

    override fun showRewardAd(callback: IAds.RewardAdCallback) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { showRewardAd(callback) }
            return
        }
        if (!preInited) {
            callback.onShowFailed()
            return
        }
        if (isWatchingAd()) {
            callback.onShowFailed()
            return
        }
        val ad = rewardAd
        if (!rewardReady || ad == null || ad.hasShown() || !ad.isValid) {
            if (ad != null && !ad.isValid) {
                rewardReady = false
                rewardAd = null
                _rewardAdState.value = false
            }
            callback.onShowFailed()
            loadRewarded()
            return
        }
        val activity = AdProcessObserver.topActivity ?: run { callback.onShowFailed(); return }
        activeRewardCallback = callback
        activeRewardEarned.set(false)
        rewardReady = false
        rewardAd = null
        _rewardAdState.value = false
        runCatching { ad.showAD(activity) }.onFailure {
            Log.e(TAG, "[Reward] showAD failed", it)
            isShowingReward = false
            activeRewardCallback = null
            callback.onShowFailed()
            loadRewarded()
        }
    }

    override fun showInterstitialAd(callback: IAds.InterstitialAdCallback) {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { showInterstitialAd(callback) }
            return
        }
        if (!preInited) {
            callback.onShowFailed()
            return
        }
        if (isWatchingAd()) {
            callback.onShowFailed()
            return
        }
        if (shouldSkipInterstitial()) {
            callback.onWatchCompleted()
            return
        }
        val ad = interstitialAd
        if (!interstitialReady || ad == null || !ad.isValid) {
            if (ad != null && !ad.isValid) {
                ad.destroy()
                interstitialReady = false
                interstitialAd = null
            }
            callback.onShowFailed()
            loadInterstitial()
            return
        }
        val activity = AdProcessObserver.topActivity ?: run { callback.onShowFailed(); return }
        activeInterstitialCallback = callback
        interstitialReady = false
        interstitialAd = null
        shownInterstitialAd?.destroy()
        shownInterstitialAd = ad
        runCatching { ad.show(activity) }.onFailure {
            Log.e(TAG, "[Interstitial] show failed", it)
            isShowingInterstitial = false
            activeInterstitialCallback = null
            shownInterstitialAd = null
            ad.destroy()
            callback.onShowFailed()
            loadInterstitial()
        }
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
        if (isWatchingAd()) return
        val now = SystemClock.elapsedRealtime()
        if (YlhAdPolicy.shouldSkipOpenAdByInterval(now, config.minIntervalOpenId, lastShowInterstitialAt, lastShowRewardAt, lastShowOpenAt)) {
            return
        }
        val ad = splashAd
        if (!splashReady || ad == null || !ad.isValid || YlhAdPolicy.isExpired(now, splashExpireTimestamp)) {
            if (splashAd != null) {
                splashReady = false
                splashAd = null
                splashExpireTimestamp = 0L
            }
            loadOpen()
            return
        }
        val activity = AdProcessObserver.topActivity
        if (activity == null || !isForegroundActivity(activity)) return
        val contentRoot = activity.findViewById<ViewGroup>(android.R.id.content) ?: return
        removeSplashOverlay()
        val overlay = FrameLayout(activity).apply {
            layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        }
        contentRoot.addView(overlay)
        splashOverlay = overlay
        splashReady = false
        splashAd = null
        splashExpireTimestamp = 0L
        runCatching { ad.showFullScreenAd(overlay) }.onFailure {
            Log.e(TAG, "[Open] showFullScreenAd failed", it)
            isShowingOpen = false
            removeSplashOverlay()
            loadOpen()
        }
    }

    override fun isWatchingAd(): Boolean = isShowingInterstitial || isShowingReward || isShowingOpen

    private fun loadAll() {
        loadBanner()
        loadNative()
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
        pendingInlineBanners.toMap().forEach { (container, request) ->
            if (container.isAttachedToWindow) loadInlineBanner(container, request)
        }
    }

    private fun loadBanner() {
        if (initializationState.value != State.READY) return
        if (isReadyBannerAd() || bannerLoading || bannerRetryCount >= MAX_RETRY_COUNT) return
        val id = config.bannerId ?: return
        val activity = AdProcessObserver.topActivity ?: return
        bannerLoading = true
        bannerReady = false
        bannerView?.destroy()
        lateinit var view: UnifiedBannerView
        view = UnifiedBannerView(activity, id, object : UnifiedBannerADListener {
            override fun onNoAD(adError: AdError?) = onMain {
                bannerLoading = false
                bannerReady = false
                bannerRetryCount++
                Log.w(TAG, "[Banner] failed | code=${adError?.errorCode}, msg=${adError?.errorMsg}, retry=$bannerRetryCount/$MAX_RETRY_COUNT")
            }

            override fun onADReceive() = onMain {
                bannerLoading = false
                bannerRetryCount = 0
                bannerReady = true
                Log.d(TAG, "[Banner] ready")
            }

            override fun onADExposure() { Log.d(TAG, "[Banner] exposure") }
            override fun onADClosed() = onMain {
                bannerReady = false
                val parent = view.parent as? ViewGroup
                parent?.removeView(view)
                if (parent?.childCount == 0) parent.visibility = View.GONE
                if (bannerView === view) bannerView = null
                view.destroy()
            }
            override fun onADClicked() { Log.d(TAG, "[Banner] clicked") }
            override fun onADLeftApplication() {}
        })
        view.setRefresh(config.bannerRefreshSeconds)
        bannerView = view
        view.loadAD()
    }

    private fun loadNative() {
        if (initializationState.value != State.READY) return
        if (nativeAdView != null || nativeLoading || nativeRetryCount >= MAX_RETRY_COUNT) return
        val id = config.nativeId ?: return
        val activity = AdProcessObserver.topActivity ?: return
        nativeLoading = true
        val ad = NativeExpressAD(
            activity,
            ADSize(ADSize.FULL_WIDTH, ADSize.AUTO_HEIGHT),
            id,
            object : NativeExpressAD.NativeExpressADListener {
                override fun onNoAD(adError: AdError?) = onMain {
                    nativeLoading = false
                    nativeRetryCount++
                    Log.w(TAG, "[Native] failed | code=${adError?.errorCode}, msg=${adError?.errorMsg}, retry=$nativeRetryCount/$MAX_RETRY_COUNT")
                }

                override fun onADLoaded(adList: MutableList<NativeExpressADView>?) = onMain {
                    val view = adList?.firstOrNull()
                    if (view == null) {
                        nativeLoading = false
                        nativeRetryCount++
                        return@onMain
                    }
                    view.render()
                }

                override fun onRenderFail(adView: NativeExpressADView?) = onMain {
                    nativeLoading = false
                    nativeRetryCount++
                    adView?.destroy()
                    Log.w(TAG, "[Native] render failed")
                }

                override fun onRenderSuccess(adView: NativeExpressADView?) = onMain {
                    nativeLoading = false
                    nativeRetryCount = 0
                    nativeAdView?.destroy()
                    nativeAdView = adView
                    Log.d(TAG, "[Native] ready")
                }

                override fun onADExposure(adView: NativeExpressADView?) { Log.d(TAG, "[Native] exposure") }
                override fun onADClicked(adView: NativeExpressADView?) { Log.d(TAG, "[Native] clicked") }
                override fun onADClosed(adView: NativeExpressADView?) = onMain {
                    Log.d(TAG, "[Native] closed")
                    if (adView != null) {
                        val parent = adView.parent as? ViewGroup
                        parent?.removeView(adView)
                        if (parent?.childCount == 0) parent.visibility = View.GONE
                        if (shownNativeAdView === adView) shownNativeAdView = null
                        if (nativeAdView === adView) nativeAdView = null
                        adView.destroy()
                    }
                }
                override fun onADLeftApplication(adView: NativeExpressADView?) {}
            },
        )
        ad.loadAD(1)
    }

    private fun loadInterstitial() {
        if (initializationState.value != State.READY) return
        if (interstitialReady || interstitialLoading || interstitialRetryCount >= MAX_RETRY_COUNT) return
        val id = config.interstitialId ?: return
        val activity = AdProcessObserver.topActivity ?: return
        interstitialLoading = true
        interstitialAd?.destroy()
        val ad = UnifiedInterstitialAD(activity, id, object : UnifiedInterstitialADListener {
            override fun onADReceive() = onMain {
                interstitialLoading = false
                interstitialRetryCount = 0
                interstitialReady = true
                Log.d(TAG, "[Interstitial] ready")
            }

            override fun onVideoCached() {}

            override fun onNoAD(adError: AdError?) = onMain {
                interstitialLoading = false
                interstitialReady = false
                interstitialRetryCount++
                Log.w(TAG, "[Interstitial] failed | code=${adError?.errorCode}, msg=${adError?.errorMsg}, retry=$interstitialRetryCount/$MAX_RETRY_COUNT")
            }

            override fun onADOpened() = onMain {
                isShowingInterstitial = true
                activeInterstitialCallback?.onShow()
            }

            override fun onADExposure() { Log.d(TAG, "[Interstitial] exposure") }
            override fun onADClicked() { Log.d(TAG, "[Interstitial] clicked") }
            override fun onADLeftApplication() {}

            override fun onADClosed() = onMain {
                isShowingInterstitial = false
                lastShowInterstitialAt = SystemClock.elapsedRealtime()
                val cb = activeInterstitialCallback
                activeInterstitialCallback = null
                shownInterstitialAd?.destroy()
                shownInterstitialAd = null
                cb?.onWatchCompleted()
                loadInterstitial()
            }

            override fun onRenderSuccess() {}

            override fun onRenderFail() = onMain {
                isShowingInterstitial = false
                val cb = activeInterstitialCallback
                activeInterstitialCallback = null
                shownInterstitialAd?.destroy()
                shownInterstitialAd = null
                cb?.onShowFailed()
                loadInterstitial()
            }
        })
        interstitialAd = ad
        ad.loadAD()
    }

    private fun loadRewarded() {
        if (initializationState.value != State.READY) return
        if (rewardReady || rewardLoading || rewardRetryCount >= MAX_RETRY_COUNT) return
        val id = config.rewardId ?: return
        val context = AdProcessObserver.topActivity ?: application
        rewardLoading = true
        val ad = RewardVideoAD(context, id, object : RewardVideoADListener {
            override fun onADLoad() = onMain {
                rewardLoading = false
                rewardRetryCount = 0
                rewardReady = true
                _rewardAdState.value = true
                Log.d(TAG, "[Reward] ready")
            }

            override fun onVideoCached() {}

            override fun onADShow() = onMain {
                isShowingReward = true
                activeRewardCallback?.onShow()
            }

            override fun onADExpose() { Log.d(TAG, "[Reward] exposure") }

            override fun onReward(map: MutableMap<String, Any>?) {
                activeRewardEarned.set(true)
            }

            override fun onADClick() { Log.d(TAG, "[Reward] clicked") }
            override fun onVideoComplete() { Log.d(TAG, "[Reward] video complete") }

            override fun onADClose() = onMain {
                isShowingReward = false
                lastShowRewardAt = SystemClock.elapsedRealtime()
                val cb = activeRewardCallback
                activeRewardCallback = null
                cb?.onWatchCompleted(activeRewardEarned.get())
                loadRewarded()
            }

            override fun onError(adError: AdError?) = onMain {
                val wasShowing = isShowingReward
                isShowingReward = false
                rewardLoading = false
                rewardReady = false
                _rewardAdState.value = false
                rewardRetryCount++
                Log.w(TAG, "[Reward] error | code=${adError?.errorCode}, msg=${adError?.errorMsg}")
                if (wasShowing || activeRewardCallback != null) {
                    val cb = activeRewardCallback
                    activeRewardCallback = null
                    cb?.onShowFailed()
                    loadRewarded()
                }
            }
        })
        rewardAd = ad
        ad.loadAD()
    }

    private fun loadOpen() {
        if (initializationState.value != State.READY) return
        if (splashReady || openLoading || openRetryCount >= MAX_RETRY_COUNT) return
        val id = config.openId ?: return
        val context = AdProcessObserver.topActivity ?: application
        openLoading = true
        val ad = SplashAD(context, id, object : SplashADListener {
            override fun onADDismissed() = onMain {
                isShowingOpen = false
                lastShowOpenAt = SystemClock.elapsedRealtime()
                removeSplashOverlay()
                loadOpen()
            }

            override fun onNoAD(adError: AdError?) = onMain {
                isShowingOpen = false
                openLoading = false
                splashReady = false
                openRetryCount++
                removeSplashOverlay()
                Log.w(TAG, "[Open] failed | code=${adError?.errorCode}, msg=${adError?.errorMsg}")
            }

            override fun onADPresent() = onMain {
                isShowingOpen = true
                Log.d(TAG, "[Open] showed")
            }

            override fun onADClicked() { Log.d(TAG, "[Open] clicked") }
            override fun onADTick(millisUntilFinished: Long) {}
            override fun onADExposure() { Log.d(TAG, "[Open] exposure") }

            override fun onADLoaded(expireTimestamp: Long) = onMain {
                openLoading = false
                openRetryCount = 0
                splashExpireTimestamp = expireTimestamp
                splashReady = true
                Log.d(TAG, "[Open] ready | expireAt=$expireTimestamp")
            }
        }, config.splashFetchDelayMillis)
        splashAd = ad
        ad.fetchFullScreenAdOnly()
    }

    @Suppress("DEPRECATION")
    private fun applyPrivacySettings(privacyAgreed: Boolean) {
        GlobalSetting.setAgreePrivacyStrategy(privacyAgreed)
        GlobalSetting.setPersonalizedState(YlhAdPolicy.personalizedStateFlag(config.allowPersonalizedAds, privacyAgreed))
        GlobalSetting.setAgreeReadDeviceId(privacyAgreed && config.agreeReadDeviceId)
        GlobalSetting.setAgreeReadAndroidId(privacyAgreed && config.agreeReadAndroidId)
        GlobalSetting.setEnableCollectAppInstallStatus(privacyAgreed && config.enableCollectAppInstallStatus)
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
        if (YlhAdPolicy.shouldSkipInterstitialByInterval(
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
