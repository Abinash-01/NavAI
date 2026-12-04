package com.navai.app.detector

import android.content.Context
import android.content.pm.ApplicationInfo
import android.util.Log
import java.util.Locale

/**
 * Controlled diagnostic logger for the camera detection and narration pipeline.
 * Logs only non-empty detection frames or dropped stale frames to avoid logcat spam,
 * and is gated on debuggable builds (or an explicit test sink in JVM unit tests).
 */
object VisionDiagnosticLogger {
    private const val TAG = "NavAiVisionDiag"

    @Volatile
    var enabled: Boolean = true

    @Volatile
    var testSink: ((String) -> Unit)? = null

    data class DetectionDiagnosticEntry(
        val className: String,
        val classId: Int,
        val confidence: Float,
        val boundingBox: BoundingBox,
        val frameTimestampMs: Long,
        val passedConfidenceFilter: Boolean,
        val passedRelevanceFilter: Boolean,
        val passedTemporalFilter: Boolean,
        val selectedForNarration: Boolean
    )

    fun isDebuggable(context: Context?): Boolean {
        if (context == null) return false
        return try {
            val appInfo = context.applicationInfo ?: return false
            (appInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        } catch (_: Throwable) {
            false
        }
    }

    fun logFrameDetections(
        context: Context?,
        frameTimestampMs: Long,
        entries: List<DetectionDiagnosticEntry>,
        synthesizedNarration: String?
    ) {
        if (!enabled || entries.isEmpty()) return
        val sink = testSink
        if (sink == null && !isDebuggable(context)) return

        val header = "frameTs=$frameTimestampMs rawCount=${entries.size} narration=${synthesizedNarration ?: "<none>"}"
        emit(header, sink)

        for (entry in entries) {
            val boxStr = String.format(
                Locale.ROOT,
                "[%.3f,%.3f,%.3f,%.3f]",
                entry.boundingBox.left,
                entry.boundingBox.top,
                entry.boundingBox.right,
                entry.boundingBox.bottom
            )
            val line = String.format(
                Locale.ROOT,
                "det class=%s classId=%d conf=%.3f box=%s frameTs=%d passConf=%b passRel=%b passTemp=%b selected=%b",
                entry.className,
                entry.classId,
                entry.confidence,
                boxStr,
                entry.frameTimestampMs,
                entry.passedConfidenceFilter,
                entry.passedRelevanceFilter,
                entry.passedTemporalFilter,
                entry.selectedForNarration
            )
            emit(line, sink)
        }
    }

    fun logStaleFrameDropped(context: Context?, frameTimestampMs: Long, ageMs: Long, stage: String) {
        if (!enabled) return
        val sink = testSink
        if (sink == null && !isDebuggable(context)) return
        emit("droppedStaleFrame stage=$stage frameTs=$frameTimestampMs ageMs=$ageMs", sink)
    }

    private fun emit(message: String, sink: ((String) -> Unit)?) {
        if (sink != null) {
            sink(message)
            return
        }
        try {
            Log.d(TAG, message)
        } catch (_: Throwable) {
            // Ignore in JVM unit tests where android.util.Log is unmocked
        }
    }
}
