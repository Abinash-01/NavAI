package com.navai.app.detector

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DetectionSentenceSynthesizerTest {

    private val dummyBox = BoundingBox(0.4f, 0.2f, 0.6f, 0.8f)

    // Scenario 1: One car on left
    @Test
    fun testOneCarOnLeft() {
        val car = DetectedObject(
            category = DetectionCategory.Vehicle(VehicleType.CAR),
            label = "car",
            confidence = 0.90f,
            position = ObjectPosition.LEFT,
            boundingBox = dummyBox
        )
        val sentence = DetectionSentenceSynthesizer.synthesize(listOf(car))
        assertEquals("There is one car on your left.", sentence)
    }

    // Scenario 2: Two cars on left
    @Test
    fun testTwoCarsOnLeft() {
        val cars = listOf(
            DetectedObject(DetectionCategory.Vehicle(VehicleType.CAR), "car", 0.92f, ObjectPosition.LEFT, dummyBox),
            DetectedObject(DetectionCategory.Vehicle(VehicleType.CAR), "car", 0.88f, ObjectPosition.LEFT, dummyBox)
        )
        val sentence = DetectionSentenceSynthesizer.synthesize(cars)
        assertEquals("There are two cars on your left.", sentence)
    }

    // Scenario 3: Three cars in centre
    @Test
    fun testThreeCarsInCentre() {
        val cars = listOf(
            DetectedObject(DetectionCategory.Vehicle(VehicleType.CAR), "car", 0.91f, ObjectPosition.CENTRE, dummyBox),
            DetectedObject(DetectionCategory.Vehicle(VehicleType.CAR), "car", 0.85f, ObjectPosition.CENTRE, dummyBox),
            DetectedObject(DetectionCategory.Vehicle(VehicleType.CAR), "car", 0.79f, ObjectPosition.CENTRE, dummyBox)
        )
        val sentence = DetectionSentenceSynthesizer.synthesize(cars)
        assertEquals("There are three cars ahead.", sentence)
    }

    // Scenario 4: One motorcycle on right
    @Test
    fun testOneMotorcycleOnRight() {
        val motorcycle = DetectedObject(
            category = DetectionCategory.Vehicle(VehicleType.MOTORCYCLE),
            label = "motorcycle",
            confidence = 0.87f,
            position = ObjectPosition.RIGHT,
            boundingBox = dummyBox
        )
        val sentence = DetectionSentenceSynthesizer.synthesize(listOf(motorcycle))
        assertEquals("There is one motorcycle on your right.", sentence)
    }

    // Scenario 5: Two vehicle categories in different positions
    @Test
    fun testTwoVehicleCategoriesInDifferentPositions() {
        val detections = listOf(
            DetectedObject(DetectionCategory.Vehicle(VehicleType.CAR), "car", 0.90f, ObjectPosition.LEFT, dummyBox),
            DetectedObject(DetectionCategory.Vehicle(VehicleType.MOTORCYCLE), "motorcycle", 0.85f, ObjectPosition.RIGHT, dummyBox)
        )
        val sentence = DetectionSentenceSynthesizer.synthesize(detections)
        assertEquals("There is one car on your left and one motorcycle on your right.", sentence)
    }

    // Scenario 6: Two cars on left and one motorcycle on right
    @Test
    fun testTwoCarsOnLeftAndOneMotorcycleOnRight() {
        val detections = listOf(
            DetectedObject(DetectionCategory.Vehicle(VehicleType.CAR), "car", 0.92f, ObjectPosition.LEFT, dummyBox),
            DetectedObject(DetectionCategory.Vehicle(VehicleType.CAR), "car", 0.89f, ObjectPosition.LEFT, dummyBox),
            DetectedObject(DetectionCategory.Vehicle(VehicleType.MOTORCYCLE), "motorcycle", 0.86f, ObjectPosition.RIGHT, dummyBox)
        )
        val sentence = DetectionSentenceSynthesizer.synthesize(detections)
        assertEquals("There are two cars on your left and one motorcycle on your right.", sentence)
    }

    // Scenario 7: One person in centre
    @Test
    fun testOnePersonInCentre() {
        val person = DetectedObject(
            category = DetectionCategory.Person,
            label = "person",
            confidence = 0.88f,
            position = ObjectPosition.CENTRE,
            boundingBox = dummyBox
        )
        val sentence = DetectionSentenceSynthesizer.synthesize(listOf(person))
        assertEquals("There is one person ahead.", sentence)
    }

    // Scenario 8: Multiple people in different positions
    @Test
    fun testMultiplePeopleInDifferentPositions() {
        val people = listOf(
            DetectedObject(DetectionCategory.Person, "person", 0.88f, ObjectPosition.LEFT, dummyBox),
            DetectedObject(DetectionCategory.Person, "person", 0.82f, ObjectPosition.LEFT, dummyBox),
            DetectedObject(DetectionCategory.Person, "person", 0.91f, ObjectPosition.RIGHT, dummyBox)
        )
        val sentence = DetectionSentenceSynthesizer.synthesize(people)
        assertEquals("There are two people on your left and one person on your right.", sentence)
    }

    // Scenario 9: Same vehicle in different positions across frames does not accumulate
    @Test
    fun testSameVehicleAcrossFramesDoesNotAccumulate() {
        val frame1Car = DetectedObject(
            category = DetectionCategory.Vehicle(VehicleType.CAR),
            label = "car",
            confidence = 0.90f,
            position = ObjectPosition.LEFT,
            boundingBox = dummyBox
        )
        val frame1Sentence = DetectionSentenceSynthesizer.synthesize(listOf(frame1Car))
        assertEquals("There is one car on your left.", frame1Sentence)

        // Frame 2: same vehicle moved to centre
        val frame2Car = DetectedObject(
            category = DetectionCategory.Vehicle(VehicleType.CAR),
            label = "car",
            confidence = 0.91f,
            position = ObjectPosition.CENTRE,
            boundingBox = dummyBox
        )
        val frame2Sentence = DetectionSentenceSynthesizer.synthesize(listOf(frame2Car))
        assertEquals("There is one car ahead.", frame2Sentence)
    }

    // Scenario 10: Same person across consecutive frames does not accumulate
    @Test
    fun testSamePersonAcrossFramesDoesNotAccumulate() {
        val person = DetectedObject(
            category = DetectionCategory.Person,
            label = "person",
            confidence = 0.85f,
            position = ObjectPosition.CENTRE,
            boundingBox = dummyBox
        )
        val frame1Sentence = DetectionSentenceSynthesizer.synthesize(listOf(person))
        assertEquals("There is one person ahead.", frame1Sentence)

        val frame2Sentence = DetectionSentenceSynthesizer.synthesize(listOf(person))
        assertEquals("There is one person ahead.", frame2Sentence)
    }

    // Scenario 11: Empty detection frame returns null
    @Test
    fun testEmptyDetectionFrameReturnsNull() {
        assertNull(DetectionSentenceSynthesizer.synthesize(emptyList()))
    }

    // Scenario 12: Singular/plural grammar
    @Test
    fun testSingularPluralGrammar() {
        val oneCar = listOf(DetectedObject(DetectionCategory.Vehicle(VehicleType.CAR), "car", 0.9f, ObjectPosition.LEFT, dummyBox))
        val twoCars = listOf(
            DetectedObject(DetectionCategory.Vehicle(VehicleType.CAR), "car", 0.9f, ObjectPosition.LEFT, dummyBox),
            DetectedObject(DetectionCategory.Vehicle(VehicleType.CAR), "car", 0.9f, ObjectPosition.LEFT, dummyBox)
        )
        val onePerson = listOf(DetectedObject(DetectionCategory.Person, "person", 0.9f, ObjectPosition.CENTRE, dummyBox))
        val twoPeople = listOf(
            DetectedObject(DetectionCategory.Person, "person", 0.9f, ObjectPosition.LEFT, dummyBox),
            DetectedObject(DetectionCategory.Person, "person", 0.9f, ObjectPosition.LEFT, dummyBox)
        )

        assertEquals("There is one car on your left.", DetectionSentenceSynthesizer.synthesize(oneCar))
        assertEquals("There are two cars on your left.", DetectionSentenceSynthesizer.synthesize(twoCars))
        assertEquals("There is one person ahead.", DetectionSentenceSynthesizer.synthesize(onePerson))
        assertEquals("There are two people on your left.", DetectionSentenceSynthesizer.synthesize(twoPeople))
    }

    // Scenario 13: Grouped vehicle announcements have AlertPriority.CRITICAL
    @Test
    fun testGroupedVehicleAnnouncementsHaveCriticalPriority() {
        val cars = listOf(
            DetectedObject(DetectionCategory.Vehicle(VehicleType.CAR), "car", 0.92f, ObjectPosition.LEFT, dummyBox),
            DetectedObject(DetectionCategory.Vehicle(VehicleType.CAR), "car", 0.88f, ObjectPosition.LEFT, dummyBox)
        )
        val priority = AlertPriority.fromDetections(cars)
        assertEquals(AlertPriority.CRITICAL, priority)
    }

    // Scenario 14: Grouped person announcements have AlertPriority.CRITICAL
    @Test
    fun testGroupedPersonAnnouncementsHaveCriticalPriority() {
        val people = listOf(
            DetectedObject(DetectionCategory.Person, "person", 0.88f, ObjectPosition.LEFT, dummyBox),
            DetectedObject(DetectionCategory.Person, "person", 0.82f, ObjectPosition.LEFT, dummyBox)
        )
        val priority = AlertPriority.fromDetections(people)
        assertEquals(AlertPriority.CRITICAL, priority)
    }

    // Additional test: 3-item compound sentence with Oxford comma
    @Test
    fun testThreeGroupsSentence() {
        val detections = listOf(
            DetectedObject(DetectionCategory.Vehicle(VehicleType.CAR), "car", 0.90f, ObjectPosition.LEFT, dummyBox),
            DetectedObject(DetectionCategory.Vehicle(VehicleType.MOTORCYCLE), "motorcycle", 0.85f, ObjectPosition.CENTRE, dummyBox),
            DetectedObject(DetectionCategory.Vehicle(VehicleType.CAR), "car", 0.88f, ObjectPosition.RIGHT, dummyBox)
        )
        val sentence = DetectionSentenceSynthesizer.synthesize(detections)
        assertEquals("There is one car on your left, one motorcycle ahead, and one car on your right.", sentence)
    }

    // Obstacle ahead announcement (replaces previous generic "one object ahead")
    @Test
    fun testObstacleAheadAnnouncement() {
        val chairAhead = DetectedObject(
            category = DetectionCategory.Other,
            label = "chair",
            confidence = 0.75f,
            position = ObjectPosition.CENTRE,
            boundingBox = dummyBox
        )
        val sentence = DetectionSentenceSynthesizer.synthesize(listOf(chairAhead))
        assertEquals("There is one chair ahead.", sentence)
    }

    // Generic "object" label is strictly eliminated and silent
    @Test
    fun testGenericObjectLabelIsEliminated() {
        val genericObject = DetectedObject(
            category = DetectionCategory.Other,
            label = "object",
            confidence = 0.75f,
            position = ObjectPosition.CENTRE,
            boundingBox = dummyBox
        )
        assertNull(DetectionSentenceSynthesizer.synthesize(listOf(genericObject)))
    }
}
