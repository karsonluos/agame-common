package com.robining.games.ranking

import android.app.Activity
import java.util.ServiceLoader
import java.util.concurrent.ConcurrentHashMap

/** Vendor-neutral leaderboard composition root supporting SPI discovery and explicit registration. */
public object RankingModule {
    private val discoveredAdapters: Map<String, LeaderboardAdapter> by lazy {
        val loaded = ServiceLoader
            .load(LeaderboardAdapter::class.java, LeaderboardAdapter::class.java.classLoader)
            .toList()
        require(loaded.map(LeaderboardAdapter::id).distinct().size == loaded.size) {
            "Duplicate LeaderboardAdapter ids: ${loaded.map(LeaderboardAdapter::id)}"
        }
        loaded.associateBy(LeaderboardAdapter::id)
    }

    private val registeredAdapters = ConcurrentHashMap<String, LeaderboardAdapter>()

    @Volatile
    private var selectedAdapterId: String? = null

    private fun allAdapters(): Map<String, LeaderboardAdapter> =
        discoveredAdapters + registeredAdapters

    /** Registers a custom or mock adapter explicitly without requiring SPI metadata. */
    public fun register(adapter: LeaderboardAdapter, select: Boolean = false) {
        registeredAdapters[adapter.id] = adapter
        if (select) {
            selectedAdapterId = adapter.id
        }
    }

    /** Selects an implementation explicitly during Application.onCreate(). */
    public fun select(adapterId: String) {
        val available = allAdapters()
        require(adapterId in available) {
            "Unknown LeaderboardAdapter '$adapterId'. Available: ${available.keys.sorted()}"
        }
        selectedAdapterId = adapterId
    }

    public val availableAdapterIds: Set<String>
        get() = allAdapters().keys

    public val selectedAdapterIdOrNull: String?
        get() = selectedAdapterId

    public val adapter: LeaderboardAdapter
        get() {
            val available = allAdapters()
            val id = selectedAdapterId
                ?: error("No LeaderboardAdapter selected. Call RankingModule.select(...) or RankingModule.register(..., select = true). Available: ${available.keys.sorted()}")
            return checkNotNull(available[id])
        }

    public val adapterId: String
        get() = adapter.id

    public fun submitScore(
        activity: Activity,
        leaderboardId: String,
        score: Long,
        tag: String? = null,
        onComplete: (Result<Unit>) -> Unit = {},
    ): Unit = adapter.submitScore(activity, leaderboardId, score, tag, onComplete)

    public fun loadCurrentPlayerScore(
        activity: Activity,
        leaderboardId: String,
        timeSpan: LeaderboardTimeSpan = LeaderboardTimeSpan.ALL_TIME,
        collection: LeaderboardCollection = LeaderboardCollection.PUBLIC,
        onComplete: (Result<LeaderboardEntry?>) -> Unit,
    ): Unit = adapter.loadCurrentPlayerScore(activity, leaderboardId, timeSpan, collection, onComplete)

    public fun loadTopScores(
        activity: Activity,
        leaderboardId: String,
        maxResults: Int = LeaderboardAdapter.DEFAULT_TOP_SCORE_COUNT,
        timeSpan: LeaderboardTimeSpan = LeaderboardTimeSpan.ALL_TIME,
        collection: LeaderboardCollection = LeaderboardCollection.PUBLIC,
        onComplete: (Result<LeaderboardPage>) -> Unit,
    ): Unit = adapter.loadTopScores(activity, leaderboardId, maxResults, timeSpan, collection, onComplete)

    public fun showLeaderboard(
        activity: Activity,
        leaderboardId: String,
        options: LeaderboardUiOptions = LeaderboardUiOptions(),
        onComplete: (Result<Unit>) -> Unit = {},
    ): Unit = adapter.showLeaderboard(activity, leaderboardId, options, onComplete)

    public fun showAllLeaderboards(
        activity: Activity,
        requestCode: Int = LeaderboardAdapter.DEFAULT_UI_REQUEST_CODE,
        onComplete: (Result<Unit>) -> Unit = {},
    ): Unit = adapter.showAllLeaderboards(activity, requestCode, onComplete)

    /** Clears explicit registrations and selection, primarily for tests. */
    public fun reset() {
        registeredAdapters.clear()
        selectedAdapterId = null
    }
}
