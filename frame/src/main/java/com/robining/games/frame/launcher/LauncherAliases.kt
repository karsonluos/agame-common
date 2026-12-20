package com.robining.games.frame.launcher

import android.app.Activity
import android.app.Application
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Bundle
import android.os.Handler

/** Class names are relative to the host package. Always verify a replacement before retiring aliases. */
class LauncherAliases(context: Context, private val prefix: String) {
    private val app = context.applicationContext
    private val manager = app.packageManager

    private fun component(name: String) = ComponentName(app.packageName, app.packageName + name)

    private fun setState(name: String, state: Int): Boolean = runCatching {
        val target = component(name)
        if (manager.getComponentEnabledSetting(target) != state) {
            manager.setComponentEnabledSetting(target, state, PackageManager.DONT_KILL_APP)
        }
        manager.getComponentEnabledSetting(target) == state
    }.getOrDefault(false)

    fun enable(index: Int) = setState(prefix + index, PackageManager.COMPONENT_ENABLED_STATE_ENABLED)
    fun disable(index: Int) = disableAlias(prefix + index)
    fun disableAlias(name: String) = setState(name, PackageManager.COMPONENT_ENABLED_STATE_DISABLED)

    fun enabled(index: Int, defaultIndex: Int): Boolean = runCatching {
        when (manager.getComponentEnabledSetting(component(prefix + index))) {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED -> true
            PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> index == defaultIndex
            else -> false
        }
    }.getOrDefault(false)
}

/** Register once at application startup. Cancel deferred cleanup when a different window opens. */
fun Application.onLauncherBackground(delayMillis: Long = 0L, cleanup: () -> Unit) {
    val handler = Handler(mainLooper)
    registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
        private var started = 0
        private val deferred = Runnable { if (started == 0) cleanup() }

        override fun onActivityStarted(activity: Activity) {
            handler.removeCallbacks(deferred)
            started++
        }

        override fun onActivityStopped(activity: Activity) {
            if (started == 0) return
            if (--started == 0 && !activity.isChangingConfigurations) {
                if (delayMillis > 0) handler.postDelayed(deferred, delayMillis) else cleanup()
            }
        }

        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) = Unit
        override fun onActivityResumed(activity: Activity) = Unit
        override fun onActivityPaused(activity: Activity) = Unit
        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit
        override fun onActivityDestroyed(activity: Activity) = Unit
    })
}
