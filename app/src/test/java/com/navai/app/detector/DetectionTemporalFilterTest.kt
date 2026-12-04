package com.navai.app.detector

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DetectionTemporalFilterTest {

    private val dummyBox = BoundingBox(0.4f, 0.2f, 0.6f, 0.8f)

    @Test
    fun testConfidenceFiltering() {
        val filter = DetectionTemporalFilter(minConfidence = 0.45f)
        val objects = listOf(
            DetectedObject(DetectionCategory.Person, "person", 0.50f, ObjectPosition.CENTRE, dummyBox),
            DetectedObject(DetectionCategory.Other, "chair", 0.30f, ObjectPosition.LEFT, dummyBox)
        )
        val result = filter.filterByConfidence(objects)
        assertEquals(1, result.size)
        assertEquals("person", result[0].label)
    }

    @Test
    fun testContinuousVisibilitySuppressed_evenAfterLongDuration() {
        val filter = DetectionTemporalFilter()
        val person = listOf(
            DetectedObject(DetectionCategory.Person, "person", 0.88f, ObjectPosition.CENTRE, dummyBox)
        )

        // Frame 1: Newly detected person announced immediately
        filter.updateVisibleDetections(person)
        assertTrue(filter.shouldAnnounce("ଆଗରେ ଜଣେ ବ୍ୟକ୍ତି ଅଛନ୍ତି।", 1_000L))
        filter.recordAnnounced("ଆଗରେ ଜଣେ ବ୍ୟକ୍ତି ଅଛନ୍ତି।", 1_000L)

        // Frame 2 (600ms later) and Frame 20 (12s later): Still continuously visible -> suppressed
        filter.updateVisibleDetections(person)
        assertFalse(filter.shouldAnnounce("ଆଗରେ ଜଣେ ବ୍ୟକ୍ତି ଅଛନ୍ତି।", 1_600L))

        filter.updateVisibleDetections(person)
        assertFalse(filter.shouldAnnounce("ଆଗରେ ଜଣେ ବ୍ୟକ୍ତି ଅଛନ୍ତି।", 13_000L))
    }

    @Test
    fun testDisappearedAndReturningPerson_reannouncesImmediatelyWithZeroCooldown() {
        val filter = DetectionTemporalFilter()
        val person = listOf(
            DetectedObject(DetectionCategory.Person, "person", 0.90f, ObjectPosition.CENTRE, dummyBox)
        )

        // Frame 1: Person enters
        filter.updateVisibleDetections(person)
        assertTrue(filter.shouldAnnounce("There is one person ahead.", 1_000L))
        filter.recordAnnounced("There is one person ahead.", 1_000L)

        // Frame 2: Person leaves view
        filter.updateVisibleDetections(emptyList())

        // Frame 3 (only 1.2s later — far less than old 9s cooldown): Person returns
        filter.updateVisibleDetections(person)
        assertTrue(filter.shouldAnnounce("There is one person ahead.", 2_200L))
    }

    @Test
    fun testDisappearedVehicle_reannouncesImmediatelyWhileContinuousPersonStaysSilent() {
        val filter = DetectionTemporalFilter()
        val person = DetectedObject(DetectionCategory.Person, "person", 0.90f, ObjectPosition.CENTRE, dummyBox)
        val car = DetectedObject(DetectionCategory.Vehicle(VehicleType.CAR), "car", 0.85f, ObjectPosition.RIGHT, dummyBox)

        // Both visible -> announced
        filter.updateVisibleDetections(listOf(person, car))
        assertTrue(filter.shouldAnnounce("Person ahead and car on right", 1_000L))
        filter.recordAnnounced("Person ahead and car on right", 1_000L)

        // Car disappears, person remains continuously visible -> person does NOT re-announce
        filter.updateVisibleDetections(listOf(person))
        assertFalse(filter.shouldAnnounce("One person ahead", 1_600L))

        // Car returns -> car IS a newly entering object again -> announces immediately
        filter.updateVisibleDetections(listOf(person, car))
        assertTrue(filter.shouldAnnounce("Person ahead and car on right", 2_200L))
    }

    @Test
    fun testOdiaUnicodeNormalizationPreservesDistinctSentences() {
        val filter = DetectionTemporalFilter()
        val personOdia = filter.normalize("ଆଗରେ ଜଣେ ବ୍ୟକ୍ତି ଅଛନ୍ତି।")
        val carOdia = filter.normalize("ଆପଣଙ୍କ ଡାହାଣ ପାଖରେ ଗୋଟିଏ କାର୍ ଅଛି।")

        assertTrue(personOdia.isNotEmpty())
        assertTrue(carOdia.isNotEmpty())
        assertNotEquals(personOdia, carOdia)
    }

    @Test
    fun testChangedSceneAnnouncesImmediately() {
        val filter = DetectionTemporalFilter()
        val t0 = 1000L

        filter.recordAnnounced("A person is visible ahead.", t0)

        // Different scene announcement should NOT be suppressed
        assertTrue(filter.shouldAnnounce("A car is visible on the right.", t0 + 600L))
    }
}
