package com.robining.games.ads.gromore

import kotlin.math.roundToInt

/** Pure JVM helper policies for [GroMoreAdManager] (kept testable without Android runtime). */
internal object GroMoreAdPolicy {
    const val DEFAULT_BANNER_HEIGHT_DP = 60f
    const val DEFAULT_NATIVE_MEDIUM_HEIGHT_DP = 260f
    const val DEFAULT_NATIVE_SMALL_HEIGHT_DP = 120f
    const val DEFAULT_SPLASH_TIMEOUT_MILLIS = 3_500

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

    fun dpToPx(dp: Float, density: Float): Int {
        if (dp <= 0f || density <= 0f) return 0
        return (dp * density).roundToInt()
    }

    fun resolveBannerWidthDp(containerWidthPx: Int, screenWidthPx: Int, density: Float, overrideWidthDp: Float?): Float {
        if (overrideWidthDp != null && overrideWidthDp > 0f) return overrideWidthDp
        val px = if (containerWidthPx > 0) containerWidthPx else screenWidthPx
        if (px <= 0 || density <= 0f) return 320f
        return px / density
    }
}
