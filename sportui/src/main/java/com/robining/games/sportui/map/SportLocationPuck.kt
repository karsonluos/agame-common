package com.robining.games.sportui.map

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import com.robining.games.map.MapCoordinate
import com.robining.games.map.MapMarker
import com.robining.games.map.MapMarkerIcon
import com.robining.games.sportui.R
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt

/** Signal-strength tier for the heading beam cone (mirrors iOS GPSSignalStrength). */
enum class SportHeadingBeamTier {
    STRONG,
    MIDDLE,
    WEAK,
}

/**
 * Shared user-location map markers (blue dot + direction triangle + accuracy heading beam)
 * bundled in `:sportui` so every app renders consistent, 3D-perspective-aware location pucks.
 */
object SportLocationPuck {
    const val ID_BEAM = "sportui-user-heading-beam"
    const val ID_HEADING = "sportui-user-heading"
    const val ID_PUCK = "sportui-user-puck"

    private const val DEFAULT_ICON_SCALE = 0.65f
    private const val BEAM_SIDE = 128f
    private const val BEAM_APEX_GAP = 2f
    private const val BEAM_RADIUS = 46f
    private const val BEAM_HALF_ANGLE = 28f

    private val beamCache = mutableMapOf<Pair<SportHeadingBeamTier, Int>, Bitmap>()
    private val iconCache = mutableMapOf<Triple<Int, Int, Int>, Bitmap>()

    fun tierFor(accuracyMeters: Float?, headingAvailable: Boolean): SportHeadingBeamTier {
        if (!headingAvailable) return SportHeadingBeamTier.WEAK
        val accuracy = accuracyMeters ?: return SportHeadingBeamTier.STRONG
        if (!accuracy.isFinite() || accuracy > 40f) return SportHeadingBeamTier.WEAK
        return if (accuracy <= 20f) SportHeadingBeamTier.STRONG else SportHeadingBeamTier.MIDDLE
    }

    fun rotationDegrees(heading: Double, cameraBearing: Double): Double =
        ((heading - cameraBearing + 360.0) % 360.0 + 360.0) % 360.0

    /** Builds the full user-location marker stack: accuracy beam + bearing arrow + blue dot. */
    fun markers(
        context: Context,
        coordinate: MapCoordinate,
        headingDegrees: Double,
        headingAvailable: Boolean,
        cameraBearing: Double,
        accuracyMeters: Float? = null,
        pitchDegrees: Double = 0.0,
        iconScale: Float = DEFAULT_ICON_SCALE,
    ): List<MapMarker> {
        val validHeading = headingAvailable && headingDegrees.isFinite()
        val normalizedHeading = if (validHeading) ((headingDegrees % 360.0) + 360.0) % 360.0 else null
        val screenRotation = normalizedHeading?.let { rotationDegrees(it, cameraBearing) } ?: 0.0

        return buildList {
            if (normalizedHeading != null) {
                add(
                    MapMarker(
                        id = ID_BEAM,
                        coordinate = coordinate,
                        icon = MapMarkerIcon.BitmapImage(beamBitmap(tierFor(accuracyMeters, true), pitchDegrees)),
                        size = 1.0,
                        rotationDegrees = screenRotation,
                        mapBearingDegrees = normalizedHeading,
                        zIndex = -1f,
                    ),
                )
                rasterizeDrawable(context, R.drawable.sportui_map_location_bearing, iconScale)?.let { bmp ->
                    add(
                        MapMarker(
                            id = ID_HEADING,
                            coordinate = coordinate,
                            icon = MapMarkerIcon.BitmapImage(bmp),
                            rotationDegrees = screenRotation,
                            mapBearingDegrees = normalizedHeading,
                            zIndex = 10f,
                        ),
                    )
                }
            }
            rasterizeDrawable(context, R.drawable.sportui_map_location_dot, iconScale)?.let { bmp ->
                add(
                    MapMarker(
                        id = ID_PUCK,
                        coordinate = coordinate,
                        icon = MapMarkerIcon.BitmapImage(bmp),
                        zIndex = 11f,
                    ),
                )
            }
        }
    }

