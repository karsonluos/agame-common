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

    private class FakeAdsProvider : AdsProvider {
        var readyCalled = false
        var openAdEnabled = true
        var showOpenCount = 0
        private var initListener: ((AdsProvider) -> Unit)? = null

        override val rewardAdState: LiveData<Boolean> = MutableLiveData(false)

        override fun preInit(application: Application, config: IAds.Config): AdsProvider = this

        override fun ready(): AdsProvider {
            readyCalled = true
            initListener?.invoke(this)
            initListener = null
            return this
        }

        override fun isReadyBannerAd(): Boolean = false
        override fun isReadyNativeAd(): Boolean = false
        override fun isReadyInterstitialAd(): Boolean = false
        override fun getBannerAdHeightInPixel(): Int = 120

        override fun showBannerAdIn(
            container: FrameLayout,
            adUnitId: String,
            request: IAds.RequestOptions,
        ) = Unit

        override fun showBannerAd(container: FrameLayout, alwaysPlaceHolder: Boolean): Boolean = false

        override fun showNativeAd(
            container: FrameLayout,
            nativeAdSize: IAds.NativeAdSize,
            alwaysPlaceHolder: Boolean,
        ): Boolean = false

        override fun showRewardAd(callback: IAds.RewardAdCallback) = callback.onShowFailed()
        override fun showInterstitialAd(callback: IAds.InterstitialAdCallback) = callback.onShowFailed()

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
