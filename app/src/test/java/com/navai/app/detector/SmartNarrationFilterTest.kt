package com.navai.app.detector

import com.navai.app.camera.CameraFrameManager
import com.navai.app.speech.SceneSpeechCoordinator
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class SmartNarrationFilterTest {

    private val dummyBox = BoundingBox(0.4f, 0.2f, 0.6f, 0.8f)

    private class PriorityFakeSceneSpeechCoordinator : SceneSpeechCoordinator {
        var isSpeakingState: Boolean = false
        override var currentPriority: AlertPriority = AlertPriority.LOW
        var isProtected: Boolean = false

        val spokenAlerts = mutableListOf<Pair<String, AlertPriority>>()
        var stopCount: Int = 0
        var lastFinishedCallback: (() -> Unit)? = null

        override fun isSpeaking(): Boolean = isSpeakingState
        override fun isProtectedSpeech(): Boolean = isProtected

        override fun speakSceneDescription(
            description: String,
            isMuted: Boolean,
            onFinished: () -> Unit
        ) {
            speakSceneDescription(description, isMuted, null, AlertPriority.NORMAL, onFinished)
        }

        override fun speakSceneDescription(
            description: String,
            isMuted: Boolean,
            utteranceId: String?,
            priority: AlertPriority,
            onFinished: () -> Unit
        ) {
            if (!isMuted && !isProtected) {
                isSpeakingState = true
                currentPriority = priority
                spokenAlerts.add(Pair(description, priority))
                lastFinishedCallback = {
                    isSpeakingState = false
                    currentPriority = AlertPriority.LOW
                    onFinished()
                }
            } else {
                onFinished()
            }
        }

        override fun stop() {
            if (isProtected) return
            stopCount++
            isSpeakingState = false
            currentPriority = AlertPriority.LOW
            lastFinishedCallback = null
        }
    }

    private lateinit var fakeSpeech: PriorityFakeSceneSpeechCoordinator
    private lateinit var cameraFrameManager: CameraFrameManager
    private lateinit var sceneManager: OfflineSceneManager

    private class DummyContext : android.content.ContextWrapper(null) {
        override fun getApplicationContext(): android.content.Context = this
    }

    @Before
    fun setUp() {
        fakeSpeech = PriorityFakeSceneSpeechCoordinator()
        cameraFrameManager = CameraFrameManager()
        val detector = OfflineObjectDetector(DummyContext())
        sceneManager = OfflineSceneManager(
            cameraFrameManager = cameraFrameManager,
            detector = detector,
            speechQueueManager = fakeSpeech,
            isSpeechMutedProvider = { false },
            onStatusChanged = {}
        )
        val isNavField = OfflineSceneManager::class.java.getDeclaredField("isNavigationRunning")
        isNavField.isAccessible = true
        isNavField.setBoolean(sceneManager, true)
    }

    // 1. Person detection is announced
    @Test
    fun test1_personDetectionIsAnnounced() {
        val person = DetectedObject(
            category = DetectionCategory.Person,
            label = "person",
            confidence = 0.92f,
            position = ObjectPosition.CENTRE,
            boundingBox = dummyBox
        )
        val sentence = DetectionSentenceSynthesizer.synthesize(listOf(person))
        assertEquals("There is one person ahead.", sentence)
        assertEquals(AlertPriority.CRITICAL, AlertPriority.fromDetections(listOf(person)))
    }

    // 2. Multiple people are counted correctly
    @Test
    fun test2_multiplePeopleCountedCorrectly() {
        val people = listOf(
            DetectedObject(DetectionCategory.Person, "person", 0.90f, ObjectPosition.CENTRE, dummyBox),
            DetectedObject(DetectionCategory.Person, "person", 0.88f, ObjectPosition.CENTRE, dummyBox),
            DetectedObject(DetectionCategory.Person, "person", 0.85f, ObjectPosition.CENTRE, dummyBox)
        )
        val sentence = DetectionSentenceSynthesizer.synthesize(people)
        assertEquals("There are three people ahead.", sentence)
    }

    // 3. Cars are announced
    @Test
    fun test3_carsAreAnnounced() {
        val car = DetectedObject(
            category = DetectionCategory.Vehicle(VehicleType.CAR),
            label = "car",
            confidence = 0.89f,
            position = ObjectPosition.RIGHT,
            boundingBox = dummyBox
        )
        val sentence = DetectionSentenceSynthesizer.synthesize(listOf(car))
        assertEquals("There is one car on your right.", sentence)
        assertEquals(AlertPriority.CRITICAL, AlertPriority.fromDetections(listOf(car)))
    }

    // 4. Motorcycles, buses, trucks, and bicycles are announced
    @Test
    fun test4_allVehicleSubtypesAnnounced() {
        val motorcycle = DetectedObject(DetectionCategory.Vehicle(VehicleType.MOTORCYCLE), "motorcycle", 0.90f, ObjectPosition.CENTRE, dummyBox)
        val bus = DetectedObject(DetectionCategory.Vehicle(VehicleType.BUS), "bus", 0.91f, ObjectPosition.LEFT, dummyBox)
        val truck = DetectedObject(DetectionCategory.Vehicle(VehicleType.TRUCK), "truck", 0.87f, ObjectPosition.RIGHT, dummyBox)
        val bicycle = DetectedObject(DetectionCategory.Vehicle(VehicleType.BICYCLE), "bicycle", 0.84f, ObjectPosition.CENTRE, dummyBox)

        assertEquals("There is one motorcycle ahead.", DetectionSentenceSynthesizer.synthesize(listOf(motorcycle)))
        assertEquals("There is one bus on your left.", DetectionSentenceSynthesizer.synthesize(listOf(bus)))
        assertEquals("There is one truck on your right.", DetectionSentenceSynthesizer.synthesize(listOf(truck)))
        assertEquals("There is one bicycle ahead.", DetectionSentenceSynthesizer.synthesize(listOf(bicycle)))
    }

    // 5. Relevant vehicle categories are counted correctly and multiple different types in same direction are grouped
    @Test
    fun test5_relevantVehicleCategoriesCountedAndGrouped() {
        // Two cars on right
        val twoCars = listOf(
            DetectedObject(DetectionCategory.Vehicle(VehicleType.CAR), "car", 0.92f, ObjectPosition.RIGHT, dummyBox),
            DetectedObject(DetectionCategory.Vehicle(VehicleType.CAR), "car", 0.88f, ObjectPosition.RIGHT, dummyBox)
        )
        assertEquals("There are two cars on your right.", DetectionSentenceSynthesizer.synthesize(twoCars))

        // Multiple distinct vehicle types ahead: 1 car and 1 bus -> grouped as "two vehicles ahead"
        val mixedVehicles = listOf(
            DetectedObject(DetectionCategory.Vehicle(VehicleType.CAR), "car", 0.90f, ObjectPosition.CENTRE, dummyBox),
            DetectedObject(DetectionCategory.Vehicle(VehicleType.BUS), "bus", 0.85f, ObjectPosition.CENTRE, dummyBox)
        )
        assertEquals("There are two vehicles ahead.", DetectionSentenceSynthesizer.synthesize(mixedVehicles))
    }

    // 6. Ordinary objects do not generate announcements (SILENT)
    @Test
    fun test6_ordinaryObjectsDoNotGenerateAnnouncements() {
        val ordinaryDetections = listOf(
            DetectedObject(DetectionCategory.Other, "bottle", 0.85f, ObjectPosition.CENTRE, dummyBox),
            DetectedObject(DetectionCategory.Other, "cup", 0.80f, ObjectPosition.LEFT, dummyBox),
            DetectedObject(DetectionCategory.Other, "book", 0.78f, ObjectPosition.RIGHT, dummyBox),
            DetectedObject(DetectionCategory.Other, "laptop", 0.90f, ObjectPosition.CENTRE, dummyBox),
            DetectedObject(DetectionCategory.Other, "tv", 0.88f, ObjectPosition.RIGHT, dummyBox),
            DetectedObject(DetectionCategory.Other, "keyboard", 0.82f, ObjectPosition.LEFT, dummyBox),
            DetectedObject(DetectionCategory.Other, "mouse", 0.75f, ObjectPosition.CENTRE, dummyBox)
        )

        val sentence = DetectionSentenceSynthesizer.synthesize(ordinaryDetections)
        assertNull("Ordinary objects must produce null (silent) synthesis", sentence)
    }

    // 7. Generic "one object" and "two objects" announcements are eliminated
    @Test
    fun test7_genericObjectCountAnnouncementsEliminated() {
        val genericObjects = listOf(
            DetectedObject(DetectionCategory.Other, "object", 0.75f, ObjectPosition.CENTRE, dummyBox),
            DetectedObject(DetectionCategory.Other, "object", 0.72f, ObjectPosition.LEFT, dummyBox),
            DetectedObject(DetectionCategory.Other, "objects", 0.70f, ObjectPosition.RIGHT, dummyBox)
        )

        val sentence = DetectionSentenceSynthesizer.synthesize(genericObjects)
        assertNull("Generic object labels must be completely eliminated and silent", sentence)
    }

    // 8. Potential obstacles are announced only under defined relevance conditions (forward walking path CENTRE)
    @Test
    fun test8_potentialObstaclesAnnouncedOnlyInForwardPath() {
        // Chair ahead in forward path -> ANNOUNCED
        val chairAhead = DetectedObject(DetectionCategory.Other, "chair", 0.85f, ObjectPosition.CENTRE, dummyBox)
        assertEquals("There is one chair ahead.", DetectionSentenceSynthesizer.synthesize(listOf(chairAhead)))
        assertEquals(AlertPriority.HIGH, AlertPriority.fromDetections(listOf(chairAhead)))

        // Table ahead in forward path -> ANNOUNCED
        val tableAhead = DetectedObject(DetectionCategory.Other, "table", 0.80f, ObjectPosition.CENTRE, dummyBox)
        assertEquals("There is one table ahead.", DetectionSentenceSynthesizer.synthesize(listOf(tableAhead)))

        // Chair on LEFT or RIGHT -> SILENT (merely visible on far left/right, not forward path)
        val chairLeft = DetectedObject(DetectionCategory.Other, "chair", 0.85f, ObjectPosition.LEFT, dummyBox)
        val tableRight = DetectedObject(DetectionCategory.Other, "table", 0.80f, ObjectPosition.RIGHT, dummyBox)
        assertNull("Obstacle on left must be silent", DetectionSentenceSynthesizer.synthesize(listOf(chairLeft)))
        assertNull("Obstacle on right must be silent", DetectionSentenceSynthesizer.synthesize(listOf(tableRight)))

        // Potted plant on LEFT -> SILENT, Potted plant in CENTRE -> ANNOUNCED
        val plantLeft = DetectedObject(DetectionCategory.Other, "potted plant", 0.80f, ObjectPosition.LEFT, dummyBox)
        val plantAhead = DetectedObject(DetectionCategory.Other, "potted plant", 0.80f, ObjectPosition.CENTRE, dummyBox)
        assertNull(DetectionSentenceSynthesizer.synthesize(listOf(plantLeft)))
        assertEquals("There is one potted plant ahead.", DetectionSentenceSynthesizer.synthesize(listOf(plantAhead)))
    }

    // 9. Ordinary detections cannot interrupt critical announcements
    @Test
    fun test9_ordinaryDetectionsCannotInterruptCriticalAnnouncements() {
        // Step 1: Critical person announcement is currently speaking
        sceneManager.handleSynthesizedDescription(
            description = "There is one person ahead.",
            priority = AlertPriority.CRITICAL,
            synthesisEndNanos = 1000L
        )
        assertTrue(fakeSpeech.isSpeaking())
        assertEquals(AlertPriority.CRITICAL, fakeSpeech.currentPriority)
        val initialStopCount = fakeSpeech.stopCount

        // Step 2: Attempt to dispatch an ordinary/lower-priority detection description
        sceneManager.handleSynthesizedDescription(
            description = "An object is visible ahead.",
            priority = AlertPriority.NORMAL,
            synthesisEndNanos = 2000L
        )

        // Must NOT interrupt the critical alert
        assertEquals("stop() must NOT be called by ordinary alert", initialStopCount, fakeSpeech.stopCount)
        assertEquals(AlertPriority.CRITICAL, fakeSpeech.currentPriority)
        assertEquals(1, fakeSpeech.spokenAlerts.size)
        assertEquals("There is one person ahead.", fakeSpeech.spokenAlerts[0].first)
    }

    // 10. Critical person/vehicle alerts retain existing preemption behavior
    @Test
    fun test10_criticalAlertsPreemptLowerPriorityAnnouncements() {
        // Step 1: Lower priority announcement is currently speaking (e.g. system guidance or obstacle)
        sceneManager.handleSynthesizedDescription(
            description = "Camera guidance started.",
            priority = AlertPriority.LOW,
            synthesisEndNanos = 1000L
        )
        assertTrue(fakeSpeech.isSpeaking())
        assertEquals(AlertPriority.LOW, fakeSpeech.currentPriority)

        // Step 2: Critical car alert arrives
        sceneManager.handleSynthesizedDescription(
            description = "There is one car ahead.",
            priority = AlertPriority.CRITICAL,
            synthesisEndNanos = 2000L
        )

        // Critical car alert must preempt lower priority speech immediately
        assertTrue("stop() should be called to preempt lower priority speech", fakeSpeech.stopCount >= 1)
        assertEquals(2, fakeSpeech.spokenAlerts.size)
        assertEquals("There is one car ahead.", fakeSpeech.spokenAlerts[1].first)
        assertEquals(AlertPriority.CRITICAL, fakeSpeech.currentPriority)
    }

    // 11. Deduplication suppresses continuous visibility and re-announces on re-entry
    @Test
    fun test11_deduplicationSuppressesRepetitiveSpeechUntilDisappearance() {
        val filter = DetectionTemporalFilter()
        val person = listOf(DetectedObject(DetectionCategory.Person, "person", 0.90f, ObjectPosition.CENTRE, dummyBox))
        val car = listOf(DetectedObject(DetectionCategory.Vehicle(VehicleType.CAR), "car", 0.90f, ObjectPosition.RIGHT, dummyBox))
        val t0 = 5000L

        // First announcement accepted
        filter.updateVisibleDetections(person)
        assertTrue(filter.shouldAnnounce("There is one person ahead.", t0))
        filter.recordAnnounced("There is one person ahead.", t0)

        // Same announcement while continuously visible suppressed
        filter.updateVisibleDetections(person)
        assertFalse(filter.shouldAnnounce("There is one person ahead.", t0 + 2000L))
        assertFalse(filter.shouldAnnounce("There is one person ahead.", t0 + 12000L))

        // Different announcement allowed immediately
        filter.updateVisibleDetections(car)
        assertTrue(filter.shouldAnnounce("There is one car on your right.", t0 + 3000L))
        filter.recordAnnounced("There is one car on your right.", t0 + 3000L)

        // Same person returning after leaving view is allowed immediately
        filter.updateVisibleDetections(emptyList())
        filter.updateVisibleDetections(person)
        assertTrue(filter.shouldAnnounce("There is one person ahead.", t0 + 4000L))
    }

    // 12. Smart counting ignores ordinary objects while counting critical entities
    @Test
    fun test12_smartCountingIgnoresOrdinaryObjects() {
        // Scene with: 3 people ahead, 2 cars on the right, 4 bottles, 2 chairs on left
        val mixedScene = listOf(
            DetectedObject(DetectionCategory.Person, "person", 0.90f, ObjectPosition.CENTRE, dummyBox),
            DetectedObject(DetectionCategory.Person, "person", 0.88f, ObjectPosition.CENTRE, dummyBox),
            DetectedObject(DetectionCategory.Person, "person", 0.85f, ObjectPosition.CENTRE, dummyBox),
            DetectedObject(DetectionCategory.Vehicle(VehicleType.CAR), "car", 0.91f, ObjectPosition.RIGHT, dummyBox),
            DetectedObject(DetectionCategory.Vehicle(VehicleType.CAR), "car", 0.87f, ObjectPosition.RIGHT, dummyBox),
            DetectedObject(DetectionCategory.Other, "bottle", 0.80f, ObjectPosition.CENTRE, dummyBox),
            DetectedObject(DetectionCategory.Other, "bottle", 0.78f, ObjectPosition.LEFT, dummyBox),
            DetectedObject(DetectionCategory.Other, "bottle", 0.75f, ObjectPosition.RIGHT, dummyBox),
            DetectedObject(DetectionCategory.Other, "bottle", 0.72f, ObjectPosition.CENTRE, dummyBox),
            DetectedObject(DetectionCategory.Other, "chair", 0.82f, ObjectPosition.LEFT, dummyBox),
            DetectedObject(DetectionCategory.Other, "chair", 0.80f, ObjectPosition.LEFT, dummyBox)
        )

        val sentence = DetectionSentenceSynthesizer.synthesize(mixedScene)
        assertEquals(
            "There are three people ahead and two cars on your right.",
            sentence
        )

        // Concise synthesizer format
        val conciseSentence = DetectionSentenceSynthesizer.synthesizeConcise(mixedScene)
        assertEquals(
            "Three people ahead. Two cars on your right.",
            conciseSentence
        )
    }
}
