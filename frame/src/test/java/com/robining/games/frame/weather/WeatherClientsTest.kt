package com.robining.games.frame.weather

import org.junit.Assert.*
import org.junit.Test

class WeatherClientsTest {
    @Test fun currentAndPartialResponses() {
        val current = parseCurrentWeather("""{"weather":[{"icon":"03d"}],"main":{"temp":293.15,"humidity":110}}""")
        assertEquals(20.0, current.temperatureC, 1e-8)
        assertNull(current.humidity)
        val partial = """{"weather":[{"main":"Clouds"}]}"""
        assertTrue(runCatching { parseCurrentWeather(partial) }.isFailure)
        val reading = parseCurrentWeather(partial, strict = false)
        assertTrue(reading.temperatureC.isNaN())
        assertEquals("Clouds", reading.description)
    }

    @Test fun forecastUsesCityDay() {
        val response = """{"city":{"timezone":3600},"list":[
            {"dt":82799,"main":{"temp":220}},{"dt":82800,"main":{"temp":270.15}},
            {"dt":86405,"main":{"temp":280.15}},{"dt":169200,"main":{"temp":300}}]}"""
        val range = forecastRange(response, 0, 83000)!!
        assertEquals(-3.0, range.start, 1e-8)
        assertEquals(7.0, range.endInclusive, 1e-8)
        assertNull(forecastRange(response, 0, 300000))
    }

    @Test fun meteoRequiresWindAndTemperature() {
        val reading = OpenMeteoClient.parse("""{"current":{"temperature_2m":0,"wind_speed_10m":12.1}}""")
        assertNull(reading.sunset)
        assertEquals(12.1, reading.windKmh, 0.0)
        assertTrue(runCatching { OpenMeteoClient.parse("""{"current":{"temperature_2m":2}}""") }.isFailure)
    }
}
