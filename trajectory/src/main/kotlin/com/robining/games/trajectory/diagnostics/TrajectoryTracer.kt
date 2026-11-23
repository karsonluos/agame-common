package com.robining.games.trajectory.diagnostics

/**
 * Optional diagnostic sink injected into trajectory processors and speed fusion.
 * Defaults to [NONE], incurring no formatting work when disabled.
 */
public fun interface TrajectoryTracer {
    public fun trace(tag: String, message: () -> String)

    public companion object {
        public val NONE: TrajectoryTracer = TrajectoryTracer { _, _ -> }
    }
}
