# Leaderboards

`iranking` provides the platform-neutral leaderboard contract. Add `gpgsranking`
to use Google Play Games Services v2 (requires Android `minSdk 24`).

The consuming app must configure its Play Games Services application ID:

```kotlin
android {
    buildFeatures {
        resValues = true // Required on AGP 9+ when using resValue(...)
    }

    defaultConfig {
        resValue(
            "string",
            "games_app_id",
            providers.gradleProperty("GOOGLE_PLAY_GAMES_APP_ID").get(),
        )
    }
}
```

Keep `GOOGLE_PLAY_GAMES_APP_ID` in the consuming app's Gradle properties or CI
configuration. Configure the corresponding Android app, OAuth credentials, and
leaderboards in Play Console before calling the adapter.

```kotlin
// Recommended: SPI discovery via RankingModule (matches MapModule / LocationModule)
RankingModule.select("google-play-games")

RankingModule.submitScore(activity, "leaderboard_id", score = 12_500L)
RankingModule.showLeaderboard(activity, "leaderboard_id")
RankingModule.showAllLeaderboards(activity)

// Or instantiate/register explicitly (useful for tests or custom adapters):
// val rankings = GooglePlayGamesLeaderboardAdapter()
// RankingModule.register(rankings, select = true)
```
