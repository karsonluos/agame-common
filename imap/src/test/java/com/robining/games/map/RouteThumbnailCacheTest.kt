package com.robining.games.map

import org.junit.Assert.*
import org.junit.Test
import java.nio.file.Files

class RouteThumbnailCacheTest {
    @Test fun failedReplacementKeepsOriginalAndCleansTemp() {
        val root = Files.createTempDirectory("route").toFile()
        try {
            val cache = RouteThumbnailCache("routes")
            val image = cache.path(root, 12)
            assertEquals(root.resolve("routes/route-v1-12.png"), image)
            assertEquals(image, cache.writePng(image) { it.write(10); true })
            assertNull(cache.writePng(image) { it.write(99); false })
            assertNull(cache.writePng(image) { error("compression error") })
            assertArrayEquals(byteArrayOf(10), image.readBytes())
            assertEquals(1, image.parentFile!!.list()!!.size)
            assertEquals(image, cache.writePng(image) { it.write(20); true })
            assertArrayEquals(byteArrayOf(20), image.readBytes())
        } finally {
            root.deleteRecursively()
        }
    }
}
