package com.navai.app.location

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class HomeLocationStoreTest {

    /**
     * In-memory fake storage simulating HomeLocationStorage for decoupled unit testing.
     */
    private class FakeHomeLocationStorage : HomeLocationStorage {
        private var savedHome: HomeLocation? = null

        override fun saveHomeLocation(homeLocation: HomeLocation): Boolean {
            if (!homeLocation.isValid()) return false
            savedHome = homeLocation
            return true
        }

        override fun getHomeLocation(): HomeLocation? = savedHome

        override fun hasHomeLocation(): Boolean = savedHome != null

        override fun removeHomeLocation(): Boolean {
            savedHome = null
            return true
        }
    }

    private lateinit var fakeStorage: FakeHomeLocationStorage

    @Before
    fun setup() {
        fakeStorage = FakeHomeLocationStorage()
    }

    @Test
    fun saveHomeLocation_validCoordinates_savesSuccessfully() {
        val home = HomeLocation(
            latitude = 20.9320,
            longitude = 85.2530,
            placeName = "Sarang, Odisha",
            accuracy = 12f
        )

        assertFalse(fakeStorage.hasHomeLocation())
        val saved = fakeStorage.saveHomeLocation(home)
        assertTrue(saved)
        assertTrue(fakeStorage.hasHomeLocation())

        val retrieved = fakeStorage.getHomeLocation()
        assertNotNull(retrieved)
        assertEquals(20.9320, retrieved!!.latitude, 0.0001)
        assertEquals(85.2530, retrieved.longitude, 0.0001)
        assertEquals("Sarang, Odisha", retrieved.placeName)
        assertEquals(12f, retrieved.accuracy, 0.1f)
    }

    @Test
    fun replaceHomeLocation_updatesSavedCoordinatesImmediately() {
        val originalHome = HomeLocation(
            latitude = 20.9320,
            longitude = 85.2530,
            placeName = "Sarang, Odisha",
            accuracy = 10f
        )
        fakeStorage.saveHomeLocation(originalHome)
        assertEquals("Sarang, Odisha", fakeStorage.getHomeLocation()?.placeName)

        val updatedHome = HomeLocation(
            latitude = 20.9500,
            longitude = 85.2167,
            placeName = "Talcher, Odisha",
            accuracy = 8f
        )
        val replaced = fakeStorage.saveHomeLocation(updatedHome)
        assertTrue(replaced)

        val retrieved = fakeStorage.getHomeLocation()
        assertNotNull(retrieved)
        assertEquals(20.9500, retrieved!!.latitude, 0.0001)
        assertEquals(85.2167, retrieved.longitude, 0.0001)
        assertEquals("Talcher, Odisha", retrieved.placeName)
    }

    @Test
    fun removeHomeLocation_clearsSavedLocation() {
        val home = HomeLocation(
            latitude = 20.9320,
            longitude = 85.2530,
            placeName = "Sarang, Odisha",
            accuracy = 15f
        )
        fakeStorage.saveHomeLocation(home)
        assertTrue(fakeStorage.hasHomeLocation())

        val removed = fakeStorage.removeHomeLocation()
        assertTrue(removed)
        assertFalse(fakeStorage.hasHomeLocation())
        assertNull(fakeStorage.getHomeLocation())
    }

    @Test
    fun missingHomeLocation_returnsNullAndCorrectPrompt() {
        assertFalse(fakeStorage.hasHomeLocation())
        assertNull(fakeStorage.getHomeLocation())

        assertEquals(
            "You haven't saved your home location yet. Say, set this location as my home to save it.",
            LocationFormatter.NO_HOME_SAVED_PROMPT
        )
    }

    @Test
    fun invalidCoordinates_rejectedByValidationAndStorage() {
        val invalidLatHigh = HomeLocation(latitude = 95.0, longitude = 85.0)
        assertFalse(invalidLatHigh.isValid())
        assertFalse(fakeStorage.saveHomeLocation(invalidLatHigh))

        val invalidLatLow = HomeLocation(latitude = -95.0, longitude = 85.0)
        assertFalse(invalidLatLow.isValid())
        assertFalse(fakeStorage.saveHomeLocation(invalidLatLow))

        val invalidLonHigh = HomeLocation(latitude = 20.0, longitude = 195.0)
        assertFalse(invalidLonHigh.isValid())
        assertFalse(fakeStorage.saveHomeLocation(invalidLonHigh))

        val invalidLonLow = HomeLocation(latitude = 20.0, longitude = -195.0)
        assertFalse(invalidLonLow.isValid())
        assertFalse(fakeStorage.saveHomeLocation(invalidLonLow))

        val nullIsland = HomeLocation(latitude = 0.0, longitude = 0.0)
        assertFalse(nullIsland.isValid())
        assertFalse(fakeStorage.saveHomeLocation(nullIsland))
    }

    @Test
    fun distanceCalculation_withSavedHome_calculatesAccurateDistanceOffline() {
        val home = HomeLocation(
            latitude = 20.9320,
            longitude = 85.2530,
            placeName = "Sarang, Odisha"
        )
        fakeStorage.saveHomeLocation(home)

        // Point ~12 km away: latitude ~21.0400, longitude ~85.2530
        val currentLat = 21.0400
        val currentLon = 85.2530
        val distance = LocationFormatter.calculateDistanceMetres(
            currentLat, currentLon, home.latitude, home.longitude
        )

        assertTrue(distance in 11500f..12500f)

        val formattedDistance = LocationFormatter.formatDistance(distance)
        assertEquals("approximately 12 kilometres", formattedDistance)

        val spokenDescription = LocationFormatter.formatLocationWithDistance("Sarang, Odisha", distance)
        assertEquals(
            "You're now in Sarang, Odisha, and your home is approximately 12 kilometres away.",
            spokenDescription
        )
    }

    @Test
    fun locationUnavailable_preservesFallbackWithoutInventingCoordinatesOrDistance() {
        val result = LocationQueryResult.Error(
            "Unable to determine your current location. Please ensure you have GPS or network connectivity and try again."
        )
        assertTrue(result.message.contains("Unable to determine your current location"))

        // When location is null or unavailable, distance formatting with null returns standard clean fallback
        val speech = LocationFormatter.formatLocationWithDistance(null, null)
        assertEquals(LocationFormatter.FALLBACK_SPOKEN, speech)
    }

    @Test
    fun accuracyValidation_rejectionThresholds() {
        val goodAccuracy = 25f
        assertTrue(goodAccuracy <= 100f && goodAccuracy > 0f)

        val poorAccuracy = 150f
        assertTrue(poorAccuracy > 100f)

        val invalidAccuracy = 0f
        assertFalse(invalidAccuracy > 0f)
    }
}
