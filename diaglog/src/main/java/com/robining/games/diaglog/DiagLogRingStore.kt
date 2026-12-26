package com.robining.games.diaglog

import java.io.BufferedWriter
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.OutputStreamWriter
import java.nio.charset.StandardCharsets
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.concurrent.withLock

/**
 * Size-bounded rotating log file store (`diag_0.log` = newest .. `diag_{maxFiles-1}.log` = oldest).
 *
 * Stability guarantees:
 * - Never throws out of write/flush/clear paths (closes broken FDs immediately on I/O error).
 * - Enforces a partition free-space safety floor ([minFreeStorageBytes]) so logging never starves
 *   the host app's own database or preferences.
 * - Maintains an in-memory [cachedTotalBytes] counter so UI status checks perform zero disk I/O.
 * - Uses [ReentrantLock] so crash-time persistence can use `tryLock` and never deadlock the app.
 */
internal class DiagLogRingStore(
    private val directory: File,
    internal val maxFileBytes: Long,
    internal val maxFiles: Int,
    internal val minFreeStorageBytes: Long = DEFAULT_MIN_FREE_STORAGE_BYTES,
) {
    private val lock = ReentrantLock()
    private var activeWriter: BufferedWriter? = null
    private var activeSizeBytes: Long = 0L
    private var bytesSinceSpaceCheck: Long = SPACE_CHECK_INTERVAL_BYTES

    @Volatile
    private var cachedBytes: Long = 0L

    private fun fileAt(index: Int): File = File(directory, "diag_$index.log")

    /** Zero-I/O cached byte total safe to read from the Main Thread. */
    fun cachedTotalBytes(): Long = cachedBytes

    /** Refreshes [cachedBytes] from disk (call on background thread). */
    fun refreshTotalBytesFromDisk(): Long = lock.withLock {
        recomputeTotalBytesLocked()
    }

    fun appendLines(lines: List<String>): Boolean {
        if (lines.isEmpty()) return false
        return lock.withLock {
            appendLinesLocked(lines)
        }
    }

    /**
     * Best-effort bounded-wait write used inside uncaught exception handlers so a stalled disk
     * write on another thread can never deadlock app crash teardown.
     */
    fun tryAppendLineOnCrash(line: String, timeoutMillis: Long = 300L): Boolean {
        val acquired = runCatching { lock.tryLock(timeoutMillis, TimeUnit.MILLISECONDS) }.getOrDefault(false)
        if (!acquired) return false
        return try {
            appendLinesLocked(listOf(line))
        } finally {
            lock.unlock()
        }
    }

    fun flush() {
        lock.withLock {
            runCatching { activeWriter?.flush() }
                .onFailure { closeWriterLocked() }
        }
    }

    fun close() {
        lock.withLock {
            closeWriterLocked()
        }
    }

    /** Returns existing log files ordered from oldest to newest for chronological reading. */
    fun orderedFiles(): List<File> = lock.withLock {
        runCatching { activeWriter?.flush() }
        orderedFilesLocked()
    }

    /**
     * Atomically writes all existing log files (oldest -> newest) into [zos] under the store lock
     * so concurrent log rotation cannot rename or delete a file mid-copy.
     */
    fun writeOrderedFilesToZip(zos: ZipOutputStream, entryPrefix: String = "logs/"): Int = lock.withLock {
        runCatching { activeWriter?.flush() }
        val files = orderedFilesLocked()
        var written = 0
        files.forEachIndexed { idx, file ->
            if (file.exists() && file.length() > 0L) {
                runCatching {
                    zos.putNextEntry(ZipEntry("${entryPrefix}${idx + 1}_${file.name}"))
                    FileInputStream(file).use { input ->
                        input.copyTo(zos)
                    }
                    zos.closeEntry()
                    written++
                }
            }
        }
        written
    }

    fun totalBytes(): Long = lock.withLock {
        recomputeTotalBytesLocked()
    }

    fun clear() {
        lock.withLock {
            closeWriterLocked()
            runCatching {
                if (directory.exists()) {
                    directory.listFiles()?.forEach { file ->
                        if (file.name.startsWith("diag_") && file.name.endsWith(".log")) {
                            file.delete()
                        }
                    }
                }
            }
            activeSizeBytes = 0L
            cachedBytes = 0L
        }
    }

    private fun appendLinesLocked(lines: List<String>): Boolean {
        return try {
            ensureDirectory()
            if (!hasEnoughFreeSpaceLocked()) {
                closeWriterLocked()
                return false
            }
            var writer = ensureWriterLocked()
            var writtenBytes = 0L
            for (line in lines) {
                val payload = "$line\n"
                val payloadBytes = payload.toByteArray(StandardCharsets.UTF_8).size.toLong()
                if (activeSizeBytes > 0L && activeSizeBytes + payloadBytes > maxFileBytes) {
                    rotateLocked()
                    if (!hasEnoughFreeSpaceLocked()) {
                        return writtenBytes > 0L
                    }
                    writer = ensureWriterLocked()
                }
                writer.write(payload)
                activeSizeBytes += payloadBytes
                writtenBytes += payloadBytes
                bytesSinceSpaceCheck += payloadBytes
            }
            writer.flush()
            recomputeTotalBytesLocked()
            writtenBytes > 0L
        } catch (_: Throwable) {
            // Release potentially broken stream/FD immediately; never crash the host app.
            closeWriterLocked()
            runCatching { recomputeTotalBytesLocked() }
            false
        }
    }

    private fun hasEnoughFreeSpaceLocked(): Boolean {
        if (minFreeStorageBytes <= 0L) return true
        if (bytesSinceSpaceCheck < SPACE_CHECK_INTERVAL_BYTES) return true
        val target = if (directory.exists()) directory else directory.parentFile ?: directory
        val usable = runCatching { target.usableSpace }.getOrDefault(0L)
        // `usableSpace == 0L` can happen on synthetic/unmounted paths; only block when positive & below floor.
        val ok = usable <= 0L || usable >= minFreeStorageBytes
        if (ok) {
            bytesSinceSpaceCheck = 0L
        }
        return ok
    }

    private fun recomputeTotalBytesLocked(): Long {
        val total = runCatching {
            (0 until maxFiles)
                .map(::fileAt)
                .filter { it.exists() }
                .sumOf { it.length() }
        }.getOrDefault(0L)
        cachedBytes = total
        return total
    }

    private fun orderedFilesLocked(): List<File> = runCatching {
        (maxFiles - 1 downTo 0)
            .map(::fileAt)
            .filter { it.exists() && it.length() > 0L }
    }.getOrDefault(emptyList())

    private fun ensureDirectory() {
        if (!directory.exists()) {
            directory.mkdirs()
        }
    }

    private fun ensureWriterLocked(): BufferedWriter {
        activeWriter?.let { return it }
        val activeFile = fileAt(0)
        activeSizeBytes = if (activeFile.exists()) activeFile.length() else 0L
        val writer = BufferedWriter(
            OutputStreamWriter(FileOutputStream(activeFile, true), StandardCharsets.UTF_8),
        )
        activeWriter = writer
        return writer
    }

    private fun rotateLocked() {
        closeWriterLocked()
        val oldest = fileAt(maxFiles - 1)
        if (oldest.exists()) oldest.delete()
        for (i in maxFiles - 2 downTo 0) {
            val src = fileAt(i)
            if (src.exists()) {
                val dst = fileAt(i + 1)
                if (dst.exists()) dst.delete()
                if (!src.renameTo(dst)) {
                    // Fallback: delete stale active file so disk usage stays strictly bounded.
                    src.delete()
                }
            }
        }
        val active = fileAt(0)
        if (active.exists()) {
            active.delete()
        }
        activeSizeBytes = 0L
        bytesSinceSpaceCheck = SPACE_CHECK_INTERVAL_BYTES
    }

    private fun closeWriterLocked() {
        runCatching { activeWriter?.flush() }
        runCatching { activeWriter?.close() }
        activeWriter = null
    }

    companion object {
        const val DEFAULT_MIN_FREE_STORAGE_BYTES: Long = 50L * 1024L * 1024L
        private const val SPACE_CHECK_INTERVAL_BYTES: Long = 256L * 1024L
    }
}
