package com.navai.app.weather

import com.navai.app.location.LocationFormatter
import com.navai.app.storage.OfflineStorage
import com.navai.app.storage.StoredWeather
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/**
 * Interface contract for Open-Meteo network calls to allow decoupled unit testing.
 */
interface WeatherApiClient {
    suspend fun fetchRawForecast(latitude: Double, longitude: Double): String
}

/**
 * Default HTTP client connecting to Open-Meteo Forecast API.
 */
class DefaultWeatherApiClient : WeatherApiClient {
    override suspend fun fetchRawForecast(latitude: Double, longitude: Double): String = withContext(Dispatchers.IO) {
        val urlString = String.format(
            Locale.US,
            "https://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f&current=temperature_2m,apparent_temperature,precipitation,weather_code&hourly=temperature_2m,precipitation_probability,precipitation,weather_code&daily=weather_code,temperature_2m_max,temperature_2m_min,precipitation_probability_max&timezone=auto",
            latitude,
            longitude
        )

        val url = URL(urlString)
        val connection = url.openConnection() as HttpURLConnection
        connection.requestMethod = "GET"
        connection.connectTimeout = 10_000
        connection.readTimeout = 10_000
        connection.setRequestProperty("Accept", "application/json")

        val responseCode = connection.responseCode
        if (responseCode !in 200..299) {
            connection.disconnect()
            throw IOException("Weather API returned HTTP $responseCode")
        }

        val reader = BufferedReader(InputStreamReader(connection.inputStream))
        val response = StringBuilder()
        var line: String?
        while (reader.readLine().also { line = it } != null) {
            response.append(line)
        }
        reader.close()
        connection.disconnect()
        response.toString()
    }
}

/**
 * Weather repository managing Open-Meteo API requests, JSON decoding, in-memory caching,
 * and persistent offline fallback via OfflineStorage.
 */
