package com.navai.app.camera

import android.content.Context
import android.content.ContextWrapper
import androidx.camera.core.ImageProxy
import com.navai.app.detector.AlertPriority
import com.navai.app.detector.BoundingBox
import com.navai.app.detector.DetectedObject
import com.navai.app.detector.DetectionCategory
import com.navai.app.detector.ObjectPosition
import com.navai.app.detector.OfflineObjectDetector
import com.navai.app.detector.OfflineSceneManager
import com.navai.app.language.AppLanguage
import com.navai.app.localization.NarrationLocalizer
import com.navai.app.ocr.OcrEngine
import com.navai.app.ocr.OcrReadingManager
import com.navai.app.ocr.OcrResult
import com.navai.app.speech.SpeechQueueManager
import com.navai.app.speech.TextToSpeechSpeaker
import com.navai.app.system.HapticFeedbackController
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class CameraModeControllerTest {

    private class FakeTtsSpeaker : TextToSpeechSpeaker {
        private val _isSpeaking = MutableStateFlow(false)
        override val isSpeaking: StateFlow<Boolean> = _isSpeaking
        override var currentPriority: AlertPriority = AlertPriority.LOW
            private set

        val spokenHistory = mutableListOf<Pair<String, AlertPriority>>()
        val spokenAnnouncements = mutableListOf<com.navai.app.speech.SpokenAnnouncement>()
        var stopCount = 0
        var isProtected = false

        override fun isProtectedSpeech(): Boolean = isProtected

        override fun speak(text: String, queueMode: Int, onComplete: ((Boolean) -> Unit)?) {
            speak(text, queueMode, AlertPriority.NORMAL, onComplete)
        }

        override fun speak(
            text: String,
            queueMode: Int,
            priority: AlertPriority,
            onComplete: ((Boolean) -> Unit)?
        ) {
            spokenHistory.add(text to priority)
            currentPriority = priority
            _isSpeaking.value = true
            _isSpeaking.value = false
            onComplete?.invoke(true)
        }

        override fun speakWithUtteranceId(
            text: String,
            queueMode: Int,
            utteranceId: String?,
            priority: AlertPriority,
            onComplete: ((Boolean) -> Unit)?
        ) {
            speak(text, queueMode, priority, onComplete)
        }

        override fun speakWithUtteranceId(
            announcement: com.navai.app.speech.SpokenAnnouncement,
            queueMode: Int,
            utteranceId: String?,
            priority: AlertPriority,
            onComplete: ((Boolean) -> Unit)?
        ) {
            spokenAnnouncements.add(announcement)
            speak(announcement.fullText, queueMode, priority, onComplete)
        }

        override fun stop() {
            if (isProtected) return
            stopCount++
            _isSpeaking.value = false
            currentPriority = AlertPriority.LOW
        }
    }

    private class FakeHaptics : HapticFeedbackController {
        val events = mutableListOf<String>()
        override fun vibrateListeningStart() { events.add("listening_start") }
        override fun vibrateQuickInfo() { events.add("quick_info") }
        override fun vibrateError() { events.add("error") }
        override fun vibrateOcrEnabled() { events.add("ocr_enabled") }
        override fun vibrateOcrDisabled() { events.add("ocr_disabled") }
    }

    private class FakeOcrEngine : OcrEngine {
        override var isInitialized: Boolean = false
        var initCount = 0
        var closeCount = 0

        override fun initialize(): Boolean {
            initCount++
            isInitialized = true
            return true
        }

        override fun recognize(
            imageProxy: ImageProxy,
            onResult: (OcrResult) -> Unit,
            onFailure: (Exception) -> Unit
        ) {
            try {
                imageProxy.close()
            } catch (_: Throwable) {}
            onResult(OcrResult.empty())
        }

        override fun close() {
            closeCount++
            isInitialized = false
        }
    }

    private class DummyContext : ContextWrapper(null) {
        override fun getApplicationContext(): Context = this
    }

    private lateinit var modeController: CameraModeController
    private lateinit var frameManager: CameraFrameManager
    private lateinit var fakeTts: FakeTtsSpeaker
    private lateinit var speechQueueManager: SpeechQueueManager
    private lateinit var fakeHaptics: FakeHaptics
    private lateinit var fakeOcrEngine: FakeOcrEngine
    private lateinit var sceneManager: OfflineSceneManager
    private lateinit var ocrManager: OcrReadingManager
    private lateinit var coordinator: CameraModeSessionCoordinator
    private lateinit var testScope: CoroutineScope

    private var currentLanguage = AppLanguage.ODIA
    private var isCameraSessionOpen = false
    private var cameraSessionOpenCount = 0
    private var cameraSessionCloseCount = 0
    private var objectNavStartCount = 0
    private var objectNavStopCount = 0
    private var ocrStartCount = 0
    private var ocrStopCount = 0
    private var lastSubtitle = ""

    @Before
    fun setUp() {
        testScope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        modeController = CameraModeController()
        frameManager = CameraFrameManager()
        frameManager.setProcessingMode(FrameProcessingMode.IDLE)
        fakeTts = FakeTtsSpeaker()
        speechQueueManager = SpeechQueueManager(fakeTts) { subtitle ->
            lastSubtitle = subtitle
        }
        fakeHaptics = FakeHaptics()
        fakeOcrEngine = FakeOcrEngine()

        sceneManager = OfflineSceneManager(
            cameraFrameManager = frameManager,
            detector = OfflineObjectDetector(DummyContext()),
            speechQueueManager = speechQueueManager,
            isSpeechMutedProvider = { false },
            onStatusChanged = {},
            languageProvider = { currentLanguage }
        )

        ocrManager = OcrReadingManager(
            cameraFrameManager = frameManager,
            ocrEngine = fakeOcrEngine,
            speechQueueManager = speechQueueManager,
            isSpeechMutedProvider = { false },
            onStatusChanged = {},
            languageProvider = { currentLanguage },
            minScanIntervalMs = 0L,
            workerDispatcher = Dispatchers.Unconfined,
            mainDispatcher = Dispatchers.Unconfined
        )

        coordinator = CameraModeSessionCoordinator(
            modeController = modeController,
            cameraFrameManager = frameManager,
            hapticController = fakeHaptics,
            speechQueueManager = speechQueueManager,
            languageProvider = { currentLanguage },
            isSpeechMutedProvider = { false },
            onStartObjectNavigation = {
                objectNavStartCount++
                val isNavField = OfflineSceneManager::class.java.getDeclaredField("isNavigationRunning")
                isNavField.isAccessible = true
                isNavField.setBoolean(sceneManager, true)
            },
            onStopObjectNavigation = {
                objectNavStopCount++
                sceneManager.stopNavigation()
            },
            onStartOcrReading = {
                ocrStartCount++
                ocrManager.startReading(testScope)
            },
            onStopOcrReading = {
                ocrStopCount++
                ocrManager.stopReading()
            },
            onRequestManualOcrScan = {
                ocrManager.requestManualScan()
            },
            onModeTransitioned = { _, keepCameraSessionActive, _, subtitle ->
                if (!isCameraSessionOpen && keepCameraSessionActive) {
                    cameraSessionOpenCount++
                } else if (isCameraSessionOpen && !keepCameraSessionActive) {
                    cameraSessionCloseCount++
                }
                isCameraSessionOpen = keepCameraSessionActive
                lastSubtitle = subtitle
            }
        )
    }

    @After
    fun tearDown() {
        ocrManager.stopReading()
        sceneManager.stopNavigation()
        testScope.cancel()
    }

    @Test
    fun testSimplifiedModeTransitionsDoubleTapAndFourTapAndCameraSessionReuse() {
        // Initial state: MAIN_MENU
        assertEquals(AppInteractionMode.MAIN_MENU, modeController.currentMode)
        assertFalse(isCameraSessionOpen)
        assertFalse(ocrManager.isReadingRunning)
        assertFalse(sceneManager.isNavigationRunning)

        // 1. MAIN_MENU -> CAMERA_NAVIGATION (double tap)
        coordinator.handleDoubleTap(
            isCameraSessionOpen = isCameraSessionOpen,
            isProtectedAnnouncementActive = false,
            onEnterCameraNavigationFromMenu = { coordinator.startCameraNavigationSession() }
        )
        assertEquals(AppInteractionMode.CAMERA_NAVIGATION, modeController.currentMode)
        assertTrue(isCameraSessionOpen)
        assertEquals(1, cameraSessionOpenCount)
        assertEquals(0, cameraSessionCloseCount)
        assertEquals(FrameProcessingMode.OBJECT_DETECTION, frameManager.getProcessingMode())
        assertTrue(sceneManager.isNavigationRunning)
        assertFalse(ocrManager.isReadingRunning)

        // 2. CAMERA_NAVIGATION -> MAIN_MENU (double tap deactivates Camera Navigation, NOT nested OCR)
        coordinator.handleDoubleTap(
            isCameraSessionOpen = isCameraSessionOpen,
            isProtectedAnnouncementActive = false,
            onEnterCameraNavigationFromMenu = { coordinator.startCameraNavigationSession() }
        )
        assertEquals(AppInteractionMode.MAIN_MENU, modeController.currentMode)
        assertFalse(isCameraSessionOpen)
        assertEquals(1, cameraSessionCloseCount)
        assertFalse(sceneManager.isNavigationRunning)
        assertFalse(ocrManager.isReadingRunning)
        assertEquals(FrameProcessingMode.IDLE, frameManager.getProcessingMode())

        // 3. MAIN_MENU -> OCR_READING directly (four taps)
        coordinator.handleFourTap(
            isCameraSessionOpen = isCameraSessionOpen,
            isProtectedAnnouncementActive = false,
            onEnterOcrFromMenu = { coordinator.startOcrReadingSession() }
        )
        assertEquals(AppInteractionMode.OCR_READING, modeController.currentMode)
        assertTrue(isCameraSessionOpen)
        assertEquals(2, cameraSessionOpenCount)
        assertFalse(sceneManager.isNavigationRunning)
        assertTrue(ocrManager.isReadingRunning)
        assertEquals(FrameProcessingMode.OCR, frameManager.getProcessingMode())

        // 4. OCR_READING -> MAIN_MENU (double tap)
        coordinator.handleDoubleTap(
            isCameraSessionOpen = isCameraSessionOpen,
            isProtectedAnnouncementActive = false,
            onEnterCameraNavigationFromMenu = { coordinator.startCameraNavigationSession() }
        )
        assertEquals(AppInteractionMode.MAIN_MENU, modeController.currentMode)
        assertFalse(isCameraSessionOpen)
        assertEquals(2, cameraSessionCloseCount)
        assertFalse(ocrManager.isReadingRunning)
        assertFalse(sceneManager.isNavigationRunning)
        assertEquals(FrameProcessingMode.IDLE, frameManager.getProcessingMode())

        // 5. CAMERA_NAVIGATION -> OCR_READING via four taps reuses open camera session
        coordinator.handleDoubleTap(
            isCameraSessionOpen = isCameraSessionOpen,
            isProtectedAnnouncementActive = false,
            onEnterCameraNavigationFromMenu = { coordinator.startCameraNavigationSession() }
        )
        assertEquals(AppInteractionMode.CAMERA_NAVIGATION, modeController.currentMode)
        assertEquals(3, cameraSessionOpenCount)
        coordinator.handleFourTap(
            isCameraSessionOpen = isCameraSessionOpen,
            isProtectedAnnouncementActive = false,
            onEnterOcrFromMenu = { coordinator.startOcrReadingSession() }
        )
        assertEquals(AppInteractionMode.OCR_READING, modeController.currentMode)
        assertEquals(3, cameraSessionOpenCount) // Reused open session!
        assertFalse(sceneManager.isNavigationRunning)
        assertTrue(ocrManager.isReadingRunning)
    }

    @Test
    fun testObjectNarrationWorksInCameraNavigationAndPausesInOcrMode() {
        currentLanguage = AppLanguage.ENGLISH
        coordinator.startCameraNavigationSession()

        val person = DetectedObject(
            DetectionCategory.Person,
            "person",
            0.9f,
            ObjectPosition.CENTRE,
            BoundingBox(0.3f, 0.2f, 0.7f, 0.8f),
            classId = 0
        )

        // Existing camera navigation still works in CAMERA_NAVIGATION
        sceneManager.processRelevantDetections(listOf(person), 1_000L)
        assertTrue(fakeTts.spokenHistory.any { it.first == "There is one person ahead." })

        // Switch to OCR_READING -> object narration pauses/stops
        val countBeforeOcr = fakeTts.spokenHistory.size
        coordinator.switchToOcrReading()
        assertFalse(sceneManager.isNavigationRunning)

        // Any subsequent object detection callback is ignored in OCR mode
        sceneManager.processRelevantDetections(listOf(person), 2_000L)
        val newSpeeches = fakeTts.spokenHistory.drop(countBeforeOcr).map { it.first }
        assertFalse(newSpeeches.contains("There is one person ahead."))
    }

    @Test
    fun testOcrProcessingDisabledOutsideOcrModeAndImmediateInOcrMode() {
        val dummyResult = OcrResult(
            fullText = "EXIT",
            blocks = emptyList(),
            meanConfidence = 92f,
            processingTimeMs = 15L,
            containsEnglish = true
        )

        // In MAIN_MENU
        ocrManager.handleRecognizedResult(dummyResult)
        assertTrue(fakeTts.spokenHistory.isEmpty())

        // In CAMERA_NAVIGATION
        coordinator.startCameraNavigationSession()
        val afterCamStart = fakeTts.spokenHistory.size
        ocrManager.handleRecognizedResult(dummyResult)
        assertEquals(afterCamStart, fakeTts.spokenHistory.size)

        // In OCR_READING -> recognized result speaks immediately in English without requiring 2 scans
        coordinator.switchToOcrReading()
        ocrManager.handleRecognizedResult(dummyResult)
        assertTrue(fakeTts.spokenHistory.any { it.first == "EXIT" })
        assertTrue(
            fakeTts.spokenAnnouncements.any { ann ->
                ann.fullText == "EXIT" && ann.segments.all { it.language == AppLanguage.ENGLISH }
            }
        )

        // Back to MAIN_MENU -> disabled again
        coordinator.stopOcrAndReturnToMainMenu()
        val afterExit = fakeTts.spokenHistory.size
        ocrManager.handleRecognizedResult(dummyResult)
        assertEquals(afterExit, fakeTts.spokenHistory.size)
    }

    @Test
    fun testHapticAndLocalizedSpeechFeedbackForOdiaAndEnglish() {
        // Test Odia feedback
        currentLanguage = AppLanguage.ODIA
        coordinator.startOcrReadingSession()

        assertTrue(fakeHaptics.events.contains("ocr_enabled"))
        assertTrue(
            fakeTts.spokenHistory.any { it.first == NarrationLocalizer.ocrModeEnabled(AppLanguage.ODIA) }
        )

        coordinator.stopOcrAndReturnToMainMenu()
        assertTrue(fakeHaptics.events.contains("ocr_disabled"))
        val odiaOff = NarrationLocalizer.ocrModeDisabled(AppLanguage.ODIA)
        assertTrue(fakeTts.spokenHistory.any { it.first == odiaOff })
        assertTrue(odiaOff.contains("ମୁଖ୍ୟ ପୃଷ୍ଠା"))

        // Test English feedback
        fakeHaptics.events.clear()
        fakeTts.spokenHistory.clear()
        currentLanguage = AppLanguage.ENGLISH
        coordinator.startOcrReadingSession()

        assertTrue(fakeHaptics.events.contains("ocr_enabled"))
        assertTrue(
            fakeTts.spokenHistory.any { it.first == NarrationLocalizer.ocrModeEnabled(AppLanguage.ENGLISH) }
        )

        coordinator.stopOcrAndReturnToMainMenu()
        assertTrue(fakeHaptics.events.contains("ocr_disabled"))
        val englishOff = NarrationLocalizer.ocrModeDisabled(AppLanguage.ENGLISH)
        assertTrue(fakeTts.spokenHistory.any { it.first == englishOff })
        assertTrue(englishOff.contains("Main Menu"))
    }

    @Test
    fun testModeTransitionsCleanUpResourcesCorrectly() {
        coordinator.startOcrReadingSession()
        assertTrue(fakeOcrEngine.isInitialized)
        assertEquals(1, fakeOcrEngine.initCount)

        coordinator.stopOcrAndReturnToMainMenu()
        assertFalse(fakeOcrEngine.isInitialized)
        assertEquals(1, fakeOcrEngine.closeCount)
        assertFalse(frameManager.hasLatestFrame())
        assertEquals(FrameProcessingMode.IDLE, frameManager.getProcessingMode())
    }

    @Test
    fun testSingleTapTriggersManualOcrOnlyInOcrReadingModeAfterInitialScanCompletes() {
        // MAIN_MENU: single tap does nothing
        assertFalse(
            coordinator.handleSingleTap(
                isCameraSessionOpen = isCameraSessionOpen,
                isProtectedAnnouncementActive = false
            )
        )
        assertFalse(ocrManager.hasPendingManualScan)
        assertTrue(fakeHaptics.events.isEmpty())

        // CAMERA_NAVIGATION: single tap does nothing
        coordinator.startCameraNavigationSession()
        assertFalse(
            coordinator.handleSingleTap(
                isCameraSessionOpen = isCameraSessionOpen,
                isProtectedAnnouncementActive = false
            )
        )
        assertFalse(ocrManager.hasPendingManualScan)
        assertTrue(fakeHaptics.events.isEmpty())

        // OCR_READING: initially armed for automatic first scan; complete first scan to enter WAITING_FOR_TAP
        coordinator.switchToOcrReading()
        assertTrue(ocrManager.hasPendingManualScan) // automatic initial scan armed
        ocrManager.handleRecognizedResult(
            OcrResult("FIRST", emptyList(), 95f, 10L, containsEnglish = true)
        )
        // Clear pending initial flag as frame consumption would, or simulate full frame flow
        fakeHaptics.events.clear()
        // Note: simulate complete state transition to WAITING_FOR_TAP via frame consumption:
        coordinator.stopOcrAndReturnToMainMenu()

        coordinator.startOcrReadingSession()
        assertTrue(ocrManager.hasPendingManualScan)
        // Complete first scan via real frame delivery
        val initialFrame = object : ImageProxy {
            override fun close() {}
            override fun getCropRect() = android.graphics.Rect()
            override fun setCropRect(rect: android.graphics.Rect?) {}
            override fun getFormat() = 35
            override fun getHeight() = 720
            override fun getWidth() = 1280
            override fun getPlanes() = emptyArray<ImageProxy.PlaneProxy>()
            override fun getImageInfo() = object : androidx.camera.core.ImageInfo {
                override fun getTagBundle() = androidx.camera.core.impl.TagBundle.emptyBundle()
                override fun getTimestamp() = 1L
                override fun getRotationDegrees() = 0
                override fun getSensorToBufferTransformMatrix() = android.graphics.Matrix()
                override fun populateExifData(exifBuilder: androidx.camera.core.impl.utils.ExifData.Builder) {}
            }
            @androidx.camera.core.ExperimentalGetImage override fun getImage() = null
        }
        frameManager.analyze(initialFrame)
        assertTrue(ocrManager.isWaitingForTap)

        fakeHaptics.events.clear()
        assertTrue(
            coordinator.handleSingleTap(
                isCameraSessionOpen = isCameraSessionOpen,
                isProtectedAnnouncementActive = false
            )
        )
        assertTrue(ocrManager.hasPendingManualScan)
        assertTrue(fakeHaptics.events.contains("listening_start"))

        // Exiting OCR cancels pending manual scan
        coordinator.stopOcrAndReturnToMainMenu()
        assertFalse(ocrManager.hasPendingManualScan)
    }
}
