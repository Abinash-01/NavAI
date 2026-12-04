package com.navai.app.storage

import android.content.Context
import android.content.SharedPreferences
import com.navai.app.language.AppLanguage
import com.navai.app.weather.CurrentWeather
import com.navai.app.weather.DailyWeather
import com.navai.app.weather.HourlyWeather
import com.navai.app.weather.WeatherForecast
import org.json.JSONArray
import org.json.JSONObject

/**
 * Model representing persistently cached location information.
 */
data class StoredLocation(
    val latitude: Double,
    val longitude: Double,
    val placeName: String?,
    val accuracy: Float,
    val timestampMs: Long = System.currentTimeMillis()
) {
    fun isValid(): Boolean {
        if (latitude !in -90.0..90.0 || longitude !in -180.0..180.0) return false
        if (latitude == 0.0 && longitude == 0.0) return false
        return true
    }
}

/**
 * Model representing persistently cached straight-line distance to saved home.
 */
data class StoredDistance(
    val distanceMetres: Float,
    val latitude: Double,
    val longitude: Double,
    val timestampMs: Long = System.currentTimeMillis()
)

/**
 * Model representing persistently cached weather information.
 */
data class StoredWeather(
    val forecast: WeatherForecast,
    val placeName: String?,
    val timestampMs: Long = System.currentTimeMillis()
)

/**
 * Interface contract for offline information storage to support decoupled unit testing.
 */
interface OfflineStorage {
    fun saveLocation(location: StoredLocation): Boolean
    fun getLocation(): StoredLocation?
    fun saveDistance(distance: StoredDistance): Boolean
    fun getDistance(): StoredDistance?
    fun saveWeather(weather: StoredWeather): Boolean
    fun getWeather(): StoredWeather?
    fun saveLanguage(language: AppLanguage): Boolean
    fun getLanguage(): AppLanguage
    fun clear(): Boolean
}

/**
 * Persistent offline information store for NavAI.
 * Uses a dedicated SharedPreferences file ("navai_offline_info_prefs") with JSON serialization.
 * Operates completely offline with zero extra dependencies and non-blocking apply() writes.
 */
