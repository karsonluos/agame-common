package com.robining.games.frame.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import android.util.Log
import androidx.annotation.DrawableRes
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat

/**
 * 前台服务通知渠道配置（API 26+ 自动创建，低版本自动跳过）。
 */
data class ForegroundNotificationChannelConfig(
    val id: String,
    val name: String,
    val description: String = "",
    val importance: Int = NotificationManager.IMPORTANCE_LOW,
    val showBadge: Boolean = false,
    val lockscreenVisibility: Int = NotificationCompat.VISIBILITY_PUBLIC,
)

/**
 * 前台服务通知展示行为与样式配置。
 *
 * 默认值取三端最佳实践：
 * - [immediateDisplay] 默认 true（Android 12+ 立即显示，避免系统 10 秒延迟）
 * - [onlyAlertOnce] / [ongoing] 默认 true，[showWhen] 默认 false
 * - [category] / [priority] / [visibility] / [useBigTextStyle] 均可按业务覆盖
 */
data class ForegroundNotificationStyleConfig(
    val category: String = NotificationCompat.CATEGORY_SERVICE,
    val priority: Int = NotificationCompat.PRIORITY_LOW,
    val visibility: Int = NotificationCompat.VISIBILITY_PUBLIC,
    val immediateDisplay: Boolean = true,
    val useBigTextStyle: Boolean = true,
    val ongoing: Boolean = true,
    val onlyAlertOnce: Boolean = true,
    val showWhen: Boolean = false,
)

/**
 * 可选的 PARTIAL_WAKE_LOCK 配置。
 * 启用后在 [AppForegroundService.promoteToForeground] 时自动持锁，
 * 在 [AppForegroundService.removeForegroundNotification] 与 [AppForegroundService.onDestroy] 时自动安全释放。
 */
data class ForegroundWakeLockConfig(
    val tag: String,
    val timeoutMillis: Long = DEFAULT_TIMEOUT_MILLIS,
    val autoManageWithForeground: Boolean = true,
) {
    companion object {
        const val DEFAULT_TIMEOUT_MILLIS: Long = 24L * 60L * 60L * 1000L
    }
}

/**
 * 前台服务整体配置项。业务子类只需声明一份配置即可驱动通知渠道、样式、FGS 类型与唤醒锁。
 */
data class ForegroundServiceConfig(
    val notificationId: Int,
    val channel: ForegroundNotificationChannelConfig,
    val foregroundServiceTypeFlags: Int = 0,
    val style: ForegroundNotificationStyleConfig = ForegroundNotificationStyleConfig(),
    val wakeLock: ForegroundWakeLockConfig? = null,
)

/**
 * 前台服务通知内容快照。
 */
data class ForegroundNotificationContent(
    @DrawableRes val smallIcon: Int,
    val title: String,
    val text: String = "",
    val subtext: String? = null,
    val contentIntent: PendingIntent? = null,
    val deleteIntent: PendingIntent? = null,
)

/**
 * 通用配置驱动的前台服务基类。
 *
 * 统一封装：
 * 1. API 26+ 通知渠道创建与样式配置（含 Android 12+ 立即展示 `FOREGROUND_SERVICE_IMMEDIATE`）
 * 2. API 29+/34+ 前台服务类型兼容提升与安全异常兜底
 * 3. 首次前台化与后续通知更新共用同一构建管道，避免行为标记漂移
 * 4. 可选的 `PARTIAL_WAKE_LOCK` 自动托管与生命周期释放
 *
 * 业务子类仅需提供 [foregroundServiceConfig] 与 [foregroundNotificationContent]，
 * 如需动态切换 FGS 类型（如计步/定位混用）可覆写 [resolveForegroundServiceTypeFlags]，
 * 如需自定义按钮/进度条等扩展字段可覆写 [configureForegroundNotification]。
 */
abstract class AppForegroundService : Service() {

    protected abstract val foregroundServiceConfig: ForegroundServiceConfig

    protected abstract fun foregroundNotificationContent(): ForegroundNotificationContent

    /**
     * 动态解析本次前台化使用的 foregroundServiceType flags（默认读取配置项）。
     */
    protected open fun resolveForegroundServiceTypeFlags(): Int =
        foregroundServiceConfig.foregroundServiceTypeFlags

    /**
     * 通知构建扩展钩子（例如追加 Action 按钮、进度条、自定义颜色等）。
     */
    protected open fun configureForegroundNotification(builder: NotificationCompat.Builder) = Unit

    @Volatile
    private var _isInForeground: Boolean = false
    val isInForeground: Boolean
        get() = _isInForeground

    private var managedWakeLock: PowerManager.WakeLock? = null

    override fun onCreate() {
        super.onCreate()
        createForegroundNotificationChannel()
    }

    override fun onDestroy() {
        releaseManagedWakeLock()
        _isInForeground = false
        super.onDestroy()
    }

