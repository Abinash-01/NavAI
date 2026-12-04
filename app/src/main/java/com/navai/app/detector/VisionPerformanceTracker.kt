package com.navai.app.detector

import android.os.SystemClock
import android.util.Log
import java.util.Locale

/**
 * Thread-safe, lightweight performance instrumentation tracker for NavAI's vision pipeline.
 *
 * Measures:
 * 1. Frame arrival at CameraFrameManager.analyze().
 * 2. Frame preprocessing duration.
 * 3. Frame buffering and queue waiting time.
 * 4. Input buffer preparation duration.
 * 5. Pure TensorFlow Lite inference duration.
 * 6. Detection output parsing duration.
 * 7. Confidence filtering duration.
 * 8. Sentence synthesis duration.
 * 9. Total frame-processing-to-detection-result latency.
 * 10. Detection-result-to-TTS-start latency.
 *
 * Uses monotonic elapsed time via SystemClock.elapsedRealtimeNanos() with zero-allocation
 * bounded ring buffers for running statistical summaries (Min, Mean, Max, P95).
 */
object VisionPerformanceTracker {

    const val TAG = "NAVAI_PERF"
    const val DEFAULT_REPORT_INTERVAL = 30
    private const val BUFFER_CAPACITY = 30
    private const val MAX_PENDING_UTTERANCES = 10

    /**
     * Snapshot of timing metrics for a single processed frame.
     */
    data class FrameMetrics(
        val frameNumber: Long,
        val preprocessDurationNanos: Long,
        val queueWaitingNanos: Long,
        val inputPrepDurationNanos: Long,
        val inferenceDurationNanos: Long,
        val parsingDurationNanos: Long,
        val confidenceFilteringNanos: Long,
        val sentenceSynthesisNanos: Long,
        val totalProcessingLatencyNanos: Long,
        val sensorToArrivalNanos: Long = -1L
    )

    /**
     * Statistical aggregation for a timing metric over a bounded window.
     */
    data class MetricStats(
        val count: Int,
        val avgMs: Double,
        val minMs: Double,
        val maxMs: Double,
        val p95Ms: Double
    ) {
        companion object {
            val EMPTY = MetricStats(0, 0.0, 0.0, 0.0, 0.0)
        }
    }

    /**
     * Pre-allocated bounded ring buffer for tracking numeric latencies in milliseconds.
     */
    class MetricHistory(val capacity: Int = BUFFER_CAPACITY) {
        private val buffer = DoubleArray(capacity)
        var count: Int = 0
            private set
        private var head: Int = 0

        @Synchronized
        fun add(valueMs: Double) {
            val safeValue = if (valueMs.isNaN() || valueMs < 0.0) 0.0 else valueMs
            buffer[head] = safeValue
            head = (head + 1) % capacity
            if (count < capacity) count++
        }

        @Synchronized
        fun getStats(): MetricStats {
            if (count == 0) return MetricStats.EMPTY
            val values = DoubleArray(count)
            for (i in 0 until count) {
                values[i] = buffer[i]
            }
            values.sort()
            val min = values[0]
            val max = values[count - 1]
            var sum = 0.0
            for (v in values) sum += v
            val avg = sum / count
            val p95Index = (Math.ceil(count * 0.95).toInt() - 1).coerceIn(0, count - 1)
            val p95 = values[p95Index]
            return MetricStats(count, avg, min, max, p95)
        }

        @Synchronized
        fun clear() {
            count = 0
            head = 0
        }
    }

    // Monotonic clock provider (uses SystemClock.elapsedRealtimeNanos() with JVM test fallback)
    var clockProvider: () -> Long = {
        val clockNanos = try {
            SystemClock.elapsedRealtimeNanos()
        } catch (_: Throwable) {
            0L
        }
        if (clockNanos > 0L) clockNanos else System.nanoTime()
    }

    fun currentMonotonicNanos(): Long = clockProvider()

    // Log sink for testing or custom telemetry
    var logSink: ((tag: String, message: String) -> Unit)? = null

    var reportInterval: Int = DEFAULT_REPORT_INTERVAL
    var verboseLogging: Boolean = false

    private val lock = Any()

    var processedFrameCount: Long = 0L
        private set

    var latestFrameMetrics: FrameMetrics? = null
        private set

    // Metric ring buffers
    val preprocessingHistory = MetricHistory()
    val queueWaitingHistory = MetricHistory()
    val inputPrepHistory = MetricHistory()
    val inferenceHistory = MetricHistory()
    val parsingHistory = MetricHistory()
    val filteringAndSynthesisHistory = MetricHistory()
    val confidenceFilteringHistory = MetricHistory()
    val sentenceSynthesisHistory = MetricHistory()
    val totalLatencyHistory = MetricHistory()
    val ttsStartLatencyHistory = MetricHistory()
    val sensorToArrivalHistory = MetricHistory()

    // Pending utterance correlation for TTS start timing
    private val pendingUtterances = LinkedHashMap<String, Long>()

    var lastTtsStartLatencyMs: Double = -1.0
        private set

