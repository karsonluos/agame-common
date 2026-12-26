package com.robining.games.ads

import android.app.Application
import android.widget.FrameLayout
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class IAdsContractTest {
    @Before
    fun setUp() {
        IAds.reset()
    }

    @After
    fun tearDown() {
        IAds.reset()
    }

    @Test
    fun defaultsAreSafeWhenNoProviderIsInstalled() {
        assertFalse(IAds.hasProvider)
        assertFalse(IAds.isReadyBannerAd())
        assertFalse(IAds.isReadyNativeAd())
        assertFalse(IAds.isReadyInterstitialAd())
        assertFalse(IAds.isReadyRewardAd())
        assertFalse(IAds.isWatchingAd())
        assertEquals(0, IAds.getBannerAdHeightInPixel())

        var rewardFailed = false
        IAds.showRewardAd(object : IAds.RewardAdCallback {
            override fun onShowFailed() {
                rewardFailed = true
            }
        })
        assertTrue(rewardFailed)

        var interstitialFailed = false
        IAds.showInterstitialAd(object : IAds.InterstitialAdCallback {
            override fun onShowFailed() {
                interstitialFailed = true
            }
        })
        assertTrue(interstitialFailed)
    }

    @Test(expected = IllegalArgumentException::class)
    fun readyThrowsWhenProviderIsMissing() {
        IAds.ready()
    }

    @Test
    fun configDefaultsExposeEmptyTestDevicesAndOpenConsentGate() {
        val config = IAds.Config()
        assertTrue(config.testDeviceIds.isEmpty())
        assertTrue(config.isPrivacyAgreed())
    }

    @Test
    fun delegatesLifecycleAndCallbacksToInstalledProvider() {
        val fake = FakeAdsProvider()
        IAds.setProvider(fake)
        assertTrue(IAds.hasProvider)

        var initNotified = false
        IAds.doOnInitCompleted { initNotified = true }
        IAds.ready()
        IAds.enableOpenAd(false)
        IAds.showOpenAd()

        assertTrue(fake.readyCalled)
        assertTrue(initNotified)
        assertEquals(false, fake.openAdEnabled)
        assertEquals(1, fake.showOpenCount)
        assertEquals(120, IAds.getBannerAdHeightInPixel())
    }

    @Test
    fun globalAdGateSuppressesPassiveAdsWhileKeepingRewardAdsPassingThroughByDefault() {
        val fake = FakeAdsProvider(
            bannerReady = true,
            nativeReady = true,
            interstitialReady = true,
            rewardReady = true,
        )
        IAds.setProvider(fake)
        IAds.enableOpenAd(true)

        val notifications = mutableListOf<Boolean>()
        val unsubscribe = IAds.addAdsEnabledListener(emitCurrent = true) { notifications.add(it) }
        assertEquals(listOf(true), notifications)

        // Enable ad-free mode (adsEnabled = false)
        IAds.setAdsEnabled(false)
        assertFalse(IAds.adsEnabled)
        assertEquals(listOf(true, false), notifications)
        assertFalse(IAds.isReadyBannerAd())
        assertFalse(IAds.isReadyNativeAd())
        assertFalse(IAds.isReadyInterstitialAd())
        assertEquals(false, fake.openAdEnabled)

        // Open & interstitial ads are blocked
        IAds.showOpenAd()
        assertEquals(0, fake.showOpenCount)

        var interstitialFailed = false
        IAds.showInterstitialAd(object : IAds.InterstitialAdCallback {
            override fun onShowFailed() {
                interstitialFailed = true
            }
        })
        assertTrue(interstitialFailed)
        assertEquals(0, fake.showInterstitialCount)

        // Reward ads pass through normally by default
        assertTrue(IAds.isReadyRewardAd())
        IAds.showRewardAd(object : IAds.RewardAdCallback {})
        assertEquals(1, fake.showRewardCount)

        // Host requests enableOpenAd(true) while suppressed; provider stays disabled until re-enabled
        IAds.enableOpenAd(true)
        assertEquals(false, fake.openAdEnabled)

        // Re-enable ads -> restores host's desired openAd state and notifies listeners
        IAds.setAdsEnabled(true)
        assertTrue(IAds.adsEnabled)
        assertEquals(true, fake.openAdEnabled)
        assertTrue(IAds.isReadyBannerAd())
        assertEquals(listOf(true, false, true), notifications)

        unsubscribe()
    }

    @Test
    fun globalAdGateCanOptionallyGrantRewardDirectlyWhenConfigured() {
        val fake = FakeAdsProvider(rewardReady = false)
        IAds.setProvider(fake)
        IAds.setAdsEnabled(false, IAds.RewardAdSuppressionPolicy.GRANT_REWARD)

        assertTrue(IAds.isReadyRewardAd())
        var rewarded = false
        IAds.showRewardAd(object : IAds.RewardAdCallback {
            override fun onWatchCompleted(gotReward: Boolean) {
                rewarded = gotReward
            }
        })
        assertTrue(rewarded)
        assertEquals(0, fake.showRewardCount)
    }

    private class FakeAdsProvider(
        private val bannerReady: Boolean = false,
        private val nativeReady: Boolean = false,
        private val interstitialReady: Boolean = false,
        private val rewardReady: Boolean = false,
    ) : AdsProvider {
        var readyCalled = false
        var openAdEnabled = true
        var showOpenCount = 0
        var showInterstitialCount = 0
        var showRewardCount = 0
        private var initListener: ((AdsProvider) -> Unit)? = null

        override val rewardAdState: LiveData<Boolean> = MutableLiveData(rewardReady)

        override fun preInit(application: Application, config: IAds.Config): AdsProvider = this

        override fun ready(): AdsProvider {
            readyCalled = true
            initListener?.invoke(this)
            initListener = null
            return this
        }

        override fun isReadyBannerAd(): Boolean = bannerReady
        override fun isReadyNativeAd(): Boolean = nativeReady
        override fun isReadyInterstitialAd(): Boolean = interstitialReady
        override fun getBannerAdHeightInPixel(): Int = 120

        override fun showBannerAdIn(
            container: FrameLayout,
            adUnitId: String,
            request: IAds.RequestOptions,
        ) = Unit

        override fun showBannerAd(container: FrameLayout, alwaysPlaceHolder: Boolean): Boolean = bannerReady

        override fun showNativeAd(
            container: FrameLayout,
            nativeAdSize: IAds.NativeAdSize,
            alwaysPlaceHolder: Boolean,
        ): Boolean = nativeReady

        override fun showRewardAd(callback: IAds.RewardAdCallback) {
            showRewardCount++
            callback.onShowFailed()
        }

        override fun showInterstitialAd(callback: IAds.InterstitialAdCallback) {
            showInterstitialCount++
            callback.onShowFailed()
        }

        override fun doOnInitCompleted(listener: (AdsProvider) -> Unit) {
            if (readyCalled) listener(this) else initListener = listener
        }

        override fun enableOpenAd(enable: Boolean) {
            openAdEnabled = enable
        }

        override fun showOpenAd() {
            showOpenCount++
        }

        override fun isWatchingAd(): Boolean = false
    }
}
