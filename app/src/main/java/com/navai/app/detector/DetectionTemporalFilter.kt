package com.navai.app.detector

import java.util.Locale

/**
 * Filters out low-confidence detections and tracks continuous visibility vs. re-entry
 * so relevant objects are announced immediately on entry, suppressed while continuously
 * visible, and immediately re-announced if they leave view and return.
 *
 * Rules:
 * - Minimum confidence threshold (default 0.45f).
 * - No artificial time-based duplicate cooldown suppression.
 * - Continuous visibility suppression: objects remaining in view do not repeat every frame.
 * - Disappearance + re-entry: once an object leaves view, it can be re-announced immediately upon return.
 */
class DetectionTemporalFilter(
    val minConfidence: Float = DEFAULT_MIN_CONFIDENCE
) {
    companion object {
        const val DEFAULT_MIN_CONFIDENCE = 0.45f
    }

    var lastSpokenDescription: String? = null
        private set

    var lastSpokenTimestampMs: Long = 0L
        private set

    private var hasPresenceTracking: Boolean = false
    private val currentVisibleKeys = mutableSetOf<String>()
    private val announcedVisibleKeys = mutableSetOf<String>()

    /**
     * Filters a raw list of detections using the confidence threshold.
     */
    fun filterByConfidence(detections: List<DetectedObject>): List<DetectedObject> {
        return detections.filter { it.confidence >= minConfidence }
    }

    /**
     * Updates the set of currently visible relevant detections for the latest frame.
     * Objects that disappeared from view are cleared immediately from [announcedVisibleKeys],
     * enabling immediate re-announcement if they return in a subsequent frame.
     * Objects that remain continuously visible stay tracked and are not repeated.
     */
    fun updateVisibleDetections(relevantDetections: List<DetectedObject>) {
        hasPresenceTracking = true
        currentVisibleKeys.clear()
        val baseCounts = HashMap<String, Int>()
        for (det in relevantDetections) {
            val base = detectionBaseKey(det)
            val occurrence = (baseCounts[base] ?: 0) + 1
            baseCounts[base] = occurrence
            currentVisibleKeys.add("$base#$occurrence")
        }
        announcedVisibleKeys.retainAll(currentVisibleKeys)
        if (currentVisibleKeys.isEmpty()) {
            lastSpokenDescription = null
        }
    }

    /**
     * Marks the current frame as having no relevant detections.
     */
    fun onSceneEmpty() {
        updateVisibleDetections(emptyList())
    }

    /**
     * Determines whether the synthesized candidate description should be announced.
     *
     * When visibility tracking is active (frame loop), announces immediately whenever
     * any currently visible relevant object has not yet been announced in its current
     * continuous visibility window.
     * When invoked without visibility tracking (text-only callers), suppresses only
     * consecutive identical descriptions until the scene changes or [reset] is called.
     */
    fun shouldAnnounce(candidateDescription: String?, currentTimeMs: Long = System.currentTimeMillis()): Boolean {
        if (candidateDescription.isNullOrBlank()) return false

        if (hasPresenceTracking) {
            return currentVisibleKeys.any { it !in announcedVisibleKeys }
        }

        val last = lastSpokenDescription ?: return true
        return normalize(candidateDescription) != normalize(last)
    }

    /**
     * Records that an announcement was dispatched for the current scene.
     */
    fun recordAnnounced(description: String, timestampMs: Long = System.currentTimeMillis()) {
        lastSpokenDescription = description
        lastSpokenTimestampMs = timestampMs
        if (hasPresenceTracking) {
            announcedVisibleKeys.addAll(currentVisibleKeys)
        }
    }

    /**
     * Clears history (e.g. when navigation stops or restarts).
     */
    fun reset() {
        lastSpokenDescription = null
        lastSpokenTimestampMs = 0L
        hasPresenceTracking = false
        currentVisibleKeys.clear()
        announcedVisibleKeys.clear()
    }

    fun isPresenceTrackingActive(): Boolean = hasPresenceTracking

    fun currentVisibleKeysSnapshot(): Set<String> = currentVisibleKeys.toSet()

    fun hasAllKeysVisible(keys: Set<String>): Boolean =
        keys.isNotEmpty() && currentVisibleKeys.containsAll(keys)

    fun isKeyUnannounced(key: String): Boolean = key !in announcedVisibleKeys

    fun detectionKeysForList(relevantDetections: List<DetectedObject>): List<String> {
        val baseCounts = HashMap<String, Int>()
        return relevantDetections.map { det ->
            val base = detectionBaseKey(det)
            val occurrence = (baseCounts[base] ?: 0) + 1
            baseCounts[base] = occurrence
            "$base#$occurrence"
        }
    }

    fun detectionBaseKey(detection: DetectedObject): String {
        val entity = when (val cat = detection.category) {
            is DetectionCategory.Person -> "person"
            is DetectionCategory.Vehicle -> "vehicle:${cat.type.name}"
            is DetectionCategory.HazardousObstacle -> "obstacle:${detection.label.trim().lowercase(Locale.ROOT)}"
            is DetectionCategory.Other -> "other:${detection.label.trim().lowercase(Locale.ROOT)}"
        }
        return "$entity:${detection.position.name}"
    }

    /**
     * Normalizes text across both English and Unicode scripts (e.g. Odia) while collapsing whitespace.
     */
    fun normalize(text: String): String {
        return text.lowercase(Locale.ROOT)
            .replace(Regex("[^\\p{L}\\p{M}\\p{N}\\s]"), "")
            .replace(Regex("\\s+"), " ")
            .trim()
    }
}
