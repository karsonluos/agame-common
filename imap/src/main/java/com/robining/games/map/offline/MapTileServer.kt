package com.robining.games.map.offline

import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.Closeable
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URL
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Local loopback tile proxy providing offline-first XYZ tile resolution:
 * MBTiles offline package -> upstream HTTP fetch.
 */
public class MapTileServer(
    private val manager: OfflineMapManager?,
    requestedPort: Int = DEFAULT_TILE_PORT,
    private val userAgent: String = DEFAULT_USER_AGENT,
    private val sourceLookup: (String) -> RasterTileSource? = RasterTileSourceRegistry::byKey,
) : Closeable {
    private val running = AtomicBoolean(true)
    private val loopbackAddress: InetAddress = InetAddress.getByAddress(byteArrayOf(127, 0, 0, 1))
    private val serverSocket = ServerSocket(requestedPort, 64, loopbackAddress)
    public val port: Int = serverSocket.localPort
    private val workers = Executors.newFixedThreadPool(4) { runnable ->
        Thread(runnable, "AgameMapTileServer").apply { isDaemon = true }
    }

    init {
        workers.execute {
            while (running.get()) {
                try {
                    val client = serverSocket.accept()
                    workers.execute { handle(client) }
                } catch (_: Exception) {
                    if (running.get()) Thread.sleep(30)
                }
            }
        }
    }

    public fun tileUrl(sourceKey: String): String =
        "http://${loopbackAddress.hostAddress}:$port/tiles/$sourceKey/$TILE_URL_VERSION/{z}/{x}/{y}.png"

    private fun handle(socket: Socket) {
        socket.use {
            try {
                socket.soTimeout = 20_000
                val input = BufferedInputStream(socket.getInputStream())
                val requestLine = readLine(input) ?: return
                while (true) {
                    val line = readLine(input) ?: break
                    if (line.isEmpty()) break
                }
                val path = requestLine.split(' ').getOrNull(1)?.substringBefore('?').orEmpty()
                val parts = path.trim('/').split('/')
                if (parts.size !in 5..6 || parts[0] != "tiles") {
                    respond(socket, 404, "text/plain", "Not found".toByteArray())
                    return
                }
                val zIndex = parts.size - 3
                val sourceKey = parts[1]
                val z = parts[zIndex].toIntOrNull()
                val x = parts[zIndex + 1].toIntOrNull()
                val y = parts[zIndex + 2].substringBefore('.').toIntOrNull()
                if (z == null || x == null || y == null || z !in 0..22) {
                    respond(socket, 400, "text/plain", "Bad tile".toByteArray())
                    return
                }
                val local = manager?.tile(sourceKey, z, x, y)
                if (local != null) {
                    respond(socket, 200, imageContentType(local), local)
                    return
                }
                val source = sourceLookup(sourceKey)
                if (source == null) {
                    respond(socket, 404, "text/plain", "Unknown source".toByteArray())
                    return
                }
                val upstream = fetch(source, z, x, y)
                if (upstream == null) {
                    respond(socket, 404, "text/plain", "Tile unavailable".toByteArray())
                } else {
                    respond(socket, 200, imageContentType(upstream), upstream)
                }
            } catch (_: Exception) {
                runCatching { respond(socket, 500, "text/plain", "Tile error".toByteArray()) }
            }
        }
    }

    private fun fetch(source: RasterTileSource, z: Int, x: Int, y: Int): ByteArray? {
        var connection: HttpURLConnection? = null
        return try {
            connection = (URL(source.tileUrl(z, x, y)).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000
                readTimeout = 15_000
                requestMethod = "GET"
                setRequestProperty("User-Agent", userAgent)
                setRequestProperty("Accept", "image/png,image/jpeg,image/webp,*/*")
            }
            if (connection.responseCode !in 200..299) null
            else connection.inputStream.use { it.readBytes() }
        } catch (_: Exception) {
            null
        } finally {
            connection?.disconnect()
        }
    }

    private fun respond(socket: Socket, status: Int, contentType: String, body: ByteArray) {
        val reason = when (status) {
            200 -> "OK"
            400 -> "Bad Request"
            404 -> "Not Found"
            else -> "Server Error"
        }
        val header = buildString {
            append("HTTP/1.1 $status $reason\r\n")
            append("Content-Type: $contentType\r\n")
            append("Content-Length: ${body.size}\r\n")
            append("Cache-Control: ${if (status == 200) "public, max-age=86400" else "no-store"}\r\n")
            append("Connection: close\r\n\r\n")
        }.toByteArray()
        val out = BufferedOutputStream(socket.getOutputStream())
        out.write(header)
        out.write(body)
        out.flush()
    }

    private fun imageContentType(data: ByteArray): String = when {
        data.size >= 8 &&
            data[0] == 0x89.toByte() && data[1] == 0x50.toByte() &&
            data[2] == 0x4E.toByte() && data[3] == 0x47.toByte() -> "image/png"
        data.size >= 2 && data[0] == 0xFF.toByte() && data[1] == 0xD8.toByte() -> "image/jpeg"
        data.size >= 12 &&
            data[0] == 'R'.code.toByte() && data[1] == 'I'.code.toByte() &&
            data[2] == 'F'.code.toByte() && data[3] == 'F'.code.toByte() &&
            data[8] == 'W'.code.toByte() && data[9] == 'E'.code.toByte() &&
            data[10] == 'B'.code.toByte() && data[11] == 'P'.code.toByte() -> "image/webp"
        else -> "application/octet-stream"
    }

    private fun readLine(input: BufferedInputStream): String? {
        val buffer = StringBuilder()
        while (true) {
            val value = input.read()
            if (value == -1) return if (buffer.isEmpty()) null else buffer.toString()
            if (value == '\n'.code) return buffer.toString().trimEnd('\r')
            buffer.append(value.toChar())
            if (buffer.length > 8192) return null
        }
    }

    public override fun close() {
        running.set(false)
        runCatching { serverSocket.close() }
        workers.shutdownNow()
    }

    public companion object {
        public const val DEFAULT_TILE_PORT: Int = 48765
        public const val DEFAULT_USER_AGENT: String = "agame-common-tile-proxy/1.0"
        private const val TILE_URL_VERSION = "hq2"
    }
}
