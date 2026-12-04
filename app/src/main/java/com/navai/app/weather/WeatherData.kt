package com.navai.app.weather

data class CurrentWeather(
    val temperature: Double,
    val apparentTemperature: Double,
    val precipitation: Double,
    val weatherCode: Int
)

data class HourlyWeather(
    val times: List<String>,
    val temperatures: List<Double>,
    val precipitationProbabilities: List<Int>,
    val precipitations: List<Double>,
    val weatherCodes: List<Int>
)

data class DailyWeather(
    val dates: List<String>,
    val weatherCodes: List<Int>,
    val temperatureMax: List<Double>,
    val temperatureMin: List<Double>,
    val precipitationProbabilityMax: List<Int>
)

data class WeatherForecast(
    val latitude: Double,
    val longitude: Double,
    val timezone: String,
    val current: CurrentWeather,
    val hourly: HourlyWeather,
    val daily: DailyWeather
)

sealed class WeatherResult {
    data class Success(val forecast: WeatherForecast) : WeatherResult()
    data class NetworkError(val message: String) : WeatherResult()
    data class ApiError(val message: String) : WeatherResult()
    object LocationUnavailable : WeatherResult()
}

enum class WeatherIntent {
    GENERAL,
    RAIN_OR_UMBRELLA,
    TOMORROW
}
