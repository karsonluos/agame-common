package com.robining.games.ads.nextgen

import android.app.Activity
import android.app.Application
import android.os.Bundle
import android.os.SystemClock

/** Register once per application. This observer never initializes the ads SDK. */
class AdActivityTracker(
    countAdActivities: Boolean = true,
    onAdVisibility: (started: Boolean) -> Unit,
    onForeground: (backgroundMs: Long?) -> Unit = {},
    onBackground: () -> Unit = {},
) : Application.ActivityLifecycleCallbacks {
    private val counter = VisibilityCounter(countAdActivities, onAdVisibility, onForeground, onBackground)

    private fun isAd(activity: Activity) = when (activity.javaClass.name) {
        "com.google.android.libraries.ads.mobile.sdk.common.AdActivity",
        "com.google.android.gms.ads.AdActivity" -> true
        else -> false
    }

    override fun onActivityStarted(activity: Activity) =
        counter.start(isAd(activity), SystemClock.elapsedRealtime())

    override fun onActivityStopped(activity: Activity) =
        counter.stop(isAd(activity), activity.isChangingConfigurations, SystemClock.elapsedRealtime())

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
    override fun onActivityResumed(activity: Activity) = Unit
    override fun onActivityPaused(activity: Activity) = Unit
    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
    override fun onActivityDestroyed(activity: Activity) = Unit
}

internal class VisibilityCounter(
    private val countAdActivities: Boolean,
    private val onAdVisibility: (Boolean) -> Unit,
    private val onForeground: (Long?) -> Unit,
    private val onBackground: () -> Unit,
) {
    private var started = 0
    private var backgroundAt: Long? = null

    fun start(ad: Boolean, now: Long) {
        if (ad) {
            onAdVisibility(true)
            if (!countAdActivities) return
        }
        if (++started == 1) {
            val elapsed = backgroundAt?.let { now - it }
            backgroundAt = null
            onForeground(elapsed)
        }
    }

    fun stop(ad: Boolean, rotating: Boolean, now: Long) {
        if (ad) {
            onAdVisibility(false)
            if (!countAdActivities) return
        }
        if (started == 0) return
        if (--started == 0 && !rotating) {
            backgroundAt = now
            onBackground()
        }
    }
}
