package com.robining.games.sportcore

/** Map taps keep the current viewport. Only explicit requests may prompt for an upgrade. */
public enum class AltitudeSource {
    AUTOMATIC, MAP, INPUT, CURRENT, MARKER;

    public fun zoom(initial: Double = 13.5, focus: Double = 15.5): Double? = when (this) {
        MAP -> null
        AUTOMATIC -> initial
        else -> focus
    }

    public val promptOnLimit: Boolean get() = this != AUTOMATIC
}

/** One instance per owner. Serialize actions and completions on the same dispatcher. */
public class AltitudeQueryController {
    private var sequence = 0L
    private var pending = false

    public val generation: Long get() = sequence

    public fun begin(): Long {
        pending = true
        return ++sequence
    }

    public fun invalidate() {
        sequence++
        pending = false
    }

    /** Remains true after completion for associated async map marker updates. */
    public fun isCurrent(id: Long): Boolean = id > 0 && id == sequence

    /** Only the latest request can commit. Put side effects such as charging here. */
    public fun complete(id: Long, meters: Double?, commit: (Double?) -> Unit): Boolean {
        if (!pending || !isCurrent(id)) return false
        pending = false
        commit(meters?.takeIf { it.isFinite() })
        return true
    }

    public companion object {
        private val decimal = Regex("""[+-]?(?:\d+(?:\.\d*)?|\.\d+)(?:[eE][+-]?\d+)?""")

        /** Decimal degrees only. Bounds depend on the axis and are checked by validPoint. */
        public fun parseCoordinate(text: String): Double? =
            text.trim().takeIf(decimal::matches)?.toDoubleOrNull()?.takeIf { it.isFinite() }

        public fun validPoint(latitude: Double, longitude: Double): Boolean =
            latitude in -90.0..90.0 && longitude in -180.0..180.0
    }
}
