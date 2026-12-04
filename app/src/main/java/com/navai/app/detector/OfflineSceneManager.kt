package com.navai.app.detector

import com.navai.app.camera.CameraFrameManager
import com.navai.app.camera.FrameProcessingMode
import com.navai.app.language.AppLanguage
import com.navai.app.speech.SceneSpeechCoordinator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

data class TimestampedDescription(
    val text: String,
    val timestampMs: Long,
    val synthesisEndNanos: Long = 0L,
    val priority: AlertPriority = AlertPriority.NORMAL,
    val sourceKeys: Set<String> = emptySet()
)

/**
 * Coordinates continuous offline AI frame analysis, temporal duplicate suppression,
 * alert priority preemption, and speech queueing for NavAI.
 * Instrumented with high-precision monotonic performance measurements across all stages.
 */
class OfflineSceneManager @JvmOverloads constructor(
    private val cameraFrameManager: CameraFrameManager,
    private val detector: OfflineObjectDetector,
    private val speechQueueManager: SceneSpeechCoordinator,
    private val isSpeechMutedProvider: () -> Boolean,
    private val onStatusChanged: (String) -> Unit,
    private val languageProvider: () -> AppLanguage = { AppLanguage.DEFAULT }
) {
    companion object {
        const val DEFAULT_SAMPLING_INTERVAL_MS = 600L
        const val MAX_STALE_AGE_MS = 2_000L
        const val MAX_FRAME_AGE_MS = 1_500L
    }

    var isNavigationRunning: Boolean = false
        private set

    var isVoiceInputActive: Boolean = false
        private set

    var pendingDescription: TimestampedDescription? = null
        private set

    private val isAnalyzing = AtomicBoolean(false)
    val temporalFilter = DetectionTemporalFilter()

    private var samplingJob: Job? = null

    /**
     * Starts continuous offline scene detection loop.
     */
    fun startNavigation(
        scope: CoroutineScope,
        samplingIntervalMs: Long = DEFAULT_SAMPLING_INTERVAL_MS
    ) {
        if (isNavigationRunning) return
        isNavigationRunning = true
        isVoiceInputActive = false
        pendingDescription = null
        temporalFilter.reset()
        VisionPerformanceTracker.reset()

        val ready = detector.initialize()
        if (!ready) {
            onStatusChanged("Offline AI Unavailable")
            return
        }

        onStatusChanged("Offline AI Ready")
        cameraFrameManager.setProcessingMode(FrameProcessingMode.OBJECT_DETECTION)
        cameraFrameManager.resume()

        samplingJob = scope.launch(Dispatchers.Default) {
            while (isActive && isNavigationRunning) {
                delay(samplingIntervalMs)

                if (!isNavigationRunning || isVoiceInputActive) {
                    continue
                }

                // 1. Retrieve latest frame carrier with timing metadata
                val frameCarrier = cameraFrameManager.getLatestFrameCarrierAndClear() ?: continue
                val frame = frameCarrier.bitmap

                // 2. Measure queue waiting duration and drop stale frames before inference
                val queuePickupNanos = VisionPerformanceTracker.currentMonotonicNanos()
                val frameAgeAtPickupMs = ((queuePickupNanos - frameCarrier.frameArrivalNanos) / 1_000_000L).coerceAtLeast(0L)
                if (frameAgeAtPickupMs > MAX_FRAME_AGE_MS) {
                    frame.recycle()
                    VisionDiagnosticLogger.logStaleFrameDropped(
                        context = detector.appContextOrNull(),
                        frameTimestampMs = frameCarrier.frameTimestampMs,
                        ageMs = frameAgeAtPickupMs,
                        stage = "pre_inference"
                    )
                    continue
                }

                if (!isAnalyzing.compareAndSet(false, true)) {
                    frame.recycle()
                    continue
                }

                try {
                    withContext(Dispatchers.Main) {
                        onStatusChanged("Analyzing Scene")
                    }

                    // 3. Inference pass with input preparation and detection parsing timing
                    val detectionResult = detector.detectWithTiming(frame)
                    val rawDetections = detectionResult.detections
                    val detectorTiming = detectionResult.timing
                    frame.recycle()

                    // 4. Measure confidence filtering duration and resolve alert priority
                    val filterStartNanos = VisionPerformanceTracker.currentMonotonicNanos()
                    val filteredDetections = temporalFilter.filterByConfidence(rawDetections)
                    val relevantDetections = SmartNarrationFilter.filterRelevant(filteredDetections)
                    val priority = AlertPriority.fromDetections(relevantDetections)
                    val filterEndNanos = VisionPerformanceTracker.currentMonotonicNanos()

                    // 5. Measure sentence synthesis duration
                    val synthStartNanos = VisionPerformanceTracker.currentMonotonicNanos()
                    val description = DetectionSentenceSynthesizer.synthesize(relevantDetections, languageProvider())
                    val synthEndNanos = VisionPerformanceTracker.currentMonotonicNanos()

                    // 6. Compute end-to-end processing latencies
                    val totalProcessingLatencyNanos = (synthEndNanos - frameCarrier.frameArrivalNanos).coerceAtLeast(0L)
                    val preprocessDurationNanos = (frameCarrier.preprocessEndNanos - frameCarrier.frameArrivalNanos).coerceAtLeast(0L)
                    val queueWaitingNanos = (queuePickupNanos - frameCarrier.preprocessEndNanos).coerceAtLeast(0L)
                    val filterDurationNanos = (filterEndNanos - filterStartNanos).coerceAtLeast(0L)
                    val synthDurationNanos = (synthEndNanos - synthStartNanos).coerceAtLeast(0L)
                    val sensorToArrivalNanos = if (frameCarrier.isSensorTimebaseCompatible) {
                        (frameCarrier.frameArrivalNanos - frameCarrier.sensorTimestampNanos).coerceAtLeast(0L)
                    } else {
                        -1L
                    }

                    // 7. Record comprehensive frame metrics
                    val metrics = VisionPerformanceTracker.FrameMetrics(
                        frameNumber = VisionPerformanceTracker.processedFrameCount + 1,
                        preprocessDurationNanos = preprocessDurationNanos,
                        queueWaitingNanos = queueWaitingNanos,
                        inputPrepDurationNanos = detectorTiming.inputPrepDurationNanos,
                        inferenceDurationNanos = detectorTiming.inferenceDurationNanos,
                        parsingDurationNanos = detectorTiming.parsingDurationNanos,
                        confidenceFilteringNanos = filterDurationNanos,
                        sentenceSynthesisNanos = synthDurationNanos,
                        totalProcessingLatencyNanos = totalProcessingLatencyNanos,
                        sensorToArrivalNanos = sensorToArrivalNanos
                    )
                    VisionPerformanceTracker.recordFrameMetrics(metrics)

                    withContext(Dispatchers.Main) {
                        if (isNavigationRunning && !isVoiceInputActive) {
                            onStatusChanged("Offline AI Ready")

                            val ageAtDispatchMs = ((VisionPerformanceTracker.currentMonotonicNanos() - frameCarrier.frameArrivalNanos) / 1_000_000L).coerceAtLeast(0L)
                            if (ageAtDispatchMs > MAX_FRAME_AGE_MS) {
                                pendingDescription = null
                                VisionDiagnosticLogger.logStaleFrameDropped(
                                    context = detector.appContextOrNull(),
                                    frameTimestampMs = frameCarrier.frameTimestampMs,
                                    ageMs = ageAtDispatchMs,
                                    stage = "post_inference"
                                )
                                return@withContext
                            }

                            val previousAnnouncedUnchanged = evaluateAndLogDiagnostics(
                                rawDetections = rawDetections,
                                relevantDetections = relevantDetections,
                                description = description,
                                frameTimestampMs = frameCarrier.frameTimestampMs
                            )

                            if (previousAnnouncedUnchanged) {
                                handleSynthesizedDescription(description, priority, synthEndNanos)
                            }
                        }
                    }
                } catch (_: Exception) {
                    // Fail-safe: continue loop
                } finally {
                    isAnalyzing.set(false)
                }
            }
        }
    }

    /**
     * Updates visibility state, prunes any pending description whose source objects left the frame,
     * emits controlled diagnostic logs when raw detections are present, and returns whether
     * narration processing should proceed.
     */
    private fun evaluateAndLogDiagnostics(
        rawDetections: List<DetectedObject>,
        relevantDetections: List<DetectedObject>,
        description: String?,
        frameTimestampMs: Long
    ): Boolean {
        temporalFilter.updateVisibleDetections(relevantDetections)
        pruneExpiredPendingDescription()

        val willAnnounce = !description.isNullOrBlank() &&
            temporalFilter.shouldAnnounce(description, frameTimestampMs)

        if (rawDetections.isNotEmpty()) {
            val relevantKeys = temporalFilter.detectionKeysForList(relevantDetections)
            val relevantKeyByIdentity = IdentityHashMapWrapper(relevantDetections, relevantKeys)

            val entries = rawDetections.map { det ->
                val passConf = det.confidence >= temporalFilter.minConfidence
                val passRel = passConf && SmartNarrationFilter.isRelevantForNarration(det)
                val key = relevantKeyByIdentity.keyFor(det)
                val passTemp = passRel && key != null && temporalFilter.isKeyUnannounced(key)
                val selected = passRel && willAnnounce
                VisionDiagnosticLogger.DetectionDiagnosticEntry(
                    className = det.label,
                    classId = det.classId,
                    confidence = det.confidence,
                    boundingBox = det.boundingBox,
                    frameTimestampMs = frameTimestampMs,
                    passedConfidenceFilter = passConf,
                    passedRelevanceFilter = passRel,
                    passedTemporalFilter = passTemp,
                    selectedForNarration = selected
                )
            }

            VisionDiagnosticLogger.logFrameDetections(
                context = detector.appContextOrNull(),
                frameTimestampMs = frameTimestampMs,
                entries = entries,
                synthesizedNarration = if (willAnnounce) description else null
            )
        }

        return relevantDetections.isNotEmpty()
    }

    private class IdentityHashMapWrapper(
        detections: List<DetectedObject>,
        keys: List<String>
    ) {
        private val map = java.util.IdentityHashMap<DetectedObject, String>()

        init {
            detections.forEachIndexed { idx, det ->
                keys.getOrNull(idx)?.let { map[det] = it }
            }
        }

        fun keyFor(det: DetectedObject): String? = map[det]
    }

    /**
     * Clears [pendingDescription] if the frame is empty or if any tracked object that produced
     * the pending description is no longer present in the latest frame.
     */
    private fun pruneExpiredPendingDescription() {
        val pending = pendingDescription ?: return
        if (!temporalFilter.isPresenceTrackingActive()) return
        val visible = temporalFilter.currentVisibleKeysSnapshot()
        if (visible.isEmpty() || (pending.sourceKeys.isNotEmpty() && !temporalFilter.hasAllKeysVisible(pending.sourceKeys))) {
            pendingDescription = null
        }
    }

    /**
     * Evaluates already-filtered relevant detections for a single frame:
     * updates continuous-visibility tracking, clears expired pending speech,
     * synthesizes narration in the active language, and routes through priority arbitration.
     */
    fun processRelevantDetections(
        relevantDetections: List<DetectedObject>,
        synthesisEndNanos: Long = VisionPerformanceTracker.currentMonotonicNanos(),
        frameTimestampMs: Long = System.currentTimeMillis()
    ) {
        if (!isNavigationRunning || isVoiceInputActive) return
        val description = DetectionSentenceSynthesizer.synthesize(relevantDetections, languageProvider())
        val shouldProceed = evaluateAndLogDiagnostics(
            rawDetections = relevantDetections,
            relevantDetections = relevantDetections,
            description = description,
            frameTimestampMs = frameTimestampMs
        )
        if (!shouldProceed) {
            pendingDescription = null
            return
        }
        val priority = AlertPriority.fromDetections(relevantDetections)
        handleSynthesizedDescription(description, priority, synthesisEndNanos)
    }

    /**
     * Handles candidate synthesized description with alert priority hierarchy rules.
     *
     * Rules:
     * - CRITICAL (People & Vehicles) interrupts NORMAL (ordinary objects) and LOW (startup narration).
     * - Equal priority alerts (Person vs Vehicle, Vehicle vs Person) do NOT interrupt each other.
     * - Lower priority alerts NEVER interrupt higher priority alerts.
     * - Protected system announcements are never interrupted.
     */
    fun handleSynthesizedDescription(
        description: String?,
        priority: AlertPriority,
        synthesisEndNanos: Long
    ) {
        if (description.isNullOrBlank()) return
        val currentTime = System.currentTimeMillis()

        if (!temporalFilter.shouldAnnounce(description, currentTime)) {
            return
        }

        val sourceKeys = if (temporalFilter.isPresenceTrackingActive()) {
            temporalFilter.currentVisibleKeysSnapshot()
        } else {
            emptySet()
        }

        val candidate = TimestampedDescription(
            text = description,
            timestampMs = currentTime,
            synthesisEndNanos = synthesisEndNanos,
            priority = priority,
            sourceKeys = sourceKeys
        )

        val isSpeaking = speechQueueManager.isSpeaking()
        val currentSpeakingPriority = speechQueueManager.currentPriority
        val isProtected = speechQueueManager.isProtectedSpeech()

        if (!isSpeaking) {
            // TTS is idle: speak immediately
            pendingDescription = null
            dispatchToSpeech(candidate)
            return
        }

        // TTS is currently speaking: check if higher priority candidate can interrupt
        val canInterrupt = !isProtected && (candidate.priority.level > currentSpeakingPriority.level)

        if (canInterrupt) {
            // Preempt currently playing lower priority narration immediately
            speechQueueManager.stop()
            pendingDescription = null
            dispatchToSpeech(candidate)
        } else {
            // Cannot interrupt: manage pending description intelligently
            updatePendingDescription(candidate)
        }
    }

    fun handleSynthesizedDescription(description: String?, synthesisEndNanos: Long) {
        handleSynthesizedDescription(description, AlertPriority.NORMAL, synthesisEndNanos)
    }

    /**
     * Updates the single-slot pending description using strict priority and freshness rules.
     */
    private fun updatePendingDescription(candidate: TimestampedDescription) {
        val existing = pendingDescription
        if (existing == null) {
            pendingDescription = candidate
            return
        }

        // 1. Higher priority candidate always overwrites lower priority pending
        if (candidate.priority.level > existing.priority.level) {
            pendingDescription = candidate
            return
        }

        // 2. Lower priority candidate NEVER overwrites higher priority pending
        if (candidate.priority.level < existing.priority.level) {
            return
        }

        // 3. Equal priority: replace outdated description with newer relevant information,
        // unless it is an exact duplicate of what's already pending.
        if (temporalFilter.normalize(candidate.text) != temporalFilter.normalize(existing.text)) {
            pendingDescription = candidate
        }
    }

    /**
     * Invoked when TTS finishes speaking an utterance.
     */
    fun onTtsFinished() {
        if (!isNavigationRunning || isVoiceInputActive) return

        val pending = pendingDescription ?: return
        pendingDescription = null

        val currentTime = System.currentTimeMillis()
        val age = currentTime - pending.timestampMs

        if (age > MAX_STALE_AGE_MS) {
            return
        }

        if (pending.sourceKeys.isNotEmpty() && !temporalFilter.hasAllKeysVisible(pending.sourceKeys)) {
            return
        }

        if (!temporalFilter.shouldAnnounce(pending.text, currentTime)) {
            return
        }

        dispatchToSpeech(pending)
    }

    private fun dispatchToSpeech(alert: TimestampedDescription) {
        temporalFilter.recordAnnounced(alert.text, alert.timestampMs)

        val utteranceId = "scene_${System.currentTimeMillis()}_${(0..999).random()}"
        VisionPerformanceTracker.registerSceneUtterance(utteranceId, alert.synthesisEndNanos)

        speechQueueManager.speakSceneDescription(
            description = alert.text,
            isMuted = isSpeechMutedProvider(),
            utteranceId = utteranceId,
            priority = alert.priority
        ) {
            onTtsFinished()
        }
    }

    fun dispatchToSpeech(text: String, timestampMs: Long, synthesisEndNanos: Long) {
        dispatchToSpeech(
            TimestampedDescription(
                text = text,
                timestampMs = timestampMs,
                synthesisEndNanos = synthesisEndNanos,
                priority = AlertPriority.NORMAL
            )
        )
    }

    /**
     * Pauses scene narration when voice input is active.
     */
    fun pauseForVoiceInput() {
        isVoiceInputActive = true
        pendingDescription = null
        cameraFrameManager.clear()
        cameraFrameManager.pause()
        speechQueueManager.stop()
    }

    /**
     * Resumes scene narration after voice interaction finishes.
     */
    fun resumeAfterVoiceInput() {
        if (!isNavigationRunning) return
        isVoiceInputActive = false
        cameraFrameManager.setProcessingMode(FrameProcessingMode.OBJECT_DETECTION)
        cameraFrameManager.resume()
    }

    /**
     * Stops navigation and releases detector resources.
     */
    fun stopNavigation() {
        isNavigationRunning = false
        isVoiceInputActive = false
        pendingDescription = null
        cameraFrameManager.pause()
        cameraFrameManager.clear()
        speechQueueManager.stop()
        samplingJob?.cancel()
        samplingJob = null
        detector.close()
        onStatusChanged("Offline AI Ready")
    }
}
