package com.navai.app.camera

import com.navai.app.detector.AlertPriority
import com.navai.app.language.AppLanguage
import com.navai.app.localization.NarrationLocalizer
import com.navai.app.speech.SceneSpeechCoordinator
import com.navai.app.system.HapticFeedbackController
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Top-level interaction modes for NavAI.
 *
 * Simplified mode transitions:
 * - MAIN_MENU: double tap -> CAMERA_NAVIGATION, triple tap -> voice, four taps -> OCR_READING
 * - CAMERA_NAVIGATION: double tap -> MAIN_MENU, triple tap -> voice, four taps -> OCR_READING
 * - OCR_READING: single tap -> fresh OCR scan, double tap -> MAIN_MENU, triple tap -> voice
 */
enum class AppInteractionMode {
    MAIN_MENU,
    CAMERA_NAVIGATION,
    OCR_READING
}

/**
 * Central state-machine controller managing NavAI's interaction mode transitions
 * and processing boundaries.
 */
class CameraModeController(
    initialMode: AppInteractionMode = AppInteractionMode.MAIN_MENU
) {
    private val _mode = MutableStateFlow(initialMode)
    val mode: StateFlow<AppInteractionMode> = _mode.asStateFlow()

    val currentMode: AppInteractionMode
        get() = _mode.value

    val isCameraSessionRequired: Boolean
        get() = _mode.value != AppInteractionMode.MAIN_MENU

    val isObjectDetectionActive: Boolean
        get() = _mode.value == AppInteractionMode.CAMERA_NAVIGATION

    val isOcrActive: Boolean
        get() = _mode.value == AppInteractionMode.OCR_READING

    /**
     * Computes the next mode on a double-tap without mutating state:
     * - MAIN_MENU -> CAMERA_NAVIGATION
     * - CAMERA_NAVIGATION -> MAIN_MENU
     * - OCR_READING -> MAIN_MENU
     */
    fun nextDoubleTapMode(from: AppInteractionMode = _mode.value): AppInteractionMode = when (from) {
        AppInteractionMode.MAIN_MENU -> AppInteractionMode.CAMERA_NAVIGATION
        AppInteractionMode.CAMERA_NAVIGATION -> AppInteractionMode.MAIN_MENU
        AppInteractionMode.OCR_READING -> AppInteractionMode.MAIN_MENU
    }

    /**
     * Advances mode according to the simplified double-tap rules.
     */
    @Synchronized
    fun advanceOnDoubleTap(): AppInteractionMode {
        val next = nextDoubleTapMode(_mode.value)
        _mode.value = next
        return next
    }

    @Synchronized
    fun enterCameraNavigation(): AppInteractionMode {
        _mode.value = AppInteractionMode.CAMERA_NAVIGATION
        return AppInteractionMode.CAMERA_NAVIGATION
    }

    @Synchronized
    fun enterOcrReading(): AppInteractionMode {
        _mode.value = AppInteractionMode.OCR_READING
        return AppInteractionMode.OCR_READING
    }

    /**
     * Exits both OCR Reading and Camera Navigation back to MAIN_MENU.
     */
    @Synchronized
    fun returnToMainMenu(): AppInteractionMode {
        _mode.value = AppInteractionMode.MAIN_MENU
        return AppInteractionMode.MAIN_MENU
    }
}

/**
 * Coordinates mode transitions, camera processing boundaries, haptics, and speech announcements
 * across MAIN_MENU, CAMERA_NAVIGATION, and OCR_READING while reusing a single CameraX session.
 */
