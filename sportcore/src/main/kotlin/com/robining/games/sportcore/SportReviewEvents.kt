package com.robining.games.sportcore

/** The platform coordinator evaluates the host's live state at delivery time. */
public class SportReviewEvents<T>(
    private val schedule: (T, Long, InAppReviewTrigger, String) -> Unit,
) {
    public fun completed(host: T, meters: Double, seconds: Long, reason: String = "track_completed") {
        if (InAppReviewPolicy.isEligibleTrack(meters, seconds)) {
            schedule(host, 1500L, InAppReviewTrigger.TRACK_COMPLETED, reason)
        }
    }

    public fun positive(host: T): Unit =
        schedule(host, 1200L, InAppReviewTrigger.POSITIVE_ACTION, "positive_action")

    public fun returning(host: T): Unit =
        schedule(host, 3000L, InAppReviewTrigger.RETURNING_USER, "returning_user")
}
