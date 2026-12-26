package com.robining.games.diaglog

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Process
import android.os.StatFs
import android.util.Log
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.PrintWriter
import java.io.StringWriter
import java.nio.charset.StandardCharsets
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

public data class DiagLogConfig(
    /** 收件邮箱列表（邮件发送时自动填充 `Intent.EXTRA_EMAIL`）。 */
    public val recipientEmails: List<String> = emptyList(),
    /** 邮件主题前缀，例如 `[诊断日志]`。 */
    public val subjectPrefix: String = "[诊断日志]",
    /** 手动开启后的默认采集有效期（默认 24 小时，到期自动关闭防止长期写盘）。 */
    public val defaultDurationMillis: Long = 24L * 60L * 60L * 1000L,
    /** 单个滚动日志文件上限（默认 2 MB）。 */
    public val maxFileBytes: Long = 2L * 1024L * 1024L,
    /** 滚动日志文件最大保留份数（默认 5 份，总上限 10 MB）。 */
    public val maxFiles: Int = 5,
    /** 设备分区可用空间低于此阈值时自动暂停写盘，防止耗尽宿主应用存储（默认 50 MB）。 */
    public val minFreeStorageBytes: Long = DiagLogRingStore.DEFAULT_MIN_FREE_STORAGE_BYTES,
    /** 关闭状态时内存环形缓冲保留行数（默认 200 行，开启采集时自动补写进文件，导出时亦会附带）。 */
    public val memoryBufferLines: Int = 200,
    /** 导出 ZIP 时是否附带当前进程 logcat 快照（无需任何敏感权限）。 */
    public val includeProcessLogcat: Boolean = true,
    /** 附加进程 logcat 最大抓取行数。 */
    public val maxLogcatLines: Int = 4000,
    /** 是否捕获开启期间的未处理崩溃堆栈到 `crash_last.txt`。 */
    public val captureUncaughtCrash: Boolean = true,
    /** 是否同步镜像输出到 Android `Log`（默认关闭，调试构建可设为 `BuildConfig.DEBUG`）。 */
    public val mirrorToLogcat: Boolean = false,
    /** 导出时注入的自定义业务状态快照（如地图引擎、当前账号脱敏 ID、模式状态等）。 */
    public val extraMetadataProvider: () -> Map<String, String> = { emptyMap() },
    /** 自定义日志脱敏器。 */
    public val customSanitizers: List<(String) -> String> = emptyList(),
)

public data class DiagLogStatus(
    public val initialized: Boolean = false,
    public val enabled: Boolean = false,
    public val enabledUntilEpochMs: Long = 0L,
    public val remainingMillis: Long = 0L,
    public val totalBytes: Long = 0L,
    public val hasCrashLog: Boolean = false,
)

public sealed interface DiagLogExportResult {
    public data object EmailLaunched : DiagLogExportResult
    public data object ShareFallbackLaunched : DiagLogExportResult
    public data class Failed(public val reason: String, public val cause: Throwable? = null) : DiagLogExportResult
}

/**
 * Opt-in user diagnostic log collector and ZIP / email exporter.
 *
 * Stability-first design:
 * - Zero disk I/O, zero regex sanitization, and zero stack-trace formatting on the caller/UI thread.
 * - All formatting, redaction, and file I/O execute on a dedicated low-priority daemon thread.
 * - Hard caps on single-line length, queue depth (drop-oldest, non-blocking), rotating disk size,
 *   and partition free-space safety floor (default 50 MB).
 * - Total exception isolation: no public call, sanitizer, metadata callback, Direct Boot lock, or
 *   I/O failure can crash or ANR the host application.
 */
public object DiagLog {
    private const val TAG = "DiagLog"
    private const val PREFS_NAME = "diaglog_prefs"
    private const val KEY_ENABLED_UNTIL = "enabled_until_epoch_ms"
    private const val LOG_DIR_NAME = "diaglog"
    private const val EXPORT_DIR_NAME = "diaglog_exports"
    private const val CRASH_FILE_NAME = "crash_last.txt"
    private const val MAX_QUEUE_CAPACITY = 2048
    private const val MAX_LINES_PER_DRAIN = 2048
    private const val MAX_RETAINED_EXPORTS = 3
    private const val MAX_MESSAGE_CHARS = 8_192
    private const val MAX_STACK_TRACE_CHARS = 8_192
    private const val MAX_CRASH_STACK_CHARS = 16_384
    private const val MAX_LOGCAT_BYTES = 2 * 1024 * 1024
    private const val LOGCAT_TIMEOUT_MS = 5_000L
    private const val STATUS_EMIT_THROTTLE_MS = 1_000L

