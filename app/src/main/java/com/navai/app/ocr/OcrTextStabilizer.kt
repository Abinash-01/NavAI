package com.navai.app.ocr

import android.content.Context
import android.content.pm.ApplicationInfo
import android.util.Log
import java.util.Locale

enum class FilterRejectReason {
    EMPTY_OR_NOISE,
    AWAITING_CONFIRMATION,
    UNCHANGED_DUPLICATE,
    SPEECH_BUSY_DEFERRED
}

data class StabilizerDecision(
    val shouldSpeak: Boolean,
    val normalizedText: String,
    val rejectReason: FilterRejectReason? = null
)

/**
 * Stabilizes continuous OCR output to prevent rapid flickering and duplicate speech
 * while remaining responsive to genuinely changed or newly reappearing text.
 *
 * Rules:
 * - Normalizes whitespace before comparison while preserving valid letters, numbers, and punctuation.
 * - Rejects empty results and isolated punctuation / noise-only strings.
 * - Requires two consecutive scans of a new/changed candidate before speaking.
 * - Suppresses unchanged text while it remains visible.
 * - Clears spoken state after [disappearanceThresholdScans] consecutive empty/noise scans so
 *   reappearing text can be read again.
 */
class OcrTextStabilizer(
    private val disappearanceThresholdScans: Int = DEFAULT_DISAPPEARANCE_SCANS
) {
    companion object {
        const val DEFAULT_DISAPPEARANCE_SCANS = 2
        private val HORIZONTAL_WHITESPACE_REGEX = Regex("[ \\t]+")
        private val ALL_WHITESPACE_REGEX = Regex("\\s+")

        /**
         * Cleans line-level whitespace without stripping valid letters, numbers, or punctuation.
         */
        fun normalizeText(raw: String): String {
            if (raw.isBlank()) return ""
            return raw.lines()
                .map { line -> line.trim().replace(HORIZONTAL_WHITESPACE_REGEX, " ") }
                .filter { it.isNotEmpty() }
                .joinToString("\n")
        }

        /**
         * Canonical comparison key (collapses all whitespace and normalizes case).
         */
        fun comparisonKey(normalizedText: String): String {
            return normalizedText
                .trim()
                .replace(ALL_WHITESPACE_REGEX, " ")
                .lowercase(Locale.ROOT)
        }

        /**
         * Returns false for empty strings, isolated punctuation, or obvious symbol-only noise.
         */
        fun isMeaningfulText(normalizedText: String): Boolean {
            if (normalizedText.isBlank()) return false
            val alnumCount = normalizedText.count { it.isLetterOrDigit() }
            if (alnumCount == 0) return false
            // Reject heavily punctuation-dominated stray noise like "---...x"
            if (alnumCount == 1 && normalizedText.length >= 4) return false
            return true
        }
    }

    private var pendingKey: String? = null
    private var lastSpokenKey: String? = null
    private var consecutiveEmptyScans: Int = 0

    @Synchronized
    fun evaluate(rawText: String, canSpeakNow: Boolean = true): StabilizerDecision {
        val normalized = normalizeText(rawText)
        if (!isMeaningfulText(normalized)) {
            pendingKey = null
            consecutiveEmptyScans++
            if (consecutiveEmptyScans >= disappearanceThresholdScans.coerceAtLeast(1)) {
                lastSpokenKey = null
            }
            return StabilizerDecision(
                shouldSpeak = false,
                normalizedText = "",
                rejectReason = FilterRejectReason.EMPTY_OR_NOISE
            )
        }

        consecutiveEmptyScans = 0
        val key = comparisonKey(normalized)

        if (key == lastSpokenKey) {
            pendingKey = null
            return StabilizerDecision(
                shouldSpeak = false,
                normalizedText = normalized,
                rejectReason = FilterRejectReason.UNCHANGED_DUPLICATE
            )
        }

        if (key != pendingKey) {
            pendingKey = key
            return StabilizerDecision(
                shouldSpeak = false,
                normalizedText = normalized,
                rejectReason = FilterRejectReason.AWAITING_CONFIRMATION
            )
        }

        if (!canSpeakNow) {
            // Keep pendingKey so the very next idle scan can confirm and speak immediately.
            return StabilizerDecision(
                shouldSpeak = false,
                normalizedText = normalized,
                rejectReason = FilterRejectReason.SPEECH_BUSY_DEFERRED
            )
        }

        lastSpokenKey = key
        pendingKey = null
        return StabilizerDecision(
            shouldSpeak = true,
            normalizedText = normalized,
            rejectReason = null
        )
    }

    /**
     * Evaluates an explicit user-requested manual OCR scan.
     * Bypasses the two-consecutive-scan confirmation rule and duplicate suppression while
     * still rejecting empty/symbol-only noise and respecting busy protected/critical speech.
     */
    @Synchronized
    fun evaluateManual(rawText: String, canSpeakNow: Boolean = true): StabilizerDecision {
        val normalized = normalizeText(rawText)
        if (!isMeaningfulText(normalized)) {
            pendingKey = null
            return StabilizerDecision(
                shouldSpeak = false,
                normalizedText = "",
                rejectReason = FilterRejectReason.EMPTY_OR_NOISE
            )
        }

        consecutiveEmptyScans = 0
        val key = comparisonKey(normalized)

        if (!canSpeakNow) {
            return StabilizerDecision(
                shouldSpeak = false,
                normalizedText = normalized,
                rejectReason = FilterRejectReason.SPEECH_BUSY_DEFERRED
            )
        }

        // Record spoken key so resuming continuous OCR does not immediately repeat the manual reading.
        lastSpokenKey = key
        pendingKey = null
        return StabilizerDecision(
            shouldSpeak = true,
            normalizedText = normalized,
            rejectReason = null
        )
    }

    @Synchronized
    fun reset() {
        pendingKey = null
        lastSpokenKey = null
        consecutiveEmptyScans = 0
    }
}

