package com.navai.app.detector

/**
 * Maps 90-class 0-indexed COCO class indices (matching efficientdet_lite0_int8.tflite labelmap.txt)
 * to NavAI detection labels and categories.
 */
object CocoLabelMap {

    private val COCO_90_LABELS = arrayOf(
        "person",          // 0
        "bicycle",         // 1
        "car",             // 2
        "motorcycle",      // 3
        "airplane",        // 4
        "bus",             // 5
        "train",           // 6
        "truck",           // 7
        "boat",            // 8
        "traffic light",   // 9
        "fire hydrant",    // 10
        "???",             // 11
        "stop sign",       // 12
        "parking meter",   // 13
        "bench",           // 14
        "bird",            // 15
        "cat",             // 16
        "dog",             // 17
        "horse",           // 18
        "sheep",           // 19
        "cow",             // 20
        "elephant",        // 21
        "bear",            // 22
        "zebra",           // 23
        "giraffe",         // 24
        "???",             // 25
        "backpack",        // 26
        "umbrella",        // 27
        "???",             // 28
        "???",             // 29
        "handbag",         // 30
        "tie",             // 31
        "suitcase",        // 32
        "frisbee",         // 33
        "skis",            // 34
        "snowboard",       // 35
        "sports ball",     // 36
        "kite",            // 37
        "baseball bat",    // 38
        "baseball glove",  // 39
        "skateboard",      // 40
        "surfboard",       // 41
        "tennis racket",   // 42
        "bottle",          // 43
        "???",             // 44
        "wine glass",      // 45
        "cup",             // 46
        "fork",            // 47
        "knife",           // 48
        "spoon",           // 49
        "bowl",            // 50
        "banana",          // 51
        "apple",           // 52
        "sandwich",        // 53
        "orange",          // 54
        "broccoli",        // 55
        "carrot",          // 56
        "hot dog",         // 57
        "pizza",           // 58
        "donut",           // 59
        "cake",            // 60
        "chair",           // 61
        "couch",           // 62
        "potted plant",    // 63
        "bed",             // 64
        "???",             // 65
        "dining table",    // 66
        "???",             // 67
        "???",             // 68
        "toilet",          // 69
        "???",             // 70
        "tv",              // 71
        "laptop",          // 72
        "mouse",           // 73
        "remote",          // 74
        "keyboard",        // 75
        "cell phone",      // 76
        "microwave",       // 77
        "oven",            // 78
        "toaster",         // 79
        "sink",            // 80
        "refrigerator",    // 81
        "???",             // 82
        "book",            // 83
        "clock",           // 84
        "vase",            // 85
        "scissors",        // 86
        "teddy bear",      // 87
        "hair drier",      // 88
        "toothbrush"       // 89
    )

    fun getLabel(classId: Int): String {
        if (classId !in COCO_90_LABELS.indices) return "object"
        val raw = COCO_90_LABELS[classId]
        return if (raw == "???") "object" else raw
    }

    fun categorize(classId: Int): DetectionCategory {
        return when (classId) {
            0 -> DetectionCategory.Person
            1 -> DetectionCategory.Vehicle(VehicleType.BICYCLE)
            2 -> DetectionCategory.Vehicle(VehicleType.CAR)
            3 -> DetectionCategory.Vehicle(VehicleType.MOTORCYCLE)
            5 -> DetectionCategory.Vehicle(VehicleType.BUS)
            7 -> DetectionCategory.Vehicle(VehicleType.TRUCK)
            9, 10, 12, 13, 14 -> DetectionCategory.HazardousObstacle
            else -> DetectionCategory.Other
        }
    }

    fun categorize(label: String): DetectionCategory {
        val clean = label.lowercase().trim()
        return when (clean) {
            "person" -> DetectionCategory.Person
            "car" -> DetectionCategory.Vehicle(VehicleType.CAR)
            "motorcycle" -> DetectionCategory.Vehicle(VehicleType.MOTORCYCLE)
            "bus" -> DetectionCategory.Vehicle(VehicleType.BUS)
            "truck" -> DetectionCategory.Vehicle(VehicleType.TRUCK)
            "bicycle" -> DetectionCategory.Vehicle(VehicleType.BICYCLE)
            "obstacle", "hazard", "hazardous obstacle", "stairs", "fire hydrant", "stop sign", "pole", "bench", "barrier", "traffic light", "parking meter" ->
                DetectionCategory.HazardousObstacle
            else -> DetectionCategory.Other
        }
    }
}
