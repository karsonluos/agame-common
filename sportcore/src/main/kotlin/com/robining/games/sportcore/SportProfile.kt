package com.robining.games.sportcore

/** HOST leaves the entry gate to the host. It does not grant a purchase. */
public enum class AltitudeAccess { HOST, PREMIUM, BALANCE_OR_PREMIUM }

/** Immutable host policy. Native destinations and persistent counters stay in the host. */
public class SportProfile(
    tabs: List<String>,
    public val start: String,
    public val freeTrackLimit: Long,
    public val altitudeAccess: AltitudeAccess,
) {
    private val routes = tabs.toList()

    init {
        require(start in routes && routes.none { it.isBlank() } && routes.distinct().size == routes.size) {
            "Expected unique non-blank tabs including the start route"
        }
        require(freeTrackLimit >= 0) { "Invalid free track limit" }
    }

    public val startIndex: Int get() = routes.indexOf(start)

    /** Maps visual order to stable native indices. Saved routes and deep links keep their identity. */
    public fun tabOrder(nativeIds: List<String>): List<Int> = routes.map { id ->
        val index = nativeIds.indexOf(id)
        require(index >= 0 && index == nativeIds.lastIndexOf(id)) { "Missing or ambiguous route: $id" }
        index
    }

    public fun canRecord(premium: Boolean, saved: Long): Boolean =
        withinFreeLimit(premium, saved, freeTrackLimit)

    public fun canQueryAltitude(premium: Boolean, remaining: Int = 0): Boolean =
        altitudeAccess == AltitudeAccess.HOST || premium ||
            (altitudeAccess == AltitudeAccess.BALANCE_OR_PREMIUM && remaining > 0)
}

public fun withinFreeLimit(premium: Boolean, used: Long, limit: Long): Boolean =
    premium || (used >= 0 && used < limit)

public enum class WorkoutUiLocationSource { NONE, PREVIEW, TRACKING_SERVICE }

public fun workoutUiLocationSource(
    visible: Boolean,
    started: Boolean,
    granted: Boolean,
    recording: Boolean,
): WorkoutUiLocationSource = when {
    !visible || !started -> WorkoutUiLocationSource.NONE
    recording -> WorkoutUiLocationSource.TRACKING_SERVICE
    granted -> WorkoutUiLocationSource.PREVIEW
    else -> WorkoutUiLocationSource.NONE
}
