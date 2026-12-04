package com.navai.app.weather

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

class WeatherServiceTest {

    private val sampleValidJson = """
        {
          "latitude": 20.93,
          "longitude": 85.25,
          "current": {
            "time": "2026-11-24T12:00",
            "temperature_2m": 29.5,
            "apparent_temperature": 32.1,
            "precipitation": 0.0,
            "weather_code": 1
          },
          "hourly": {
            "time": ["2026-11-24T12:00", "2026-11-24T13:00"],
            "temperature_2m": [29.5, 30.1],
            "precipitation_probability": [10, 15],
            "precipitation": [0.0, 0.0],
            "weather_code": [1, 1]
          },
          "daily": {
            "time": ["2026-11-24", "2026-11-25"],
            "weather_code": [1, 2],
            "temperature_2m_max": [31.5, 32.0],
            "temperature_2m_min": [21.0, 22.0],
            "precipitation_probability_max": [15, 20]
          }
        }
    """.trimIndent()

    @Test
    fun testGetWeather_parsesValidOpenMeteoJson() = runBlocking {
        var callCount = 0
        val fakeClient = object : WeatherApiClient {
            override suspend fun fetchRawForecast(latitude: Double, longitude: Double): String {
                callCount++
                return sampleValidJson
            }
        }

        val service = WeatherService(apiClient = fakeClient)
        val result = service.getWeather(20.9320, 85.2530)

        assertTrue(result is WeatherResult.Success)
        val forecast = (result as WeatherResult.Success).forecast
        assertEquals(29.5, forecast.current.temperature, 0.01)
        assertEquals(32.1, forecast.current.apparentTemperature, 0.01)
        assertEquals(0.0, forecast.current.precipitation, 0.01)
        assertEquals(1, forecast.current.weatherCode)

        assertEquals(2, forecast.hourly.temperatures.size)
        assertEquals(2, forecast.daily.dates.size)
        assertEquals(32.0, forecast.daily.temperatureMax[1], 0.01)
        assertEquals(1, callCount)
    }

    @Test
    fun testGetWeather_usesCacheWithinTtlAndThreshold() = runBlocking {
        var callCount = 0
        val fakeClient = object : WeatherApiClient {
            override suspend fun fetchRawForecast(latitude: Double, longitude: Double): String {
                callCount++
                return sampleValidJson
            }
        }

        val service = WeatherService(apiClient = fakeClient)

        // First call at Sarang
        val r1 = service.getWeather(20.9320, 85.2530)
        assertTrue(r1 is WeatherResult.Success)
        assertEquals(1, callCount)

        // Second call 200m away immediately -> should hit cache
        val r2 = service.getWeather(20.9330, 85.2540)
        assertTrue(r2 is WeatherResult.Success)
        assertEquals(1, callCount) // Call count remains 1
    }

    @Test
    fun testGetWeather_networkFailure_returnsNetworkError() = runBlocking {
        val failingClient = object : WeatherApiClient {
            override suspend fun fetchRawForecast(latitude: Double, longitude: Double): String {
                throw IOException("Network unreachable")
            }
        }

        val service = WeatherService(apiClient = failingClient)
        val result = service.getWeather(20.9320, 85.2530)

        assertTrue(result is WeatherResult.NetworkError)
        assertEquals("Network unreachable", (result as WeatherResult.NetworkError).message)
    }

    @Test
    fun testGetWeather_invalidJson_returnsApiError() = runBlocking {
        val malformedClient = object : WeatherApiClient {
            override suspend fun fetchRawForecast(latitude: Double, longitude: Double): String {
                return "{ invalid json"
            }
        }

        val service = WeatherService(apiClient = malformedClient)
        val result = service.getWeather(20.9320, 85.2530)

        assertTrue(result is WeatherResult.ApiError)
    }

    @Test
    fun testGetQuickWeatherForAnnouncement_usesCachedWhenFreshUnavailableOrOffline() = runBlocking {
        val cachedForecast = WeatherForecast(
            latitude = 20.93,
            longitude = 85.25,
            timezone = "auto",
            current = CurrentWeather(27.0, 29.0, 0.0, 2),
            hourly = HourlyWeather(emptyList(), emptyList(), emptyList(), emptyList(), emptyList()),
            daily = DailyWeather(emptyList(), emptyList(), emptyList(), emptyList(), emptyList())
        )

        val failingClient = object : WeatherApiClient {
            override suspend fun fetchRawForecast(latitude: Double, longitude: Double): String {
                throw IOException("Offline")
            }
        }

        val service = WeatherService(apiClient = failingClient, cacheDurationMs = 1_000L)
        // Save older cache (10s old, beyond 1s TTL)
        service.saveWeatherToStorage(cachedForecast, "Sarang", timestampMs = 1_000L)

        // When online and fresh API fails -> falls back to cached weather
        val fromFailure = service.getQuickWeatherForAnnouncement(
            latitude = 20.93,
            longitude = 85.25,
            placeName = "Sarang",
            isOnline = true,
            timeoutMs = 500L,
            currentTimeMs = 20_000L
        )
        assertNotNull(fromFailure)
        assertEquals(27.0, fromFailure!!.current.temperature, 0.01)
        assertEquals(2, fromFailure.current.weatherCode)

        // When offline -> returns cached immediately without calling API
        val fromOffline = service.getQuickWeatherForAnnouncement(
            latitude = 20.93,
            longitude = 85.25,
            placeName = "Sarang",
            isOnline = false,
            timeoutMs = 500L,
            currentTimeMs = 20_000L
        )
        assertNotNull(fromOffline)
        assertEquals(27.0, fromOffline!!.current.temperature, 0.01)

        // When slow API times out -> falls back to cached without long wait
        val slowClient = object : WeatherApiClient {
            override suspend fun fetchRawForecast(latitude: Double, longitude: Double): String {
                kotlinx.coroutines.delay(5_000L)
                return sampleValidJson
            }
        }
        val slowService = WeatherService(apiClient = slowClient, cacheDurationMs = 1_000L)
        slowService.saveWeatherToStorage(cachedForecast, "Sarang", timestampMs = 1_000L)
        val fromTimeout = slowService.getQuickWeatherForAnnouncement(
            latitude = 20.93,
            longitude = 85.25,
            placeName = "Sarang",
            isOnline = true,
            timeoutMs = 100L,
            currentTimeMs = 20_000L
        )
        assertNotNull(fromTimeout)
        assertEquals(27.0, fromTimeout!!.current.temperature, 0.01)
    }
}
