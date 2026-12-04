package com.navai.app.language

import java.util.Locale

/**
 * Supported application languages in NavAI.
 * ODIA is the default application language; ENGLISH is the alternative.
 */
enum class AppLanguage(
    val languageCode: String,
    val localeTag: String,
    val locale: Locale,
    val displayName: String
) {
    ODIA(
        languageCode = "or",
        localeTag = "or-IN",
        locale = Locale.forLanguageTag("or-IN"),
        displayName = "ଓଡ଼ିଆ"
    ),
    ENGLISH(
        languageCode = "en",
        localeTag = "en-IN",
        locale = Locale.forLanguageTag("en-IN"),
        displayName = "English"
    );

    companion object {
        val DEFAULT: AppLanguage = ODIA

        /**
         * Safely parses a string into an AppLanguage, defaulting to ODIA if null or invalid.
         */
        fun fromString(value: String?): AppLanguage {
            if (value.isNullOrBlank()) return DEFAULT
            return try {
                valueOf(value.trim().uppercase(Locale.ROOT))
            } catch (_: Exception) {
                DEFAULT
            }
        }
    }
}
