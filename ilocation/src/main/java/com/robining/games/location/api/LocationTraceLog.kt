package com.robining.games.location.api

import android.content.Context
import android.os.Process
import android.util.Log
import java.io.File
import java.io.FileWriter
import java.util.concurrent.Executors

public object LocationTraceLog {
    private const val TAG = "LocationTrace"
    private const val DIRECTORY = "diagnostics"
    private const val FILE_NAME = "location-trace.log"
    private const val MAX_BYTES = 20 * 1024 * 1024L
    private const val MAX_BACKUP_FILES = 4
    private val writer = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "location-trace-writer").apply { isDaemon = true }
    }

    /**
     * Controls whether location traces are emitted to Logcat and persisted to disk.
     * Disabled by default to avoid writing raw coordinates in production builds;
     * enable via `LocationModule.configure(enableTraceLog = true)` when diagnosing.
     */
    @Volatile
    public var isEnabled: Boolean = false

    public fun info(context: Context, message: String): Unit = write(context, Log.INFO, message)
    public fun warn(context: Context, message: String): Unit = write(context, Log.WARN, message)
    public fun error(context: Context, message: String): Unit = write(context, Log.ERROR, message)
    public fun path(context: Context): File = File(logDirectory(context), FILE_NAME)

    private fun write(context: Context, priority: Int, message: String) {
        if (!isEnabled) return
        Log.println(priority, TAG, message)
        val appContext = context.applicationContext
        writer.execute {
            runCatching {
                val file = path(appContext)
                file.parentFile?.mkdirs()
                if (file.length() >= MAX_BYTES) {
                    val parent = file.parentFile
                    for (index in MAX_BACKUP_FILES downTo 1) {
                        val target = File(parent, "$FILE_NAME.$index")
                        if (index == MAX_BACKUP_FILES) {
                            if (target.exists()) target.delete()
                        }
                        val source = if (index == 1) file else File(parent, "$FILE_NAME.${index - 1}")
                        if (source.exists()) {
                            if (target.exists()) target.delete()
                            source.renameTo(target)
                        }
                    }
                }
                FileWriter(file, true).use { output ->
                    output.append(System.currentTimeMillis().toString())
                    output.append(" ").append(if (priority == Log.ERROR) "E" else if (priority == Log.WARN) "W" else "I")
                    output.append(" pid=").append(Process.myPid().toString())
                    output.append(" ").append(message).append('\n')
                }
            }.onFailure { Log.w(TAG, "Unable to append location trace", it) }
        }
    }

    private fun logDirectory(context: Context): File =
        context.getExternalFilesDir(DIRECTORY) ?: File(context.filesDir, DIRECTORY)
}
