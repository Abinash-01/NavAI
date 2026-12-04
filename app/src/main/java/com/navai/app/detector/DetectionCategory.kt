package com.navai.app.detector

/**
 * Supported object categories for NavAI offline detection.
 */
sealed class DetectionCategory {
    object Person : DetectionCategory() {
        override fun toString(): String = "Person"
    }

    data class Vehicle(val type: VehicleType) : DetectionCategory() {
        override fun toString(): String = "Vehicle(${type.displayName})"
    }

    object HazardousObstacle : DetectionCategory() {
        override fun toString(): String = "HazardousObstacle"
    }

    object Other : DetectionCategory() {
        override fun toString(): String = "Other"
    }
}

/**
 * Recognized vehicle sub-types according to COCO labels.
 */
enum class VehicleType(val displayName: String) {
    CAR("car"),
    MOTORCYCLE("motorcycle"),
    BUS("bus"),
    TRUCK("truck"),
    BICYCLE("bicycle")
}

/**
 * Vertical camera image partition based on horizontal bounding box center.
 * Describes camera image position only (not directional movement instructions).
 */
enum class ObjectPosition(val spokenPhrase: String) {
    LEFT("on the left"),
    CENTRE("in the centre"),
    RIGHT("on the right");

    val directionalPhrase: String
        get() = when (this) {
            LEFT -> "on your left"
            CENTRE -> "ahead"
            RIGHT -> "on your right"
        }
}
