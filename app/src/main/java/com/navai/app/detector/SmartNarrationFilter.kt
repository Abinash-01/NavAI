package com.navai.app.detector

/**
 * Smart Narration Filter for NavAI.
 *
 * Core Principle: Detection does not mean automatic announcement.
 *
 * Rules:
 * 1. CRITICAL (People & Vehicles):
 *    - Always announced in all directions (LEFT, CENTRE, RIGHT).
 *    - Person, Car, Motorcycle, Bus, Truck, Bicycle.
 *    - Priority: AlertPriority.CRITICAL.
 *
 * 2. POTENTIAL OBSTACLES:
 *    - Announced ONLY when in the user's forward walking path (ObjectPosition.CENTRE).
 *    - Suppressed / silent when merely visible on far left (ObjectPosition.LEFT) or far right (ObjectPosition.RIGHT).
 *    - Chair, Table, Bench, Potted plant, Couch, Bed, Traffic-related obstacles (fire hydrant, stop sign, barrier, pole, etc.).
 *    - Priority: AlertPriority.HIGH.
 *
 * 3. ORDINARY OBJECTS:
 *    - Always SILENT in all directions (LEFT, CENTRE, RIGHT).
 *    - Bottles, cups, books, laptops, televisions, remotes, keyboards, mice, bags, food, etc.
 *    - Generic count announcements ("one object ahead", "two objects on your left") are strictly eliminated.
 */
object SmartNarrationFilter {

    private val CRITICAL_VEHICLE_LABELS = setOf(
        "car", "motorcycle", "bus", "truck", "bicycle"
    )

    private val POTENTIAL_OBSTACLE_LABELS = setOf(
        "chair", "table", "dining table", "bench", "couch", "sofa", "bed",
        "potted plant", "pottedplant", "plant",
        "stairs", "fire hydrant", "stop sign", "traffic light", "parking meter",
        "pole", "barrier", "obstacle", "hazard", "hazardous obstacle"
    )

    private val ORDINARY_SILENT_LABELS = setOf(
        "bottle", "cup", "wine glass", "fork", "knife", "spoon", "bowl",
        "banana", "apple", "sandwich", "orange", "broccoli", "carrot", "hot dog", "pizza", "donut", "cake",
        "book", "laptop", "mouse", "remote", "keyboard", "cell phone", "phone",
        "microwave", "oven", "toaster", "sink", "refrigerator",
        "tv", "tvmonitor", "television", "clock", "vase", "scissors", "teddy bear", "hair drier", "toothbrush",
        "backpack", "umbrella", "handbag", "tie", "suitcase", "frisbee", "skis", "snowboard", "sports ball",
        "kite", "baseball bat", "baseball glove", "skateboard", "surfboard", "tennis racket",
        "object", "objects"
    )

    /**
     * Checks if a label represents a person.
     */
    fun isPerson(label: String): Boolean {
        return label.trim().lowercase() == "person"
    }

    /**
     * Checks if a label represents a critical vehicle.
     */
    fun isVehicle(label: String): Boolean {
        return label.trim().lowercase() in CRITICAL_VEHICLE_LABELS
    }

    /**
     * Checks if a detection represents a critical entity (Person or Vehicle).
     */
    fun isCritical(detection: DetectedObject): Boolean {
        return detection.category is DetectionCategory.Person ||
                detection.category is DetectionCategory.Vehicle ||
                isPerson(detection.label) ||
                isVehicle(detection.label)
    }

    /**
     * Checks if a detection represents a potential obstacle.
     */
    fun isPotentialObstacle(detection: DetectedObject): Boolean {
        if (detection.category is DetectionCategory.HazardousObstacle) return true
        val clean = detection.label.trim().lowercase()
        return clean in POTENTIAL_OBSTACLE_LABELS
    }

    /**
     * Checks if a detection represents an ordinary object that must remain silent.
     */
    fun isOrdinaryObject(detection: DetectedObject): Boolean {
        if (isCritical(detection)) return false
        if (isPotentialObstacle(detection)) return false
        val clean = detection.label.trim().lowercase()
        return clean in ORDINARY_SILENT_LABELS || detection.category is DetectionCategory.Other
    }

    /**
     * Determines whether an individual detected object is relevant for narration.
     *
     * - People and vehicles: always relevant (LEFT, CENTRE, RIGHT).
     * - Potential obstacles: relevant ONLY when in the forward walking path (ObjectPosition.CENTRE).
     * - Ordinary objects: never relevant.
     */
    fun isRelevantForNarration(detection: DetectedObject): Boolean {
        // 1. Critical people and vehicles are always relevant in all directions
        if (isCritical(detection)) {
            return true
        }

        // 2. Potential obstacles are relevant ONLY when in the forward walking path (CENTRE)
        if (isPotentialObstacle(detection)) {
            return detection.position == ObjectPosition.CENTRE
        }

        // 3. Ordinary objects are silent
        return false
    }

    /**
     * Filters a list of detections to only those relevant for speech announcements.
     * Guaranteed to eliminate all ordinary objects and non-forward obstacles.
     */
    fun filterRelevant(detections: List<DetectedObject>): List<DetectedObject> {
        if (detections.isEmpty()) return emptyList()
        return detections.filter { isRelevantForNarration(it) }
    }
}
