package com.navai.app.location

import android.location.Address
import java.util.Locale

/**
 * Formats geographical location information into clean, accessible spoken descriptions
 * and display summaries for blind and partially sighted users.
 *
 * Strict formatting rules:
 * - Excludes Plus Codes (e.g. W7M5+WWF).
 * - Excludes coordinates (latitude/longitude).
 * - Excludes PIN / postal codes.
 * - Excludes house numbers, street names, and standalone alphanumeric codes.
 * - Hierarchy: Locality/village -> Sub-locality / Sub-administrative area -> State -> Country.
 * - Deduplicates place names (e.g. "Odisha, Odisha" -> "Odisha").
 * - Calculates straight-line geographical distance to saved home.
 * - Returns clean fallback if place name is unavailable.
 */
object LocationFormatter {

    private val PLUS_CODE_REGEX = Regex("(?i)\\b[A-Z0-9]{2,8}\\+[A-Z0-9]{2,}\\b")
    private val POSTAL_CODE_REGEX = Regex("\\b\\d{4,10}\\b")
    private val UK_POSTAL_REGEX = Regex("(?i)\\b[A-Z]{1,2}\\d[A-Z\\d]?\\s*\\d[A-Z]{2}\\b")
    private val CANADA_POSTAL_REGEX = Regex("(?i)\\b[A-Z]\\d[A-Z]\\s*\\d[A-Z]\\d\\b")

    const val FALLBACK_SPOKEN = "Your location name is currently unavailable."
    const val FALLBACK_DISPLAY = "Location name unavailable"
    const val NO_HOME_SAVED_PROMPT = "You haven't saved your home location yet. Say, set this location as my home to save it."
    const val HOME_SAVED_SUCCESS = "Your home location has been saved successfully."

    /**
     * Determines whether a single token or place component is a valid geographical place name.
     */
    fun isValidPlaceComponent(candidate: String?): Boolean {
        if (candidate.isNullOrBlank()) return false
        val trimmed = candidate.trim()

        // Reject if it contains a plus sign (Plus Code like W7M5+WWF)
        if (trimmed.contains('+')) return false

        // Reject if it is pure digits, punctuation, or coordinates (e.g. "759146", "20.9320, 85.2530")
        if (trimmed.all { (it.isDigit()) || (it.isWhitespace()) || it == '-' || it == '.' || it == ',' }) return false

        // Reject standalone alphanumeric identifiers (e.g. "W7M5WWF", "8FW4V75V")
        if (!trimmed.contains(' ') && trimmed.any { it.isDigit() } && trimmed.any { it.isLetter() }) {
            return false
        }

        // Reject UK / Canadian postal codes
        if (trimmed.matches(UK_POSTAL_REGEX) || trimmed.matches(CANADA_POSTAL_REGEX)) {
            return false
        }

        // Reject coordinate or generic placeholders
        return !(trimmed.contains("latitude", ignoreCase = true) ||
            trimmed.contains("longitude", ignoreCase = true) ||
            trimmed.contains("coord", ignoreCase = true) ||
            trimmed.equals("null", ignoreCase = true) ||
            trimmed.equals("unknown", ignoreCase = true) ||
            trimmed.contains("unnamed", ignoreCase = true))
    }

    /**
     * Cleans an address field by removing embedded Plus Codes, postal codes, and splitting composite strings.
     */
    fun cleanComponent(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        var text = raw.trim()

        // Remove embedded Plus Codes
        text = text.replace(PLUS_CODE_REGEX, "").trim()
        // Remove embedded postal/PIN codes
        text = text.replace(POSTAL_CODE_REGEX, "").trim()
        text = text.replace(UK_POSTAL_REGEX, "").trim()
        text = text.replace(CANADA_POSTAL_REGEX, "").trim()

        // Clean up redundant commas / spaces resulting from removals
        val parts = text.split(',')
            .map { it.trim() }
            .filter { isValidPlaceComponent(it) }

        return if (parts.isEmpty()) null else parts.joinToString(", ")
    }

