package com.robining.games.map.offline

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.Closeable
import java.net.HttpURLConnection
import java.net.URL

public data class OfflineDownloadProgress(
    public val packageId: String? = null,
    public val total: Int = 0,
    public val finished: Int = 0,
    public val succeeded: Int = 0,
    public val failed: Int = 0,
    public val bytes: Long = 0L,
    public val running: Boolean = false,
    public val error: String? = null,
) {
    public val fraction: Float
        get() = if (total <= 0) 0f else (finished.toFloat() / total).coerceIn(0f, 1f)
}

/**
 * Concurrency-limited XYZ raster tile downloader writing batches into [OfflineMapManager].
 */
public class OfflineMapDownloader(
    private val manager: OfflineMapManager,
    private val userAgent: String = DEFAULT_USER_AGENT,
    private val maxTileCount: Int = TileMath.MAX_TILE_COUNT,
) : Closeable {
    private val _progress = MutableStateFlow(OfflineDownloadProgress())
    public val progress: StateFlow<OfflineDownloadProgress> = _progress.asStateFlow()
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private var job: Job? = null

    /**
     * Starts downloading [item] by resolving its [RasterTileSource] from [RasterTileSourceRegistry].
     */
    public fun start(
        item: OfflineMapPackage,
        concurrency: Int = DEFAULT_CONCURRENCY,
    ): Boolean {
        val source = RasterTileSourceRegistry.byKey(item.sourceKey)
        if (source == null || !source.supportsOffline) {
            _progress.value = OfflineDownloadProgress(packageId = item.id, error = "This map source cannot be downloaded.")
            return false
        }
        return start(item, source, concurrency)
    }

    /**
     * Starts downloading [item] from an explicit [source].
     */
    public fun start(
        item: OfflineMapPackage,
        source: RasterTileSource,
        concurrency: Int = DEFAULT_CONCURRENCY,
    ): Boolean {
        if (!source.supportsOffline) {
            _progress.value = OfflineDownloadProgress(packageId = item.id, error = "This map source cannot be downloaded.")
            return false
        }
        val total = TileMath.tileCount(item.bounds, item.minZoom, item.maxZoom)
        when {
            total <= 0 -> {
                _progress.value = OfflineDownloadProgress(packageId = item.id, error = "There are no tiles in this area.")
                return false
            }
            total > maxTileCount -> {
                _progress.value = OfflineDownloadProgress(packageId = item.id, total = total, error = "Area too large.")
                return false
            }
        }
        if (job?.isActive == true) return false
        job = scope.launchDownload(item, source, total, concurrency.coerceAtLeast(1))
        return true
    }

    public fun cancel() {
        job?.cancel()
        job = null
        _progress.value = _progress.value.copy(running = false)
    }

    public override fun close() {
        cancel()
        scope.cancel()
    }

    private fun CoroutineScope.launchDownload(
        item: OfflineMapPackage,
        source: RasterTileSource,
        total: Int,
        concurrency: Int,
    ): Job = launch {
        _progress.value = OfflineDownloadProgress(packageId = item.id, total = total, running = true)
        val semaphore = Semaphore(concurrency)
        val pending = ArrayList<Pair<TileCoordinate, ByteArray>>(40)
        val pendingLock = Any()
        var success = 0
        var failed = 0
        var finished = 0
        var downloadedBytes = 0L

        suspend fun flush() {
            val batch = synchronized(pendingLock) {
                if (pending.isEmpty()) emptyList()
                else pending.toList().also { pending.clear() }
            }
            if (batch.isNotEmpty()) {
                withContext(Dispatchers.IO) { manager.insertTiles(item, batch) }
            }
        }

        try {
            TileMath.tiles(item.bounds, item.minZoom, item.maxZoom)
                .map { tile ->
                    async {
                        semaphore.withPermit {
                            val data = fetchTile(source, tile, attempts = 2)
                            synchronized(pendingLock) {
                                if (data != null) {
                                    pending += tile to data
                                    success++
                                    downloadedBytes += data.size
                                } else {
                                    failed++
                                }
                                finished++
                                if (pending.size >= 40) {
                                    pending.toList().also { pending.clear() }
                                } else {
                                    null
                                }
                            }?.let { batch ->
                                withContext(Dispatchers.IO) { manager.insertTiles(item, batch) }
                            }
                            if (finished % 4 == 0 || finished == total) {
                                _progress.value = OfflineDownloadProgress(
                                    packageId = item.id,
                                    total = total,
                                    finished = finished,
                                    succeeded = success,
                                    failed = failed,
                                    bytes = downloadedBytes,
                                    running = true,
                                )
                            }
                        }
                    }
                }
                .toList()
                .awaitAll()
            flush()
            manager.finish(item)
            _progress.value = OfflineDownloadProgress(
                packageId = item.id,
                total = total,
                finished = finished,
                succeeded = success,
                failed = failed,
                bytes = downloadedBytes,
                running = false,
                error = if (success == 0) "Download failed. Check the network and try again." else null,
            )
        } catch (_: CancellationException) {
            runCatching { flush() }
            runCatching { manager.finish(item) }
            _progress.value = OfflineDownloadProgress(
                packageId = item.id,
                total = total,
                finished = finished,
                succeeded = success,
                failed = failed,
                bytes = downloadedBytes,
                running = false,
                error = "Download cancelled",
            )
        } catch (error: Exception) {
            runCatching { flush() }
            runCatching { manager.finish(item) }
            _progress.value = OfflineDownloadProgress(
                packageId = item.id,
                total = total,
                finished = finished,
                succeeded = success,
                failed = failed,
                bytes = downloadedBytes,
                running = false,
                error = error.message ?: "Download failed",
            )
        } finally {
            job = null
        }
    }

    private fun fetchTile(source: RasterTileSource, tile: TileCoordinate, attempts: Int): ByteArray? {
        val url = URL(source.tileUrl(tile.z, tile.x, tile.y))
        repeat(attempts) { index ->
            var connection: HttpURLConnection? = null
            try {
                connection = (url.openConnection() as HttpURLConnection).apply {
                    connectTimeout = 12_000
                    readTimeout = 20_000
                    requestMethod = "GET"
                    setRequestProperty("User-Agent", userAgent)
                    setRequestProperty("Accept", "image/png,image/jpeg,image/webp,*/*")
                }
                val status = connection.responseCode
                if (status in 200..299) {
                    return connection.inputStream.use { it.readBytes() }
                }
                if (status !in RETRYABLE_STATUS_CODES || index == attempts - 1) return null
            } catch (_: Exception) {
                if (index == attempts - 1) return null
            } finally {
                connection?.disconnect()
            }
            Thread.sleep(350L * (index + 1))
        }
        return null
    }

    public companion object {
        public const val DEFAULT_CONCURRENCY: Int = 2
        public const val DEFAULT_USER_AGENT: String = "agame-common-offline-map/1.0"
        private val RETRYABLE_STATUS_CODES = setOf(429, 500, 502, 503, 504)
    }
}
