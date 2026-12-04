package com.navai.app.speech

import com.navai.app.camera.CameraFrameManager
import com.navai.app.detector.AlertPriority
import com.navai.app.detector.OfflineObjectDetector
import com.navai.app.detector.OfflineSceneManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Unit test suite verifying the 11 alert priority hierarchy and speech reliability scenarios:
 * 1. Person detected while an ordinary object is being spoken.
 * 2. Vehicle detected while an ordinary object is being spoken.
 * 3. Person detected while a vehicle alert is being spoken.
 * 4. Vehicle detected while a person alert is being spoken.
 * 5. Ordinary object detected while a critical alert is pending.
 * 6. Multiple person/vehicle detections arriving close together.
 * 7. Repeated detection of the same person or vehicle without constant interruptions.
 * 8. New scene information replacing outdated pending descriptions.
 * 9. Startup announcement interrupted or superseded by a critical alert.
 * 10. Callback cleanup after completion and interruption.
 * 11. Concurrent callback registration and removal.
 */
class AlertPrioritySpeechTest {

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

        fun completeCurrentSpeech() {
            val cb = lastFinishedCallback
            lastFinishedCallback = null
            isSpeakingState = false
            currentPriority = AlertPriority.LOW
            cb?.invoke()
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

    private val dummyContext: android.content.Context = DummyContext()

    @Before
    fun setUp() {
        fakeSpeech = PriorityFakeSceneSpeechCoordinator()
        cameraFrameManager = CameraFrameManager()
        val detector = OfflineObjectDetector(dummyContext)
        sceneManager = OfflineSceneManager(
            cameraFrameManager = cameraFrameManager,
            detector = detector,
            speechQueueManager = fakeSpeech,
            isSpeechMutedProvider = { false },
            onStatusChanged = {}
        )
        // Enable scene manager navigation state for tests
        val isNavField = OfflineSceneManager::class.java.getDeclaredField("isNavigationRunning")
        isNavField.isAccessible = true
        isNavField.setBoolean(sceneManager, true)
    }

    // -------------------------------------------------------------------------
    // Scenario 1: Person detected while an ordinary object is being spoken
    // -------------------------------------------------------------------------
    @Test
    fun testPersonInterruptsOrdinaryObjectNarration() {
        // Step 1: Ordinary object starts speaking (NORMAL priority)
        sceneManager.handleSynthesizedDescription(
            description = "An object is visible ahead.",
            priority = AlertPriority.NORMAL,
            synthesisEndNanos = 1000L
        )

        assertTrue(fakeSpeech.isSpeaking())
        assertEquals(AlertPriority.NORMAL, fakeSpeech.currentPriority)
        assertEquals(1, fakeSpeech.spokenAlerts.size)
        assertEquals("An object is visible ahead.", fakeSpeech.spokenAlerts[0].first)

        // Step 2: Critical Person alert arrives
        sceneManager.handleSynthesizedDescription(
            description = "A person is visible ahead.",
            priority = AlertPriority.CRITICAL,
            synthesisEndNanos = 2000L
        )

        // Ordinary object speech must be interrupted immediately
        assertTrue("stop() should be called to interrupt ordinary object", fakeSpeech.stopCount >= 1)
        // Person alert must be spoken immediately without waiting
        assertEquals(2, fakeSpeech.spokenAlerts.size)
        assertEquals("A person is visible ahead.", fakeSpeech.spokenAlerts[1].first)
        assertEquals(AlertPriority.CRITICAL, fakeSpeech.currentPriority)
    }

    // -------------------------------------------------------------------------
    // Scenario 2: Vehicle detected while an ordinary object is being spoken
    // -------------------------------------------------------------------------
    @Test
    fun testVehicleInterruptsOrdinaryObjectNarration() {
        // Step 1: Ordinary object starts speaking (NORMAL priority)
        sceneManager.handleSynthesizedDescription(
            description = "An object is visible in the centre.",
            priority = AlertPriority.NORMAL,
            synthesisEndNanos = 1000L
        )

        assertTrue(fakeSpeech.isSpeaking())

        // Step 2: Critical Vehicle alert arrives
        sceneManager.handleSynthesizedDescription(
            description = "A car is visible on the right.",
            priority = AlertPriority.CRITICAL,
            synthesisEndNanos = 2000L
        )

        // Ordinary object must be interrupted immediately
        assertTrue(fakeSpeech.stopCount >= 1)
        assertEquals(2, fakeSpeech.spokenAlerts.size)
        assertEquals("A car is visible on the right.", fakeSpeech.spokenAlerts[1].first)
        assertEquals(AlertPriority.CRITICAL, fakeSpeech.currentPriority)
    }

    // -------------------------------------------------------------------------
    // Scenario 3: Person detected while a vehicle alert is being spoken
    // -------------------------------------------------------------------------
    @Test
    fun testPersonDoesNotInterruptVehicleAlert_QueuesInPending() {
        // Step 1: Vehicle alert is speaking (CRITICAL priority)
        sceneManager.handleSynthesizedDescription(
            description = "A motorcycle is visible ahead.",
            priority = AlertPriority.CRITICAL,
            synthesisEndNanos = 1000L
        )

        assertTrue(fakeSpeech.isSpeaking())
        assertEquals(AlertPriority.CRITICAL, fakeSpeech.currentPriority)
        val initialStopCount = fakeSpeech.stopCount

        // Step 2: Person alert arrives (Equal priority CRITICAL)
        sceneManager.handleSynthesizedDescription(
            description = "A person is visible on the left.",
            priority = AlertPriority.CRITICAL,
            synthesisEndNanos = 2000L
        )

        // Equal priority must NOT interrupt currently speaking alert
        assertEquals("stop() must NOT be called for equal priority", initialStopCount, fakeSpeech.stopCount)
        assertEquals("Still only 1 spoken alert while vehicle is playing", 1, fakeSpeech.spokenAlerts.size)

        // Person alert must be pending
        assertNotNull(sceneManager.pendingDescription)
        assertEquals("A person is visible on the left.", sceneManager.pendingDescription?.text)
        assertEquals(AlertPriority.CRITICAL, sceneManager.pendingDescription?.priority)

        // Step 3: Vehicle finishes speaking
        fakeSpeech.completeCurrentSpeech()

        // Person alert must now be spoken
        assertEquals(2, fakeSpeech.spokenAlerts.size)
        assertEquals("A person is visible on the left.", fakeSpeech.spokenAlerts[1].first)
    }

    // -------------------------------------------------------------------------
    // Scenario 4: Vehicle detected while a person alert is being spoken
    // -------------------------------------------------------------------------
    @Test
    fun testVehicleDoesNotInterruptPersonAlert_QueuesInPending() {
        // Step 1: Person alert is speaking (CRITICAL priority)
        sceneManager.handleSynthesizedDescription(
            description = "A person is visible ahead.",
            priority = AlertPriority.CRITICAL,
            synthesisEndNanos = 1000L
        )

        assertTrue(fakeSpeech.isSpeaking())
        val initialStopCount = fakeSpeech.stopCount

        // Step 2: Vehicle alert arrives (Equal priority CRITICAL)
        sceneManager.handleSynthesizedDescription(
            description = "A bus is visible on the right.",
            priority = AlertPriority.CRITICAL,
            synthesisEndNanos = 2000L
        )

        // Equal priority must NOT interrupt
        assertEquals(initialStopCount, fakeSpeech.stopCount)
        assertEquals(1, fakeSpeech.spokenAlerts.size)
        assertEquals("A bus is visible on the right.", sceneManager.pendingDescription?.text)

        // Step 3: Person alert finishes
        fakeSpeech.completeCurrentSpeech()

        // Vehicle alert now speaks
        assertEquals(2, fakeSpeech.spokenAlerts.size)
        assertEquals("A bus is visible on the right.", fakeSpeech.spokenAlerts[1].first)
    }

    // -------------------------------------------------------------------------
    // Scenario 5: Ordinary object detected while a critical alert is pending
    // -------------------------------------------------------------------------
    @Test
    fun testOrdinaryObjectCannotOverwritePendingCriticalAlert() {
        // Vehicle alert is speaking
        sceneManager.handleSynthesizedDescription(
            description = "A car is visible ahead.",
            priority = AlertPriority.CRITICAL,
            synthesisEndNanos = 1000L
        )

        // Critical Person alert is queued in pendingDescription
        sceneManager.handleSynthesizedDescription(
            description = "A person is visible ahead.",
            priority = AlertPriority.CRITICAL,
            synthesisEndNanos = 2000L
        )
        assertEquals("A person is visible ahead.", sceneManager.pendingDescription?.text)

        // Ordinary object arrives
        sceneManager.handleSynthesizedDescription(
            description = "An object is visible on the right.",
            priority = AlertPriority.NORMAL,
            synthesisEndNanos = 3000L
        )

        // CRITICAL alert in pendingDescription MUST NOT be overwritten by NORMAL object!
        assertNotNull(sceneManager.pendingDescription)
        assertEquals("Critical person alert must be preserved in pending slot",
            "A person is visible ahead.", sceneManager.pendingDescription?.text)
        assertEquals(AlertPriority.CRITICAL, sceneManager.pendingDescription?.priority)

        // Car finishes speaking
        fakeSpeech.completeCurrentSpeech()

        // Person alert must be spoken (NOT the ordinary object)
        assertEquals(2, fakeSpeech.spokenAlerts.size)
        assertEquals("A person is visible ahead.", fakeSpeech.spokenAlerts[1].first)
    }

    // -------------------------------------------------------------------------
    // Scenario 6: Multiple person/vehicle detections arriving close together
    // -------------------------------------------------------------------------
    @Test
    fun testMultipleCriticalDetectionsCloseTogether_QueueRemainsBounded() {
        // Alert 1 speaking
        sceneManager.handleSynthesizedDescription(
            description = "A car is visible ahead.",
            priority = AlertPriority.CRITICAL,
            synthesisEndNanos = 1000L
        )

        // Alert 2 arrives
        sceneManager.handleSynthesizedDescription(
            description = "A person is visible on the left.",
            priority = AlertPriority.CRITICAL,
            synthesisEndNanos = 1600L
        )
        assertEquals("A person is visible on the left.", sceneManager.pendingDescription?.text)

        // Alert 3 arrives shortly after (newer critical observation)
        sceneManager.handleSynthesizedDescription(
            description = "A truck is visible on the right.",
            priority = AlertPriority.CRITICAL,
            synthesisEndNanos = 2200L
        )

        // Bounded queue: retains newest critical observation
        assertNotNull(sceneManager.pendingDescription)
        assertEquals("A truck is visible on the right.", sceneManager.pendingDescription?.text)

        // Current speech finishes
        fakeSpeech.completeCurrentSpeech()

        // Newest alert is spoken; total spoken alerts is strictly 2
        assertEquals(2, fakeSpeech.spokenAlerts.size)
        assertEquals("A truck is visible on the right.", fakeSpeech.spokenAlerts[1].first)
    }

    // -------------------------------------------------------------------------
    // Scenario 7: Repeated detection of same person/vehicle without constant interruptions
    // -------------------------------------------------------------------------
    @Test
    fun testRepeatedDetectionDoesNotInterruptOrSpam() {
        // Person alert is speaking
        sceneManager.handleSynthesizedDescription(
            description = "A person is visible ahead.",
            priority = AlertPriority.CRITICAL,
            synthesisEndNanos = 1000L
        )
        assertEquals(1, fakeSpeech.spokenAlerts.size)

        // Frame 2: Same person detected again 600 ms later
        sceneManager.handleSynthesizedDescription(
            description = "A person is visible ahead.",
            priority = AlertPriority.CRITICAL,
            synthesisEndNanos = 1600L
        )

        // Does NOT interrupt itself; does NOT queue duplicate
        assertEquals(1, fakeSpeech.spokenAlerts.size)
        assertEquals(0, fakeSpeech.stopCount)

        // Person finishes speaking
        fakeSpeech.completeCurrentSpeech()

        // Frame 3: Same person detected again within duplicate cooldown (e.g. 2s later)
        sceneManager.handleSynthesizedDescription(
            description = "A person is visible ahead.",
            priority = AlertPriority.CRITICAL,
            synthesisEndNanos = 3000L
        )

        // Must NOT speak duplicate person announcement within cooldown window
        assertEquals("Duplicate person announcement suppressed by temporal filter", 1, fakeSpeech.spokenAlerts.size)
    }

    // -------------------------------------------------------------------------
    // Scenario 8: New scene information replacing outdated pending descriptions
    // -------------------------------------------------------------------------
    @Test
    fun testNewSceneInformationReplacesOutdatedPendingDescription() {
        // Speaking alert
        sceneManager.handleSynthesizedDescription(
            description = "A person is visible ahead.",
            priority = AlertPriority.CRITICAL,
            synthesisEndNanos = 1000L
        )

        // Outdated pending alert (e.g. car on left)
        sceneManager.handleSynthesizedDescription(
            description = "A car is visible on the left.",
            priority = AlertPriority.CRITICAL,
            synthesisEndNanos = 1600L
        )
        assertEquals("A car is visible on the left.", sceneManager.pendingDescription?.text)

        // Newer scene observation arrives (e.g. motorcycle ahead)
        sceneManager.handleSynthesizedDescription(
            description = "A motorcycle is visible ahead.",
            priority = AlertPriority.CRITICAL,
            synthesisEndNanos = 2200L
        )

        // Pending description replaced with newer scene information
        assertEquals("A motorcycle is visible ahead.", sceneManager.pendingDescription?.text)

        // Complete speaking
        fakeSpeech.completeCurrentSpeech()

        assertEquals("A motorcycle is visible ahead.", fakeSpeech.spokenAlerts[1].first)
    }

    // -------------------------------------------------------------------------
    // Scenario 9: Startup announcement interrupted or superseded by a critical alert
    // -------------------------------------------------------------------------
    @Test
    fun testStartupAnnouncementInterruptedByCriticalAlert() {
        // Startup announcement is playing (LOW priority)
        fakeSpeech.isSpeakingState = true
        fakeSpeech.currentPriority = AlertPriority.LOW
        fakeSpeech.spokenAlerts.add(Pair("Camera guidance started.", AlertPriority.LOW))
        fakeSpeech.lastFinishedCallback = {
            fakeSpeech.isSpeakingState = false
            fakeSpeech.currentPriority = AlertPriority.LOW
        }

        // Critical alert arrives during startup narration
        sceneManager.handleSynthesizedDescription(
            description = "A person is visible ahead.",
            priority = AlertPriority.CRITICAL,
            synthesisEndNanos = 1000L
        )

        // Startup announcement must be interrupted immediately
        assertTrue("Startup announcement must be stopped", fakeSpeech.stopCount >= 1)
        // Person alert speaks immediately
        assertEquals(2, fakeSpeech.spokenAlerts.size)
        assertEquals("A person is visible ahead.", fakeSpeech.spokenAlerts[1].first)
        assertEquals(AlertPriority.CRITICAL, fakeSpeech.currentPriority)
    }

    // -------------------------------------------------------------------------
    // Scenario 10: Callback cleanup after completion and interruption
    // -------------------------------------------------------------------------
    @Test
    fun testCallbackCleanupOnCompletionAndInterruption() {
        val ttsManager = TtsManager(dummyContext)

        var callback1Success: Boolean? = null
        var callback2Success: Boolean? = null

        // Simulate speaking Utterance 1
        ttsManager.speakWithUtteranceId(
            text = "First utterance",
            queueMode = android.speech.tts.TextToSpeech.QUEUE_FLUSH,
            utteranceId = "utt_1",
            priority = AlertPriority.NORMAL
        ) { success ->
            callback1Success = success
        }

        // Superceding Utterance 2 flushes Utterance 1
        ttsManager.speakWithUtteranceId(
            text = "Second utterance",
            queueMode = android.speech.tts.TextToSpeech.QUEUE_FLUSH,
            utteranceId = "utt_2",
            priority = AlertPriority.CRITICAL
        ) { success ->
            callback2Success = success
        }

        // Utterance 1 callback must be notified of cancellation (false) and cleaned up
        assertEquals(false, callback1Success)

        // Force stop cleans up Utterance 2
        ttsManager.forceStop()
        assertEquals(false, callback2Success)
    }

    // -------------------------------------------------------------------------
    // Scenario 11: Concurrent callback registration and removal
    // -------------------------------------------------------------------------
    @Test
    fun testConcurrentCallbackRegistrationAndRemoval() {
        val ttsManager = TtsManager(dummyContext)
        val threadCount = 8
        val iterationsPerThread = 50
        val latch = CountDownLatch(threadCount)
        val completedCallbacks = AtomicInteger(0)

        for (t in 0 until threadCount) {
            Thread {
                try {
                    for (i in 0 until iterationsPerThread) {
                        val uttId = "utt_${t}_$i"
                        ttsManager.speakWithUtteranceId(
                            text = "Test utterance",
                            queueMode = android.speech.tts.TextToSpeech.QUEUE_ADD,
                            utteranceId = uttId,
                            priority = AlertPriority.NORMAL
                        ) { _ ->
                            completedCallbacks.incrementAndGet()
                        }
                    }
                } finally {
                    latch.countDown()
                }
            }.start()
        }

        assertTrue(latch.await(5, TimeUnit.SECONDS))
        ttsManager.forceStop()
        // Must complete without ConcurrentModificationException or deadlock
    }
}