class WeatherService(
    private val apiClient: WeatherApiClient = DefaultWeatherApiClient(),
    private val cacheDurationMs: Long = DEFAULT_CACHE_DURATION_MS,
    private val offlineStore: OfflineStorage? = null
) {
    companion object {
        const val DEFAULT_CACHE_DURATION_MS = 15 * 60 * 1000L // 15 minutes
        const val MAX_CACHE_DISTANCE_METRES = 2_000f // 2 km
        const val NETWORK_ERROR_MESSAGE = "I couldn't retrieve the latest weather information. Please check your internet connection."
        const val API_ERROR_MESSAGE = "I couldn't retrieve the weather forecast at this time. Please try again later."
    }

    private data class CachedWeather(
        val forecast: WeatherForecast,
        val timestampMs: Long
    )

    private var cache: CachedWeather? = null

    init {
        hydrateFromStorage()
    }

    /**
     * Hydrates the in-memory cache immediately from persistent offline storage.
     */
    fun hydrateFromStorage(): Boolean {
        val stored = offlineStore?.getWeather() ?: return false
        cache = CachedWeather(stored.forecast, stored.timestampMs)
        return true
    }

    /**
     * Returns the latest stored weather record, if any.
     */
    fun getStoredWeather(): StoredWeather? = offlineStore?.getWeather()

    /**
     * Saves a weather forecast with an associated place name to persistent offline storage.
     */
    fun saveWeatherToStorage(
        forecast: WeatherForecast,
        placeName: String? = null,
        timestampMs: Long = System.currentTimeMillis()
    ): Boolean {
        cache = CachedWeather(forecast, timestampMs)
        return offlineStore?.saveWeather(StoredWeather(forecast, placeName, timestampMs)) ?: true
    }

    /**
     * Retrieves weather forecast for the specified location coordinates.
     * Reuses cached data if within 15 minutes and 2 km of previous query.
     * Falls back to persistent offline storage when internet or API is unavailable.
     */
    suspend fun getWeather(
        latitude: Double,
        longitude: Double,
        currentTimeMs: Long = System.currentTimeMillis()
    ): WeatherResult {
        val cached = cache
        if (cached != null) {
            val age = currentTimeMs - cached.timestampMs
            val distance = LocationFormatter.calculateDistanceMetres(
                cached.forecast.latitude,
                cached.forecast.longitude,
                latitude,
                longitude
            )
            if (age < cacheDurationMs && distance <= MAX_CACHE_DISTANCE_METRES) {
                return WeatherResult.Success(cached.forecast)
            }
        }

        return try {
            val rawJson = apiClient.fetchRawForecast(latitude, longitude)
            val parsedForecast = parseForecastJson(rawJson, latitude, longitude)
            cache = CachedWeather(parsedForecast, currentTimeMs)
            offlineStore?.saveWeather(StoredWeather(parsedForecast, null, currentTimeMs))
            WeatherResult.Success(parsedForecast)
        } catch (e: IOException) {
            val stored = offlineStore?.getWeather()
            if (stored != null) {
                cache = CachedWeather(stored.forecast, stored.timestampMs)
                WeatherResult.Success(stored.forecast)
            } else {
                WeatherResult.NetworkError(e.message ?: NETWORK_ERROR_MESSAGE)
            }
        } catch (e: Exception) {
            val stored = offlineStore?.getWeather()
            if (stored != null) {
                cache = CachedWeather(stored.forecast, stored.timestampMs)
                WeatherResult.Success(stored.forecast)
            } else {
                WeatherResult.ApiError(e.message ?: API_ERROR_MESSAGE)
            }
        }
    }

    /**
     * Returns true if in-memory cached weather is fresh (within cacheDurationMs and 2 km).
     */
    fun hasFreshCache(
        latitude: Double,
        longitude: Double,
        currentTimeMs: Long = System.currentTimeMillis()
    ): Boolean {
        val cached = cache ?: return false
        val age = currentTimeMs - cached.timestampMs
        val distance = LocationFormatter.calculateDistanceMetres(
            cached.forecast.latitude,
            cached.forecast.longitude,
            latitude,
            longitude
        )
        return age < cacheDurationMs && distance <= MAX_CACHE_DISTANCE_METRES
    }

    /**
     * Returns the most recent available weather forecast from in-memory cache or persistent storage,
     * even if older than cacheDurationMs. Returns null if no weather data has ever been cached.
     */
    fun getLatestAvailableWeather(): WeatherForecast? {
        return cache?.forecast ?: offlineStore?.getWeather()?.forecast
    }

    /**
     * Resolves weather for latency-sensitive announcements (such as long-press).
     * - Returns immediately if a fresh cache exists or if offline / coordinates unavailable.
     * - If online and cache is stale/missing, performs a bounded network attempt (default 1500ms)
     *   and falls back immediately to the most recent cached weather on timeout or error.
     */
    suspend fun getQuickWeatherForAnnouncement(
        latitude: Double?,
        longitude: Double?,
        placeName: String?,
        isOnline: Boolean,
        timeoutMs: Long = 1_500L,
        currentTimeMs: Long = System.currentTimeMillis()
    ): WeatherForecast? {
        if (latitude == null || longitude == null) {
            return getLatestAvailableWeather()
        }
        if (hasFreshCache(latitude, longitude, currentTimeMs) || !isOnline) {
            return getLatestAvailableWeather()
        }

        val freshResult = withTimeoutOrNull(timeoutMs) {
            getWeather(latitude, longitude, currentTimeMs)
        }
        if (freshResult is WeatherResult.Success) {
            if (!placeName.isNullOrBlank()) {
                saveWeatherToStorage(freshResult.forecast, placeName, currentTimeMs)
            }
            return freshResult.forecast
        }

        return getLatestAvailableWeather()
    }

    /**
     * Clears cached weather data.
     */
    fun clearCache() {
        cache = null
    }

    /**
     * Parses Open-Meteo JSON response.
     */
    fun parseForecastJson(jsonStr: String, latitude: Double, longitude: Double): WeatherForecast {
        val root = JSONObject(jsonStr)
        val timezone = root.optString("timezone", "auto")

        val currentObj = root.getJSONObject("current")
        val current = CurrentWeather(
            temperature = currentObj.getDouble("temperature_2m"),
            apparentTemperature = currentObj.optDouble("apparent_temperature", currentObj.getDouble("temperature_2m")),
            precipitation = currentObj.optDouble("precipitation", 0.0),
            weatherCode = currentObj.getInt("weather_code")
        )

        val hourlyObj = root.optJSONObject("hourly")
        val hourlyTimes = mutableListOf<String>()
        val hourlyTemps = mutableListOf<Double>()
        val hourlyProbs = mutableListOf<Int>()
        val hourlyPrecip = mutableListOf<Double>()
        val hourlyCodes = mutableListOf<Int>()

        if (hourlyObj != null) {
            val timeArr = hourlyObj.optJSONArray("time")
            val tempArr = hourlyObj.optJSONArray("temperature_2m")
            val probArr = hourlyObj.optJSONArray("precipitation_probability")
            val precipArr = hourlyObj.optJSONArray("precipitation")
            val codeArr = hourlyObj.optJSONArray("weather_code")

            val size = timeArr?.length() ?: 0
            for (i in 0 until size) {
                hourlyTimes.add(timeArr?.optString(i) ?: "")
                hourlyTemps.add(tempArr?.optDouble(i, 0.0) ?: 0.0)
                hourlyProbs.add(probArr?.optInt(i, 0) ?: 0)
                hourlyPrecip.add(precipArr?.optDouble(i, 0.0) ?: 0.0)
                hourlyCodes.add(codeArr?.optInt(i, 0) ?: 0)
            }
        }

        val dailyObj = root.optJSONObject("daily")
        val dailyTimes = mutableListOf<String>()
        val dailyCodes = mutableListOf<Int>()
        val dailyMaxTemps = mutableListOf<Double>()
        val dailyMinTemps = mutableListOf<Double>()
        val dailyMaxProbs = mutableListOf<Int>()

        if (dailyObj != null) {
            val timeArr = dailyObj.optJSONArray("time")
            val codeArr = dailyObj.optJSONArray("weather_code")
            val maxTempArr = dailyObj.optJSONArray("temperature_2m_max")
            val minTempArr = dailyObj.optJSONArray("temperature_2m_min")
            val maxProbArr = dailyObj.optJSONArray("precipitation_probability_max")

            val size = timeArr?.length() ?: 0
            for (i in 0 until size) {
                dailyTimes.add(timeArr?.optString(i) ?: "")
                dailyCodes.add(codeArr?.optInt(i, 0) ?: 0)
                dailyMaxTemps.add(maxTempArr?.optDouble(i, 0.0) ?: 0.0)
                dailyMinTemps.add(minTempArr?.optDouble(i, 0.0) ?: 0.0)
                dailyMaxProbs.add(maxProbArr?.optInt(i, 0) ?: 0)
            }
        }

        return WeatherForecast(
            latitude = latitude,
            longitude = longitude,
            timezone = timezone,
            current = current,
            hourly = HourlyWeather(hourlyTimes, hourlyTemps, hourlyProbs, hourlyPrecip, hourlyCodes),
            daily = DailyWeather(dailyTimes, dailyCodes, dailyMaxTemps, dailyMinTemps, dailyMaxProbs)
        )
    }
}