    /**
     * 将服务提升至前台并展示常驻通知。
     * 若配置了 [ForegroundWakeLockConfig] 且 `autoManageWithForeground = true`，同步持锁。
     *
     * @return 是否成功进入前台态；发生权限或系统限制异常时返回 false 并记日志，不崩溃。
     */
    protected fun promoteToForeground(
        contentOverride: ForegroundNotificationContent? = null,
    ): Boolean {
        val config = foregroundServiceConfig
        createForegroundNotificationChannel()
        if (config.wakeLock?.autoManageWithForeground == true) {
            acquireManagedWakeLock(config.wakeLock)
        }
        return try {
            val typeFlags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                resolveForegroundServiceTypeFlags()
            } else {
                0
            }
            ServiceCompat.startForeground(
                this,
                config.notificationId,
                buildForegroundNotification(contentOverride),
                typeFlags,
            )
            _isInForeground = true
            true
        } catch (error: Exception) {
            if (config.wakeLock?.autoManageWithForeground == true) {
                releaseManagedWakeLock()
            }
            Log.e(javaClass.simpleName, "Unable to promote foreground service", error)
            false
        }
    }

    /**
     * 刷新常驻通知内容（与首次前台化共用同一构建逻辑，保持行为标记一致）。
     */
    protected fun updateForegroundNotification(
        contentOverride: ForegroundNotificationContent? = null,
    ) {
        val manager = getSystemService(NOTIFICATION_SERVICE) as? NotificationManager ?: return
        runCatching {
            manager.notify(
                foregroundServiceConfig.notificationId,
                buildForegroundNotification(contentOverride),
            )
        }.onFailure { error ->
            Log.w(javaClass.simpleName, "Unable to update foreground notification", error)
        }
    }

    /**
     * 退出前台态并按需移除通知；若启用了自动托管唤醒锁则同步释放。
     */
    protected fun removeForegroundNotification(removeNotification: Boolean = true) {
        val flags = if (removeNotification) {
            ServiceCompat.STOP_FOREGROUND_REMOVE
        } else {
            ServiceCompat.STOP_FOREGROUND_DETACH
        }
        runCatching {
            ServiceCompat.stopForeground(this, flags)
        }.onFailure { error ->
            Log.w(javaClass.simpleName, "Unable to stop foreground state", error)
        }
        _isInForeground = false
        if (foregroundServiceConfig.wakeLock?.autoManageWithForeground == true) {
            releaseManagedWakeLock()
        }
    }

    /**
     * 手动持有配置好的 PARTIAL_WAKE_LOCK（适用于 `autoManageWithForeground = false` 场景）。
     */
    protected fun acquireManagedWakeLock(
        config: ForegroundWakeLockConfig? = foregroundServiceConfig.wakeLock,
    ) {
        val wakeConfig = config ?: return
        val powerManager = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
        runCatching {
            val lock = managedWakeLock ?: powerManager
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, wakeConfig.tag)
                .apply { setReferenceCounted(false) }
                .also { managedWakeLock = it }
            if (wakeConfig.timeoutMillis > 0L) {
                lock.acquire(wakeConfig.timeoutMillis)
            } else {
                lock.acquire()
            }
        }.onFailure { error ->
            Log.w(javaClass.simpleName, "Unable to acquire wake lock", error)
        }
    }

    /**
     * 安全释放托管的 PARTIAL_WAKE_LOCK。
     */
    protected fun releaseManagedWakeLock() {
        runCatching {
            if (managedWakeLock?.isHeld == true) {
                managedWakeLock?.release()
            }
        }.onFailure { error ->
            Log.w(javaClass.simpleName, "Unable to release wake lock", error)
        }
    }

    protected fun buildForegroundNotification(
        contentOverride: ForegroundNotificationContent? = null,
    ): Notification {
        val config = foregroundServiceConfig
        val style = config.style
        val content = contentOverride ?: foregroundNotificationContent()
        val builder = NotificationCompat.Builder(this, config.channel.id)
            .setSmallIcon(content.smallIcon)
            .setContentTitle(content.title)
            .apply {
                if (content.subtext != null) {
                    setSubText(content.subtext)
                }
                if (content.text.isNotEmpty()) {
                    setContentText(content.text)
                    if (style.useBigTextStyle) {
                        setStyle(NotificationCompat.BigTextStyle().bigText(content.text))
                    }
                }
            }
            .setContentIntent(content.contentIntent)
            .setDeleteIntent(content.deleteIntent)
            .setCategory(style.category)
            .setVisibility(style.visibility)
            .setOngoing(style.ongoing)
            .setOnlyAlertOnce(style.onlyAlertOnce)
            .setShowWhen(style.showWhen)
            .setPriority(style.priority)
        if (style.immediateDisplay) {
            builder.setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
        }
        configureForegroundNotification(builder)
        return builder.build()
    }

    private fun createForegroundNotificationChannel() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = getSystemService(NOTIFICATION_SERVICE) as? NotificationManager ?: return
        val channelConfig = foregroundServiceConfig.channel
        manager.createNotificationChannel(
            NotificationChannel(
                channelConfig.id,
                channelConfig.name,
                channelConfig.importance,
            ).apply {
                description = channelConfig.description
                setShowBadge(channelConfig.showBadge)
                lockscreenVisibility = channelConfig.lockscreenVisibility
            },
        )
    }

    companion object {
        /**
         * 统一封装前台服务启动入口（自动兼容 API 26+ `startForegroundService` 与异常兜底）。
         */
        fun startForegroundCompat(context: Context, intent: Intent): Boolean = try {
            ContextCompat.startForegroundService(context, intent)
            true
        } catch (error: Exception) {
            Log.e("AppForegroundService", "Unable to start foreground service", error)
            false
        }
    }
}
