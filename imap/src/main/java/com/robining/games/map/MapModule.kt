package com.robining.games.map

import java.util.ServiceLoader
import java.util.concurrent.ConcurrentHashMap

/**
 * Vendor-neutral map composition root supporting SPI discovery, explicit registration,
 * default single-engine selection, and runtime multi-engine lookup by [adapterId].
 */
public object MapModule {
    private val discoveredAdapters: Map<String, MapAdapter> by lazy {
        val adapters = ServiceLoader
            .load(MapAdapter::class.java, MapAdapter::class.java.classLoader)
            .toList()
        require(adapters.map(MapAdapter::id).distinct().size == adapters.size) {
            "Duplicate MapAdapter ids: ${adapters.map(MapAdapter::id)}"
        }
        adapters.associateBy(MapAdapter::id)
    }

    private val registeredAdapters = ConcurrentHashMap<String, MapAdapter>()

    @Volatile
    private var selectedAdapterId: String? = null

    private fun allAdapters(): Map<String, MapAdapter> =
        discoveredAdapters + registeredAdapters

    /** Registers a custom or mock adapter explicitly without requiring SPI metadata. */
    public fun register(adapter: MapAdapter, select: Boolean = false) {
        registeredAdapters[adapter.id] = adapter
        if (select) {
            selectedAdapterId = adapter.id
        }
    }

    /** Selects the default implementation during `Application.onCreate()` or on engine switch. */
    public fun select(adapterId: String) {
        val available = allAdapters()
        require(adapterId in available) {
            "Unknown MapAdapter '$adapterId'. Available: ${available.keys.sorted()}"
        }
        selectedAdapterId = adapterId
    }

    public val availableAdapterIds: Set<String>
        get() = allAdapters().keys

    public val selectedAdapterIdOrNull: String?
        get() = selectedAdapterId

    /** Resolves an adapter by explicit [adapterId], or falls back to the selected default. */
    public fun adapter(adapterId: String? = null): MapAdapter {
        val available = allAdapters()
        val id = adapterId
            ?: selectedAdapterId
            ?: error("No MapAdapter selected. Call MapModule.select(...) or pass adapterId. Available: ${available.keys.sorted()}")
        return available[id]
            ?: error("Unknown MapAdapter '$id'. Available: ${available.keys.sorted()}")
    }

    public val adapterId: String
        get() = adapter().id

    /** Clears explicit registrations and selection, primarily for tests. */
    public fun reset() {
        registeredAdapters.clear()
        selectedAdapterId = null
    }
}
