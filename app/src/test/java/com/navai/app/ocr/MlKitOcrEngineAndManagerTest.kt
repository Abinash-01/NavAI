package com.navai.app.ocr

import android.content.Context
import android.content.ContextWrapper
import android.graphics.Matrix
import android.graphics.Rect
import android.media.Image
import androidx.camera.core.ImageInfo
import androidx.camera.core.ImageProxy
import androidx.camera.core.impl.TagBundle
import androidx.camera.core.impl.utils.ExifData
import com.navai.app.camera.CameraFrameManager
import com.navai.app.camera.FrameProcessingMode
import com.navai.app.detector.AlertPriority
import com.navai.app.language.AppLanguage
import com.navai.app.speech.SceneSpeechCoordinator
import com.navai.app.speech.SpokenAnnouncement
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class MlKitOcrEngineAndManagerTest {

    private class DummyContext : ContextWrapper(null) {
        override fun getApplicationContext(): Context = this
    }

    private class TrackingImageProxy(
        private val frameWidth: Int = 1280,
        private val frameHeight: Int = 720,
        private val rotation: Int = 90
    ) : ImageProxy {
        var closeCount: Int = 0
            private set

        private fun checkNotClosed() {
            if (closeCount > 0) {
                throw IllegalStateException("Accessed ImageProxy after it was closed!")
            }
        }

        private val fakeInfo = object : ImageInfo {
            override fun getTagBundle(): TagBundle = TagBundle.emptyBundle()
            override fun getTimestamp(): Long = 1000L
            override fun getRotationDegrees(): Int {
                checkNotClosed()
                return rotation
            }
            override fun getSensorToBufferTransformMatrix(): Matrix = Matrix()
            override fun populateExifData(exifBuilder: ExifData.Builder) {}
        }

        override fun close() {
            closeCount++
        }

        override fun getCropRect(): Rect = Rect(0, 0, frameWidth, frameHeight)
        override fun setCropRect(rect: Rect?) {}
        override fun getFormat(): Int = 35
        override fun getHeight(): Int {
            checkNotClosed()
            return frameHeight
        }
        override fun getWidth(): Int {
            checkNotClosed()
            return frameWidth
        }
        override fun getPlanes(): Array<ImageProxy.PlaneProxy> = emptyArray()
        override fun getImageInfo(): ImageInfo {
            checkNotClosed()
            return fakeInfo
        }
        @androidx.camera.core.ExperimentalGetImage
        override fun getImage(): Image? {
            checkNotClosed()
            return null
        }
    }

    private class FakeMlKitGateway(
        private val autoComplete: Boolean = true,
        private val throwSynchronously: Boolean = false
    ) : MlKitRecognizerGateway {
        var processCallCount = 0
        var lastRotationDegrees: Int? = null
        var closedCount = 0
        var resultToDeliver: ExtractedVisionText? = ExtractedVisionText("", emptyList(), 0f)
        var errorToDeliver: Exception? = null
        private var pendingCallback: ((ExtractedVisionText?, Exception?) -> Unit)? = null

        override fun process(
            mediaImage: Any,
            rotationDegrees: Int,
            onComplete: (ExtractedVisionText?, Exception?) -> Unit
        ) {
            processCallCount++
            lastRotationDegrees = rotationDegrees
            if (throwSynchronously) {
                throw IllegalStateException("Simulated synchronous ML Kit failure")
            }
            if (autoComplete) {
                onComplete(resultToDeliver, errorToDeliver)
            } else {
                pendingCallback = onComplete
            }
        }

        fun completePending(
            extracted: ExtractedVisionText? = resultToDeliver,
            error: Exception? = errorToDeliver
        ) {
            val cb = pendingCallback ?: error("No pending ML Kit task")
            pendingCallback = null
            cb(extracted, error)
        }

        override fun close() {
            closedCount++
        }
    }

    private class FakeSpeechCoordinator : SceneSpeechCoordinator {
        val spokenTexts = mutableListOf<String>()
        val spokenAnnouncements = mutableListOf<SpokenAnnouncement>()
        var speaking = false
        var protectedSpeech = false
        var activePriority: AlertPriority = AlertPriority.LOW
        var stopCalls = 0

        override val currentPriority: AlertPriority
            get() = if (speaking) activePriority else AlertPriority.LOW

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
                spokenTexts.add(description)
            }
            onFinished()
        }

        override fun speakSceneDescription(
            announcement: SpokenAnnouncement,
            isMuted: Boolean,
            utteranceId: String?,
            priority: AlertPriority,
            onFinished: () -> Unit
        ) {
            if (!isMuted) {
                spokenAnnouncements.add(announcement)
                spokenTexts.add(announcement.fullText)
            }
            onFinished()
        }

        override fun isSpeaking(): Boolean = speaking
        override fun isProtectedSpeech(): Boolean = protectedSpeech

        override fun stop() {
            stopCalls++
            speaking = false
        }
    }

    private class FakeOcrDelayScheduler : OcrDelayScheduler {
        data class ScheduledItem(
            val triggerAtMs: Long,
            val delayMs: Long,
            val action: () -> Unit,
            var cancelled: Boolean = false
        )

        var currentTimeMs: Long = 0L
        val scheduledItems = mutableListOf<ScheduledItem>()

        override fun schedule(
            scope: CoroutineScope,
            delayMs: Long,
            action: () -> Unit
        ): OcrDelayScheduler.Handle {
            val item = ScheduledItem(
                triggerAtMs = currentTimeMs + delayMs,
                delayMs = delayMs,
                action = action
            )
            scheduledItems.add(item)
            return object : OcrDelayScheduler.Handle {
                override fun cancel() {
                    item.cancelled = true
                }
            }
        }

        fun advanceTimeBy(deltaMs: Long) {
            currentTimeMs += deltaMs
            while (true) {
                val next = scheduledItems
                    .filter { !it.cancelled && it.triggerAtMs <= currentTimeMs }
                    .minByOrNull { it.triggerAtMs }
                    ?: break
                scheduledItems.remove(next)
                next.action()
            }
        }
    }

    companion object {
        private val testMediaImageExtractor: (ImageProxy) -> Any? = { proxy ->
            proxy.imageInfo // triggers checkNotClosed() if accessed after close
            Any()
        }

        private fun visionText(text: String): ExtractedVisionText = ExtractedVisionText(
            fullText = text,
            blocks = listOf(
                OcrBlock(
                    text = text,
                    lines = listOf(OcrLine(text, 95f, OcrBox(1, 2, 30, 40))),
                    confidence = 95f,
                    boundingBox = OcrBox(1, 2, 30, 40)
                )
            ),
            meanConfidence = 95f
        )
    }

    private val diagLogs = mutableListOf<String>()

    @Before
    fun setUp() {
        diagLogs.clear()
        OcrDiagnosticLogger.enabled = true
        OcrDiagnosticLogger.testSink = { line -> diagLogs.add(line) }
    }

    @After
    fun tearDown() {
        OcrDiagnosticLogger.testSink = null
    }

    @Test
    fun mlKitEngineReusesSingleGatewayAndClosesCleanly() {
        var factoryCalls = 0
        val fakeGateway = FakeMlKitGateway(autoComplete = true)
        val engine = MlKitOcrEngine(
            context = DummyContext(),
            gatewayFactory = {
                factoryCalls++
                fakeGateway
            },
            mediaImageExtractor = testMediaImageExtractor
        )

        assertTrue(engine.initialize())
        assertTrue(engine.initialize()) // Idempotent
        assertEquals(1, factoryCalls)
        assertTrue(engine.isInitialized)

        val proxy1 = TrackingImageProxy(1280, 720, 90)
        val proxy2 = TrackingImageProxy(1280, 720, 270)
        engine.recognize(proxy1, onResult = {}, onFailure = {})
        engine.recognize(proxy2, onResult = {}, onFailure = {})

        assertEquals(1, factoryCalls)
        assertEquals(2, fakeGateway.processCallCount)
        assertEquals(1, proxy1.closeCount)
        assertEquals(1, proxy2.closeCount)

        engine.close()
        assertFalse(engine.isInitialized)
        assertEquals(1, fakeGateway.closedCount)
    }

    @Test
    fun mlKitEngineDefersImageProxyCloseUntilAsyncTaskCompletesAndPreservesRotation() {
        val fakeGateway = FakeMlKitGateway(autoComplete = false)
        val engine = MlKitOcrEngine(
            context = DummyContext(),
            gatewayFactory = { fakeGateway },
            mediaImageExtractor = testMediaImageExtractor
        )
        assertTrue(engine.initialize())

        val proxy = TrackingImageProxy(frameWidth = 1920, frameHeight = 1080, rotation = 270)
        var capturedResult: OcrResult? = null
        var capturedError: Exception? = null

        engine.recognize(
            imageProxy = proxy,
            onResult = { capturedResult = it },
            onFailure = { capturedError = it }
        )

        // ImageProxy MUST remain open while ML Kit processes asynchronously
        assertEquals(1, fakeGateway.processCallCount)
        assertEquals(270, fakeGateway.lastRotationDegrees)
        assertEquals(0, proxy.closeCount)
        assertNull(capturedResult)
        assertNull(capturedError)

        val multiLine = ExtractedVisionText(
            fullText = "EXIT GATE 4\nNO PARKING",
            blocks = listOf(
                OcrBlock(
                    text = "EXIT GATE 4\nNO PARKING",
                    lines = listOf(
                        OcrLine("EXIT GATE 4", 94f, OcrBox(10, 20, 200, 60)),
                        OcrLine("NO PARKING", 91f, OcrBox(10, 70, 210, 110))
                    ),
                    confidence = 92.5f,
                    boundingBox = OcrBox(10, 20, 210, 110)
                )
            ),
            meanConfidence = 92.5f
        )

        fakeGateway.completePending(extracted = multiLine, error = null)

        // Closed exactly once upon completion, with full metadata preserved
        assertEquals(1, proxy.closeCount)
        assertNull(capturedError)
        assertNotNull(capturedResult)
        val res = capturedResult!!
        assertTrue(res.hasText)
        assertEquals("EXIT GATE 4\nNO PARKING", res.fullText)
        assertTrue(res.containsEnglish)
        assertEquals(1920, res.frameWidth)
        assertEquals(1080, res.frameHeight)
        assertEquals(270, res.rotationDegrees)
        assertEquals(1, res.blocks.size)
        assertEquals(2, res.blocks[0].lines.size)
    }

    @Test
    fun mlKitEngineHandlesEmptyResultAsyncErrorNullMediaImageAndSyncExceptionSafely() {
        // 1. Empty recognition result
        val emptyGateway = FakeMlKitGateway(autoComplete = true).apply {
            resultToDeliver = ExtractedVisionText("   ", emptyList(), 0f)
        }
        val engine1 = MlKitOcrEngine(DummyContext(), { emptyGateway }, testMediaImageExtractor)
        val emptyProxy = TrackingImageProxy(1280, 720, 0)
        var emptyRes: OcrResult? = null
        engine1.recognize(emptyProxy, onResult = { emptyRes = it }, onFailure = {})
        assertEquals(1, emptyProxy.closeCount)
        assertNotNull(emptyRes)
        assertFalse(emptyRes!!.hasText)

        // 2. Async error
        val errorGateway = FakeMlKitGateway(autoComplete = true).apply {
            errorToDeliver = RuntimeException("ML Kit internal error")
        }
        val engine2 = MlKitOcrEngine(DummyContext(), { errorGateway }, testMediaImageExtractor)
        val errProxy = TrackingImageProxy(1280, 720, 90)
        var receivedError: Exception? = null
        engine2.recognize(errProxy, onResult = {}, onFailure = { receivedError = it })
        assertEquals(1, errProxy.closeCount)
        assertNotNull(receivedError)

        // 3. Null mediaImage (uses default real ImageProxy.image extractor)
        val nullImgGateway = FakeMlKitGateway(autoComplete = true)
        val engine3 = MlKitOcrEngine(DummyContext()) { nullImgGateway }
        val nullProxy = TrackingImageProxy()
        var nullImgErr: Exception? = null
        engine3.recognize(nullProxy, onResult = {}, onFailure = { nullImgErr = it })
        assertEquals(0, nullImgGateway.processCallCount)
        assertEquals(1, nullProxy.closeCount)
        assertNotNull(nullImgErr)

        // 4. Synchronous exception
        val syncThrowGateway = FakeMlKitGateway(throwSynchronously = true)
        val engine4 = MlKitOcrEngine(DummyContext(), { syncThrowGateway }, testMediaImageExtractor)
        val syncProxy = TrackingImageProxy()
        var syncErr: Exception? = null
        engine4.recognize(syncProxy, onResult = {}, onFailure = { syncErr = it })
        assertEquals(1, syncProxy.closeCount)
        assertNotNull(syncErr)
    }

    @Test
    fun textStabilizerHandlesNormalizationNoiseTwoScanConfirmationDuplicatesChangesAndReappearance() {
        val stabilizer = OcrTextStabilizer(disappearanceThresholdScans = 2)

        // Empty and isolated punctuation/noise are rejected
        val emptyDecision = stabilizer.evaluate("   \n  ")
        assertFalse(emptyDecision.shouldSpeak)
        assertEquals(FilterRejectReason.EMPTY_OR_NOISE, emptyDecision.rejectReason)

        val punctDecision = stabilizer.evaluate("... --- !!! | _")
        assertFalse(punctDecision.shouldSpeak)
        assertEquals(FilterRejectReason.EMPTY_OR_NOISE, punctDecision.rejectReason)

        // Flickering / incomplete results are not spoken prematurely
        val d1 = stabilizer.evaluate("EX")
        assertFalse(d1.shouldSpeak)
        assertEquals(FilterRejectReason.AWAITING_CONFIRMATION, d1.rejectReason)

        val d2 = stabilizer.evaluate("EXI")
        assertFalse(d2.shouldSpeak)
        assertEquals(FilterRejectReason.AWAITING_CONFIRMATION, d2.rejectReason)

        // New text confirmed on 2nd consecutive scan
        val d3 = stabilizer.evaluate("  Room   204 \n  - Exit  ")
        assertFalse(d3.shouldSpeak)
        assertEquals("Room 204\n- Exit", d3.normalizedText)
        assertEquals(FilterRejectReason.AWAITING_CONFIRMATION, d3.rejectReason)

        val d4 = stabilizer.evaluate("Room 204\n- Exit")
        assertTrue(d4.shouldSpeak)
        assertEquals("Room 204\n- Exit", d4.normalizedText)

        // Unchanged text (including whitespace/case jitter) is suppressed
        val dup1 = stabilizer.evaluate("room 204 - exit")
        assertFalse(dup1.shouldSpeak)
        assertEquals(FilterRejectReason.UNCHANGED_DUPLICATE, dup1.rejectReason)

        val dup2 = stabilizer.evaluate("  ROOM  204 - EXIT ")
        assertFalse(dup2.shouldSpeak)
        assertEquals(FilterRejectReason.UNCHANGED_DUPLICATE, dup2.rejectReason)

        // Genuinely changed text is announced after 2 consecutive scans
        assertFalse(stabilizer.evaluate("Gate 5 - Open!").shouldSpeak)
        val changed = stabilizer.evaluate("Gate 5 - Open!")
        assertTrue(changed.shouldSpeak)
        assertEquals("Gate 5 - Open!", changed.normalizedText)

        // Single transient empty scan (blur) does NOT forget visible text
        assertFalse(stabilizer.evaluate("").shouldSpeak)
        val stillVisible = stabilizer.evaluate("Gate 5 - Open!")
        assertFalse(stillVisible.shouldSpeak)
        assertEquals(FilterRejectReason.UNCHANGED_DUPLICATE, stillVisible.rejectReason)

        // Two consecutive empty scans clear visibility -> reappearing text CAN be read again
        assertFalse(stabilizer.evaluate("").shouldSpeak)
        assertFalse(stabilizer.evaluate("...").shouldSpeak)
        assertFalse(stabilizer.evaluate("Gate 5 - Open!").shouldSpeak)
        val reappeared = stabilizer.evaluate("Gate 5 - Open!")
        assertTrue(reappeared.shouldSpeak)

        // Explicit reset allows immediate re-confirmation after OCR mode restart
        stabilizer.reset()
        assertFalse(stabilizer.evaluate("Gate 5 - Open!").shouldSpeak)
        assertTrue(stabilizer.evaluate("Gate 5 - Open!").shouldSpeak)
    }

    @Test
    fun ocrManagerAutomaticallyPerformsInitialScanReadsFirstFrameAndWaitsForSingleTap() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val frameManager = CameraFrameManager()
        val fakeSpeech = FakeSpeechCoordinator()
        val fakeGateway = FakeMlKitGateway(autoComplete = false)
        val capturedResults = mutableListOf<OcrResult>()
        val engine = MlKitOcrEngine(DummyContext(), { fakeGateway }, testMediaImageExtractor)

        val manager = OcrReadingManager(
            cameraFrameManager = frameManager,
            ocrEngine = engine,
            speechQueueManager = fakeSpeech,
            isSpeechMutedProvider = { false },
            onStatusChanged = {},
            onTextRecognized = { capturedResults.add(it) },
            languageProvider = { AppLanguage.ODIA },
            diagnosticContext = DummyContext(),
            workerDispatcher = Dispatchers.Unconfined,
            mainDispatcher = Dispatchers.Unconfined
        )

        // 1. OCR activated -> automatically arms initial fresh frame
        manager.startReading(scope)
        assertTrue(manager.isReadingRunning)
        assertEquals(FrameProcessingMode.OCR, frameManager.getProcessingMode())
        assertTrue(engine.isInitialized)
        assertEquals(OcrWorkflowState.AWAITING_SCAN_FRAME, manager.workflowState)
        assertTrue(manager.hasPendingManualScan)

        // 2. First frame arrives -> automatically processed without needing any user tap
        val frame1 = TrackingImageProxy(1280, 720, 90)
        frameManager.analyze(frame1)
        assertEquals(1, fakeGateway.processCallCount)
        assertEquals(0, frame1.closeCount)
        assertEquals(OcrWorkflowState.RECOGNIZING, manager.workflowState)

        // Frame 2 arrives while Frame 1 is still in flight -> dropped by single-flight guard and closed once
        val frame2 = TrackingImageProxy(1280, 720, 90)
        frameManager.analyze(frame2)
        assertEquals(1, fakeGateway.processCallCount)
        assertEquals(1, frame2.closeCount)

        // Tapping while Frame 1 is still recognizing must NOT queue overlapping scan
        assertFalse(manager.requestManualScan())

        // 3. First frame completes -> speaks recognized English text and enters WAITING_FOR_TAP
        fakeGateway.completePending(visionText("EXIT"), null)
        assertEquals(1, frame1.closeCount)
        assertEquals(listOf("EXIT"), fakeSpeech.spokenTexts)
        assertEquals(AppLanguage.ENGLISH, fakeSpeech.spokenAnnouncements[0].segments[0].language)
        assertEquals("EXIT", capturedResults.single().fullText)
        assertEquals(OcrWorkflowState.WAITING_FOR_TAP, manager.workflowState)
        assertTrue(manager.isWaitingForTap)

        // 4. Subsequent background frames are closed immediately without scanning while waiting for tap
        repeat(5) {
            val bgFrame = TrackingImageProxy(1280, 720, 90)
            frameManager.analyze(bgFrame)
            assertEquals(1, bgFrame.closeCount)
        }
        assertEquals(1, fakeGateway.processCallCount)
        assertEquals(1, fakeSpeech.spokenTexts.size)

        // 5. Diagnostics captured init, frame metadata, single-flight skip, waiting skip, and decision
        assertTrue(diagLogs.any { it.contains("mlkitInit success=true") })
        assertTrue(diagLogs.any { it.contains("ocrFrame dims=1280x720 rotation=90 accepted=true") })
        assertTrue(diagLogs.any { it.contains("skipReason=single_flight_busy") })
        assertTrue(diagLogs.any { it.contains("skipReason=waiting_for_tap") })
        assertTrue(diagLogs.any { it.contains("boxes=[1,2,30,40]") })

        // Pause for voice input skips frames and closes them immediately
        manager.pauseForVoiceInput()
        assertTrue(manager.isVoiceInputActive)
        val pausedFrame = TrackingImageProxy(1280, 720, 0)
        frameManager.analyze(pausedFrame)
        assertEquals(1, fakeGateway.processCallCount)
        assertEquals(1, pausedFrame.closeCount)

        manager.resumeAfterVoiceInput()
        assertFalse(manager.isVoiceInputActive)
        assertEquals(OcrWorkflowState.WAITING_FOR_TAP, manager.workflowState)

        // Stop reading closes ML Kit engine
        manager.stopReading()
        assertFalse(manager.isReadingRunning)
        assertEquals(OcrWorkflowState.INACTIVE, manager.workflowState)
        assertFalse(engine.isInitialized)
        assertEquals(1, fakeGateway.closedCount)

        scope.cancel()
    }

    @Test
    fun subsequentSingleTapsTriggerFreshScansAllowSameTextRepeatAndAnnounceEmptyResults() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val frameManager = CameraFrameManager()
        val fakeSpeech = FakeSpeechCoordinator()
        val fakeGateway = FakeMlKitGateway(autoComplete = false)
        val capturedResults = mutableListOf<OcrResult>()
        val engine = MlKitOcrEngine(DummyContext(), { fakeGateway }, testMediaImageExtractor)

        val manager = OcrReadingManager(
            cameraFrameManager = frameManager,
            ocrEngine = engine,
            speechQueueManager = fakeSpeech,
            isSpeechMutedProvider = { false },
            onStatusChanged = {},
            onTextRecognized = { capturedResults.add(it) },
            languageProvider = { AppLanguage.ENGLISH },
            diagnosticContext = DummyContext(),
            workerDispatcher = Dispatchers.Unconfined,
            mainDispatcher = Dispatchers.Unconfined
        )

        manager.startReading(scope)

        // Automatic initial scan reads "ROOM 101"
        val initialFrame = TrackingImageProxy(1280, 720, 90)
        frameManager.analyze(initialFrame)
        fakeGateway.completePending(visionText("ROOM 101"), null)
        assertEquals(listOf("ROOM 101"), fakeSpeech.spokenTexts)
        assertTrue(manager.isWaitingForTap)

        // Old background frames are NOT reused
        val idleFrame = TrackingImageProxy()
        frameManager.analyze(idleFrame)
        assertEquals(1, idleFrame.closeCount)
        assertEquals(1, fakeGateway.processCallCount)

        // Single tap #1 requests one fresh scan; identical "ROOM 101" IS spoken again
        assertTrue(manager.requestManualScan())
        assertEquals(OcrWorkflowState.AWAITING_SCAN_FRAME, manager.workflowState)
        // Rapid second tap before frame arrives is ignored safely
        assertFalse(manager.requestManualScan())

        val freshFrame1 = TrackingImageProxy(1920, 1080, 180)
        frameManager.analyze(freshFrame1)
        assertEquals(2, fakeGateway.processCallCount)
        assertEquals(180, fakeGateway.lastRotationDegrees)

        fakeGateway.completePending(visionText("ROOM 101"), null)
        assertEquals(1, freshFrame1.closeCount)
        assertEquals(listOf("ROOM 101", "ROOM 101"), fakeSpeech.spokenTexts)
        assertTrue(manager.isWaitingForTap)

        // Extra frame right after scan completes is NOT processed until next single tap
        val extraFrame = TrackingImageProxy()
        frameManager.analyze(extraFrame)
        assertEquals(1, extraFrame.closeCount)
        assertEquals(2, fakeGateway.processCallCount)

        // Single tap #2 captures fresh frame with no readable text -> short announcement & back to waiting
        assertTrue(manager.requestManualScan())
        val emptyFrame = TrackingImageProxy()
        frameManager.analyze(emptyFrame)
        assertEquals(3, fakeGateway.processCallCount)
        fakeGateway.completePending(ExtractedVisionText("   ...  ", emptyList(), 0f), null)
        assertEquals(1, emptyFrame.closeCount)
        assertEquals(
            listOf("ROOM 101", "ROOM 101", "No readable text found."),
            fakeSpeech.spokenTexts
        )
        assertTrue(manager.isWaitingForTap)

        // Single tap #3 reads new text "LIBRARY"
        assertTrue(manager.requestManualScan())
        val freshFrame3 = TrackingImageProxy()
        frameManager.analyze(freshFrame3)
        fakeGateway.completePending(visionText("LIBRARY"), null)
        assertEquals(
            listOf("ROOM 101", "ROOM 101", "No readable text found.", "LIBRARY"),
            fakeSpeech.spokenTexts
        )
        assertTrue(manager.isWaitingForTap)

        manager.stopReading()
        scope.cancel()
    }

    @Test
    fun exitingOcrCancelsPendingScansBlocksNewTapsWhileSpeakingAndDiscardsStaleResults() {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        val frameManager = CameraFrameManager()
        val fakeSpeech = FakeSpeechCoordinator()
        val fakeGateway = FakeMlKitGateway(autoComplete = false)
        val delayScheduler = FakeOcrDelayScheduler()
        val engine = MlKitOcrEngine(DummyContext(), { fakeGateway }, testMediaImageExtractor)

        val manager = OcrReadingManager(
            cameraFrameManager = frameManager,
            ocrEngine = engine,
            speechQueueManager = fakeSpeech,
            isSpeechMutedProvider = { false },
            onStatusChanged = {},
            languageProvider = { AppLanguage.ODIA },
            diagnosticContext = DummyContext(),
            manualScanDelayMs = 1_000L,
            delayScheduler = delayScheduler,
            workerDispatcher = Dispatchers.Unconfined,
            mainDispatcher = Dispatchers.Unconfined
        )

        // While activation announcement ("Text reading mode enabled.") is still speaking,
        // incoming frames are closed and initial scan stays armed until TTS becomes idle.
        fakeSpeech.speaking = true
        manager.startReading(scope)
        val duringActivationSpeech = TrackingImageProxy()
        frameManager.analyze(duringActivationSpeech)
        assertEquals(1, duringActivationSpeech.closeCount)
        assertEquals(0, fakeGateway.processCallCount)
        assertTrue(manager.hasPendingManualScan)

        // Once activation announcement finishes, the very next fresh frame runs the automatic initial scan
        fakeSpeech.speaking = false
        val firstFreshFrame = TrackingImageProxy()
        frameManager.analyze(firstFreshFrame)
        assertEquals(1, fakeGateway.processCallCount)
        fakeGateway.completePending(visionText("OPEN"), null)
        assertEquals(listOf("OPEN"), fakeSpeech.spokenTexts)
        assertTrue(manager.isWaitingForTap)

        // Tapping while TTS announcement is active must NOT create overlapping recognition or speech
        fakeSpeech.speaking = true
        assertFalse(manager.requestManualScan())
        fakeSpeech.speaking = false

        // Delayed manual scan cancelled cleanly when OCR exits
        assertTrue(manager.requestManualScan())
        val exitTimer = delayScheduler.scheduledItems.last()
        assertFalse(exitTimer.cancelled)
        manager.stopReading()
        assertTrue(exitTimer.cancelled)
        assertFalse(manager.hasPendingManualScan)

        delayScheduler.advanceTimeBy(2_000L)
        val afterExitFrame = TrackingImageProxy()
        frameManager.analyze(afterExitFrame)
        assertEquals(1, afterExitFrame.closeCount)
        assertEquals(1, fakeGateway.processCallCount)

        // Exiting OCR while a scan is in-flight in ML Kit discards stale result and never speaks it
        val immediateManager = OcrReadingManager(
            cameraFrameManager = frameManager,
            ocrEngine = engine,
            speechQueueManager = fakeSpeech,
            isSpeechMutedProvider = { false },
            onStatusChanged = {},
            languageProvider = { AppLanguage.ODIA },
            workerDispatcher = Dispatchers.Unconfined,
            mainDispatcher = Dispatchers.Unconfined
        )
        immediateManager.startReading(scope)
        val inFlightFrame = TrackingImageProxy()
        frameManager.analyze(inFlightFrame)
        assertEquals(2, fakeGateway.processCallCount)

        immediateManager.stopReading()
        fakeGateway.completePending(visionText("SHOULD NOT SPEAK"), null)
        assertEquals(1, inFlightFrame.closeCount)
        assertEquals(listOf("OPEN"), fakeSpeech.spokenTexts)
        assertFalse(immediateManager.isReadingRunning)

        scope.cancel()
    }
}
