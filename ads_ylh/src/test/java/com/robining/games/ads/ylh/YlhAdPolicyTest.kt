package com.robining.games.ads.ylh

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class YlhAdPolicyTest {
    @Test
    fun bannerHeightUsesStandardRatio() {
        assertEquals(169, YlhAdPolicy.bannerHeightPx(1080))
        assertEquals(0, YlhAdPolicy.bannerHeightPx(0))
    }

    @Test
    fun personalizedStateRequiresBothConsentAndFlag() {
        assertEquals(0, YlhAdPolicy.personalizedStateFlag(allowPersonalizedAds = true, privacyAgreed = true))
        assertEquals(1, YlhAdPolicy.personalizedStateFlag(allowPersonalizedAds = true, privacyAgreed = false))
        assertEquals(1, YlhAdPolicy.personalizedStateFlag(allowPersonalizedAds = false, privacyAgreed = true))
    }

    @Test
    fun interstitialAndOpenCooldownsMatchContract() {
        assertTrue(
            YlhAdPolicy.shouldSkipInterstitialByInterval(
                nowMs = 40_000L,
                minIntervalMs = 60_000,
                lastInterstitialAt = 10_000L,
                lastOpenAt = null,
                lastRewardAt = null,
                includeOpenAd = false,
                includeRewardAd = false,
            ),
        )
        assertFalse(
            YlhAdPolicy.shouldSkipOpenAdByInterval(
                nowMs = 25_000L,
                minIntervalMs = 10_000,
                lastInterstitialAt = 10_000L,
                lastRewardAt = 12_000L,
                lastOpenAt = 5_000L,
            ),
        )
    }

    @Test
    fun detectsPreloadedAdExpiration() {
        assertFalse(YlhAdPolicy.isExpired(nowElapsedMs = 5_000L, expireTimestamp = 0L))
        assertFalse(YlhAdPolicy.isExpired(nowElapsedMs = 5_000L, expireTimestamp = 10_000L))
        assertTrue(YlhAdPolicy.isExpired(nowElapsedMs = 10_000L, expireTimestamp = 10_000L))
        assertTrue(YlhAdPolicy.isExpired(nowElapsedMs = 12_000L, expireTimestamp = 10_000L))
    }
}
