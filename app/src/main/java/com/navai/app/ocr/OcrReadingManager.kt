package com.navai.app.ocr

import android.content.Context
import androidx.camera.core.ImageProxy
import com.navai.app.camera.CameraFrameManager
import com.navai.app.camera.FrameProcessingMode
import com.navai.app.detector.AlertPriority
import com.navai.app.language.AppLanguage
import com.navai.app.localization.NarrationLocalizer
import com.navai.app.speech.SceneSpeechCoordinator
import com.navai.app.speech.SpokenAnnouncement
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicLong

/**
 * Explicit lifecycle states for the tap-to-scan OCR workflow:
 * INACTIVE -> INITIALIZING -> AWAITING_SCAN_FRAME -> RECOGNIZING -> ANNOUNCING -> WAITING_FOR_TAP
 * and repeating AWAITING_SCAN_FRAME -> RECOGNIZING -> ANNOUNCING -> WAITING_FOR_TAP per single tap.
 */
enum class OcrWorkflowState {
    INACTIVE,
    INITIALIZING,
    AWAITING_SCAN_FRAME,
    RECOGNIZING,
    ANNOUNCING,
    WAITING_FOR_TAP
}

/**
 * Abstraction for scheduling and cancelling a delayed manual OCR capture,
 * allowing deterministic unit testing without wall-clock sleeps.
 */
fun interface OcrDelayScheduler {
    interface Handle {
        fun cancel()
    }

    fun schedule(scope: CoroutineScope, delayMs: Long, action: () -> Unit): Handle
}

private object CoroutineOcrDelayScheduler : OcrDelayScheduler {
    override fun schedule(
        scope: CoroutineScope,
        delayMs: Long,
        action: () -> Unit
    ): OcrDelayScheduler.Handle {
        val job = scope.launch {
            delay(delayMs)
            action()
        }
        return object : OcrDelayScheduler.Handle {
            override fun cancel() {
                job.cancel()
            }
        }
    }
}

/**
 * Coordinates ML Kit text recognition over CameraX [ImageProxy] frames using an explicit
 * initial-scan-then-tap-to-scan workflow:
 *
 * 1. OCR activated -> immediately arms the first available fresh CameraX frame once ML Kit
 *    and the activation announcement are ready.
 * 2. ML Kit extracts text -> speaks recognized English text (or a short localized message if
 *    no readable text is detected).
 * 3. After announcement finishes -> enters [OcrWorkflowState.WAITING_FOR_TAP], ignoring all
 *    background frames until the user single-taps.
 * 4. Each confirmed single tap requests one fresh frame, runs one ML Kit recognition task,
 *    speaks the result (even if identical to the previous scan), and returns to waiting.
 */
