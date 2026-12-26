package com.robining.games.diaglog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

class DiagLogTest {
    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun sanitizerRedactsTokensPasswordsPrivateKeysJwtsAndPhones() {
        val raw = """
            Authorization: Bearer eyJhbGciOiJIUzI1NiJ9.payload.sig
            rawJwt=eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJzdWIiOiIxMjM0NTY3ODkwIn0.dozjgNryP4J3jVmNHl0w5N_XgL0n3I9PlFUP0THsR8U
            {"access_token":"secret_abc123","password":"myPassword!","phone":"13812345678","ts":1766715895123}
            url=https://api.example.com/v1?api_key=k_live_999&page=2&'pwd':'s3cr3t'
            -----BEGIN PRIVATE KEY-----
            MIIEvQIBADANBgkqhkiG9w0BAQEFAASCBKcwggSjAgEAAoIBAQC
            -----END PRIVATE KEY-----
        """.trimIndent()

        val clean = DiagLogSanitizer.sanitize(
            input = raw,
            customSanitizers = listOf { it.replace("example.com", "[HOST]") },
        )
        assertFalse(clean.contains("eyJhbGciOiJIUzI1NiJ9"))
        assertFalse(clean.contains("dozjgNryP4J3jVmNHl0w5N_XgL0n3I9PlFUP0THsR8U"))
        assertFalse(clean.contains("secret_abc123"))
        assertFalse(clean.contains("myPassword!"))
        assertFalse(clean.contains("k_live_999"))
        assertFalse(clean.contains("s3cr3t"))
        assertFalse(clean.contains("13812345678"))
        assertFalse(clean.contains("MIIEvQIBADAN"))
        assertTrue(clean.contains("Bearer [REDACTED]"))
        assertTrue(clean.contains("[REDACTED_JWT]"))
        assertTrue(clean.contains("138****5678"))
        assertTrue(clean.contains("1766715895123"))
        assertTrue(clean.contains("page=2"))
        assertTrue(clean.contains("[HOST]"))
        assertTrue(clean.contains("[REDACTED_PRIVATE_KEY]"))
    }

    @Test
    fun sanitizerTruncatesOversizedInputAndIsolatesThrowingCustomSanitizers() {
        val huge = "token=secret123 " + "A".repeat(200_000)
        val clean = DiagLogSanitizer.sanitize(
            input = huge,
            customSanitizers = listOf(
                { throw IllegalStateException("broken sanitizer") },
                { it.replace("AAA", "BBB") },
            ),
            maxInputChars = 1024,
        )
        assertFalse(clean.contains("secret123"))
        assertTrue(clean.contains("truncated"))
        assertTrue(clean.length < 2048)
        assertTrue(clean.contains("BBB"))
    }

