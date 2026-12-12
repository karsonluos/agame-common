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

/** Call after finalization, once the assigned ID and the persisted route are known. */
public fun canOpenRecordedTrack(trackId: Long, hasValidPoint: Boolean, detailVisible: Boolean): Boolean =
    trackId > 0 && hasValidPoint && !detailVisible
