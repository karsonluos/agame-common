package com.robining.games.ads

import android.Manifest
import android.annotation.SuppressLint
import android.app.Activity
import android.app.Application
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import java.lang.ref.WeakReference
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Self-contained process lifecycle and network monitor shared by ad providers
 * so ad implementations do not depend on `:frame`.
 */
public object AdProcessObserver : Application.ActivityLifecycleCallbacks {
    private class UntilListenerEntry(
        val predicate: (Activity) -> Boolean,
        @Volatile var satisfied: Boolean = false,
    )

    private val mainHandler = Handler(Looper.getMainLooper())
    private val attached = AtomicBoolean(false)
    private val networkCallbackRegistered = AtomicBoolean(false)

    @Volatile
    private var topActivityRef: WeakReference<Activity> = WeakReference(null)
    private var startedActivityCount = 0
    private var firstResumeDispatchedInSession = false

    private val foregroundResumeListeners = CopyOnWriteArrayList<() -> Unit>()
    private val untilResumeListeners = CopyOnWriteArrayList<UntilListenerEntry>()
    private val networkAlwaysListeners = CopyOnWriteArrayList<() -> Unit>()
    private val networkOnceLock = Any()
    private val networkOnceListeners = mutableListOf<() -> Unit>()

    private val networkCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            mainHandler.post {
                val pendingOnce = synchronized(networkOnceLock) {
                    networkOnceListeners.toList().also { networkOnceListeners.clear() }
                }
                pendingOnce.forEach { it.invoke() }
                networkAlwaysListeners.forEach { it.invoke() }
            }
        }
    }

    public val topActivity: Activity?
        get() = topActivityRef.get()?.takeUnless { it.isDestroyed }

    public fun attach(application: Application) {
        if (attached.compareAndSet(false, true)) {
            application.registerActivityLifecycleCallbacks(this)
        }
        registerNetworkCallbackIfPermitted(application.applicationContext)
    }

    @SuppressLint("MissingPermission")
    public fun isNetworkConnected(context: Context): Boolean {
        val appContext = context.applicationContext
        if (appContext.checkSelfPermission(Manifest.permission.ACCESS_NETWORK_STATE) != PackageManager.PERMISSION_GRANTED) {
            return true
        }
        val manager = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return true
        return runCatching {
            val capabilities = manager.getNetworkCapabilities(manager.activeNetwork) ?: return@runCatching false
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        }.getOrDefault(true)
    }

    public fun addForegroundResumeListener(listener: () -> Unit): () -> Unit {
        foregroundResumeListeners.add(listener)
        return { foregroundResumeListeners.remove(listener) }
    }

    public fun addUntilActivityResumedListener(predicate: (Activity) -> Boolean): () -> Unit {
        val entry = UntilListenerEntry(predicate)
        untilResumeListeners.add(entry)
        return { untilResumeListeners.remove(entry) }
    }

    public fun addNetworkConnectedListener(listener: () -> Unit): () -> Unit {
        networkAlwaysListeners.add(listener)
        return { networkAlwaysListeners.remove(listener) }
    }

    public fun doAfterNetworkConnectedOnce(listener: () -> Unit): () -> Unit {
        synchronized(networkOnceLock) {
            networkOnceListeners.add(listener)
        }
        return {
            synchronized(networkOnceLock) {
                networkOnceListeners.remove(listener)
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun registerNetworkCallbackIfPermitted(context: Context) {
        if (networkCallbackRegistered.get()) return
        if (context.checkSelfPermission(Manifest.permission.ACCESS_NETWORK_STATE) != PackageManager.PERMISSION_GRANTED) {
            return
        }
        val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .build()
        runCatching {
            manager.registerNetworkCallback(request, networkCallback)
            networkCallbackRegistered.set(true)
        }
    }

    override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?): Unit = Unit

    override fun onActivityStarted(activity: Activity) {
        if (startedActivityCount == 0) {
            firstResumeDispatchedInSession = false
            untilResumeListeners.forEach { it.satisfied = false }
        }
        startedActivityCount++
    }

    override fun onActivityResumed(activity: Activity) {
        topActivityRef = WeakReference(activity)
        if (!firstResumeDispatchedInSession) {
            firstResumeDispatchedInSession = true
            foregroundResumeListeners.forEach { it.invoke() }
        }
        untilResumeListeners.forEach { entry ->
            if (!entry.satisfied && entry.predicate(activity)) {
                entry.satisfied = true
            }
        }
    }

    override fun onActivityPaused(activity: Activity): Unit = Unit

    override fun onActivityStopped(activity: Activity) {
        startedActivityCount = (startedActivityCount - 1).coerceAtLeast(0)
    }

    override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle): Unit = Unit

    override fun onActivityDestroyed(activity: Activity) {
        if (topActivityRef.get() === activity) {
            topActivityRef = WeakReference(null)
        }
    }
}