    @Test
    fun ringStoreRotatesFilesAndWritesOrderedZipSnapshot() {
        val dir = tempFolder.newFolder("diag_ring")
        val store = DiagLogRingStore(
            directory = dir,
            maxFileBytes = 64L,
            maxFiles = 3,
            minFreeStorageBytes = 0L,
        )

        val lines = (1..20).map { idx -> "line-$idx-0123456789abcdef0123456789" }
        assertTrue(store.appendLines(lines))
        store.flush()
        assertTrue(store.cachedTotalBytes() > 0L)

        val files = store.orderedFiles()
        assertTrue("Expected <= 3 rotated files, got ${files.size}", files.size in 1..3)
        val combined = files.joinToString("") { it.readText() }
        assertTrue(combined.contains("line-20-"))
        assertFalse("Oldest lines should have rotated out", combined.contains("line-1-"))

        val newestIndex = combined.indexOf("line-20-")
        val earlierIndex = combined.indexOf("line-19-")
        assertTrue("orderedFiles should read oldest -> newest", earlierIndex < newestIndex)

        val baos = ByteArrayOutputStream()
        val count = ZipOutputStream(baos).use { zos ->
            store.writeOrderedFilesToZip(zos, entryPrefix = "logs/")
        }
        assertEquals(files.size, count)

        val entries = mutableListOf<Pair<String, String>>()
        ZipInputStream(ByteArrayInputStream(baos.toByteArray())).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                entries.add(entry.name to zis.readBytes().decodeToString())
                zis.closeEntry()
            }
        }
        assertEquals(files.size, entries.size)
        assertTrue(entries.first().first.startsWith("logs/1_"))
        assertTrue(entries.joinToString("") { it.second }.contains("line-20-"))

        store.clear()
        assertEquals(0L, store.totalBytes())
        assertEquals(0L, store.cachedTotalBytes())
        assertTrue(store.orderedFiles().isEmpty())
    }

    @Test
    fun ringStoreRespectsFreeSpaceSafetyFloorAndHandlesUnwritablePathGracefully() {
        val dir = tempFolder.newFolder("diag_low_space")
        val lowSpaceStore = DiagLogRingStore(
            directory = dir,
            maxFileBytes = 1024L,
            maxFiles = 2,
            minFreeStorageBytes = Long.MAX_VALUE,
        )
        assertFalse(lowSpaceStore.appendLines(listOf("should be skipped under low free space")))
        assertFalse(lowSpaceStore.appendLines(listOf("second write also skipped")))
        assertEquals(0L, lowSpaceStore.totalBytes())

        // Point directory to a regular file so mkdirs/FileOutputStream fails — must NEVER throw
        val blockerFile = tempFolder.newFile("not_a_dir")
        val brokenStore = DiagLogRingStore(
            directory = File(blockerFile, "nested"),
            maxFileBytes = 1024L,
            maxFiles = 2,
            minFreeStorageBytes = 0L,
        )
        assertFalse(brokenStore.appendLines(listOf("must not throw")))
        assertFalse(brokenStore.tryAppendLineOnCrash("crash must not throw", timeoutMillis = 50L))
        brokenStore.flush()
        brokenStore.clear()
    }

    @Test
    fun ringStoreSurvivesHighConcurrencyWritersZipExportsAndClears() {
        val dir = tempFolder.newFolder("diag_stress")
        val store = DiagLogRingStore(
            directory = dir,
            maxFileBytes = 512L,
            maxFiles = 4,
            minFreeStorageBytes = 0L,
        )
        val threads = 8
        val pool = Executors.newFixedThreadPool(threads)
        val failure = AtomicReference<Throwable?>(null)
        val latch = CountDownLatch(threads)

        try {
            repeat(6) { worker ->
                pool.execute {
                    try {
                        repeat(120) { i ->
                            store.appendLines(listOf("w$worker-$i-" + "x".repeat(32)))
                            if (i % 30 == 0) {
                                store.tryAppendLineOnCrash("crash-probe-$worker-$i", timeoutMillis = 50L)
                            }
                        }
                    } catch (t: Throwable) {
                        failure.compareAndSet(null, t)
                    } finally {
                        latch.countDown()
                    }
                }
            }
            pool.execute {
                try {
                    repeat(25) {
                        val baos = ByteArrayOutputStream()
                        ZipOutputStream(baos).use { zos ->
                            store.writeOrderedFilesToZip(zos)
                        }
                    }
                } catch (t: Throwable) {
                    failure.compareAndSet(null, t)
                } finally {
                    latch.countDown()
                }
            }
            pool.execute {
                try {
                    repeat(10) {
                        store.clear()
                        Thread.sleep(2)
                    }
                } catch (t: Throwable) {
                    failure.compareAndSet(null, t)
                } finally {
                    latch.countDown()
                }
            }

            assertTrue("Stress test timed out", latch.await(15, TimeUnit.SECONDS))
            assertEquals(null, failure.get())
        } finally {
            pool.shutdownNow()
            store.close()
        }
    }

    @Test
    fun diagLogCallsBeforeInitNeverThrowEvenWithHugeMessages() {
        val huge = "x".repeat(50_000)
        DiagLog.v("Chaos", huge)
        DiagLog.e("Chaos", "boom", RuntimeException("test exception"))
        DiagLog.disable()
        assertFalse(DiagLog.isEnabled)
    }

    @Test
    fun formatsBytesAndRemainingDuration() {
        assertEquals("512 B", DiagLog.formatBytes(512L))
        assertEquals("2.0 KB", DiagLog.formatBytes(2048L))
        assertEquals("1.50 MB", DiagLog.formatBytes(1572864L))
        assertEquals("已过期", DiagLog.formatRemainingDuration(0L))
        assertEquals("1分钟", DiagLog.formatRemainingDuration(10_000L))
        assertEquals("45分钟", DiagLog.formatRemainingDuration(45L * 60_000L))
        assertEquals("24小时", DiagLog.formatRemainingDuration(24L * 60L * 60_000L))
        assertEquals("2小时15分钟", DiagLog.formatRemainingDuration((2L * 60 + 15) * 60_000L))
    }
}