    /**
     * Validates whether CameraX sensor timestamp shares the same timebase as elapsedRealtimeNanos().
     */
    fun isSensorTimestampCompatible(sensorNanos: Long, arrivalNanos: Long): Boolean {
        if (sensorNanos <= 0L || arrivalNanos <= 0L) return false
        val delta = arrivalNanos - sensorNanos
        // Must be non-negative and within a realistic 5-second frame delivery window
        return delta in 0..5_000_000_000L
    }

    /**
     * Records all timing metrics for a completed detection cycle.
     */
    fun recordFrameMetrics(metrics: FrameMetrics) {
        var shouldReport = false
        var reportText = ""

        synchronized(lock) {
            processedFrameCount++
            latestFrameMetrics = metrics

            val prepMs = (metrics.preprocessDurationNanos / 1_000_000.0).coerceAtLeast(0.0)
            val queueMs = (metrics.queueWaitingNanos / 1_000_000.0).coerceAtLeast(0.0)
            val inputPrepMs = (metrics.inputPrepDurationNanos / 1_000_000.0).coerceAtLeast(0.0)
            val inferMs = (metrics.inferenceDurationNanos / 1_000_000.0).coerceAtLeast(0.0)
            val parseMs = (metrics.parsingDurationNanos / 1_000_000.0).coerceAtLeast(0.0)
            val filterMs = (metrics.confidenceFilteringNanos / 1_000_000.0).coerceAtLeast(0.0)
            val synthMs = (metrics.sentenceSynthesisNanos / 1_000_000.0).coerceAtLeast(0.0)
            val filterSynthMs = filterMs + synthMs
            val totalMs = (metrics.totalProcessingLatencyNanos / 1_000_000.0).coerceAtLeast(0.0)

            preprocessingHistory.add(prepMs)
            queueWaitingHistory.add(queueMs)
            inputPrepHistory.add(inputPrepMs)
            inferenceHistory.add(inferMs)
            parsingHistory.add(parseMs)
            confidenceFilteringHistory.add(filterMs)
            sentenceSynthesisHistory.add(synthMs)
            filteringAndSynthesisHistory.add(filterSynthMs)
            totalLatencyHistory.add(totalMs)

            if (metrics.sensorToArrivalNanos >= 0L) {
                val sensorMs = (metrics.sensorToArrivalNanos / 1_000_000.0).coerceAtLeast(0.0)
                sensorToArrivalHistory.add(sensorMs)
            }

            val interval = reportInterval.coerceAtLeast(1)
            val isPeriodic = (processedFrameCount % interval == 0L)
            if (isPeriodic || verboseLogging) {
                shouldReport = true
                reportText = buildReportString(
                    latestMetrics = metrics,
                    isPeriodicSummary = isPeriodic
                )
            }
        }

        if (shouldReport) {
            emitLog(reportText)
        }
    }

    /**
     * Registers a scene utterance dispatched to TextToSpeech to track detection-result-to-TTS-start latency.
     */
    fun registerSceneUtterance(utteranceId: String, synthesisEndNanos: Long) {
        synchronized(lock) {
            if (pendingUtterances.size >= MAX_PENDING_UTTERANCES) {
                val firstKey = pendingUtterances.keys.firstOrNull()
                if (firstKey != null) pendingUtterances.remove(firstKey)
            }
            pendingUtterances[utteranceId] = synthesisEndNanos
        }
    }

    /**
     * Invoked when UtteranceProgressListener.onStart() fires.
     * Note: This measures the start of TTS audio processing, not physical sound emergence.
     */
    fun onUtteranceStarted(utteranceId: String?, startNanos: Long = currentMonotonicNanos()) {
        if (utteranceId == null) return
        var latencyMs = -1.0

        synchronized(lock) {
            val synthesisEndNanos = pendingUtterances.remove(utteranceId) ?: return
            val deltaNanos = startNanos - synthesisEndNanos
            if (deltaNanos >= 0L) {
                latencyMs = deltaNanos / 1_000_000.0
                lastTtsStartLatencyMs = latencyMs
                ttsStartLatencyHistory.add(latencyMs)
            }
        }

        if (latencyMs >= 0.0 && verboseLogging) {
            emitLog(String.format(Locale.US, "TTS utterance started for %s in %.2f ms", utteranceId, latencyMs))
        }
    }