    private data class LogRecord(
        val timestampMs: Long,
        val level: String,
        val tag: String,
        val threadName: String,
        val message: String,
        val throwable: Throwable?,
    )

    private val _status = MutableStateFlow(DiagLogStatus())
    public val status: StateFlow<DiagLogStatus> = _status.asStateFlow()

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var config: DiagLogConfig = DiagLogConfig()

    @Volatile
    private var enabledFlag: Boolean = false

    @Volatile
    private var enabledUntilEpochMs: Long = 0L

    @Volatile
    private var hasCrashLogCached: Boolean = false

    @Volatile
    private var lastDrainStatusEmitMs: Long = 0L

    private val initialized = AtomicBoolean(false)
    private val crashHandlerInstalled = AtomicBoolean(false)
    private val handlingCrash = AtomicBoolean(false)
    private val drainScheduled = AtomicBoolean(false)
    private val storeLock = Any()

    /** Prevents infinite recursion if a custom sanitizer or metadata callback logs back into [DiagLog]. */
    private val inInternalCall = ThreadLocal<Boolean>()

    @Volatile
    private var ringStore: DiagLogRingStore? = null
    private val writeQueue = LinkedBlockingQueue<LogRecord>(MAX_QUEUE_CAPACITY)
    private val memoryRingLock = Any()
    private val memoryRing = ArrayDeque<LogRecord>()

    private val lineTimestampFormat = object : ThreadLocal<SimpleDateFormat>() {
        override fun initialValue(): SimpleDateFormat =
            SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
    }

