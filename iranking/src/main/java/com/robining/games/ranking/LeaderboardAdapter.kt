package com.robining.games.ranking

import android.app.Activity

/**
 * Platform-neutral leaderboard contract. Implementations are responsible for
 * authenticating with their platform before invoking these operations.
 */
public interface LeaderboardAdapter {
    public val id: String

    /** Sends a score for the current player. A tag is optional platform metadata. */
    public fun submitScore(
        activity: Activity,
        leaderboardId: String,
        score: Long,
        tag: String? = null,
        onComplete: (Result<Unit>) -> Unit = {},
    )

    /** Loads the current player's score and rank, or null when no score exists. */
    public fun loadCurrentPlayerScore(
        activity: Activity,
        leaderboardId: String,
        timeSpan: LeaderboardTimeSpan = LeaderboardTimeSpan.ALL_TIME,
        collection: LeaderboardCollection = LeaderboardCollection.PUBLIC,
        onComplete: (Result<LeaderboardEntry?>) -> Unit,
    )

    /** Loads the leading entries for custom in-game leaderboard UI. */
    public fun loadTopScores(
        activity: Activity,
        leaderboardId: String,
        maxResults: Int = DEFAULT_TOP_SCORE_COUNT,
        timeSpan: LeaderboardTimeSpan = LeaderboardTimeSpan.ALL_TIME,
        collection: LeaderboardCollection = LeaderboardCollection.PUBLIC,
        onComplete: (Result<LeaderboardPage>) -> Unit,
    )

    /** Opens the provider's native UI for one leaderboard. */
    public fun showLeaderboard(
        activity: Activity,
        leaderboardId: String,
        options: LeaderboardUiOptions = LeaderboardUiOptions(),
        onComplete: (Result<Unit>) -> Unit = {},
    )

    /** Opens the provider's native UI listing all leaderboards. */
    public fun showAllLeaderboards(
        activity: Activity,
        requestCode: Int = DEFAULT_UI_REQUEST_CODE,
        onComplete: (Result<Unit>) -> Unit = {},
    )

    public companion object {
        public const val DEFAULT_TOP_SCORE_COUNT: Int = 25
        public const val DEFAULT_UI_REQUEST_CODE: Int = 9_201
    }
}

public enum class LeaderboardTimeSpan {
    DAILY,
    WEEKLY,
    ALL_TIME,
}

public enum class LeaderboardCollection {
    PUBLIC,
    FRIENDS,
}

public data class LeaderboardUiOptions(
    public val timeSpan: LeaderboardTimeSpan = LeaderboardTimeSpan.ALL_TIME,
    public val collection: LeaderboardCollection = LeaderboardCollection.PUBLIC,
    public val requestCode: Int = LeaderboardAdapter.DEFAULT_UI_REQUEST_CODE,
)

public data class LeaderboardEntry(
    public val rank: Long?,
    public val displayRank: String?,
    public val score: Long,
    public val displayScore: String,
    public val playerId: String?,
    public val playerName: String?,
    public val timestampMillis: Long,
)

public data class LeaderboardPage(
    public val leaderboardId: String,
    public val leaderboardName: String?,
    public val entries: List<LeaderboardEntry>,
)
