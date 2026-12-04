package com.navai.app.weather

import com.navai.app.language.AppLanguage
import com.navai.app.localization.NarrationLocalizer

/**
 * Synthesizes accessible, natural spoken weather updates based on Open-Meteo forecast data.
 * Supports localized Odia and English updates via NarrationLocalizer.
 */
object WeatherResponseSynthesizer {

    /**
     * Synthesizes a response for a general weather inquiry.
     */
    fun synthesizeGeneralWeather(
        forecast: WeatherForecast,
        placeName: String? = null,
        language: AppLanguage = AppLanguage.ENGLISH
    ): String {
        return NarrationLocalizer.synthesizeGeneralWeather(forecast, placeName, language)
    }

    /**
     * Synthesizes a response specifically focused on rain and umbrella necessity.
     */
    fun synthesizeRainOrUmbrella(
        forecast: WeatherForecast,
        placeName: String? = null,
        isUmbrellaQuestion: Boolean = false,
        language: AppLanguage = AppLanguage.ENGLISH
    ): String {
        return NarrationLocalizer.synthesizeRainOrUmbrella(forecast, placeName, isUmbrellaQuestion, language)
    }

    /**
     * Synthesizes tomorrow's forecast update.
     */
    fun synthesizeTomorrowWeather(
        forecast: WeatherForecast,
        placeName: String? = null,
        language: AppLanguage = AppLanguage.ENGLISH
    ): String {
        return NarrationLocalizer.synthesizeTomorrowWeather(forecast, placeName, language)
    }
}
