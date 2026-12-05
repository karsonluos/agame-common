package com.robining.games.sportui.camera

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class SportWatermarkStyle {
    NONE,
    TIME_LOCATION,
    ATTENDANCE,
    PROJECT,
    FEATURE,
}

data class SportWatermarkContext(
    val date: Date = Date(),
    val address: String = "",
    val altitudeMeters: Double = 0.0,
    val speedMps: Double = 0.0,
    val latitude: Double = 0.0,
    val longitude: Double = 0.0,
)

data class SportWatermarkCameraLabels(
    val styleNone: String,
    val styleTimeLocation: String,
    val styleAttendance: String,
    val styleProject: String,
    val styleFeature: String,
    val attendanceTitle: String,
    val projectTitle: String,
    val rowTime: String,
    val rowPlace: String,
    val rowAltitude: String,
    val rowSpeed: String,
    val rowCoord: String,
    val selectScene: String,
    val cameraUnavailable: String,
    val cameraPermissionMessage: String,
    val openSettings: String,
    val savedToast: String,
    val saveFailedToast: String,
    val locatingText: String,
    val closeContentDescription: String,
    val flipCameraContentDescription: String,
) {
    fun titleFor(style: SportWatermarkStyle): String = when (style) {
        SportWatermarkStyle.NONE -> styleNone
        SportWatermarkStyle.TIME_LOCATION -> styleTimeLocation
        SportWatermarkStyle.ATTENDANCE -> styleAttendance
        SportWatermarkStyle.PROJECT -> styleProject
        SportWatermarkStyle.FEATURE -> styleFeature
    }
}

/**
 * 实时预览与原图烧录共用的水印 View（对齐 iOS `WMCameraWatermark` 与鸿蒙 `SportWatermarkCameraView`）：
 * 同一套排版既可放进 Compose 做实时拖动预览，也可按照片原始像素宽度重新 layout 后直接 draw 到 Canvas 烧录。
 */
class SportWatermarkView(context: Context) : LinearLayout(context) {

    private var lastSignature = ""

    /** 由外层注入：报告相对上一次触摸点的屏幕位移 (dx, dy)，用于平滑拖动水印。 */
    var onDrag: ((Float, Float) -> Unit)? = null

    /** 使用屏幕绝对坐标 rawX/rawY 避免 View 平移导致的坐标系反馈抖动。 */
    private var lastRawX = 0f
    private var lastRawY = 0f

    init {
        orientation = VERTICAL
        gravity = Gravity.START
        setWillNotDraw(false)
        isClickable = true
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                lastRawX = event.rawX
                lastRawY = event.rawY
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                onDrag?.invoke(event.rawX - lastRawX, event.rawY - lastRawY)
                lastRawX = event.rawX
                lastRawY = event.rawY
                return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                performClick()
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun performClick(): Boolean {
        super.performClick()
        return true
    }

    fun render(
        style: SportWatermarkStyle,
        ctx: SportWatermarkContext,
        designWidthPx: Int,
        labels: SportWatermarkCameraLabels,
    ) {
        val signature = buildString {
            append(style); append('|'); append(designWidthPx)
            append('|'); append(ctx.date.time / 1000L)
            append('|'); append(ctx.address)
            append('|'); append(ctx.altitudeMeters); append('|'); append(ctx.speedMps)
            append('|'); append(ctx.latitude); append('|'); append(ctx.longitude)
            append('|'); append(labels.attendanceTitle); append('|'); append(labels.projectTitle)
        }
        if (signature == lastSignature) return
        lastSignature = signature
        removeAllViews()
        layoutParams = ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
        )
        if (style == SportWatermarkStyle.NONE || designWidthPx <= 0) {
            setPadding(0, 0, 0, 0)
            background = null
            return
        }
        val scale = designWidthPx / 390f
        when (style) {
            SportWatermarkStyle.TIME_LOCATION -> buildTimeLocation(ctx, scale)
            SportWatermarkStyle.ATTENDANCE -> buildCard(ctx, scale, labels.attendanceTitle, bigTime = true, rows = null)
            SportWatermarkStyle.PROJECT -> buildCard(ctx, scale, labels.projectTitle, bigTime = false, rows = projectRows(ctx, labels))
            SportWatermarkStyle.FEATURE -> buildCard(ctx, scale, null, bigTime = false, rows = featureRows(ctx, labels))
            SportWatermarkStyle.NONE -> Unit
        }
        requestLayout()
        invalidate()
    }