class OcrReadingManager @JvmOverloads constructor(
    private val cameraFrameManager: CameraFrameManager,
    private val ocrEngine: OcrEngine,
    private val speechQueueManager: SceneSpeechCoordinator,
    private val isSpeechMutedProvider: () -> Boolean,
    private val onStatusChanged: (String) -> Unit,
    private val onTextRecognized: (OcrResult) -> Unit = {},
    private val languageProvider: () -> AppLanguage = { AppLanguage.DEFAULT },
    private val diagnosticContext: Context? = null,
    private val minScanIntervalMs: Long = DEFAULT_MIN_SCAN_INTERVAL_MS,
    private val manualScanDelayMs: Long = DEFAULT_MANUAL_SCAN_DELAY_MS,
    private val delayScheduler: OcrDelayScheduler = CoroutineOcrDelayScheduler,
    private val workerDispatcher: CoroutineDispatcher = Dispatchers.Default,
    private val mainDispatcher: CoroutineDispatcher = Dispatchers.Main
) {
    companion object {
        const val DEFAULT_MIN_SCAN_INTERVAL_MS = 0L
        const val DEFAULT_MANUAL_SCAN_DELAY_MS = 0L
    }

    @Volatile
    var isReadingRunning: Boolean = false
        private set

    @Volatile
    var isVoiceInputActive: Boolean = false
        private set

    @Volatile
    var workflowState: OcrWorkflowState = OcrWorkflowState.INACTIVE
        private set

    private val isRecognizing = AtomicBoolean(false)
    private val sessionGeneration = AtomicLong(0L)
    private val lastScanCompletedAtMs = AtomicLong(0L)

    private val stateLock = Any()
    private var manualDelayPending: Boolean = false
    private var pendingScanCapture: Boolean = false
    private var pendingManualHandle: OcrDelayScheduler.Handle? = null
    private var manualRequestSequence: Long = 0L
    private var scanEpoch: Long = 0L

    private var initJob: Job? = null
    @Volatile
    private var activeScope: CoroutineScope? = null

    val hasPendingManualScan: Boolean
        get() = synchronized(stateLock) { manualDelayPending || pendingScanCapture }

    val isWaitingForTap: Boolean
        get() = workflowState == OcrWorkflowState.WAITING_FOR_TAP

    /**
     * Starts OCR mode on the active CameraX session and immediately arms the initial fresh-frame scan.
     */
    fun startReading(
        scope: CoroutineScope
    ) {
        val currentSession: Long
        synchronized(stateLock) {
            if (isReadingRunning) return
            currentSession = sessionGeneration.incrementAndGet()
            activeScope = scope
            isReadingRunning = true
            isVoiceInputActive = false
            isRecognizing.set(false)
            lastScanCompletedAtMs.set(0L)
            cancelPendingScanLocked(reason = null)
            pendingScanCapture = true
            workflowState = OcrWorkflowState.INITIALIZING
            scanEpoch++
        }

        cameraFrameManager.setOcrImageProxyConsumer(::onImageProxyReceived)
        cameraFrameManager.setProcessingMode(FrameProcessingMode.OCR)
        cameraFrameManager.resume()

        initJob = scope.launch(workerDispatcher) {
            val initialized = ocrEngine.initialize()

            var shouldNotifyReady = false
            var shouldNotifyUnavailable = false
            synchronized(stateLock) {
                if (isReadingRunning && sessionGeneration.get() == currentSession) {
                    if (initialized) {
                        if (workflowState == OcrWorkflowState.INITIALIZING) {
                            workflowState = OcrWorkflowState.AWAITING_SCAN_FRAME
                        }
                        shouldNotifyReady = true
                    } else {
                        isReadingRunning = false
                        workflowState = OcrWorkflowState.INACTIVE
                        pendingScanCapture = false
                        shouldNotifyUnavailable = true
                    }
                }
            }

            if (shouldNotifyUnavailable) {
                cameraFrameManager.setOcrImageProxyConsumer(null)
                withContext(mainDispatcher) {
                    onStatusChanged(unavailableStatusMessage(languageProvider()))
                }
                return@launch
            }

            if (shouldNotifyReady) {
                withContext(mainDispatcher) {
                    if (isReadingRunning && sessionGeneration.get() == currentSession) {
                        onStatusChanged(scanningStatusMessage(languageProvider()))
                    }
                }
            }
        }
    }

    /**
     * Requests a single fresh OCR scan when OCR_READING mode is in [OcrWorkflowState.WAITING_FOR_TAP].
     * Ignores taps during an active scan or announcement so rapid repeated taps cannot cause
     * overlapping recognition or speech.
     */
    fun requestManualScan(): Boolean {
        val scope: CoroutineScope
        val currentSession: Long
        val requestSeq: Long
        val immediateCapture: Boolean

        synchronized(stateLock) {
            if (!isReadingRunning || isVoiceInputActive) {
                return false
            }
            if (workflowState != OcrWorkflowState.WAITING_FOR_TAP) {
                return false
            }
            if (pendingScanCapture || manualDelayPending || isRecognizing.get()) {
                return false
            }
            if (speechQueueManager.isSpeaking() || speechQueueManager.isProtectedSpeech()) {
                return false
            }
            scope = activeScope ?: return false
            currentSession = sessionGeneration.get()

            pendingManualHandle?.cancel()
            pendingManualHandle = null

            requestSeq = ++manualRequestSequence
            scanEpoch++
            immediateCapture = manualScanDelayMs <= 0L
            if (immediateCapture) {
                manualDelayPending = false
                pendingScanCapture = true
                workflowState = OcrWorkflowState.AWAITING_SCAN_FRAME
            } else {
                manualDelayPending = true
                pendingScanCapture = false
            }
        }

        OcrDiagnosticLogger.logManualScanRequested(diagnosticContext, requestSeq, manualScanDelayMs)

        if (immediateCapture) {
            OcrDiagnosticLogger.logManualScanArmed(diagnosticContext, requestSeq)
            onStatusChanged(scanningStatusMessage(languageProvider()))
            return true
        }

        val handle = delayScheduler.schedule(scope, manualScanDelayMs) {
            var armed = false
            synchronized(stateLock) {
                if (isReadingRunning &&
                    !isVoiceInputActive &&
                    sessionGeneration.get() == currentSession &&
                    manualRequestSequence == requestSeq
                ) {
                    manualDelayPending = false
                    pendingScanCapture = true
                    workflowState = OcrWorkflowState.AWAITING_SCAN_FRAME
                    pendingManualHandle = null
                    armed = true
                }
            }
            if (armed) {
                OcrDiagnosticLogger.logManualScanArmed(diagnosticContext, requestSeq)
                onStatusChanged(scanningStatusMessage(languageProvider()))
            }
        }

        synchronized(stateLock) {
            if (isReadingRunning &&
                !isVoiceInputActive &&
                sessionGeneration.get() == currentSession &&
                manualRequestSequence == requestSeq &&
                manualDelayPending
            ) {
                pendingManualHandle = handle
            } else if (manualRequestSequence != requestSeq || !isReadingRunning || isVoiceInputActive) {
                handle.cancel()
            }
        }

        return true
    }

    /**
     * Receives a CameraX [ImageProxy] directly in OCR mode.
     * Guarantees [imageProxy] is closed exactly once whether skipped, processed, or failed.
     */
    internal fun onImageProxyReceived(imageProxy: ImageProxy) {
        val (width, height, rotationDegrees) = readFrameMetadataSafely(imageProxy)

        if (!isReadingRunning || isVoiceInputActive || !ocrEngine.isInitialized) {
            OcrDiagnosticLogger.logFrameReceived(
                context = diagnosticContext,
                width = width,
                height = height,
                rotationDegrees = rotationDegrees,
                accepted = false,
                skipReason = "inactive_or_uninitialized"
            )
            closeSafely(imageProxy)
            return
        }

        val sessionId: Long
        val captureEpoch: Long

        synchronized(stateLock) {
            if (!isReadingRunning || isVoiceInputActive) {
                OcrDiagnosticLogger.logFrameReceived(
                    context = diagnosticContext,
                    width = width,
                    height = height,
                    rotationDegrees = rotationDegrees,
                    accepted = false,
                    skipReason = "inactive"
                )
                closeSafely(imageProxy)
                return
            }

            if (isRecognizing.get()) {
                OcrDiagnosticLogger.logFrameReceived(
                    context = diagnosticContext,
                    width = width,
                    height = height,
                    rotationDegrees = rotationDegrees,
                    accepted = false,
                    skipReason = "single_flight_busy"
                )
                closeSafely(imageProxy)
                return
            }

            if (manualDelayPending) {
                OcrDiagnosticLogger.logFrameReceived(
                    context = diagnosticContext,
                    width = width,
                    height = height,
                    rotationDegrees = rotationDegrees,
                    accepted = false,
                    skipReason = "manual_delay_pending"
                )
                closeSafely(imageProxy)
                return
            }

            if (!pendingScanCapture) {
                OcrDiagnosticLogger.logFrameReceived(
                    context = diagnosticContext,
                    width = width,
                    height = height,
                    rotationDegrees = rotationDegrees,
                    accepted = false,
                    skipReason = "waiting_for_tap"
                )
                closeSafely(imageProxy)
                return
            }

            if (speechQueueManager.isSpeaking() || speechQueueManager.isProtectedSpeech()) {
                // Keep pendingScanCapture armed so the first fresh frame right after activation
                // speech completes is immediately captured.
                OcrDiagnosticLogger.logFrameReceived(
                    context = diagnosticContext,
                    width = width,
                    height = height,
                    rotationDegrees = rotationDegrees,
                    accepted = false,
                    skipReason = "speech_active"
                )
                closeSafely(imageProxy)
                return
            }

            val nowMs = System.currentTimeMillis()
            if (minScanIntervalMs > 0L && (nowMs - lastScanCompletedAtMs.get()) < minScanIntervalMs) {
                OcrDiagnosticLogger.logFrameReceived(
                    context = diagnosticContext,
                    width = width,
                    height = height,
                    rotationDegrees = rotationDegrees,
                    accepted = false,
                    skipReason = "pacing_interval"
                )
                closeSafely(imageProxy)
                return
            }

            if (!isRecognizing.compareAndSet(false, true)) {
                OcrDiagnosticLogger.logFrameReceived(
                    context = diagnosticContext,
                    width = width,
                    height = height,
                    rotationDegrees = rotationDegrees,
                    accepted = false,
                    skipReason = "single_flight_busy"
                )
                closeSafely(imageProxy)
                return
            }

            pendingScanCapture = false
            workflowState = OcrWorkflowState.RECOGNIZING
            sessionId = sessionGeneration.get()
            captureEpoch = scanEpoch
        }

        OcrDiagnosticLogger.logFrameReceived(
            context = diagnosticContext,
            width = width,
            height = height,
            rotationDegrees = rotationDegrees,
            accepted = true
        )

        ocrEngine.recognize(
            imageProxy = imageProxy,
            onResult = { result ->
                lastScanCompletedAtMs.set(System.currentTimeMillis())
                isRecognizing.set(false)

                val shouldDispatch = synchronized(stateLock) {
                    isReadingRunning &&
                        !isVoiceInputActive &&
                        sessionGeneration.get() == sessionId &&
                        scanEpoch == captureEpoch
                }
                if (!shouldDispatch) {
                    return@recognize
                }

                OcrDiagnosticLogger.logRecognitionOutcome(diagnosticContext, result, error = null)
                dispatchResultToMain(sessionId, captureEpoch, result)
            },
            onFailure = { error ->
                lastScanCompletedAtMs.set(System.currentTimeMillis())
                isRecognizing.set(false)
                OcrDiagnosticLogger.logRecognitionOutcome(diagnosticContext, result = null, error = error)

                val shouldDispatch = synchronized(stateLock) {
                    isReadingRunning &&
                        !isVoiceInputActive &&
                        sessionGeneration.get() == sessionId &&
                        scanEpoch == captureEpoch
                }
                if (!shouldDispatch) {
                    return@recognize
                }

                dispatchResultToMain(sessionId, captureEpoch, OcrResult.empty())
            }
        )
    }

    private fun dispatchResultToMain(
        sessionId: Long,
        captureEpoch: Long,
        result: OcrResult
    ) {
        val scope = activeScope
        if (scope == null) {
            val stillValid = synchronized(stateLock) {
                isReadingRunning &&
                    !isVoiceInputActive &&
                    sessionGeneration.get() == sessionId &&
                    scanEpoch == captureEpoch
            }
            if (stillValid) {
                handleRecognizedResult(result, sessionId, captureEpoch)
            }
            return
        }
        scope.launch(mainDispatcher) {
            val stillValid = synchronized(stateLock) {
                isReadingRunning &&
                    !isVoiceInputActive &&
                    sessionGeneration.get() == sessionId &&
                    scanEpoch == captureEpoch
            }
            if (!stillValid) {
                return@launch
            }
            handleRecognizedResult(result, sessionId, captureEpoch)
        }
    }

    /**
     * Evaluates a recognized [OcrResult], announces either meaningful English text or a short
     * localized no-text prompt, and transitions to [OcrWorkflowState.WAITING_FOR_TAP] once finished.
     */
    fun handleRecognizedResult(
        result: OcrResult,
        sessionId: Long = sessionGeneration.get(),
        captureEpoch: Long = synchronized(stateLock) { scanEpoch }
    ) {
        val canProceed = synchronized(stateLock) {
            isReadingRunning &&
                !isVoiceInputActive &&
                sessionGeneration.get() == sessionId &&
                scanEpoch == captureEpoch
        }
        if (!canProceed) return

        val normalized = OcrTextStabilizer.normalizeText(result.fullText)
        val hasMeaningfulText = OcrTextStabilizer.isMeaningfulText(normalized)
        val lang = languageProvider()

        synchronized(stateLock) {
            if (!isReadingRunning ||
                isVoiceInputActive ||
                sessionGeneration.get() != sessionId ||
                scanEpoch != captureEpoch
            ) {
                return
            }
            workflowState = OcrWorkflowState.ANNOUNCING
        }

        if (hasMeaningfulText) {
            OcrDiagnosticLogger.logStabilityDecision(
                diagnosticContext,
                StabilizerDecision(shouldSpeak = true, normalizedText = normalized),
                isManualScan = true
            )
            val confirmedResult = result.copy(fullText = normalized)
            onTextRecognized(confirmedResult)
            onStatusChanged(readingStatusMessage(lang))

            speechQueueManager.speakOcrAnnouncement(
                announcement = SpokenAnnouncement.single(normalized, AppLanguage.ENGLISH),
                isMuted = isSpeechMutedProvider(),
                utteranceId = "ocr_${System.currentTimeMillis()}",
                priority = AlertPriority.NORMAL
            ) {
                enterWaitingForTapIfSessionActive(sessionId, captureEpoch)
            }
        } else {
            OcrDiagnosticLogger.logStabilityDecision(
                diagnosticContext,
                StabilizerDecision(
                    shouldSpeak = false,
                    normalizedText = "",
                    rejectReason = FilterRejectReason.EMPTY_OR_NOISE
                ),
                isManualScan = true
            )
            val noTextMsg = NarrationLocalizer.ocrNoReadableTextMessage(lang)
            onStatusChanged(waitingStatusMessage(lang))

            speechQueueManager.speakOcrAnnouncement(
                announcement = SpokenAnnouncement.single(noTextMsg, lang),
                isMuted = isSpeechMutedProvider(),
                utteranceId = "ocr_empty_${System.currentTimeMillis()}",
                priority = AlertPriority.NORMAL
            ) {
                enterWaitingForTapIfSessionActive(sessionId, captureEpoch)
            }
        }
    }

    private fun enterWaitingForTapIfSessionActive(sessionId: Long, captureEpoch: Long) {
        val transitioned = synchronized(stateLock) {
            if (isReadingRunning &&
                !isVoiceInputActive &&
                sessionGeneration.get() == sessionId &&
                scanEpoch == captureEpoch
            ) {
                workflowState = OcrWorkflowState.WAITING_FOR_TAP
                true
            } else {
                false
            }
        }
        if (transitioned) {
            onStatusChanged(waitingStatusMessage(languageProvider()))
        }
    }

    fun pauseForVoiceInput() {
        synchronized(stateLock) {
            isVoiceInputActive = true
            scanEpoch++
            cancelPendingScanLocked(reason = "voice_input_started")
            if (isReadingRunning) {
                workflowState = OcrWorkflowState.WAITING_FOR_TAP
            }
        }
        cameraFrameManager.clear()
        cameraFrameManager.pause()
        speechQueueManager.stop()
    }

    fun resumeAfterVoiceInput() {
        val resumed = synchronized(stateLock) {
            if (!isReadingRunning) return
            isVoiceInputActive = false
            if (workflowState != OcrWorkflowState.AWAITING_SCAN_FRAME) {
                workflowState = OcrWorkflowState.WAITING_FOR_TAP
            }
            true
        }
        if (resumed) {
            cameraFrameManager.setOcrImageProxyConsumer(::onImageProxyReceived)
            cameraFrameManager.setProcessingMode(FrameProcessingMode.OCR)
            cameraFrameManager.resume()
            onStatusChanged(waitingStatusMessage(languageProvider()))
        }
    }

    /**
     * Stops OCR scanning, cancels any pending scans, clears state, detaches frame consumer,
     * stops OCR speech, and closes the ML Kit recognizer cleanly.
     */
    fun stopReading() {
        synchronized(stateLock) {
            sessionGeneration.incrementAndGet()
            isReadingRunning = false
            isVoiceInputActive = false
            isRecognizing.set(false)
            lastScanCompletedAtMs.set(0L)
            scanEpoch++
            cancelPendingScanLocked(reason = "ocr_stopped")
            workflowState = OcrWorkflowState.INACTIVE
        }

        cameraFrameManager.setOcrImageProxyConsumer(null)
        cameraFrameManager.pause()
        cameraFrameManager.clear()
        speechQueueManager.stop()

        initJob?.cancel()
        initJob = null
        activeScope = null
        ocrEngine.close()
    }

    private fun cancelPendingScanLocked(reason: String?) {
        val hadPending = manualDelayPending || pendingScanCapture || pendingManualHandle != null
        pendingManualHandle?.cancel()
        pendingManualHandle = null
        manualDelayPending = false
        pendingScanCapture = false
        manualRequestSequence++
        if (hadPending && reason != null) {
            OcrDiagnosticLogger.logManualScanCancelled(diagnosticContext, reason)
        }
    }

    private fun readFrameMetadataSafely(imageProxy: ImageProxy): Triple<Int, Int, Int> {
        return try {
            Triple(imageProxy.width, imageProxy.height, imageProxy.imageInfo.rotationDegrees)
        } catch (_: Throwable) {
            Triple(0, 0, 0)
        }
    }

    private fun closeSafely(imageProxy: ImageProxy) {
        try {
            imageProxy.close()
        } catch (_: Throwable) {
            // Ignore close failure
        }
    }

    private fun scanningStatusMessage(language: AppLanguage): String = when (language) {
        AppLanguage.ODIA -> "ଲେଖା ସ୍କାନ୍ ହେଉଛି..."
        AppLanguage.ENGLISH -> "Scanning Text..."
    }

    private fun waitingStatusMessage(language: AppLanguage): String = when (language) {
        AppLanguage.ODIA -> "ସ୍କାନ୍ ପାଇଁ ଥରେ ଟ୍ୟାପ୍ କରନ୍ତୁ"
        AppLanguage.ENGLISH -> "Tap Once to Scan Next"
    }

    private fun readingStatusMessage(language: AppLanguage): String = when (language) {
        AppLanguage.ODIA -> "ଟେକ୍ସଟ୍ ପଢ଼ୁଛି..."
        AppLanguage.ENGLISH -> "Reading Text..."
    }

    private fun unavailableStatusMessage(language: AppLanguage): String = when (language) {
        AppLanguage.ODIA -> "ଟେକ୍ସଟ୍ ପଢ଼ିବା ଉପଲବ୍ଧ ନାହିଁ"
        AppLanguage.ENGLISH -> "OCR Unavailable"
    }
}