    /**
     * Extracts a clean, deduplicated place name string from address components.
     */
    fun extractPlaceName(
        locality: String?,
        subLocality: String?,
        subAdminArea: String?,
        adminArea: String?,
        countryName: String?,
    ): String? {
        val localArea = cleanComponent(locality)
            ?: cleanComponent(subLocality)
            ?: cleanComponent(subAdminArea)

        val state = cleanComponent(adminArea)
        val country = cleanComponent(countryName)

        val components = mutableListOf<String>()
        val seen = mutableSetOf<String>()

        for (candidate in listOfNotNull(localArea, state, country)) {
            val subParts = candidate.split(',').map { it.trim() }.filter { it.isNotBlank() }
            for (part in subParts) {
                val normalized = part.lowercase(Locale.ROOT)
                if (normalized !in seen) {
                    seen.add(normalized)
                    components.add(part)
                }
            }
        }

        return if (components.isEmpty()) null else components.joinToString(", ")
    }

    /**
     * Extracts a clean place name from an Android Address object.
     */
    fun extractPlaceName(address: Address?): String? {
        if (address == null) return null
        return extractPlaceName(
            locality = address.locality,
            subLocality = address.subLocality,
            subAdminArea = address.subAdminArea,
            adminArea = address.adminArea,
            countryName = address.countryName,
        )
    }

    /**
     * Formats place components into a LocationQueryResult according to the required hierarchy:
     * 1. Locality / village (fallback: subLocality, then subAdminArea)
     * 2. State / administrative area (adminArea)
     * 3. Country (countryName)
     *
     * Deduplicates place names and handles missing components gracefully.
     */
    fun formatPlaceComponents(
        locality: String?,
        subLocality: String?,
        subAdminArea: String?,
        adminArea: String?,
        countryName: String?,
    ): LocationQueryResult {
        val formattedPlace = extractPlaceName(locality, subLocality, subAdminArea, adminArea, countryName)

        if (formattedPlace.isNullOrBlank()) {
            return LocationQueryResult.Success(
                spokenDescription = FALLBACK_SPOKEN,
                displaySummary = FALLBACK_DISPLAY,
                placeName = null
            )
        }

        return LocationQueryResult.Success(
            spokenDescription = "You are currently in $formattedPlace.",
            displaySummary = "Location: $formattedPlace",
            placeName = formattedPlace
        )
    }

    /**
     * Formats an Android Address object into a LocationQueryResult.
     */
    fun formatAddress(address: Address?): LocationQueryResult {
        if (address == null) {
            return LocationQueryResult.Success(
                spokenDescription = FALLBACK_SPOKEN,
                displaySummary = FALLBACK_DISPLAY,
                placeName = null
            )
        }

        return formatPlaceComponents(
            locality = address.locality,
            subLocality = address.subLocality,
            subAdminArea = address.subAdminArea,
            adminArea = address.adminArea,
            countryName = address.countryName,
        )
    }

