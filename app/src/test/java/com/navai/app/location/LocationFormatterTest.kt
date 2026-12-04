package com.navai.app.location

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LocationFormatterTest {

    @Test
    fun format_validLocalityStateCountry_returnsFullCleanString() {
        val result = LocationFormatter.formatPlaceComponents(
            locality = "Sarang",
            subLocality = null,
            subAdminArea = "Dhenkanal",
            adminArea = "Odisha",
            countryName = "India"
        ) as LocationQueryResult.Success

        assertEquals("You are currently in Sarang, Odisha, India.", result.spokenDescription)
        assertEquals("Location: Sarang, Odisha, India", result.displaySummary)
    }

    @Test
    fun format_plusCodeInLocality_excludesPlusCodeAndUsesFallback() {
        val result = LocationFormatter.formatPlaceComponents(
            locality = "W7M5+WWF",
            subLocality = "Sarang",
            subAdminArea = "Dhenkanal",
            adminArea = "Odisha",
            countryName = "India"
        ) as LocationQueryResult.Success

        assertEquals("You are currently in Sarang, Odisha, India.", result.spokenDescription)
        assertEquals("Location: Sarang, Odisha, India", result.displaySummary)
    }

    @Test
    fun format_compositePlusCodeWithLocality_stripsPlusCode() {
        val result = LocationFormatter.formatPlaceComponents(
            locality = "W7M5+WWF, Sarang",
            subLocality = null,
            subAdminArea = null,
            adminArea = "Odisha",
            countryName = "India"
        ) as LocationQueryResult.Success

        assertEquals("You are currently in Sarang, Odisha, India.", result.spokenDescription)
        assertEquals("Location: Sarang, Odisha, India", result.displaySummary)
    }

    @Test
    fun format_pinCodeInLocality_excludesPinCodeAndFallsBackToState() {
        val result = LocationFormatter.formatPlaceComponents(
            locality = "759146",
            subLocality = null,
            subAdminArea = null,
            adminArea = "Odisha",
            countryName = "India"
        ) as LocationQueryResult.Success

        assertEquals("You are currently in Odisha, India.", result.spokenDescription)
        assertEquals("Location: Odisha, India", result.displaySummary)
    }

    @Test
    fun format_compositePostalCodeWithLocality_stripsPostalCode() {
        val result = LocationFormatter.formatPlaceComponents(
            locality = "Sarang 759146",
            subLocality = null,
            subAdminArea = null,
            adminArea = "Odisha",
            countryName = "India"
        ) as LocationQueryResult.Success

        assertEquals("You are currently in Sarang, Odisha, India.", result.spokenDescription)
        assertEquals("Location: Sarang, Odisha, India", result.displaySummary)
    }

    @Test
    fun format_missingLocality_fallsBackToSubAdminArea() {
        val result = LocationFormatter.formatPlaceComponents(
            locality = null,
            subLocality = null,
            subAdminArea = "Dhenkanal",
            adminArea = "Odisha",
            countryName = "India"
        ) as LocationQueryResult.Success

        assertEquals("You are currently in Dhenkanal, Odisha, India.", result.spokenDescription)
        assertEquals("Location: Dhenkanal, Odisha, India", result.displaySummary)
    }

    @Test
    fun format_missingLocalityAndSubAdminArea_formatsStateAndCountryOnly() {
        val result = LocationFormatter.formatPlaceComponents(
            locality = null,
            subLocality = null,
            subAdminArea = null,
            adminArea = "Odisha",
            countryName = "India"
        ) as LocationQueryResult.Success

        assertEquals("You are currently in Odisha, India.", result.spokenDescription)
        assertEquals("Location: Odisha, India", result.displaySummary)
    }

    @Test
    fun format_missingState_formatsLocalityAndCountry() {
        val result = LocationFormatter.formatPlaceComponents(
            locality = "London",
            subLocality = null,
            subAdminArea = null,
            adminArea = null,
            countryName = "United Kingdom"
        ) as LocationQueryResult.Success

        assertEquals("You are currently in London, United Kingdom.", result.spokenDescription)
        assertEquals("Location: London, United Kingdom", result.displaySummary)
    }

    @Test
    fun format_duplicatePlaceNames_deduplicatesCorrectly() {
        val result = LocationFormatter.formatPlaceComponents(
            locality = "Odisha",
            subLocality = null,
            subAdminArea = null,
            adminArea = "Odisha",
            countryName = "India"
        ) as LocationQueryResult.Success

        assertEquals("You are currently in Odisha, India.", result.spokenDescription)
        assertEquals("Location: Odisha, India", result.displaySummary)
    }

    @Test
    fun format_cityStateCountryIdentical_deduplicatesToSingleName() {
        val result = LocationFormatter.formatPlaceComponents(
            locality = "Singapore",
            subLocality = null,
            subAdminArea = null,
            adminArea = "Singapore",
            countryName = "Singapore"
        ) as LocationQueryResult.Success

        assertEquals("You are currently in Singapore.", result.spokenDescription)
        assertEquals("Location: Singapore", result.displaySummary)
    }

    @Test
    fun format_allComponentsNullOrInvalid_returnsCleanFallback() {
        val result = LocationFormatter.formatPlaceComponents(
            locality = "W7M5+WWF",
            subLocality = "759146",
            subAdminArea = null,
            adminArea = null,
            countryName = null
        ) as LocationQueryResult.Success

        assertEquals("Your location name is currently unavailable.", result.spokenDescription)
        assertEquals("Location name unavailable", result.displaySummary)
    }

    @Test
    fun format_standaloneAlphanumericIdentifier_rejected() {
        val result = LocationFormatter.formatPlaceComponents(
            locality = "8FW4V75V85",
            subLocality = null,
            subAdminArea = null,
            adminArea = "California",
            countryName = "United States"
        ) as LocationQueryResult.Success

        assertEquals("You are currently in California, United States.", result.spokenDescription)
        assertEquals("Location: California, United States", result.displaySummary)
    }

    @Test
    fun isValidPlaceComponent_validationCheck() {
        assertTrue(LocationFormatter.isValidPlaceComponent("Sarang"))
        assertTrue(LocationFormatter.isValidPlaceComponent("New Delhi"))
        assertTrue(LocationFormatter.isValidPlaceComponent("Dhenkanal"))
        assertTrue(LocationFormatter.isValidPlaceComponent("Odisha"))
        assertTrue(LocationFormatter.isValidPlaceComponent("India"))
        assertTrue(LocationFormatter.isValidPlaceComponent("St. Louis"))

        assertFalse(LocationFormatter.isValidPlaceComponent(null))
        assertFalse(LocationFormatter.isValidPlaceComponent(""))
        assertFalse(LocationFormatter.isValidPlaceComponent("   "))
        assertFalse(LocationFormatter.isValidPlaceComponent("W7M5+WWF"))
        assertFalse(LocationFormatter.isValidPlaceComponent("8FW4V75V+85"))
        assertFalse(LocationFormatter.isValidPlaceComponent("759146"))
        assertFalse(LocationFormatter.isValidPlaceComponent("94043"))
        assertFalse(LocationFormatter.isValidPlaceComponent("20.9320, 85.2530"))
        assertFalse(LocationFormatter.isValidPlaceComponent("W7M5WWF"))
        assertFalse(LocationFormatter.isValidPlaceComponent("SW1A 1AA"))
        assertFalse(LocationFormatter.isValidPlaceComponent("null"))
        assertFalse(LocationFormatter.isValidPlaceComponent("unknown"))
        assertFalse(LocationFormatter.isValidPlaceComponent("Unnamed Road"))
    }

    @Test
    fun calculateDistanceMetres_sameCoordinates_returnsZero() {
        val distance = LocationFormatter.calculateDistanceMetres(20.9320, 85.2530, 20.9320, 85.2530)
        assertEquals(0f, distance, 0.01f)
    }

    @Test
    fun calculateDistanceMetres_knownLocations_calculatesAccurateGeodesicDistanceOffline() {
        // Sarang (20.9320, 85.2530) to Talcher (20.9500, 85.2167) is ~4.3 km
        val distance = LocationFormatter.calculateDistanceMetres(20.9320, 85.2530, 20.9500, 85.2167)
        assertTrue(distance in 4100f..4600f)
    }

    @Test
    fun formatDistance_convertsMetresToKilometresSensibly() {
        assertEquals("less than 50 metres", LocationFormatter.formatDistance(0f))
        assertEquals("less than 50 metres", LocationFormatter.formatDistance(30f))
        assertEquals("approximately 150 metres", LocationFormatter.formatDistance(148f))
        assertEquals("approximately 500 metres", LocationFormatter.formatDistance(504f))
        assertEquals("approximately 1 kilometre", LocationFormatter.formatDistance(1000f))
        assertEquals("approximately 1.5 kilometres", LocationFormatter.formatDistance(1520f))
        assertEquals("approximately 2 kilometres", LocationFormatter.formatDistance(2000f))
        assertEquals("approximately 12 kilometres", LocationFormatter.formatDistance(12000f))
        assertEquals("approximately 45 kilometres", LocationFormatter.formatDistance(45200f))
    }

    @Test
    fun formatLocationWithDistance_combinesPlaceAndDistanceNaturally() {
        val speech12km = LocationFormatter.formatLocationWithDistance("Sarang, Odisha", 12000f)
        assertEquals("You're now in Sarang, Odisha, and your home is approximately 12 kilometres away.", speech12km)

        val speechAtHome = LocationFormatter.formatLocationWithDistance("Sarang, Odisha", 25f)
        assertEquals("You're now in Sarang, Odisha, and you are at your home location.", speechAtHome)

        val speechNoHome = LocationFormatter.formatLocationWithDistance("Sarang, Odisha", null)
        assertEquals("You are currently in Sarang, Odisha.", speechNoHome)

        val speechNoPlace = LocationFormatter.formatLocationWithDistance(null, 5000f)
        assertEquals("Your home is approximately 5 kilometres away.", speechNoPlace)
    }

    @Test
    fun formatDistanceAwayFromHome_formatsMetresAndKilometresCorrectly() {
        assertEquals("less than 50 metres", LocationFormatter.formatDistanceAwayFromHome(30f))
        assertEquals("450 metres", LocationFormatter.formatDistanceAwayFromHome(450f))
        assertEquals("150 metres", LocationFormatter.formatDistanceAwayFromHome(148f))
        assertEquals("1 kilometre", LocationFormatter.formatDistanceAwayFromHome(1000f))
        assertEquals("3.5 kilometres", LocationFormatter.formatDistanceAwayFromHome(3500f))
        assertEquals("12 kilometres", LocationFormatter.formatDistanceAwayFromHome(12000f))
    }

    @Test
    fun formatLongPressAnnouncement_withSavedHomeAndDistance() {
        val announcement = LocationFormatter.formatLongPressAnnouncement(
            placeName = "Sarang, Odisha, India",
            distanceMetres = 3500f,
            hasSavedHome = true,
            formattedTime = "7:30 PM"
        )
        assertEquals(
            "You are at Sarang, Odisha, India. You are 3.5 kilometres away from home. The time is 7:30 PM.",
            announcement
        )
    }

    @Test
    fun formatLongPressAnnouncement_withSavedHomeUnderOneKilometre() {
        val announcement = LocationFormatter.formatLongPressAnnouncement(
            placeName = "Sarang, Odisha, India",
            distanceMetres = 450f,
            hasSavedHome = true,
            formattedTime = "7:30 PM"
        )
        assertEquals(
            "You are at Sarang, Odisha, India. You are 450 metres away from home. The time is 7:30 PM.",
            announcement
        )
    }

    @Test
    fun formatLongPressAnnouncement_withoutSavedHome_omitsDistanceSentence() {
        val announcement = LocationFormatter.formatLongPressAnnouncement(
            placeName = "Sarang, Odisha, India",
            distanceMetres = null,
            hasSavedHome = false,
            formattedTime = "7:30 PM"
        )
        assertEquals(
            "You are at Sarang, Odisha, India. The time is 7:30 PM.",
            announcement
        )
    }

    @Test
    fun formatLongPressAnnouncement_locationUnavailable_announcesUnavailableAndTime() {
        val announcement = LocationFormatter.formatLongPressAnnouncement(
            placeName = null,
            distanceMetres = null,
            hasSavedHome = true,
            formattedTime = "7:30 PM"
        )
        assertEquals(
            "Your current location is unavailable. The time is 7:30 PM.",
            announcement
        )
    }
}
