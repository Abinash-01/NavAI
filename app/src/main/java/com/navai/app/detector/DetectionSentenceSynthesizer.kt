package com.navai.app.detector

import com.navai.app.language.AppLanguage
import com.navai.app.localization.NarrationLocalizer

/**
 * Synthesizes natural, concise, non-robotic spoken descriptions from detected objects.
 * Integrates SmartNarrationFilter and NarrationLocalizer:
 * - Supports ODIA (native script) and ENGLISH.
 * - CRITICAL people and vehicles are always counted and announced with direction.
 * - Multiple different vehicle types in the same direction are sensibly grouped as "vehicles" / "ଗାଡ଼ି".
 * - Obstacles in the user's forward walking path (ahead) are announced with AlertPriority.HIGH.
 * - Obstacles on the far left or far right are ignored.
 * - Ordinary everyday objects (bottles, cups, laptops, books, remotes, etc.) are completely SILENT.
 * - Generic "one object ahead" / "two objects on your right" announcements are strictly eliminated.
 * - Frame-based: purely instantaneous with zero accumulation across frames.
 */
object DetectionSentenceSynthesizer {

    /**
     * Synthesizes a natural sentence describing the relevant detected objects in the current frame
     * using the specified language (defaults to ENGLISH for backwards compatibility).
     * Returns null if no relevant objects are detected or if all detections are ordinary objects.
     */
    fun synthesize(
        detections: List<DetectedObject>,
        language: AppLanguage = AppLanguage.ENGLISH
    ): String? {
        return NarrationLocalizer.synthesizeVisionNarration(detections, language)
    }

    /**
     * Synthesizes concise narration without "There is" / "There are" prefixes.
     * Example: "Three people ahead. Two vehicles on your right."
     */
    fun synthesizeConcise(
        detections: List<DetectedObject>,
        language: AppLanguage = AppLanguage.ENGLISH
    ): String? {
        return NarrationLocalizer.synthesizeVisionNarrationConcise(detections, language)
    }
}
