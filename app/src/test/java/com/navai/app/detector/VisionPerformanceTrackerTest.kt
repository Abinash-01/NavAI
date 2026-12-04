package com.navai.app.detector

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class VisionPerformanceTrackerTest {

    @Before
    fun setUp() {
        VisionPerformanceTracker.reset()
        VisionPerformanceTracker.reportInterval = VisionPerformanceTracker.DEFAULT_REPORT_INTERVAL
        VisionPerformanceTracker.verboseLogging = false
        VisionPerformanceTracker.logSink = null
    }

    @After
    fun tearDown() {
        VisionPerformanceTracker.reset()
        VisionPerformanceTracker.logSink = null
    }

    @Test
    fun testCurrentMonotonicNanos_returnsPositiveMonotonicTimestamps() {
        val t1 = VisionPerformanceTracker.currentMonotonicNanos()
        assertTrue("Monotonic timestamp must be strictly positive", t1 > 0L)

        // Micro-busy loop to advance clock
        var count = 0
        for (i in 0 until 10_000) count += i

        val t2 = VisionPerformanceTracker.currentMonotonicNanos()
        assertTrue("Subsequent timestamp must be >= previous timestamp", t2 >= t1)
    }

    @Test
    fun testIsSensorTimestampCompatible_validatesCorrectly() {
        val arrival = 10_000_000_000L // 10 seconds

        // 1. Valid: sensor captured 50 ms before arrival
        val validSensor = arrival - 50_000_000L
        assertTrue(VisionPerformanceTracker.isSensorTimestampCompatible(validSensor, arrival))

        // 2. Invalid: sensor timestamp is zero or negative
        assertFalse(VisionPerformanceTracker.isSensorTimestampCompatible(0L, arrival))
        assertFalse(VisionPerformanceTracker.isSensorTimestampCompatible(-100L, arrival))

        // 3. Invalid: sensor timestamp is in the future
        val futureSensor = arrival + 1_000_000L
        assertFalse(VisionPerformanceTracker.isSensorTimestampCompatible(futureSensor, arrival))

        // 4. Invalid: sensor timestamp is > 5 seconds old (stale / different epoch)
        val staleSensor = arrival - 6_000_000_000L
        assertFalse(VisionPerformanceTracker.isSensorTimestampCompatible(staleSensor, arrival))
    }

    @Test
    fun testMetricHistory_computesAccurateStats() {
        val history = VisionPerformanceTracker.MetricHistory(capacity = 10)
        assertEquals(VisionPerformanceTracker.MetricStats.EMPTY, history.getStats())

        history.add(10.0)
        history.add(20.0)
        history.add(30.0)

        val stats = history.getStats()
        assertEquals(3, stats.count)
        assertEquals(10.0, stats.minMs, 0.001)
        assertEquals(30.0, stats.maxMs, 0.001)
        assertEquals(20.0, stats.avgMs, 0.001)
        assertEquals(30.0, stats.p95Ms, 0.001)
    }

    @Test
    fun testMetricHistory_handlesRingBufferWrapAround() {
        val history = VisionPerformanceTracker.MetricHistory(capacity = 3)
        history.add(10.0)
        history.add(20.0)
        history.add(30.0)
        history.add(40.0) // Replaces 10.0

        val stats = history.getStats()
        assertEquals(3, stats.count)
        assertEquals(20.0, stats.minMs, 0.001)
        assertEquals(40.0, stats.maxMs, 0.001)
        assertEquals(30.0, stats.avgMs, 0.001)
    }

    @Test
    fun testRecordFrameMetrics_storesAndCalculatesPeriodicSummary() {
        val logs = mutableListOf<String>()
        VisionPerformanceTracker.logSink = { _, msg -> logs.add(msg) }
        VisionPerformanceTracker.reportInterval = 3 // Trigger summary on frame 3

        val m1 = VisionPerformanceTracker.FrameMetrics(
            frameNumber = 1L,
            preprocessDurationNanos = 12_000_000L, // 12 ms
            queueWaitingNanos = 580_000_000L,     // 580 ms
            inputPrepDurationNanos = 14_000_000L,  // 14 ms
            inferenceDurationNanos = 50_000_000L,  // 50 ms
            parsingDurationNanos = 1_000_000L,     // 1 ms
            confidenceFilteringNanos = 200_000L,   // 0.2 ms
            sentenceSynthesisNanos = 400_000L,     // 0.4 ms
            totalProcessingLatencyNanos = 657_600_000L,
            sensorToArrivalNanos = 30_000_000L
        )

        VisionPerformanceTracker.recordFrameMetrics(m1)
        assertEquals(1L, VisionPerformanceTracker.processedFrameCount)
        assertNotNull(VisionPerformanceTracker.latestFrameMetrics)
        assertEquals(0, logs.size) // Not yet at reportInterval (3)

        // Frame 2
        VisionPerformanceTracker.recordFrameMetrics(m1.copy(frameNumber = 2L))
        assertEquals(0, logs.size)

        // Frame 3 (triggers periodic report)
        VisionPerformanceTracker.recordFrameMetrics(m1.copy(frameNumber = 3L))
        assertEquals(3L, VisionPerformanceTracker.processedFrameCount)
        assertEquals(1, logs.size)

        val report = logs[0]
        assertTrue(report.contains("NAVAI_PERF [Periodic Summary - Frame 3"))
        assertTrue(report.contains("Frame preprocessing: 12.00 ms (avg: 12.00 ms, p95: 12.00 ms"))
        assertTrue(report.contains("Queue waiting: 580.00 ms"))
        assertTrue(report.contains("Input preparation: 14.00 ms"))
        assertTrue(report.contains("TFLite inference: 50.00 ms"))
        assertTrue(report.contains("Detection parsing: 1.00 ms"))
        assertTrue(report.contains("Filtering and synthesis: 0.60 ms"))
        assertTrue(report.contains("Total processing latency: 657.60 ms"))
    }

    @Test
    fun testUtteranceCorrelation_tracksTtsStartLatency() {
        val t0 = 1_000_000_000L // 1.0 s
        val utteranceId = "scene_test_1"

        VisionPerformanceTracker.registerSceneUtterance(utteranceId, t0)

        // Utterance starts 85 ms later
        val tStart = t0 + 85_000_000L
        VisionPerformanceTracker.onUtteranceStarted(utteranceId, tStart)

        assertEquals(85.0, VisionPerformanceTracker.lastTtsStartLatencyMs, 0.001)
        assertEquals(1, VisionPerformanceTracker.ttsStartLatencyHistory.count)
        assertEquals(85.0, VisionPerformanceTracker.ttsStartLatencyHistory.getStats().avgMs, 0.001)

        // Unknown utterance IDs should be safely ignored
        VisionPerformanceTracker.onUtteranceStarted("unknown_utterance_999", tStart)
        assertEquals(1, VisionPerformanceTracker.ttsStartLatencyHistory.count)
    }

    @Test
    fun testReset_clearsAllHistoriesAndMetrics() {
        val m1 = VisionPerformanceTracker.FrameMetrics(
            frameNumber = 1L,
            preprocessDurationNanos = 10_000_000L,
            queueWaitingNanos = 500_000_000L,
            inputPrepDurationNanos = 10_000_000L,
            inferenceDurationNanos = 45_000_000L,
            parsingDurationNanos = 1_000_000L,
            confidenceFilteringNanos = 100_000L,
            sentenceSynthesisNanos = 200_000L,
            totalProcessingLatencyNanos = 566_300_000L
        )
        VisionPerformanceTracker.recordFrameMetrics(m1)
        VisionPerformanceTracker.registerSceneUtterance("scene_reset_test", 1000L)

        VisionPerformanceTracker.reset()

        assertEquals(0L, VisionPerformanceTracker.processedFrameCount)
        assertEquals(0, VisionPerformanceTracker.totalLatencyHistory.count)
        assertEquals(0, VisionPerformanceTracker.ttsStartLatencyHistory.count)
        assertEquals(-1.0, VisionPerformanceTracker.lastTtsStartLatencyMs, 0.001)
    }

    @Test
    fun testNegativeOrNanValues_clampedToZeroWithoutCrashing() {
        val history = VisionPerformanceTracker.MetricHistory(capacity = 5)
        history.add(-50.0)
        history.add(Double.NaN)
        history.add(10.0)

        val stats = history.getStats()
        assertEquals(3, stats.count)
        assertEquals(0.0, stats.minMs, 0.001)
        assertEquals(10.0, stats.maxMs, 0.001)
    }
}
