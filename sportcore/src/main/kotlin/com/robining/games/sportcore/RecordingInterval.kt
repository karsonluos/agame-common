package com.robining.games.sportcore

/**
 * Single-owner interval gate. Use monotonic milliseconds, independent of the fix timestamp.
 * Share one gate between accepted fixes and timer ticks. Mark a write before yielding.
 */
public class RecordingInterval<T : Any> {
    private var lastWrite: Long? = null
    private var candidate: T? = null

    /** Only pass positions that already passed the host's quality checks. Null suspends reuse. */
    public fun observe(sample: T?) {
        candidate = sample
    }

    public fun recorded(sample: T, elapsedMillis: Long) {
        require(elapsedMillis >= 0)
        candidate = sample
        lastWrite = elapsedMillis
    }

    /** A delayed tick may commit one point at the current time, never a backlog. */
    public fun due(intervalSeconds: Int, elapsedMillis: Long): T? {
        val start = lastWrite ?: return null
        if (intervalSeconds <= 0 || elapsedMillis < start) return null
        return candidate?.takeIf { elapsedMillis - start >= intervalSeconds * 1000L }
    }

    public fun reset() {
        lastWrite = null
        candidate = null
    }
}
