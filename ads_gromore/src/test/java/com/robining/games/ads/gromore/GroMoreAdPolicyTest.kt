package com.robining.games.ads.gromore

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GroMoreAdPolicyTest {
    @Test
    fun interstitialCooldownRespectsConfiguredWindows() {
        assertTrue(
            GroMoreAdPolicy.shouldSkipInterstitialByInterval(
                nowMs = 50_000L,
                minIntervalMs = 60_000,
                lastInterstitialAt = 10_000L,
                lastOpenAt = null,
                lastRewardAt = null,
                includeOpenAd = false,
                includeRewardAd = false,
            ),
        )
        assertFalse(
            GroMoreAdPolicy.shouldSkipInterstitialByInterval(
                nowMs = 80_000L,
                minIntervalMs = 60_000,
                lastInterstitialAt = 10_000L,
                lastOpenAt = 75_000L,
                lastRewardAt = null,
                includeOpenAd = false,
                includeRewardAd = false,
            ),
        )
        assertTrue(
            GroMoreAdPolicy.shouldSkipInterstitialByInterval(
                nowMs = 80_000L,
                minIntervalMs = 60_000,
                lastInterstitialAt = 10_000L,
                lastOpenAt = 75_000L,
                lastRewardAt = null,
                includeOpenAd = true,
                includeRewardAd = false,
            ),
        )
    }

    @Test
    fun openAdCooldownUsesMostRecentFullScreenTimestamp() {
        assertTrue(
            GroMoreAdPolicy.shouldSkipOpenAdByInterval(
                nowMs = 25_000L,
                minIntervalMs = 10_000,
                lastInterstitialAt = 5_000L,
                lastRewardAt = 20_000L,
                lastOpenAt = null,
            ),
        )
        assertFalse(
            GroMoreAdPolicy.shouldSkipOpenAdByInterval(
                nowMs = 35_000L,
                minIntervalMs = 10_000,
                lastInterstitialAt = 5_000L,
                lastRewardAt = 20_000L,
                lastOpenAt = 10_000L,
            ),
        )
    }

    @Test
    fun bannerSizingFallsBackCleanly() {
        assertEquals(180, GroMoreAdPolicy.dpToPx(60f, 3f))
        assertEquals(360f, GroMoreAdPolicy.resolveBannerWidthDp(0, 1080, 3f, null), 0.01f)
        assertEquals(300f, GroMoreAdPolicy.resolveBannerWidthDp(1080, 1080, 3f, 300f), 0.01f)
    }
}
