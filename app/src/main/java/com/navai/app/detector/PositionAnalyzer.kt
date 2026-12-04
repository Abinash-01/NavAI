package com.navai.app.detector

/**
 * Calculates the horizontal image region of a bounding box.
 * Partitions the image into 3 vertical zones: Left, Centre, Right.
 *
 * NOTE: These regions describe camera frame placement only.
 * They MUST NEVER be interpreted as directional walking instructions.
 */
object PositionAnalyzer {

    const val LEFT_BOUNDARY = 0.333f
    const val RIGHT_BOUNDARY = 0.666f

    fun calculateHorizontalCenter(left: Float, right: Float): Float {
        return (left + right) / 2.0f
    }

    fun calculateHorizontalCenter(box: BoundingBox): Float {
        return box.centerX
    }

    fun getPosition(left: Float, right: Float): ObjectPosition {
        val centerX = calculateHorizontalCenter(left, right)
        return when {
            centerX < LEFT_BOUNDARY -> ObjectPosition.LEFT
            centerX > RIGHT_BOUNDARY -> ObjectPosition.RIGHT
            else -> ObjectPosition.CENTRE
        }
    }

    fun getPosition(box: BoundingBox): ObjectPosition {
        return getPosition(box.left, box.right)
    }
}
