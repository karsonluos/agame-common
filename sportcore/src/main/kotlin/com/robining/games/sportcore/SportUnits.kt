package com.robining.games.sportcore

/** Keep display ratios separate from exact distances used for thresholds and recording. */
public object SportUnits {
    public const val METERS_PER_KM: Double = 1000.0
    public const val METERS_PER_MILE: Double = 1609.344
    public const val METERS_PER_NAUTICAL_MILE: Double = 1852.0
    public const val METERS_PER_FOOT: Double = 0.3048
    public const val KPH_PER_MPS: Double = 3.6
    public const val MPH_PER_MPS: Double = 2.236936292
    public const val KNOTS_PER_MPS: Double = 1.943844492
    public const val DISPLAY_MPH_PER_KPH: Double = 0.621371
    public const val DISPLAY_KNOTS_PER_KPH: Double = 0.539957
    public const val DISPLAY_FEET_PER_METER: Double = 3.2808399

    /** Callers decide whether to truncate or round fractional seconds. */
    public fun paceSeconds(meters: Double, seconds: Double, unitMeters: Double = METERS_PER_KM): Double {
        if (!meters.isFinite() || meters <= 0 || !seconds.isFinite() || seconds < 0 ||
            !unitMeters.isFinite() || unitMeters <= 0) return 0.0
        return seconds / (meters / unitMeters)
    }
}

/** Speed labels and factors. Keep full precision for thresholds and historical display precision for dials. */
public enum class SportSpeedScale(
    public val symbol: String,
    private val divisor: Double,
    public val displayRatio: Double,
) {
    KPH("km/h", 1.0, 1.0),
    MPH("mph", 1.609344, SportUnits.DISPLAY_MPH_PER_KPH),
    KNOTS("kn", 1.852, SportUnits.DISPLAY_KNOTS_PER_KPH),
    MPS("m/s", SportUnits.KPH_PER_MPS, 1.0 / SportUnits.KPH_PER_MPS);

    public val exactRatio: Double get() = 1.0 / divisor

    public fun fromKph(kph: Double): Double = kph / divisor

    public fun displayValue(kph: Double): Double =
        if (this == MPS) fromKph(kph) else kph * displayRatio
}
