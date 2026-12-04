package com.navai.app.location

import android.location.Location

/**
 * Result of querying current location.
 */
sealed class LocationQueryResult {
    data class Success(
        val spokenDescription: String,
        val displaySummary: String,
        val latitude: Double? = null,
        val longitude: Double? = null,
        val accuracy: Float? = null,
        val placeName: String? = null
    ) : LocationQueryResult()

    data class PermissionRequired(val explanation: String) : LocationQueryResult()
    data class ServicesDisabled(val message: String) : LocationQueryResult()
    data class Error(val message: String) : LocationQueryResult()
}

/**
 * Interface abstracting location services for testability and clean architecture.
 */
interface LocationProvider {
    fun hasLocationPermission(): Boolean
    fun isLocationEnabled(): Boolean
    suspend fun queryCurrentLocation(): LocationQueryResult
    suspend fun getRawLocation(): Location? = null
}