    private val writerExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(
            {
                runCatching { Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND) }
                runnable.run()
            },
            "diaglog-writer",
        ).apply {
            isDaemon = true
            priority = Thread.MIN_PRIORITY
        }
    }

    public val isEnabled: Boolean
        get() = checkEnabledAndAutoExpire()

    public val currentConfig: DiagLogConfig
        get() = config

    public fun init(context: Context, config: DiagLogConfig = DiagLogConfig()) {
        runCatching {
            synchronized(storeLock) {
                initLocked(context.applicationContext, config)
            }
        }
    }

    /**
     * Ensures [DiagLog] has been initialized with a valid [Context]; safe to call repeatedly.
     * If already initialized, keeps the existing configuration intact.
     */
    public fun ensureInitialized(context: Context) {
        if (initialized.get()) return
        runCatching {
            synchronized(storeLock) {
                if (!initialized.get()) {
                    initLocked(context.applicationContext, config)
                }
            }
        }
    }

    private fun initLocked(appCtx: Context, newConfig: DiagLogConfig) {
        this.appContext = appCtx
        this.config = newConfig
        val safeMaxFileBytes = newConfig.maxFileBytes.coerceAtLeast(32L * 1024L)
        val safeMaxFiles = newConfig.maxFiles.coerceIn(1, 20)
        val safeMinFreeBytes = newConfig.minFreeStorageBytes.coerceAtLeast(0L)
        val logDir = runCatching { File(appCtx.filesDir, LOG_DIR_NAME) }.getOrNull()
        if (logDir != null) {
            val existing = ringStore
            if (
                existing == null ||
                existing.maxFileBytes != safeMaxFileBytes ||
                existing.maxFiles != safeMaxFiles ||
                existing.minFreeStorageBytes != safeMinFreeBytes
            ) {
                existing?.close()
                ringStore = DiagLogRingStore(logDir, safeMaxFileBytes, safeMaxFiles, safeMinFreeBytes)
            }
        }
        val prefs = safePrefs(appCtx)
        val persistedUntil = runCatching { prefs?.getLong(KEY_ENABLED_UNTIL, 0L) ?: 0L }.getOrDefault(0L)
        val now = System.currentTimeMillis()
        if (persistedUntil > now) {
            enabledUntilEpochMs = persistedUntil
            enabledFlag = true
        } else {
            enabledUntilEpochMs = 0L
            enabledFlag = false
            if (persistedUntil > 0L) {
                runCatching { prefs?.edit()?.remove(KEY_ENABLED_UNTIL)?.apply() }
            }
        }
        if (newConfig.captureUncaughtCrash) {
            installCrashHandler()
        }
        initialized.set(true)
        // Refresh cached disk byte count & crash flag off the caller thread (StrictMode-clean).
        emitStatusFast()
        writerExecutor.execute {
            runCatching {
                ringStore?.refreshTotalBytesFromDisk()
                hasCrashLogCached = checkCrashFileExists(appCtx)
                emitStatusFast()
            }
        }
    }

    public fun enable(durationMillis: Long = config.defaultDurationMillis) {
        runCatching {
            val ctx = appContext ?: return
            enableInternal(ctx, durationMillis)
        }
    }

    public fun enable(context: Context, durationMillis: Long = config.defaultDurationMillis) {
        runCatching {
            ensureInitialized(context)
            val ctx = appContext ?: context.applicationContext
            enableInternal(ctx, durationMillis)
        }
    }

    private fun enableInternal(ctx: Context, durationMillis: Long) {
        val safeDuration = durationMillis.coerceAtLeast(60_000L)
        val now = System.currentTimeMillis()
        val until = now + safeDuration
        enabledUntilEpochMs = until
        enabledFlag = true
        runCatching {
            safePrefs(ctx)?.edit()?.putLong(KEY_ENABLED_UNTIL, until)?.apply()
        }

        val buffered = synchronized(memoryRingLock) {
            memoryRing.toList().also { memoryRing.clear() }
        }
        if (buffered.isNotEmpty()) {
            enqueueRecord(
                LogRecord(
                    timestampMs = now,
                    level = "I",
                    tag = TAG,
                    threadName = Thread.currentThread().name,
                    message = "--- flushed ${buffered.size} pre-enable buffered lines ---",
                    throwable = null,
                ),
            )
            buffered.forEach(::enqueueRecord)
        }
        enqueueRecord(
            LogRecord(
                timestampMs = now,
                level = "I",
                tag = TAG,
                threadName = Thread.currentThread().name,
                message = "Diagnostic logging enabled (duration=${safeDuration / 60_000L}m)",
                throwable = null,
            ),
        )
        emitStatusFast()
    }

    public fun disable() {
        runCatching {
            val ctx = appContext
            if (enabledFlag) {
                enqueueRecord(
                    LogRecord(
                        timestampMs = System.currentTimeMillis(),
                        level = "I",
                        tag = TAG,
                        threadName = Thread.currentThread().name,
                        message = "Diagnostic logging disabled by user",
                        throwable = null,
                    ),
                )
            }
            enabledFlag = false
            enabledUntilEpochMs = 0L
            runCatching { safePrefs(ctx)?.edit()?.remove(KEY_ENABLED_UNTIL)?.apply() }
            flushAsync()
            emitStatusFast()
        }
    }

    public fun setEnabled(enabled: Boolean, durationMillis: Long = config.defaultDurationMillis) {
        if (enabled) enable(durationMillis) else disable()
    }

    public fun setEnabled(context: Context, enabled: Boolean, durationMillis: Long = config.defaultDurationMillis) {
        if (enabled) enable(context, durationMillis) else disable()
    }

    public fun v(tag: String, message: String, throwable: Throwable? = null): Unit = log("V", tag, message, throwable)
    public fun d(tag: String, message: String, throwable: Throwable? = null): Unit = log("D", tag, message, throwable)
    public fun i(tag: String, message: String, throwable: Throwable? = null): Unit = log("I", tag, message, throwable)
    public fun w(tag: String, message: String, throwable: Throwable? = null): Unit = log("W", tag, message, throwable)
    public fun e(tag: String, message: String, throwable: Throwable? = null): Unit = log("E", tag, message, throwable)

    /**
     * Ultra-lightweight, non-blocking log entry point.
     *
     * Performs zero disk I/O, zero regex sanitization, and zero stack-trace stringification on the
     * caller thread. Never throws.
     */
    public fun log(level: String, tag: String, message: String, throwable: Throwable? = null) {
        if (inInternalCall.get() == true) return
        try {
            val cfg = config
            if (cfg.mirrorToLogcat) {
                mirrorLogcat(level, tag, message, throwable)
            }
            val active = checkEnabledAndAutoExpire()
            val memoryCap = cfg.memoryBufferLines
            if (!active && memoryCap <= 0) return

            val safeMessage = truncateText(message, MAX_MESSAGE_CHARS)
            val record = LogRecord(
                timestampMs = System.currentTimeMillis(),
                level = level,
                tag = tag,
                threadName = Thread.currentThread().name,
                message = safeMessage,
                throwable = throwable,
            )
            if (active) {
                enqueueRecord(record)
            } else {
                synchronized(memoryRingLock) {
                    while (memoryRing.size >= memoryCap) {
                        memoryRing.removeFirst()
                    }
                    memoryRing.addLast(record)
                }
            }
        } catch (_: Throwable) {
            // Never propagate logging errors into host business logic.
        }
    }

    /**
     * Refreshes status from disk (best called on IO thread; safe on any thread).
     */
    public fun refreshStatus(): DiagLogStatus {
        return runCatching {
            val active = checkEnabledAndAutoExpire()
            val now = System.currentTimeMillis()
            val remaining = if (active && enabledUntilEpochMs > now) enabledUntilEpochMs - now else 0L
            val bytes = ringStore?.refreshTotalBytesFromDisk() ?: 0L
            val crashExists = appContext?.let { checkCrashFileExists(it) } == true
            hasCrashLogCached = crashExists
            val snapshot = DiagLogStatus(
                initialized = initialized.get(),
                enabled = active,
                enabledUntilEpochMs = if (active) enabledUntilEpochMs else 0L,
                remainingMillis = remaining,
                totalBytes = bytes,
                hasCrashLog = crashExists,
            )
            _status.value = snapshot
            snapshot
        }.getOrDefault(_status.value)
    }

    public fun clear() {
        runCatching {
            writeQueue.clear()
            synchronized(memoryRingLock) { memoryRing.clear() }
            drainBlocking()
            ringStore?.clear()
            appContext?.let { ctx ->
                runCatching { File(File(ctx.filesDir, LOG_DIR_NAME), CRASH_FILE_NAME).delete() }
                runCatching {
                    val exportDir = File(ctx.cacheDir, EXPORT_DIR_NAME)
                    exportDir.listFiles()?.forEach { it.delete() }
                }
            }
            hasCrashLogCached = false
            emitStatusFast()
        }
    }

    /** Coroutine-friendly off-main-thread wrapper for [clear]. */
    public suspend fun clearAsync(): Unit = withContext(Dispatchers.IO) {
        clear()
    }

    public suspend fun exportZip(
        context: Context,
        userNote: String = "",
    ): Result<File> = withContext(Dispatchers.IO) {
        var zipFile: File? = null
        runCatching {
            val ctx = context.applicationContext
            ensureInitialized(ctx)
            drainBlocking()

            val exportDir = File(ctx.cacheDir, EXPORT_DIR_NAME).apply { mkdirs() }
            pruneOldExports(exportDir)

            val pkg = ctx.packageName.replace(Regex("[^A-Za-z0-9._-]"), "_")
            val version = resolveVersionName(ctx).replace(Regex("[^A-Za-z0-9._-]"), "_")
            val ts = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val targetZip = File(exportDir, "diag_${pkg}_${version}_$ts.zip")
            zipFile = targetZip

            ZipOutputStream(BufferedOutputStream(FileOutputStream(targetZip))).use { zos ->
                writeTextEntry(zos, "device_info.txt", buildDeviceInfoText(ctx, userNote))

                ringStore?.writeOrderedFilesToZip(zos, entryPrefix = "logs/")

                val bufferedSnapshot = synchronized(memoryRingLock) { memoryRing.toList() }
                if (bufferedSnapshot.isNotEmpty()) {
                    val rendered = withInternalGuard {
                        bufferedSnapshot.joinToString("\n") { renderAndSanitize(it) }
                    }
                    if (rendered.isNotEmpty()) {
                        writeTextEntry(zos, "recent_memory.log", rendered)
                    }
                }

                val crashFile = File(File(ctx.filesDir, LOG_DIR_NAME), CRASH_FILE_NAME)
                if (crashFile.exists() && crashFile.length() > 0L) {
                    writeFileEntry(zos, CRASH_FILE_NAME, crashFile)
                }

                if (config.includeProcessLogcat) {
                    val logcat = captureOwnProcessLogcat(config.maxLogcatLines)
                    if (logcat.isNotBlank()) {
                        val sanitizedLogcat = withInternalGuard {
                            DiagLogSanitizer.sanitize(
                                input = logcat,
                                customSanitizers = config.customSanitizers,
                                maxInputChars = MAX_LOGCAT_BYTES,
                            )
                        }
                        writeTextEntry(zos, "logcat_process.txt", sanitizedLogcat)
                    }
                }
            }
            refreshStatus()
            targetZip
        }.onFailure {
            // Clean up partially written/corrupted ZIP on failure.
            runCatching { zipFile?.delete() }
        }
    }

    /**
     * Convenience one-step API: packages diagnostic ZIP on IO dispatcher, then launches email
     * (with automatic share-sheet fallback) on the caller's dispatcher.
     */
    public suspend fun exportAndSendEmail(
        context: Context,
        userNote: String = "",
        subject: String? = null,
        recipientEmails: List<String> = config.recipientEmails,
    ): DiagLogExportResult {
        val zipResult = exportZip(context, userNote)
        val zipFile = zipResult.getOrElse { err ->
            return DiagLogExportResult.Failed(err.message ?: "打包日志失败", err)
        }
        return sendByEmail(
            context = context,
            zipFile = zipFile,
            userNote = userNote,
            subject = subject,
            recipientEmails = recipientEmails,
        )
    }

    /**
     * Convenience one-step API: packages diagnostic ZIP on IO dispatcher, then opens the system
     * share chooser.
     */
    public suspend fun exportAndShare(
        context: Context,
        userNote: String = "",
        chooserTitle: String = "导出诊断日志",
        subject: String? = null,
    ): DiagLogExportResult {
        val zipResult = exportZip(context, userNote)
        val zipFile = zipResult.getOrElse { err ->
            return DiagLogExportResult.Failed(err.message ?: "打包日志失败", err)
        }
        return shareZip(
            context = context,
            zipFile = zipFile,
            chooserTitle = chooserTitle,
            subject = subject,
            body = buildEmailBody(context, userNote),
        )
    }

    public fun sendByEmail(
        context: Context,
        zipFile: File,
        userNote: String = "",
        subject: String? = null,
        recipientEmails: List<String> = config.recipientEmails,
    ): DiagLogExportResult {
        val uri = resolveExportUri(context, zipFile)
            ?: return DiagLogExportResult.Failed("无法生成日志附件 URI")
        val resolvedSubject = subject?.takeIf { it.isNotBlank() } ?: buildDefaultSubject(context)
        val body = buildEmailBody(context, userNote)
        val launchContext = findActivity(context) ?: context

        val emailIntent = Intent(Intent.ACTION_SEND).apply {
            type = "application/zip"
            if (recipientEmails.isNotEmpty()) {
                putExtra(Intent.EXTRA_EMAIL, recipientEmails.toTypedArray())
            }
            putExtra(Intent.EXTRA_SUBJECT, resolvedSubject)
            putExtra(Intent.EXTRA_TEXT, body)
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newUri(context.contentResolver, "diagnostic_log", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (launchContext !is Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            selector = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:"))
        }

        return try {
            launchContext.startActivity(emailIntent)
            DiagLogExportResult.EmailLaunched
        } catch (_: ActivityNotFoundException) {
            shareZip(launchContext, zipFile, chooserTitle = "未检测到邮箱客户端，请选择分享方式", subject = resolvedSubject, body = body)
        } catch (_: SecurityException) {
            shareZip(launchContext, zipFile, chooserTitle = "邮件附件授权受限，请选择分享方式", subject = resolvedSubject, body = body)
        } catch (t: Throwable) {
            Log.e(TAG, "sendByEmail failed", t)
            DiagLogExportResult.Failed(t.message ?: "启动邮件客户端失败", t)
        }
    }

    public fun shareZip(
        context: Context,
        zipFile: File,
        chooserTitle: String = "导出诊断日志",
        subject: String? = null,
        body: String? = null,
    ): DiagLogExportResult {
        val uri = resolveExportUri(context, zipFile)
            ?: return DiagLogExportResult.Failed("无法生成日志附件 URI")
        val launchContext = findActivity(context) ?: context
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "application/zip"
            putExtra(Intent.EXTRA_SUBJECT, subject ?: buildDefaultSubject(context))
            if (!body.isNullOrBlank()) {
                putExtra(Intent.EXTRA_TEXT, body)
            }
            putExtra(Intent.EXTRA_STREAM, uri)
            clipData = ClipData.newUri(context.contentResolver, "diagnostic_log", uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(shareIntent, chooserTitle).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            if (launchContext !is Activity) {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        }
        return try {
            launchContext.startActivity(chooser)
            DiagLogExportResult.ShareFallbackLaunched
        } catch (t: Throwable) {
            Log.e(TAG, "shareZip failed", t)
            DiagLogExportResult.Failed(t.message ?: "无法打开系统分享", t)
        }
    }

    public fun formatBytes(bytes: Long): String {
        val safe = bytes.coerceAtLeast(0L)
        return when {
            safe < 1024L -> "$safe B"
            safe < 1024L * 1024L -> String.format(Locale.US, "%.1f KB", safe / 1024.0)
            else -> String.format(Locale.US, "%.2f MB", safe / (1024.0 * 1024.0))
        }
    }

    public fun formatRemainingDuration(remainingMillis: Long): String {
        if (remainingMillis <= 0L) return "已过期"
        val totalMinutes = (remainingMillis / 60_000L).coerceAtLeast(1L)
        val hours = totalMinutes / 60L
        val minutes = totalMinutes % 60L
        return when {
            hours > 0L && minutes == 0L -> "${hours}小时"
            hours > 0L -> "${hours}小时${minutes}分钟"
            else -> "${minutes}分钟"
        }
    }

    private fun emitStatusFast() {
        val active = checkEnabledAndAutoExpire()
        val now = System.currentTimeMillis()
        val remaining = if (active && enabledUntilEpochMs > now) enabledUntilEpochMs - now else 0L
        val bytes = ringStore?.cachedTotalBytes() ?: 0L
        _status.value = DiagLogStatus(
            initialized = initialized.get(),
            enabled = active,
            enabledUntilEpochMs = if (active) enabledUntilEpochMs else 0L,
            remainingMillis = remaining,
            totalBytes = bytes,
            hasCrashLog = hasCrashLogCached,
        )
    }

    private fun safePrefs(context: Context?): SharedPreferences? {
        if (context == null) return null
        return runCatching { context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE) }.getOrNull()
    }

    private fun checkCrashFileExists(context: Context): Boolean = runCatching {
        val file = File(File(context.filesDir, LOG_DIR_NAME), CRASH_FILE_NAME)
        file.exists() && file.length() > 0L
    }.getOrDefault(false)

    private fun mirrorLogcat(level: String, tag: String, message: String, throwable: Throwable?) {
        runCatching {
            when (level) {
                "V" -> if (throwable != null) Log.v(tag, message, throwable) else Log.v(tag, message)
                "D" -> if (throwable != null) Log.d(tag, message, throwable) else Log.d(tag, message)
                "I" -> if (throwable != null) Log.i(tag, message, throwable) else Log.i(tag, message)
                "W" -> if (throwable != null) Log.w(tag, message, throwable) else Log.w(tag, message)
                else -> if (throwable != null) Log.e(tag, message, throwable) else Log.e(tag, message)
            }
        }
    }

    private fun checkEnabledAndAutoExpire(): Boolean {
        if (!enabledFlag) return false
        val until = enabledUntilEpochMs
        if (until > 0L && System.currentTimeMillis() >= until) {
            enabledFlag = false
            enabledUntilEpochMs = 0L
            runCatching {
                safePrefs(appContext)?.edit()?.remove(KEY_ENABLED_UNTIL)?.apply()
            }
            flushAsync()
            return false
        }
        return true
    }

    private fun enqueueRecord(record: LogRecord) {
        if (!writeQueue.offer(record)) {
            writeQueue.poll()
            writeQueue.offer(record)
        }
        scheduleDrain()
    }

    private fun scheduleDrain() {
        if (!drainScheduled.compareAndSet(false, true)) return
        runCatching {
            writerExecutor.execute {
                try {
                    drainPendingLines()
                } catch (_: Throwable) {
                    // Never allow the single writer thread to terminate unexpectedly.
                } finally {
                    drainScheduled.set(false)
                    if (writeQueue.isNotEmpty()) {
                        scheduleDrain()
                    }
                }
            }
        }.onFailure {
            drainScheduled.set(false)
        }
    }

    private fun flushAsync() {
        runCatching {
            writerExecutor.execute {
                runCatching {
                    drainPendingLines()
                    ringStore?.flush()
                    emitStatusFast()
                }
            }
        }
    }

    private fun drainBlocking() {
        runCatching {
            writerExecutor.submit {
                runCatching {
                    drainPendingLines()
                    ringStore?.flush()
                }
            }.get(5, TimeUnit.SECONDS)
        }
    }

    private fun drainPendingLines() {
        val store = ringStore ?: return
        val rawBatch = ArrayList<LogRecord>(64)
        val renderedBatch = ArrayList<String>(64)
        var processed = 0
        var wroteAny = false
        while (processed < MAX_LINES_PER_DRAIN) {
            rawBatch.clear()
            writeQueue.drainTo(rawBatch, 128)
            if (rawBatch.isEmpty()) break
            processed += rawBatch.size
            renderedBatch.clear()
            withInternalGuard {
                for (record in rawBatch) {
                    renderedBatch.add(renderAndSanitize(record))
                }
            }
            if (store.appendLines(renderedBatch)) {
                wroteAny = true
            }
        }
        if (wroteAny) {
            val now = System.currentTimeMillis()
            if (now - lastDrainStatusEmitMs >= STATUS_EMIT_THROTTLE_MS) {
                lastDrainStatusEmitMs = now
                emitStatusFast()
            }
        }
    }

    private fun installCrashHandler() {
        if (!crashHandlerInstalled.compareAndSet(false, true)) return
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            try {
                // Skip heavy work on OutOfMemoryError or nested double-crashes so crash teardown stays fast.
                if (enabledFlag && throwable !is OutOfMemoryError && handlingCrash.compareAndSet(false, true)) {
                    @Suppress("DEPRECATION")
                    val threadId = thread.id
                    val now = System.currentTimeMillis()
                    val trace = stackTraceToString(throwable, MAX_CRASH_STACK_CHARS)
                    val text = buildString {
                        appendLine("Timestamp: ${formatTimestamp(now)}")
                        appendLine("Thread: ${thread.name} (id=$threadId)")
                        appendLine(trace)
                    }
                    val sanitized = withInternalGuard {
                        DiagLogSanitizer.sanitize(text, config.customSanitizers, maxInputChars = MAX_CRASH_STACK_CHARS)
                    }
                    appContext?.let { ctx ->
                        runCatching {
                            val dir = File(ctx.filesDir, LOG_DIR_NAME).apply { mkdirs() }
                            File(dir, CRASH_FILE_NAME).writeText(sanitized, StandardCharsets.UTF_8)
                            hasCrashLogCached = true
                        }
                    }
                    val crashLine = withInternalGuard {
                        renderAndSanitize(
                            LogRecord(
                                timestampMs = now,
                                level = "E",
                                tag = TAG,
                                threadName = thread.name,
                                message = "Uncaught exception on ${thread.name}",
                                throwable = throwable,
                            ),
                        )
                    }
                    // Bounded tryLock guarantees crash handler can never deadlock on a wedged I/O thread.
                    ringStore?.tryAppendLineOnCrash(crashLine, timeoutMillis = 300L)
                }
            } catch (_: Throwable) {
                // Never interfere with Crashlytics / default system crash reporting.
            } finally {
                previous?.uncaughtException(thread, throwable)
            }
        }
    }

    private inline fun <T> withInternalGuard(block: () -> T): T {
        val prev = inInternalCall.get()
        inInternalCall.set(true)
        return try {
            block()
        } finally {
            if (prev == true) inInternalCall.set(true) else inInternalCall.remove()
        }
    }

    private fun renderAndSanitize(record: LogRecord): String {
        val ts = formatTimestamp(record.timestampMs)
        val base = "$ts ${record.level}/${record.tag} [${record.threadName}]: ${record.message}"
        val raw = if (record.throwable == null) {
            base
        } else {
            "$base\n${stackTraceToString(record.throwable, MAX_STACK_TRACE_CHARS)}"
        }
        return DiagLogSanitizer.sanitize(raw, config.customSanitizers)
    }

    private fun formatTimestamp(epochMs: Long): String =
        (lineTimestampFormat.get() ?: SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)).format(Date(epochMs))

    private fun truncateText(text: String, maxChars: Int): String {
        if (text.length <= maxChars) return text
        return text.substring(0, maxChars) + "...[truncated ${text.length - maxChars} chars]"
    }

    private fun stackTraceToString(throwable: Throwable, maxChars: Int): String {
        val sw = StringWriter()
        throwable.printStackTrace(PrintWriter(sw))
        return truncateText(sw.toString().trimEnd(), maxChars)
    }

    private fun resolveExportUri(context: Context, zipFile: File): Uri? = runCatching {
        FileProvider.getUriForFile(context, "${context.packageName}.diaglog.fileprovider", zipFile)
    }.getOrNull()

    private fun buildDefaultSubject(context: Context): String {
        val appName = runCatching {
            context.applicationInfo.loadLabel(context.packageManager).toString()
        }.getOrDefault(context.packageName)
        val version = resolveVersionName(context)
        return "${config.subjectPrefix} $appName v$version (${Build.MANUFACTURER} ${Build.MODEL})"
    }

    private fun buildEmailBody(context: Context, userNote: String): String = buildString {
        if (userNote.isNotBlank()) {
            appendLine("问题描述：")
            appendLine(truncateText(userNote.trim(), 2000))
            appendLine()
        }
        appendLine("—— 自动附带的设备摘要 ——")
        appendLine("应用包名: ${context.packageName}")
        appendLine("应用版本: ${resolveVersionName(context)} (${resolveVersionCode(context)})")
        appendLine("设备型号: ${Build.MANUFACTURER} ${Build.MODEL}")
        appendLine("系统版本: Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})")
        appendLine("附件已自动脱敏，仅包含本次本地诊断日志。")
    }

    private fun buildDeviceInfoText(context: Context, userNote: String): String {
        val raw = buildString {
            appendLine("=== Diagnostic Snapshot ===")
            appendLine("ExportedAt: ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss Z", Locale.US).format(Date())}")
            appendLine("Package: ${context.packageName}")
            appendLine("VersionName: ${resolveVersionName(context)}")
            appendLine("VersionCode: ${resolveVersionCode(context)}")
            appendLine("Device: ${Build.MANUFACTURER} ${Build.MODEL} (${Build.BRAND}/${Build.DEVICE})")
            appendLine("Android: ${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
            appendLine("ABIs: ${Build.SUPPORTED_ABIS.joinToString(",")}")
            appendLine("Locale: ${Locale.getDefault()}")
            runCatching {
                val stat = StatFs(context.filesDir.absolutePath)
                appendLine("FreeStorage: ${formatBytes(stat.availableBytes)}")
            }
            val runtime = Runtime.getRuntime()
            appendLine("HeapUsed: ${formatBytes(runtime.totalMemory() - runtime.freeMemory())} / ${formatBytes(runtime.maxMemory())}")
            if (userNote.isNotBlank()) {
                appendLine()
                appendLine("=== User Note ===")
                appendLine(truncateText(userNote.trim(), 4000))
            }
            val extras = withInternalGuard {
                runCatching { config.extraMetadataProvider() }.getOrDefault(emptyMap())
            }
            if (extras.isNotEmpty()) {
                appendLine()
                appendLine("=== Extra Metadata ===")
                extras.forEach { (k, v) -> appendLine("$k: $v") }
            }
        }
        return withInternalGuard {
            DiagLogSanitizer.sanitize(raw, config.customSanitizers)
        }
    }

    private fun captureOwnProcessLogcat(maxLines: Int): String = runCatching {
        val safeMaxLines = maxLines.coerceIn(100, 20_000)
        val cmd = buildList {
            add("logcat")
            add("-d")
            add("-v")
            add("threadtime")
            // `--pid` was introduced in Android 7.0 (API 24); older logcat rejects the flag.
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                add("--pid=${Process.myPid()}")
            }
            add("-t")
            add(safeMaxLines.toString())
        }
        val proc = ProcessBuilder(cmd)
            .redirectErrorStream(true)
            .start()
        val sb = StringBuffer()
        val readerThread = Thread {
            runCatching {
                proc.inputStream.bufferedReader(StandardCharsets.UTF_8).use { reader ->
                    val buffer = CharArray(4096)
                    var totalChars = 0
                    while (totalChars < MAX_LOGCAT_BYTES) {
                        val read = reader.read(buffer)
                        if (read <= 0) break
                        val allowed = minOf(read, MAX_LOGCAT_BYTES - totalChars)
                        sb.append(buffer, 0, allowed)
                        totalChars += allowed
                    }
                }
            }
        }.apply {
            isDaemon = true
            priority = Thread.MIN_PRIORITY
            start()
        }

        readerThread.join(LOGCAT_TIMEOUT_MS)
        if (readerThread.isAlive) {
            proc.destroy()
            readerThread.interrupt()
            readerThread.join(200L)
        } else {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                if (!proc.waitFor(1, TimeUnit.SECONDS)) {
                    proc.destroyForcibly()
                }
            } else {
                proc.destroy()
            }
        }
        sb.toString()
    }.getOrDefault("")

    private tailrec fun findActivity(context: Context): Activity? = when (context) {
        is Activity -> context
        is ContextWrapper -> findActivity(context.baseContext)
        else -> null
    }

    private fun writeTextEntry(zos: ZipOutputStream, entryName: String, content: String) {
        zos.putNextEntry(ZipEntry(entryName))
        zos.write(content.toByteArray(StandardCharsets.UTF_8))
        zos.closeEntry()
    }

    private fun writeFileEntry(zos: ZipOutputStream, entryName: String, file: File) {
        zos.putNextEntry(ZipEntry(entryName))
        FileInputStream(file).use { input ->
            input.copyTo(zos)
        }
        zos.closeEntry()
    }

    private fun pruneOldExports(exportDir: File) {
        val existing = exportDir.listFiles { f -> f.isFile && f.name.endsWith(".zip") }
            ?.sortedByDescending { it.lastModified() }
            ?: return
        existing.drop(MAX_RETAINED_EXPORTS - 1).forEach { it.delete() }
    }

    @Suppress("DEPRECATION")
    private fun resolveVersionName(context: Context): String = runCatching {
        val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.packageManager.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0))
        } else {
            context.packageManager.getPackageInfo(context.packageName, 0)
        }
        info.versionName ?: "unknown"
    }.getOrDefault("unknown")

    @Suppress("DEPRECATION")
    private fun resolveVersionCode(context: Context): Long = runCatching {
        val info = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            context.packageManager.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0))
        } else {
            context.packageManager.getPackageInfo(context.packageName, 0)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode else info.versionCode.toLong()
    }.getOrDefault(0L)
}
