package com.robining.games.location

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.robining.games.location.api.LastLocationStore
import com.robining.games.location.api.LocationDiagnosticSnapshot
import com.robining.games.location.api.LocationDiagnostics
import com.robining.games.location.api.LocationErrorCode
import com.robining.games.location.api.LocationProvider
import com.robining.games.location.api.LocationRequestOptions
import com.robining.games.location.api.LocationSample
import com.robining.games.location.api.LocationTraceLog
import java.util.ServiceLoader
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

/** Vendor-neutral location composition root supporting SPI discovery and explicit registration. */
public object LocationModule {
    private val discoveredAdapters: Map<String, LocationAdapter> by lazy {
        val adapters = ServiceLoader
            .load(LocationAdapter::class.java, LocationAdapter::class.java.classLoader)
            .toList()
        require(adapters.map(LocationAdapter::id).distinct().size == adapters.size) {
            "Duplicate LocationAdapter ids: ${adapters.map(LocationAdapter::id)}"
        }
        adapters.associateBy(LocationAdapter::id)
    }

    private val registeredAdapters = ConcurrentHashMap<String, LocationAdapter>()

    @Volatile
    private var selectedAdapterId: String? = null

    private fun allAdapters(): Map<String, LocationAdapter> =
        discoveredAdapters + registeredAdapters

    /**
     * Configures optional runtime policies for location modules.
     * Trace log file persistence is disabled by default so coordinates are not written
     * to disk unless the host explicitly opts in for diagnostics.
     */
    public fun configure(
        enableTraceLog: Boolean = LocationTraceLog.isEnabled,
        enableLastLocationCache: Boolean = LastLocationStore.isEnabled,
    ) {
        LocationTraceLog.isEnabled = enableTraceLog
        LastLocationStore.isEnabled = enableLastLocationCache
    }

    /** Registers a custom or mock adapter explicitly without requiring SPI metadata. */
    public fun register(adapter: LocationAdapter, select: Boolean = false) {
        registeredAdapters[adapter.id] = adapter
        if (select) {
            selectedAdapterId = adapter.id
        }
    }

    /** Select an implementation explicitly during Application.onCreate(). */
    public fun select(adapterId: String) {
        val available = allAdapters()
        require(adapterId in available) {
            "Unknown LocationAdapter '$adapterId'. Available: ${available.keys.sorted()}"
        }
        selectedAdapterId = adapterId
    }

    public val availableAdapterIds: Set<String>
        get() = allAdapters().keys

    public val selectedAdapterIdOrNull: String?
        get() = selectedAdapterId

    internal val selectedAdapterOrNull: LocationAdapter?
        get() = selectedAdapterId?.let { allAdapters()[it] }

    private val adapter: LocationAdapter
        get() {
            val available = allAdapters()
            val id = selectedAdapterId
                ?: error("No LocationAdapter selected. Call LocationModule.select(...) during Application.onCreate(). Available: ${available.keys.sorted()}")
            return checkNotNull(available[id])
        }

    public val adapterId: String
        get() = adapter.id

    public fun updatePrivacyConsent(
        context: Context,
        privacyShown: Boolean,
        privacyAgreed: Boolean,
    ): Unit = adapter.updatePrivacyConsent(
        context = context.applicationContext,
        privacyShown = privacyShown,
        privacyAgreed = privacyAgreed,
    )

    public fun updatePrivacyConsent(
        context: Context,
        adapterId: String,
        privacyShown: Boolean,
        privacyAgreed: Boolean,
    ) {
        val available = allAdapters()
        val target = requireNotNull(available[adapterId]) {
            "Unknown LocationAdapter '$adapterId'. Available: ${available.keys.sorted()}"
        }
        target.updatePrivacyConsent(
            context = context.applicationContext,
            privacyShown = privacyShown,
            privacyAgreed = privacyAgreed,
        )
    }

    public fun createProvider(context: Context): LocationProvider =
        adapter.createProvider(context.applicationContext)

    public fun createDiagnostics(
        context: Context,
        onSnapshot: (LocationDiagnosticSnapshot) -> Unit,
    ): LocationDiagnostics = adapter.createDiagnostics(context.applicationContext, onSnapshot)
        ?: UnsupportedLocationDiagnostics(onSnapshot)

    /** Create diagnostics for every bundled adapter so a comparison page can show all sources. */
    public fun createAllDiagnostics(
        context: Context,
        onSnapshot: (adapterId: String, LocationDiagnosticSnapshot) -> Unit,
    ): Map<String, LocationDiagnostics> {
        val appContext = context.applicationContext
        return allAdapters().mapNotNull { (id, sourceAdapter) ->
            sourceAdapter.createDiagnostics(appContext) { snapshot -> onSnapshot(id, snapshot) }
                ?.let { id to it }
        }.toMap()
    }

    public suspend fun currentLocation(
        context: Context,
        timeoutMillis: Long = 10_000L,
        options: LocationRequestOptions = LocationRequestOptions(enableBearingUpdates = false),
    ): LocationSample? =
        suspendCancellableCoroutine { continuation ->
            val provider = createProvider(context)
            val handler = Handler(Looper.getMainLooper())
            val completed = AtomicBoolean(false)

            fun finish(sample: LocationSample?) {
                if (!completed.compareAndSet(false, true)) return
                handler.removeCallbacksAndMessages(provider)
                provider.stop()
                if (continuation.isActive) continuation.resume(sample)
            }

            val timeout = Runnable { finish(null) }
            val started = provider.start(
                listener = object : LocationProvider.Listener {
                    override fun onLocation(sample: LocationSample) = finish(sample)
                    override fun onError(
                        code: LocationErrorCode,
                        message: String,
                        cause: Throwable?,
                    ) = finish(null)
                },
                options = options.copy(enableBearingUpdates = false),
            )
            if (started) {
                if (!completed.get()) {
                    val delay = timeoutMillis.coerceAtLeast(0L)
                    handler.postAtTime(timeout, provider, android.os.SystemClock.uptimeMillis() + delay)
                }
            } else {
                finish(null)
            }
            continuation.invokeOnCancellation {
                if (completed.compareAndSet(false, true)) {
                    handler.removeCallbacksAndMessages(provider)
                    provider.stop()
                }
            }
        }

    /** Clears explicit registrations and selection, primarily for tests. */
    public fun reset() {
        registeredAdapters.clear()
        selectedAdapterId = null
    }

    private class UnsupportedLocationDiagnostics(
        private val onSnapshot: (LocationDiagnosticSnapshot) -> Unit,
    ) : LocationDiagnostics {
        override fun start() = onSnapshot(
            LocationDiagnosticSnapshot(providerStatus = "unsupported"),
        )
        override fun stop() = Unit
        override fun logPath(): String = "--"
    }
}
