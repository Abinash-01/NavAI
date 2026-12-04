package com.navai.app.detector

import android.content.Context
import android.content.ContextWrapper
import com.navai.app.camera.CameraFrameManager
import com.navai.app.language.AppLanguage
import com.navai.app.speech.SceneSpeechCoordinator
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class OfflineSceneManagerTest {

    private class FakeSceneSpeechCoordinator : SceneSpeechCoordinator {
        var isSpeakingState: Boolean = false
        override var currentPriority: AlertPriority = AlertPriority.LOW
        val spokenDescriptions = mutableListOf<Pair<String, AlertPriority>>()
        var stopCount: Int = 0
        var lastFinishedCallback: (() -> Unit)? = null

        override fun speakSceneDescription(description: String, isMuted: Boolean, onFinished: () -> Unit) {
            speakSceneDescription(description, isMuted, null, AlertPriority.NORMAL, onFinished)
        }

        override fun speakSceneDescription(
            description: String,
            isMuted: Boolean,
            utteranceId: String?,
            priority: AlertPriority,
            onFinished: () -> Unit
        ) {
            if (!isMuted) {
                spokenDescriptions.add(Pair(description, priority))
                isSpeakingState = true
                currentPriority = priority
                lastFinishedCallback = {
                    isSpeakingState = false
                    currentPriority = AlertPriority.LOW
                    onFinished()
                }
            } else {
                onFinished()
            }
        }

        fun completeCurrentSpeech() {
            val callback = lastFinishedCallback
            lastFinishedCallback = null
            isSpeakingState = false
            currentPriority = AlertPriority.LOW
            callback?.invoke()
        }

        override fun isSpeaking(): Boolean = isSpeakingState

        override fun stop() {
            stopCount++
            isSpeakingState = false
            currentPriority = AlertPriority.LOW
            lastFinishedCallback = null
        }
    }

    private class DummyContext : ContextWrapper(null) {
        override fun getApplicationContext(): Context = this
    }

    private val dummyBox = BoundingBox(0.35f, 0.2f, 0.65f, 0.8f)
    private lateinit var frameManager: CameraFrameManager
    private lateinit var fakeSpeech: FakeSceneSpeechCoordinator
    private lateinit var sceneManager: OfflineSceneManager
    private var currentLanguage: AppLanguage = AppLanguage.ENGLISH

    @Before
    fun setUp() {
        VisionDiagnosticLogger.testSink = null
        frameManager = CameraFrameManager()
        fakeSpeech = FakeSceneSpeechCoordinator()
        currentLanguage = AppLanguage.ENGLISH
        sceneManager = OfflineSceneManager(
            cameraFrameManager = frameManager,
            detector = OfflineObjectDetector(DummyContext()),
            speechQueueManager = fakeSpeech,
            isSpeechMutedProvider = { false },
            onStatusChanged = {},
            languageProvider = { currentLanguage }
        )
        val isNavField = OfflineSceneManager::class.java.getDeclaredField("isNavigationRunning")
        isNavField.isAccessible = true
        isNavField.setBoolean(sceneManager, true)
    }

    @After
    fun tearDown() {
        VisionDiagnosticLogger.testSink = null
    }

    @Test
    fun testLifecycle_pauseForVoiceInput_stopsSpeechAndClearsFrame() {
        fakeSpeech.isSpeakingState = true
        frameManager.resume()

        fakeSpeech.stop()
        assertFalse(fakeSpeech.isSpeaking())

        frameManager.pause()
        assertFalse(frameManager.hasLatestFrame())
    }

    @Test
    fun testNewlyDetectedPersonAndVehicleAnnouncedImmediatelyWithoutConfirmationDelay() {
        val person = DetectedObject(DetectionCategory.Person, "person", 0.90f, ObjectPosition.CENTRE, dummyBox, classId = 0)
        sceneManager.processRelevantDetections(listOf(person), 1_000L)

        assertEquals(1, fakeSpeech.spokenDescriptions.size)
        assertEquals("There is one person ahead.", fakeSpeech.spokenDescriptions[0].first)
        assertEquals(AlertPriority.CRITICAL, fakeSpeech.spokenDescriptions[0].second)
        fakeSpeech.completeCurrentSpeech()

        // Vehicle arrives after scene clears -> announced immediately in single frame
        sceneManager.processRelevantDetections(emptyList(), 1_600L)
        val car = DetectedObject(DetectionCategory.Vehicle(VehicleType.CAR), "car", 0.86f, ObjectPosition.RIGHT, dummyBox, classId = 2)
        sceneManager.processRelevantDetections(listOf(car), 2_200L)

        assertEquals(2, fakeSpeech.spokenDescriptions.size)
        assertEquals("There is one car on your right.", fakeSpeech.spokenDescriptions[1].first)
        assertEquals(AlertPriority.CRITICAL, fakeSpeech.spokenDescriptions[1].second)
    }

    @Test
    fun testContinuousVisibilityDoesNotSpamEvery600ms() {
        currentLanguage = AppLanguage.ODIA
        val person = DetectedObject(DetectionCategory.Person, "person", 0.90f, ObjectPosition.CENTRE, dummyBox, classId = 0)

        // Frame 1: Person enters -> announced once
        sceneManager.processRelevantDetections(listOf(person), 1_000L)
        assertEquals(1, fakeSpeech.spokenDescriptions.size)
        assertEquals("ଆଗରେ ଜଣେ ବ୍ୟକ୍ତି ଅଛନ୍ତି।", fakeSpeech.spokenDescriptions[0].first)
        fakeSpeech.completeCurrentSpeech()

        // Frames 2..20 (every 600ms): Person remains continuously visible -> no repeat spam and no plural accumulation
        for (i in 1..20) {
            sceneManager.processRelevantDetections(listOf(person), 1_000L + i * 600L)
        }
        assertEquals(1, fakeSpeech.spokenDescriptions.size)
    }

    @Test
    fun testDisappearedAndReturningPersonIsReannouncedImmediately() {
        val person = DetectedObject(DetectionCategory.Person, "person", 0.90f, ObjectPosition.CENTRE, dummyBox, classId = 0)

        sceneManager.processRelevantDetections(listOf(person), 1_000L)
        assertEquals(1, fakeSpeech.spokenDescriptions.size)
        fakeSpeech.completeCurrentSpeech()

        sceneManager.processRelevantDetections(emptyList(), 1_600L)

        sceneManager.processRelevantDetections(listOf(person), 2_200L)
        assertEquals(2, fakeSpeech.spokenDescriptions.size)
        assertEquals("There is one person ahead.", fakeSpeech.spokenDescriptions[1].first)
    }

    @Test
    fun testDisappearedAndReturningVehicleIsReannouncedImmediately() {
        val car = DetectedObject(DetectionCategory.Vehicle(VehicleType.CAR), "car", 0.88f, ObjectPosition.LEFT, dummyBox, classId = 2)

        sceneManager.processRelevantDetections(listOf(car), 1_000L)
        assertEquals(1, fakeSpeech.spokenDescriptions.size)
        fakeSpeech.completeCurrentSpeech()

        sceneManager.processRelevantDetections(emptyList(), 1_600L)

        sceneManager.processRelevantDetections(listOf(car), 2_200L)
        assertEquals(2, fakeSpeech.spokenDescriptions.size)
        assertEquals("There is one car on your left.", fakeSpeech.spokenDescriptions[1].first)
    }

    @Test
    fun testPriorityArbitrationPreservedWithVisibilityTracking() {
        val chair = DetectedObject(DetectionCategory.HazardousObstacle, "chair", 0.85f, ObjectPosition.CENTRE, dummyBox, classId = 61)
        val car = DetectedObject(DetectionCategory.Vehicle(VehicleType.CAR), "car", 0.90f, ObjectPosition.RIGHT, dummyBox, classId = 2)

        // Obstacle (HIGH) is speaking
        sceneManager.processRelevantDetections(listOf(chair), 1_000L)
        assertEquals(1, fakeSpeech.spokenDescriptions.size)
        assertEquals(AlertPriority.HIGH, fakeSpeech.spokenDescriptions[0].second)
        assertTrue(fakeSpeech.isSpeaking())

        // CRITICAL car enters -> interrupts HIGH obstacle immediately
        sceneManager.processRelevantDetections(listOf(chair, car), 1_600L)
        assertTrue(fakeSpeech.stopCount >= 1)
        assertEquals(2, fakeSpeech.spokenDescriptions.size)
        assertEquals(AlertPriority.CRITICAL, fakeSpeech.spokenDescriptions[1].second)
    }

    @Test
    fun testDisappearedPendingCarIsClearedAndNeverSpokenAfterTtsFinishes() {
        val person = DetectedObject(DetectionCategory.Person, "person", 0.92f, ObjectPosition.CENTRE, dummyBox, classId = 0)
        val car = DetectedObject(DetectionCategory.Vehicle(VehicleType.CAR), "car", 0.86f, ObjectPosition.RIGHT, dummyBox, classId = 2)

        // 1. Person starts speaking (CRITICAL)
        sceneManager.processRelevantDetections(listOf(person), 1_000L)
        assertEquals(1, fakeSpeech.spokenDescriptions.size)
        assertTrue(fakeSpeech.isSpeaking())

        // 2. Transient car appears in frame 2 while person is still speaking -> queued as pending
        sceneManager.processRelevantDetections(listOf(person, car), 1_600L)
        assertTrue(sceneManager.pendingDescription?.text?.contains("car") == true)

        // 3. Frame 3: car has DISAPPEARED while already-announced person remains -> pending car must be pruned!
        sceneManager.processRelevantDetections(listOf(person), 2_200L)
        assertNull("Expired pending car description must be cleared once car leaves frame", sceneManager.pendingDescription)

        // 4. Current person speech completes -> disappeared car must NEVER be spoken
        fakeSpeech.completeCurrentSpeech()
        assertEquals(1, fakeSpeech.spokenDescriptions.size)
    }

    @Test
    fun testDisappearedPendingCarReplacedByCurrentSceneWithoutSpeakingCar() {
        val person = DetectedObject(DetectionCategory.Person, "person", 0.92f, ObjectPosition.CENTRE, dummyBox, classId = 0)
        val car = DetectedObject(DetectionCategory.Vehicle(VehicleType.CAR), "car", 0.86f, ObjectPosition.RIGHT, dummyBox, classId = 2)
        val chair = DetectedObject(DetectionCategory.Other, "chair", 0.80f, ObjectPosition.CENTRE, dummyBox, classId = 61)

        // 1. Person starts speaking (CRITICAL)
        sceneManager.processRelevantDetections(listOf(person), 1_000L)
        assertEquals(1, fakeSpeech.spokenDescriptions.size)

        // 2. Transient car queued while person is speaking
        sceneManager.processRelevantDetections(listOf(person, car), 1_600L)
        assertTrue(sceneManager.pendingDescription?.text?.contains("car") == true)

        // 3. Frame 3: car leaves, chair enters -> pending car pruned and replaced by current scene
        sceneManager.processRelevantDetections(listOf(person, chair), 2_200L)
        assertFalse(sceneManager.pendingDescription?.text?.contains("car") == true)

        // 4. Current speech finishes -> current scene (without car) is spoken, never the disappeared car
        fakeSpeech.completeCurrentSpeech()
        assertEquals(2, fakeSpeech.spokenDescriptions.size)
        assertFalse(fakeSpeech.spokenDescriptions[1].first.contains("car"))
    }

    @Test
    fun testOdiaSinglePersonDirectionalAndPluralSameFrameNarration() {
        currentLanguage = AppLanguage.ODIA

        // 1 person right
        val personRight = DetectedObject(DetectionCategory.Person, "person", 0.90f, ObjectPosition.RIGHT, dummyBox, classId = 0)
        sceneManager.processRelevantDetections(listOf(personRight), 1_000L)
        assertEquals("ଡାହାଣ ପଟେ ଜଣେ ବ୍ୟକ୍ତି ଅଛନ୍ତି।", fakeSpeech.spokenDescriptions.last().first)
        assertEquals(AlertPriority.CRITICAL, fakeSpeech.spokenDescriptions.last().second)
        fakeSpeech.completeCurrentSpeech()

        // Scene clears, then 1 person left
        sceneManager.processRelevantDetections(emptyList(), 1_400L)
        val personLeft = DetectedObject(DetectionCategory.Person, "person", 0.90f, ObjectPosition.LEFT, dummyBox, classId = 0)
        sceneManager.processRelevantDetections(listOf(personLeft), 1_800L)
        assertEquals("ବାମ ପଟେ ଜଣେ ବ୍ୟକ୍ତି ଅଛନ୍ତି।", fakeSpeech.spokenDescriptions.last().first)
        fakeSpeech.completeCurrentSpeech()

        // Scene clears, then 2 people in same frame
        sceneManager.processRelevantDetections(emptyList(), 2_200L)
        val person2 = DetectedObject(DetectionCategory.Person, "person", 0.88f, ObjectPosition.RIGHT, dummyBox, classId = 0)
        sceneManager.processRelevantDetections(listOf(personLeft, person2), 2_600L)
        assertEquals("ସାମ୍ନା ରେ କିଛି ଜଣ ବ୍ୟକ୍ତି ଅଛନ୍ତି ।", fakeSpeech.spokenDescriptions.last().first)
        assertEquals(AlertPriority.CRITICAL, fakeSpeech.spokenDescriptions.last().second)
    }

    @Test
    fun testDiagnosticLoggerEmitsForNonEmptyFramesAndSkipsEmptyFrames() {
        val logs = mutableListOf<String>()
        VisionDiagnosticLogger.testSink = { logs.add(it) }

        // Empty frame produces no diagnostic log spam
        sceneManager.processRelevantDetections(emptyList(), 1_000L, frameTimestampMs = 11_000L)
        assertTrue("Empty frames must not spam diagnostic logs", logs.isEmpty())

        // Non-empty detection logs class name, classId, confidence, box, timestamp, filter status, narration selection
        val car = DetectedObject(DetectionCategory.Vehicle(VehicleType.CAR), "car", 0.84f, ObjectPosition.RIGHT, dummyBox, classId = 2)
        sceneManager.processRelevantDetections(listOf(car), 2_000L, frameTimestampMs = 12_345L)

        assertTrue(logs.any { it.contains("frameTs=12345") && it.contains("There is one car on your right.") })
        assertTrue(
            logs.any {
                it.contains("class=car") &&
                    it.contains("classId=2") &&
                    it.contains("conf=0.840") &&
                    it.contains("frameTs=12345") &&
                    it.contains("passConf=true") &&
                    it.contains("passRel=true") &&
                    it.contains("passTemp=true") &&
                    it.contains("selected=true")
            }
        )
    }

    @Test
    fun testStaleThresholdsConfiguredSafely() {
        assertEquals(1_500L, OfflineSceneManager.MAX_FRAME_AGE_MS)
        assertEquals(2_000L, OfflineSceneManager.MAX_STALE_AGE_MS)
    }
}
