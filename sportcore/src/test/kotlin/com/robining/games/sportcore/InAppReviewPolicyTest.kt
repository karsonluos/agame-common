package com.robining.games.sportcore

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InAppReviewPolicyTest {
    private val now = 100_000L

    private fun baseContext(
        trigger: InAppReviewTrigger = InAppReviewTrigger.TRACK_COMPLETED,
        promptedThisSession: Boolean = false,
        privacyAccepted: Boolean = true,
        firstLaunch: Boolean = false,
        isRecording: Boolean = false,
        speedKmh: Double = 0.0,
        overlayVisible: Boolean = false,
        lastInterruptAtMs: Long = 0L,
        nowMs: Long = now,
        launchCount: Int = 2,
    ): InAppReviewContext = InAppReviewContext(
        trigger = trigger,
        promptedThisSession = promptedThisSession,
        privacyAccepted = privacyAccepted,
        firstLaunch = firstLaunch,
        isRecording = isRecording,
        speedKmh = speedKmh,
        overlayVisible = overlayVisible,
        lastInterruptAtMs = lastInterruptAtMs,
        nowMs = nowMs,
        launchCount = launchCount,
    )

    @Test
    fun trackEligibilityUsesRelaxedThresholdsAndGuardsInvalidInputs() {
        assertFalse(InAppReviewPolicy.isEligibleTrack(Double.NaN, 120L))
        assertFalse(InAppReviewPolicy.isEligibleTrack(Double.POSITIVE_INFINITY, 120L))
        assertFalse(InAppReviewPolicy.isEligibleTrack(-10.0, 120L))
        assertFalse(InAppReviewPolicy.isEligibleTrack(299.9, 59L))
        assertTrue(InAppReviewPolicy.isEligibleTrack(300.0, 10L))
        assertTrue(InAppReviewPolicy.isEligibleTrack(0.0, 60L))
        assertTrue(InAppReviewPolicy.isEligibleTrack(1200.0, 300L))
    }

    @Test
    fun positiveTriggersAllowFirstLaunchWhileReturningUserRequiresSecondLaunch() {
        assertTrue(baseContext(trigger = InAppReviewTrigger.TRACK_COMPLETED, firstLaunch = true, launchCount = 1).let(InAppReviewPolicy::canAutoPrompt))
        assertTrue(baseContext(trigger = InAppReviewTrigger.POSITIVE_ACTION, firstLaunch = true, launchCount = 1).let(InAppReviewPolicy::canAutoPrompt))
        assertFalse(baseContext(trigger = InAppReviewTrigger.RETURNING_USER, firstLaunch = true, launchCount = 2).let(InAppReviewPolicy::canAutoPrompt))
        assertFalse(baseContext(trigger = InAppReviewTrigger.RETURNING_USER, firstLaunch = false, launchCount = 1).let(InAppReviewPolicy::canAutoPrompt))
        assertTrue(baseContext(trigger = InAppReviewTrigger.RETURNING_USER, firstLaunch = false, launchCount = 2).let(InAppReviewPolicy::canAutoPrompt))
    }

    @Test
    fun safetyAntiOverlapAndShortInterruptCooldownEnforced() {
        assertFalse(InAppReviewPolicy.canAutoPrompt(baseContext(promptedThisSession = true)))
        assertFalse(InAppReviewPolicy.canAutoPrompt(baseContext(privacyAccepted = false)))
        assertFalse(InAppReviewPolicy.canAutoPrompt(baseContext(isRecording = true)))
        assertFalse(InAppReviewPolicy.canAutoPrompt(baseContext(overlayVisible = true)))
        assertFalse(InAppReviewPolicy.canAutoPrompt(baseContext(speedKmh = 6.1)))
        assertTrue(InAppReviewPolicy.canAutoPrompt(baseContext(speedKmh = 6.0)))
        assertTrue(InAppReviewPolicy.canAutoPrompt(baseContext(speedKmh = Double.NaN)))

        // 30s short cooldown after ad/paywall, recovers cleanly instead of locking whole session
        assertFalse(InAppReviewPolicy.canAutoPrompt(baseContext(lastInterruptAtMs = now - 29_999L, nowMs = now)))
        assertTrue(InAppReviewPolicy.canAutoPrompt(baseContext(lastInterruptAtMs = now - 30_000L, nowMs = now)))
    }
}
