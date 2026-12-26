package com.robining.games.ads.ylh

import kotlin.math.roundToInt

/** Pure JVM helper policies for [YlhAdManager]. */
internal object YlhAdPolicy {
    const val DEFAULT_BANNER_ASPECT_RATIO = 6.4f
    const val DEFAULT_BANNER_REFRESH_SECONDS = 30
    const val DEFAULT_SPLASH_FETCH_DELAY_MILLIS = 3_500

    fun shouldSkipInterstitialByInterval(
        nowMs: Long,
        minIntervalMs: Int,
        lastInterstitialAt: Long?,
        lastOpenAt: Long?,
        lastRewardAt: Long?,
        includeOpenAd: Boolean,
        includeRewardAd: Boolean,
    ): Boolean {
        if (minIntervalMs <= 0) return false
        fun tooRecent(ts: Long?) = ts != null && nowMs - ts < minIntervalMs
        return tooRecent(lastInterstitialAt) ||
            (includeOpenAd && tooRecent(lastOpenAt)) ||
            (includeRewardAd && tooRecent(lastRewardAt))
    }

    fun shouldSkipOpenAdByInterval(
        nowMs: Long,
        minIntervalMs: Int,
        lastInterstitialAt: Long?,
        lastRewardAt: Long?,
        lastOpenAt: Long?,
    ): Boolean {
        if (minIntervalMs <= 0) return false
        val recent = listOfNotNull(lastInterstitialAt, lastRewardAt, lastOpenAt).maxOrNull()
        return recent != null && nowMs - recent < minIntervalMs
    }

    /** YLH unified banner standard aspect ratio is 6.4 : 1. */
    fun bannerHeightPx(widthPx: Int): Int {
        if (widthPx <= 0) return 0
        return (widthPx / DEFAULT_BANNER_ASPECT_RATIO).roundToInt()
    }

    /** GlobalSetting.setPersonalizedState: 0 = personalized, 1 = non-personalized. */
    fun personalizedStateFlag(allowPersonalizedAds: Boolean, privacyAgreed: Boolean): Int =
        if (allowPersonalizedAds && privacyAgreed) 0 else 1

    /** Checks whether a preloaded ad has reached its `SystemClock.elapsedRealtime()` expiry timestamp. */
    fun isExpired(nowElapsedMs: Long, expireTimestamp: Long): Boolean =
        expireTimestamp > 0L && nowElapsedMs >= expireTimestamp
}
