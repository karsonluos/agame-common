package com.robining.games.frame.weather

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import kotlin.math.floor
import org.json.JSONObject

class WeatherHttpException(val status: Int) : IOException("Weather HTTP $status")

private fun validateLocation(latitude: Double, longitude: Double) {
    require(latitude in -90.0..90.0 && longitude in -180.0..180.0)
}

// Synchronous calls. Hosts choose the IO dispatcher and control location access and caching.
private fun getWeather(endpoint: String, timeoutMs: Int): String {
    val connection = URL(endpoint).openConnection() as HttpURLConnection
    try {
        connection.instanceFollowRedirects = false
        connection.connectTimeout = timeoutMs
        connection.readTimeout = timeoutMs
        val status = connection.responseCode
        if (status !in 200..299) throw WeatherHttpException(status)
        return connection.inputStream.use { stream ->
            val out = ByteArrayOutputStream()
            val buffer = ByteArray(4096)
            while (true) {
                val count = stream.read(buffer)
                if (count < 0) break
                require(out.size() + count <= 128 * 1024)
                out.write(buffer, 0, count)
            }
            out.toString("UTF-8")
        }
    } finally {
        connection.disconnect()
    }
}

data class CurrentWeather(
    val timestampSec: Long? = null,
    val temperatureC: Double,
    val feelsLikeC: Double? = null,
    val tempMaxC: Double? = null,
    val tempMinC: Double? = null,
    val description: String = "",
    val main: String = "",
    val icon: String = "",
    val weatherId: Int? = null,
    val humidity: Int? = null,
    val windMetersPerSecond: Double? = null,
    val windDegree: Int? = null,
    val gustMetersPerSecond: Double? = null,
    val pressureHpa: Double? = null,
    val seaLevelHpa: Double? = null,
    val groundLevelHpa: Double? = null,
    val sunriseSec: Long? = null,
    val sunsetSec: Long? = null,
    val timezoneOffsetSec: Int? = null,
)

fun parseCurrentWeather(text: String, strict: Boolean = true): CurrentWeather {
    val root = JSONObject(text)
    val main = root.optJSONObject("main") ?: JSONObject()
    val temp = main.optDouble("temp", Double.NaN) - 273.15
    if (strict) require(temp.isFinite() && temp in -100.0..80.0)
    val weather = root.getJSONArray("weather").getJSONObject(0)
    val icon = weather.optString("icon")
    if (strict) require(icon.matches(Regex("[0-9]{2}[dn]")))
    val wind = root.optJSONObject("wind")
    val sys = root.optJSONObject("sys")

    fun JSONObject.finiteOrNull(name: String): Double? =
        optDouble(name).takeIf { it.isFinite() && !it.isNaN() }

    return CurrentWeather(
        timestampSec = root.optLong("dt").takeIf { it > 0 },
        temperatureC = temp,
        feelsLikeC = main.finiteOrNull("feels_like")?.minus(273.15),
        tempMaxC = main.finiteOrNull("temp_max")?.minus(273.15),
        tempMinC = main.finiteOrNull("temp_min")?.minus(273.15),
        description = weather.optString("description", if (strict) "" else weather.optString("main", "--")),
        main = weather.optString("main"),
        icon = icon,
        weatherId = weather.optInt("id", 0).takeIf { it > 0 },
        humidity = main.optInt("humidity", -1).takeIf { it in 0..100 },
        windMetersPerSecond = wind?.finiteOrNull("speed")?.takeIf { it >= 0 },
        windDegree = wind?.optInt("deg", -1)?.takeIf { it in 0..359 },
        gustMetersPerSecond = wind?.finiteOrNull("gust")?.takeIf { it >= 0 },
        pressureHpa = main.finiteOrNull("pressure")?.takeIf { it > 0 },
        seaLevelHpa = main.finiteOrNull("sea_level")?.takeIf { it > 0 },
        groundLevelHpa = main.finiteOrNull("grnd_level")?.takeIf { it > 0 },
        sunriseSec = sys?.optLong("sunrise")?.takeIf { it > 0 },
        sunsetSec = sys?.optLong("sunset")?.takeIf { it > 0 },
        timezoneOffsetSec = root.optInt("timezone", 0),
    )
}

/** Forecast temperatures on the calendar day at the requested location. */
internal fun forecastRange(body: String, offsetSeconds: Int, nowSeconds: Long): ClosedFloatingPointRange<Double>? {
    val root = JSONObject(body)
    val offset = root.optJSONObject("city")?.optInt("timezone", offsetSeconds) ?: offsetSeconds
    require(offset in -64800..64800)
    fun day(time: Long) = floor((time + offset) / 86400.0)
    val today = day(nowSeconds)
    val entries = root.optJSONArray("list") ?: return null
    val temperatures = buildList {
        for (index in 0 until entries.length()) {
            val item = entries.optJSONObject(index) ?: continue
            if (day(item.optLong("dt", 0L)) != today) continue
            val kelvin = item.optJSONObject("main")?.optDouble("temp", Double.NaN) ?: continue
            if (kelvin.isFinite()) add(kelvin - 273.15)
        }
    }
    return if (temperatures.isEmpty()) null else temperatures.min()..temperatures.max()
}

class OpenWeatherClient(
    private val apiKey: String,
    private val timeoutMs: Int = 8000,
    private val decimals: Int = 5,
) {
    init {
        require(apiKey.matches(Regex("[A-Za-z0-9]+")))
        require(timeoutMs > 0 && decimals in 0..8)
    }

    private fun endpoint(path: String, latitude: Double, longitude: Double): String {
        validateLocation(latitude, longitude)
        val coords = String.format(Locale.US, "lat=%.${decimals}f&lon=%.${decimals}f", latitude, longitude)
        return "https://api.openweathermap.org/data/2.5/$path?$coords&appid=$apiKey"
    }

    fun current(latitude: Double, longitude: Double, language: String, strict: Boolean = true): CurrentWeather {
        require(language.matches(Regex("[a-zA-Z_-]+")))
        val url = endpoint("weather", latitude, longitude)
        return parseCurrentWeather(getWeather("$url&lang=$language", timeoutMs), strict)
    }

    fun todayRange(latitude: Double, longitude: Double, offsetSeconds: Int): ClosedFloatingPointRange<Double>? =
        forecastRange(getWeather(endpoint("forecast", latitude, longitude), timeoutMs), offsetSeconds,
            System.currentTimeMillis() / 1000)
}

data class OpenMeteoReading(val temperatureC: Double, val windKmh: Double, val sunrise: String?, val sunset: String?)

object OpenMeteoClient {
    fun fetch(latitude: Double, longitude: Double): String {
        validateLocation(latitude, longitude)
        return getWeather(
            "https://api.open-meteo.com/v1/forecast?latitude=$latitude&longitude=$longitude" +
                "&current=temperature_2m,apparent_temperature,weather_code,wind_speed_10m," +
                "relative_humidity_2m,surface_pressure&daily=sunrise,sunset&timezone=auto&forecast_days=1",
            8000,
        )
    }

    fun parse(body: String): OpenMeteoReading {
        val json = JSONObject(body)
        val current = json.getJSONObject("current")
        val temp = current.getDouble("temperature_2m")
        val wind = current.getDouble("wind_speed_10m")
        require(temp.isFinite() && wind.isFinite())
        val daily = json.optJSONObject("daily")
        return OpenMeteoReading(temp, wind, daily?.optJSONArray("sunrise")?.optString(0),
            daily?.optJSONArray("sunset")?.optString(0))
    }
}
