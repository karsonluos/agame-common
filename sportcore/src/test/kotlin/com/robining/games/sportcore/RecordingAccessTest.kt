package com.robining.games.sportcore

import org.junit.Assert.*
import org.junit.Test

class RecordingAccessTest {
    @Test fun optionalReviewNeverWaivesRequiredChecks() {
        for (granted in listOf(false, true)) for (reviewed in listOf(false, true)) {
            assertEquals(RecordingAccess.LOCATION_REQUIRED, recordingAccess(false, true, granted, reviewed))
            assertEquals(RecordingAccess.LOCATION_REQUIRED, recordingAccess(false, false, granted, reviewed))
            assertEquals(RecordingAccess.SERVICE_REQUIRED, recordingAccess(true, false, granted, reviewed))
        }
    }

    @Test fun missingOptionalItemsPromptOnce() {
        assertEquals(RecordingAccess.REVIEW_OPTIONAL, recordingAccess(true, true, false, false))
        assertEquals(RecordingAccess.READY, recordingAccess(true, true, false, true))
        assertEquals(RecordingAccess.READY, recordingAccess(true, true, true, false))
    }

    @Test fun liveMarkerHasNoDefaultAndIgnoresInvalidUpdates() {
        val marker = RecordingMarker()
        marker.observe(Double.NaN, 0.0)
        marker.observe(0.0, 181.0)
        marker.observe(-91.0, 0.0)
        assertFalse(marker.hasFix)
        val beforeStop = marker.hasFix
        marker.observe(0.0, 0.0)
        assertFalse(canOpenRecordedTrack(1L, beforeStop, false))
        marker.observe(0.0, Double.POSITIVE_INFINITY)
        assertTrue(marker.hasFix)
        assertFalse(RecordingMarker().hasFix)
    }

    @Test fun boundariesAreRealCoordinates() {
        for (lat in listOf(-90.0, 90.0)) for (lon in listOf(-180.0, 180.0)) {
            val marker = RecordingMarker()
            marker.observe(lat, lon)
            assertTrue(marker.hasFix)
        }
    }

    @Test fun detailOnlyForSavedRouteWithPointAndNoOpenDetail() {
        assertTrue(canOpenRecordedTrack(1L, true, false))
        assertFalse(canOpenRecordedTrack(0L, true, false))
        assertFalse(canOpenRecordedTrack(-1L, true, false))
        assertFalse(canOpenRecordedTrack(1L, false, false))
        assertFalse(canOpenRecordedTrack(1L, true, true))
    }
}