    /**
     * Calculates the straight-line geographical (geodesic) distance in metres
     * between two coordinates using the Haversine formula.
     * Operates 100% offline without requiring internet or Android framework Location mocks.
     */
    fun calculateDistanceMetres(
        lat1: Double,
        lon1: Double,
        lat2: Double,
        lon2: Double
    ): Float {
        val earthRadiusMetres = 6371000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = Math.sin(dLat / 2) * Math.sin(dLat / 2) +
                Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) *
                Math.sin(dLon / 2) * Math.sin(dLon / 2)
        val c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a))
        return (earthRadiusMetres * c).toFloat()
    }

    /**
     * Formats distance in metres into human-friendly spoken text.
     * Converts to kilometres for distances of 1 km (1000 metres) or more.
     * Rounds sensibly to avoid confusing or excessive decimal precision.
     */
    fun formatDistance(distanceMetres: Float): String {
        if (distanceMetres < 0f) return "less than 50 metres"
        if (distanceMetres < 50f) {
            return "less than 50 metres"
        }
        if (distanceMetres < 1000f) {
            val rounded = (Math.round(distanceMetres / 10.0) * 10).toInt()
            return "approximately $rounded metres"
        }

        val km = distanceMetres / 1000.0
        return if (km < 10.0) {
            val roundedOneDecimal = Math.round(km * 10.0) / 10.0
            if (roundedOneDecimal == 1.0) {
                "approximately 1 kilometre"
            } else if (roundedOneDecimal % 1.0 == 0.0) {
                "approximately ${roundedOneDecimal.toInt()} kilometres"
            } else {
                "approximately $roundedOneDecimal kilometres"
            }
        } else {
            val roundedInt = Math.round(km).toInt()
            "approximately $roundedInt kilometres"
        }
    }

    /**
     * Formats place description combined with distance from home.
     * Example: "You're now in Sarang, Odisha, and your home is approximately 12 kilometres away."
     */
    fun formatLocationWithDistance(placeName: String?, distanceMetres: Float?): String {
        val hasPlace = !placeName.isNullOrBlank()

        if (distanceMetres == null) {
            return if (hasPlace) {
                "You are currently in $placeName."
            } else {
                FALLBACK_SPOKEN
            }
        }

        val distanceText = formatDistance(distanceMetres)

        return if (hasPlace) {
            if (distanceMetres < 50f) {
                "You're now in $placeName, and you are at your home location."
            } else {
                "You're now in $placeName, and your home is $distanceText away."
            }
        } else {
            if (distanceMetres < 50f) {
                "You are at your home location."
            } else {
                "Your home is $distanceText away."
            }
        }
    }

    /**
     * Formats distance specifically for the long-press announcement:
     * - Uses metres for distances below 1 kilometre.
     * - Uses kilometres for distances of 1 kilometre or more.
     * - Avoids unnecessary decimal precision.
     * Examples: "450 metres", "3.5 kilometres", "1 kilometre", "12 kilometres".
     */
    fun formatDistanceAwayFromHome(distanceMetres: Float): String {
        if (distanceMetres < 50f) {
            return "less than 50 metres"
        }
        if (distanceMetres < 1000f) {
            val rounded = (Math.round(distanceMetres / 10.0) * 10).toInt()
            return "$rounded metres"
        }

        val km = distanceMetres / 1000.0
        return if (km < 10.0) {
            val roundedOneDecimal = Math.round(km * 10.0) / 10.0
            if (roundedOneDecimal == 1.0) {
                "1 kilometre"
            } else if (roundedOneDecimal % 1.0 == 0.0) {
                "${roundedOneDecimal.toInt()} kilometres"
            } else {
                "$roundedOneDecimal kilometres"
            }
        } else {
            val roundedInt = Math.round(km).toInt()
            "$roundedInt kilometres"
        }
    }

    /**
     * Formats the global long-press announcement according to requirements:
     * "You are at [location]. You are [distance] away from home. The time is [time in AM/PM format]."
     *
     * Rules:
     * - If no home saved: skips distance sentence completely.
     * - If location is unavailable: announces time and explains location is unavailable.
     * - Battery percentage is never included in long-press announcements.
     */
    fun formatLongPressAnnouncement(
        placeName: String?,
        distanceMetres: Float?,
        hasSavedHome: Boolean,
        formattedTime: String
    ): String {
        val timeSentence = "The time is $formattedTime."

        if (placeName.isNullOrBlank()) {
            return "Your current location is unavailable. $timeSentence"
        }

        val locationSentence = "You are at $placeName."

        if (!hasSavedHome || distanceMetres == null) {
            return "$locationSentence $timeSentence"
        }

        val distanceText = formatDistanceAwayFromHome(distanceMetres)
        val distanceSentence = "You are $distanceText away from home."

        return "$locationSentence $distanceSentence $timeSentence"
    }
}
