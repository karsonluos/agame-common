package com.robining.games.frame.review

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import com.google.android.play.core.review.ReviewManagerFactory
import java.lang.ref.WeakReference

/**
 * Generic Google Play In-App Review coordinator with full exception isolation.
 *
 * Delegates all long-term frequency limits (cooldown, version cap, annual quota, already-reviewed
 * suppression) to Google Play's internal quota engine, and only manages:
 * - persistent cold-launch counter (`launchCount`),
 * - monotonic timestamp of the latest ad/paywall interruption (`lastInterruptAtMs`) for short
 *   anti-stacking cooldowns (never permanently locking a whole session),
 * - delayed main-thread scheduling with lifecycle/window-focus verification,
 * - single attempt per cold-launch session (`promptedThisSession`) to avoid redundant IPC.
 */
class PlayInAppReviewCoordinator(
    private val prefsName: String = DEFAULT_PREFS_NAME,
    private val logTag: String = DEFAULT_TAG,
) {
    private val mainHandler: Handler by lazy(LazyThreadSafetyMode.NONE) {
        Handler(Looper.getMainLooper())
    }

    @Volatile
    private var launchRecorded: Boolean = false

    @Volatile
    var launchCount: Int = 0
        private set

    @Volatile
    var promptedThisSession: Boolean = false
        private set

    @Volatile
    private var requestInFlight: Boolean = false

    @Volatile
    var lastInterruptAtMs: Long = 0L
        private set

    private var pendingRunnable: Runnable? = null

    /** Records one cold launch per process lifetime and updates [launchCount]. */
    fun recordLaunch(context: Context) {
        runCatching {
            if (launchRecorded) return
            launchRecorded = true
            val prefs = context.applicationContext.getSharedPreferences(prefsName, Context.MODE_PRIVATE)
            launchCount = prefs.getInt(KEY_LAUNCH_COUNT, 0) + 1
            prefs.edit().putInt(KEY_LAUNCH_COUNT, launchCount).apply()
        }.onFailure { Log.w(logTag, "recordLaunch ignored", it) }
    }

    /**
     * Marks a temporary UI interruption (interstitial/rewarded ad, paywall, promo dialog) and
     * cancels any queued review task so review never stacks directly on top of another modal.
     */
    fun markInterrupted(nowMonoMs: Long = SystemClock.elapsedRealtime()) {
        runCatching {
            lastInterruptAtMs = nowMonoMs
            cancelPending()
        }
    }

    /** Clears temporary interruption cooldown (e.g., immediately after a confirmed Pro purchase). */
    fun clearInterrupt() {
        lastInterruptAtMs = 0L
    }

    /** Cancels any pending delayed review prompt (e.g., when backgrounding or leaving screen). */
    fun cancelPending() {
        runCatching {
            val pending = pendingRunnable ?: return@runCatching
            mainHandler.removeCallbacks(pending)
            pendingRunnable = null
        }
    }

    /** Schedules a delayed Play In-App Review attempt if [canPromptNow] currently allows it. */
    fun schedulePrompt(
        context: Context,
        delayMs: Long,
        reason: String,
        canPromptNow: (Activity) -> Boolean,
    ) {
        runCatching {
            val activity = context.findActivity() ?: return@runCatching
            if (!canPromptNow(activity)) return@runCatching
            cancelPending()
            val activityRef = WeakReference(activity)
            val task = Runnable {
                pendingRunnable = null
                val act = activityRef.get() ?: return@Runnable
                if (!act.isFinishing && !act.isDestroyed && act.hasWindowFocus()) {
                    tryAutoPrompt(act, reason, canPromptNow)
                }
            }
            pendingRunnable = task
            mainHandler.postDelayed(task, delayMs.coerceAtLeast(0L))
        }.onFailure { Log.w(logTag, "schedulePrompt ignored ($reason)", it) }
    }

    private fun tryAutoPrompt(
        activity: Activity,
        reason: String,
        canPromptNow: (Activity) -> Boolean,
    ) {
        runCatching {
            if (requestInFlight || promptedThisSession || !canPromptNow(activity)) return
            requestInFlight = true
            val activityRef = WeakReference(activity)
            val manager = ReviewManagerFactory.create(activity)
            manager.requestReviewFlow().addOnCompleteListener { task ->
                requestInFlight = false
                runCatching {
                    val act = activityRef.get() ?: return@runCatching
                    if (act.isFinishing || act.isDestroyed || !act.hasWindowFocus()) return@runCatching
                    if (promptedThisSession || !canPromptNow(act)) return@runCatching
                    if (task.isSuccessful) {
                        promptedThisSession = true
                        manager.launchReviewFlow(act, task.result).addOnCompleteListener {
                            Log.i(logTag, "Play In-App Review flow finished ($reason)")
                        }
                    } else {
                        Log.w(logTag, "Play requestReviewFlow skipped ($reason)", task.exception)
                    }
                }.onFailure { Log.w(logTag, "launchReviewFlow ignored", it) }
            }
        }.onFailure {
            requestInFlight = false
            Log.w(logTag, "tryAutoPrompt ignored ($reason)", it)
        }
    }

    private tailrec fun Context.findActivity(): Activity? = when (this) {
        is Activity -> this
        is ContextWrapper -> baseContext.findActivity()
        else -> null
    }

    companion object {
        private const val DEFAULT_TAG = "PlayInAppReview"
        private const val DEFAULT_PREFS_NAME = "app_review_prefs"
        private const val KEY_LAUNCH_COUNT = "launch_count"
    }
}
