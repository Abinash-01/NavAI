package com.navai.app.detector

import android.graphics.RectF

/**
 * Pure Kotlin normalized bounding box representation [0.0..1.0].
 * Avoids Android framework stub issues in JVM unit tests.
 */
data class BoundingBox(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    val centerX: Float get() = (left + right) / 2.0f
    val centerY: Float get() = (top + bottom) / 2.0f

    fun toRectF(): RectF = RectF(left, top, right, bottom)
}

/**
 * Representation of an individual object detected in a camera frame.
 *
 * @param category High-level category (Person, Vehicle, Other)
 * @param label Specific COCO label name (e.g. "person", "car", "chair")
 * @param confidence Model prediction score between 0.0 and 1.0
 * @param position Position in camera frame (LEFT, CENTRE, RIGHT)
 * @param boundingBox Normalized bounding box coordinates (left, top, right, bottom)
 */
data class DetectedObject(
    val category: DetectionCategory,
    val label: String,
    val confidence: Float,
    val position: ObjectPosition,
    val boundingBox: BoundingBox,
    val classId: Int = -1
)