    private fun buildTimeLocation(ctx: SportWatermarkContext, scale: Float) {
        setPadding((4 * scale).toInt(), 0, 0, 0)
        background = null
        val contentWidth = (320 * scale).toInt()
        val time = label(formatDate(ctx.date, "HH:mm"), 58f * scale, Typeface.BOLD)
        time.tag = TAG_TIME
        add(time, contentWidth)
        val date = label(formatDate(ctx.date, "yyyy-MM-dd EEEE"), 15f * scale, Typeface.BOLD)
        date.tag = TAG_DATE
        add(date, contentWidth)
        if (ctx.address.isNotBlank()) {
            val address = label(ctx.address, 13f * scale, Typeface.NORMAL)
            address.maxLines = 2
            address.ellipsize = TextUtils.TruncateAt.END
            add(address, contentWidth)
        }
    }

    private fun buildCard(
        ctx: SportWatermarkContext,
        scale: Float,
        title: String?,
        bigTime: Boolean,
        rows: List<String>?,
    ) {
        val inner = (12 * scale).toInt()
        val contentWidth = (300 * scale).toInt()
        setPadding(inner, inner, inner, inner)
        background = GradientDrawable().apply {
            setColor(Color.argb(115, 0, 0, 0))
            cornerRadius = 10 * scale
        }
        if (!title.isNullOrBlank()) {
            add(label(title, 16f * scale, Typeface.BOLD), contentWidth)
        }
        if (bigTime) {
            val time = label(formatDate(ctx.date, "HH:mm"), 40f * scale, Typeface.BOLD)
            time.tag = TAG_TIME
            add(time, contentWidth)
            val date = label(formatDate(ctx.date, "yyyy-MM-dd EEEE"), 13f * scale, Typeface.NORMAL)
            date.tag = TAG_DATE
            add(date, contentWidth)
        }
        rows?.forEach { line ->
            val row = label(line, 12f * scale, Typeface.NORMAL)
            row.maxLines = 2
            row.ellipsize = TextUtils.TruncateAt.END
            add(row, contentWidth)
        }
    }

    private fun add(view: TextView, width: Int) {
        view.layoutParams = LayoutParams(width, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = (3 * (width / 300f)).toInt().coerceAtLeast(1)
        }
        addView(view)
    }

    private fun label(text: String, sizePx: Float, style: Int): TextView = TextView(context).apply {
        this.text = text
        setTextColor(Color.WHITE)
        setTextSize(TypedValue.COMPLEX_UNIT_PX, sizePx)
        typeface = Typeface.create(Typeface.DEFAULT, style)
        includeFontPadding = false
        setShadowLayer(1f, 0f, 1f, Color.argb(153, 0, 0, 0))
        maxLines = 2
    }

    private fun formatDate(date: Date, pattern: String): String =
        SimpleDateFormat(pattern, Locale.getDefault()).format(date)

    private fun projectRows(ctx: SportWatermarkContext, labels: SportWatermarkCameraLabels): List<String> = listOf(
        "${labels.rowTime}：${formatDate(ctx.date, "yyyy-MM-dd HH:mm")}",
        "${labels.rowPlace}：${ctx.address.ifBlank { "--" }}",
        "${labels.rowAltitude}：${String.format(Locale.US, "%.0f m", ctx.altitudeMeters)}",
        "${labels.rowCoord}：${String.format(Locale.US, "%.5f, %.5f", ctx.latitude, ctx.longitude)}",
    )

    private fun featureRows(ctx: SportWatermarkContext, labels: SportWatermarkCameraLabels): List<String> = buildList {
        add("${labels.rowAltitude}：${String.format(Locale.US, "%.0f m", ctx.altitudeMeters)}")
        add("${labels.rowSpeed}：${String.format(Locale.US, "%.1f km/h", ctx.speedMps * 3.6)}")
        add("${labels.rowCoord}：${String.format(Locale.US, "%.5f, %.5f", ctx.latitude, ctx.longitude)}")
        if (ctx.address.isNotBlank()) add(ctx.address)
    }

    companion object {
        const val TAG_TIME = 9901
        const val TAG_DATE = 9902
    }
}
