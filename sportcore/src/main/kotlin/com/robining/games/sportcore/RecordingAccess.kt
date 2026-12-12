package com.robining.games.sportcore

/** A permission decision only. Entitlements and an explicit start action are still required. */
public enum class RecordingAccess { LOCATION_REQUIRED, SERVICE_REQUIRED, REVIEW_OPTIONAL, READY }

/** Optional reminders may be skipped only after review. They never waive required checks. */
public fun recordingAccess(
    locationGranted: Boolean,
    serviceEnabled: Boolean,
    optionalGranted: Boolean,
    optionalReviewed: Boolean,
): RecordingAccess = when {
    !locationGranted -> RecordingAccess.LOCATION_REQUIRED
    !serviceEnabled -> RecordingAccess.SERVICE_REQUIRED
    !optionalGranted && !optionalReviewed -> RecordingAccess.REVIEW_OPTIONAL
    else -> RecordingAccess.READY
}

/** Process-local marker validity for hosts that navigate based on the last accepted fix.
 * Never stores coordinates. A timeout, pause or a new session does not erase the marker.
 * A newly created owner starts without a fix, even if there are points in persistent storage.
 */
public class RecordingMarker {
    public var hasFix: Boolean = false
        private set

    public fun observe(latitude: Double, longitude: Double) {
        if (latitude in -90.0..90.0 && longitude in -180.0..180.0) hasFix = true
    }
}

/** Call after finalization using the host's chosen point validity at the time of Stop. */
public fun canOpenRecordedTrack(trackId: Long, hasValidPoint: Boolean, detailVisible: Boolean): Boolean =
    trackId > 0 && hasValidPoint && !detailVisible
