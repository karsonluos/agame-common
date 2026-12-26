package com.robining.games.cnpay

import android.annotation.SuppressLint
import android.app.Activity
import android.app.Application
import android.content.Context
import android.os.Bundle
import androidx.startup.Initializer
import com.robining.games.ipay.IPayManager
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicBoolean

public class StartupContext : Initializer<Unit> {
    public companion object {
        @SuppressLint("StaticFieldLeak")
        internal lateinit var context: Context

        @Volatile
        internal var currentActivityRef: WeakReference<Activity>? = null

        private val trackerAttached = AtomicBoolean(false)

        internal fun attachLifecycleTracker(context: Context) {
            if (!trackerAttached.compareAndSet(false, true)) return
            val application = context.applicationContext as? Application ?: return
            application.registerActivityLifecycleCallbacks(object : Application.ActivityLifecycleCallbacks {
                override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
                    currentActivityRef = WeakReference(activity)
                }

                override fun onActivityStarted(activity: Activity) {
                    currentActivityRef = WeakReference(activity)
                }

                override fun onActivityResumed(activity: Activity) {
                    currentActivityRef = WeakReference(activity)
                    CnPayChannelRegistry.notifyHostAppResumed()
                }

                override fun onActivityPaused(activity: Activity) = Unit
                override fun onActivityStopped(activity: Activity) = Unit
                override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) = Unit

                override fun onActivityDestroyed(activity: Activity) {
                    if (currentActivityRef?.get() === activity) {
                        currentActivityRef = null
                    }
                }
            })
        }
    }

    override fun create(context: Context) {
        val appContext = context.applicationContext
        Companion.context = appContext
        attachLifecycleTracker(appContext)
        IPayManager.register(CnPay)
    }

    override fun dependencies(): MutableList<Class<out Initializer<*>>> {
        return mutableListOf()
    }
}
