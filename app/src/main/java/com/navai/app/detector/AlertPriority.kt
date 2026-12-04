package com.navai.app.detector

/**
 * Alert priority hierarchy for NavAI spoken announcements and environmental awareness.
 *
 * Priority Levels:
 * - CRITICAL (4): People and Vehicles (Equal highest priority; neither is less important than the other).
 * - HIGH (3): Potentially hazardous obstacles affecting user movement (e.g. stairs, fire hydrant, barrier, obstacle ahead).
 * - NORMAL (2): Non-critical obstacle alerts.
 * - LOW (1): Non-urgent informational announcements (e.g. "Camera guidance started.", system status).
 */
enum class AlertPriority(val level: Int) {
    LOW(1),
    NORMAL(2),
    HIGH(3),
    CRITICAL(4);

    companion object {
        private val HAZARDOUS_LABELS = setOf(
            "obstacle", "hazard", "stairs", "fire hydrant", "stop sign", "pole", "bench", "barrier", "traffic light"
        )

        /**
         * Resolves the alert priority for a single detection category.
         * People and vehicles have equal, highest priority (CRITICAL).
         */
        fun fromCategory(category: DetectionCategory): AlertPriority {
            return when (category) {
                is DetectionCategory.Person -> CRITICAL
                is DetectionCategory.Vehicle -> CRITICAL
                is DetectionCategory.HazardousObstacle -> HIGH
                is DetectionCategory.Other -> NORMAL
            }
        }

        /**
         * Resolves the highest alert priority present in a list of detections.
         */
        fun fromDetections(detections: List<DetectedObject>): AlertPriority {
            if (detections.isEmpty()) return LOW
            var maxPriority = LOW
            for (d in detections) {
                when {
                    SmartNarrationFilter.isCritical(d) -> return CRITICAL // Cannot get higher than CRITICAL
                    SmartNarrationFilter.isPotentialObstacle(d) && d.position == ObjectPosition.CENTRE -> {
                        maxPriority = maxOf(maxPriority, HIGH)
                    }
                    SmartNarrationFilter.isPotentialObstacle(d) -> {
                        maxPriority = maxOf(maxPriority, HIGH)
                    }
                    else -> {
                        maxPriority = maxOf(maxPriority, NORMAL)
                    }
                }
            }
            return if (maxPriority == LOW && detections.isNotEmpty()) NORMAL else maxPriority
        }

        fun isHazardousObstacle(label: String): Boolean {
            val clean = label.lowercase().trim()
            return clean in HAZARDOUS_LABELS
        }
    }
}
