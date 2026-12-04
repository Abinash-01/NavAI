package com.navai.app.weather

/**
 * Data class representing an interpreted WMO weather condition.
 */
data class InterpretedWeather(
    val shortCondition: String,
    val accessibleDescription: String,
    val isRain: Boolean = false,
    val isSevere: Boolean = false
)

/**
 * Interprets WMO Weather Interpretation Codes (WW) into natural, accessible spoken English.
 * Codes standardized by World Meteorological Organization.
 */
object WeatherCodeInterpreter {

    /**
     * Translates WMO weather code into full structured interpretation.
     */
    fun interpret(code: Int): InterpretedWeather {
        return when (code) {
            0 -> InterpretedWeather("clear skies", "clear skies", isRain = false)
            1 -> InterpretedWeather("mainly clear skies", "mainly clear skies", isRain = false)
            2 -> InterpretedWeather("partly cloudy skies", "partly cloudy skies", isRain = false)
            3 -> InterpretedWeather("overcast skies", "overcast skies", isRain = false)
            45 -> InterpretedWeather("foggy conditions", "foggy conditions", isRain = false)
            48 -> InterpretedWeather("depositing rime fog", "depositing rime fog", isRain = false)
            51 -> InterpretedWeather("light drizzle", "light drizzle", isRain = true)
            53 -> InterpretedWeather("moderate drizzle", "moderate drizzle", isRain = true)
            55 -> InterpretedWeather("dense drizzle", "dense drizzle", isRain = true)
            56, 57 -> InterpretedWeather("freezing drizzle", "freezing drizzle", isRain = true)
            61 -> InterpretedWeather("slight rain", "slight rain", isRain = true)
            63 -> InterpretedWeather("moderate rain", "moderate rain", isRain = true)
            65 -> InterpretedWeather("heavy rain", "heavy rain", isRain = true)
            66, 67 -> InterpretedWeather("freezing rain", "freezing rain", isRain = true)
            71 -> InterpretedWeather("slight snowfall", "slight snowfall", isRain = false)
            73 -> InterpretedWeather("moderate snowfall", "moderate snowfall", isRain = false)
            75 -> InterpretedWeather("heavy snowfall", "heavy snowfall", isRain = false)
            77 -> InterpretedWeather("snow grains", "snow grains", isRain = false)
            80 -> InterpretedWeather("slight rain showers", "slight rain showers", isRain = true)
            81 -> InterpretedWeather("moderate rain showers", "moderate rain showers", isRain = true)
            82 -> InterpretedWeather("violent rain showers", "violent rain showers", isRain = true, isSevere = true)
            85, 86 -> InterpretedWeather("snow showers", "snow showers", isRain = false)
            95 -> InterpretedWeather("thunderstorm", "thunderstorm", isRain = true, isSevere = true)
            96 -> InterpretedWeather("thunderstorm with slight hail", "thunderstorm with slight hail", isRain = true, isSevere = true)
            99 -> InterpretedWeather("thunderstorm with heavy hail", "thunderstorm with heavy hail", isRain = true, isSevere = true)
            else -> InterpretedWeather("typical seasonal conditions", "typical seasonal conditions", isRain = false)
        }
    }

    /**
     * Translates WMO weather code into human-friendly condition description.
     */
    fun describeCondition(code: Int): String = interpret(code).shortCondition

    /**
     * Determines whether the weather code corresponds to active precipitation (rain/drizzle/showers/storms).
     */
    fun isRainCode(code: Int): Boolean = interpret(code).isRain

    /**
     * Checks if weather is clear or sunny.
     */
    fun isClearOrSunny(code: Int): Boolean = code == 0 || code == 1

    /**
     * Checks if weather is predominantly cloudy.
     */
    fun isCloudy(code: Int): Boolean = code == 2 || code == 3
}
