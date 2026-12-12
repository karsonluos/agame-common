package com.robining.games.frame.network

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

private const val ELEVATION_TIMEOUT_MS = 12_000
private const val ELEVATION_MAX_ROUNDS = 3

/**
 * Elevation lookup shared by the altitude-query page and marker detail.
 * Tries OpenTopoData (SRTM 30m) first, then falls back to Open-Meteo, across up to
 * 3 rounds (12s connect/read timeout per attempt). Returns metres, or null on failure.
 */
public suspend fun queryElevationMeters(latitude: Double, longitude: Double): Double? = withContext(Dispatchers.IO) {
    if (!latitude.isFinite() || !longitude.isFinite() || latitude !in -90.0..90.0 || longitude !in -180.0..180.0) {
        return@withContext null
    }
    for (round in 0 until ELEVATION_MAX_ROUNDS) {
        ensureActive()
        fetchFromOpenTopoData(latitude, longitude)?.let { return@withContext it }
        ensureActive()
        fetchFromOpenMeteo(latitude, longitude)?.let { return@withContext it }
        if (round < ELEVATION_MAX_ROUNDS - 1) {
            delay(500L * (round + 1))
        }
    }
    null
}

private fun fetchFromOpenTopoData(latitude: Double, longitude: Double): Double? = runCatching {
    val url = URL("https://api.opentopodata.org/v1/srtm30m?locations=$latitude,$longitude")
    val body = httpGetText(url) ?: return@runCatching null
    val results = JSONObject(body).optJSONArray("results") ?: return@runCatching null
    if (results.length() == 0) return@runCatching null
    val first = results.optJSONObject(0) ?: return@runCatching null
    if (first.isNull("elevation")) return@runCatching null
    first.optDouble("elevation").takeIf { it.isFinite() }
}.getOrNull()

private fun fetchFromOpenMeteo(latitude: Double, longitude: Double): Double? = runCatching {
    val url = URL("https://api.open-meteo.com/v1/elevation?latitude=$latitude&longitude=$longitude")
    val body = httpGetText(url) ?: return@runCatching null
    val json = JSONObject(body)
    val array = json.optJSONArray("elevation")
    if (array != null && array.length() > 0 && !array.isNull(0)) {
        return@runCatching array.optDouble(0).takeIf { it.isFinite() }
    }
    if (!json.isNull("elevation")) {
        return@runCatching json.optDouble("elevation").takeIf { it.isFinite() }
    }
    null
}.getOrNull()

private fun httpGetText(url: URL): String? {
    val connection = (url.openConnection() as HttpURLConnection).apply {
        connectTimeout = ELEVATION_TIMEOUT_MS
        readTimeout = ELEVATION_TIMEOUT_MS
        requestMethod = "GET"
    }
    return try {
        if (connection.responseCode !in 200..299) null
        else connection.inputStream.bufferedReader().use { it.readText() }
    } finally {
        connection.disconnect()
    }
}