/**
 * Debug-gated diagnostic logger for ML Kit OCR initialization, frame delivery,
 * bounding boxes, recognition outcomes, and duplicate/stability filter decisions.
 */
object OcrDiagnosticLogger {
    private const val TAG = "NavAiOcrDiag"

    @Volatile
    var enabled: Boolean = true

    @Volatile
    var testSink: ((String) -> Unit)? = null

    fun isDebuggable(context: Context?): Boolean {
        if (context == null) return false
        return try {
            val appInfo = context.applicationInfo ?: return false
            (appInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0
        } catch (_: Throwable) {
            false
        }
    }

    private fun shouldLog(context: Context?): Boolean {
        if (!enabled) return false
        return testSink != null || isDebuggable(context)
    }

    fun logInitialization(context: Context?, success: Boolean, detail: String) {
        if (!shouldLog(context)) return
        emit("mlkitInit success=$success detail=$detail")
    }

    fun logFrameReceived(
        context: Context?,
        width: Int,
        height: Int,
        rotationDegrees: Int,
        accepted: Boolean,
        skipReason: String? = null
    ) {
        if (!shouldLog(context)) return
        val reasonPart = if (skipReason != null) " skipReason=$skipReason" else ""
        emit("ocrFrame dims=${width}x$height rotation=$rotationDegrees accepted=$accepted$reasonPart")
    }

    fun logRecognitionOutcome(context: Context?, result: OcrResult?, error: Exception?) {
        if (!shouldLog(context)) return
        if (error != null) {
            emit("ocrRecognize success=false error=${error::class.java.simpleName}:${error.message}")
            return
        }
        if (result == null) {
            emit("ocrRecognize success=false error=nullResult")
            return
        }
        val boxSummary = result.blocks.joinToString(separator = ";") { block ->
            val b = block.boundingBox
            if (b != null) "[${b.left},${b.top},${b.right},${b.bottom}]" else "[none]"
        }
        emit(
            "ocrRecognize success=true dims=${result.frameWidth}x${result.frameHeight} " +
                "rotation=${result.rotationDegrees} timeMs=${result.processingTimeMs} " +
                "blocks=${result.blocks.size} boxes=$boxSummary text=\"${result.fullText.replace("\n", "\\n")}\""
        )
    }

    fun logStabilityDecision(
        context: Context?,
        decision: StabilizerDecision,
        isManualScan: Boolean = false
    ) {
        if (!shouldLog(context)) return
        val modeTag = if (isManualScan) "manual" else "auto"
        if (decision.shouldSpeak) {
            emit("ocrFilter mode=$modeTag accepted=true text=\"${decision.normalizedText.replace("\n", "\\n")}\"")
        } else {
            emit(
                "ocrFilter mode=$modeTag accepted=false reason=${decision.rejectReason} " +
                    "text=\"${decision.normalizedText.replace("\n", "\\n")}\""
            )
        }
    }

    fun logManualScanRequested(context: Context?, requestSeq: Long, delayMs: Long) {
        if (!shouldLog(context)) return
        emit("ocrManualScan requested seq=$requestSeq delayMs=$delayMs")
    }

    fun logManualScanArmed(context: Context?, requestSeq: Long) {
        if (!shouldLog(context)) return
        emit("ocrManualScan armed seq=$requestSeq awaitingFreshFrame=true")
    }

    fun logManualScanCancelled(context: Context?, reason: String) {
        if (!shouldLog(context)) return
        emit("ocrManualScan cancelled reason=$reason")
    }

    private fun emit(message: String) {
        val sink = testSink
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
