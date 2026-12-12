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

    @Test fun detailOnlyForSavedRouteWithPointAndNoOpenDetail() {
        assertTrue(canOpenRecordedTrack(1L, true, false))
        assertFalse(canOpenRecordedTrack(0L, true, false))
        assertFalse(canOpenRecordedTrack(-1L, true, false))
        assertFalse(canOpenRecordedTrack(1L, false, false))
        assertFalse(canOpenRecordedTrack(1L, true, true))
    }
}