    /**
     * Builds the formatted performance report.
     */
    fun buildReportString(
        latestMetrics: FrameMetrics? = latestFrameMetrics,
        isPeriodicSummary: Boolean = true
    ): String {
        synchronized(lock) {
            val prepStats = preprocessingHistory.getStats()
            val queueStats = queueWaitingHistory.getStats()
            val inputPrepStats = inputPrepHistory.getStats()
            val inferStats = inferenceHistory.getStats()
            val parseStats = parsingHistory.getStats()
            val filterSynthStats = filteringAndSynthesisHistory.getStats()
            val totalStats = totalLatencyHistory.getStats()
            val ttsStats = ttsStartLatencyHistory.getStats()

            val latestPrepMs = latestMetrics?.let { it.preprocessDurationNanos / 1_000_000.0 } ?: prepStats.avgMs
            val latestQueueMs = latestMetrics?.let { it.queueWaitingNanos / 1_000_000.0 } ?: queueStats.avgMs
            val latestInputPrepMs = latestMetrics?.let { it.inputPrepDurationNanos / 1_000_000.0 } ?: inputPrepStats.avgMs
            val latestInferMs = latestMetrics?.let { it.inferenceDurationNanos / 1_000_000.0 } ?: inferStats.avgMs
            val latestParseMs = latestMetrics?.let { it.parsingDurationNanos / 1_000_000.0 } ?: parseStats.avgMs
            val latestFilterSynthMs = latestMetrics?.let {
                (it.confidenceFilteringNanos + it.sentenceSynthesisNanos) / 1_000_000.0
            } ?: filterSynthStats.avgMs
            val latestTotalMs = latestMetrics?.let { it.totalProcessingLatencyNanos / 1_000_000.0 } ?: totalStats.avgMs

            val sb = StringBuilder()
            val header = if (isPeriodicSummary) {
                "NAVAI_PERF [Periodic Summary - Frame $processedFrameCount (Window: ${totalStats.count} frames)]:\n"
            } else {
                "NAVAI_PERF [Frame $processedFrameCount]:\n"
            }
            sb.append(header)

            sb.append(String.format(Locale.US, "Frame preprocessing: %.2f ms (avg: %.2f ms, p95: %.2f ms, min: %.2f ms, max: %.2f ms)\n",
                latestPrepMs, prepStats.avgMs, prepStats.p95Ms, prepStats.minMs, prepStats.maxMs))
            sb.append(String.format(Locale.US, "Queue waiting: %.2f ms (avg: %.2f ms, p95: %.2f ms, min: %.2f ms, max: %.2f ms)\n",
                latestQueueMs, queueStats.avgMs, queueStats.p95Ms, queueStats.minMs, queueStats.maxMs))
            sb.append(String.format(Locale.US, "Input preparation: %.2f ms (avg: %.2f ms, p95: %.2f ms, min: %.2f ms, max: %.2f ms)\n",
                latestInputPrepMs, inputPrepStats.avgMs, inputPrepStats.p95Ms, inputPrepStats.minMs, inputPrepStats.maxMs))
            sb.append(String.format(Locale.US, "TFLite inference: %.2f ms (avg: %.2f ms, p95: %.2f ms, min: %.2f ms, max: %.2f ms)\n",
                latestInferMs, inferStats.avgMs, inferStats.p95Ms, inferStats.minMs, inferStats.maxMs))
            sb.append(String.format(Locale.US, "Detection parsing: %.2f ms (avg: %.2f ms, p95: %.2f ms, min: %.2f ms, max: %.2f ms)\n",
                latestParseMs, parseStats.avgMs, parseStats.p95Ms, parseStats.minMs, parseStats.maxMs))
            sb.append(String.format(Locale.US, "Filtering and synthesis: %.2f ms (avg: %.2f ms, p95: %.2f ms, min: %.2f ms, max: %.2f ms)\n",
                latestFilterSynthMs, filterSynthStats.avgMs, filterSynthStats.p95Ms, filterSynthStats.minMs, filterSynthStats.maxMs))
            sb.append(String.format(Locale.US, "Total processing latency: %.2f ms (avg: %.2f ms, p95: %.2f ms, min: %.2f ms, max: %.2f ms)\n",
                latestTotalMs, totalStats.avgMs, totalStats.p95Ms, totalStats.minMs, totalStats.maxMs))

            if (ttsStats.count > 0) {
                val latestTts = if (lastTtsStartLatencyMs >= 0.0) lastTtsStartLatencyMs else ttsStats.avgMs
                sb.append(String.format(Locale.US, "TTS start latency: %.2f ms (avg: %.2f ms, p95: %.2f ms, min: %.2f ms, max: %.2f ms)",
                    latestTts, ttsStats.avgMs, ttsStats.p95Ms, ttsStats.minMs, ttsStats.maxMs))
            } else {
                sb.append("TTS start latency: N/A (no spoken utterances in current window)")
            }

            return sb.toString()
        }
    }

    private fun emitLog(message: String) {
        logSink?.invoke(TAG, message)
        try {
            Log.i(TAG, message)
        } catch (_: Throwable) {
            println("$TAG: $message")
        }
    }

    /**
     * Resets all metric histories and counters.
     */
    fun reset() {
        synchronized(lock) {
            processedFrameCount = 0L
            latestFrameMetrics = null
            lastTtsStartLatencyMs = -1.0
            pendingUtterances.clear()
            preprocessingHistory.clear()
            queueWaitingHistory.clear()
            inputPrepHistory.clear()
            inferenceHistory.clear()
            parsingHistory.clear()
            confidenceFilteringHistory.clear()
            sentenceSynthesisHistory.clear()
            filteringAndSynthesisHistory.clear()
            totalLatencyHistory.clear()
            ttsStartLatencyHistory.clear()
            sensorToArrivalHistory.clear()
        }
    }
}