class CameraModeSessionCoordinator(
    val modeController: CameraModeController,
    private val cameraFrameManager: CameraFrameManager,
    private val hapticController: HapticFeedbackController,
    private val speechQueueManager: SceneSpeechCoordinator,
    private val languageProvider: () -> AppLanguage,
    private val isSpeechMutedProvider: () -> Boolean,
    private val onStartObjectNavigation: () -> Unit,
    private val onStopObjectNavigation: () -> Unit,
    private val onStartOcrReading: () -> Unit,
    private val onStopOcrReading: () -> Unit,
    private val onRequestManualOcrScan: () -> Boolean = { false },
    private val onModeTransitioned: (
        newMode: AppInteractionMode,
        keepCameraSessionActive: Boolean,
        statusMessage: String,
        subtitleMessage: String
    ) -> Unit
) {
    /**
     * Handles single-tap gesture:
     * - Only active in [AppInteractionMode.OCR_READING] when camera session is open.
     * - Performs no action in [AppInteractionMode.MAIN_MENU] or [AppInteractionMode.CAMERA_NAVIGATION].
     */
    fun handleSingleTap(
        isCameraSessionOpen: Boolean,
        isProtectedAnnouncementActive: Boolean
    ): Boolean {
        if (modeController.currentMode != AppInteractionMode.OCR_READING) {
            return false
        }
        if (!isCameraSessionOpen || isProtectedAnnouncementActive || speechQueueManager.isProtectedSpeech()) {
            return false
        }
        val accepted = onRequestManualOcrScan()
        if (accepted) {
            hapticController.vibrateListeningStart()
        }
        return accepted
    }

    /**
     * Handles double-tap transitions:
     * - MAIN_MENU -> CAMERA_NAVIGATION
     * - CAMERA_NAVIGATION -> MAIN_MENU
     * - OCR_READING -> MAIN_MENU
     */
    fun handleDoubleTap(
        isCameraSessionOpen: Boolean,
        isProtectedAnnouncementActive: Boolean,
        onEnterCameraNavigationFromMenu: () -> Unit
    ) {
        when (modeController.currentMode) {
            AppInteractionMode.MAIN_MENU -> {
                if (isProtectedAnnouncementActive || speechQueueManager.isProtectedSpeech()) {
                    return
                }
                onEnterCameraNavigationFromMenu()
            }
            AppInteractionMode.CAMERA_NAVIGATION -> {
                if (isProtectedAnnouncementActive || speechQueueManager.isProtectedSpeech()) {
                    return
                }
                stopCameraNavigationAndReturnHome()
            }
            AppInteractionMode.OCR_READING -> {
                stopOcrAndReturnToMainMenu()
            }
        }
    }

    /**
     * Handles four-tap transitions:
     * - MAIN_MENU -> OCR_READING (opens camera directly in OCR mode)
     * - CAMERA_NAVIGATION -> OCR_READING (switches active camera session to OCR mode)
     * - OCR_READING -> no-op (already active)
     */
    fun handleFourTap(
        isCameraSessionOpen: Boolean,
        isProtectedAnnouncementActive: Boolean,
        onEnterOcrFromMenu: () -> Unit
    ) {
        if (isProtectedAnnouncementActive || speechQueueManager.isProtectedSpeech()) {
            return
        }
        when (modeController.currentMode) {
            AppInteractionMode.MAIN_MENU -> {
                onEnterOcrFromMenu()
            }
            AppInteractionMode.CAMERA_NAVIGATION -> {
                if (isCameraSessionOpen) {
                    switchToOcrReading()
                }
            }
            AppInteractionMode.OCR_READING -> Unit
        }
    }

    /**
     * Activates CAMERA_NAVIGATION mode on an open camera session.
     */
    fun startCameraNavigationSession() {
        val lang = languageProvider()
        val msg = NarrationLocalizer.cameraStarted(lang)
        val status = if (lang == AppLanguage.ODIA) "ଅଫଲାଇନ୍ ଏଆଇ ପ୍ରସ୍ତୁତ" else "Offline AI Ready"

        modeController.enterCameraNavigation()
        cameraFrameManager.setProcessingMode(FrameProcessingMode.OBJECT_DETECTION)
        cameraFrameManager.resume()

        onModeTransitioned(AppInteractionMode.CAMERA_NAVIGATION, true, status, msg)
        speechQueueManager.speakAssistantResponse(
            response = msg,
            isMuted = isSpeechMutedProvider(),
            priority = AlertPriority.LOW
        ) {}
        onStartObjectNavigation()
    }

    /**
     * Activates OCR_READING directly on an open camera session (e.g. via four taps from Main Menu).
     * Announces OCR activation, vibrates, and immediately starts OCR processing (which performs
     * the automatic first scan).
     */
    fun startOcrReadingSession() {
        onStopObjectNavigation()

        modeController.enterOcrReading()
        cameraFrameManager.setProcessingMode(FrameProcessingMode.OCR)
        cameraFrameManager.resume()

        hapticController.vibrateOcrEnabled()

        val lang = languageProvider()
        val msg = NarrationLocalizer.ocrModeEnabled(lang)
        val status = if (lang == AppLanguage.ODIA) "ଟେକ୍ସଟ୍ ପଢ଼ିବା ମୋଡ୍" else "Text Reading Mode"

        onModeTransitioned(AppInteractionMode.OCR_READING, true, status, msg)
        speechQueueManager.speakAssistantResponse(
            response = msg,
            isMuted = isSpeechMutedProvider(),
            priority = AlertPriority.HIGH
        ) {}
        onStartOcrReading()
    }

    /**
     * Transitions CAMERA_NAVIGATION -> OCR_READING while reusing the active CameraX session.
     * Stops object detection narration without closing the CameraX session, plays 2 short vibrations,
     * speaks OCR-enabled announcement, and starts OCR frame processing.
     */
    fun switchToOcrReading() {
        if (modeController.currentMode != AppInteractionMode.CAMERA_NAVIGATION) return

        // Stop object detection narration without closing the CameraX session
        onStopObjectNavigation()

        val nextMode = modeController.enterOcrReading()
        cameraFrameManager.setProcessingMode(FrameProcessingMode.OCR)
        cameraFrameManager.resume()

        hapticController.vibrateOcrEnabled()

        val lang = languageProvider()
        val msg = NarrationLocalizer.ocrModeEnabled(lang)
        val status = if (lang == AppLanguage.ODIA) "ଟେକ୍ସଟ୍ ପଢ଼ିବା ମୋଡ୍" else "Text Reading Mode"

        onModeTransitioned(nextMode, true, status, msg)
        speechQueueManager.speakAssistantResponse(
            response = msg,
            isMuted = isSpeechMutedProvider(),
            priority = AlertPriority.HIGH
        ) {}
        onStartOcrReading()
    }

    /**
     * Transitions OCR_READING -> MAIN_MENU.
     * Closes BOTH OCR Reading and Camera Navigation, plays 1 longer vibration,
     * and announces returning to Main Menu in the selected language.
     */
    fun stopOcrAndReturnToMainMenu() {
        if (modeController.currentMode != AppInteractionMode.OCR_READING) return

        onStopOcrReading()
        onStopObjectNavigation()
        cameraFrameManager.setProcessingMode(FrameProcessingMode.IDLE)
        cameraFrameManager.pause()
        cameraFrameManager.clear()

        val nextMode = modeController.advanceOnDoubleTap() // OCR_READING -> MAIN_MENU

        hapticController.vibrateOcrDisabled()

        val lang = languageProvider()
        val msg = NarrationLocalizer.ocrModeDisabled(lang)

        onModeTransitioned(nextMode, false, "Ready", msg)
        speechQueueManager.speakAssistantResponse(
            response = msg,
            isMuted = isSpeechMutedProvider(),
            priority = AlertPriority.HIGH
        ) {}
    }

    /**
     * Exits CAMERA_NAVIGATION (or delegates OCR exit if in OCR_READING) back to MAIN_MENU.
     */
    fun stopCameraNavigationAndReturnHome(customMessage: String? = null) {
        if (modeController.currentMode == AppInteractionMode.OCR_READING) {
            stopOcrAndReturnToMainMenu()
            return
        }

        onStopOcrReading()
        onStopObjectNavigation()
        cameraFrameManager.setProcessingMode(FrameProcessingMode.IDLE)
        cameraFrameManager.pause()
        cameraFrameManager.clear()

        modeController.returnToMainMenu()
        hapticController.vibrateQuickInfo()

        val lang = languageProvider()
        val msg = customMessage ?: NarrationLocalizer.cameraStopped(lang)

        onModeTransitioned(AppInteractionMode.MAIN_MENU, false, "Ready", msg)
        speechQueueManager.speakAssistantResponse(
            response = msg,
            isMuted = isSpeechMutedProvider(),
            priority = AlertPriority.NORMAL
        ) {}
    }
}
