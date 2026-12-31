package com.robining.games.cnpay

import android.app.Dialog
import android.content.Context
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.Build
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import com.robining.games.ipay.IPay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

/**
 * Configuration for the built-in bottom sheet payment channel picker.
 */
public data class CnPayChannelPickerOptions(
    public val title: String? = null,
    public val subtitle: String? = null,
    public val darkTheme: Boolean? = null,
    public val cancelable: Boolean = true,
)

/**
 * Built-in bottom-sheet payment channel picker (WeChat Pay & Alipay) with crisp vector icons.
 *
 * Works on any [FragmentActivity] (Compose or View-based) without requiring a Material theme.
 * Used automatically by [CnPay] when multiple channels are available and neither `channelSelector`
 * nor `defaultChannel` is explicitly configured.
 */
public object CnPayChannelPicker {

    /**
     * Creates a [CnPayChannelSelector] that displays the bottom-sheet picker.
     */
    public fun selector(
        options: CnPayChannelPickerOptions = CnPayChannelPickerOptions(),
    ): CnPayChannelSelector = { activity, product, availableChannels ->
        show(activity, product, availableChannels, options)
    }

    /**
     * Shows the bottom-sheet payment channel picker and suspends until the user picks a channel
     * or dismisses/cancels the sheet (returning `null`).
     */
    public suspend fun show(
        activity: FragmentActivity,
        product: IPay.IProduct,
        availableChannels: List<CnPayChannel>,
        options: CnPayChannelPickerOptions = CnPayChannelPickerOptions(),
    ): CnPayChannel? {
        if (availableChannels.isEmpty()) return null
        if (availableChannels.size == 1) return availableChannels.first()

        return withContext(Dispatchers.Main.immediate) {
            if (activity.isFinishing || activity.isDestroyed) {
                return@withContext null
            }
            suspendCancellableCoroutine { continuation ->
                val resumed = AtomicBoolean(false)
                fun finishWith(channel: CnPayChannel?) {
                    if (resumed.compareAndSet(false, true) && continuation.isActive) {
                        continuation.resume(channel)
                    }
                }

                val isDark = options.darkTheme ?: isNightMode(activity)
                val isZh = isChineseLocale(activity)
                val dialog = Dialog(activity, R.style.CnPayBottomSheetDialogTheme)
                dialog.setCancelable(options.cancelable)
                dialog.setCanceledOnTouchOutside(options.cancelable)

                val root = buildSheetView(
                    context = activity,
                    channels = availableChannels,
                    options = options,
                    isDark = isDark,
                    isZh = isZh,
                    onSelect = { selected ->
                        finishWith(selected)
                        runCatching { dialog.dismiss() }
                    },
                    onCancel = {
                        finishWith(null)
                        runCatching { dialog.dismiss() }
                    },
                )
                dialog.setContentView(root)

                dialog.window?.let { window ->
                    window.setGravity(Gravity.BOTTOM)
                    window.setLayout(
                        WindowManager.LayoutParams.MATCH_PARENT,
                        WindowManager.LayoutParams.WRAP_CONTENT,
                    )
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        window.isNavigationBarContrastEnforced = false
                    }
                }

                val lifecycleObserver = object : DefaultLifecycleObserver {
                    override fun onDestroy(owner: LifecycleOwner) {
                        finishWith(null)
                        runCatching { if (dialog.isShowing) dialog.dismiss() }
                    }
                }
                activity.lifecycle.addObserver(lifecycleObserver)

                dialog.setOnDismissListener {
                    activity.lifecycle.removeObserver(lifecycleObserver)
                    finishWith(null)
                }
                dialog.setOnCancelListener {
                    finishWith(null)
                }

                continuation.invokeOnCancellation {
                    activity.runOnUiThread {
                        activity.lifecycle.removeObserver(lifecycleObserver)
                        runCatching { if (dialog.isShowing) dialog.dismiss() }
                    }
                }

                runCatching { dialog.show() }.onFailure {
                    activity.lifecycle.removeObserver(lifecycleObserver)
                    finishWith(null)
                }
            }
        }
    }

    private fun buildSheetView(
        context: Context,
        channels: List<CnPayChannel>,
        options: CnPayChannelPickerOptions,
        isDark: Boolean,
        isZh: Boolean,
        onSelect: (CnPayChannel) -> Unit,
        onCancel: () -> Unit,
    ): View {
        val sheetBgColor = if (isDark) Color.parseColor("#1C1C1E") else Color.WHITE
        val cardBgColor = if (isDark) Color.parseColor("#2C2C2E") else Color.parseColor("#F5F6F8")
        val rippleColor = if (isDark) Color.parseColor("#26FFFFFF") else Color.parseColor("#14000000")
        val titleColor = if (isDark) Color.parseColor("#F5F5F7") else Color.parseColor("#18181B")
        val subtitleColor = if (isDark) Color.parseColor("#98989F") else Color.parseColor("#71717A")
        val handleColor = if (isDark) Color.parseColor("#48484A") else Color.parseColor("#D4D4D8")

        val baseBottomPad = dp(context, 24)
        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                setColor(sheetBgColor)
                val r = dp(context, 22).toFloat()
                cornerRadii = floatArrayOf(r, r, r, r, 0f, 0f, 0f, 0f)
            }
            setPadding(dp(context, 20), dp(context, 10), dp(context, 20), baseBottomPad)
        }

        ViewCompat.setOnApplyWindowInsetsListener(container) { view, insets ->
            val navBottom = insets.getInsets(WindowInsetsCompat.Type.navigationBars()).bottom
            view.setPadding(view.paddingLeft, view.paddingTop, view.paddingRight, baseBottomPad + navBottom)
            insets
        }

        // Drag handle pill
        val handle = View(context).apply {
            layoutParams = LinearLayout.LayoutParams(dp(context, 36), dp(context, 4)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                bottomMargin = dp(context, 14)
            }
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                setColor(handleColor)
                cornerRadius = dp(context, 2).toFloat()
            }
        }
        container.addView(handle)

        // Header row: title + close button
        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
        }
        val titleView = TextView(context).apply {
            text = options.title ?: if (isZh) "选择支付方式" else "Choose Payment Method"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            setTypeface(typeface, Typeface.BOLD)
            setTextColor(titleColor)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        header.addView(titleView)

        if (options.cancelable) {
            val closeBtn = ImageView(context).apply {
                setImageResource(R.drawable.ic_cnpay_close)
                contentDescription = if (isZh) "关闭" else "Close"
                val pad = dp(context, 6)
                setPadding(pad, pad, pad, pad)
                layoutParams = LinearLayout.LayoutParams(dp(context, 32), dp(context, 32))
                background = RippleDrawable(
                    ColorStateList.valueOf(rippleColor),
                    null,
                    GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(Color.WHITE)
                    },
                )
                setOnClickListener { onCancel() }
            }
            header.addView(closeBtn)
        }
        container.addView(header)

        // Optional subtitle
        val subtitleText = options.subtitle?.takeIf { it.isNotBlank() }
        if (subtitleText != null) {
            val subView = TextView(context).apply {
                text = subtitleText
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setTextColor(subtitleColor)
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT,
                ).apply {
                    topMargin = dp(context, 4)
                }
            }
            container.addView(subView)
        }

        // Spacer before channel list
        container.addView(View(context).apply {
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(context, 16))
        })

        // Channel option rows
        channels.forEachIndexed { index, channel ->
            val row = buildChannelRow(
                context = context,
                channel = channel,
                isZh = isZh,
                cardBgColor = cardBgColor,
                rippleColor = rippleColor,
                titleColor = titleColor,
                subtitleColor = subtitleColor,
                onClick = { onSelect(channel) },
            )
            if (index > 0) {
                (row.layoutParams as LinearLayout.LayoutParams).topMargin = dp(context, 12)
            }
            container.addView(row)
        }

        return container
    }

    private fun buildChannelRow(
        context: Context,
        channel: CnPayChannel,
        isZh: Boolean,
        cardBgColor: Int,
        rippleColor: Int,
        titleColor: Int,
        subtitleColor: Int,
        onClick: () -> Unit,
    ): View {
        val iconRes = when (channel) {
            CnPayChannel.WECHAT -> R.drawable.ic_cnpay_wechat
            CnPayChannel.ALIPAY -> R.drawable.ic_cnpay_alipay
        }
        val label = when (channel) {
            CnPayChannel.WECHAT -> if (isZh) "微信支付" else "WeChat Pay"
            CnPayChannel.ALIPAY -> if (isZh) "支付宝" else "Alipay"
        }
        val desc = when (channel) {
            CnPayChannel.WECHAT -> if (isZh) "安全便捷，支持微信零钱与银行卡" else "Pay quickly with WeChat"
            CnPayChannel.ALIPAY -> if (isZh) "支持余额、银行卡及花呗" else "Pay quickly with Alipay"
        }

        val cardShape = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            setColor(cardBgColor)
            cornerRadius = dp(context, 14).toFloat()
        }
        val maskShape = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            setColor(Color.WHITE)
            cornerRadius = dp(context, 14).toFloat()
        }

        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            isClickable = true
            isFocusable = true
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
            )
            background = RippleDrawable(ColorStateList.valueOf(rippleColor), cardShape, maskShape)
            setPadding(dp(context, 16), dp(context, 14), dp(context, 14), dp(context, 14))
            setOnClickListener { onClick() }

            addView(ImageView(context).apply {
                setImageResource(iconRes)
                scaleType = ImageView.ScaleType.FIT_CENTER
                layoutParams = LinearLayout.LayoutParams(dp(context, 36), dp(context, 36))
            })

            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginStart = dp(context, 14)
                    marginEnd = dp(context, 8)
                }
                addView(TextView(context).apply {
                    text = label
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 15.5f)
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(titleColor)
                })
                addView(TextView(context).apply {
                    text = desc
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
                    setTextColor(subtitleColor)
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                    ).apply {
                        topMargin = dp(context, 2)
                    }
                })
            })

            addView(ImageView(context).apply {
                setImageResource(R.drawable.ic_cnpay_chevron_right)
                layoutParams = LinearLayout.LayoutParams(dp(context, 18), dp(context, 18))
            })
        }
    }

    private fun isNightMode(context: Context): Boolean {
        val mode = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
        return mode == Configuration.UI_MODE_NIGHT_YES
    }

    private fun isChineseLocale(context: Context): Boolean {
        val locale: Locale = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            context.resources.configuration.locales[0]
        } else {
            @Suppress("DEPRECATION")
            context.resources.configuration.locale
        }
        return locale.language.equals("zh", ignoreCase = true)
    }

    private fun dp(context: Context, value: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            context.resources.displayMetrics,
        ).toInt()
    }
}
