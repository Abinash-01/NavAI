package com.navai.app.location

import android.Manifest
import android.annotation.SuppressLint
import android.content.Context
import android.content.pm.PackageManager
import android.location.Geocoder
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.Looper
import androidx.core.content.ContextCompat
import com.navai.app.storage.OfflineStorage
import com.navai.app.storage.StoredLocation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale
import kotlin.coroutines.resume

/**
 * Android LocationManager implementation for querying current device location.
 * Enhanced with persistent offline storage and intelligent <= 500m place-name reuse.
 */
class LocationHelper(
    private val context: Context,
    private val offlineStore: OfflineStorage? = null
) : LocationProvider {

    private val locationManager: LocationManager? =
        try {
            context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        } catch (_: Exception) {
            null
        }

    override fun hasLocationPermission(): Boolean {
        val finePermission = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        val coarsePermission = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        return finePermission || coarsePermission
    }

    override fun isLocationEnabled(): Boolean {
        val lm = locationManager ?: return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            lm.isLocationEnabled
        } else {
            @Suppress("DEPRECATION")
            lm.isProviderEnabled(LocationManager.GPS_PROVIDER) ||
                    lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
        }
    }

    override suspend fun queryCurrentLocation(): LocationQueryResult {
        if (!hasLocationPermission()) {
            return LocationQueryResult.PermissionRequired(
                "Location permission is required to determine your current location. Please grant location access."
            )
        }

        if (!isLocationEnabled()) {
            // When location services are disabled, check if stored location is available
            val stored = offlineStore?.getLocation()
            if (stored != null) {
                val formatted = LocationFormatter.formatLocationWithDistance(stored.placeName, null)
                return LocationQueryResult.Success(
                    spokenDescription = formatted,
                    displaySummary = "Location: ${stored.placeName ?: "Stored location"}",
                    latitude = stored.latitude,
                    longitude = stored.longitude,
                    accuracy = stored.accuracy,
                    placeName = stored.placeName
                )
            }
            return LocationQueryResult.ServicesDisabled(
                "Location services are turned off on your device. Please turn on Location in system settings."
            )
        }

        val location = fetchBestLocation()
        if (location == null) {
            // If GPS is unavailable, fall back to stored location information
            val stored = offlineStore?.getLocation()
            if (stored != null) {
                val formatted = LocationFormatter.formatLocationWithDistance(stored.placeName, null)
                return LocationQueryResult.Success(
                    spokenDescription = formatted,
                    displaySummary = "Location: ${stored.placeName ?: "Stored location"}",
                    latitude = stored.latitude,
                    longitude = stored.longitude,
                    accuracy = stored.accuracy,
                    placeName = stored.placeName
                )
            }
            return LocationQueryResult.Error(
                "Unable to determine your current location. Please ensure you have GPS or network connectivity and try again."
            )
        }

        return geocodeLocation(location)
    }

    override suspend fun getRawLocation(): Location? {
        if (!hasLocationPermission() || !isLocationEnabled()) return null
        return fetchBestLocation()
    }

    @SuppressLint("MissingPermission")
    private suspend fun fetchBestLocation(): Location? {
        val lm = locationManager ?: return null

        // 1. Check last known location first
        var bestLastKnown: Location? = null
        val providers = listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)

        for (provider in providers) {
            if (lm.isProviderEnabled(provider)) {
                try {
                    val loc = lm.getLastKnownLocation(provider)
                    if (loc != null && (bestLastKnown == null || loc.time > bestLastKnown.time)) {
                        bestLastKnown = loc
                    }
                } catch (_: Exception) {}
            }
        }

        // If last known location is fresh (within 90 seconds), use it immediately
        if (bestLastKnown != null) {
            val ageMs = System.currentTimeMillis() - bestLastKnown.time
            if (ageMs < 90_000L) {
                return bestLastKnown
            }
        }

        // 2. Request a fresh single location update with an 8-second timeout
        val freshLocation = withTimeoutOrNull(8000L) {
            requestSingleLocationUpdate(lm)
        }

        return freshLocation ?: bestLastKnown
    }

    @SuppressLint("MissingPermission")
    private suspend fun requestSingleLocationUpdate(lm: LocationManager): Location? =
        suspendCancellableCoroutine { continuation ->
            val listener = object : LocationListener {
                override fun onLocationChanged(location: Location) {
                    lm.removeUpdates(this)
                    if (continuation.isActive) {
                        continuation.resume(location)
                    }
                }

                @Deprecated("Deprecated in Java")
                override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
                override fun onProviderEnabled(provider: String) {}
                override fun onProviderDisabled(provider: String) {}
            }

            continuation.invokeOnCancellation {
                lm.removeUpdates(listener)
            }

            val hasGps = lm.isProviderEnabled(LocationManager.GPS_PROVIDER)
            val hasNetwork = lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)

            var registered = false
            if (hasNetwork) {
                try {
                    lm.requestLocationUpdates(
                        LocationManager.NETWORK_PROVIDER,
                        0L,
                        0f,
                        listener,
                        Looper.getMainLooper()
                    )
                    registered = true
                } catch (_: Exception) {}
            }

            if (hasGps) {
                try {
                    lm.requestLocationUpdates(
                        LocationManager.GPS_PROVIDER,
                        0L,
                        0f,
                        listener,
                        Looper.getMainLooper()
                    )
                    registered = true
                } catch (_: Exception) {}
            }

            if (!registered) {
                if (continuation.isActive) {
                    continuation.resume(null)
                }
            }
        }

    private suspend fun geocodeLocation(location: Location): LocationQueryResult = withContext(Dispatchers.IO) {
        val lat = location.latitude
        val lon = location.longitude
        val accuracy = if (location.hasAccuracy()) location.accuracy else 0f

        var placeName: String? = null

        try {
            if (Geocoder.isPresent()) {
                val geocoder = Geocoder(context, Locale.getDefault())
                @Suppress("DEPRECATION")
                val addresses = geocoder.getFromLocation(lat, lon, 1)
                val address = addresses?.firstOrNull()
                placeName = LocationFormatter.extractPlaceName(address)
            }
        } catch (_: Exception) {
            // Reverse geocoding failed (e.g. offline / network unavailable)
        }

        if (placeName != null) {
            // Save latest successfully reverse-geocoded location information
            offlineStore?.saveLocation(
                StoredLocation(lat, lon, placeName, accuracy, System.currentTimeMillis())
            )
            return@withContext LocationQueryResult.Success(
                spokenDescription = "You are currently in $placeName.",
                displaySummary = "Location: $placeName",
                latitude = lat,
                longitude = lon,
                accuracy = accuracy,
                placeName = placeName
            )
        }

        // Reverse geocoding failed or returned null:
        // Retrieve stored place name; if current coordinates are within 500 metres of stored coordinates, reuse place name
        val stored = offlineStore?.getLocation()
        if (stored != null && !stored.placeName.isNullOrBlank()) {
            val distToStored = LocationFormatter.calculateDistanceMetres(lat, lon, stored.latitude, stored.longitude)
            if (distToStored <= 500f) {
                offlineStore.saveLocation(
                    StoredLocation(lat, lon, stored.placeName, accuracy, System.currentTimeMillis())
                )
                return@withContext LocationQueryResult.Success(
                    spokenDescription = "You are currently in ${stored.placeName}.",
                    displaySummary = "Location: ${stored.placeName}",
                    latitude = lat,
                    longitude = lon,
                    accuracy = accuracy,
                    placeName = stored.placeName
                )
            }
        }

        // No stored place name or moved beyond 500 metres
        LocationQueryResult.Success(
            spokenDescription = LocationFormatter.FALLBACK_SPOKEN,
            displaySummary = LocationFormatter.FALLBACK_DISPLAY,
            latitude = lat,
            longitude = lon,
            accuracy = accuracy,
            placeName = null
        )
    }
}
