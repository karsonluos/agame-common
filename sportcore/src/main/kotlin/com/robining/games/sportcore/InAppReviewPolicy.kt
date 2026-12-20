package com.robining.games.sportcore

/** High-intent trigger source for an in-app store review prompt. */
public enum class InAppReviewTrigger {
    /** User just finished and saved a qualifying track. */
    TRACK_COMPLETED,

    /** User just completed a high-satisfaction action (export, share, check-in, poster, etc.). */
    POSITIVE_ACTION,

    /** Returning user landed calmly on the main screen without recording. */
    RETURNING_USER,
}

/**
 * Snapshot of current app state evaluated right before requesting a native store review dialog.
 *
 * Frequency throttling (cooldowns, version limits, annual caps, already-reviewed state) is
 * delegated entirely to Google Play In-App Review / Huawei AppGallery `commentManager`.
 * The host only enforces safety, anti-overlap, intent quality, and single-attempt-per-session.
 */
public data class InAppReviewContext(
    val trigger: InAppReviewTrigger,
    val promptedThisSession: Boolean,
    val privacyAccepted: Boolean,
    val firstLaunch: Boolean,
    val isRecording: Boolean,
    val speedKmh: Double,
    val overlayVisible: Boolean = false,
    val lastInterruptAtMs: Long = 0L,
    val nowMs: Long = 0L,
    val launchCount: Int = 1,
)

/**
 * Shared pure-JVM gate policy for in-app review prompts across Android and HarmonyOS.
 *
 * Deliberately omits local multi-day cooldowns, version locks, and annual caps so we never
 * double-throttle on top of store SDK quotas or lock out users when a native SDK silently skips.
 */
public object InAppReviewPolicy {
    public const val MIN_TRACK_DISTANCE_METERS: Double = 300.0
    public const val MIN_TRACK_DURATION_SECONDS: Long = 60L
    public const val MIN_RETURNING_LAUNCH_COUNT: Int = 2
    public const val MAX_MOVING_SPEED_KMH: Double = 6.0
    public const val INTERRUPT_COOLDOWN_MS: Long = 30_000L

    /** Whether a completed track represents meaningful usage worth inviting a review. */
    public fun isEligibleTrack(distanceMeters: Double, durationSeconds: Long): Boolean {
        if (!distanceMeters.isFinite() || distanceMeters < 0.0 || durationSeconds < 0L) return false
        return distanceMeters >= MIN_TRACK_DISTANCE_METERS || durationSeconds >= MIN_TRACK_DURATION_SECONDS
    }

    /**
     * Evaluates whether the host may call the platform review SDK right now.
     *
     * Rules:
     * 1. At most one attempt per cold-launch session (avoids redundant cross-process IPC).
     * 2. Privacy consent accepted, not recording, no blocking overlay/ad visible.
     * 3. Short 30s anti-stacking window after an ad or paywall closed (never locks whole session).
     * 4. User is stationary or walking slowly (`<= 6 km/h`), never while cycling/driving.
     * 5. `TRACK_COMPLETED` and `POSITIVE_ACTION` are allowed even on first launch;
     *    `RETURNING_USER` fallback requires non-first launch and `launchCount >= 2`.
     */
    public fun canAutoPrompt(context: InAppReviewContext): Boolean {
        if (context.promptedThisSession) return false
        if (!context.privacyAccepted) return false
        if (context.isRecording || context.overlayVisible) return false
        if (context.lastInterruptAtMs > 0L &&
            context.nowMs >= context.lastInterruptAtMs &&
            context.nowMs - context.lastInterruptAtMs < INTERRUPT_COOLDOWN_MS
        ) {
            return false
        }
        if (context.speedKmh.isFinite() && context.speedKmh > MAX_MOVING_SPEED_KMH) return false
        if (context.trigger == InAppReviewTrigger.RETURNING_USER) {
            if (context.firstLaunch || context.launchCount < MIN_RETURNING_LAUNCH_COUNT) {
                return false
            }
        }
        return true
    }
}
