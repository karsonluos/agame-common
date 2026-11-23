package com.robining.games.ranking

import android.app.Activity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class RankingModuleContractTest {
    @Before
    fun setUp() {
        RankingModule.reset()
    }

    @After
    fun tearDown() {
        RankingModule.reset()
    }

    @Test
    fun registerSelectAndForwardOperations() {
        val fake = FakeLeaderboardAdapter("fake-ranking")
        RankingModule.register(fake, select = true)
        assertEquals("fake-ranking", RankingModule.adapterId)
        assertTrue("fake-ranking" in RankingModule.availableAdapterIds)

        var submitted = false
        RankingModule.submitScore(Activity(), "board_1", 9_999L, "meta") { result ->
            submitted = result.isSuccess
        }
        assertTrue(submitted)
        assertEquals("board_1", fake.lastLeaderboardId)
        assertEquals(9_999L, fake.lastScore)

        RankingModule.reset()
        assertNull(RankingModule.selectedAdapterIdOrNull)
    }

    @Test(expected = IllegalArgumentException::class)
    fun selectUnknownAdapterThrows() {
        RankingModule.select("missing-ranking")
    }

    private class FakeLeaderboardAdapter(override val id: String) : LeaderboardAdapter {
        var lastLeaderboardId: String? = null
        var lastScore: Long? = null

        override fun submitScore(
            activity: Activity,
            leaderboardId: String,
            score: Long,
            tag: String?,
            onComplete: (Result<Unit>) -> Unit,
        ) {
            lastLeaderboardId = leaderboardId
            lastScore = score
            onComplete(Result.success(Unit))
        }

        override fun loadCurrentPlayerScore(
            activity: Activity,
            leaderboardId: String,
            timeSpan: LeaderboardTimeSpan,
            collection: LeaderboardCollection,
            onComplete: (Result<LeaderboardEntry?>) -> Unit,
        ) = onComplete(Result.success(null))

        override fun loadTopScores(
            activity: Activity,
            leaderboardId: String,
            maxResults: Int,
            timeSpan: LeaderboardTimeSpan,
            collection: LeaderboardCollection,
            onComplete: (Result<LeaderboardPage>) -> Unit,
        ) = onComplete(Result.success(LeaderboardPage(leaderboardId, null, emptyList())))

        override fun showLeaderboard(
            activity: Activity,
            leaderboardId: String,
            options: LeaderboardUiOptions,
            onComplete: (Result<Unit>) -> Unit,
        ) = onComplete(Result.success(Unit))

        override fun showAllLeaderboards(
            activity: Activity,
            requestCode: Int,
            onComplete: (Result<Unit>) -> Unit,
        ) = onComplete(Result.success(Unit))
    }
}