class OfflineInformationStore(
    private val context: Context,
    private val customStorage: OfflineStorage? = null
) : OfflineStorage {

    companion object {
        const val PREFS_NAME = "navai_offline_info_prefs"
        private const val KEY_LOCATION_JSON = "stored_location_json"
        private const val KEY_DISTANCE_JSON = "stored_distance_json"
        private const val KEY_WEATHER_JSON = "stored_weather_json"
        const val KEY_APP_LANGUAGE = "app_language"

        /**
         * Serializes a WeatherForecast object to a JSON string.
         */
        fun weatherForecastToJson(forecast: WeatherForecast): String {
            val root = JSONObject()
            root.put("latitude", forecast.latitude)
            root.put("longitude", forecast.longitude)
            root.put("timezone", forecast.timezone)

            val currentObj = JSONObject().apply {
                put("temperature_2m", forecast.current.temperature)
                put("apparent_temperature", forecast.current.apparentTemperature)
                put("precipitation", forecast.current.precipitation)
                put("weather_code", forecast.current.weatherCode)
            }
            root.put("current", currentObj)

            val hourlyObj = JSONObject().apply {
                put("time", JSONArray(forecast.hourly.times))
                put("temperature_2m", JSONArray(forecast.hourly.temperatures))
                put("precipitation_probability", JSONArray(forecast.hourly.precipitationProbabilities))
                put("precipitation", JSONArray(forecast.hourly.precipitations))
                put("weather_code", JSONArray(forecast.hourly.weatherCodes))
            }
            root.put("hourly", hourlyObj)

            val dailyObj = JSONObject().apply {
                put("time", JSONArray(forecast.daily.dates))
                put("weather_code", JSONArray(forecast.daily.weatherCodes))
                put("temperature_2m_max", JSONArray(forecast.daily.temperatureMax))
                put("temperature_2m_min", JSONArray(forecast.daily.temperatureMin))
                put("precipitation_probability_max", JSONArray(forecast.daily.precipitationProbabilityMax))
            }
            root.put("daily", dailyObj)

            return root.toString()
        }

        /**
         * Deserializes a JSON string into a WeatherForecast object.
         */
        fun parseWeatherForecastJson(jsonStr: String): WeatherForecast? {
            return try {
                val root = JSONObject(jsonStr)
                val latitude = root.getDouble("latitude")
                val longitude = root.getDouble("longitude")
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

                WeatherForecast(
                    latitude = latitude,
                    longitude = longitude,
                    timezone = timezone,
                    current = current,
                    hourly = HourlyWeather(hourlyTimes, hourlyTemps, hourlyProbs, hourlyPrecip, hourlyCodes),
                    daily = DailyWeather(dailyTimes, dailyCodes, dailyMaxTemps, dailyMinTemps, dailyMaxProbs)
                )
            } catch (_: Exception) {
                null
            }
        }
    }

    private val prefs: SharedPreferences? by lazy {
        try {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        } catch (_: Exception) {
            null
        }
    }

    // In-memory fallback used when SharedPreferences is unavailable (e.g. JVM unit tests)
    private var jvmFallbackLocation: StoredLocation? = null
    private var jvmFallbackDistance: StoredDistance? = null
    private var jvmFallbackWeather: StoredWeather? = null
    private var jvmFallbackLanguage: AppLanguage = AppLanguage.DEFAULT

    override fun saveLocation(location: StoredLocation): Boolean {
        if (customStorage != null) return customStorage.saveLocation(location)
        if (!location.isValid()) return false

        val json = JSONObject().apply {
            put("latitude", location.latitude)
            put("longitude", location.longitude)
            if (location.placeName != null) {
                put("placeName", location.placeName)
            }
            put("accuracy", location.accuracy.toDouble())
            put("timestampMs", location.timestampMs)
        }.toString()

        val sp = prefs
        return if (sp != null) {
            sp.edit().putString(KEY_LOCATION_JSON, json).apply()
            jvmFallbackLocation = location
            true
        } else {
            jvmFallbackLocation = location
            true
        }
    }

    override fun getLocation(): StoredLocation? {
        if (customStorage != null) return customStorage.getLocation()
        val sp = prefs ?: return jvmFallbackLocation
        val jsonStr = sp.getString(KEY_LOCATION_JSON, null) ?: return jvmFallbackLocation

        return try {
            val obj = JSONObject(jsonStr)
            val lat = obj.getDouble("latitude")
            val lon = obj.getDouble("longitude")
            val place = if (obj.has("placeName")) obj.optString("placeName") else null
            val acc = if (obj.has("accuracy")) obj.getDouble("accuracy").toFloat() else 0f
            val time = if (obj.has("timestampMs")) obj.getLong("timestampMs") else System.currentTimeMillis()
            val loc = StoredLocation(lat, lon, place, acc, time)
            if (loc.isValid()) loc else jvmFallbackLocation
        } catch (_: Exception) {
            jvmFallbackLocation
        }
    }

    override fun saveDistance(distance: StoredDistance): Boolean {
        if (customStorage != null) return customStorage.saveDistance(distance)
        if (distance.distanceMetres < 0f) return false

        val json = JSONObject().apply {
            put("distanceMetres", distance.distanceMetres.toDouble())
            put("latitude", distance.latitude)
            put("longitude", distance.longitude)
            put("timestampMs", distance.timestampMs)
        }.toString()

        val sp = prefs
        return if (sp != null) {
            sp.edit().putString(KEY_DISTANCE_JSON, json).apply()
            jvmFallbackDistance = distance
            true
        } else {
            jvmFallbackDistance = distance
            true
        }
    }

    override fun getDistance(): StoredDistance? {
        if (customStorage != null) return customStorage.getDistance()
        val sp = prefs ?: return jvmFallbackDistance
        val jsonStr = sp.getString(KEY_DISTANCE_JSON, null) ?: return jvmFallbackDistance

        return try {
            val obj = JSONObject(jsonStr)
            val dist = obj.getDouble("distanceMetres").toFloat()
            val lat = obj.getDouble("latitude")
            val lon = obj.getDouble("longitude")
            val time = if (obj.has("timestampMs")) obj.getLong("timestampMs") else System.currentTimeMillis()
            StoredDistance(dist, lat, lon, time)
        } catch (_: Exception) {
            jvmFallbackDistance
        }
    }

    override fun saveWeather(weather: StoredWeather): Boolean {
        if (customStorage != null) return customStorage.saveWeather(weather)

        val forecastJson = weatherForecastToJson(weather.forecast)
        val json = JSONObject().apply {
            put("forecastJson", forecastJson)
            if (weather.placeName != null) {
                put("placeName", weather.placeName)
            }
            put("timestampMs", weather.timestampMs)
        }.toString()

        val sp = prefs
        return if (sp != null) {
            sp.edit().putString(KEY_WEATHER_JSON, json).apply()
            jvmFallbackWeather = weather
            true
        } else {
            jvmFallbackWeather = weather
            true
        }
    }

    override fun getWeather(): StoredWeather? {
        if (customStorage != null) return customStorage.getWeather()
        val sp = prefs ?: return jvmFallbackWeather
        val jsonStr = sp.getString(KEY_WEATHER_JSON, null) ?: return jvmFallbackWeather

        return try {
            val obj = JSONObject(jsonStr)
            val forecastJson = obj.getString("forecastJson")
            val forecast = parseWeatherForecastJson(forecastJson) ?: return jvmFallbackWeather
            val place = if (obj.has("placeName")) obj.optString("placeName") else null
            val time = if (obj.has("timestampMs")) obj.getLong("timestampMs") else System.currentTimeMillis()
            StoredWeather(forecast, place, time)
        } catch (_: Exception) {
            jvmFallbackWeather
        }
    }

    override fun saveLanguage(language: AppLanguage): Boolean {
        if (customStorage != null) return customStorage.saveLanguage(language)
        jvmFallbackLanguage = language
        val sp = prefs ?: return true
        sp.edit().putString(KEY_APP_LANGUAGE, language.name).apply()
        return true
    }

    override fun getLanguage(): AppLanguage {
        if (customStorage != null) return customStorage.getLanguage()
        val sp = prefs ?: return jvmFallbackLanguage
        val raw = sp.getString(KEY_APP_LANGUAGE, null) ?: return jvmFallbackLanguage
        return AppLanguage.fromString(raw)
    }

    override fun clear(): Boolean {
        if (customStorage != null) return customStorage.clear()
        jvmFallbackLocation = null
        jvmFallbackDistance = null
        jvmFallbackWeather = null
        jvmFallbackLanguage = AppLanguage.DEFAULT
        val sp = prefs ?: return true
        sp.edit().clear().apply()
        return true
    }
}
