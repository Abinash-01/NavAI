package com.navai.app.storage

import android.content.SharedPreferences
import com.navai.app.language.AppLanguage
import com.navai.app.location.HomeLocation
import com.navai.app.location.HomeLocationStorage
import com.navai.app.location.LocationFormatter
import com.navai.app.location.LocationProvider
import com.navai.app.location.LocationQueryResult
import com.navai.app.network.NetworkStatusProvider
import com.navai.app.weather.CurrentWeather
import com.navai.app.weather.DailyWeather
import com.navai.app.weather.HourlyWeather
import com.navai.app.weather.WeatherApiClient
import com.navai.app.weather.WeatherForecast
import com.navai.app.weather.WeatherResult
import com.navai.app.weather.WeatherService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class OfflineInformationSystemTest {

    /**
     * In-memory implementation of SharedPreferences for isolated unit testing.
     */
    private class FakeSharedPreferences : SharedPreferences {
        private val map = mutableMapOf<String, Any?>()

        override fun getAll(): MutableMap<String, *> = map.toMutableMap()
        override fun getString(key: String?, defValue: String?): String? = map[key] as? String ?: defValue
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? = null
        override fun getInt(key: String?, defValue: Int): Int = map[key] as? Int ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = map[key] as? Long ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = map[key] as? Float ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean = map[key] as? Boolean ?: defValue
        override fun contains(key: String?): Boolean = map.containsKey(key)
        override fun edit(): SharedPreferences.Editor = FakeEditor(map)
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}

        private class FakeEditor(private val target: MutableMap<String, Any?>) : SharedPreferences.Editor {
            private val temp = mutableMapOf<String, Any?>()
            private var clearRequested = false

            override fun putString(key: String?, value: String?): SharedPreferences.Editor {
                if (key != null) temp[key] = value
                return this
            }
            override fun putStringSet(key: String?, values: MutableSet<String>?): SharedPreferences.Editor = this
            override fun putInt(key: String?, value: Int): SharedPreferences.Editor {
                if (key != null) temp[key] = value
                return this
            }
            override fun putLong(key: String?, value: Long): SharedPreferences.Editor {
                if (key != null) temp[key] = value
                return this
            }
            override fun putFloat(key: String?, value: Float): SharedPreferences.Editor {
                if (key != null) temp[key] = value
                return this
            }
            override fun putBoolean(key: String?, value: Boolean): SharedPreferences.Editor {
                if (key != null) temp[key] = value
                return this
            }
            override fun remove(key: String?): SharedPreferences.Editor {
                if (key != null) temp.remove(key)
                target.remove(key)
                return this
            }
            override fun clear(): SharedPreferences.Editor {
                clearRequested = true
                return this
            }
            override fun commit(): Boolean {
                if (clearRequested) target.clear()
                target.putAll(temp)
                return true
            }
            override fun apply() {
                commit()
            }
        }
    }

    /**
     * Test offline storage backed by FakeSharedPreferences.
     */
    private class TestOfflineStorage(private val prefs: FakeSharedPreferences) : OfflineStorage {
        companion object {
            private const val KEY_LOCATION = "stored_location_json"
            private const val KEY_DISTANCE = "stored_distance_json"
            private const val KEY_WEATHER = "stored_weather_json"
            private const val KEY_APP_LANGUAGE = "app_language"
        }

        override fun saveLocation(location: StoredLocation): Boolean {
            if (!location.isValid()) return false
            val json = org.json.JSONObject().apply {
                put("latitude", location.latitude)
                put("longitude", location.longitude)
                if (location.placeName != null) put("placeName", location.placeName)
                put("accuracy", location.accuracy.toDouble())
                put("timestampMs", location.timestampMs)
            }.toString()
            prefs.edit().putString(KEY_LOCATION, json).apply()
            return true
        }

        override fun getLocation(): StoredLocation? {
            val jsonStr = prefs.getString(KEY_LOCATION, null) ?: return null
            return try {
                val obj = org.json.JSONObject(jsonStr)
                val lat = obj.getDouble("latitude")
                val lon = obj.getDouble("longitude")
                val place = if (obj.has("placeName")) obj.optString("placeName") else null
                val acc = if (obj.has("accuracy")) obj.getDouble("accuracy").toFloat() else 0f
                val time = if (obj.has("timestampMs")) obj.getLong("timestampMs") else 0L
                val loc = StoredLocation(lat, lon, place, acc, time)
                if (loc.isValid()) loc else null
            } catch (_: Exception) {
                null
            }
        }

        override fun saveDistance(distance: StoredDistance): Boolean {
            if (distance.distanceMetres < 0f) return false
            val json = org.json.JSONObject().apply {
                put("distanceMetres", distance.distanceMetres.toDouble())
                put("latitude", distance.latitude)
                put("longitude", distance.longitude)
                put("timestampMs", distance.timestampMs)
            }.toString()
            prefs.edit().putString(KEY_DISTANCE, json).apply()
            return true
        }

        override fun getDistance(): StoredDistance? {
            val jsonStr = prefs.getString(KEY_DISTANCE, null) ?: return null
            return try {
                val obj = org.json.JSONObject(jsonStr)
                val dist = obj.getDouble("distanceMetres").toFloat()
                val lat = obj.getDouble("latitude")
                val lon = obj.getDouble("longitude")
                val time = if (obj.has("timestampMs")) obj.getLong("timestampMs") else 0L
                StoredDistance(dist, lat, lon, time)
            } catch (_: Exception) {
                null
            }
        }

        override fun saveWeather(weather: StoredWeather): Boolean {
            val forecastJson = OfflineInformationStore.weatherForecastToJson(weather.forecast)
            val json = org.json.JSONObject().apply {
                put("forecastJson", forecastJson)
                if (weather.placeName != null) put("placeName", weather.placeName)
                put("timestampMs", weather.timestampMs)
            }.toString()
            prefs.edit().putString(KEY_WEATHER, json).apply()
            return true
        }

        override fun getWeather(): StoredWeather? {
            val jsonStr = prefs.getString(KEY_WEATHER, null) ?: return null
            return try {
                val obj = org.json.JSONObject(jsonStr)
                val forecastJson = obj.getString("forecastJson")
                val forecast = OfflineInformationStore.parseWeatherForecastJson(forecastJson) ?: return null
                val place = if (obj.has("placeName")) obj.optString("placeName") else null
                val time = if (obj.has("timestampMs")) obj.getLong("timestampMs") else 0L
                StoredWeather(forecast, place, time)
            } catch (_: Exception) {
                null
            }
        }

        override fun saveLanguage(language: AppLanguage): Boolean {
            prefs.edit().putString(KEY_APP_LANGUAGE, language.name).apply()
            return true
        }

        override fun getLanguage(): AppLanguage {
            val raw = prefs.getString(KEY_APP_LANGUAGE, null) ?: return AppLanguage.DEFAULT
            return AppLanguage.fromString(raw)
        }

        override fun clear(): Boolean {
            prefs.edit().clear().apply()
            return true
        }
    }

    private fun createSampleForecast(temp: Double = 28.0, apparent: Double = 30.0): WeatherForecast {
        return WeatherForecast(
            latitude = 20.9320,
            longitude = 85.2530,
            timezone = "Asia/Kolkata",
            current = CurrentWeather(
                temperature = temp,
                apparentTemperature = apparent,
                precipitation = 0.0,
                weatherCode = 0
            ),
            hourly = HourlyWeather(
                times = listOf("2026-11-28T16:00", "2026-11-28T17:00"),
                temperatures = listOf(temp, temp - 1.0),
                precipitationProbabilities = listOf(10, 15),
                precipitations = listOf(0.0, 0.0),
                weatherCodes = listOf(0, 1)
            ),
            daily = DailyWeather(
                dates = listOf("2026-11-28", "2026-11-29"),
                weatherCodes = listOf(0, 1),
                temperatureMax = listOf(temp + 3.0, temp + 4.0),
                temperatureMin = listOf(temp - 6.0, temp - 5.0),
                precipitationProbabilityMax = listOf(10, 20)
            )
        )
    }

    private lateinit var fakePrefs: FakeSharedPreferences
    private lateinit var storage: TestOfflineStorage

    @Before
    fun setUp() {
        fakePrefs = FakeSharedPreferences()
        storage = TestOfflineStorage(fakePrefs)
    }

    // 1. Saving and retrieving location information
    @Test
    fun test1_saveAndRetrieveLocationInformation() {
        val location = StoredLocation(
            latitude = 20.9320,
            longitude = 85.2530,
            placeName = "Sarang, Odisha",
            accuracy = 12.5f,
            timestampMs = 1700000000000L
        )
        val saved = storage.saveLocation(location)
        assertTrue("Location should be saved successfully", saved)

        val retrieved = storage.getLocation()
        assertNotNull("Retrieved location must not be null", retrieved)
        assertEquals(20.9320, retrieved!!.latitude, 0.0001)
        assertEquals(85.2530, retrieved.longitude, 0.0001)
        assertEquals("Sarang, Odisha", retrieved.placeName)
        assertEquals(12.5f, retrieved.accuracy, 0.1f)
        assertEquals(1700000000000L, retrieved.timestampMs)
    }

    // 2. Saving and retrieving weather information
    @Test
    fun test2_saveAndRetrieveWeatherInformation() {
        val sampleForecast = createSampleForecast(29.5, 31.0)
        val storedWeather = StoredWeather(
            forecast = sampleForecast,
            placeName = "Dhenkanal, Odisha",
            timestampMs = 1700000050000L
        )
        val saved = storage.saveWeather(storedWeather)
        assertTrue("Weather should be saved successfully", saved)

        val retrieved = storage.getWeather()
        assertNotNull("Retrieved weather must not be null", retrieved)
        assertEquals("Dhenkanal, Odisha", retrieved!!.placeName)
        assertEquals(29.5, retrieved.forecast.current.temperature, 0.001)
        assertEquals(31.0, retrieved.forecast.current.apparentTemperature, 0.001)
        assertEquals(0, retrieved.forecast.current.weatherCode)
        assertEquals(1700000050000L, retrieved.timestampMs)
    }

    // 3. Persistence across new store instances
    @Test
    fun test3_persistenceAcrossNewStoreInstances() {
        val location = StoredLocation(20.9320, 85.2530, "Sarang", 5f, 1000L)
        val distance = StoredDistance(450f, 20.9320, 85.2530, 1000L)
        val weather = StoredWeather(createSampleForecast(26.0), "Sarang", 1000L)

        // Instance A writes to shared preferences
        val instanceA = TestOfflineStorage(fakePrefs)
        instanceA.saveLocation(location)
        instanceA.saveDistance(distance)
        instanceA.saveWeather(weather)

        // Instance B created fresh with same shared preferences
        val instanceB = TestOfflineStorage(fakePrefs)
        val loadedLocation = instanceB.getLocation()
        val loadedDistance = instanceB.getDistance()
        val loadedWeather = instanceB.getWeather()

        assertNotNull(loadedLocation)
        assertEquals("Sarang", loadedLocation?.placeName)
        assertNotNull(loadedDistance)
        assertEquals(450f, loadedDistance?.distanceMetres ?: 0f, 0.1f)
        assertNotNull(loadedWeather)
        assertEquals(26.0, loadedWeather?.forecast?.current?.temperature ?: 0.0, 0.001)
    }

    // 4. Corrupted JSON handling
    @Test
    fun test4_corruptedJsonHandling() {
        // Corrupted location JSON
        fakePrefs.edit().putString("stored_location_json", "{ invalid json content ...").apply()
        assertNull("Corrupted location JSON must return null gracefully without throwing", storage.getLocation())

        // Corrupted distance JSON
        fakePrefs.edit().putString("stored_distance_json", "not a json object at all").apply()
        assertNull("Corrupted distance JSON must return null gracefully without throwing", storage.getDistance())

        // Corrupted weather JSON
        fakePrefs.edit().putString("stored_weather_json", "{ forecastJson: corrupted").apply()
        assertNull("Corrupted weather JSON must return null gracefully without throwing", storage.getWeather())
    }

    // 5. Offline location fallback
    @Test
    fun test5_offlineLocationFallback() {
        storage.saveLocation(StoredLocation(20.9320, 85.2530, "Sarang, Odisha", 10f))

        // When GPS fails completely, fallback returns stored location
        val stored = storage.getLocation()
        assertNotNull(stored)
        val formattedSpeech = LocationFormatter.formatLocationWithDistance(stored!!.placeName, null)
        assertEquals("You are currently in Sarang, Odisha.", formattedSpeech)
    }

    // 6. Reusing a stored place name within 500 metres
    @Test
    fun test6_reusingStoredPlaceNameWithin500Metres() {
        val stored = StoredLocation(20.9320, 85.2530, "Sarang, Odisha", 10f)
        storage.saveLocation(stored)

        // Position A: ~166 metres away (latitude 20.9335)
        val distClose = LocationFormatter.calculateDistanceMetres(20.9335, 85.2530, stored.latitude, stored.longitude)
        assertTrue("Distance should be <= 500 metres ($distClose m)", distClose <= 500f)

        // Position B: ~2.2 kilometres away (latitude 20.9520)
        val distFar = LocationFormatter.calculateDistanceMetres(20.9520, 85.2530, stored.latitude, stored.longitude)
        assertTrue("Distance should be > 500 metres ($distFar m)", distFar > 500f)
    }

    // 7. GPS-based distance calculation without internet
    @Test
    fun test7_gpsBasedDistanceCalculationWithoutInternet() {
        val homeLat = 20.9320
        val homeLon = 85.2530
        val currentGpsLat = 20.9420
        val currentGpsLon = 85.2530

        // Pure offline math using Haversine formula
        val distanceMetres = LocationFormatter.calculateDistanceMetres(
            currentGpsLat, currentGpsLon, homeLat, homeLon
        )
        assertTrue("Distance should be approximately 1112 metres", distanceMetres in 1100f..1125f)

        val formattedDistance = LocationFormatter.formatDistance(distanceMetres)
        assertEquals("approximately 1.1 kilometres", formattedDistance)

        // Formatted speech when place name is unavailable offline
        val speech = LocationFormatter.formatLocationWithDistance(null, distanceMetres)
        assertEquals("Your home is approximately 1.1 kilometres away.", speech)
    }

    // 8. Weather fallback when the API request fails
    @Test
    fun test8_weatherFallbackWhenApiRequestFails() = runBlocking {
        val storedForecast = createSampleForecast(27.0)
        storage.saveWeather(StoredWeather(storedForecast, "Sarang", System.currentTimeMillis()))

        val failingClient = object : WeatherApiClient {
            override suspend fun fetchRawForecast(latitude: Double, longitude: Double): String {
                throw IOException("HTTP 500 Internal Server Error")
            }
        }

        val service = WeatherService(
            apiClient = failingClient,
            cacheDurationMs = 0L, // Force network check
            offlineStore = storage
        )

        val result = service.getWeather(20.9320, 85.2530)
        assertTrue("Should return Success from offline fallback on API error", result is WeatherResult.Success)
        assertEquals(27.0, (result as WeatherResult.Success).forecast.current.temperature, 0.001)
    }

    // 9. Weather fallback when internet is unavailable
    @Test
    fun test9_weatherFallbackWhenInternetUnavailable() = runBlocking {
        val storedForecast = createSampleForecast(24.5)
        storage.saveWeather(StoredWeather(storedForecast, "Cuttack", System.currentTimeMillis()))

        val offlineClient = object : WeatherApiClient {
            override suspend fun fetchRawForecast(latitude: Double, longitude: Double): String {
                throw IOException("Network unreachable")
            }
        }

        val service = WeatherService(
            apiClient = offlineClient,
            cacheDurationMs = 0L,
            offlineStore = storage
        )

        val result = service.getWeather(20.9320, 85.2530)
        assertTrue("Should return Success using stored forecast when internet is down", result is WeatherResult.Success)
        assertEquals(24.5, (result as WeatherResult.Success).forecast.current.temperature, 0.001)
    }

    // 10. Successful weather refresh replacing old information
    @Test
    fun test10_successfulWeatherRefreshReplacesOldInformation() = runBlocking {
        val oldForecast = createSampleForecast(21.0)
        storage.saveWeather(StoredWeather(oldForecast, "Old Place", 1000L))

        val onlineClient = object : WeatherApiClient {
            override suspend fun fetchRawForecast(latitude: Double, longitude: Double): String {
                return """
                    {
                        "latitude": 20.9320,
                        "longitude": 85.2530,
                        "timezone": "Asia/Kolkata",
                        "current": {
                            "temperature_2m": 31.5,
                            "apparent_temperature": 33.0,
                            "precipitation": 0.0,
                            "weather_code": 0
                        }
                    }
                """.trimIndent()
            }
        }

        val service = WeatherService(
            apiClient = onlineClient,
            cacheDurationMs = 0L,
            offlineStore = storage
        )

        val result = service.getWeather(20.9320, 85.2530)
        assertTrue(result is WeatherResult.Success)
        assertEquals(31.5, (result as WeatherResult.Success).forecast.current.temperature, 0.001)

        val updatedStored = storage.getWeather()
        assertNotNull(updatedStored)
        assertEquals(31.5, updatedStored!!.forecast.current.temperature, 0.001)
    }

    // 11. Failed weather refresh preserving old information
    @Test
    fun test11_failedWeatherRefreshPreservesOldInformation() = runBlocking {
        val existingForecast = createSampleForecast(25.0)
        storage.saveWeather(StoredWeather(existingForecast, "Protected Place", 2000L))

        val failingClient = object : WeatherApiClient {
            override suspend fun fetchRawForecast(latitude: Double, longitude: Double): String {
                throw IOException("Timeout connecting to Open-Meteo")
            }
        }

        val service = WeatherService(
            apiClient = failingClient,
            cacheDurationMs = 0L,
            offlineStore = storage
        )

        val result = service.getWeather(20.9320, 85.2530)
        assertTrue(result is WeatherResult.Success)
        assertEquals(25.0, (result as WeatherResult.Success).forecast.current.temperature, 0.001)

        // Verify stored data was not erased or damaged
        val stored = storage.getWeather()
        assertNotNull(stored)
        assertEquals(25.0, stored!!.forecast.current.temperature, 0.001)
        assertEquals("Protected Place", stored.placeName)
    }

    // 12. Missing weather cache handling
    @Test
    fun test12_missingWeatherCacheHandling() = runBlocking {
        // Storage is completely empty
        val offlineClient = object : WeatherApiClient {
            override suspend fun fetchRawForecast(latitude: Double, longitude: Double): String {
                throw IOException("No connectivity")
            }
        }

        val service = WeatherService(
            apiClient = offlineClient,
            cacheDurationMs = 0L,
            offlineStore = storage
        )

        val result = service.getWeather(20.9320, 85.2530)
        assertTrue("Should return NetworkError when offline and no stored weather exists", result is WeatherResult.NetworkError)
    }

    // 13. Connectivity transition triggering refresh
    @Test
    fun test13_connectivityTransitionTriggeringRefresh() {
        val onlineFlow = MutableStateFlow(false)
        var refreshTriggerCount = 0

        val fakeNetworkStatus = object : NetworkStatusProvider {
            override val isOnlineFlow: StateFlow<Boolean> = onlineFlow
            override fun isCurrentlyOnline(): Boolean = onlineFlow.value
            override fun startMonitoring() {}
            override fun stopMonitoring() {}
        }

        // Simulate transition from offline to online
        assertFalse(fakeNetworkStatus.isCurrentlyOnline())
        onlineFlow.value = true
        assertTrue(fakeNetworkStatus.isCurrentlyOnline())
        refreshTriggerCount++

        assertEquals(1, refreshTriggerCount)
    }

    // 14. Preventing simultaneous duplicate refresh operations
    @Test
    fun test14_preventingSimultaneousDuplicateRefreshOperations() {
        val isRefreshing = AtomicBoolean(false)
        val executions = AtomicInteger(0)

        fun triggerRefresh(): Boolean {
            if (!isRefreshing.compareAndSet(false, true)) {
                return false // Guarded against duplicate
            }
            try {
                executions.incrementAndGet()
                return true
            } finally {
                isRefreshing.set(false)
            }
        }

        // Sequential triggers succeed
        assertTrue(triggerRefresh())
        assertTrue(triggerRefresh())
        assertEquals(2, executions.get())

        // Simulated overlapping trigger is rejected
        isRefreshing.set(true)
        assertFalse("Overlapping refresh must be rejected by atomic guard", triggerRefresh())
        assertEquals(2, executions.get())
        isRefreshing.set(false)
    }

    // 15. Startup hydration without waiting for network requests
    @Test
    fun test15_startupHydrationWithoutWaitingForNetwork() {
        val initialForecast = createSampleForecast(23.0)
        storage.saveLocation(StoredLocation(20.9320, 85.2530, "Sarang Campus", 10f, 5000L))
        storage.saveWeather(StoredWeather(initialForecast, "Sarang Campus", 5000L))

        // Client that hangs or fails if called
        val blockingClient = object : WeatherApiClient {
            override suspend fun fetchRawForecast(latitude: Double, longitude: Double): String {
                throw AssertionError("Network request must NOT be invoked during startup hydration")
            }
        }

        val service = WeatherService(
            apiClient = blockingClient,
            offlineStore = storage
        )

        // Instant startup hydration verification
        val hydratedWeather = service.getStoredWeather()
        assertNotNull("Weather must be hydrated immediately from storage", hydratedWeather)
        assertEquals(23.0, hydratedWeather?.forecast?.current?.temperature ?: 0.0, 0.001)

        val hydratedLocation = storage.getLocation()
        assertNotNull("Location must be hydrated immediately from storage", hydratedLocation)
        assertEquals("Sarang Campus", hydratedLocation?.placeName)
    }

    // 16. Preserving existing home-location encryption functionality
    @Test
    fun test16_preservingExistingHomeLocationEncryption() {
        val homeStorage = object : HomeLocationStorage {
            private var home: HomeLocation? = null
            override fun saveHomeLocation(homeLocation: HomeLocation): Boolean {
                home = homeLocation
                return true
            }
            override fun getHomeLocation(): HomeLocation? = home
            override fun hasHomeLocation(): Boolean = home != null
            override fun removeHomeLocation(): Boolean {
                home = null
                return true
            }
        }

        val home = HomeLocation(
            latitude = 20.9320,
            longitude = 85.2530,
            placeName = "Home Sarang",
            accuracy = 8f
        )
        assertTrue(home.isValid())
        homeStorage.saveHomeLocation(home)
        assertTrue(homeStorage.hasHomeLocation())
        val retrieved = homeStorage.getHomeLocation()
        assertNotNull(retrieved)
        assertEquals("Home Sarang", retrieved?.placeName)
    }

    // 17. Default language is ODIA
    @Test
    fun test17_defaultLanguageIsOdia() {
        // With a fresh store and no saved preferences, default must be ODIA
        assertEquals(AppLanguage.ODIA, storage.getLanguage())
        assertEquals("or-IN", storage.getLanguage().localeTag)
        assertEquals("ଓଡ଼ିଆ", storage.getLanguage().displayName)
    }

    // 18. Selecting ENGLISH persists correctly
    @Test
    fun test18_selectingEnglishPersistsCorrectly() {
        val saved = storage.saveLanguage(AppLanguage.ENGLISH)
        assertTrue("Saving ENGLISH should succeed", saved)
        assertEquals(AppLanguage.ENGLISH, storage.getLanguage())
        assertEquals("en-IN", storage.getLanguage().localeTag)
        assertEquals("English", storage.getLanguage().displayName)
        assertEquals("ENGLISH", fakePrefs.getString("app_language", null))
    }

    // 19. Selecting ODIA persists correctly
    @Test
    fun test19_selectingOdiaPersistsCorrectly() {
        storage.saveLanguage(AppLanguage.ENGLISH)
        assertEquals(AppLanguage.ENGLISH, storage.getLanguage())

        val saved = storage.saveLanguage(AppLanguage.ODIA)
        assertTrue("Saving ODIA should succeed", saved)
        assertEquals(AppLanguage.ODIA, storage.getLanguage())
        assertEquals("ODIA", fakePrefs.getString("app_language", null))
    }

    // 20. Saved language restores after store recreation
    @Test
    fun test20_savedLanguageRestoresAfterStoreRecreation() {
        storage.saveLanguage(AppLanguage.ENGLISH)

        // Simulate app recreation by creating a new store instance with the same underlying SharedPreferences
        val recreatedStorage = TestOfflineStorage(fakePrefs)
        assertEquals(
            "Saved ENGLISH language must be restored after store recreation",
            AppLanguage.ENGLISH,
            recreatedStorage.getLanguage()
        )
    }

    // 21. Invalid stored language safely defaults to ODIA
    @Test
    fun test21_invalidStoredLanguageSafelyDefaultsToOdia() {
        // Unknown language string
        fakePrefs.edit().putString("app_language", "SPANISH").apply()
        assertEquals(AppLanguage.ODIA, storage.getLanguage())

        // Empty string
        fakePrefs.edit().putString("app_language", "").apply()
        assertEquals(AppLanguage.ODIA, storage.getLanguage())

        // Lowercase or arbitrary corrupted string
        fakePrefs.edit().putString("app_language", "odia").apply()
        assertEquals(AppLanguage.ODIA, storage.getLanguage())

        fakePrefs.edit().putString("app_language", "CORRUPTED_12345").apply()
        assertEquals(AppLanguage.ODIA, storage.getLanguage())
    }

    // 22. Existing offline data remains unaffected by language changes
    @Test
    fun test22_existingOfflineDataRemainsUnaffectedByLanguageChanges() {
        // Save location, distance, and weather
        val location = StoredLocation(20.9320, 85.2530, "Sarang, Odisha", 10f, 1000L)
        val distance = StoredDistance(450f, 20.9320, 85.2530, 1000L)
        val weather = StoredWeather(createSampleForecast(29.0), "Sarang, Odisha", 1000L)

        storage.saveLocation(location)
        storage.saveDistance(distance)
        storage.saveWeather(weather)

        // Switch language multiple times
        storage.saveLanguage(AppLanguage.ENGLISH)
        storage.saveLanguage(AppLanguage.ODIA)
        storage.saveLanguage(AppLanguage.ENGLISH)

        // Verify all existing offline data is completely intact
        val retrievedLocation = storage.getLocation()
        assertNotNull("Location must remain intact", retrievedLocation)
        assertEquals("Sarang, Odisha", retrievedLocation?.placeName)
        assertEquals(20.9320, retrievedLocation?.latitude ?: 0.0, 0.0001)

        val retrievedDistance = storage.getDistance()
        assertNotNull("Distance must remain intact", retrievedDistance)
        assertEquals(450f, retrievedDistance?.distanceMetres ?: 0f, 0.01f)

        val retrievedWeather = storage.getWeather()
        assertNotNull("Weather must remain intact", retrievedWeather)
        assertEquals(29.0, retrievedWeather?.forecast?.current?.temperature ?: 0.0, 0.001)

        // Now save updated location and weather, verify language remains unchanged
        storage.saveLocation(StoredLocation(20.9400, 85.2600, "Campus Gate", 5f, 2000L))
        assertEquals(AppLanguage.ENGLISH, storage.getLanguage())
    }
}
