package com.navai.app.weather

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WeatherResponseSynthesizerTest {

    private fun createSampleForecast(
        currentTemp: Double = 28.4,
        apparentTemp: Double = 31.0,
        currentPrecipitation: Double = 0.0,
        currentWeatherCode: Int = 1,
        hourlyProbabilities: List<Int> = listOf(10, 15, 20, 25),
        hourlyPrecipitation: List<Double> = listOf(0.0, 0.0, 0.0, 0.0),
        todayPrecipitationProbability: Int = 20,
        tomorrowWeatherCode: Int = 2,
        tomorrowMaxTemp: Double = 32.0,
        tomorrowMinTemp: Double = 22.0,
        tomorrowPrecipitationProbability: Int = 15
    ): WeatherForecast {
        return WeatherForecast(
            latitude = 20.9320,
            longitude = 85.2530,
            timezone = "auto",
            current = CurrentWeather(
                temperature = currentTemp,
                apparentTemperature = apparentTemp,
                precipitation = currentPrecipitation,
                weatherCode = currentWeatherCode
            ),
            hourly = HourlyWeather(
                times = listOf("10:00", "11:00", "12:00", "13:00"),
                temperatures = listOf(28.0, 29.0, 30.0, 31.0),
                precipitationProbabilities = hourlyProbabilities,
                precipitations = hourlyPrecipitation,
                weatherCodes = listOf(1, 1, 1, 1)
            ),
            daily = DailyWeather(
                dates = listOf("2026-11-24", "2026-11-25"),
                weatherCodes = listOf(1, tomorrowWeatherCode),
                temperatureMax = listOf(30.0, tomorrowMaxTemp),
                temperatureMin = listOf(20.0, tomorrowMinTemp),
                precipitationProbabilityMax = listOf(todayPrecipitationProbability, tomorrowPrecipitationProbability)
            )
        )
    }

    @Test
    fun testSynthesizeGeneralWeather_withPlaceName() {
        val forecast = createSampleForecast(currentTemp = 28.4, apparentTemp = 30.0, currentWeatherCode = 0)
        val speech = WeatherResponseSynthesizer.synthesizeGeneralWeather(forecast, "Sarang, Odisha")

        assertTrue(speech.contains("In Sarang, Odisha, it's currently 28 degrees Celsius with clear skies."))
    }

    @Test
    fun testSynthesizeGeneralWeather_withoutPlaceName() {
        val forecast = createSampleForecast(currentTemp = 24.0, apparentTemp = 24.0, currentWeatherCode = 2)
        val speech = WeatherResponseSynthesizer.synthesizeGeneralWeather(forecast, null)

        assertTrue(speech.contains("It's currently 24 degrees Celsius with partly cloudy skies."))
    }

    @Test
    fun testSynthesizeGeneralWeather_highHeatWarning() {
        val forecast = createSampleForecast(currentTemp = 38.0, apparentTemp = 42.0, currentWeatherCode = 0)
        val speech = WeatherResponseSynthesizer.synthesizeGeneralWeather(forecast, "Bhubaneswar")

        assertTrue(speech.contains("Stay hydrated and keep in the shade if you're heading outdoors."))
    }

    @Test
    fun testSynthesizeRainOrUmbrella_whenRainingNow() {
        val forecast = createSampleForecast(
            currentTemp = 22.0,
            apparentTemp = 22.0,
            currentPrecipitation = 3.5,
            currentWeatherCode = 63 // moderate rain
        )
        val umbrellaSpeech = WeatherResponseSynthesizer.synthesizeRainOrUmbrella(
            forecast, "Cuttack", isUmbrellaQuestion = true
        )
        assertTrue(umbrellaSpeech.contains("Yes, it's currently raining in Cuttack"))
        assertTrue(umbrellaSpeech.contains("You will definitely need an umbrella."))

        val rainSpeech = WeatherResponseSynthesizer.synthesizeRainOrUmbrella(
            forecast, "Cuttack", isUmbrellaQuestion = false
        )
        assertTrue(rainSpeech.contains("It is currently raining in Cuttack"))
    }

    @Test
    fun testSynthesizeRainOrUmbrella_whenRainLikelyLater() {
        val forecast = createSampleForecast(
            currentTemp = 26.0,
            apparentTemp = 26.0,
            currentPrecipitation = 0.0,
            currentWeatherCode = 2,
            hourlyProbabilities = listOf(10, 40, 75, 80),
            todayPrecipitationProbability = 75
        )
        val speech = WeatherResponseSynthesizer.synthesizeRainOrUmbrella(
            forecast, "Sarang", isUmbrellaQuestion = true
        )
        assertTrue(speech.contains("Rain is likely later today"))
        assertTrue(umbrellaSpeechHasUmbrellaAdvice(speech))
    }

    private fun umbrellaSpeechHasUmbrellaAdvice(speech: String): Boolean {
        return speech.contains("umbrella", ignoreCase = true)
    }

    @Test
    fun testSynthesizeRainOrUmbrella_whenNoRainExpected() {
        val forecast = createSampleForecast(
            currentTemp = 27.0,
            apparentTemp = 27.0,
            currentPrecipitation = 0.0,
            currentWeatherCode = 0,
            hourlyProbabilities = listOf(5, 5, 0, 0),
            todayPrecipitationProbability = 5
        )
        val speech = WeatherResponseSynthesizer.synthesizeRainOrUmbrella(
            forecast, "Dhenkanal", isUmbrellaQuestion = true
        )
        assertTrue(speech.contains("No rain is expected in Dhenkanal today."))
        assertTrue(speech.contains("You shouldn't need an umbrella."))
    }

    @Test
    fun testSynthesizeTomorrowWeather() {
        val forecast = createSampleForecast(
            tomorrowWeatherCode = 2,
            tomorrowMaxTemp = 31.0,
            tomorrowMinTemp = 21.0,
            tomorrowPrecipitationProbability = 10
        )
        val speech = WeatherResponseSynthesizer.synthesizeTomorrowWeather(forecast, "Sarang, Odisha")

        assertTrue(speech.contains("Tomorrow in Sarang, Odisha, expect partly cloudy skies"))
        assertTrue(speech.contains("high of 31 degrees"))
        assertTrue(speech.contains("low of 21 degrees"))
    }
}