    /** Builds a single static blue-dot marker (e.g. for altitude query / selected point). */
    fun pointMarker(
        context: Context,
        coordinate: MapCoordinate,
        id: String = "selected-point",
        iconScale: Float = DEFAULT_ICON_SCALE,
        zIndex: Float = 11f,
    ): MapMarker? = rasterizeDrawable(context, R.drawable.sportui_map_location_dot, iconScale)?.let { bmp ->
        MapMarker(
            id = id,
            coordinate = coordinate,
            icon = MapMarkerIcon.BitmapImage(bmp),
            zIndex = zIndex,
        )
    }

    private fun rasterizeDrawable(context: Context, resId: Int, scale: Float): Bitmap? {
        val densityBucket = (context.resources.displayMetrics.density * 100f).roundToInt()
        val scaleBucket = (scale * 100f).roundToInt().coerceIn(10, 400)
        val key = Triple(resId, densityBucket, scaleBucket)
        iconCache[key]?.takeUnless { it.isRecycled }?.let { return it }
        val drawable = ContextCompat.getDrawable(context, resId) ?: return null
        val w = (drawable.intrinsicWidth * scale).roundToInt().coerceAtLeast(1)
        val h = (drawable.intrinsicHeight * scale).roundToInt().coerceAtLeast(1)
        return drawable.toBitmap(width = w, height = h).also { iconCache[key] = it }
    }

    private fun beamBitmap(tier: SportHeadingBeamTier, pitchDegrees: Double): Bitmap {
        val pitchBucket = pitchDegrees.coerceIn(0.0, 90.0).roundToInt()
        val key = tier to pitchBucket
        return beamCache[key]?.takeUnless { it.isRecycled }
            ?: createBeamBitmap(tier, pitchBucket.toDouble()).also { beamCache[key] = it }
    }

    private fun createBeamBitmap(tier: SportHeadingBeamTier, pitchDegrees: Double): Bitmap {
        val size = BEAM_SIDE.roundToInt()
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)

        val (red, green, blue) = when (tier) {
            SportHeadingBeamTier.STRONG -> Triple(0, 122, 255)
            SportHeadingBeamTier.MIDDLE -> Triple(255, 149, 0)
            SportHeadingBeamTier.WEAK -> Triple(255, 59, 48)
        }

        val apexX = BEAM_SIDE / 2f
        val apexY = BEAM_SIDE / 2f - BEAM_APEX_GAP
        val verticalScale = max(cos(Math.toRadians(pitchDegrees)), 0.15).toFloat()

        canvas.save()
        canvas.translate(BEAM_SIDE / 2f, BEAM_SIDE / 2f)
        canvas.scale(1f, verticalScale)
        canvas.translate(-BEAM_SIDE / 2f, -BEAM_SIDE / 2f)

        paint.shader = RadialGradient(
            apexX,
            apexY,
            BEAM_RADIUS,
            intArrayOf(
                alphaColor(0.06f, red, green, blue),
                alphaColor(0.42f, red, green, blue),
                alphaColor(0.10f, red, green, blue),
                alphaColor(0f, red, green, blue),
            ),
            floatArrayOf(0f, 0.50f, 0.85f, 1f),
            Shader.TileMode.CLAMP,
        )

        val path = Path()
        path.moveTo(apexX, apexY)
        path.arcTo(
            RectF(apexX - BEAM_RADIUS, apexY - BEAM_RADIUS, apexX + BEAM_RADIUS, apexY + BEAM_RADIUS),
            -90f - BEAM_HALF_ANGLE,
            BEAM_HALF_ANGLE * 2f,
            false,
        )
        path.close()
        canvas.drawPath(path, paint)
        canvas.restore()
        return bitmap
    }

    private fun alphaColor(alpha: Float, red: Int, green: Int, blue: Int): Int =
        Color.argb((alpha * 255f).roundToInt(), red, green, blue)
}
